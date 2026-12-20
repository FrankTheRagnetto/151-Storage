package com.the151universe.storage

import android.graphics.ImageDecoder
import android.os.Build
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.util.concurrent.Executors

/**
 * Il visore (spec §8): foto e video a tutto schermo, si sfoglia a destra e sinistra, si pizzica.
 * Il rullino arriva da chi apre (Foto, una cartella, il cloud) via [Roll]; da un'altra app arriva un
 * file solo («Apri con»). Barre d'acetato in alto e in basso, un tocco le nasconde.
 */
class MediaActivity : AppCompatActivity() {
    internal lateinit var pager: ViewPager2
    internal lateinit var toolbar: MaterialToolbar
    internal lateinit var top: View
    internal lateinit var bottom: View
    internal var items: MutableList<MediaItem> = mutableListOf()
    private var from = FROM_PHOTOS
    internal var chrome = true
    internal val io = Executors.newFixedThreadPool(2)
    /**
     * Pronte prima di arrivarci: mentre guardi una foto, le anteprime di quelle accanto
     * (±1, ±2) stanno già in memoria e quelle del cloud vicine (+1, +2, −1) già scaricate, così scorrendo compaiono subito.
     * Una fila sola, a bassa priorità: non ruba niente alla foto che stai guardando.
     */
    private val pre = java.util.concurrent.ThreadPoolExecutor(1, 1, 30, java.util.concurrent.TimeUnit.SECONDS,
        object : java.util.concurrent.LinkedBlockingDeque<Runnable>() { override fun offer(e: Runnable) = offerFirst(e) /* l'ultima chiesta per prima */ }) { r -> Thread({ android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND); r.run() }, "visore-prima") }
    private val preDone = java.util.Collections.synchronizedSet(HashSet<String>())
    /** #tq8m le anteprime del visore: una fila loro, mai dietro ai file interi delle vicine; l'ultima chiesta per prima. */
    private val anteprime = java.util.concurrent.ThreadPoolExecutor(1, 1, 30, java.util.concurrent.TimeUnit.SECONDS,
        object : java.util.concurrent.LinkedBlockingDeque<Runnable>() { override fun offer(e: Runnable) = offerFirst(e) }) { r -> Thread(r, "visore-anteprime") }
    /** #tq8m le foto intere che la pagina aperta sta portando giù: le vicine aspettano (su 4G si dividevano la linea). */
    private val pieneInCorso = java.util.concurrent.atomic.AtomicInteger()
    /** #tq8m la foto intera della pagina che si guarda, mentre arriva (le pagine accanto aspettano lei). */
    private val pagineInArrivo: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    /** Un video parte da solo solo quando ti FERMI su di lui (non mentre scorri via veloce). */
    internal val autoPlay = Runnable { startIfVideo() }
    internal val deleter by lazy { Deleter(this, onDeleted = {}, onDeletedMany = ::afterDelete) }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        deleter // registra il launcher prima di onStart
        setContentView(R.layout.activity_media)
        pager = findViewById(R.id.mPager)
        toolbar = findViewById(R.id.mToolbar)
        top = findViewById(R.id.mTop)
        bottom = findViewById(R.id.mBottom)
        from = intent.getIntExtra(EXTRA_FROM, FROM_PHOTOS)
        rigaData = !intent.getBooleanExtra(EXTRA_NO_DATE_LINE, false)
        filaPronta = Roll.filaPronta.also { Roll.filaPronta = false }
        val m0 = Roll.mucchio.also { Roll.mucchio = -1 }
        // le date sistemate altrove (PC, un altro telefono) arrivano prima di guardare
        io.lavora { try { if (Clouds.drive(this)?.let { RegistroDate.attivo?.allinea(it) } == true) { elette.clear(); runOnUiThread { if (!isDestroyed) updateTitle() } } } catch (_: Exception) {} }
        // #so05 passo 2: e i ✓ messi altrove
        Giudice.spingi(this)

        val external = intent.action == Intent.ACTION_VIEW && intent.data != null && Roll.items == null
        items = if (external) {
            val u = intent.data!!
            val (n, s) = Storage.nameAndSize(this, u)
            val name = n ?: u.lastPathSegment ?: "?"
            val mime = intent.type ?: contentResolver.getType(u) ?: Thumbs.mimeOf(name)
            val path = Storage.realPath(this, u, name, s)
            mutableListOf(MediaItem(u.hashCode().toLong(), u, path, name, s, 0, 0, 0, mime, mime.startsWith("video/"), "", 0))
        } else (Roll.items ?: emptyList()).toMutableList()
        Roll.items = null
        if (items.isEmpty()) { finish(); return }
        if (m0 >= 0 && !external) { random = true; items.forEach { mucchioDi[it] = m0 } }
        preparePages()
        fromApp = !external
        // chiudendo, il visore sfuma e si ritira un poco invece di sparire di colpo; Android 14+ lo vuole qui
        if (android.os.Build.VERSION.SDK_INT >= 34) overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, R.anim.media_stay, R.anim.media_close)

        // UN visore solo: stesso aspetto da Media, Phone, Cloud, Recenti e «Apri con» — la fascia è sempre quella di Media
        // la riga sotto la testata veste il colore del posto da cui si arriva (prima sempre teal di Media, anche nel Cloud blu)
        findViewById<View>(R.id.mBand).setBackgroundColor(ContextCompat.getColor(this,
            when (from) { FROM_CLOUD -> R.color.place_cloud; FROM_FOLDERS -> R.color.place_folder; else -> R.color.place_photo }))
        toolbar.setNavigationIcon(R.drawable.ic_close)
        toolbar.setNavigationContentDescription(R.string.close)
        toolbar.setNavigationOnClickListener { finish() }
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.mRoot)) { _, insets ->
            val b = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            toolbar.updatePadding(left = b.left, top = b.top, right = b.right)
            bottom.updatePadding(left = b.left, right = b.right, bottom = b.bottom)
            insets
        }
        buildActions()
        pager.adapter = PageAdapter()
        // la vicina si prepara dal fotogramma DOPO il primo (il post parte quando la finestra c'è): il primo resta
        // per la pagina che si guarda, e la sua foto intera non si contende la CPU con quella della vicina
        pager.post { if (!isDestroyed) pager.offscreenPageLimit = 1 }
        pager.setCurrentItem(intent.getIntExtra(EXTRA_INDEX, 0).coerceIn(0, items.size - 1), false)
        pager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                // da che parte si è andati per ultimi (frecce, dito, A/S); un'eliminazione non conta
                if (!togliendo && lastPos >= 0 && position != lastPos) lastDir = if (position > lastPos) 1 else -1
                lastPos = position
                if (fromApp) Roll.seen = items.getOrNull(position) // tornando all'app il foglio la tiene in vista
                // #cl12 Random continua: all'ultima foto il mucchio dopo arriva già (20 nuove), alla prima quello prima
                if (random) {
                    items.getOrNull(position)?.let { mucchioDi[it] }?.let { MucchiRandom.mostrato = it }
                    if (position == items.size - 1) caricaDopo() else if (position == 0 && !togliendo) caricaPrima()
                }
                stopVideo(); updateTitle(); prefetch(position)
                tick.removeCallbacks(autoPlay); tick.postDelayed(autoPlay, SETTLE_MS)
            }
            override fun onPageScrollStateChanged(state: Int) {
                // si riprende a contare solo da fermi: un dito che scorre non fa partire niente
                if (state != ViewPager2.SCROLL_STATE_IDLE) tick.removeCallbacks(autoPlay)
                else { tick.removeCallbacks(autoPlay); tick.postDelayed(autoPlay, SETTLE_MS) }
            }
        })
        // aperto sull'ultima (o sulla prima) di un mucchio di Random, il mucchio dopo (o prima) è già pronto
        if (random) pager.post { if (!isDestroyed) { if (pager.currentItem == items.size - 1) caricaDopo() else if (pager.currentItem == 0) caricaPrima() } }
        toolbar.setOnMenuItemClickListener {
            when (it.itemId) {
                1 -> star()
                2 -> rotate()
                3 -> undo()
                4 -> redo()
            }
            true
        }
        findViewById<View>(R.id.mDateTag).apply { setOnClickListener { fixDate() }; tooltipText = getString(R.string.judge_date_hint) }
        CatenaTelefono.ascolta += catenaCambiata
        updateTitle()
        prefetch(pager.currentItem)
        tick.postDelayed(autoPlay, SETTLE_MS) // aperto su un video: parte da solo
    }

    private var fromApp = false
    /** false in Random, Random day e
     *  On this day, dove la riga «⚠ Tap to fix the date» non si mostra (Fix date resta in More). */
    internal var rigaData = true
    /** vedi [Roll.filaPronta]. «N of M» non cambia mai sotto le mani («1 of 16» → «of 18» → «of 17»). */
    internal var filaPronta = false
    /**
     * +1 l'ultimo passo è andato avanti (o nessun passo), -1 indietro. Dopo D si continua da quella parte.
     */
    internal var lastDir = 1
    internal var lastPos = -1
    internal var togliendo = false

    /**
     * le pagine (quella aperta e la vicina) si gonfiano su un altro filo mentre Android apre la finestra, invece
     * che dentro il primo fotogramma (traccia telefono di prova 01/12: 2 × page_media = 9–11 ms dei 26–52 ms di quel fotogramma).
     * Il pager le prende già fatte; se non sono pronte in tempo le gonfia lui, come prima.
     */
    private var readyPages: java.util.concurrent.Future<List<View>>? = null
    private val spare = ArrayDeque<View>()

    private fun preparePages() {
        val inf = layoutInflater.cloneInContext(this)
        val n = minOf(items.size, 2)
        readyPages = try { io.submit<List<View>> {
            List(n) { inf.inflate(R.layout.page_media, null, false).apply { layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT) } }
        } } catch (_: Exception) { null }
    }

    private fun readyPage(): View? {
        readyPages?.let { f ->
            readyPages = null
            try { spare.addAll(f.get(PAGE_WAIT_MS, java.util.concurrent.TimeUnit.MILLISECONDS)) } catch (_: Exception) { f.cancel(false) }
        }
        return spare.removeFirstOrNull()
    }

    override fun finish() {
        super.finish()
        if (android.os.Build.VERSION.SDK_INT < 34) @Suppress("DEPRECATION") overridePendingTransition(R.anim.media_stay, R.anim.media_close)
    }

    /** il bottone Undo si accende e si spegne con la catena. */
    private val catenaCambiata: () -> Unit = { runOnUiThread { if (!isDestroyed) buildMenu() } }

    override fun onDestroy() { CatenaTelefono.ascolta -= catenaCambiata; tick.removeCallbacks(autoPlay); stopVideo(); io.shutdownNow(); pre.shutdownNow(); vic.shutdownNow(); tenuti.shutdownNow(); super.onDestroy() }

    internal fun pageHolder(pos: Int) = (pager.getChildAt(0) as? RecyclerView)?.findViewHolderForAdapterPosition(pos) as? PageAdapter.VH

    private fun startIfVideo() {
        if (isDestroyed || video != null || exo != null || pager.scrollState != ViewPager2.SCROLL_STATE_IDLE) return
        val pos = pager.currentItem
        val m = items.getOrNull(pos)?.takeIf { it.isVideo } ?: return
        val h = pageHolder(pos) ?: return
        if (h.item === m && h.error.isVisible.not()) playInline(h, m)
    }

    /** Prepara le vicine: anteprime in memoria (telefono), file scaricati (cloud, solo foto fino a 30 MB). */
    private fun prefetch(pos: Int) {
        val px = 512
        for (d in intArrayOf(-2, 2, -1, 1)) { // la fila serve l'ultima chiesta per prima: +1 prima di tutte
            val m = items.getOrNull(pos + d) ?: continue
            val c = m.cloud
            val key = if (c != null) "c" + c.path + c.size else "m${m.id}"
            if (!preDone.add(key)) continue
            pre.lavora {
                try {
                    if (c == null) {
                        if (Thumbs.cached(key) == null) (Thumbs.ofMedia(this, m, px) ?: m.path?.let { Thumbs.ofFile(this, java.io.File(it), px) })?.let { Thumbs.remember(key, it) }
                    } else {
                        if (Thumbs.cached(key) == null) CloudThumbs.ready(this, c)?.let { Thumbs.remember(key, it) }
                        if (!m.isVideo && d != -2 && c.size in 0..PREFETCH_MAX && CloudFiles.ready(this, c) == null) {
                            // #tq8m prima la foto che stai guardando, poi le vicine (al più 60 s di attesa)
                            var attesa = 0
                            while (pieneInCorso.get() > 0 && attesa++ < 300) Thread.sleep(200)
                            Clouds.drive(this)?.let { CloudFiles.fetch(this, it, c) }
                        }
                    }
                } catch (_: Exception) { preDone.remove(key) }
            }
        }
    }
    override fun onPause() { video?.pause(); exo?.pausa(); playing = false; progress?.let { tick.removeCallbacks(it) }; super.onPause() }

    /** Tastiera e DeX: A/S/D come i bottoni, frecce per scorrere. Solo senza Ctrl/Alt/Meta (le scorciatoie restano loro). */
    override fun dispatchKeyEvent(ev: android.view.KeyEvent): Boolean {
        val k = ev.keyCode
        val nostro = k == android.view.KeyEvent.KEYCODE_A || k == android.view.KeyEvent.KEYCODE_S || k == android.view.KeyEvent.KEYCODE_D ||
            k == android.view.KeyEvent.KEYCODE_DPAD_LEFT || k == android.view.KeyEvent.KEYCODE_DPAD_RIGHT
        if (!nostro || ev.isCtrlPressed || ev.isAltPressed || ev.isMetaPressed) return super.dispatchKeyEvent(ev)
        if (ev.action == android.view.KeyEvent.ACTION_DOWN) when (k) {
            android.view.KeyEvent.KEYCODE_DPAD_LEFT -> if (pager.currentItem > 0) pager.setCurrentItem(pager.currentItem - 1, true)
            android.view.KeyEvent.KEYCODE_DPAD_RIGHT -> if (pager.currentItem + 1 < items.size) pager.setCurrentItem(pager.currentItem + 1, true)
                else if (random) current?.let { avanti(it) }
            // A, S, D una volta per pressione: tenere premuto non giudica dieci foto
            android.view.KeyEvent.KEYCODE_A -> if (ev.repeatCount == 0) keep()
            android.view.KeyEvent.KEYCODE_S -> if (ev.repeatCount == 0) star()
            android.view.KeyEvent.KEYCODE_D -> if (ev.repeatCount == 0) delete()
        }
        return true
    }

    internal val current get() = items.getOrNull(pager.currentItem)

    /** ciò che è uscito dalla fila in questo visore (cestino, sposta), per rimetterlo a posto se Undo lo riporta. */
    internal val tolte = java.util.concurrent.ConcurrentHashMap<String, Pair<MediaItem, Int>>()

    // ------------------------------------------------------------ #cl12 Random continua («2 of course»)

    /** Aperto da Random: le foto vengono a mucchi ([MucchiRandom]); [mucchioDi] = il mucchio di ogni foto della fila. */
    internal var random = false
    internal val mucchioDi = java.util.IdentityHashMap<MediaItem, Int>()
    internal var caricando = false
    internal var finendo = false

    private fun afterDelete(d: DeletedMany) {
        val m = current ?: return
        if (d.trashed.isEmpty() && d.gone == 0) return
        Gallery.remove(setOf(m.id))
        removeCurrent(m)
        Toast.makeText(this, if (d.trashed.isNotEmpty()) R.string.moved_to_trash else R.string.deleted, Toast.LENGTH_SHORT).show()
    }

    /** la data che ogni vista mostra, per voce (si rifà dopo un «Fix date»). */
    internal val elette = java.util.concurrent.ConcurrentHashMap<String, LeggeData.Eletta>()

    internal fun info() {
        val m = current ?: return
        val lines = buildList {
            val el = elette[m.uri.toString()]
            if (el != null) add((if (el.oraVera) Dates.withTime(el.ms) else Dates.short(el.ms)) + " — " + el.fonte.parole)
            else if (m.time > 0) add(Dates.short(m.time) + " — " + LeggeData.Fonte.OROLOGIO.parole) // l'orologio del file, detto
            if (m.size > 0) add(Sizes.short(m.size))
            if (m.album.isNotEmpty()) add("Album: " + m.album)
            m.path?.let { add(PhoneOps.placeLabel(it)) }
            m.cloud?.let { add("In the cloud › " + it.path.substringBeforeLast('/', "").replace("/", " › ").ifEmpty { "Cloud" }) }
            if (Uploads.isUploaded(this@MediaActivity, m.path ?: m.uri.toString(), m.size)) add(getString(R.string.already_in_cloud))
        }
        MaterialAlertDialogBuilder(this).setTitle(m.name).setMessage(lines.joinToString("\n")).setPositiveButton(R.string.ok, null).show()
    }

    // ------------------------------------------------------------ simili in fila: una dopo l'altra, non affiancate

    /** Un filo suo: l'indice e le voci del gruppo non stanno in coda dietro alla foto intera ([io]). */
    internal val vic = Executors.newSingleThreadExecutor()
    /** Le copie uguali e le simili (percorsi) dei gruppi già messi in fila: non si rifà il lavoro a ogni pagina. */
    internal val gruppi = HashMap<String, List<String>>()

    internal inner class PageAdapter : RecyclerView.Adapter<PageAdapter.VH>() {
        private val maxPx = minOf(2560, maxOf(resources.displayMetrics.widthPixels, resources.displayMetrics.heightPixels) * 2)
        override fun getItemCount() = items.size
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = VH(readyPage() ?: layoutInflater.inflate(R.layout.page_media, parent, false))

        override fun onBindViewHolder(h: VH, pos: Int) {
            val m = items[pos]
            h.item = m
            h.image.setImageDrawable(null)
            h.error.isVisible = false
            h.play.isVisible = false
            h.spin.isVisible = true
            h.image.onTap = { toggleChrome() }
            h.image.tag = null
            h.itemView.tag = "pagehost$pos"
            h.videoHost.isVisible = false; h.videoHost.removeAllViews(); h.controls.isVisible = false
            h.image.isVisible = true
            h.image.onSwipeDown = { finish() }
            // subito qualcosa da guardare: la miniatura in memoria o l'anteprima del cloud già sul telefono, poi la foto intera
            val early = Thumbs.cached("m${m.id}") ?: m.cloud?.let { Thumbs.cached("c" + it.path + it.size) ?: CloudThumbs.ready(this@MediaActivity, it) }
            early?.let { h.image.setImageBitmap(it) }
            // l'anteprima condivisa lassù (~50 KB) prima della foto intera
            val nube = m.cloud
            if (early == null && nube != null && !m.isVideo) anteprime.execute {
                if (h.item !== m) return@execute
                val t0 = android.os.SystemClock.uptimeMillis()
                val b = Clouds.drive(this@MediaActivity)?.let { d -> try { CloudThumbs.soloAnteprima(this@MediaActivity, d, nube) } catch (_: Exception) { null } } ?: return@execute
                Thumbs.remember("c" + nube.path + nube.size, b)
                runOnUiThread { if (h.item === m && h.image.drawable == null) { h.image.setImageBitmap(b); Motion.fadeIn(h.image, Motion.SHORT)
                    Diario.i("151Storage", "tq8m visore: anteprima di ${nube.name} in ${android.os.SystemClock.uptimeMillis() - t0} ms") } }
            }
            if (early == null && m.cloud == null) pre.lavora {
                // nessuna anteprima pronta: quella del sistema (veloce) mentre arriva la foto intera
                val b = try { Thumbs.ofMedia(this@MediaActivity, m, 512) } catch (_: Exception) { null } ?: return@lavora
                Thumbs.remember("m${m.id}", b)
                runOnUiThread { if (h.item === m && h.image.drawable == null) { h.image.setImageBitmap(b); Motion.fadeIn(h.image, Motion.SHORT) } }
            }
            val key = m.uri.toString()
            h.image.tag = key
            io.lavora {
                var anim: android.graphics.drawable.Drawable? = null
                val b = try {
                    val c = m.cloud
                    if (c != null) {
                        // foto del cloud: si scarica adesso (o si usa la copia già sul telefono); il video si guarda mentre arriva
                        if (m.isVideo) CloudFiles.ready(this@MediaActivity, c)?.let { Thumbs.ofFile(this@MediaActivity, it, 1024) }
                        else Clouds.drive(this@MediaActivity)?.let { d ->
                            // #tq8m la linea lenta che cade non è «Can't show this photo»: si riprova da soli finché la pagina è questa
                            // #tq8m le pagine accanto (il pager le prepara fuori schermo) aspettano la foto che stai guardando:
                            // su 4G tre foto intere insieme si dividevano la linea (telefono di prova 15/12: 13,9 MB mai arrivata in 25 s)
                            var attesa = 0
                            while (pos != pager.currentItem && pagineInArrivo.isNotEmpty() && h.image.tag == key && attesa++ < 300) Thread.sleep(200)
                            val t0 = android.os.SystemClock.uptimeMillis()
                            val miaPagina = pos == pager.currentItem
                            if (miaPagina) pagineInArrivo += key
                            pieneInCorso.incrementAndGet()
                            val f = try {
                                var cadute = 0
                                var preso: java.io.File? = null
                                while (preso == null) {
                                    try { preso = CloudFiles.fetch(this@MediaActivity, d, c) } catch (x: Exception) {
                                        if (!CloudThumbs.diRete(x) || h.image.tag != key || cadute >= 5) throw x
                                        Diario.i("151Storage", "tq8m visore: ${c.name} ${x.message}, riprovo")
                                        Thread.sleep(1_500L shl minOf(cadute++, 3))
                                    }
                                }
                                preso
                            } finally { pieneInCorso.decrementAndGet(); if (miaPagina) pagineInArrivo -= key }
                            Diario.i("151Storage", "tq8m visore: ${c.name} intera in ${android.os.SystemClock.uptimeMillis() - t0} ms")
                            Thumbs.decodeFull(this@MediaActivity, android.net.Uri.fromFile(f), maxPx)
                                // un'anteprima di altre proporzioni si rifà da questa foto (la prossima volta niente salto)
                                ?.also { piena -> if (CloudThumbs.riallinea(this@MediaActivity, c, piena)) Thumbs.forget("c" + c.path + c.size) }
                        }
                    }
                    else if (m.isVideo) Thumbs.ofMedia(this@MediaActivity, m, 1024) ?: m.path?.let { Thumbs.ofFile(this@MediaActivity, java.io.File(it), 1024) }
                    else Thumbs.decodeFull(this@MediaActivity, m.uri, maxPx)
                } catch (e: Throwable) { null }
                // GIF e WebP animate si muovono dentro il visore (prima il primo fotogramma fermo)
                if (b != null && !m.isVideo && Build.VERSION.SDK_INT >= 28 && Animate.forse(m.name, m.mime)) anim = try {
                    val src = m.cloud?.let { c -> CloudFiles.ready(this@MediaActivity, c)?.let { ImageDecoder.createSource(it) } }
                        ?: ImageDecoder.createSource(contentResolver, m.uri)
                    ImageDecoder.decodeDrawable(src).takeIf { it is android.graphics.drawable.AnimatedImageDrawable }
                } catch (_: Throwable) { null }
                runOnUiThread {
                    if (h.image.tag != key || isDestroyed) return@runOnUiThread
                    h.spin.isVisible = false
                    // la prima immagine della pagina entra sfumando; quella intera sopra l'anteprima si sostituisce e basta
                    if (b != null) { val first = h.image.drawable == null; h.image.setImageBitmap(b); if (first) Motion.fadeIn(h.image, Motion.SHORT) }
                    if (anim != null && Build.VERSION.SDK_INT >= 28) { h.image.setImageDrawable(anim); (anim as android.graphics.drawable.AnimatedImageDrawable).start() }
                    // lotto D: un video che non è partito resta detto (prima il ridisegno di [stopVideo] cancellava l'errore e
                    // tornava il ▶, come se il video ci fosse)
                    if (m.isVideo) videoRotti[key]?.let { r -> h.error.isVisible = true; h.error.setText(r) } ?: run { h.play.isVisible = true }
                    else if (b == null) { h.error.isVisible = true; h.error.setText(R.string.media_error) }
                }
            }
            h.play.setOnClickListener { playInline(h, m) }
            // un tocco sull'errore di un video riprova (la rete è tornata, il file è stato ricaricato)
            h.error.setOnClickListener { if (m.isVideo && videoRotti.remove(key) != null) { h.error.isVisible = false; playInline(h, m) } }
        }

        inner class VH(v: View) : RecyclerView.ViewHolder(v) {
            val image: ZoomImageView = v.findViewById(R.id.pImage)
            val spin: ProgressBar = v.findViewById(R.id.pSpin)
            val play: FrameLayout = v.findViewById(R.id.pPlay)
            val error: TextView = v.findViewById(R.id.pError)
            val videoHost: FrameLayout = v.findViewById(R.id.pVideoHost)
            val controls: View = v.findViewById(R.id.pControls)
            var item: MediaItem? = null
        }
    }

    // ------------------------------------------------------------ video dentro la pagina

    internal var video: android.widget.VideoView? = null
    /** il lettore di ripiego (media3), al posto di [video] quando lo sceglie [Ripiego]. Mai tutti e due. */
    internal var exo: LettoreMedia3? = null
    internal var controls: View? = null
    internal val tick = android.os.Handler(android.os.Looper.getMainLooper())
    internal var full = false
    /**
     * Il tempo e la barra del video, 4 volte al secondo SOLO mentre il video va (prima giravano sempre, anche in
     * pausa e con l'app in sottofondo). Fermo: un aggiornamento solo, dopo un salto (−10/+10) o alla fine.
     */
    internal var progress: Runnable? = null
    internal var playing = false

    /** Lotto D: i video che non sono partiti (chiave = uri) → la frase dell'errore; il ridisegno della pagina la rimette. */
    internal val videoRotti = HashMap<String, Int>()

    /** l'indirizzo del piccolo server ([LocalStream]) che il video in corso sta leggendo; [lasciaFlusso] ne libera la memoria. */
    internal var flusso: String? = null

    /** Il video del cloud che il visore sta portando giù adesso (residuo #f89k); null = nessuno. Lo azzera [stopVideo]. */
    @Volatile internal var scaricaDi: String? = null
    /** I download col filo ancora vivo: mai due fili sullo stesso `.part`. */
    internal val scaricando = java.util.Collections.synchronizedSet(HashSet<String>())

    /** Un filo solo per i video tenuti: uno alla volta, mai davanti alle foto ([pre]). */
    internal val tenuti = Executors.newSingleThreadExecutor()

    companion object {
        const val EXTRA_FROM = "from"
        /** Quanto stare fermi su un video perché parta (un programma da tastiera usa 140 ms con la tastiera; col dito un po' di più). */
        const val SETTLE_MS = 450L
        const val PREFETCH_MAX = 30L * 1024 * 1024
        /** i video del cloud fino a qui restano sul telefono dopo averli visti (tornarci = subito). */
        const val VIDEO_TENUTO_MAX = 400L * 1024 * 1024
        /** Quanto il pager aspetta le pagine gonfiate a parte (di solito sono già pronte): oltre, le gonfia lui. */
        const val PAGE_WAIT_MS = 30L
        const val EXTRA_INDEX = "index"
        /** true = niente riga «⚠ Tap to fix the date» (Random, Random day, On this day). */
        const val EXTRA_NO_DATE_LINE = "noDateLine"
        const val FROM_PHOTOS = 0
        const val FROM_FOLDERS = 1
        const val FROM_CLOUD = 2

        /** Pulsante della barra in basso: icona sopra, etichetta sotto (spec §5, §8). */
        fun actionButton(act: AppCompatActivity, label: Int, icon: Int, run: () -> Unit, enabled: Boolean = true): Button =
            Button(act, null, androidx.appcompat.R.attr.borderlessButtonStyle).apply {
                setText(label)
                setCompoundDrawablesRelativeWithIntrinsicBounds(0, icon, 0, 0)
                compoundDrawableTintList = android.content.res.ColorStateList.valueOf(ContextCompat.getColor(act, if (enabled) R.color.ink else R.color.ink_muted))
                setTextAppearance(R.style.TextAppearance_Viewer_Label_Small)
                setTextColor(ContextCompat.getColor(act, if (enabled) R.color.ink else R.color.ink_muted))
                isAllCaps = false
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                gravity = Gravity.CENTER
                setPadding(0, act.dp(6), 0, act.dp(4))
                compoundDrawablePadding = act.dp(2)
                isEnabled = enabled
                tooltipText = act.getString(label)
                setOnClickListener { run() }
            }
    }
}

