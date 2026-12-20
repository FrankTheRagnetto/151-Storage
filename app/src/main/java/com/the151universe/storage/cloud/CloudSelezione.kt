package com.the151universe.storage

import android.net.Uri
import android.widget.Toast
import com.google.android.material.dialog.MaterialAlertDialogBuilder

// Il Cloud, la selezione: un titolo sceglie il suo gruppo, un tocco sceglie una voce, e i gesti della barra in basso.
// Pezzi di [CloudPane] (lo stato resta là).
// ------------------------------------------------------------ selezione

/** tutte le voci sotto il titolo [t] fino al prossimo titolo; tutte già scelte = si tolgono. */
internal fun CloudPane.scegliGruppo(t: CloudEntry) {
    val i = shownItems.indexOfFirst { it.ref == t.ref }.takeIf { it >= 0 } ?: return
    val g = shownItems.drop(i + 1).takeWhile { !it.ref.startsWith("h:") }.filter { !it.ref.startsWith("v:") && it.ref != DAYNAV }
    if (g.isEmpty()) return
    if (g.all { selected.containsKey(it.ref) }) g.forEach { selected.remove(it.ref) } else g.forEach { selected[it.ref] = it }
    adapter.refresh(); act.selectionChanged()
}

internal fun CloudPane.toggle(e: CloudEntry) { if (selected.remove(e.ref) == null) selected[e.ref] = e; adapter.refresh(); act.selectionChanged() }

/** Il corpo di [CloudPane.selectionActions]. Cartelle e file si scelgono insieme: le cartelle si tengono sul telefono, i file si scaricano. */
internal fun CloudPane.azioniDellaSelezione(): List<SelAction> {
    val out = ArrayList<SelAction>()
    if (stack.lastOrNull()?.first == "v:trash") {
        out += SelAction(R.string.trash_restore, R.drawable.ic_retry) { trashAction(restore = true) }
        out += SelAction(R.string.cloud_purge, R.drawable.ic_delete) { trashAction(restore = false) }
        return out
    }
    out += SelAction(R.string.sel_delete, R.drawable.ic_delete) { deleteSelected() }
    val dirs = selected.values.filter { it.isDir }
    val files = selected.values.filter { !it.isDir }
    if (dirs.isNotEmpty()) {
        // anche una cartella DENTRO una tenuta è già sul telefono → «Remove from phone» (della tenuta)
        if (dirs.all { Offline.isPinned(act, it.path) }) out += SelAction(R.string.offline_unpin, R.drawable.ic_cloud) {
            val roots = dirs.flatMap { Offline.rootsOf(act, it.path) }.toSet()
            val sel = dirs.map { it.path.trim('/') }.toSet()
            val go = { Offline.unpinPaths(act, roots); clearSelection(); statusLine(); Ask.toast(act, act.getString(R.string.offline_removed)) }
            if (roots == sel) go()
            else MaterialAlertDialogBuilder(act)
                .setTitle(act.getString(R.string.offline_unpin_root, roots.joinToString(", ") { it.substringAfterLast('/').ifEmpty { "Cloud" } }))
                .setMessage(R.string.offline_unpin_root_body)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.offline_unpin) { _, _ -> go() }.show()
        } else out += SelAction(R.string.offline_pin, R.drawable.ic_phone_storage) {
            act.askNotifications(); Offline.pin(act, dirs.filter { !Offline.isPinRoot(act, it.path) }); clearSelection()
            Toast.makeText(act, R.string.offline_pinned, Toast.LENGTH_LONG).show()
        }
    }
    // solo cartelle: «Mark as…», segni scelti in Settings
    // niente «Mark as…»
    // una cartella dove i doppioni sono normali (le foto dei corsi) esce da Duplicates e Similar
    if (files.isEmpty() && dirs.isNotEmpty() && dirs.all { real(it) != null && it.path.trim('/').isNotEmpty() }) {
        val tutte = dirs.all { FuoriDoppioni.dentro(it.path, Index.fuori) }
        out += SelAction(if (tutte) R.string.dups_show else R.string.dups_hide, R.drawable.ic_copy, false) { skipDups(dirs, !tutte) }
        // dove si giudica (✓, date da confermare, la data per titolo) lo sceglie chi usa l'app, per tutti gli apparecchi
        val giudicate = dirs.all { Giudice.siGiudica(act, it.path) }
        out += SelAction(if (giudicate) R.string.judge_here_off else R.string.judge_here_on, R.drawable.ic_check, false) { judgeHere(dirs, !giudicate) }
    }
    if (files.isNotEmpty()) out += SelAction(R.string.sel_download, R.drawable.ic_download) { saveSelected() }
    if (files.isNotEmpty()) out += SelAction(R.string.sel_share, R.drawable.ic_share) { withLocal(files) { fs -> act.shareUris(fs.map { uriOf(it) to Thumbs.mimeOf(it.name) }) } }
    val all = selected.values.toList()
    val one = all.singleOrNull()
    val drive = Clouds.drive(act) ?: return out
    if (one != null) out += SelAction(R.string.rename, R.drawable.ic_edit, false) {
        Ask.name(act, R.string.rename, one.name) { n -> cloudOp { val nr = drive.rename(one, n); CloudState.moved(act, one.path, android.net.Uri.decode(nr).trim('/'))
            CatenaTelefono.rinominaCloud(act, one, CloudEntry(nr, n, one.isDir, one.size, one.mtime, null, android.net.Uri.decode(nr).trim('/')), false); Favorites.rename(act, Favorites.cloud(one.path, one.isDir), Favorites.cloud(one.path.substringBeforeLast('/', "").let { if (it.isEmpty()) n else "$it/$n" }, one.isDir)); act.getString(R.string.done_renamed) } }
    }
    for (copy in listOf(false, true)) out += SelAction(if (copy) R.string.copy_to else R.string.move, R.drawable.ic_folder, false) {
        // tenendo premuto più cartelle, una copia in ognuna e l'originale nell'ultima ([Cartelle.piano])
        val go = { dests: List<String> ->
            cloudOp {
                val piano = Cartelle.piano(dests, copy)
                val arrivate = ArrayList<Pair<CloudEntry, String>>()
                for ((dest, comeCopia) in piano) {
                    // tutta la selezione insieme: la cartella di arrivo letta una volta, più file alla volta
                    val esiti = drive.transferMany(all, dest, comeCopia, if (comeCopia) COPIA_INSIEME else SPOSTA_INSIEME)
                    for ((e, r) in all.zip(esiti)) r.onSuccess { nr -> if (!comeCopia) { val np = android.net.Uri.decode(nr).trim('/'); CloudState.moved(act, e.path, np); if (!e.isDir) CloudThumbs.follow(act, e.path, np); arrivate += e to nr } }
                    // spostate in una cartella sola → nella catena dell'Undo (tornano ognuna dov'era)
                    if (!comeCopia && piano.size == 1 && arrivate.isNotEmpty()) CatenaTelefono.spostaCloud(act, arrivate.toList(), false)
                    // una copia non riuscita: l'originale resta dov'è
                    esiti.firstNotNullOfOrNull { it.exceptionOrNull() }?.let { throw it }
                }
                if (dests.distinct().size > 1) act.getString(R.string.done_many_folders, all.size, dests.distinct().size)
                else act.getString(if (copy) R.string.done_copied else R.string.done_moved, all.size)
            }
        }
        FolderPicker.show(act, drive, currentPath, if (copy) R.string.copy_here else R.string.move_here, piu = go) { dest -> go(listOf(dest)) }
    }
    if (files.isNotEmpty()) out += SelAction(R.string.to_phone, R.drawable.ic_download, false) {
        PhonePicker.show(act, R.string.copy_title, R.string.download_here, null) { dir -> downloadTo(files, dir) }
    }
    if (one != null) out += SelAction(R.string.file_info, R.drawable.ic_info, false) {
        Ask.info(act, one.name, listOfNotNull(
            if (one.isDir) null else listOfNotNull(if (one.size >= 0) Sizes.short(one.size) else null, PhoneOps.kindLabel(one.name)).joinToString(" · "),
            if (one.mtime > 0) "Modified: " + Dates.withTime(one.mtime) else null,
            "In the cloud › " + one.path.substringBeforeLast('/', "").replace("/", " › ").ifEmpty { "Cloud" },
            if (Offline.isPinned(act, one.path)) act.getString(R.string.offline_here) else null,
        ).joinToString("\n"))
    }
    if (one != null && !one.isDir) out += SelAction(R.string.open_with, R.drawable.ic_open_with, false) {
        withLocal(listOf(one)) { fs -> Ask.openWith(act, uriOf(fs[0]), Thumbs.mimeOf(one.name), one.name) }
    }
    val allFav = all.isNotEmpty() && all.all { Favorites.has(act, Favorites.cloud(it.path, it.isDir)) }
    out += SelAction(if (allFav) R.string.fav_remove else R.string.fav_add, R.drawable.ic_star, false) {
        // nella catena dell'Undo, com'erano prima (stella e ✓)
        CatenaTelefono.giudizio(act, all.map { Triple(it.name, Favorites.cloud(it.path), Favorites.cloud(it.path, it.isDir)) }, all.first().path, visore = false)
        val on = Favorites.toggle(act, all.map { Favorites.cloud(it.path, it.isDir) }); clearSelection()
        Ask.toast(act, act.getString(if (on) R.string.fav_added else R.string.fav_removed)); cache.clear(); load()
    }
    return out
}
