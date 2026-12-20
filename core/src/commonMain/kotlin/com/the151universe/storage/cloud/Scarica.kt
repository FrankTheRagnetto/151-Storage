package com.the151universe.storage

import java.io.File
import java.io.IOException

/** Un file del cloud sul disco, uguale sul telefono e sul PC: un download si guadagna il nome. */
object Scarica {
    /** I due guai dello scarico stesso (non della rete): il testo è già quello da dire. */
    class Guaio(msg: String) : IOException(msg)

    /**
     * #cc13 (b2) lo scarico UNICO di telefono e PC (prima tre copie: questa, `Cloud.fetch`, la copia «Sul telefono»):
     * `.part` accanto, dimensione controllata, data del cloud, poi rinomina; il `.part` non resta mai. Errore = eccezione:
     * [CloudException] o IOException dalla rete, [Guaio] «arrived incomplete» / «can't be written».
     * Le differenze di chi chiama, tenute com'erano:
     *  - [chiediData]: voce senza data (le liste: Random, Oggi) → la si chiede al cloud; il visore e «Sul telefono» no;
     *  - [dataDopo]: la data si mette DOPO la rinomina (la copia «Sul telefono»), se no sul `.part` prima;
     *  - [riprova]: rinomina che non va → via il file di prima e una seconda volta (la copia «Sul telefono»).
     */
    fun file(drive: CloudDrive, e: CloudEntry, f: File, progress: (Int) -> Unit = {}, chiediData: Boolean = true,
             dataDopo: Boolean = false, riprova: Boolean = false) {
        f.parentFile?.mkdirs()
        val part = File(f.parentFile, f.name + ".part")
        try {
            var got = 0L
            var lastPct = -1
            drive.open(e).use { input ->
                part.outputStream().use { out ->
                    val buf = ByteArray(128 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        got += n
                        val pct = if (e.size > 0) (got * 100 / e.size).toInt() else 0
                        if (pct != lastPct) { lastPct = pct; progress(pct) }
                    }
                }
            }
            if (e.size >= 0 && got != e.size) throw Guaio("arrived incomplete")
            // la data del file del cloud, mai «oggi»; dalle liste (Random, Oggi) la voce non ce l'ha: si chiede
            val t = if (e.mtime > 0) e.mtime else if (chiediData) try { drive.info(e.ref)?.mtime ?: 0L } catch (_: Exception) { 0L } else 0L
            if (t > 0 && !dataDopo) part.setLastModified(t)
            if (!part.renameTo(f) && !(riprova && run { f.delete(); part.renameTo(f) })) throw Guaio("can't be written")
            if (t > 0 && dataDopo) f.setLastModified(t)
        } finally { part.delete() }
    }

    /** [file] per chi vuole le parole: null = fatto, se no il motivo da dire. */
    fun inFile(drive: CloudDrive, e: CloudEntry, f: File, progress: (Int) -> Unit = {}): String? = try {
        file(drive, e, f, progress); null
    } catch (x: CloudException) { x.message } catch (x: Guaio) { x.message } catch (x: IOException) { WebDav.netMessage(x) }

    /**
     * I file scelti dentro [dir], con un nome libero se c'è già (« (1)»); torna (riusciti, ultimo errore). [insieme] alla
     * volta (PC 01/12: uno alla volta 22 file 246 MB = 20,4 s, 12 MB/s; la linea ne regge di più su più canali).
     * I nomi si scelgono prima, in ordine, così due file uguali non prendono lo stesso nome.
     */
    fun inCartella(drive: CloudDrive, items: List<CloudEntry>, dir: File, insieme: Int = 1, dopo: (File) -> Unit = {}): Pair<Int, String?> {
        val presi = HashSet<String>()
        val lavori = items.filter { !it.isDir }.map { e -> e to File(dir, freeName(e.name) { File(dir, it).exists() || it in presi }.also { presi += it }) }
        val ok = java.util.concurrent.atomic.AtomicInteger(); var err: String? = null
        val pool = java.util.concurrent.Executors.newFixedThreadPool(insieme.coerceIn(1, 4))
        try {
            lavori.map { (e, t) -> pool.submit { val r = inFile(drive, e, t); if (r == null) { ok.incrementAndGet(); synchronized(presi) { dopo(t) } } else err = r } }.forEach { it.get() }
        } finally { pool.shutdown() }
        return ok.get() to err
    }
}
