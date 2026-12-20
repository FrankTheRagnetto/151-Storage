package com.the151universe.storage

import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Per i cloud che non parlano http (SFTP, un cloud vero con la chiave): il lettore video di Android vuole un indirizzo.
 * Un server piccolissimo SOLO su 127.0.0.1 (nessun'altra app di rete, nessun altro telefono lo raggiunge), con un
 * nome a caso per ogni video, che risponde alle richieste «dammi da qui a qui» leggendo quel pezzo dal cloud.
 */
object LocalStream {
    private class Item(val drive: CloudDrive, val entry: CloudEntry) { var corsie: Corsie? = null; @Volatile var toccata = System.currentTimeMillis(); @Volatile var lasciato = false }
    private val items = ConcurrentHashMap<String, Item>()
    @Volatile private var server: ServerSocket? = null

    fun uriFor(drive: CloudDrive, e: CloudEntry): String {
        val s = start()
        val id = UUID.randomUUID().toString()
        items[id] = Item(drive, e)
        return "http://127.0.0.1:${s.localPort}/$id/${uriEncode(e.name)}"
    }

    /**
     * chi suonava [uri] ha finito (visore chiuso, pagina cambiata, errore): via subito le sue corsie e i blocchi
     * in memoria. Prima restavano appesi a [items] finché altri due file non li spingevano fuori: misurato sul telefono di prova
     * il 07/12, visore chiuso e 96 MB tenuti (lo stesso video due volte); al terzo video il telefono
     * arrivava ai 256 MB (OutOfMemoryError). Una richiesta che arriva dopo trova 404.
     */
    fun rilascia(uri: String) {
        val id = uriPath(uri)?.trim('/')?.substringBefore('/') ?: return
        val it = items.remove(id) ?: return
        synchronized(this) { it.lasciato = true; it.corsie?.chiudi(); it.corsie = null }
    }

    /** Quanti file tengono adesso memoria di lettura (le prove guardano che [rilascia] la liberi). */
    internal fun conMemoria(): Int = synchronized(this) { items.values.count { it.corsie != null } }

    /**
     * i blocchi da 1 MB che UN file può tenere, da quanta memoria Java ha il processo: un ottavo, fra 16 e 48.
     * Telefono (256 MB) → 32; PC → 48 (il valore misurato del #sh9y). Due file vivi insieme = al più un quarto.
     */
    internal fun blocchiPerFile(memoria: Long = Runtime.getRuntime().maxMemory()): Int =
        (memoria / 8 / (1L shl 20)).coerceIn(16, 48).toInt()

    /**
     * SOLO per chi sta per suonare davvero (il visore). Il lettore chiederà subito la testa e (moov in fondo,
     * GoPro) la coda: le corsie partono ADESSO, mentre si avvia, così l'apertura dei canali (~0,3-0,5 s l'una) non si
     * paga in fila. Mai dentro [uriFor]: lì passano anche ffprobe delle durate e ffmpeg delle anteprime, e scaldare
     * tutto apriva canali a raffica (WebDAV/SFTP ne dà 10: i video dell'utente restavano su «Starting…», 03/12 11:26).
     */
    fun scaldaUri(uri: String) {
        val id = uriPath(uri)?.trim('/')?.substringBefore('/') ?: return
        items[id]?.let { scalda(it) }
    }

    private fun scalda(it: Item) = Thread({
        try {
            val size = it.entry.size.takeIf { s -> s > 0 } ?: it.drive.info(it.entry.ref)?.size ?: return@Thread
            val c = corsieDi(it, size)
            if (size > 2L shl 20) Thread({ try { c.blocco((size - 1) / (1L shl 20)) } catch (_: Exception) {} }, "151-video-coda").apply { isDaemon = true }.start()
            c.blocco(0)
        } catch (_: Exception) {}
    }, "151-video-testa").apply { isDaemon = true }.start()

    /**
     * Le corsie di [it]; al massimo DUE file vivi insieme (il lettore e un'anteprima): il più fermo chiude (* memoria e canali hanno un tetto). Prima OGNI richiesta chiudeva le corsie di TUTTI gli altri: quattro ffmpeg
     * d'anteprima insieme si strappavano i canali a vicenda a ogni pezzo (letture monche e 60 s buttati).
     */
    private fun corsieDi(it: Item, size: Long): Corsie = synchronized(this) {
        it.toccata = System.currentTimeMillis()
        if (it.lasciato) throw java.io.IOException("released") // una richiesta a metà non rifà la memoria appena liberata
        it.corsie?.let { c -> return c }
        val vivi = items.values.filter { o -> o.corsie != null && o !== it }
        if (vivi.size >= 2) vivi.minByOrNull { o -> o.toccata }!!.let { o -> o.corsie?.chiudi(); o.corsie = null }
        Corsie(size, { da -> it.drive.open(it.entry, da, size - 1) }, MAX_BLOCCHI = blocchiPerFile()).also { n -> it.corsie = n }
    }

    @Synchronized private fun start(): ServerSocket {
        server?.takeIf { !it.isClosed }?.let { return it }
        val s = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
        server = s
        Thread({
            while (!s.isClosed) {
                val c = try { s.accept() } catch (_: Exception) { break }
                Thread({ serve(c) }, "151-video").start()
            }
        }, "151-video-server").apply { isDaemon = true }.start()
        return s
    }

    private fun serve(c: Socket) = c.use { sock ->
        try {
            val inp = sock.getInputStream().bufferedReader(Charsets.ISO_8859_1)
            val first = inp.readLine() ?: return
            var range: String? = null
            while (true) { val l = inp.readLine() ?: break; if (l.isEmpty()) break; if (l.startsWith("Range:", true)) range = l.substringAfter(':').trim() }
            val id = first.split(' ').getOrNull(1)?.trim('/')?.substringBefore('/') ?: return
            val it = items[id]
            val out = sock.getOutputStream()
            if (it == null) { out.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray()); return }
            val size = it.entry.size.takeIf { s -> s > 0 } ?: it.drive.info(it.entry.ref)?.size ?: -1L
            var start = 0L; var end = size - 1
            val m = range?.let { r -> Regex("bytes=(\\d*)-(\\d*)").find(r) }
            if (m != null && size > 0) {
                val a = m.groupValues[1]; val b = m.groupValues[2]
                if (a.isNotEmpty()) { start = a.toLong(); if (b.isNotEmpty()) end = minOf(b.toLong(), size - 1) }
                else if (b.isNotEmpty()) start = maxOf(0, size - b.toLong())
            }
            val len = end - start + 1
            val head = StringBuilder()
            head.append(if (m != null) "HTTP/1.1 206 Partial Content\r\n" else "HTTP/1.1 200 OK\r\n")
            head.append("Content-Type: ").append(mimePerNome(it.entry.name)).append("\r\n")
            head.append("Accept-Ranges: bytes\r\n")
            if (size > 0) head.append("Content-Length: ").append(len).append("\r\n")
            if (m != null && size > 0) head.append("Content-Range: bytes ").append(start).append('-').append(end).append('/').append(size).append("\r\n")
            head.append("Connection: close\r\n\r\n")
            out.write(head.toString().toByteArray(Charsets.ISO_8859_1))
            if (first.startsWith("HEAD")) return
            val t0 = System.nanoTime(); var primo = -1L; var dati = 0L
            try {
                if (size > 0) {
                val c = corsieDi(it, size)
                val conta = object : java.io.FilterOutputStream(out) {
                    override fun write(b: ByteArray, off: Int, len: Int) {
                        if (primo < 0) primo = (System.nanoTime() - t0) / 1_000_000
                        out.write(b, off, len); dati += len
                    }
                }
                c.copia(start, end, conta)
            } else it.drive.open(it.entry, start, -1).use { src ->
                    val buf = ByteArray(128 * 1024)
                    while (true) {
                        val n = src.read(buf); if (n < 0) break
                        if (primo < 0) primo = (System.nanoTime() - t0) / 1_000_000
                        out.write(buf, 0, n); dati += n
                    }
                }
                out.flush()
            } finally {
                // una riga per richiesta del lettore: da dove, primo byte, quanto e a che velocità
                val ms = (System.nanoTime() - t0) / 1_000_000
                Diario.i("151Video", "da $start (${start * 100 / maxOf(size, 1)}%) primo ${primo}ms, ${dati / 1024} KB in ${ms}ms = ${if (ms > 0) dati / 1024 / ms else 0} MB/s")
            }
        } catch (e: Exception) {
            // il lettore chiude spesso a metà (salta avanti): non è un errore
            if (e !is java.net.SocketException) Diario.w("151Storage", "video locale: ${e.message}")
        }
    }
}
