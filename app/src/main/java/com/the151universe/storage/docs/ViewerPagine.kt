package com.the151universe.storage

import android.content.pm.PackageManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.util.Log
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.isVisible
import com.the151universe.storage.ViewerActivity.Companion.TAG
import com.the151universe.storage.ViewerActivity.Companion.ORIGIN
import com.the151universe.storage.ViewerActivity.Companion.MAX_TEXT_BYTES

// ViewerActivity, le pagine web del visore: PDF (con la prima pagina subito), testo, documenti, HTML, SVG, e i comandi a pdf.js.

internal fun ViewerActivity.pageUrl(page: String, params: Map<String, String>): String {
    val b = Uri.Builder().path("/assets/viewer/$page")
    params.forEach { (k, v) -> b.appendQueryParameter(k, v) }
    return ORIGIN + b.build().toString()
}

internal fun ViewerActivity.showPdf() {
    val i = info ?: return
    val s = server ?: return
    pdfPages = 0
    pdfPage = i.uri?.let { Recents.find(this, it)?.page } ?: 1
    val size = if (s.fdSize > 0) s.fdSize else i.size
    val w = newWebView(zoomable = false)
    main.postDelayed(showProgress, 250)
    if (anteprimaPdf == null) i.uri?.let { primaPagina(it, pdfPage) }
    w.loadUrl(
        pageUrl(
            "pdf.html", mapOf(
                "src" to s.basePath,
                "size" to size.toString(),
                "seek" to if (s.seekable && size > 0) "1" else "0",
                "page" to pdfPage.toString(),
                "dark" to if (prefs.getBoolean("pdfDark", false)) "1" else "0",
                "theme" to if (isNight) "dark" else "light",
            )
        )
    )
}
internal fun ViewerActivity.primaPagina(uri: Uri, pagina: Int) {
    if (prefs.getBoolean("pdfDark", false)) return // pagine invertite: l'anteprima chiara lampeggerebbe
    val iv = android.widget.ImageView(this).apply { adjustViewBounds = true; scaleType = android.widget.ImageView.ScaleType.FIT_START }
    content.addView(iv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        .apply { topMargin = (6 * resources.displayMetrics.density).toInt() })
    anteprimaPdf = iv
    val larga = resources.displayMetrics.widthPixels
    Thread {
        val b = try {
            contentResolver.openFileDescriptor(uri, "r")?.use { fd ->
                android.graphics.pdf.PdfRenderer(fd).use { r ->
                    r.openPage((pagina - 1).coerceIn(0, r.pageCount - 1)).use { p ->
                        val bm = android.graphics.Bitmap.createBitmap(larga, maxOf(1, larga * p.height / maxOf(1, p.width)), android.graphics.Bitmap.Config.ARGB_8888)
                        bm.eraseColor(ContextCompat.getColor(this, R.color.page_white))
                        p.render(bm, null, null, android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY); bm
                    }
                }
            }
        } catch (_: Throwable) { null } // protetto da password, rotto: resta il lettore web come prima
        runOnUiThread { if (anteprimaPdf === iv && b != null) iv.setImageBitmap(b) }
    }.start()
}
internal fun ViewerActivity.viaAnteprimaPdf() {
    val iv = anteprimaPdf ?: return
    anteprimaPdf = null
    // pdf.js ha il documento: il tempo di disegnare la prima pagina, poi l'anteprima sfuma
    main.postDelayed({ iv.animate().alpha(0f).setDuration(150).withEndAction { (iv.parent as? ViewGroup)?.removeView(iv) }.start() }, 250)
}

internal fun ViewerActivity.showText(lang: String? = null) {
    val i = info ?: return
    val s = server ?: return
    val w = newWebView(zoomable = false)
    w.setFindListener { active, total, done ->
        if (done || total > 0) searchCount.text = findLabel(if (total > 0) active + 1 else 0, total)
    }
    w.loadUrl(
        pageUrl(
            "text.html", mapOf(
                "src" to s.basePath,
                "size" to i.size.toString(),
                "max" to MAX_TEXT_BYTES.toString(),
                "name" to i.name,
                "json" to if (i.mime.contains("json") || Resolver.extOf(i.name) == "json") "1" else "0",
                "fs" to prefs.getFloat("textSize", 14f).toString(),
                "lang" to (lang ?: i.fmt),
                "theme" to if (isNight) "dark" else "light",
            )
        )
    )
}

// ---------------------------------------------------------------- documenti (doc.html), HTML, audio/video

internal fun ViewerActivity.showDoc() {
    val i = info ?: return
    val s = server ?: return
    docLabel = null
    val w = newWebView(zoomable = true)
    w.setFindListener { active, total, done ->
        if (done || total > 0) searchCount.text = findLabel(if (total > 0) active + 1 else 0, total)
    }
    main.postDelayed(showProgress, 250)
    w.loadUrl(
        pageUrl(
            "doc.html", mapOf(
                "src" to s.basePath,
                "size" to (if (s.fdSize > 0) s.fdSize else i.size).toString(),
                "name" to i.name,
                "fmt" to i.fmt.ifBlank { "auto" },
                "fs" to prefs.getFloat("docTextSize", 16f).toString(),
                "theme" to if (isNight) "dark" else "light",
            )
        )
    )
}

internal fun ViewerActivity.htmlName(i: DocInfo): String = i.name.replace('/', '_').ifBlank { "pagina.html" }

internal fun ViewerActivity.showHtml() {
    val i = info ?: return
    val s = server ?: return
    val w = newWebView(zoomable = true, pageScripts = scriptsOn, bridge = false)
    w.setBackgroundColor(ContextCompat.getColor(this, R.color.page_white))
    w.setFindListener { active, total, done ->
        if (done || total > 0) searchCount.text = findLabel(if (total > 0) active + 1 else 0, total)
    }
    w.loadUrl(s.htmlUrl(htmlName(i)))
}

/** Vista sorgente: la pagina del testo, con i colori della sintassi quando ha senso. */
internal fun ViewerActivity.showSource() {
    val i = info ?: return
    val ext = Resolver.extOf(i.name)
    val lang = when {
        i.kind == Kind.HTML -> "xml"
        i.fmt == "md" -> "markdown"
        i.fmt == "ipynb" || i.fmt == "excalidraw" || ext == "geojson" || ext == "json" -> "json"
        i.fmt == "drawio" || i.fmt == "fb2" || i.fmt == "fattura" || ext == "gpx" || ext == "kml" || ext == "webloc" -> "xml"
        i.fmt == "link" -> "ini"
        else -> ""
    }
    showText(lang)
}

/** queryIntentActivities escludendo noi: se nessun'altra app apre il file, «Apri con» non compare. */
internal fun ViewerActivity.checkOtherApps(i: DocInfo) {
    val uri = i.uri ?: return
    if (io.isShutdown) return
    io.lavora {
        val found = try {
            val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, i.mime.takeIf { it.isNotBlank() } ?: "*/*")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            val list = if (Build.VERSION.SDK_INT >= 33) {
                packageManager.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong()))
            } else {
                @Suppress("DEPRECATION") packageManager.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
            }
            list.any { it.activityInfo?.packageName != packageName }
        } catch (e: Exception) {
            Log.w(TAG, "queryIntentActivities fallita", e)
            false
        }
        main.post {
            if (isDestroyed || info?.uri != uri) return@post
            otherApps = found
            updateMenu()
            content.findViewById<Button>(R.id.msgPrimary)?.let { b -> b.isVisible = found && b.tag == "openWith" }
        }
    }
}

internal fun ViewerActivity.showSvg() {
    val s = server ?: return
    val w = newWebView(zoomable = true)
    w.loadUrl(pageUrl("svg.html", mapOf("src" to s.basePath, "theme" to if (isNight) "dark" else "light")))
}

internal fun ViewerActivity.js(code: String) {
    web?.evaluateJavascript("window.V && ($code)", null)
}

internal fun ViewerActivity.toggleChrome() {
    val k = info?.kind
    if (!chromeHidden && k != Kind.SVG) return
    chromeHidden = !chromeHidden
    toolbar.isVisible = !chromeHidden
    val c = WindowCompat.getInsetsController(window, window.decorView)
    if (chromeHidden) {
        c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        c.hide(WindowInsetsCompat.Type.systemBars())
    } else {
        c.show(WindowInsetsCompat.Type.systemBars())
    }
    ViewCompat.requestApplyInsets(root)
}
