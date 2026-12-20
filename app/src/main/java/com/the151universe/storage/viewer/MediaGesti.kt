package com.the151universe.storage

import android.net.Uri
import android.view.View
import android.widget.Toast
import com.google.android.material.dialog.MaterialAlertDialogBuilder

// MediaActivity, i gesti sulla foto a schermo: il giudice (A tieni, S stella), ruota, rinomina, «Sposta in…» e «Altro».

// ------------------------------------------------------------ preferito, ruota, rinomina, apri con

internal fun MediaActivity.favKey(m: MediaItem) = m.cloud?.let { Favorites.cloud(it.path) } ?: m.path?.let { Favorites.phone(it) }

/** L'URI da dare alle altre app: per il cloud prima si scarica (copia in cache), poi il nostro FileProvider. */
internal fun MediaActivity.withUri(m: MediaItem, then: (android.net.Uri) -> Unit) {
    val c = m.cloud ?: return then(m.uri)
    val drive = Clouds.drive(this) ?: return
    io.lavora {
        val f = try { CloudFiles.fetch(this, drive, c) } catch (e: Exception) { runOnUiThread { Ask.toast(this, getString(R.string.cloud_open_failed, Parole.vista(e))) }; null }
        if (f != null) runOnUiThread { then(androidx.core.content.FileProvider.getUriForFile(this, Storage.authority(this), f)) }
    }
}

// ------------------------------------------------------------ il giudice: A tieni · S stella · D cestino

/** A: ✓ «vista» e la prossima. */
internal fun MediaActivity.keep() {
    val m = current?.takeIf { Giudice.siGiudica(this, it) } ?: return // fuori da dove si giudica, A non segna
    val k = Giudice.chiave(m) ?: return
    ricordaGiudizio(m) // nella catena dell'Undo
    Giudice.tieni(this, k, true)
    if (ModoSmista.acceso) via(m) else avanti(m)
}

/** #sm06 Sort mode: la giudicata esce dalla fila e la dopo scivola al suo posto; l'ultima chiude il visore. */
internal fun MediaActivity.via(m: MediaItem) {
    if (items.size == 1 && !random) Ask.toast(this, getString(R.string.sort_mode_all))
    removeCurrent(m)
}

/** Il ✓ tolto (tenendo premuto Keep su una già vista): si era premuto A per sbaglio. */
internal fun MediaActivity.unkeep() {
    val m = current ?: return
    val k = Giudice.chiave(m) ?: return
    if (!Giudice.visto(k)) return
    ricordaGiudizio(m)
    Giudice.tieni(this, k, false)
    Ask.toast(this, getString(R.string.judge_unkept))
    updateTitle()
}

/** S (e la ★ in alto): spenta → accesa + ✓ + la prossima; accesa → si spegne e si resta lì. */
internal fun MediaActivity.star() {
    val m = current ?: return
    val k = favKey(m) ?: return
    ricordaGiudizio(m)
    val on = Favorites.toggle(this, listOf(k))
    if (on) { Giudice.chiave(m)?.let { Giudice.tieni(this, it, true) }; if (ModoSmista.acceso) via(m) else if (!avanti(m)) Ask.toast(this, getString(R.string.fav_added)) }
    else { Ask.toast(this, getString(R.string.fav_removed)); updateTitle() }
}

/** com'era [m] (✓ e stella) prima di A, S o «Keep» tolto: il bottone Undo lo rimette così. */
internal fun MediaActivity.ricordaGiudizio(m: MediaItem) {
    CatenaTelefono.giudizio(this, listOf(Triple(m.name, Giudice.chiave(m), favKey(m))), m.cloud?.path ?: m.path ?: "")
}

/** Alla prossima (scorre come col dito); sull'ultima resta e lo dice. true = è andato avanti. */
internal fun MediaActivity.avanti(m: MediaItem): Boolean {
    val i = items.indexOf(m).takeIf { it >= 0 } ?: pager.currentItem
    if (i + 1 < items.size) { pager.setCurrentItem(i + 1, true); return true }
    // in Random oltre l'ultima arrivano 20 nuove, da sole (come il PC)
    if (random) { caricaDopo { if (!isDestroyed && i + 1 < items.size) pager.setCurrentItem(i + 1, true) }; return true }
    updateTitle(); Ask.toast(this, getString(R.string.judge_last)); return false
}

/** Ruota solo la vista (il file non cambia). */
internal fun MediaActivity.rotate() {
    val iv = pager.findViewWithTag<View>("pagehost${pager.currentItem}")?.findViewById<ZoomImageView>(R.id.pImage) ?: return
    iv.rotateBy(90f)
}

internal fun MediaActivity.renameCurrent() {
    val m = current ?: return
    m.cloud?.let { renameCloud(m, it); return }
    val f = m.path?.let { java.io.File(it) } ?: return
    Ask.name(this, R.string.rename, m.name) { n ->
        io.lavora {
            val r = try { val nf = PhoneOps.rename(this, f, n); Favorites.rename(this, Favorites.phone(f.absolutePath), Favorites.phone(nf.absolutePath))
                CatenaTelefono.rinominaTelefono(this, f.absolutePath, nf.absolutePath, true); nf } catch (e: Exception) { runOnUiThread { Ask.toast(this, Parole.vista(e)) }; null }
            if (r != null) runOnUiThread {
                val i = pager.currentItem
                items[i] = MediaItem.ofFile(this, r)
                pager.adapter?.notifyItemChanged(i)
                updateTitle(); Gallery.refresh(this)
            }
        }
    }
}

/** Rinomina nel cloud (come dal Cloud): il file lassù, la stella lo segue. */
internal fun MediaActivity.renameCloud(m: MediaItem, c: CloudEntry) {
    val drive = Clouds.drive(this) ?: return
    val e = realEntry(c)
    Ask.name(this, R.string.rename, m.name) { n ->
        io.lavora {
            val np = e.path.substringBeforeLast('/', "").let { if (it.isEmpty()) n else "$it/$n" }
            val ok = try { val r = drive.rename(e, n); Favorites.rename(this, Favorites.cloud(e.path), Favorites.cloud(np)); CloudState.moved(this, e.path, np)
                CatenaTelefono.rinominaCloud(this, e, CloudEntry(r, n, false, e.size, e.mtime, null, np), true); true }
                catch (x: Exception) { runOnUiThread { Ask.toast(this, Parole.vista(x)) }; false }
            if (ok) runOnUiThread {
                val i = items.indexOf(m).takeIf { it >= 0 } ?: return@runOnUiThread
                items[i] = MediaItem.ofCloud(CloudEntry(WebDav.encPath(np).trimEnd('/'), n, false, e.size, e.mtime, null, np), this)
                pager.adapter?.notifyItemChanged(i); updateTitle()
                Ask.toast(this, getString(R.string.done_renamed))
            }
        }
    }
}

// ------------------------------------------------------------ «Sposta in…» (dal 151 Sorter)

/** Le ultime 3 cartelle dove si è spostato (telefono e cloud separati): in cima, a un tocco. */
internal fun MediaActivity.recentDests(kind: String): List<String> = try {
    org.json.JSONArray(getSharedPreferences("settings", 0).getString("moveDest_$kind", "[]")).let { a -> (0 until a.length()).map { a.getString(it) } }
} catch (_: Exception) { emptyList() }
internal fun MediaActivity.rememberDest(kind: String, d: String) = getSharedPreferences("settings", 0).edit()
    .putString("moveDest_$kind", org.json.JSONArray((listOf(d) + recentDests(kind).filter { it != d }).take(3)).toString()).apply()

internal fun MediaActivity.moveCurrent() {
    val m = current ?: return
    val c = m.cloud
    val kind = if (c != null) "cloud" else "phone"
    val here = c?.path?.substringBeforeLast('/', "") ?: m.path?.substringBeforeLast('/') ?: return
    val recent = recentDests(kind).filter { it.trimEnd('/') != here.trimEnd('/') }
    val labels = recent.map { d ->
        val name = d.trimEnd('/').substringAfterLast('/').ifEmpty { "Cloud" }
        val where = if (c != null) d.substringBeforeLast('/', "").replace("/", " › ") else PhoneOps.placeLabel(d)
        android.text.SpannableStringBuilder(name).also { if (where.isNotEmpty()) it.append("\n").append(where, android.text.style.RelativeSizeSpan(0.8f), 0) }
    } + getString(R.string.move_other)
    MaterialAlertDialogBuilder(this).setTitle(R.string.move_title).setItems(labels.toTypedArray<CharSequence>()) { _, i ->
        if (i < recent.size) moveTo(m, listOf(recent[i]))
        // si cerca la cartella; tenendo premuto più cartelle, una copia in ognuna e l'originale nell'ultima
        else if (c != null) Clouds.drive(this)?.let { d -> FolderPicker.show(this, d, here, R.string.move_here, piu = { l -> moveTo(m, l) }) { dest -> moveTo(m, listOf(dest)) } }
        else PhonePicker.show(this, R.string.move_title, R.string.move_here, java.io.File(here), piu = { l -> moveTo(m, l.map { it.absolutePath }) }) { dest -> moveTo(m, listOf(dest.absolutePath)) }
    }.setNegativeButton(R.string.cancel, null).show()
}

/** Sposta la voce in [dests]: una copia in ognuna tranne l'ultima, dove va l'originale ([Cartelle.piano]). */
internal fun MediaActivity.moveTo(m: MediaItem, dests: List<String>) {
    val c = m.cloud
    val piano = Cartelle.piano(dests, copia = false)
    val dest = piano.lastOrNull()?.first ?: return
    io.lavora {
        val ok = try {
            if (c != null) {
                val drive = Clouds.drive(this) ?: return@lavora
                val e = realEntry(c)
                // prima le copie: una non riuscita lancia, e l'originale resta dov'è
                for ((d, _) in piano.dropLast(1)) drive.transfer(e, d, true)
                val newRef = drive.transfer(e, dest, false)
                val np = android.net.Uri.decode(newRef).trim('/')
                Favorites.rename(this, Favorites.cloud(e.path), Favorites.cloud(np))
                CloudState.moved(this, e.path, np) // Doppioni, Random, Oggi, Preferiti, cartelle: tutti lo vedono al posto nuovo
                if (!e.isDir) CloudThumbs.follow(this, e.path, np)
                rememberDest("cloud", dest.trim('/'))
                // nella catena dell'Undo (una cartella sola: con le copie in più cartelle resta solo il gesto in avanti, come il PC)
                if (piano.size == 1) { CatenaTelefono.spostaCloud(this, listOf(e to newRef), true); tolte[e.path.trim('/')] = m to items.indexOf(m) }
            } else {
                val f = java.io.File(m.path ?: return@lavora)
                for ((d, _) in piano.dropLast(1)) PhoneOps.transfer(this, f, java.io.File(d), true)
                val nf = PhoneOps.transfer(this, f, java.io.File(dest), false)
                Favorites.rename(this, Favorites.phone(f.absolutePath), Favorites.phone(nf.absolutePath))
                rememberDest("phone", dest)
                if (piano.size == 1) { CatenaTelefono.spostaTelefono(this, listOf(f.absolutePath to nf.absolutePath), true); tolte[f.absolutePath.trim('/')] = m to items.indexOf(m) }
                Gallery.refresh(this)
            }
            true
        } catch (x: Exception) { runOnUiThread { Ask.toast(this, Parole.vista(x)) }; false }
        if (ok) runOnUiThread {
            removeCurrent(m)
            Toast.makeText(this, if (piano.size > 1) getString(R.string.done_many_folders, 1, piano.size)
                else getString(R.string.moved_to, dest.trimEnd('/').substringAfterLast('/').ifEmpty { "Cloud" }), Toast.LENGTH_SHORT).show()
        }
    }
}

/** La voce vera del cloud: le copie «Sul telefono» (Media) arrivano con un riferimento «offline:». */
internal fun MediaActivity.realEntry(c: CloudEntry) = if (c.ref.startsWith("offline:")) c.copy(ref = WebDav.encPath(c.path).trimEnd('/')) else c

internal fun MediaActivity.more(anchor: View) {
    val m = current ?: return
    val pm = androidx.appcompat.widget.PopupMenu(this, anchor)
    if (m.path != null || m.cloud != null) pm.menu.add(0, 1, 0, R.string.rename)
    if (m.path != null || m.cloud != null) pm.menu.add(0, 4, 0, R.string.move_title)
    // Copy to… e Download to… anche qui, come il visore del PC
    if (m.path != null || m.cloud != null) pm.menu.add(0, 6, 0, R.string.copy_title)
    if (m.cloud != null) pm.menu.add(0, 7, 0, R.string.download_to)
    pm.menu.add(0, 2, 1, R.string.open_with)
    if (!m.isVideo) pm.menu.add(0, 3, 2, R.string.rotate)
    if ((m.path != null || m.cloud != null) && Giudice.siGiudica(this, m)) pm.menu.add(0, 5, 3, "Fix date")
    pm.setOnMenuItemClickListener {
        when (it.itemId) { 1 -> renameCurrent(); 2 -> withUri(m) { u -> Ask.openWith(this, u, m.mime, m.name) }; 3 -> rotate(); 4 -> moveCurrent(); 5 -> fixDate()
            6 -> copyCurrent(m)
            7 -> PhonePicker.show(this, R.string.download_to, R.string.download_here, null) { dir -> saveCloud(dir) } }
        true
    }
    pm.show()
}
