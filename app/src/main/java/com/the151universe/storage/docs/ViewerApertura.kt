package com.the151universe.storage

import android.content.Intent
import android.net.Uri
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.core.content.IntentCompat
import androidx.core.view.isVisible
import java.util.Locale
import com.the151universe.storage.ViewerActivity.Companion.TAG
import com.the151universe.storage.ViewerActivity.Companion.EXTRA_GETTONE
import com.the151universe.storage.ViewerActivity.Companion.GETTONE

// ViewerActivity, l'apertura: dall'intent al file letto, il controllo dei file privati, e la scelta di come mostrarlo.

// ---------------------------------------------------------------- apertura

internal fun ViewerActivity.load(intent: Intent) {
    var uri: Uri? = null
    var text: String? = null
    if (intent.action == Intent.ACTION_SEND) {
        uri = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
            ?: intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
        if (uri == null) text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
    } else {
        uri = intent.data
    }

    if (uri == null) {
        if (text == null) {
            showMessage(getString(R.string.error_no_file), getString(R.string.error_no_file_body), null, openWith = false)
            return
        }
        val bytes = text.toByteArray(Charsets.UTF_8)
        val i = DocInfo(null, getString(R.string.shared_text), "text/plain", bytes.size.toLong(), Kind.TEXT, text)
        safeShow(i, DocServer(this, null, "text/plain", bytes))
        return
    }

    if (vietatoQui(uri, intent)) {
        Log.w(TAG, "file privato chiesto da fuori: $uri")
        showMessage(getString(R.string.error_permission), null, null, openWith = false)
        return
    }

    toolbar.title = uri.lastPathSegment?.substringAfterLast('/') ?: ""
    // un PDF: la sua pagina subito, mentre si legge il resto del file
    if (intent.type == "application/pdf" || toolbar.title.endsWith(".pdf", true)) primaPagina(uri, Recents.find(this, uri)?.page ?: 1)
    main.postDelayed(showProgress, 250) // lo spinner compare solo se serve davvero
    val type = intent.type
    val u: Uri = uri
    io.lavora {
        try {
            Recents.tryPersist(this, u)
            val i = Resolver.resolve(this, u, type)
            val s = DocServer(this, u, serveMime(i)).apply { open() }
            main.post { if (!isDestroyed) safeShow(i, s) else s.close() }
        } catch (e: SecurityException) {
            Log.w(TAG, "permesso negato su $u", e)
            main.post {
                Recents.remove(this, u.toString())
                showMessage(getString(R.string.error_permission), null, null, openWith = false)
            }
        } catch (e: Throwable) { // anche OutOfMemoryError & co.: un file non deve mai chiudere l'app
            Log.w(TAG, "lettura fallita su $u", e)
            main.post { showMessage(getString(R.string.error_read), getString(R.string.error_read_body), e.javaClass.simpleName, openWith = false) }
        }
    }
}

/** le radici private dell'app (memoria interna, cache, Android/data) e il controllo di [fileVietato]. */
internal fun ViewerActivity.vietatoQui(uri: Uri, intent: Intent): Boolean {
    val radici = listOfNotNull(applicationInfo.dataDir, filesDir.parent, cacheDir.parent, "/data/data/$packageName",
        getExternalFilesDir(null)?.parentFile?.absolutePath, externalCacheDir?.parentFile?.absolutePath)
    val percorso = if (uri.scheme == "file") uri.path?.let { p -> runCatching { java.io.File(p).canonicalPath }.getOrDefault(p) } else null
    return fileVietato(uri.scheme, uri.authority, uri.pathSegments.firstOrNull(), percorso, Storage.authority(this), radici,
        intent.getStringExtra(EXTRA_GETTONE) == GETTONE)
}

/** show con rete di sicurezza: se mostrare il file fallisce, messaggio invece di crash. */
internal fun ViewerActivity.safeShow(i: DocInfo, s: DocServer) {
    try {
        show(i, s)
    } catch (e: Throwable) {
        Log.w(TAG, "visualizzazione fallita", e)
        try {
            showMessage(getString(R.string.error_open), getString(R.string.error_open_body), e.javaClass.simpleName, openWith = true)
        } catch (e2: Throwable) {
            Log.w(TAG, "anche il messaggio e' fallito", e2)
            Toast.makeText(this, R.string.error_open, Toast.LENGTH_LONG).show()
            finish()
        }
    }
}

internal fun ViewerActivity.serveMime(i: DocInfo): String = when (i.kind) {
    Kind.PDF -> "application/pdf"
    Kind.SVG -> "image/svg+xml"
    Kind.TEXT -> "text/plain" // i byte li decodifica la pagina (UTF-8/UTF-16/Latin-1)
    Kind.DOC -> "application/octet-stream" // li interpreta doc.html
    Kind.HTML -> "text/html"
    else -> i.mime
}

internal fun ViewerActivity.showApk() {
    val i = info ?: return
    val uri = i.uri ?: return
    clearContent()
    main.postDelayed(showProgress, 250)
    if (io.isShutdown) return
    val known = knownPath
    io.lavora {
        val r = try { ApkInspector.inspect(this, uri, known) } catch (e: Throwable) { Log.w(TAG, "APK non leggibile", e); null }
        main.post {
            if (isDestroyed) { r?.temp?.delete(); return@post }
            main.removeCallbacks(showProgress); progress.isVisible = false
            apkTemp = r?.temp
            if (r == null || r.pkg == null) {
                showMessage(getString(R.string.apk_unreadable), getString(R.string.apk_unreadable_body), null, openWith = true)
            } else try {
                content.addView(ApkInspector.view(this, r), 0)
            } catch (e: Throwable) {
                Log.w(TAG, "scheda APK fallita", e)
                showMessage(getString(R.string.apk_unreadable), null, e.javaClass.simpleName, openWith = true)
            }
        }
    }
}

internal fun ViewerActivity.show(i: DocInfo, s: DocServer) {
    if (i.kind == Kind.NOT_DOC && i.uri != null) {
        // 151 Storage: foto e video vanno al visore della galleria (nel Viewer erano «non è un documento»)
        s.close()
        try {
            startActivity(Intent(this, MediaActivity::class.java).setAction(Intent.ACTION_VIEW).setDataAndType(i.uri, i.mime)
                .putExtra(MediaActivity.EXTRA_FROM, MediaActivity.FROM_FOLDERS).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
            finish()
            return
        } catch (e: Exception) {
            android.util.Log.w("151Storage", "visore foto non aperto", e)
        }
    }
    main.removeCallbacks(showProgress)
    progress.isVisible = false
    if (i.kind != Kind.PDF) anteprimaPdf?.let { (it.parent as? ViewGroup)?.removeView(it); anteprimaPdf = null }
    info = i
    server?.close()
    server = s
    sourceMode = false
    scriptsOn = false
    otherApps = false
    checkOtherApps(i)
    toolbar.title = i.name
    toolbar.subtitle = subtitleFor(i)
    paintBand(i)
    if (i.uri != null) Recents.add(this, i)
    when (i.kind) {
        Kind.PDF -> showPdf()
        Kind.TEXT -> showText()
        Kind.SVG -> showSvg()
        Kind.DOC -> showDoc()
        Kind.HTML -> showHtml()
        Kind.MEDIA -> showMedia()
        Kind.APK -> showApk()
        Kind.NOT_DOC -> {
            // v5: foto e video non sono affar nostro (c'e' la Galleria). Niente «Mostra come testo».
            val video = i.mime.startsWith("video/")
            showMessage(getString(if (video) R.string.notdoc_video_title else R.string.notdoc_photo_title),
                getString(R.string.notdoc_body), null, openWith = true, errata = false)
        }
        Kind.UNSUPPORTED -> showMessage(getString(R.string.unsupported_title),
            getString(if (i.fmt == "djvu") R.string.unsupported_djvu else R.string.unsupported_body), null, openWith = true, asText = i.fmt != "djvu", errata = false)
    }
    updateMenu()
}

/** La fascia sotto la barra prende la tinta della sezione del documento (come la sua linguetta). */
internal fun ViewerActivity.paintBand(i: DocInfo) {
    val c = when (i.kind) {
        Kind.PDF -> Cat.PDF
        Kind.TEXT -> Library.catOf(Resolver.extOf(i.name)) ?: Cat.TEXT
        Kind.SVG, Kind.NOT_DOC, Kind.UNSUPPORTED, Kind.APK -> Library.catOf(Resolver.extOf(i.name)) ?: Cat.OTHER
        else -> Sections.catOfName(i.name)
    }
    findViewById<View>(R.id.sectionBand).setBackgroundColor(Sections.hue(this, c))
}

internal fun ViewerActivity.kindLabel(i: DocInfo): String = when (i.kind) {
    Kind.PDF -> "PDF"
    Kind.SVG -> "SVG"
    // la regola comune dei tipi ([Tipi.tipoDetto]: «Word», «Text MD»…), la stessa di Info e del PC
    Kind.NOT_DOC -> Tipi.tipoDetto(i.name)
    Kind.APK -> "Android app (APK)"
    Kind.TEXT -> Tipi.tipoDetto(i.name)
    Kind.DOC -> docLabel ?: Tipi.tipoDetto(i.name)
    Kind.HTML -> "HTML" + if (scriptsOn) " · scripts on" else ""
    Kind.MEDIA -> "Audio " + i.mime.substringAfter('/').removePrefix("x-").uppercase(Locale.ROOT).let { if (it == "MPEG") "MP3" else it }
    Kind.UNSUPPORTED -> i.mime
}

internal fun ViewerActivity.subtitleFor(i: DocInfo): String =
    if (i.size >= 0) kindLabel(i) + " · " + Sizes.short(i.size) else kindLabel(i)

internal fun ViewerActivity.clearContent() {
    web?.let { content.removeView(it); it.destroy() }
    web = null
    video?.let { it.stopPlayback() }
    video = null
    for (idx in content.childCount - 1 downTo 0) {
        val v = content.getChildAt(idx)
        if (v !== progress && v !== anteprimaPdf) content.removeViewAt(idx)
    }
    if (searchBar.isVisible) closeSearch()
}
