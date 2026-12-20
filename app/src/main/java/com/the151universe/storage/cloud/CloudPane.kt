package com.the151universe.storage

import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView
import java.io.IOException
import java.util.concurrent.Executors

/**
 * Cloud (spec §9). Non collegato: foglietto «Collega il tuo cloud» (WebDAV oppure Proton Drive).
 * WebDAV/SFTP: si sfoglia come Cartelle (subito, da [DirCache]; poi la rete aggiorna); un tocco scarica e apre.
 * Caricare: dalla selezione di Media/Telefono (niente più «Carica qui»). Proton: niente API pubblica,
 * si passa dall'app Proton Drive (ricerca 07/10/2026). Elimina, sposta, rinomina passano dal registro [CloudState].
 */
class CloudPane(act: MainActivity) : Pane(act) {
    override val root: View = act.findViewById(R.id.placeCloud)
    internal val browse: View = act.findViewById(R.id.clBrowse)
    internal val list: RecyclerView = act.findViewById(R.id.clList)
    override val sheet: View get() = list
    internal val status: TextView = act.findViewById(R.id.clStatus)
    internal val empty: Foglietto = act.findViewById(R.id.clEmpty)
    internal val spin: Attesa = act.findViewById(R.id.clSpin)
    internal val pull: androidx.swiperefreshlayout.widget.SwipeRefreshLayout = act.findViewById(R.id.clPull)
    internal val crumbs: LinearLayout = act.findViewById(R.id.clCrumbs)
    internal val strip: HorizontalScrollView = act.findViewById(R.id.clCrumbStrip)
    internal val fnStrip: HorizontalScrollView = act.findViewById(R.id.clFnStrip)
    internal val fns: LinearLayout = act.findViewById(R.id.clFns)
    /** la striscia della cartella aperta (contatore, perché, FIX DATES / DOWNLOAD). */
    internal val folderStrip: View = act.findViewById(R.id.clFolder)
    internal val counter: TextView = act.findViewById(R.id.clCounter)
    internal val why: TextView = act.findViewById(R.id.clWhy)
    internal val folderBtns: LinearLayout = act.findViewById(R.id.clFolderBtns)
    internal val board: View = act.findViewById(R.id.clBoard)
    internal val slipScroll: ScrollView = act.findViewById(R.id.clSlipScroll)
    internal val slip: LinearLayout = act.findViewById(R.id.clSlip)
    internal val slipBadge: FrameLayout = act.findViewById(R.id.clSlipBadge)
    internal val slipIcon: ImageView = act.findViewById(R.id.clSlipIcon)
    internal val slipTitle: TextView = act.findViewById(R.id.clSlipTitle)
    internal val slipBody: TextView = act.findViewById(R.id.clSlipBody)
    internal val slipAddress: TextView = act.findViewById(R.id.clSlipAddress)
    internal val choices: View = act.findViewById(R.id.clChoices)
    internal val form: View = act.findViewById(R.id.clForm)
    internal val urlIn: EditText = act.findViewById(R.id.clUrl)
    internal val userIn: EditText = act.findViewById(R.id.clUser)
    internal val passIn: EditText = act.findViewById(R.id.clPass)
    internal val primary: Button = act.findViewById(R.id.clPrimary)
    internal val secondary: Button = act.findViewById(R.id.clSecondary)
    internal val io = Executors.newFixedThreadPool(2)
    /** il fondo dell'apertura (segni, date, lista, cestino, una domanda per
     *  preferito) ha fili suoi; in [io] la cartella gli restava in coda dietro, copia senza rete compresa. */
    internal val sfondo = Executors.newFixedThreadPool(2)
    /** Random, Oggi, Un giorno a caso, Doppioni si fanno dalla lista già in memoria: un filo loro, mai in coda dietro
     * a una richiesta di rete (cartella, segni) dei due di [io]. */
    internal val quick = Executors.newSingleThreadExecutor()
    internal val DAYNAV = "v:daynav"
    /** Tipo di riga della riga ‹ giorno ›: diverso da 0, 1 (intestazioni) e da [MediaGrid.CELL] (= 2). Nella 0.10.8 era 2:
     *  ogni foto della griglia veniva fatta come riga del giorno e l'app si chiudeva al primo tocco su Random. */
    internal val DAYNAV_TYPE = MediaGrid.CELL + 1
    @Volatile internal var gen = 0

    /** La pila delle cartelle aperte: (ref, percorso leggibile). */
    internal val stack = ArrayList<Pair<String, String>>()
    internal val cache = HashMap<String, List<CloudEntry>>()
    internal val adapter = EntryAdapter(this)
    /** Tieni premuto e trascina per sceglierne tante. */
    internal val dragSel: DragSelect = DragSelect(list, { adapter.at(it)?.let { e -> pickable(e) } == true },
        { p -> adapter.at(p)?.let { selected.containsKey(it.ref) } == true },
        { p, on -> adapter.at(p)?.let { if (on) selected[it.ref] = it else selected.remove(it.ref) } },
        { dragSel.cambiate?.let { adapter.notifyItemRangeChanged(it.first, it.last - it.first + 1) } ?: adapter.refresh(); act.selectionChangedSoon() })
    internal fun pickable(e: CloudEntry) = !e.ref.startsWith("offline:") && !e.ref.startsWith("v:") && !e.ref.startsWith("h:")
    internal val selected = LinkedHashMap<String, CloudEntry>()
    internal val downloading = HashMap<String, Int>()

    override fun boardColor() = ContextCompat.getColor(act, R.color.place_cloud)
    override val searchHint = R.string.search_cloud
    /** La vista: 0 elenco, 2/3/4 per riga. */
    internal var cols = MediaGrid.cols(act, "cloud", 3)
    internal lateinit var bar: StatusBar.Buttons
    private var sort = Order.get(act, "cloud", Order.NAME)
    /** l'ordine è per livello — cartelle di cartelle A–Z, cartelle di foto dalla più vecchia, ognuno il suo ricordo. */
    private var livello = Livelli.Livello.ALTRO
    /** «Whole library» ha il suo ordine (Newest ↔ Oldest), gli altri posti quello del livello. */
    private fun tuttaLaLibreria() = stack.lastOrNull()?.first == "v:all"
    private fun postoOrdine() = if (tuttaLaLibreria()) "cloud/all" else "cloud" + livello.chiave
    /** #tq8m il ricordo dell'ordine di QUESTA cartella («remembered per folder»). */
    private fun ordineCartella() = if (tuttaLaLibreria()) postoOrdine() else postoOrdine() + "@" + currentPath.trim('/')
    private var sortPosto = ""
    /** la vista si ricorda per livello — le cartelle di sole cartelle (Camera, gli anni) a parte, elenco di base;
     *  il resto come prima («cloud»). */
    private var colsPosto = "cloud"
    private fun colsBase() = if (colsPosto == "cloud") 3 else 0
    internal var query = ""
    /** La riga di spiegazione di una voce speciale (Oggi negli anni, A caso…). */
    internal val specialMeta = HashMap<String, String>()
    internal var todayKey = ""
    override val menuGroup get() = if (Clouds.drive(act) != null) R.id.g_cloud else if (Clouds.account(act) != null) R.id.g_proton else 0

    init {
        MediaGrid.layout(list, cols)
        list.adapter = adapter
        Liste.prepara(list)
        Liste.scalda(list, 0 to 12, 1 to 3, MediaGrid.CELL to (if (cols > 0) 24 else 0))
        list.addItemDecoration(LeafLines(act))
        bar = StatusBar.attach(status, "cloud", ready = { browse.visibility == View.VISIBLE }, onSort = { sort = Order.cycle(act, ordineCartella(), sort); bar.show(sort, cols, ordinaOra, vistaOra); if (tuttaLaLibreria()) load() else show(tuttiItems) }, onView = {
            cols = MediaGrid.cycle(act, colsPosto, colsBase()); MediaGrid.setCols(list, cols); bar.show(sort, cols, ordinaOra, vistaOra); show(tuttiItems)
        })
        bar.show(sort, cols)
        slipBadge.background = android.graphics.drawable.GradientDrawable().apply { cornerRadius = act.resources.getDimension(R.dimen.radius_cut); setColor(boardColor()) }
        slipIcon.imageTintList = android.content.res.ColorStateList.valueOf(Sections.onHue(act, boardColor()))
        // tirare in giù = «Refresh» del menu; la rotellina resta finché la rete non ha risposto
        Pull.style(pull)
        pull.setOnRefreshListener { refresh() }
        act.findViewById<View>(R.id.clChooseDav).setOnClickListener { showForm() }
        act.findViewById<View>(R.id.clChooseProton).setOnClickListener { connectProton() }
    }

    private val offListener: () -> Unit = { act.runOnUiThread { if (!act.isDestroyed && browse.isShown) { statusLine(); adapter.refresh(); renderFolderStrip() } } }

    /** Le foto di «Random» lasciate andando in un altro posto: tornando si ritrovano quelle. */
    internal var keepRandom: List<CloudEntry>? = null
    internal var keepRandomMucchio = -1
    /** #cl12 «More at random»: il prossimo giro di Random pesca un mucchio nuovo ([MucchiRandom]); se no si ritrova quello di prima. */
    internal var nuovoMucchio = false

    override fun onShow() {
        Offline.addListener(offListener)
        CloudState.addListener(stateListener)
        seenState = CloudState.version
        renderState()
        keepRandom = null
        // i segni delle cartelle, allineati col cloud (un altro telefono può averne messi)
        Clouds.drive(act)?.let { d -> sfondo.lavora { val stelle = Favorites.stelle(act).allinea(d) or (try { RegistroDate.attivo?.allinea(d) } catch (_: Exception) { null } == true) or (try { Visti.attivo?.allinea(d) } catch (_: Exception) { null } == true)
            // la riga Favourites conta come la vista: le stelle di file spariti escono dal numero già all'apertura
            val meno = Preferiti.verificaNuove(d, Favorites.stelle(act).tutte())
            if (stelle || meno) act.runOnUiThread { if (!act.isDestroyed) { cache.clear(); load() } } } }
        // dove si giudica (la lista nel cloud, la stessa del PC): un filo suo, non in coda dietro il fondo né
        // dietro un allinea che fallisce; i ✓ allineati prima, perché sono il seme se lassù la lista non c'è
        Clouds.drive(act)?.let { d -> Thread({
            val v0 = DoveSiGiudica.versione
            try { Visti.attivo?.allinea(d) } catch (_: Exception) {}
            try { DoveSiGiudica.leggi(act, d) { Visti.attivo?.tutte()?.asSequence() ?: emptySequence() } } catch (x: Exception) { Diario.w("151-sort", "lista non letta: ${x.message}") }
            if (DoveSiGiudica.versione != v0) act.runOnUiThread { if (!act.isDestroyed) { adapter.notifyDataSetChanged(); statusLine(); renderFolderStrip() } }
        }, "151-sort").start() }
        Clouds.drive(act)?.let { Offline.sync(act, it) }
        // le date lette dentro i file dal PC (o dalla passata della flotta): le stesse su ogni apparecchio
        Clouds.drive(act)?.let { d -> sfondo.lavora { if ((try { CloudList.allineaDentroSeServe(act, d) } catch (_: Exception) { 0 }) > 0)
            act.runOnUiThread { if (!act.isDestroyed) { stripKey = ""; renderFolderStrip(); adapter.refresh() } } } }
    }
    override fun onHide() {
        keepRandom = if (stack.lastOrNull()?.first == "v:random" && shownItems.isNotEmpty()) shownItems else null
        keepRandomMucchio = MucchiRandom.mostrato
        Offline.removeListener(offListener); CloudState.removeListener(stateListener)
    }

    // ------------------------------------------------------------ lo stato vero

    /** Un'eliminazione, uno spostamento, una rinomina fatti ovunque nell'app: quello che si vede si aggiorna subito. */
    private val stateListener: () -> Unit = { act.runOnUiThread { if (!act.isDestroyed) applyState() } }
    private var seenState = -1L
    private var seenAt = System.currentTimeMillis()

    /**
     * Le copie del Cloud passano dal registro ([CloudState]): le cartelle già lette perdono quello che non c'è più (e quelle
     * dove qualcosa è ARRIVATO si rileggono), le viste costruite dalla lista (Doppioni, Preferiti) si rifanno, Random e
     * Oggi tolgono o aggiornano solo le voci toccate (non si rimescolano).
     */
    private fun applyState() {
        if (seenState == CloudState.version) return
        for (d in CloudState.touchedDirs(seenAt - 1000)) { cache.remove(if (d.isEmpty()) "/" else WebDav.encPath(d)); cache.remove(WebDav.encPath(d).trimEnd('/')) }
        seenAt = System.currentTimeMillis()
        for (k in cache.keys.toList()) cache[k] = cache[k]!!.filter { real(it) == null || CloudState.current(it.path) == it.path.trim('/') }
        // sotto il visore la vista non si ridisegna: «vista» solo quando è davvero aggiornata (se no ci pensa onResume)
        if (!browse.isShown || stack.isEmpty()) return
        seenState = CloudState.version
        val top = stack.last().first
        if (top == "v:dups" || top == "v:similar" || top == "v:favs" || top == "v:trash") { load(); return }
        val virtual = top.startsWith("v:")
        fun segui(l: List<CloudEntry>) = l.mapNotNull { e ->
            if (real(e) == null) return@mapNotNull e
            val cur = CloudState.current(e.path) ?: return@mapNotNull null
            when {
                cur == e.path.trim('/') -> e
                virtual -> e.copy(ref = WebDav.encPath(cur).let { if (e.isDir) it else it.trimEnd('/') }, name = cur.substringAfterLast('/'), path = cur)
                else -> null // spostato via da questa cartella
            }
        }
        val now = segui(shownItems)
        if (now != shownItems) { val keep = shownItems; shownItems = now; tuttiItems = segui(tuttiItems) // anche quelle nascoste
            adapter.submit(now); statusLine(); renderFolderStrip(); empty.isVisible = now.isEmpty() && keep.isNotEmpty() }
    }

    /** Una voce vera del cloud (non un'intestazione, una funzione, una voce del cestino). */
    internal fun real(e: CloudEntry): CloudEntry? = e.takeIf { !it.ref.startsWith("v:") && !it.ref.startsWith("h:") && !it.ref.startsWith("t:") && it.path.isNotEmpty() }
    override fun destroy() { io.shutdownNow(); sfondo.shutdownNow(); quick.shutdownNow(); conti.shutdownNow() }

    /** Il cloud è cambiato da fuori (l'accesso arrivato dal PC dell'utente): si riparte dalla radice. */
    fun accountChanged() { stack.clear(); cache.clear(); DirCache.forget(act); AnteprimeComuni.dimentica(); renderState() }

    fun renderState() {
        val acc = Clouds.account(act)
        when {
            acc == null -> showConnect()
            acc.kind == Clouds.KIND_PROTON -> showProton()
            else -> {
                slipScroll.isVisible = false
                browse.isVisible = true
                if (stack.isEmpty()) stack += "/" to ""
                load()
                // la lista del telefono appena è pronta: Today, Random, Doppioni, Preferiti, ricerca
                Index.onChanged = { act.runOnUiThread { if (!act.isDestroyed && browse.isShown && stack.size == 1 && selected.isEmpty()) load() } }
                Clouds.drive(act)?.let { d -> sfondo.lavora { VideoLength.known(act, ""); val was = Index.available; Index.load(act, d)
                    // i cancellati da un altro apparecchio dopo la lista di qui (il giro la rifà al più ogni 6 ore)
                    try { CloudState.dalCestino(act, d) } catch (x: Exception) { android.util.Log.w("151Storage", "cestino del cloud: ${x.message}") }
                    act.runOnUiThread { if (!act.isDestroyed && Index.available != was && stack.size == 1) load() }
                    // #cl12 lotto E: la lista è pronta (anche se già lo era: i preferiti di un altro programma possono essere cambiati)
                    // → i suoi preferiti si chiedono al cloud e la radice si ridipinge se il numero non è più quello mostrato
                    verificaPreferiti(d) } }
            }
        }
        act.placeChromeChanged()
    }

    override fun onBack(): Boolean { // la selezione la chiude MainActivity.backPlace, per tutti i posti
        if (form.isShown) { showConnect(); return true }
        if (browse.isShown && stack.size > 1) { popTo(stack.size - 1); return true }
        return false
    }

    override fun onMenu(id: Int): Boolean {
        when (id) {
            R.id.cl_refresh -> refresh()
            R.id.cl_new -> newFolder()
            R.id.cl_account -> account()
            R.id.cl_trash -> { clearSelection(); push("v:trash", act.getString(R.string.cloud_trash)) }
            R.id.cl_disconnect -> disconnect()
            R.id.cl_list -> listInfo()
            else -> return false
        }
        return true
    }

    private fun refresh() {
        if (Clouds.drive(act) == null) { pull.isRefreshing = false; return }
        cache.clear(); load(); Clouds.drive(act)?.let { d -> Offline.sync(act, d, force = true); sfondo.lavora { Index.load(act, d, force = true) } }
    }

    // ------------------------------------------------------------ navigare: il foglio entra dal lato giusto, e tornando su si ritrova il punto

    /** +1 si è entrati in una cartella, -1 si è tornati su: il prossimo [load] fa scivolare il foglio da lì. */
    private var navDir = 0
    /** Dove si era nella cartella di sopra, per profondità della pila. */
    private val scrollAt = HashMap<Int, android.os.Parcelable?>()
    private var restore: android.os.Parcelable? = null

    internal fun push(ref: String, path: String) {
        scrollAt.keys.removeAll { it >= stack.size }
        scrollAt[stack.size] = list.layoutManager?.onSaveInstanceState()
        stack += ref to path
        navDir = 1
        load()
    }

    /** Torna alla profondità [size] (1 = la radice). */
    /** la pila in righe «ref\tpercorso», per lo stato della schermata (rotazione, app ripresa). */
    fun pilaDaSalvare(): ArrayList<String> = ArrayList(stack.map { pilaRiga(it.first, it.second) })
    /** la pila salvata torna prima del primo [load]; righe rotte si saltano, una pila vuota non cambia niente. */
    fun rimettiPila(righe: List<String>) {
        val p = pilaDaRighe(righe)
        if (p.isNotEmpty()) { stack.clear(); stack += p }
    }

    internal fun popTo(size: Int) {
        if (stack.size <= size) return
        while (stack.size > size) stack.removeAt(stack.size - 1)
        restore = scrollAt.remove(size)
        scrollAt.keys.removeAll { it > size }
        navDir = -1
        load()
    }

    /** All'inizio di [load]: il foglio scivola dentro (avanti = da destra, indietro = da sinistra) e riparte dall'alto. */
    private fun navStart() {
        if (navDir == 0) return
        if (navDir > 0) list.scrollToPosition(0)
        Motion.slideIn(list, navDir)
        navDir = 0
    }

    fun protonInstalled(): Boolean = try { act.packageManager.getPackageInfo(Clouds.PROTON_PACKAGE, 0); true } catch (_: Exception) { false }

    // ------------------------------------------------------------ sfogliare

    val currentPath: String get() = stack.lastOrNull()?.second ?: ""

    internal fun load() {
        // #sg06 onda 2: l'attesa calma disegna i segnaposto solo sopra un elenco vuoto; la frase di sempre è «Reading the cloud…»
        spin.vuoto = { adapter.itemCount == 0 }
        spin.frase = act.getString(R.string.cloud_reading)
        val drive = Clouds.drive(act) ?: return renderState()
        val (ref0, path) = stack.last()
        act.refreshFab()
        navStart()
        val back = restore; restore = null
        if (ref0 == "v:trash") { renderCrumbs(drive); clearSelection(); loadTrash(drive); return }
        if (ref0.startsWith("v:")) { renderCrumbs(drive); clearSelection(); loadVirtual(drive, ref0); return }
        if (query.isNotEmpty()) { renderCrumbs(drive); searchCloud(drive, query); return }
        // una cartella aperta dalla copia (senza rete) torna a essere quella vera appena c'è rete
        val ref = if (ref0.startsWith("offline:")) WebDav.encPath(path) else ref0
        renderCrumbs(drive)
        clearSelection()
        // #4wbx lo spazio della radice si chiede insieme all'elenco, non dopo: si misura dall'apertura ai numeri disegnati
        if (stack.size == 1) SpazioCloud.chiedi(act, "", aperta = android.os.SystemClock.uptimeMillis()) { spazioArrivato() }
        val mem = cache[ref]
        mem?.let { show(if (stack.size == 1) decorateRoot(it) else it) } ?: run { adapter.submit(emptyList()); empty.isVisible = false }
        // tornati su una cartella già letta: lo stesso punto di prima (solo se il contenuto c'è già, se no varrebbe sul vuoto)
        if (mem != null && back != null) list.layoutManager?.onRestoreInstanceState(back)
        spin.isVisible = mem == null && !pull.isRefreshing
        val g = ++gen
        io.lavora {
            val pre = { l: List<CloudEntry> -> act.runOnUiThread { if (g == gen && !act.isDestroyed && cache[ref] == null) {
                cache[ref] = l; spin.isVisible = false; show(if (stack.size == 1) decorateRoot(l) else l) } } }
            // subito, senza rete ([DirCache]); la lista di tutto il cloud solo se già letta (24 MB = 2,3 s sul telefono di prova)
            if (mem == null) DirCache.get(act, drive, path, leggiLista = false)?.let(pre)
            val listedFrom = System.currentTimeMillis()
            // l'eccezione vera, non ricopiata in parole: «offline» si legge dal suo tipo ([CloudOffline])
            fun leggi() = try { Result.success(drive.list(ref, path)) } catch (e: CloudException) { Result.failure<List<CloudEntry>>(e) } catch (e: IOException) { Result.failure(e) }
            val tLista = android.os.SystemClock.uptimeMillis()
            var r = leggi()
            Diario.i("151Storage", "tq8m cartella ${path.substringAfterLast('/')}: elenco dalla rete in ${android.os.SystemClock.uptimeMillis() - tLista} ms")
            if (r.isFailure && mem == null) DirCache.get(act, drive, path)?.let(pre)
            // la linea lenta che cade non è un
            // vicolo cieco — si riprova da soli (1, 2, 4, 8 s) finché la cartella è ancora quella aperta; solo dopo si dice
            var tentativo = 0
            while (r.isFailure && g == gen && tentativo < 4 && r.exceptionOrNull().let { e -> e != null && !CloudOffline.senzaRete(e) && (e as? CloudException)?.retry != false }) {
                Diario.i("151Storage", "tq8m cartella ${path.substringAfterLast('/')}: ${r.exceptionOrNull()?.message}, riprovo")
                Thread.sleep(1000L shl tentativo++)
                if (g == gen) r = leggi()
            } // senza rete vale la pena leggerla
            // quello che il server ha adesso c'è, anche se il telefono l'aveva eliminato prima ([CloudState.seenLive])
            r.onSuccess { CloudState.seenLive(act, it.map { e -> e.path }, listedFrom); DirCache.put(act, drive, path, it); Giudice.letta(path, it) }
            act.runOnUiThread {
                if (g != gen || act.isDestroyed) return@runOnUiThread
                spin.isVisible = false
                pull.isRefreshing = false
                r.onSuccess {
                    // la rete ha riletto: si ridisegna solo se qualcosa è cambiato (niente salto sotto il pollice)
                    val same = cache[ref] == it
                    cache[ref] = it
                    if (!same) show(if (stack.size == 1) decorateRoot(it) else it)
                }.onFailure { e ->
                    // senza rete: le cartelle tenute sul telefono si sfogliano dalla copia
                    Offline.listLocal(act, path)?.let { show(it); Toast.makeText(act, R.string.offline_from_copy, Toast.LENGTH_SHORT).show(); return@onFailure }
                    if (cache[ref] != null) { Toast.makeText(act, Parole.vista(e), Toast.LENGTH_LONG).show(); return@onFailure }
                    // il segnale tipizzato, alzato sia dal WebDAV sia dal cloud via SFTP (prima: il testo «No connection», solo WebDAV)
                    val offline = CloudOffline.senzaRete(e)
                    val refused = (e as? CloudException)?.retry == false
                    slipMode(if (offline) R.string.cloud_offline_title else if (refused) R.string.cloud_failed_title else R.string.cloud_noanswer_title,
                        if (offline) act.getString(R.string.cloud_offline_body) else if (e is CloudException) Parole.vista(e) else Parole.errore(e).spiega, !offline)
                    primary.isVisible = true
                    primary.setText(R.string.cloud_retry)
                    primary.setOnClickListener { renderState() }
                    if (!offline) { // indirizzo o password da cambiare: la via d'uscita si vede sempre
                        secondary.isVisible = true
                        secondary.setText(R.string.cloud_reconnect)
                        secondary.setOnClickListener {
                            Clouds.account(act)?.let { a -> urlIn.setText(a.url); userIn.setText(a.user) }
                            showForm()
                        }
                    }
                    act.placeChromeChanged()
                }
            }
        }
    }

    /**
     * #sg06 onda 2: il foglietto giusto per ciò che non si vede, con la sua via d'uscita. Prima «This folder is empty.»
     * valeva anche per una ricerca senza risultati e per Random, On this day…; il Sort mode rimandava al menu ⋮.
     */
    private fun diciVuoto(tutti: List<CloudEntry>) {
        val indietro = { act.onBackPressedDispatcher.onBackPressed() }
        when {
            // vuota perché il Sort mode nasconde tutto, non perché non c'è niente
            tutti.isNotEmpty() -> empty.mostra(act.getString(R.string.sort_all_title), act.getString(R.string.sort_mode_all_hidden), R.drawable.ic_check,
                act.getString(R.string.sort_show_all)) { act.spegniSortMode() }
            query.isNotEmpty() -> empty.mostra(act.getString(R.string.search_none_title), act.getString(R.string.search_none_here, query), R.drawable.ic_search,
                act.getString(R.string.search_clear)) { act.svuotaRicerca() }
            // ogni vista dice il SUO vuoto, con le parole del PC (prima un generico «Nothing here yet»)
            stack.lastOrNull()?.first?.startsWith("v:") == true -> {
                val (t, b, i) = when (stack.last().first) {
                    "v:today", "v:randomday" -> Triple("Nothing from this day", "No photos or videos from this day. The arrows go to the days around it.", if (stack.last().first == "v:today") R.drawable.ic_today else R.drawable.ic_dice)
                    "v:dups" -> Triple("No duplicates", "Every file is in the cloud only once.", R.drawable.ic_copy)
                    "v:similar" -> Triple("No similar photos", "No two photos look alike.", R.drawable.ic_compare)
                    "v:favs" -> Triple("No favourites yet", "Select something → Add to favourites, or press S on a photo.", R.drawable.ic_star_border)
                    "v:random" -> if (ModoSmista.acceso) Triple("Nothing left to judge", "Sort mode shows only what you haven't decided on, and Random found nothing new. The whole cloud is judged — well done.", R.drawable.ic_check)
                        else Triple(act.getString(R.string.empty_view_title), act.getString(R.string.empty_view_body), R.drawable.ic_shuffle)
                    else -> if (!Index.available) Triple("Reading the whole cloud…", "The list of every photo and video is being made. Random and the days arrive when it's ready.", R.drawable.ic_shuffle)
                        else Triple(act.getString(R.string.empty_view_title), act.getString(R.string.empty_view_body), R.drawable.ic_cloud)
                }
                empty.mostra(t, b, i, act.getString(R.string.go_back), indietro)
            }
            else -> empty.mostra(act.getString(R.string.empty_folder_title), act.getString(R.string.folder_empty), R.drawable.ic_folder_open,
                act.getString(R.string.go_back).takeIf { stack.size > 1 }, indietro)
        }
    }

    internal var shownItems: List<CloudEntry> = emptyList()
    /** le righe prima del Sort mode (la striscia conta tutto; spento, tornano tutte). */
    internal var tuttiItems: List<CloudEntry> = emptyList()
    private var vistiMostrati = -1L

    internal fun show(items00: List<CloudEntry>) {
        seenState = CloudState.version
        val items0 = items00.filter { real(it) == null || it.ref.startsWith("offline:") || CloudState.current(it.path) == it.path.trim('/') }
        val virtual = stack.lastOrNull()?.first?.startsWith("v:") == true || items0.any { it.ref.startsWith("h:") }
        val specials = items0.filter { it.ref.startsWith("v:") }
        val rest = items0.filter { !it.ref.startsWith("v:") }
        val byName = Livelli.perNome<CloudEntry> { it.name } // #tq8m A–Z naturale
        if (!virtual) livello = Livelli.di(rest, { it.isDir }, { Thumbs.isMedia(it.name) }, { it.name })
        // l'ordine si rilegge a ogni cambio di posto (anche entrando e uscendo da Whole library, che ha il suo):
        // cartelle di foto dalla più vecchia, mai A–Z di base
        // l'ordine si ricorda per CARTELLA; mai scelta = A–Z se i nomi (cartelle e file) sono numerati («1. Suono…»),
        // se no quello del suo livello di sempre
        ordineCartella().takeIf { it != sortPosto && (!virtual || tuttaLaLibreria()) }?.let { p ->
            sortPosto = p
            sort = if (tuttaLaLibreria()) Order.get(act, p, Order.NEWEST)
                else Order.get(act, p, if (Livelli.numerati(rest.map { it.name })) Order.NAME else Order.get(act, postoOrdine(), Livelli.base(livello)))
            bar.show(sort, cols, ordinaOra, vistaOra) }
        ("cloud" + if (!virtual && livello == Livelli.Livello.CARTELLE) Livelli.Livello.CARTELLE.chiave else "").takeIf { it != colsPosto }?.let { p ->
            colsPosto = p; cols = MediaGrid.cols(act, p, colsBase()); MediaGrid.setCols(list, cols) }
        // le sottocartelle sempre per nome (gli anni in fila), l'ordine scelto vale per i file
        // Newest/Oldest = la data MOSTRATA (CloudList.dataOrdine, la LeggeData), una volta per voce, mai il solo mtime
        val legge: Map<String, Long> = if (!virtual && (sort == Order.NEWEST || sort == Order.OLDEST))
            rest.filter { !it.isDir }.associate { it.ref to CloudList.dataOrdine(act, it) } else emptyMap()
        fun data(e: CloudEntry) = legge[e.ref] ?: e.mtime
        val items = if (virtual) items0 else specials + Livelli.ordina(rest, { it.isDir }, { it.name },
            Livelli.confronto<CloudEntry>(sort, byName, { data(it) }, { it.size }, { Resolver.extOf(it.name) }), cartelle = ordineCartelle())
        if (!virtual && sort != Order.NAME) contaCartelle(rest)
        // #sm06 Sort mode: le foto e i video giudicati (✓ ★) escono da ogni vista (cartella, Random, On this day, Duplicates…)
        tuttiItems = items; vistiMostrati = Giudice.versione(act)
        val ultimo = stack.lastOrNull()?.first
        // Favourites fuori dal filtro come il cestino (le stelle SONO giudicate: filtrarle = vista sempre vuota);
        // e i titoli coi conti puri («5 items») ricontati su ciò che resta davvero sotto
        shownItems = ModoSmista.ricontaTitoli(if (ultimo == "v:trash" || ultimo == "v:favs") items else ModoSmista.filtra(items,
            { e -> !e.isDir && !e.ref.startsWith("v:") && !e.ref.startsWith("h:") && Thumbs.isMedia(e.name) && Giudice.giudicata(act, e) }, { it.ref.startsWith("h:") }))
        dateViste = RegistroDate.attivo?.versione ?: 0L
        shownFor = stack.lastOrNull()?.first
        adapter.submit(shownItems)
        // #tq8m le anteprime condivise della cartella in una richiesta sola, nell'ordine dello schermo; e il contenuto delle
        // sottocartelle mai lette, tutte in una richiesta: entrarci è subito anche la prima volta su 4G
        if (!virtual) Clouds.drive(act)?.let { d -> CloudThumbs.preparaCartella(act, d, shownItems); preparaFigli(d, currentPath, rest) }
        // A–Z e la vista si vedono solo dove cambiano l'elenco (prima alla radice si toccavano e non succedeva niente)
        ordinaOra = (!virtual || tuttaLaLibreria()) && Order.choices(postoOrdine()).size > 1
        // in una cartella
        // vera la vista vale anche per le sottocartelle (tessere in griglia, item_folder_tile)
        vistaOra = ultimo != "v:trash" && shownItems.any { !it.ref.startsWith("v:") && !it.ref.startsWith("h:") && (if (it.isDir) cartellaVera() else Thumbs.isMedia(it.name)) }
        bar.show(sort, cols, ordinaOra, vistaOra)
        renderFns()
        statusLine()
        renderFolderStrip()
        empty.isVisible = shownItems.isEmpty()
        if (shownItems.isEmpty()) diciVuoto(items)
    }

    /** #tq8m le cartelle di cui si sono già chieste le sottocartelle in questa apertura dell'app. */
    private val figliChiesti = java.util.Collections.synchronizedSet(HashSet<String>())
    private val figli = Executors.newSingleThreadExecutor { r -> Thread(r, "cloud-figli") }

    /** le sottocartelle di [path] mai lette si leggono insieme ([CloudDrive.listFigli]) e si
     *  ricordano ([DirCache]); al più 256 KB di risposta (una cartella enorme si salta: si legge entrando, come prima). */
    private fun preparaFigli(drive: CloudDrive, path: String, voci: List<CloudEntry>) {
        val dentro = voci.filter { it.isDir && !it.ref.startsWith("v:") && !it.ref.startsWith("h:") && !it.ref.startsWith("offline:") }
        if (dentro.isEmpty() || !figliChiesti.add(path.trim('/'))) return
        figli.execute {
            val mancano = dentro.filter { DirCache.get(act, drive, it.path, leggiLista = false) == null }
            if (mancano.isEmpty()) return@execute
            val t0 = android.os.SystemClock.uptimeMillis()
            val albero = try { drive.listFigli(path, 256 * 1024) } catch (x: Exception) { Diario.w("151Storage", "tq8m sottocartelle: ${x.message}"); figliChiesti.remove(path.trim('/')); null }
                ?: return@execute Diario.i("151Storage", "tq8m sottocartelle di ${path.substringAfterLast('/')}: nessuna risposta (troppo grande o vuota)")
            val per = albero.entries.groupBy { it.path.trim('/').substringBeforeLast('/', "") }
            var n = 0
            for (c in mancano) {
                val l = per[c.path.trim('/')] ?: if (albero.complete) emptyList() else continue
                DirCache.put(act, drive, c.path.trim('/'), l); n++
            }
            Diario.i("151Storage", "tq8m sottocartelle di ${path.substringAfterLast('/')}: $n lette in ${android.os.SystemClock.uptimeMillis() - t0} ms")
        }
    }

    private var ordinaOra = true
    private var vistaOra = true

    /**
     * le sottocartelle nell'ordine
     * scelto — Newest/Oldest per la foto più nuova/vecchia dentro, Largest per il peso dell'albero — dai conti delle loro
     * barre ([Giudice.memo], salvati fra un'apertura e l'altra). Quelle non ancora contate stanno in fondo, per nome.
     */
    private fun ordineCartelle(): Comparator<CloudEntry> {
        val conti = HashMap<String, Giudizio.Avanzamento?>()
        fun av(e: CloudEntry) = conti.getOrPut(e.path) { Giudice.memo.ultimo(e.path.trim('/')) }
        // Largest col peso misurato sul cloud ([SpazioCloud]); il conto dell'albero solo se la misura non c'è ancora
        return Livelli.perCartelle(sort, { it.name }, { av(it)?.prima ?: 0 }, { av(it)?.ultima ?: 0 }, { SpazioCloud.byte(act, it) ?: av(it)?.peso ?: 0 })
    }

    /** #88nd una misura dello spazio è arrivata: righe, riga del conto e (se l'ordine è Largest) l'ordine. */
    internal fun spazioArrivato() { adapter.refresh(); statusLine(); riordinaPresto() }

    /** con un ordine diverso da A–Z si contano TUTTE le sottocartelle (non solo quelle sullo schermo), e quando un
     *  conto arriva l'elenco si riordina una volta sola ([riordina]), solo se l'ordine cambia davvero. */
    private fun contaCartelle(voci: List<CloudEntry>) {
        val d = Clouds.drive(act) ?: return
        val qui = stack.lastOrNull()?.first
        // solo dove si giudica (Entertainment non si legge più tutto per una barra che non c'è)
        for (e in voci) if (e.isDir && !e.ref.startsWith("v:") && !e.ref.startsWith("h:") && Giudice.siGiudica(act, e.path))
            Giudice.cartella(act, d, e, ancora = { stack.lastOrNull()?.first == qui }) { riordinaPresto() }
    }
    private val riordina = Runnable {
        if (sort == Order.NAME || stack.lastOrNull()?.first?.startsWith("v:") == true) return@Runnable
        val dirs = tuttiItems.filter { it.isDir && !it.ref.startsWith("v:") && !it.ref.startsWith("h:") }
        if (dirs != dirs.sortedWith(ordineCartelle())) show(tuttiItems)
    }
    private fun riordinaPresto() { list.removeCallbacks(riordina); list.postDelayed(riordina, 250) }

    /** Di quale voce della pila sono le righe mostrate ([shownItems]): la striscia conta solo la cartella giusta. */
    internal var shownFor: String? = null
    /** il registro delle date com'era all'ultimo [show]: cambiato (visore, FIX DATES, altro apparecchio) → si rifà. */
    private var dateViste = -1L

    /** L'ultima ricerca ha toccato il tetto ([Index.TETTO_RICERCA]): ce ne sono altre. */
    internal var oltreTetto = false

    /** La riga sopra il foglio: quanti, e se questa cartella sta anche sul telefono (o si sta allineando). */
    internal fun statusLine() {
        val items = shownItems.filter { !it.ref.startsWith("v:") && !it.ref.startsWith("h:") }
        if (query.isNotEmpty()) { status.text = if (items.isEmpty()) act.getString(R.string.search_none)
            else if (oltreTetto && items.size >= Index.TETTO_RICERCA) Scritte.contoTetto(items.size + 1, Index.TETTO_RICERCA) + " results" else plural(items.size, "result", "results"); return }
        if (stack.lastOrNull()?.first == "v:dups") {
            val d = Index.duplicates()
            status.text = plural(d.size, "group", "groups") + " · " + Sizes.short(d.sumOf { it.wasted }) + " to free"; return
        }
        if (stack.lastOrNull()?.first == "v:similar") { status.text = plural(Index.similar().size, "group", "groups"); return }
        val nd = items.count { it.isDir }
        val nf = items.size - nd
        val parts = mutableListOf<String>()
        if (nd > 0) parts += plural(nd, "folder", "folders")
        if (nf > 0 || nd == 0) parts += plural(nf, "file", "files")
        // in radice, come il PC, quante cartelle sono giudicate tutte (dai conti già fatti, niente rete)
        if (stack.size == 1 && nd > 0) {
            val v = Giudice.versione(act)
            // conta solo le cartelle dove si giudica; nessuna = niente «judged» in radice
            val dirs = items.filter { it.isDir && !it.name.startsWith(".") && Giudice.siGiudica(act, it.path) }
            val fatte = dirs.count { e -> val p = e.path.trim('/'); (Giudice.memo.conto(p, v) ?: Giudice.memo.ultimo(p))?.let { it.media > 0 && it.giudicate >= it.media } == true }
            if (dirs.isNotEmpty()) parts += "${Scritte.numero(fatte)}/${Scritte.numero(dirs.size)} " + (if (dirs.size == 1) "folder" else "folders") + " judged"
        }
        // in radice
        // davanti a tutto: la riga va a capo e la seconda si taglia (telefono di prova: «0/2 folders judged · 3.…»)
        if (stack.size == 1 && query.isEmpty()) { SpazioCloud.chiedi(act, "") { spazioArrivato() }; SpazioCloud.uso(act)?.let { parts.add(0, it) } }
        // come il PC, Random dice perché i file sono più di 20 (le simili vengono con la loro foto)
        if (stack.lastOrNull()?.first == "v:random" && nf > 0) parts += Index.rigaRandom
        // mai più «24 files» con lo schermo vuoto: il Sort mode dice quante ne nasconde
        if (ModoSmista.acceso) {
            val nascoste = tuttiItems.count { !it.isDir && !it.ref.startsWith("v:") && !it.ref.startsWith("h:") } - nf
            if (nascoste > 0) parts += act.getString(R.string.sort_mode_hidden_n, nascoste)
        }
        when {
            Offline.running && Offline.status.isNotEmpty() -> parts += Offline.status
            Offline.isPinned(act, currentPath) -> parts += act.getString(R.string.offline_here)
            Offline.lastError.isNotEmpty() && Offline.pins(act).isNotEmpty() -> parts += act.getString(R.string.offline_failed, Offline.lastError)
        }
        status.text = parts.joinToString(" · ")
    }

    // ------------------------------------------------------------ #fd06 la striscia della cartella aperta

    /** #cl12 l'ultimo contatore (e il suo perché) di ogni cartella aperta: la striscia ha già la sua altezza entrando. */
    internal val striscia by lazy { act.getSharedPreferences("striscia", 0) }

    /** I conti della striscia: un filo loro, mai in coda dietro alle letture di rete di [io]. */
    internal val conti = Executors.newSingleThreadExecutor { r -> Thread(r, "151-striscia").apply { isDaemon = true } }
    internal var stripKey = ""
    /** Il colore della tavola adesso (si schiarisce scendendo): i chip della striscia lo prendono. */
    internal var boardHue = 0
    internal var stripGen = 0
    /** L'ultimo conto della cartella aperta ([dcPath]): FIX DATES lavora su questo. */
    internal var dc: Giudizio.DateCartella<CloudEntry>? = null
    internal var dcPath = ""

    /** Che cestino ha questo cloud (di un altro programma o dell'app), saputo l'ultima volta: il testo della domanda subito. */
    internal var cestinoMacchina = true

    internal var trashItems: Map<String, TrashItem> = emptyMap()
    /** #cl12 le righe con un percorso nei dettagli: (prima, percorso, nome), cartella e nome si accorciano di regola ([conPercorso]). */
    internal val percorsoMeta = HashMap<String, Triple<String, String, String>>()

    /** Il numero di Favourites che la radice mostra adesso (-1 = nessuna radice dipinta). */
    @Volatile internal var contoRadice = -1

    internal var lastOpen = ""

    override fun onQuery(q: String) { if (q == query) return; query = q; clearSelection(); load() }

    override fun selectAll() { shownItems.filter { !it.ref.startsWith("v:") && !it.ref.startsWith("h:") }.forEach { selected[it.ref] = it }; adapter.refresh(); act.selectionChanged() }

    /** Tornati dal visore (che vive sopra il Cloud): quello che lì si è eliminato, spostato o rinominato. */
    override fun sortModeChanged() { if (tuttiItems.isNotEmpty() || shownItems.isNotEmpty()) show(tuttiItems) }

    /** il mucchio di Random a schermo (il visore può averne pescati altri, o essere tornato indietro). */
    internal var mucchioMostrato = -1

    override fun onResume() {
        // il visore di Random è passato a un altro mucchio: tornando si vede quello (come il PC)
        if (stack.lastOrNull()?.first == "v:random" && mucchioMostrato >= 0 && MucchiRandom.mostrato != mucchioMostrato) { mucchioMostrato = MucchiRandom.mostrato; load(); return }
        // tornati dal visore in Sort mode, quelle giudicate là escono anche da qui
        if (ModoSmista.acceso && Giudice.versione(act) != vistiMostrati) show(tuttiItems)
        // una data sistemata nel visore riordina e rietichetta anche qui
        else if (tuttiItems.isNotEmpty() && (RegistroDate.attivo?.versione ?: 0L) != dateViste) show(tuttiItems)
        applyState()
        renderFolderStrip() // A/S/D e date sistemate nel visore → il contatore
        adapter.notifyDataSetChanged() // tornati da Settings o dal visore: ✓ e colori delle cartelle
        // tornati dal visore dopo averlo sfogliato: la foto vista per ultima resta in vista nel foglio
        Roll.takeSeen()?.cloud?.let { c -> adapter.positionOf(c.ref).takeIf { it >= 0 }?.let { Roll.reveal(list, it) } }
    }

    // ------------------------------------------------------------ selezione

    override val selectedCount get() = selected.size
    override fun clearSelection() { if (selected.isEmpty()) return; selected.clear(); adapter.refresh(); act.selectionChanged() }

    /** Cartelle e file si scelgono insieme: le cartelle si tengono sul telefono, i file si scaricano. */
    override fun selectionActions(): List<SelAction> = azioniDellaSelezione()


    /** Dopo un caricamento nella cartella aperta: la si rilegge. */
    fun uploadsChanged() { if (root.isShown && browse.isShown) { cache.remove(stack.lastOrNull()?.first); load() } }

}

/** una cartella della pila del Cloud in una riga (il ref e il percorso non hanno mai un tab). */
fun pilaRiga(ref: String, percorso: String) = ref + "\t" + percorso
/** le righe salvate di nuovo in pila; la prima deve essere la radice «/», altrimenti niente (meglio la radice che un posto a metà). */
fun pilaDaRighe(righe: List<String>): List<Pair<String, String>> {
    val p = righe.mapNotNull { r -> val i = r.indexOf('\t'); if (i <= 0) null else r.substring(0, i) to r.substring(i + 1) }
    return if (p.size == righe.size && p.firstOrNull()?.first == "/") p else emptyList()
}
