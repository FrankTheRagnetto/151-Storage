package com.the151universe.storage.pc

import com.the151universe.storage.CloudDrive
import com.the151universe.storage.CloudEntry
import com.the151universe.storage.CloudException
import com.the151universe.storage.CloudTrash
import com.the151universe.storage.TrashItem
import com.the151universe.storage.Trashes
import com.the151universe.storage.Trashinfo
import java.io.File
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Il cestino del computer visto dentro l'app (parità col posto «Trash» del telefono): quello di casa dello
 * standard freedesktop, `$XDG_DATA_HOME/Trash` (di solito `~/.local/share/Trash`), lo stesso di Dolphin e di `gio trash`
 * (`nelCestinoDelSistema`, [DiscoPc.cestina]). `files/<nome>` è la cosa buttata, `info/<nome>.trashinfo` il suo
 * biglietto: `Path=` (percorso pieno, codificato come un URL) e `DeletionDate=` (ora locale, senza fuso).
 * Lo stesso [CloudTrash] del cestino del cloud: così la colonna, il menu (Restore, Delete forever) e EMPTY TRASH
 * del Pannello sono gli stessi. A differenza del cloud qui non si svuota niente da solo: lo fa chi possiede il cestino.
 */
class CestinoSistema(val dir: File = casa()) : CloudTrash {
    private val files get() = File(dir, "files")
    override val machine get() = false

    // buttare si fa altrove (gio trash, che scrive anche il biglietto)
    override fun delete(items: List<CloudEntry>) = throw CloudException("use gio trash", retry = false)

    /** Le voci con biglietto E file, le più recenti prima. Un biglietto senza file (o il contrario) non si mostra. */
    override fun list(): List<TrashItem> {
        val out = ArrayList<TrashItem>()
        for (ti in Trashinfo.biglietti(dir)) {
            val id = Trashinfo.nome(ti)
            val f = File(files, id)
            if (!f.exists() && !java.nio.file.Files.isSymbolicLink(f.toPath())) continue
            val v = Trashinfo.leggi(ti) ?: continue
            val path = v.path
            // un Path relativo è dei cestini in cima a un disco: in quello di casa è sempre pieno, ma non si sa mai
            val orig = if (path.startsWith("/")) path else "/$path"
            val quando = v.quando?.let { data(it) } ?: ti.lastModified()
            out += TrashItem(id, orig.trimEnd('/').substringAfterLast('/').ifEmpty { id }, orig, f.isDirectory, if (f.isDirectory) 0 else f.length(), quando, f.path)
        }
        return out.sortedByDescending { it.deletedAt }
    }

    /** Torna al percorso del biglietto; se il posto è preso, accanto con «-restored-<ms>» come il cestino del cloud. Il percorso nuovo. */
    override fun restore(item: TrashItem): String {
        val dentro = File(files, item.id)
        if (!dentro.exists()) throw CloudException("It isn't in the trash any more", retry = false)
        val voluto = File(item.origRel)
        val cartella = voluto.parentFile ?: throw CloudException("Can't tell where it was", retry = false)
        if (!cartella.isDirectory && !cartella.mkdirs()) throw CloudException("Can't make «${cartella.path}»", retry = false)
        val dove = if (!voluto.exists()) voluto else {
            val n = voluto.name
            val dot = n.lastIndexOf('.').takeIf { it > 0 && !dentro.isDirectory } ?: n.length
            File(cartella, n.substring(0, dot) + "-restored-" + System.currentTimeMillis() + n.substring(dot))
        }
        val ok = dentro.renameTo(dove) || (dentro.copyRecursively(dove) && dentro.deleteRecursively())
        if (!ok) throw CloudException("Couldn't put «${voluto.name}» back", retry = false)
        Trashinfo.via(dir, item.id)
        return dove.path
    }

    /** Per sempre: prima il file, poi il biglietto (al contrario resterebbe un file senza biglietto, invisibile). */
    override fun purge(item: TrashItem) {
        val f = File(files, item.id)
        if (f.exists() && !f.deleteRecursively()) throw CloudException("Couldn't delete «${item.name}»", retry = false)
        Trashinfo.via(dir, item.id)
    }

    companion object {
        /** Il cestino di casa: `$XDG_DATA_HOME/Trash`, se no `~/.local/share/Trash` (come GLib). */
        fun casa(): File = Trashinfo.casa()

        /** Il cestino giusto per un posto: il computer per «This PC», quello dell'app per il cloud. Fuori dal filo dello schermo. */
        fun per(drive: CloudDrive): CloudTrash = if (drive is DiscoPc) CestinoSistema() else Trashes.forDrive(drive)

        /** «2026-12-01T10:20:30» in ora locale (lo standard non mette il fuso); illeggibile = null. */
        fun data(s: String): Long? = try { LocalDateTime.parse(s.take(19)).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli() } catch (_: Exception) { null }
    }
}
