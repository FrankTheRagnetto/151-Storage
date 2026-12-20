package com.the151universe.storage.pc

import com.the151universe.storage.CloudDrive
import com.the151universe.storage.CloudEntry
import com.the151universe.storage.CloudException
import com.the151universe.storage.UploadResult
import com.the151universe.storage.WebDav
import com.the151universe.storage.freeName
import com.the151universe.storage.uriDecode
import java.io.File
import java.io.InputStream
import java.io.RandomAccessFile

/**
 * Un cloud finto su una cartella della casa delle prove, con le regole di [com.the151universe.storage.SftpDrive]: riferimenti
 * alla WebDAV, date al secondo, caricamento in un provvisorio nascosto poi rinomina, MAI sopra un file che c'è
 * (se succede la prova lo vede: [sopra]). [tronca] = i file che arrivano monchi (la rete che cade a metà).
 */
class NubeFinta(val dir: File, private val impronte: Boolean = false) : CloudDrive {
    override val label = "finta"
    override val rootRef = "/"
    /** Ogni tentativo di scrivere sopra un file che c'era: deve restare vuoto. */
    val sopra = ArrayList<String>()
    val tronca = HashSet<String>()

    private fun rel(ref: String) = uriDecode(ref).trim('/')
    private fun f(rel: String) = if (rel.isEmpty()) dir else File(dir, rel)
    private fun voce(rel: String, x: File): CloudEntry {
        val r = rel.trim('/')
        val ref = if (r.isEmpty()) "/" else WebDav.encPath(r).let { if (x.isDirectory) it else it.trimEnd('/') }
        return CloudEntry(ref, r.substringAfterLast('/').ifEmpty { "/" }, x.isDirectory, if (x.isDirectory) -1 else x.length(), x.lastModified() / 1000 * 1000, null, r)
    }

    override fun list(dirRef: String, dirPath: String): List<CloudEntry> {
        val r = rel(dirRef)
        val l = f(r).listFiles() ?: throw CloudException("Not found in the cloud", retry = false)
        return l.filter { !it.name.startsWith('.') }.map { voce(if (r.isEmpty()) it.name else "$r/${it.name}", it) }
            .sortedWith(compareByDescending<CloudEntry> { it.isDir }.thenBy { it.name.lowercase() })
    }

    override fun resolveDir(relPath: String, create: Boolean): String? {
        val r = relPath.trim('/'); val d = f(r)
        if (d.isFile) throw CloudException("«${d.name}» in the cloud is a file, not a folder", retry = false)
        if (!d.isDirectory) { if (!create) return null; d.mkdirs() }
        return if (r.isEmpty()) "/" else WebDav.encPath(r)
    }

    override fun upload(dirRef: String, name: String, size: Long, open: () -> InputStream, progress: (Long) -> Unit, cancelled: () -> Boolean, mtime: Long): UploadResult {
        val d = f(rel(dirRef))
        val st = File(d, name)
        if (st.isFile && st.length() == size) return UploadResult.Skipped(name)
        val nome = freeName(name) { File(d, it).exists() }
        val tmp = File(d, ".$nome.151part")
        open().use { i -> tmp.outputStream().use { o -> i.copyTo(o) } }
        if (tmp.length() != size) { tmp.delete(); return UploadResult.Failed("The cloud received an incomplete file: try again", true) }
        val fin = File(d, nome)
        if (fin.exists()) { sopra += fin.path; tmp.delete(); throw CloudException("A file with the same name appeared in the cloud: try again") }
        if (mtime > 0) tmp.setLastModified(mtime / 1000 * 1000)
        if (!tmp.renameTo(fin)) throw java.io.IOException("rename")
        return UploadResult.Done(nome)
    }

    override fun open(entry: CloudEntry, start: Long, end: Long): InputStream {
        val x = f(rel(entry.ref))
        if (!x.isFile) throw CloudException("Not found in the cloud", retry = false)
        if (x.name in tronca) return x.readBytes().let { it.copyOf(it.size / 2) }.inputStream()
        if (start == 0L && end < 0) return x.inputStream()
        val r = RandomAccessFile(x, "r"); r.seek(start)
        val b = ByteArray(((if (end < 0) r.length() - 1 else end) - start + 1).toInt()); r.readFully(b); r.close()
        return b.inputStream()
    }

    /** [impronte]: l'impronta vera di ogni file, come md5sum sul cloud (Duplicates la vuole); spenta, nessuna (come prima). */
    override fun md5(relPaths: List<String>): Map<String, String>? = if (!impronte) null else relPaths.associateWith { p ->
        java.security.MessageDigest.getInstance("MD5").digest(f(p.trim('/')).readBytes()).joinToString("") { "%02x".format(it) } }

    override fun streamUri(entry: CloudEntry): Pair<String, Map<String, String>>? = null
    override fun check(): String? = null

    override fun rename(e: CloudEntry, newName: String): String {
        val r = rel(e.ref); val x = f(r); val dest = File(x.parentFile, newName)
        if (dest.exists()) { sopra += dest.path; throw CloudException("Something called «$newName» is already there", retry = false) }
        if (!x.renameTo(dest)) throw java.io.IOException("rename")
        return voce(dest.relativeTo(dir).invariantSeparatorsPath, dest).ref
    }

    /** ms di attesa per ogni sposta/copia (il cloud lenta), e il nome del file che non riesce. */
    @Volatile var lento = 0L
    @Volatile var rompi: String? = null
    /** Sposta o copia come il cloud: mai sopra (nome libero), la copia tiene la data. */
    override fun transfer(e: CloudEntry, destDir: String, copy: Boolean): String {
        if (lento > 0) Thread.sleep(lento)
        if (e.name == rompi) throw CloudException("broken on purpose", retry = false)
        val d = f(destDir.trim('/')).apply { mkdirs() }
        val n = freeName(e.name) { File(d, it).exists() }
        val src = f(rel(e.ref)); val dest = File(d, n)
        if (copy) { src.copyRecursively(dest); dest.setLastModified(src.lastModified()) } else if (!src.renameTo(dest)) throw java.io.IOException("move")
        val r = (destDir.trim('/') + "/" + n).trim('/')
        return WebDav.encPath(r).let { if (dest.isDirectory) it else it.trimEnd('/') }
    }
    // le prove scritte prima della lista di dove si giudica giudicano in cartelle qualsiasi: finché una prova non
    // la scrive lei ([com.the151universe.storage.DoveSiGiudica.metti]), qui si giudica in ogni cartella in cima
    override fun readSmall(relPath: String): ByteArray? = f(relPath.trim('/')).takeIf { it.isFile }?.readBytes()
        ?: if (relPath.trim('/') == com.the151universe.storage.DoveSiGiudica.REMOTE)
            org.json.JSONObject().put("sort", org.json.JSONArray((dir.listFiles() ?: emptyArray()).filter { it.isDirectory && !it.name.startsWith(".") }.map { it.name })).toString().toByteArray()
        else null
    override fun putSmall(relPath: String, bytes: ByteArray) { f(relPath.trim('/')).apply { parentFile.mkdirs(); writeBytes(bytes) } }

    override fun moveTo(e: CloudEntry, destDir: String, name: String) {
        val d = f(destDir.trim('/')).apply { mkdirs() }; val dest = File(d, name)
        if (dest.exists()) { sopra += dest.path; throw CloudException("Something called «$name» is already there", retry = false) }
        if (!f(rel(e.ref)).renameTo(dest)) throw java.io.IOException("move")
    }

    override fun deletePath(relPath: String, isDir: Boolean) { f(relPath.trim('/')).deleteRecursively() }
    override val knowsInfo get() = true
    override fun info(ref: String): CloudEntry? { val r = rel(ref); return f(r).takeIf { it.exists() }?.let { voce(r, it) } }
}
