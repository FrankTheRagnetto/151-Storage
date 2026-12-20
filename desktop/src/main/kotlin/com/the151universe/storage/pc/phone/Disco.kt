package com.the151universe.storage.pc

import com.the151universe.storage.CloudDrive
import com.the151universe.storage.CloudEntry
import com.the151universe.storage.CloudException
import com.the151universe.storage.UploadResult
import com.the151universe.storage.freeName
import java.io.File
import java.io.InputStream
import java.io.RandomAccessFile

/**
 * Le cartelle del PC viste come un cloud («This PC» = «Phone» del telefono): così la stessa finestra del Cloud
 * le sfoglia con gli stessi gesti. Qui ref e percorso sono il percorso PIENO del file (le stelle «pc:/home/…» non si
 * confondono con quelle del cloud). Il cestino è quello del computer (`gio trash`), non quello dell'app.
 */
class DiscoPc(val casa: File) : CloudDrive {
    override val label = "This PC"
    override val rootRef: String = casa.path

    private fun voce(f: File) = CloudEntry(f.path, f.name, f.isDirectory, if (f.isDirectory) -1 else f.length(), f.lastModified(), null, f.path)

    override fun list(dirRef: String, dirPath: String): List<CloudEntry> {
        val d = File(dirRef)
        val l = d.listFiles() ?: throw CloudException("Can't open «${d.name}»", retry = false)
        return l.map { voce(it) }.sortedWith(compareBy<CloudEntry> { !it.isDir }.thenBy { it.name.lowercase() })
    }
    override fun resolveDir(relPath: String, create: Boolean): String? {
        val d = if (relPath.startsWith("/")) File(relPath) else File(casa, relPath)
        if (!d.isDirectory && create) d.mkdirs()
        return d.takeIf { it.isDirectory }?.path
    }
    override fun open(entry: CloudEntry, start: Long, end: Long): InputStream {
        val f = File(entry.ref)
        if (start == 0L && end < 0) return f.inputStream()
        val r = RandomAccessFile(f, "r"); r.seek(start)
        val last = if (end < 0) r.length() - 1 else end
        var left = last - start + 1
        return object : InputStream() {
            override fun read(): Int = if (left <= 0) -1 else r.read().also { if (it >= 0) left-- }
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (left <= 0) return -1
                return r.read(b, off, minOf(len.toLong(), left).toInt()).also { if (it > 0) left -= it }
            }
            override fun close() = r.close()
        }
    }
    override fun streamUri(entry: CloudEntry): Pair<String, Map<String, String>>? = entry.ref to emptyMap()
    override fun check(): String? = if (casa.isDirectory) null else "No home folder"
    override fun rename(e: CloudEntry, newName: String): String {
        val f = File(e.ref); val dest = File(f.parentFile, newName.trim().replace('/', '-'))
        if (dest.exists()) throw CloudException("«${dest.name}» is already there", retry = false)
        if (!f.renameTo(dest)) throw CloudException("Can't rename «${f.name}»", retry = false)
        return dest.path
    }
    override fun transfer(e: CloudEntry, destDir: String, copy: Boolean): String {
        val f = File(e.ref); val dir = File(resolveDir(destDir, true)!!)
        if (f.isDirectory && (dir == f || dir.path.startsWith(f.path + "/"))) throw CloudException("A folder can't go inside itself", retry = false)
        val dest = File(dir, freeName(f.name) { File(dir, it).exists() })
        // la copia tiene l'orologio del file (copyRecursively lo azzera a «adesso»: un PNG del 2015 senza
        // EXIF né data nel nome mostrava oggi e finiva primo in Newest)
        fun tieniOrologio(da: File, a: File) {
            if (da.isDirectory) a.walkBottomUp().forEach { d -> File(da, d.relativeTo(a).path).takeIf { it.exists() }?.let { d.setLastModified(it.lastModified()) } }
            else a.setLastModified(da.lastModified())
        }
        if (copy) { f.copyRecursively(dest); tieniOrologio(f, dest) }
        else if (!f.renameTo(dest)) { f.copyRecursively(dest); tieniOrologio(f, dest); f.deleteRecursively() }
        return dest.path
    }
    override fun readSmall(relPath: String): ByteArray? = null
    override fun putSmall(relPath: String, bytes: ByteArray) = throw CloudException("not here", retry = false)
    override fun moveTo(e: CloudEntry, destDir: String, name: String) { transfer(e, destDir, false) }
    override fun deletePath(relPath: String, isDir: Boolean) = throw CloudException("use the trash", retry = false)
    override fun upload(dirRef: String, name: String, size: Long, open: () -> InputStream, progress: (Long) -> Unit, cancelled: () -> Boolean, mtime: Long) = UploadResult.Cancelled
    override val knowsInfo get() = true
    override fun info(ref: String): CloudEntry? = File(ref).takeIf { it.exists() }?.let { voce(it) }

    /** Nel cestino del computer (si recupera dal cestino di Dolphin). Torna quanti non sono andati. */
    /** i ref NON riusciti (prima tornava solo il conto: una che falliva toglieva l'Undo anche alle riuscite). */
    fun cestina(voci: List<CloudEntry>): List<String> = voci.mapNotNull { e ->
        e.ref.takeIf { try { ProcessBuilder("gio", "trash", "--", e.ref).redirectErrorStream(true).start().waitFor() != 0 } catch (_: Exception) { true } }
    }

    /** «Everywhere» del PC, come la ricerca del telefono in tutto il telefono: i nomi che contengono [q] in tutta la casa, senza le cartelle nascoste. */
    fun cerca(q: String, max: Int = 2000): List<CloudEntry> {
        val out = ArrayList<CloudEntry>(); val qq = q.trim().lowercase()
        if (qq.isEmpty()) return out
        casa.walkTopDown().onEnter { it == casa || !it.name.startsWith(".") }.forEach { f ->
            if (out.size < max && f != casa && !f.name.startsWith(".") && f.name.lowercase().contains(qq)) out += voce(f)
        }
        return out
    }

    /** I posti di sempre nella colonna a sinistra, solo quelli che ci sono. */
    fun posti(): List<Pair<String, String>> = listOf("Desktop", "Documents", "Downloads", "Pictures", "Videos", "Music", "Screenshots")
        .map { File(casa, it) }.filter { it.isDirectory }.map { it.path to it.name.uppercase() }
}

/**
 * «Undo» dopo il cestino del computer: le voci buttate tornano al loro posto (a mano, come dice lo standard). Fra più copie dello
 * stesso percorso nel cestino si rimette la più recente (`DeletionDate` del biglietto .trashinfo, standard freedesktop).
 */
object CestinoPc {
    private val info get() = File(com.the151universe.storage.Trashinfo.casa(), "info")

    /** Il nome nel cestino per ogni percorso, il più recente. */
    fun nomi(percorsi: Collection<String>): Map<String, String> {
        val voglio = percorsi.toSet(); val out = HashMap<String, Pair<String, String>>()
        for (f in com.the151universe.storage.Trashinfo.biglietti(info.parentFile)) {
            val v = com.the151universe.storage.Trashinfo.leggi(f) ?: continue
            val p = v.path
            if (p !in voglio) continue
            val d = v.quando ?: ""
            if (out[p]?.second?.let { it < d } != false) out[p] = v.nome to d
        }
        return out.mapValues { it.value.first }
    }

    /** Rimette a mano, come dice lo standard: il file da Trash/files al suo Path, poi via il biglietto (gio --restore vuole gvfs). */
    fun rimetti(percorsi: List<String>): String {
        val n = nomi(percorsi)
        val no = percorsi.count { p ->
            val nome = n[p] ?: return@count true
            val dentro = File(info.parentFile, "files/$nome"); val dove = File(p)
            if (!dentro.exists() || dove.exists()) return@count true      // mai sopra un file che c'è già
            dove.parentFile?.mkdirs()
            val ok = dentro.renameTo(dove) || (dentro.copyRecursively(dove) && dentro.deleteRecursively())
            if (ok) com.the151universe.storage.Trashinfo.via(info.parentFile, nome)
            !ok
        }
        return if (no == 0) "Back where it was" else "Couldn't restore $no"
    }
}
