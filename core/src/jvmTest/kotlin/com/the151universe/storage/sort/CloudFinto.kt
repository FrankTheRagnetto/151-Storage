package com.the151universe.storage.sort

import com.the151universe.storage.CloudDrive
import com.the151universe.storage.CloudEntry
import com.the151universe.storage.CloudException
import com.the151universe.storage.TreeListing
import com.the151universe.storage.UploadResult
import com.the151universe.storage.WebDav
import com.the151universe.storage.freeName
import com.the151universe.storage.uriDecode
import java.io.File
import java.io.InputStream
import java.io.RandomAccessFile

/**
 * Un cloud finto su una cartella della casa delle prove, con le regole di `SftpDrive`: riferimenti alla WebDAV, date al
 * secondo, caricamento nascosto poi rinomina, MAI sopra un file che c'è ([sopra] lo registra e deve restare vuoto).
 * [tronca] = file che arrivano a metà (la rete che cade); [conLista] = risponde a `listAll` (come il cloud) o no.
 */
class CloudFinto(val dir: File, private val conLista: Boolean = false) : CloudDrive {
    override val label = "finto"
    override val rootRef = "/"
    val sopra = ArrayList<String>()
    val tronca = HashSet<String>()
    var letture = 0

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
    }

    override fun listAll(relRoot: String): TreeListing? {
        if (!conLista) return null
        val d = f(relRoot.trim('/')); if (!d.isDirectory) return null
        val out = d.walkTopDown().onEnter { it == d || !it.name.startsWith('.') }.filter { it != d && !it.name.startsWith('.') }
            .map { voce(it.relativeTo(dir).invariantSeparatorsPath, it) }.toList()
        return TreeListing(out, true)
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
        letture++
        val x = f(rel(entry.ref))
        if (!x.isFile) throw CloudException("Not found in the cloud", retry = false)
        if (x.name in tronca) return x.readBytes().let { it.copyOf(it.size / 2) }.inputStream()
        if (start == 0L && end < 0) return x.inputStream()
        val r = RandomAccessFile(x, "r"); r.seek(start)
        val b = ByteArray(((if (end < 0) r.length() - 1 else end) - start + 1).toInt()); r.readFully(b); r.close()
        return b.inputStream()
    }

    override fun streamUri(entry: CloudEntry): Pair<String, Map<String, String>>? = null
    override fun check(): String? = null
    override fun rename(e: CloudEntry, newName: String): String = throw CloudException("not in the fake", retry = false)
    override fun transfer(e: CloudEntry, destDir: String, copy: Boolean): String = throw CloudException("not in the fake", retry = false)
    override fun readSmall(relPath: String): ByteArray? = f(relPath.trim('/')).takeIf { it.isFile }?.readBytes()
    override fun putSmall(relPath: String, bytes: ByteArray) { f(relPath.trim('/')).apply { parentFile.mkdirs(); writeBytes(bytes) } }

    override fun moveTo(e: CloudEntry, destDir: String, name: String) {
        val d = f(destDir.trim('/')).apply { mkdirs() }; val dest = File(d, name)
        if (dest.exists()) { sopra += dest.path; throw CloudException("Something called «$name» is already there", retry = false) }
        if (!f(rel(e.ref)).renameTo(dest)) throw java.io.IOException("move")
    }

    override fun deletePath(relPath: String, isDir: Boolean) { f(relPath.trim('/')).deleteRecursively() }
    override val knowsInfo get() = true
    override fun info(ref: String): CloudEntry? { val r = rel(ref); return f(r).takeIf { it.exists() }?.let { voce(r, it) } }
    override fun setMtime(ref: String, mtime: Long): Boolean { val x = f(rel(ref)); if (!x.isFile) throw CloudException("Not found in the cloud", retry = false); return x.setLastModified(mtime / 1000 * 1000) }
}
