package com.the151universe.storage

import android.view.View
import android.widget.Toast
import java.io.File
import java.io.IOException

// Il Cloud, aprire e scaricare: un tocco apre (visore, cartella, file scaricato), Download, Share, Open with, To phone.
// Pezzi di [CloudPane] (lo stato resta là).
// ------------------------------------------------------------ aprire, scaricare

internal fun CloudPane.localFor(e: CloudEntry): File = CloudFiles.localFor(act, e)

internal fun CloudPane.open(e: CloudEntry, cell: View? = null) {
    when {
        // il titolo di un gruppo (mese, giorno, doppioni, simili) sceglie tutto il gruppo, come il PC e i mesi di Media
        e.ref.startsWith("h:") -> { scegliGruppo(e); return }
        e.ref.startsWith("t:") -> { toggle(e); return } // nel cestino un tocco sceglie: Ripristina / Elimina per sempre
        e.ref == DAYNAV -> return // si tocca sulle frecce
        e.ref == "v:again" -> { nuovoMucchio = true; load(); return }
        e.ref == "v:emptytrash" -> { emptyTrash(); return }
        e.ref.startsWith("v:") -> { todayKey = ""; push(e.ref, e.name); return }
    }
    if (e.isDir) { push(e.ref, e.path); return }
    val drive = Clouds.drive(act) ?: return
    val mime = Thumbs.mimeOf(e.name)
    if (Thumbs.isMedia(e.name)) {
        // foto e video: lo stesso visore di Media, e si scorre fra tutte le foto e i video della cartella
        val roll = shownItems.filter { !it.isDir && !it.ref.startsWith("v:") && !it.ref.startsWith("h:") && Thumbs.isMedia(it.name) }
        // lì niente «⚠ Tap to fix the date»
        val sparse = stack.lastOrNull()?.first in setOf("v:random", "v:randomday", "v:today")
        // la fila come sul PC (Giudizio.inFila): le uguali, le simili e la Live Photo subito dopo ogni foto,
        // decise ADESSO — il visore non aggiunge più niente mentre si scorre (il conto non salta)
        val fila = try { Giudizio.inFila(roll, { it.path.trim('/') }, { x -> Index.vicini(x.path) }, { p -> Index.entryFull(act, drive, p) })
            .let { f -> if (ModoSmista.acceso) f.filter { x -> x.ref == e.ref || roll.any { it.ref == x.ref } || !Giudice.giudicata(act, x) } else f } } catch (_: Exception) { roll }
        Roll.filaPronta = true
        // da Random il visore continua oltre l'ultima (20 nuove) e torna al mucchio prima ([MucchiRandom])
        Roll.mucchio = if (stack.lastOrNull()?.first == "v:random") MucchiRandom.mostrato else -1
        mucchioMostrato = Roll.mucchio
        act.openMedia(fila.map { MediaItem.ofCloud(it, act) }, fila.indexOfFirst { it.ref == e.ref }.coerceAtLeast(0), MediaActivity.FROM_CLOUD, cell, senzaRigaData = sparse)
        return
    }
    Offline.copyOf(act, e)?.let { local ->
        openLocal(local, mime)
        return
    }
    if (e.ref.startsWith("offline:")) { Toast.makeText(act, R.string.cloud_offline_title, Toast.LENGTH_SHORT).show(); return }
    val f = localFor(e)
    if (f.isFile && f.length() == e.size) { openLocal(f, mime); return }
    if (downloading.containsKey(e.ref)) return
    downloading[e.ref] = 0
    adapter.refresh()
    io.lavora {
        val err = download(drive, e, f) { pct -> act.runOnUiThread { downloading[e.ref] = pct; adapter.refresh() } }
        act.runOnUiThread {
            downloading.remove(e.ref)
            adapter.refresh()
            if (err != null) Toast.makeText(act, act.getString(R.string.cloud_open_failed, err), Toast.LENGTH_LONG).show()
            else if (root.isShown) openLocal(f, mime)
        }
    }
}

/** Un download si guadagna il nome: la regola sta nel core, uguale per il PC. */
internal fun CloudPane.download(drive: CloudDrive, e: CloudEntry, f: File, progress: (Int) -> Unit): String? = Scarica.inFile(drive, e, f, progress)

internal fun CloudPane.openLocal(f: File, mime: String) {
    val uri = androidx.core.content.FileProvider.getUriForFile(act, Storage.authority(act), f)
    if (mime.startsWith("image/") && Thumbs.isMedia(f.name)) act.openMedia(listOf(MediaItem.ofFile(act, f, uri)), 0, MediaActivity.FROM_CLOUD)
    else act.openUri(uri)
}

/** Un'operazione sul cloud fuori dal thread principale, poi un messaggio e la cartella riletta. */
/**
 * Un'operazione sul cloud fuori dal thread principale, poi un messaggio. Con [removed] (cancellare) e tutto andato
 * bene: spariscono SOLO quei file, il resto resta com'è e dov'è — prima si ricaricava la vista e «Random» pescava 16
 * foto nuove («devo poter controllare le altre e cancellarne altre»). Altrimenti la vista si ricarica.
 */
internal fun CloudPane.cloudOp(removed: Set<String>? = null, work: () -> String) {
    clearSelection()
    // via subito dallo schermo (prima solo a lavoro finito lassù, ~0,7 s); se il cloud dice di no, si rilegge
    if (removed != null) {
        shownItems = ModoSmista.ricontaTitoli(shownItems.filter { it.ref !in removed }); tuttiItems = tuttiItems.filter { it.ref !in removed }
        for (k in cache.keys.toList()) cache[k] = cache[k]!!.filter { it.ref !in removed }
        adapter.submit(shownItems) // via le righe E i conti rifatti (riga di stato, striscia, titoli dei gruppi)
        statusLine(); renderFolderStrip()
    }
    io.lavora {
        var ok = true
        val msg = try { work() } catch (e: CloudException) { ok = false; Parole.vista(e) } catch (e: IOException) { ok = false; WebDav.netMessage(e) }
            catch (e: Exception) { ok = false; Parole.vista(e) }
        act.runOnUiThread {
            if (act.isDestroyed) return@runOnUiThread // il lavoro finiva dopo destroy e load cadeva sugli esecutori chiusi
            Ask.toast(act, msg)
            if (!ok || removed == null) { cache.clear(); load() }
        }
    }
}

internal fun CloudPane.uriOf(f: File) = androidx.core.content.FileProvider.getUriForFile(act, Storage.authority(act), f)

/** I file scelti, sul telefono (copia «sul telefono» o scaricati in cache), poi [then]. */
internal fun CloudPane.withLocal(items: List<CloudEntry>, then: (List<File>) -> Unit) {
    val drive = Clouds.drive(act) ?: return
    clearSelection()
    Ask.toast(act, act.getString(R.string.cloud_downloading, 0))
    io.lavora {
        val out = items.mapNotNull { e -> Offline.copyOf(act, e) ?: localFor(e).takeIf { (it.isFile && it.length() == e.size) || download(drive, e, it) {} == null } }
        act.runOnUiThread { if (!act.isDestroyed && out.isNotEmpty()) then(out) }
    }
}

internal fun CloudPane.downloadTo(items: List<CloudEntry>, dir: File) {
    val drive = Clouds.drive(act) ?: return
    clearSelection()
    if (items.isNotEmpty()) Ask.toast(act, act.resources.getQuantityString(R.plurals.cloud_copying, items.size, items.size))
    io.lavora {
        var ok = 0; var err: String? = null
        for (e in items) {
            val t = File(dir, freeName(e.name) { File(dir, it).exists() })
            val r = download(drive, e, t) {}
            if (r == null) { ok++; android.media.MediaScannerConnection.scanFile(act, arrayOf(t.path), null, null) } else err = r
        }
        act.runOnUiThread { Ask.toast(act, err?.let { act.getString(R.string.cloud_open_failed, it) } ?: act.getString(R.string.done_copied, ok)) }
    }
}

/** «Scarica»: i file scelti in Download/151 Storage, sul telefono. */
internal fun CloudPane.saveSelected() {
    val drive = Clouds.drive(act) ?: return
    val items = selected.values.filter { !it.isDir }
    clearSelection()
    @Suppress("DEPRECATION") val dest = File(android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS), "151 Storage")
    if (items.isEmpty()) return
    Ask.toast(act, act.resources.getQuantityString(R.plurals.cloud_saving, items.size, items.size)) // subito un segno
    io.lavora {
        var ok = 0
        var lastErr: String? = null
        for (e in items) {
            val target = File(dest, freeName(e.name) { File(dest, it).exists() })
            val err = download(drive, e, target) {}
            if (err == null) { ok++; android.media.MediaScannerConnection.scanFile(act, arrayOf(target.path), null, null) } else lastErr = err
        }
        act.runOnUiThread {
            Toast.makeText(act, if (lastErr == null) act.getString(R.string.cloud_saved) else act.getString(R.string.cloud_open_failed, lastErr), Toast.LENGTH_LONG).show()
        }
    }
}
