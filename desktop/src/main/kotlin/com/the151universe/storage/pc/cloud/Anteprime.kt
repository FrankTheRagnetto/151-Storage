package com.the151universe.storage.pc

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import com.the151universe.storage.CloudDrive
import com.the151universe.storage.CloudEntry
import org.jetbrains.skia.Image
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.LinkedBlockingDeque
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * Anteprime delle foto e dei video del cloud sul PC, come il telefono (`CloudThumbs`): le fa il PC, 512 px, nella
 * sua cache; lassù niente. Le fa `ffmpeg` leggendo dal cloud solo i pezzi che servono (indirizzo di `streamUri`).
 * Quattro alla volta: il cloud regge 10 collegamenti per account, il telefono ne usa altri.
 */
object Anteprime {
    val cartella: File = File(System.getenv("XDG_CACHE_HOME")?.takeIf { it.isNotBlank() } ?: (System.getProperty("user.home") + "/.cache"), "151-storage/cloud-thumbs")
    private val freno = Semaphore(4)
    private val fallite: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /**
     * In memoria fino a [TETTO] byte, le meno guardate escono per prime, alla misura della cella (lato corto [LATO]).
     * Prima: una mappa senza fine con le anteprime a 768 px (1,7 MB l'una) → 10 000 foto scorse = ~17 GB.
     */
    private const val TETTO = 320L * 1024 * 1024
    private const val LATO = 320
    private val memoria = object : java.util.LinkedHashMap<String, ImageBitmap>(256, 0.75f, true) {
        var byte = 0L
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>?): Boolean {
            if (byte <= TETTO || eldest == null) return false
            byte -= peso(eldest.value); return true
        }
    }
    private fun peso(i: ImageBitmap) = i.width.toLong() * i.height * 4
    private fun ricorda(k: String, i: ImageBitmap) = synchronized(memoria) { if (!memoria.containsKey(k)) memoria.byte += peso(i); memoria[k] = i }
    fun inMemoriaChiave(k: String): ImageBitmap? = synchronized(memoria) { memoria[k] }
    /** Le ultime [quante] guardate (le più recenti in fondo), per farle salire sulla scheda video ([SalitaGpu]). */
    fun ultimeInMemoria(quante: Int): List<ImageBitmap> = synchronized(memoria) { memoria.values.toList().takeLast(quante) }
    /** Per le prove e i banchi: niente in memoria, nessuna fallita (come un'app appena aperta). */
    fun dimenticaMemoria() { synchronized(memoria) { memoria.clear(); memoria.byte = 0 }; fallite.clear() }
    /** Byte in memoria adesso (per le prove e il banco). */
    fun byteInMemoria(): Long = synchronized(memoria) { memoria.byte }

    /** Dal disco alla misura della cella: più grande non si vede, occupa solo memoria. */
    fun piccola(byteJpg: ByteArray, lato: Int = LATO): ImageBitmap {
        val img = Image.makeFromEncoded(byteJpg)
        val corto = minOf(img.width, img.height)
        if (corto <= lato * 1.15f) return img.toComposeImageBitmap()
        val k = lato.toFloat() / corto
        val w = maxOf(1, (img.width * k).toInt()); val h = maxOf(1, (img.height * k).toInt())
        val s = org.jetbrains.skia.Surface.makeRasterN32Premul(w, h)
        s.canvas.drawImageRect(img, org.jetbrains.skia.Rect.makeWH(img.width.toFloat(), img.height.toFloat()), org.jetbrains.skia.Rect.makeWH(w.toFloat(), h.toFloat()),
            org.jetbrains.skia.SamplingMode.LINEAR, null, true)
        return s.makeImageSnapshot().toComposeImageBitmap().also { s.close(); img.close() }
    }

    // ---- la coda: l'ultima chiesta è la prima servita, e chi esce dallo schermo esce dalla coda.
    // Prima ogni cella passata scorrendo restava in fila (un filo IO bloccato a testa): le celle in vista aspettavano
    // dietro centinaia di anteprime che nessuno guardava più («JPG» vuote, film del banco 01/12).
    private class Richiesta(val drive: CloudDrive, val e: CloudEntry, val fatto: (ImageBitmap?) -> Unit) { @Volatile var via = false }
    private val codaPc = LinkedBlockingDeque<Richiesta>()
    private val codaCloud = LinkedBlockingDeque<Richiesta>()
    private fun operai(coda: LinkedBlockingDeque<Richiesta>, quanti: Int, nome: String) = repeat(quanti) { i ->
        Thread({
            while (true) {
                val r = try { coda.takeFirst() } catch (_: InterruptedException) { return@Thread }
                if (r.via) continue
                val b = try { prendi(r.drive, r.e) } catch (_: Throwable) { null }
                r.fatto(b)
            }
        }, "anteprime-$nome-$i").apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 1; start() }
    }
    // sul PC i file sono qui: più operai (vips ~55 ms a foto); il cloud resta a 4 (il cloud regge 10 collegamenti)
    init { operai(codaPc, 6, "pc"); operai(codaCloud, 4, "cloud") }

    /** L'anteprima per una cella: subito se in memoria, se no in coda davanti a tutte; annullata se la cella sparisce. */
    suspend fun chiedi(drive: CloudDrive, e: CloudEntry): ImageBitmap? {
        inMemoriaChiave(chiave(e))?.let { return it }
        return suspendCancellableCoroutine { c ->
            val r = Richiesta(drive, e) { b -> if (c.isActive) c.resume(b) }
            val coda = if (drive is DiscoPc) codaPc else codaCloud
            coda.addFirst(r)
            c.invokeOnCancellation { r.via = true; coda.remove(r) }
        }
    }

    /** Stesso file lassù = stessa anteprima: percorso, peso e data (spostato o cambiato → nuova). */
    fun chiave(e: CloudEntry): String = MessageDigest.getInstance("SHA-1").digest("${e.path}|${e.size}|${e.mtime}".toByteArray())
        .joinToString("") { "%02x".format(it) }.take(20)

    fun inMemoria(e: CloudEntry): ImageBitmap? = inMemoriaChiave(chiave(e))

    /** L'anteprima (dal disco o fatta adesso); null se non si può fare. Da chiamare fuori dal filo dello schermo. */
    fun prendi(drive: CloudDrive, e: CloudEntry): ImageBitmap? {
        val k = chiave(e)
        inMemoriaChiave(k)?.let { return it }
        if (k in fallite) return null
        val f = File(cartella, "$k.jpg")
        if (!f.isFile && drive !is DiscoPc) daLassu(drive, e, f)
        if (!f.isFile) {
            freno.acquire()
            try { if (!f.isFile && !fai(drive, e, f)) { fallite += k; return null } } finally { freno.release() }
            if (drive !is DiscoPc) condividi(drive, e, f)
        }
        return try { piccola(f.readBytes()).also { ricorda(k, it) } } catch (_: Exception) { null }
    }

    /**
     * Media del PC: le anteprime che mancano sul disco, fatte in sottofondo una alla volta e solo quando nessuna cella le
     * aspetta: la seconda volta 10 000 foto scorrono già piene. Una lista nuova sostituisce la vecchia.
     */
    fun preparaTutte(drive: CloudDrive, l: List<CloudEntry>) {
        val g = fondoGiro.incrementAndGet()
        val da = l.filter { !it.isDir && com.the151universe.storage.Tipi.isMedia(it.name) }
        if (da.isEmpty()) return
        Thread({
            inFondo.set(true)
            for (e in da) {
                if (fondoGiro.get() != g) return@Thread
                while (codaPc.isNotEmpty() || codaCloud.isNotEmpty()) { Thread.sleep(150); if (fondoGiro.get() != g) return@Thread }
                val k = chiave(e)
                if (k in fallite || File(cartella, "$k.jpg").isFile) continue
                try { freno.acquire(); try { if (!File(cartella, "$k.jpg").isFile && !fai(drive, e, File(cartella, "$k.jpg"))) fallite += k } finally { freno.release() } } catch (_: Exception) {}
            }
        }, "anteprime-fondo").apply { isDaemon = true; priority = Thread.MIN_PRIORITY; start() }
    }
    private val fondoGiro = java.util.concurrent.atomic.AtomicInteger()
    private val inFondo = ThreadLocal.withInitial { false }

    /**
     * Il travaso (idea di): le anteprime che un altro apparecchio ha già messo lassù
     * ([AnteprimeComuni]) scendono TUTTE sul disco del PC, dietro, una alla volta, cedendo il passo alle celle a
     * schermo: Random day e Oggi si aprono pieni dal disco invece di rifare col cloud ciò che il telefono ha già
     * fatto (misurato 03/12: 21.224 anteprime su 25.031 mancavano, un Random day mediano era vuoto all'86%).
     * Scarica solo ciò che lassù c'è (~30 KB l'una): quelle che mancano anche lassù restano al giro delle celle.
     */
    fun portaCondivise(drive: CloudDrive, voci: List<CloudEntry>) {
        val g = giroTravaso.incrementAndGet()
        if (voci.isEmpty()) return
        Thread({
            var scese = 0
            for (e in voci) {
                if (giroTravaso.get() != g) break
                while (codaPc.isNotEmpty() || codaCloud.isNotEmpty()) { Thread.sleep(150); if (giroTravaso.get() != g) return@Thread }
                if (e.isDir || !com.the151universe.storage.Tipi.isMedia(e.name)) continue
                val k = chiave(e)
                if (k in fallite) continue
                val f = File(cartella, "$k.jpg")
                if (f.isFile) continue
                try { daLassu(drive, e, f); if (f.isFile && ++scese % 100 == 0) salvaDate() } catch (_: Exception) {}
            }
            salvaDate()
            System.err.println("travaso: $scese anteprime prese lassù (${voci.size} guardate)")
        }, "anteprime-travaso").apply { isDaemon = true; priority = Thread.MIN_PRIORITY; start() }
    }
    private val giroTravaso = java.util.concurrent.atomic.AtomicInteger()

    // ---- condivise fra PC e telefoni (punto 4, regola nel core: AnteprimeComuni). Le prove spostano la cartella
    // lassù con STORAGE_ANTEPRIME_LASSU (una cartella di prova), mai sulla radice delil cloud.
    init { System.getenv("STORAGE_ANTEPRIME_LASSU")?.takeIf { it.isNotBlank() }?.let { com.the151universe.storage.AnteprimeComuni.radice = it } }

    /** L'anteprima che un altro apparecchio ha già fatto: sul disco del PC, con la data e la durata che lui ha letto. */
    private fun daLassu(drive: CloudDrive, e: CloudEntry, f: File) {
        val c = com.the151universe.storage.AnteprimeComuni
        val jpg = c.prendi(drive, e) ?: return
        if (try { Image.makeFromEncoded(jpg).width <= 0 } catch (_: Exception) { true }) { c.rotta(e); return }
        cartella.mkdirs()
        val part = File(cartella, f.name + ".part.jpg"); part.writeBytes(jpg)
        if (!part.renameTo(f)) { part.delete(); return }
        val (data, durata) = c.note(jpg)
        data?.let { try { com.the151universe.storage.CloudList.note(Lista.casa, e, it) } catch (_: Exception) {} }
        durata?.takeIf { it > 0 }?.let { Durate.metti(chiave(e), it) }
    }

    private val sale = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "anteprime-sale").apply { isDaemon = true; priority = Thread.MIN_PRIORITY } }
    /** Fatta qui: sale lassù per gli altri (dietro, una alla volta, mai sopra), alla misura comune. */
    private fun condividi(drive: CloudDrive, e: CloudEntry, f: File) = sale.execute {
        try {
            val c = com.the151universe.storage.AnteprimeComuni
            val b = f.readBytes()
            val img = Image.makeFromEncoded(b)
            val lungo = maxOf(img.width, img.height)
            val jpg = if (lungo <= c.LATO * 1.1f) b else {
                val k = c.LATO.toFloat() / lungo
                val s = org.jetbrains.skia.Surface.makeRasterN32Premul(maxOf(1, (img.width * k).toInt()), maxOf(1, (img.height * k).toInt()))
                s.canvas.drawImageRect(img, org.jetbrains.skia.Rect.makeWH(img.width.toFloat(), img.height.toFloat()),
                    org.jetbrains.skia.Rect.makeWH(s.width.toFloat(), s.height.toFloat()), org.jetbrains.skia.SamplingMode.LINEAR, null, true)
                s.makeImageSnapshot().encodeToData(org.jetbrains.skia.EncodedImageFormat.JPEG, 86)?.bytes ?: return@execute
            }
            val data = try { com.the151universe.storage.CloudList.embedded(Lista.casa, e.path, e.size) } catch (_: Exception) { null }
            c.metti(drive, e, c.conNote(jpg, data, Durate.di(chiave(e))))
        } catch (_: Exception) {}
    }

    /** L'anteprima intera dal disco (768 px), per chi la mostra in grande (visore, Sorter) prima del file vero. */
    fun grande(drive: CloudDrive, e: CloudEntry): ImageBitmap? {
        prendi(drive, e) ?: return null
        return try { Image.makeFromEncoded(File(cartella, chiave(e) + ".jpg").readBytes()).toComposeImageBitmap() } catch (_: Exception) { null }
    }

    /** Come [grande] ma SOLO da memoria o disco, mai fatta adesso: il visore di un video non deve accendere
     *  un ffmpeg via rete mentre mpv sta già leggendo lo stesso video (si rubavano i canali verso il cloud). */
    fun giaPronta(e: CloudEntry): ImageBitmap? {
        inMemoriaChiave(chiave(e))?.let { return it }
        val f = File(cartella, chiave(e) + ".jpg")
        return if (f.isFile) try { Image.makeFromEncoded(f.readBytes()).toComposeImageBitmap() } catch (_: Exception) { null } else null
    }

    private val note = java.util.concurrent.atomic.AtomicInteger()

    private fun fai(drive: CloudDrive, e: CloudEntry, f: File): Boolean {
        cartella.mkdirs()
        val video = com.the151universe.storage.mimePerNome(e.name).startsWith("video/")
        if (!video && vips) foto(drive, e, f)?.let { return it }
        val url = drive.streamUri(e)?.first ?: return false
        val part = File(cartella, f.name + ".part.jpg")
        // «info» per leggere la durata che ffmpeg dice aprendo il video: nessuna richiesta in più al cloud
        val cmd = mutableListOf("ffmpeg", "-nostdin", "-hide_banner", "-loglevel", "info", "-y")
        if (video) cmd += listOf("-ss", "1")
        cmd += listOf("-i", url, "-frames:v", "1", "-vf", "scale='if(gt(iw,ih),-2,512)':'if(gt(iw,ih),512,-2)'", "-q:v", "4", part.path)
        return esegui(cmd, part, f) { out -> if (video) durataDa(out)?.let { Durate.metti(chiave(e), it) } }
    }

    /** vips c'è? (fa HEIC, gira le foto come dice l'EXIF); senza si resta con ffmpeg. */
    private val vips: Boolean by lazy { try { ProcessBuilder("vipsthumbnail", "--version").redirectErrorStream(true).start().waitFor() == 0 } catch (_: Exception) { false } }

    /**
     * Una foto: scaricata intera in un provvisorio (pochi MB), anteprima con vips, e intanto la data di scatto letta
     * DENTRO il file, come fa il telefono mentre fa l'anteprima (`CloudList.note`): Oggi e Random sul PC si allineano.
     * null = non è andata, si prova con ffmpeg.
     */
    private fun foto(drive: CloudDrive, e: CloudEntry, f: File): Boolean? {
        if (drive is DiscoPc) return esegui(listOf("vipsthumbnail", e.ref, "-s", "768x768", "-o", File(cartella, f.name + ".part.jpg").path + "[Q=85]"), File(cartella, f.name + ".part.jpg"), f).takeIf { it }
        val tmp = File(cartella, f.name + ".src." + e.name.substringAfterLast('.', "img"))
        try {
            var got = 0L
            drive.open(e).use { i -> tmp.outputStream().use { o -> got = i.copyTo(o, 256 * 1024) } }
            if (e.size >= 0 && got != e.size) return null
            try {
                com.the151universe.storage.CloudList.note(Lista.casa, e, com.the151universe.storage.CloudList.fileDate(tmp))
                if (note.incrementAndGet() % 25 == 0) com.the151universe.storage.CloudList.saveDates(Lista.casa)
            } catch (_: Exception) {}
            val part = File(cartella, f.name + ".part.jpg")
            return esegui(listOf("vipsthumbnail", tmp.path, "-s", "768x768", "-o", part.path + "[Q=85]"), part, f).takeIf { it }
        } catch (_: Exception) { return null } finally { tmp.delete() }
    }

    private val chieste: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** La durata di un video che ha già l'anteprima (fatta prima che il PC leggesse le durate): ffprobe, una volta. */
    fun durata(drive: CloudDrive, e: CloudEntry): Long? {
        val k = chiave(e)
        Durate.di(k)?.let { return it }
        if (!chieste.add(k)) return null
        val url = drive.streamUri(e)?.first ?: return null
        freno.acquire()
        return try {
            val p = ProcessBuilder("ffprobe", "-v", "error", "-show_entries", "format=duration", "-of", "default=nw=1:nk=1", url).redirectErrorStream(true).start()
            val out = p.inputStream.bufferedReader().readText().trim()
            if (!p.waitFor(30, TimeUnit.SECONDS)) { p.destroyForcibly(); null }
            else out.toDoubleOrNull()?.let { (it * 1000).toLong() }?.also { Durate.metti(k, it) }
        } catch (_: Exception) { null } finally { freno.release() }
    }

    /** Le date lette finora, sul disco (all'uscita e ogni 25). */
    fun salvaDate() = try { com.the151universe.storage.CloudList.saveDates(Lista.casa) } catch (_: Exception) {}

    private fun esegui(cmd: List<String>, part: File, f: File, leggi: ((String) -> Unit)? = null): Boolean = try {
        // dal sottofondo i programmi girano col minimo del processore: lo schermo non perde fotogrammi
        val pb = ProcessBuilder(if (inFondo.get()) listOf("nice", "-n", "19") + cmd else cmd).redirectErrorStream(true)
        if (leggi == null) pb.redirectOutput(ProcessBuilder.Redirect.DISCARD)
        val p = pb.start()
        // l'uscita si legge mentre gira (un tubo pieno fermerebbe ffmpeg); poche righe
        val testo = if (leggi != null) StringBuilder().also { sb -> Thread { try { p.inputStream.bufferedReader().forEachLine { if (sb.length < 20_000) sb.append(it).append('\n') } } catch (_: Exception) {} }.apply { isDaemon = true; start() } } else null
        if (!p.waitFor(60, TimeUnit.SECONDS)) { p.destroyForcibly(); part.delete(); false }
        // un'anteprima si guadagna il nome: uscita 0 E un file vero, poi rinomina
        else if (p.exitValue() != 0 || part.length() < 100) { part.delete(); false }
        else { Thread.sleep(20); testo?.let { t -> try { leggi?.invoke(synchronized(t) { t.toString() }) } catch (_: Exception) {} }; part.renameTo(f) }
    } catch (_: Exception) { part.delete(); false }
}

/** «Duration: 00:03:00.04» di ffmpeg → millisecondi; null se non c'è (o «N/A»). */
fun durataDa(out: String): Long? = Regex("""Duration: (\d+):(\d{2}):(\d{2})(?:\.(\d+))?""").find(out)?.groupValues?.let { g ->
    (g[1].toLong() * 3600 + g[2].toLong() * 60 + g[3].toLong()) * 1000 + (g[4].padEnd(3, '0').take(3).toLongOrNull() ?: 0)
}

/** «3:00», «1:02:05», come il bollino dei video del telefono. */
fun durataTesto(ms: Long): String {
    val s = ms / 1000; val h = s / 3600; val m = s % 3600 / 60; val ss = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, ss) else "%d:%02d".format(m, ss)
}

/** Le durate dei video, per chiave d'anteprima (come `VideoLength` del telefono), in `durate.json` nella cache del PC. */
object Durate {
    private val file get() = File(Anteprime.cartella, "durate.json")
    private val m: java.util.concurrent.ConcurrentHashMap<String, Long> by lazy {
        java.util.concurrent.ConcurrentHashMap<String, Long>().also { map ->
            try { val o = org.json.JSONObject(file.readText()); for (k in o.keys()) map[k] = o.getLong(k) } catch (_: Exception) {}
        }
    }
    fun di(chiave: String): Long? = m[chiave]
    fun metti(chiave: String, ms: Long) {
        m[chiave] = ms
        synchronized(this) { try { Casa.scriviAtomico(file, org.json.JSONObject(m as Map<*, *>).toString()) } catch (_: Exception) {} }
    }
}
