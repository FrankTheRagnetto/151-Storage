package com.the151universe.storage

import android.annotation.SuppressLint
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.KeyEvent
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.MediaController
import android.widget.Toast
import android.widget.VideoView
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewAssetLoader
import androidx.webkit.WebViewFeature
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.max

class ViewerActivity : AppCompatActivity() {

    companion object {
        internal const val TAG = "151Viewer"
        internal const val ORIGIN = "https://" + WebViewAssetLoader.DEFAULT_DOMAIN
        /** Oltre questa soglia il testo si tronca: una WebView con 50 MB di testo non e' "istantanea". */
        internal const val MAX_TEXT_BYTES = 8L * 1024 * 1024
        /** Formati di doc.html che sono testo: per loro ha senso «Testo sorgente». */
        private val SOURCE_FMTS = setOf("md", "eml", "mhtml", "vcf", "ics", "srt", "vtt", "csv", "tsv", "rtf",
            "ipynb", "fb2", "drawio", "excalidraw", "geo", "link", "cert", "fattura")
        /** Aperto dalla nostra schermata principale: dopo «Elimina» la Snackbar con «Annulla» la mostra lei. */
        const val EXTRA_FROM_MAIN = "from_main"
        /** Percorso vero, se lo sa gia' chi ci apre (libreria). */
        const val EXTRA_PATH = "path"
        /**
         * un segreto che vive solo in questo processo. Lo mette [MainActivity] quando apre lei un file privato
         * (cloud scaricato, copia «sul telefono»); un'altra app non lo può sapere, quindi non può farci mostrare i nostri file.
         */
        const val EXTRA_GETTONE = "gettone"
        val GETTONE: String = java.util.UUID.randomUUID().toString()
    }

    private val deleter = Deleter(this, onDeleted = ::afterDelete)

    /**
     * il percorso vero del file mostrato, per Preferito / Rinomina / Elimina. EXTRA_PATH lo può mettere
     * qualunque app («Apri con» con un file e il percorso di un altro): vale SOLO se coincide con quello che ricaviamo noi
     * dall'uri del nostro FileProvider (la libreria e i recenti ci aprono così). Altrimenti null: si lavora sull'uri mostrato.
     */
    internal val knownPath: String?
        get() = percorsoFidato(intent?.data?.let { Storage.ownPath(this, it) }, intent?.getStringExtra(EXTRA_PATH))

    internal lateinit var root: View
    internal lateinit var toolbar: MaterialToolbar
    internal lateinit var content: FrameLayout
    internal lateinit var progress: ProgressBar
    internal lateinit var searchBar: LinearLayout
    internal lateinit var searchInput: EditText
    internal lateinit var searchCount: TextView

    internal val io: ExecutorService = Executors.newSingleThreadExecutor()
    internal val main = Handler(Looper.getMainLooper())
    internal val prefs by lazy { getSharedPreferences("settings", MODE_PRIVATE) }

    internal var info: DocInfo? = null
    @Volatile internal var server: DocServer? = null
    internal var web: WebView? = null
    internal var pdfPages = 0
    internal var pdfPage = 1
    internal var chromeHidden = false
    /** Esiste almeno un'altra app (non noi) che apre questo file? Decide se mostrare «Apri con». */
    @Volatile internal var otherApps = false
    /** Vista "testo sorgente" al posto di quella formattata (Markdown, HTML, email…). */
    internal var sourceMode = false
    /** Script della pagina HTML: spenti di default, accesi solo per questa apertura. */
    internal var scriptsOn = false
    internal var video: VideoView? = null
    internal val showProgress = Runnable { progress.isVisible = true }
    internal val runFind = Runnable { find(again = false, prev = false) }

    private val assetLoader by lazy {
        WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
            .build()
    }

    internal val isNight: Boolean
        get() = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    // ---------------------------------------------------------------- ciclo di vita

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 31) {
            // niente splash: via subito la finestra di avvio di sistema
            splashScreen.setOnExitAnimationListener { it.remove() }
        }
        setContentView(R.layout.activity_viewer)
        root = findViewById(R.id.root)
        toolbar = findViewById(R.id.toolbar)
        content = findViewById(R.id.content)
        progress = findViewById(R.id.progress)
        searchBar = findViewById(R.id.searchBar)
        searchInput = findViewById(R.id.searchInput)
        searchCount = findViewById(R.id.searchCount)

        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            toolbar.updatePadding(left = bars.left, top = if (chromeHidden) 0 else bars.top, right = bars.right)
            searchBar.updatePadding(left = bars.left + dp(16), right = bars.right + dp(4))
            root.updatePadding(bottom = max(bars.bottom, ime.bottom))
            insets
        }

        toolbar.setNavigationIcon(androidx.appcompat.R.drawable.abc_ic_ab_back_material)
        toolbar.setNavigationContentDescription(androidx.appcompat.R.string.abc_action_bar_up_description)
        toolbar.setNavigationOnClickListener { finish() }
        toolbar.inflateMenu(R.menu.viewer)
        toolbar.setOnMenuItemClickListener(::onMenu)
        toolbar.title = ""

        setupSearch()
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    searchBar.isVisible -> closeSearch()
                    chromeHidden -> toggleChrome()
                    info?.kind == Kind.DOC && !sourceMode && web != null ->
                        // dentro uno ZIP o un allegato: «indietro» torna all'elenco, poi esce
                        web?.evaluateJavascript("(window.V && V.back && V.back()) || false") { r -> if (r != "true") finish() }
                    else -> finish()
                }
            }
        })

        load(intent)
        CrashLog.showIfPending(this) // se l'ultima volta l'app e' morta, il rapporto compare sopra
    }

    override fun onPause() {
        super.onPause()
        val i = info ?: return
        if (i.kind == Kind.PDF && i.uri != null && pdfPages > 0) Recents.setPage(this, i.uri, pdfPage)
    }

    /** Il pannello dell'audio resta sempre aperto: alla chiusura va tolto, o la finestra resta appesa (WindowLeaked). */
    private var closing = false
    private var audioController: MediaController? = null

    override fun onDestroy() {
        closing = true
        try { audioController?.hide() } catch (_: Exception) {}
        main.removeCallbacksAndMessages(null)
        web?.let { (it.parent as? ViewGroup)?.removeView(it); it.destroy() }
        web = null
        video?.stopPlayback()
        server?.close()
        apkTemp?.delete()
        io.shutdownNow()
        deleter.shutdown()
        super.onDestroy()
    }

    // ---------------------------------------------------------------- APK: scheda del pacchetto (PackageManager)

    internal var apkTemp: java.io.File? = null

    /** Etichetta del formato decisa da doc.html (es. "Word", "Calendario · 3 eventi"). */
    internal var docLabel: String? = null

    // ---------------------------------------------------------------- WebView (PDF, testo, SVG)

    @SuppressLint("SetJavaScriptEnabled")
    internal fun newWebView(zoomable: Boolean, pageScripts: Boolean = true, bridge: Boolean = true): WebView {
        clearContent()
        val w = WebView(this)
        w.settings.apply {
            javaScriptEnabled = pageScripts
            defaultTextEncodingName = "utf-8"
            allowFileAccess = false
            allowContentAccess = false
            domStorageEnabled = false
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            setGeolocationEnabled(false)
            mediaPlaybackRequiresUserGesture = true
            cacheMode = WebSettings.LOAD_NO_CACHE
            textZoom = 100 // la dimensione di sistema dei caratteri sfaserebbe il text layer di pdf.js
            setSupportZoom(zoomable)
            builtInZoomControls = zoomable
            displayZoomControls = false
            useWideViewPort = zoomable
            loadWithOverviewMode = zoomable
        }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.SAFE_BROWSING_ENABLE)) {
            WebSettingsCompat.setSafeBrowsingEnabled(w.settings, false)
        }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
            WebSettingsCompat.setAlgorithmicDarkeningAllowed(w.settings, false) // il tema scuro lo gestiscono le pagine
        }
        w.setBackgroundColor(ContextCompat.getColor(this, R.color.board))
        w.webViewClient = client
        w.webChromeClient = object : WebChromeClient() {
            override fun onConsoleMessage(m: ConsoleMessage): Boolean {
                Log.d(TAG, "js ${m.messageLevel()}: ${m.message()} (${m.sourceId()}:${m.lineNumber()})")
                return true
            }
        }
        // il ponte verso l'app solo sulle NOSTRE pagine: una pagina HTML aperta non lo vede mai
        if (bridge) w.addJavascriptInterface(Bridge(), "Android")
        content.addView(w, 0, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        web = w
        return w
    }

    private val client = object : WebViewClient() {
        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse {
            val u = request.url
            // Solo la nostra origine locale. Qualunque altra richiesta muore qui: l'app ha INTERNET (serve al Cloud), le pagine no.
            if (u.scheme == "https" && u.host == DocServer.HTML_HOST) {
                val s = server
                val i = info
                return if (s != null && i != null && s.handlesHtml(u)) s.serveHtml(u, htmlName(i), scriptsOn) else DocServer.error(403, "Forbidden")
            }
            if (u.scheme != "https" || u.host != WebViewAssetLoader.DEFAULT_DOMAIN) return DocServer.error(403, "Forbidden")
            server?.let { if (it.handles(u.path)) return it.serve(u) }
            return assetLoader.shouldInterceptRequest(u) ?: DocServer.error(404, "Not Found")
        }

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val u = request.url
            if (u.scheme == "https" && u.host == WebViewAssetLoader.DEFAULT_DOMAIN) return false
            if (u.scheme == "https" && u.host == DocServer.HTML_HOST) return false // pagina accanto, stesso albero
            if (u.scheme == "about" || u.scheme == "javascript" || u.scheme == "data" || u.scheme == "blob") return true
            confirmExternalLink(u) // link dentro un PDF / una pagina
            return true
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            // Il motore web e' morto (tipicamente memoria finita su un PDF enorme): non far crashare l'app.
            Log.w(TAG, "renderer morto, crash=${detail.didCrash()}")
            if (web === view) web = null
            content.removeView(view)
            view.destroy()
            showMessage("This document is too heavy for the viewer.", "Try opening it with another app.", null, openWith = true)
            return true
        }
    }

    /**
     * La pagina disegnata subito da Android (PdfRenderer, decine di ms) sopra il lettore web, finché pdf.js non è pronto:
     * prima ~0,3 s di schermo vuoto a ogni PDF (telefono di prova, filmato 01/12, #f89k). Poi sfuma via.
     */
    internal var anteprimaPdf: android.widget.ImageView? = null

    internal fun showMedia() {
        val i = info ?: return
        val uri = i.uri ?: return
        clearContent()
        val box = FrameLayout(this).apply { setBackgroundColor(ContextCompat.getColor(this@ViewerActivity, R.color.image_bg)) }
        val v = VideoView(this)
        box.addView(v, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, android.view.Gravity.CENTER))
        val isAudio = true // v5: i video non si aprono piu' qui (Kind.NOT_DOC)
        run {
            box.addView(TextView(this).apply {
                text = i.name
                setTextColor(ContextCompat.getColor(this@ViewerActivity, R.color.page_white))
                setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, resources.getDimension(R.dimen.text_prose))
                gravity = android.view.Gravity.CENTER
                setPadding(dp(24), dp(24), dp(24), dp(24))
            }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, android.view.Gravity.CENTER))
        }
        content.addView(box, 0, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        val mc = object : MediaController(this) {
            // il pannello resta visibile (audio: non c'e' immagine da guardare); «indietro» chiude la schermata
            override fun hide() { if (closing || (!isAudio && video?.isPlaying == true)) super.hide() }
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                if (event.keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) { finish(); return true }
                return super.dispatchKeyEvent(event)
            }
        }
        mc.setAnchorView(box)
        audioController = mc
        v.setMediaController(mc)
        v.setOnPreparedListener { mp ->
            main.removeCallbacks(showProgress); progress.isVisible = false
            mp.isLooping = false
            v.start()
            mc.show(0)
        }
        v.setOnErrorListener { _, what, extra ->
            Log.w(TAG, "media errore $what/$extra")
            main.post { showMessage("Can't play this file.", "This phone doesn't support its format or codec.", "$what/$extra", openWith = true) }
            true
        }
        v.setOnCompletionListener { mc.show(0) }
        box.setOnClickListener { mc.show(0) }
        video = v
        main.postDelayed(showProgress, 250)
        v.setVideoURI(uri)
    }

    /** Chiamate dalle pagine web (thread del bridge -> UI thread). */
    inner class Bridge {
        @JavascriptInterface fun onLoaded(pages: Int) = runOnUiThread {
            main.removeCallbacks(showProgress); progress.isVisible = false; viaAnteprimaPdf()
            pdfPages = pages; updateMenu()
        }
        @JavascriptInterface fun onPage(page: Int, pages: Int) = runOnUiThread { pdfPage = page; pdfPages = pages }
        @JavascriptInterface fun onFind(current: Int, total: Int, state: Int) = runOnUiThread {
            searchCount.text = if (state == 3) "…" else findLabel(current, total)
        }
        @JavascriptInterface fun onError(msg: String) = runOnUiThread {
            viaAnteprimaPdf()
            main.removeCallbacks(showProgress); progress.isVisible = false
            Log.w(TAG, "errore pagina: $msg")
        }
        @JavascriptInterface fun askPassword(wrong: Boolean) = runOnUiThread { passwordDialog(wrong) }
        @JavascriptInterface fun gotoPage() = runOnUiThread { gotoDialog() }
        @JavascriptInterface fun setTextSize(px: Float) { prefs.edit().putFloat("textSize", px).apply() }
        @JavascriptInterface fun toggleChrome() = runOnUiThread { this@ViewerActivity.toggleChrome() }
        @JavascriptInterface fun setDocTextSize(px: Float) { prefs.edit().putFloat("docTextSize", px).apply() }
        @JavascriptInterface fun onFormat(label: String) = runOnUiThread {
            docLabel = label.take(80)
            info?.let { toolbar.subtitle = subtitleFor(it) }
        }
        /** doc.html non ce l'ha fatta: schermata nativa con «Apri con» e «Mostra come testo». */
        @JavascriptInterface fun onFailed(msg: String) = runOnUiThread {
            main.removeCallbacks(showProgress); progress.isVisible = false
            Log.w(TAG, "documento non mostrabile: $msg")
            if (info?.kind == Kind.DOC) showMessage("Can't show this file", msg.take(300), null, openWith = true, asText = true)
        }
        @JavascriptInterface fun openLink(url: String) = runOnUiThread {
            val u = Uri.parse(url)
            if (u.scheme in setOf("http", "https", "mailto", "tel", "geo")) confirmExternalLink(u)
        }
        @JavascriptInterface fun toast(msg: String) = runOnUiThread { Toast.makeText(this@ViewerActivity, msg.take(200), Toast.LENGTH_LONG).show() }
    }

    // ---------------------------------------------------------------- messaggi (formato non supportato, errori)

    /**
     * Il foglietto. [errata] = qualcosa è andato storto (lettura, permesso, file rotto): fondo e filo
     * vermiglio. Senza errata è solo un formato che qui non si apre, o una foto/un video: foglietto normale.
     */
    internal fun showMessage(title: String, body: String?, extra: String?, openWith: Boolean, asText: Boolean = false, errata: Boolean = true) {
        main.removeCallbacks(showProgress)
        progress.isVisible = false
        clearContent()
        val v = layoutInflater.inflate(R.layout.view_message, content, false)
        val i = info
        v.findViewById<TextView>(R.id.msgTitle).text = title
        v.findViewById<TextView>(R.id.msgName).apply {
            text = i?.name ?: ""
            isVisible = i != null
        }
        v.findViewById<TextView>(R.id.msgMeta).apply {
            val parts = mutableListOf<String>()
            if (i != null) parts += i.mime
            if (i != null && i.size >= 0) parts += Sizes.short(i.size)
            if (extra != null && extra != i?.mime) parts += extra
            text = parts.joinToString(" · ")
            isVisible = parts.isNotEmpty()
        }
        v.findViewById<TextView>(R.id.msgBody).apply { text = body ?: ""; isVisible = body != null }
        v.findViewById<View>(R.id.msgSlip).setBackgroundResource(if (errata) R.drawable.slip_errata else R.drawable.slip)
        v.findViewById<TextView>(R.id.msgBadge).let { b ->
            // senza DocInfo (file illeggibile) il nome viene dall'indirizzo: «non-esiste.pdf» → PDF
            val name = i?.name ?: (intent?.data?.lastPathSegment ?: "")
            val label = Sections.badgeText(name).let { if (it == "?") "FILE" else it }
            Sections.paintBadge(b, Sections.catOfName(name), label, resources.getDimension(R.dimen.radius_cut))
            if (errata) {
                (b.background as android.graphics.drawable.GradientDrawable).setColor(ContextCompat.getColor(this, R.color.vermilion))
                b.setTextColor(ContextCompat.getColor(this, R.color.acetate))
            }
        }
        v.findViewById<Button>(R.id.msgPrimary).apply {
            tag = if (openWith && i?.uri != null) "openWith" else null
            isVisible = openWith && i?.uri != null && otherApps
            setOnClickListener { openWithOther() }
        }
        v.findViewById<Button>(R.id.msgSecondary).apply {
            isVisible = asText && i?.uri != null
            setOnClickListener {
                val cur = info ?: return@setOnClickListener
                try {
                    info = cur.copy(kind = Kind.TEXT, fmt = "")
                    server?.close()
                    server = DocServer(this@ViewerActivity, cur.uri, "text/plain").apply { open() }
                    toolbar.subtitle = subtitleFor(info!!)
                    showText()
                    updateMenu()
                } catch (e: Throwable) {
                    Log.w(TAG, "mostra come testo fallito", e)
                    Toast.makeText(this@ViewerActivity, R.string.error_open, Toast.LENGTH_LONG).show()
                }
            }
        }
        content.addView(v, 0)
        updateMenu()
    }

    // ---------------------------------------------------------------- menu

    internal fun updateMenu() {
        val m = toolbar.menu
        val i = info
        val k = i?.kind
        val hasFile = i?.uri != null
        val isPdf = k == Kind.PDF && web != null
        m.findItem(R.id.action_search).isVisible = web != null && (isPdf || k == Kind.TEXT || k == Kind.DOC || k == Kind.HTML)
        m.findItem(R.id.action_share).isVisible = hasFile || i?.sharedText != null
        m.findItem(R.id.action_open_with).isVisible = hasFile && otherApps && k != Kind.UNSUPPORTED
        m.findItem(R.id.action_source).apply {
            isVisible = web != null || sourceMode
            isVisible = isVisible && (k == Kind.HTML || (k == Kind.DOC && i?.fmt in SOURCE_FMTS))
            isChecked = sourceMode
        }
        m.findItem(R.id.action_scripts).apply {
            isVisible = k == Kind.HTML && !sourceMode
            isChecked = scriptsOn
        }
        m.findItem(R.id.action_goto).isVisible = isPdf && pdfPages > 1
        m.findItem(R.id.action_dark).apply {
            isVisible = isPdf
            isChecked = prefs.getBoolean("pdfDark", false)
        }
        m.findItem(R.id.action_rotate).isVisible = isPdf
        m.findItem(R.id.action_info).isVisible = i != null
        m.findItem(R.id.action_delete).isVisible = hasFile
        // 151 Storage: preferito e rinomina quando sappiamo il percorso vero del file
        val path = knownPath
        m.findItem(R.id.action_fav).apply {
            isVisible = path != null
            if (path != null) setIcon(if (Favorites.has(this@ViewerActivity, Favorites.phone(path))) R.drawable.ic_star else R.drawable.ic_star_border)
        }
        m.findItem(R.id.action_rename).isVisible = path != null
    }

    private fun onMenu(item: MenuItem): Boolean {
        when (item.itemId) {
            R.id.action_search -> openSearch()
            R.id.action_share -> share()
            R.id.action_open_with -> openWithOther()
            R.id.action_goto -> gotoDialog()
            R.id.action_dark -> {
                val v = !prefs.getBoolean("pdfDark", false)
                prefs.edit().putBoolean("pdfDark", v).apply()
                item.isChecked = v
                js("V.setDark($v)")
            }
            R.id.action_rotate -> js("V.rotate()")
            R.id.action_source -> {
                val i = info ?: return true
                sourceMode = !sourceMode
                if (sourceMode) showSource() else if (i.kind == Kind.HTML) showHtml() else showDoc()
                toolbar.subtitle = subtitleFor(i)
                updateMenu()
            }
            R.id.action_scripts -> {
                val i = info ?: return true
                if (!scriptsOn) {
                    MaterialAlertDialogBuilder(this)
                        .setTitle(R.string.scripts_title)
                        .setMessage(R.string.scripts_body)
                        .setNegativeButton(R.string.cancel, null)
                        .setPositiveButton(R.string.scripts_on) { _, _ ->
                            scriptsOn = true; showHtml(); toolbar.subtitle = subtitleFor(i); updateMenu()
                        }
                        .show()
                } else {
                    scriptsOn = false; showHtml(); toolbar.subtitle = subtitleFor(i); updateMenu()
                }
            }
            R.id.action_info -> infoDialog()
            R.id.action_fav -> knownPath?.let { p ->
                val on = Favorites.toggle(this, listOf(Favorites.phone(p)))
                Toast.makeText(this, if (on) R.string.fav_added else R.string.fav_removed, Toast.LENGTH_SHORT).show()
                updateMenu()
            }
            R.id.action_rename -> knownPath?.let { p ->
                val f = java.io.File(p)
                Ask.name(this, R.string.rename, f.name) { n ->
                    try {
                        val nf = PhoneOps.rename(this, f, n)
                        Favorites.rename(this, Favorites.phone(p), Favorites.phone(nf.absolutePath))
                        intent.putExtra(EXTRA_PATH, nf.absolutePath)
                        // l'uri segue il nome nuovo, così knownPath continua a fidarsi del percorso
                        try { intent.data = Storage.uriFor(this, nf.absolutePath) } catch (_: Exception) {}
                        toolbar.title = nf.name
                        Library.refresh(this, force = true)
                        Toast.makeText(this, R.string.done_renamed, Toast.LENGTH_SHORT).show()
                    } catch (e: Exception) { Toast.makeText(this, Parole.vista(e), Toast.LENGTH_LONG).show() }
                }
            }
            R.id.action_delete -> {
                val i = info ?: return true
                val ref = referrer?.takeIf { it.scheme == "android-app" }?.host
                deleter.start(i.uri, knownPath, i.name, ref)
            }
            else -> return false
        }
        return true
    }

    /** File cancellato: via dal visualizzatore. L'avviso (con «Annulla» se si puo') lo da' chi ci ha aperto. */
    private fun afterDelete(d: Deleted) {
        video?.stopPlayback()
        if (intent?.getBooleanExtra(EXTRA_FROM_MAIN, false) == true) {
            TrashHandoff.pending = d
        } else {
            Toast.makeText(applicationContext, if (d.inTrash) R.string.moved_to_trash else R.string.deleted, Toast.LENGTH_LONG).show()
        }
        finish()
    }

    internal var lastQuery = ""

    internal fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}

/**
 * [dato] (EXTRA_PATH, chiunque lo può scrivere) vale solo se è uguale a [nostro], il percorso che l'app stessa ricava
 * dall'uri (Storage.ownPath). Fuori dalla classe perché le prove sul PC la chiamino senza Android.
 */
fun percorsoFidato(nostro: String?, dato: String?): String? =
    if (nostro != null && dato != null && java.io.File(dato).path == java.io.File(nostro).path) dato else null

/**
 * un'altra app («Apri con», Condividi) poteva farci mostrare un NOSTRO file privato —
 * file:///data/data/…/shared_prefs, la coda dei caricamenti, una copia del cloud — perché a leggerlo siamo noi.
 * Vietato: file:// dentro una [radici] privata, o il nostro FileProvider fuori da «storage» (cloud/, offline/),
 * se chi apre non porta il [gettoneGiusto]. [percorso] arriva già canonico (niente risalite né link).
 */
fun fileVietato(schema: String?, autorita: String?, primoPezzo: String?, percorso: String?, nostraAutorita: String,
                radici: List<String>, gettoneGiusto: Boolean): Boolean {
    if (gettoneGiusto) return false
    if (schema == "file") {
        val p = percorso ?: return true
        return radici.any { r -> val rr = r.trimEnd('/'); rr.isNotEmpty() && (p == rr || p.startsWith("$rr/")) }
    }
    return schema == "content" && autorita == nostraAutorita && primoPezzo != "storage"
}
