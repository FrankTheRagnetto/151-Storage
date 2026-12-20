package com.the151universe.storage

import android.content.ClipData
import android.content.Intent
import android.widget.Toast

// MediaActivity, le azioni della barra in basso: condividi, copia, scarica, carica, elimina (cestino con UNDO), Undo e Redo.

internal fun MediaActivity.share() {
    val m = current ?: return
    withUri(m) { u ->
        val send = Intent(Intent.ACTION_SEND).setType(m.mime).putExtra(Intent.EXTRA_STREAM, u).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = ClipData.newRawUri(m.name, u)
        try { startActivity(Intent.createChooser(send, getString(R.string.share))) } catch (_: Exception) { Toast.makeText(this, R.string.error_open, Toast.LENGTH_LONG).show() }
    }
}

/** #cl12 (voce 26) «Copy to…»: una copia in un'altra cartella (del cloud o del telefono); la foto resta qui. */
internal fun MediaActivity.copyCurrent(m: MediaItem) {
    val c = m.cloud
    fun fatto(dest: String) = runOnUiThread { Ask.toast(this, getString(R.string.done_copied, 1)) }
    if (c != null) { val drive = Clouds.drive(this) ?: return
        FolderPicker.show(this, drive, c.path.substringBeforeLast('/', ""), R.string.copy_here) { dest -> io.lavora {
            try { drive.transfer(realEntry(c), dest, true); fatto(dest) } catch (x: Exception) { runOnUiThread { Ask.toast(this, Parole.vista(x)) } } } }
    } else { val f = m.path?.let { java.io.File(it) } ?: return
        PhonePicker.show(this, R.string.copy_title, R.string.copy_here, f.parentFile) { dir -> io.lavora {
            try { PhoneOps.transfer(this, f, dir, true); Gallery.refresh(this); fatto(dir.path) } catch (x: Exception) { runOnUiThread { Ask.toast(this, Parole.vista(x)) } } } }
    }
}

/** «Scarica» dal visore del cloud: in Download/151 Storage (o in [dove], «Download to…»), come la Scarica del Cloud. */
internal fun MediaActivity.saveCloud(dove: java.io.File? = null) {
    val m = current ?: return
    val c = m.cloud ?: return
    val drive = Clouds.drive(this) ?: return
    @Suppress("DEPRECATION") val dest = dove ?: java.io.File(android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS), "151 Storage")
    io.lavora {
        val msg = try {
            val f = CloudFiles.fetch(this, drive, c)
            dest.mkdirs()
            val t = java.io.File(dest, freeName(c.name) { java.io.File(dest, it).exists() })
            f.copyTo(t)
            // la data del file del cloud, mai «oggi»
            val mt = if (c.mtime > 0) c.mtime else try { drive.info(realEntry(c).ref)?.mtime ?: 0L } catch (_: Exception) { 0L }
            if (mt > 0) t.setLastModified(mt)
            android.media.MediaScannerConnection.scanFile(this, arrayOf(t.path), null, null)
            getString(R.string.cloud_saved)
        } catch (e: Exception) { getString(R.string.cloud_open_failed, Parole.vista(e)) }
        runOnUiThread { Ask.toast(this, msg) }
    }
}

internal fun MediaActivity.upload() {
    val m = current ?: return
    if (Uploads.isUploaded(this, m.path ?: m.uri.toString(), m.size)) return
    UploadSheet.show(this, listOf(UpSource(m.path ?: m.uri.toString(), m.name, m.size, m.mime, m.taken, m.mtime, m.path)), null) { buildActions() }
}

/** Elimina da dentro il visore: del telefono → il cestino del telefono; del cloud → il cestino del cloud. */
internal fun MediaActivity.delete() {
    val m = current ?: return
    m.cloud?.let { deleteCloud(m, it); return }
    val p = m.path ?: return
    deleter.startMany(listOf(LibFile(p, m.size, m.mtime)))
}

/**
 * nel cestino SUBITO, senza domanda — è il cestino del cloud (30 giorni, si ripristina) —
 * e per 8 secondi «UNDO» la rimette dov'era, nel visore allo stesso posto. Prima una domanda a ogni foto (video dell'utente
 * 09/12: «Move … to the trash? CANCEL / MOVE TO TRASH» a ogni D). Sparisce anche da Random/Oggi/Preferiti.
 */
internal fun MediaActivity.deleteCloud(m: MediaItem, c: CloudEntry) {
    val drive = Clouds.drive(this) ?: return
    val dove = items.indexOf(m)
    removeCurrent(m) // via dallo schermo subito: il cloud lavora dietro
    io.lavora {
        try {
            val trash = Trashes.forDrive(drive)
            var e = realEntry(c)
            if (e.size < 0) drive.info(e.ref)?.let { real -> e = e.copy(size = real.size, mtime = real.mtime) }
            val voce = trash.deleteOne(e)
            CloudState.deleted(this, listOf(e.path)) // via ovunque, subito
            // la copia «Sul telefono» non serve più: via subito anche da Media
            Offline.dimenticaCopie(this, listOf(e.path))
            val item = TrashItem(voce.substringAfterLast('/'), e.name, e.path.trim('/'), e.isDir, e.size, System.currentTimeMillis(), "$voce/${e.name}")
            // nella catena su disco: Undo anche dopo aver chiuso il visore o l'app
            val v = CatenaTelefono.cestino(this, e, listOf(item), true)
            tolte[e.path.trim('/')] = m to dove
            runOnUiThread { if (isFinishing || isDestroyed) Toast.makeText(applicationContext, R.string.moved_to_trash, Toast.LENGTH_SHORT).show() else disfaCestino(m, dove, v) }
        } catch (x: Exception) {
            runOnUiThread { if (!isDestroyed) { rimetti(m, dove); Ask.toast(this, getString(R.string.trash_move_failed, Parole.vista(x))) } }
        }
    }
}

internal fun MediaActivity.disfaCestino(m: MediaItem, dove: Int, v: CatenaGesti.Voce) {
    com.google.android.material.snackbar.Snackbar.make(pager, R.string.moved_to_trash, 8000).setAnchorView(bottom)
        .setAction(R.string.undo) {
            // la stessa voce del bottone Undo: disfatta una volta sola
            CatenaTelefono.disfa(this, v, io) { e ->
                if (isDestroyed || e == null) return@disfa
                if (e is CatenaGesti.Esito.Fatto) { tolte.remove(v.path.trim('/')); rimetti(m, dove) } else Ask.toast(this, e.testo)
            }
        }.show()
}

/** #cl12 il bottone Undo in alto: l'ultimo gesto (di qui o di prima, anche di un'apertura di prima dell'app). */
internal fun MediaActivity.undo() {
    CatenaTelefono.disfaUltimo(this, io) { d ->
        if (isDestroyed) return@disfaUltimo
        Ask.toast(this, d?.esito?.testo ?: getString(R.string.undo_nothing))
        val v = d?.voce ?: return@disfaUltimo
        if (d.esito is CatenaGesti.Esito.Fatto) tolte.remove(v.path.trim('/'))?.let { (m, dove) -> rimetti(m, dove) }
        elette.clear(); updateTitle()
    }
}

/** #rd13 il bottone Redo: l'ultimo gesto disfatto, rifatto; una foto di nuovo nel cestino o spostata esce ancora dalla fila. */
internal fun MediaActivity.redo() {
    CatenaTelefono.rifaiUltimo(this, io) { d ->
        if (isDestroyed) return@rifaiUltimo
        Ask.toast(this, d?.esito?.testo ?: getString(R.string.redo_nothing))
        val v = d?.voce ?: return@rifaiUltimo
        if (d.esito is CatenaGesti.Esito.Fatto && (v.tipo == CatenaGesti.RICESTINA || v.tipo == CatenaGesti.SPOSTA)) {
            val p = v.path.trim('/')
            items.firstOrNull { (it.cloud?.path ?: it.path ?: "").trim('/') == p }?.let { m -> tolte[p] = m to items.indexOf(m); removeCurrent(m) }
        }
        elette.clear(); updateTitle()
    }
}

/** La foto torna nella fila al suo posto (Undo, o cestino non riuscito), e la si guarda. */
internal fun MediaActivity.rimetti(m: MediaItem, dove: Int) {
    if (items.contains(m)) return
    val i = dove.coerceIn(0, items.size)
    items.add(i, m)
    pager.adapter?.notifyItemInserted(i)
    pager.setCurrentItem(i, false)
    updateTitle()
}
