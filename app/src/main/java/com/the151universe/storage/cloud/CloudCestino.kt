package com.the151universe.storage

import androidx.core.view.isVisible
import com.google.android.material.dialog.MaterialAlertDialogBuilder

// Il Cloud, il cestino: Delete della selezione, la vista Trash (ripristina, elimina per sempre, svuota), Hide from Duplicates.
// Pezzi di [CloudPane] (lo stato resta là).
// ------------------------------------------------------------ cestino del cloud (lo fa l'app: niente Machine, 08/10)

/** l'ultimo cestino letto (cloud, voci, di un altro programma?): riaprendolo si vede subito. */
private var cestinoMemo: Triple<String, List<TrashItem>, Boolean>? = null

/** «Hide from Duplicates» / «Show in Duplicates»: nel cloud per tutti gli apparecchi, qui subito. */
internal fun CloudPane.skipDups(dirs: List<CloudEntry>, fuori: Boolean) {
    val drive = Clouds.drive(act) ?: return
    val paths = dirs.map { it.path }
    clearSelection()
    io.lavora {
        val msg = try {
            Index.fuoriAdesso(FuoriDoppioni.metti(act, drive, paths, fuori))
            act.getString(if (fuori) R.string.dups_hidden else R.string.dups_shown)
        } catch (x: Exception) { act.getString(R.string.dups_skip_failed, Parole.vista(x)) }
        act.runOnUiThread { Ask.toast(act, msg); renderFns() }
    }
}

/** #88nd «Judge photos here» / «Stop judging here»: la lista di [DoveSiGiudica], nel cloud per tutti gli apparecchi, qui subito. */
internal fun CloudPane.judgeHere(dirs: List<CloudEntry>, on: Boolean) {
    val drive = Clouds.drive(act) ?: return
    val paths = dirs.map { it.path }
    clearSelection()
    io.lavora {
        val msg = try {
            DoveSiGiudica.metti(act, drive, paths, on)
            act.getString(if (on) R.string.judge_here_done_on else R.string.judge_here_done_off)
        } catch (x: Exception) { act.getString(R.string.dups_skip_failed, Parole.vista(x)) }
        act.runOnUiThread { Ask.toast(act, msg); if (!act.isDestroyed) { adapter.notifyDataSetChanged(); statusLine(); renderFolderStrip() } }
    }
}

/**
 * Delete della selezione
 * = nel cestino del cloud SUBITO, senza domanda (prima «Move … to the trash?»), con UNDO per 8 s e il bottone Undo in
 * alto finché si vuole (la catena su disco, [CatenaTelefono]). da Duplicates va via tutto ciò che è scelto.
 */
internal fun CloudPane.deleteSelected() {
    val items = selected.values.toList()
    val drive = Clouds.drive(act) ?: return
    if (items.isEmpty()) return
    val removed = items.map { it.ref }.toSet()
    clearSelection()
    shownItems = ModoSmista.ricontaTitoli(shownItems.filter { it.ref !in removed }); tuttiItems = tuttiItems.filter { it.ref !in removed }
    for (k in cache.keys.toList()) cache[k] = cache[k]!!.filter { it.ref !in removed }
    adapter.submit(shownItems); statusLine(); renderFolderStrip()
    io.lavora {
        val trash = try { Trashes.forDrive(drive) } catch (x: Exception) { null }
        val ora = System.currentTimeMillis()
        val nuove = ArrayList<TrashItem>(); val andate = ArrayList<CloudEntry>(); var errore: Exception? = null
        if (trash != null) { cestinoMacchina = trash.machine
            for (e in items) try { val entry = trash.deleteOne(e)
                nuove += TrashItem(entry.substringAfterLast('/'), e.name, e.path.trim('/'), e.isDir, e.size.coerceAtLeast(0), ora, "$entry/${e.name}"); andate += e
            } catch (x: Exception) { errore = x } }
        if (andate.isNotEmpty()) {
            CloudState.deleted(act, andate.map { it.path }) // via ovunque: Doppioni, Random, Oggi, Preferiti, cartelle
            // la copia scaricata (cartella tenuta sul telefono) se ne va con lui
            Offline.dimenticaCopie(act, andate.map { it.path })
            andate.forEach { Giudice.memo.dimentica(it.path.trim('/').substringBeforeLast('/', "")) }
        }
        val v = if (nuove.isEmpty()) null else CatenaTelefono.cestino(act, andate[0], nuove, false)
        act.runOnUiThread {
            if (act.isDestroyed) return@runOnUiThread
            if (errore != null || trash == null) { cache.clear(); load() }
            val msg = errore?.let { act.getString(R.string.trash_move_failed, Parole.vista(it)) } ?: act.resources.getQuantityString(R.plurals.moved_many, andate.size, andate.size)
            val sb = com.google.android.material.snackbar.Snackbar.make(root, msg, com.google.android.material.snackbar.Snackbar.LENGTH_LONG)
            if (v != null) sb.setDuration(8000).setAction(R.string.undo) {
                CatenaTelefono.disfa(act, v, io) { e -> if (!act.isDestroyed) { e?.let { Ask.toast(act, it.testo) }; cache.clear(); load() } }
            }
            sb.show()
        }
    }
}

/**
 * entrando
 * in una vista che non è ancora sullo schermo, prima la lavagna vuota (con la rotella), mai le righe di prima.
 */
internal fun CloudPane.lavagnaPulita(ref: String) {
    if (shownFor == ref) return
    shownItems = emptyList(); shownFor = null
    adapter.submit(emptyList()); empty.isVisible = false; status.text = ""
    renderFolderStrip()
}

/**
 * il cestino del cloud. Le schede si leggono in poche richieste ([CloudDrive.readMany]: prima una per voce, e
 * con 3503 voci la vista non si apriva mai «schermo vuoto con la rotella»); l'ultimo cestino letto si
 * mostra SUBITO riaprendolo, e la lettura nuova lo sostituisce appena arriva.
 */
internal fun CloudPane.loadTrash(drive: CloudDrive) {
    val g = ++gen
    val memo = cestinoMemo?.takeIf { it.first == drive.label }
    if (memo != null) mostraCestino(memo.second, memo.third) else { lavagnaPulita("v:trash"); spin.isVisible = !pull.isRefreshing }
    io.lavora {
        var trash: CloudTrash? = null
        val t0 = android.os.SystemClock.elapsedRealtime()
        val res = try { Result.success(Trashes.forDrive(drive).also { trash = it }.list()) } catch (e: Exception) { Result.failure(e) }
        android.util.Log.i("151Storage", "apertura Trash: ${res.getOrNull()?.size} voci in ${android.os.SystemClock.elapsedRealtime() - t0} ms")
        act.runOnUiThread {
            if (g != gen || act.isDestroyed) return@runOnUiThread
            spin.isVisible = false
            pull.isRefreshing = false
            res.onSuccess { l ->
                val machine = trash?.machine == true
                cestinoMemo = Triple(drive.label, l, machine)
                if (memo == null || memo.second.map { it.id } != l.map { it.id }) mostraCestino(l, machine)
            }.onFailure { e -> if (memo == null) { show(emptyList())
                empty.mostra(null, Parole.vista(e), R.drawable.ic_cloud, act.getString(R.string.cloud_retry)) { load() }; empty.isVisible = true } }
        }
    }
}

internal fun CloudPane.mostraCestino(l: List<TrashItem>, machine: Boolean) {
    spin.isVisible = false
    trashItems = l.associateBy { "t:" + it.id }
    val note = header(act.getString(R.string.cloud_trash_note_own) +
        if (l.isEmpty()) "" else "\n" + plural(l.size, "item", "items") + (l.sumOf { it.size.coerceAtLeast(0) }.takeIf { it > 0 }?.let { " · " + Sizes.short(it) } ?: ""), -1)
    show(listOf(note) + l.map { t ->
        CloudEntry("t:" + t.id, t.name, t.isDir, if (t.isDir) -1 else t.size, t.deletedAt, null, t.origRel).also {
            // la data della scheda intera, il percorso si accorcia nel mezzo ([conPercorso]); senza data «—»
            percorsoMeta[it.ref] = Triple(act.getString(R.string.trash_deleted_on, if (t.deletedAt > 0) Dates.short(t.deletedAt) else "—"),
                t.origRel.substringBeforeLast('/', "").trim('/').ifEmpty { "/" }, "")
        }
    })
    if (l.isEmpty()) { empty.mostra(act.getString(R.string.trash_empty_title), act.getString(R.string.trash_empty_body), R.drawable.ic_delete,
        act.getString(R.string.go_back)) { act.onBackPressedDispatcher.onBackPressed() }; empty.isVisible = true }
}

/** «Empty trash»: tutto il cestino del cloud per sempre, dopo una domanda. */
internal fun CloudPane.emptyTrash() {
    val drive = Clouds.drive(act) ?: return
    val items = trashItems.values.toList()
    if (items.isEmpty()) return
    cestinoMemo = null // svuotato, il ricordo non vale più
    MaterialAlertDialogBuilder(act).setTitle(act.resources.getQuantityString(R.plurals.trash_empty_items, items.size, items.size))
        .setMessage(R.string.cloud_purge_body)
        .setNegativeButton(R.string.cancel, null)
        .setPositiveButton(R.string.trash_empty_all) { _, _ ->
            cloudOp { val trash = Trashes.forDrive(drive); items.forEach { trash.purge(it) }; act.getString(R.string.trash_emptied) }
        }.show().also { Dialoghi.pericolo(it) } // #sg06 onda 2: non torna indietro = l'unico rosso
}

internal fun CloudPane.trashAction(restore: Boolean) {
    val drive = Clouds.drive(act) ?: return
    val items = selected.values.mapNotNull { trashItems[it.ref] }
    cestinoMemo = null // ripristinate o cancellate, il ricordo non vale più
    val run = {
        cloudOp {
            val trash = Trashes.forDrive(drive)
            items.forEach { if (restore) { val back = trash.restore(it); CloudState.revived(act, listOf(back, it.origRel, Trashes.activePrefix(drive) + it.origRel.trim('/'), Trashes.activePrefix(drive) + back)) } else trash.purge(it) }
            act.getString(if (restore) R.string.restored else R.string.deleted)
        }
    }
    if (restore) run() else MaterialAlertDialogBuilder(act).setTitle(R.string.cloud_purge_title).setMessage(R.string.cloud_purge_body)
        .setNegativeButton(R.string.cancel, null).setPositiveButton(R.string.cloud_purge) { _, _ -> run() }.show().also { Dialoghi.pericolo(it) }
}
