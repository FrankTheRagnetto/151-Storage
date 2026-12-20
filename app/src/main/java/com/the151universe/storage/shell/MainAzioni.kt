package com.the151universe.storage

import android.Manifest
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible

// MainActivity, le azioni comuni ai posti: «Altro» dei file del telefono, apri, condividi, carica, e la riga dei caricamenti.

/** Le azioni «Altro» per file e cartelle del telefono: rinomina, sposta, copia, info, apri con, preferito. */
fun MainActivity.phoneSecondary(files: List<java.io.File>, after: () -> Unit): List<SelAction> {
    val out = ArrayList<SelAction>()
    val one = files.singleOrNull()
    fun done(msg: String) { main.post { if (!isDestroyed) { Ask.toast(this, msg); after(); Gallery.refresh(this) } } }
    if (one != null) out += SelAction(R.string.rename, R.drawable.ic_edit, false) {
        Ask.name(this, R.string.rename, one.name) { n ->
            ops.execute {
                val r = try { val nf = PhoneOps.rename(this, one, n); Favorites.rename(this, Favorites.phone(one.absolutePath), Favorites.phone(nf.absolutePath)); getString(R.string.done_renamed) } catch (e: Exception) { Parole.vista(e) }
                done(r)
            }
        }
    }
    for (copy in listOf(false, true)) out += SelAction(if (copy) R.string.copy_to else R.string.move, if (copy) R.drawable.ic_copy else R.drawable.ic_folder, false) {
        // tenendo premuto più cartelle, una copia in ognuna e l'originale nell'ultima ([Cartelle.piano])
        val go = { dests: List<java.io.File> ->
            ops.execute {
                var n = 0; var err: String? = null
                val piano = Cartelle.piano(dests.map { it.absolutePath }, copy)
                for (f in files) {
                    for ((dest, comeCopia) in piano) {
                        // una copia non riuscita: l'originale resta dov'è
                        try { PhoneOps.transfer(this, f, java.io.File(dest), comeCopia) } catch (e: Exception) { err = Parole.vista(e); break }
                        if (dest == piano.last().first) n++
                    }
                }
                done(err?.let { "$it ($n done)" } ?: if (piano.size > 1) getString(R.string.done_many_folders, n, piano.size)
                    else getString(if (copy) R.string.done_copied else R.string.done_moved, n))
            }
        }
        PhonePicker.show(this, if (copy) R.string.copy_title else R.string.move_title, if (copy) R.string.copy_here else R.string.move_here, files.first().parentFile, piu = go) { dest -> go(listOf(dest)) }
    }
    if (one != null && one.isDirectory) out += SelAction(R.string.link_folder, R.drawable.ic_cloud, false) { after(); LinkUi.start(this, one) }
    if (one != null) out += SelAction(R.string.file_info, R.drawable.ic_info, false) {
        ops.execute { val t = PhoneOps.info(this, one); main.post { Ask.info(this, one.name, t) } }
    }
    if (one != null && one.isFile) out += SelAction(R.string.open_with, R.drawable.ic_open_with, false) {
        try { Ask.openWith(this, Storage.uriFor(this, one.absolutePath), Thumbs.mimeOf(one.name), one.name) } catch (_: Exception) {}
    }
    val allFav = files.isNotEmpty() && files.all { Favorites.has(this, Favorites.phone(it.absolutePath)) }
    out += SelAction(if (allFav) R.string.fav_remove else R.string.fav_add, R.drawable.ic_star, false) {
        val on = Favorites.toggle(this, files.map { Favorites.phone(it.absolutePath) })
        Ask.toast(this, getString(if (on) R.string.fav_added else R.string.fav_removed)); after()
    }
    return out
}

fun MainActivity.openMedia(items: List<MediaItem>, index: Int, from: Int, cell: View? = null, senzaRigaData: Boolean = false) {
    if (items.isEmpty()) return
    Roll.items = items
    // il visore si allarga dalla miniatura toccata; senza miniatura sale piano dissolvendo (niente taglio secco)
    val opts = if (cell != null && cell.width > 0) android.app.ActivityOptions.makeScaleUpAnimation(cell, 0, 0, cell.width, cell.height)
        else android.app.ActivityOptions.makeCustomAnimation(this, R.anim.media_open, R.anim.media_stay)
    startActivity(Intent(this, MediaActivity::class.java).putExtra(MediaActivity.EXTRA_INDEX, index).putExtra(MediaActivity.EXTRA_FROM, from)
        .putExtra(MediaActivity.EXTRA_NO_DATE_LINE, senzaRigaData), opts.toBundle())
}

fun MainActivity.openPath(path: String) {
    val uri = try { Storage.uriFor(this, path) } catch (e: Exception) { Toast.makeText(this, R.string.error_open, Toast.LENGTH_LONG).show(); return }
    open(uri, path = path)
}

fun MainActivity.openUri(uri: Uri) = open(uri)

fun MainActivity.deleteFiles(files: List<LibFile>, folders: List<String> = emptyList(), ask: Boolean = true) = deleter.startMany(files, folders, ask)

fun MainActivity.shareUris(list: List<Pair<Uri, String>>) {
    if (list.isEmpty()) return
    val uris = ArrayList(list.map { it.first })
    val mime = list.map { it.second }.distinct().singleOrNull() ?: if (list.all { it.second.startsWith("image/") }) "image/*" else "*/*"
    val send = if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
    else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
    send.type = mime
    send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    send.clipData = ClipData.newRawUri("", uris[0]).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
    try { startActivity(Intent.createChooser(send, getString(R.string.share))) } catch (_: Exception) { Toast.makeText(this, R.string.error_open, Toast.LENGTH_LONG).show() }
}

fun MainActivity.uploadSheet(items: List<UpSource>, emptyDirs: List<String> = emptyList(), onQueued: () -> Unit) = UploadSheet.show(this, items, null, emptyDirs, onQueued)

fun MainActivity.openFromProton() {
    if (!cloud.protonInstalled()) { Toast.makeText(this, R.string.proton_missing, Toast.LENGTH_LONG).show(); return }
    protonPicker.launch(arrayOf("*/*"))
}

/** Android 13+: la notifica dei caricamenti chiede il permesso, una volta, al primo caricamento. */
fun MainActivity.askNotifications() {
    if (Build.VERSION.SDK_INT < 33) return
    if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED) return
    if (prefs.getBoolean("notifAsked", false)) return
    prefs.edit().putBoolean("notifAsked", true).apply()
    notifPerm.launch(Manifest.permission.POST_NOTIFICATIONS)
}

/** La riga dei caricamenti sopra le linguette (spec §11). */
internal fun MainActivity.renderUploads() {
    val strip = findViewById<View>(R.id.upStrip)
    val s = Uploads.summaryIfReady(this) ?: return  // coda non ancora letta: la legge «coda-riprende» e poi avvisa
    val running = s.total - s.finished - s.failed > 0
    val now = System.currentTimeMillis()
    val text = findViewById<TextView>(R.id.upText)
    val meta = findViewById<TextView>(R.id.upMeta)
    val bar = findViewById<com.google.android.material.progressindicator.LinearProgressIndicator>(R.id.upBar)
    val icon = findViewById<ImageView>(R.id.upIcon)
    when {
        running -> {
            strip.isVisible = true
            strip.setBackgroundColor(ContextCompat.getColor(this, R.color.acetate_raised))
            icon.setImageResource(R.drawable.ic_upload)
            text.text = getString(R.string.up_strip_running, (s.finished + s.failed + 1).coerceAtMost(s.total), s.total)
            val cur = s.running
            val pct = if (cur != null && cur.size > 0) (cur.sent * 100 / cur.size).toInt() else 0
            // con migliaia di file piccoli la percentuale del file in corso era sempre «100 %»: conta cosa manca
            meta.text = Sizes.short(s.bytesLeft) + " left"
            bar.isVisible = true
            bar.setProgressCompat(if (s.total > 0) ((s.finished + s.failed) * 100 + pct) / s.total else 0, false)
            upDoneShownUntil = now + 4000
        }
        s.failed > 0 -> {
            strip.isVisible = true
            strip.setBackgroundColor(ContextCompat.getColor(this, R.color.vermilion_wash))
            icon.setImageResource(R.drawable.ic_retry)
            text.text = resources.getQuantityString(R.plurals.up_failed, s.failed, s.failed)
            meta.text = getString(R.string.jobs_retry)
            bar.isVisible = false
        }
        now < upDoneShownUntil && s.total > 0 -> {
            strip.isVisible = true
            strip.setBackgroundColor(ContextCompat.getColor(this, R.color.acetate_raised))
            icon.setImageResource(R.drawable.ic_cloud_done)
            text.text = getString(R.string.up_strip_done, s.finished - s.skipped, s.skipped)
            meta.text = ""
            bar.isVisible = false
            main.postDelayed({ if (!isDestroyed) renderUploads() }, upDoneShownUntil - now + 50)
            cloud.uploadsChanged()
        }
        else -> strip.isVisible = false
    }
}
