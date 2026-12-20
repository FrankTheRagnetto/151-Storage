package com.the151universe.storage

import android.Manifest
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.animation.TimeInterpolator
import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.google.android.material.checkbox.MaterialCheckBox
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton
import com.google.android.material.snackbar.Snackbar
import com.google.android.material.tabs.TabLayout
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Schermata dell'icona di 151 Storage: quattro posti con le linguette in basso (design/storage-spec.md §3).
 * Foto, Cartelle e Cloud sono [Pane]; Documenti è la libreria del 151 Viewer, com'era: due schede,
 * «Documenti» (serve «Accesso a tutti i file») e «Recenti», e «Apri un file».
 */
class MainActivity : AppCompatActivity() {

    internal lateinit var root: View
    internal lateinit var toolbar: MaterialToolbar
    internal lateinit var fab: ExtendedFloatingActionButton
    internal lateinit var list: LinearLayout
    internal lateinit var empty: Foglietto
    private lateinit var scroll: View
    private lateinit var libPane: View
    private lateinit var libInvite: View
    internal lateinit var libList: RecyclerView
    internal lateinit var libEmpty: Foglietto
    internal lateinit var libStatus: TextView
    internal lateinit var libSearch: EditText
    internal lateinit var chips: ChipGroup
    internal lateinit var libBoard: View
    internal lateinit var libPull: androidx.swiperefreshlayout.widget.SwipeRefreshLayout
    internal var boardAnim: ValueAnimator? = null
    internal val monoFace: Typeface? by lazy { try { ResourcesCompat.getFont(this, R.font.mono_medium) } catch (_: Exception) { null } }
    internal val chipOf = HashMap<Cat, Chip>()

    internal val prefs by lazy { getSharedPreferences("settings", MODE_PRIVATE) }
    internal val main = Handler(Looper.getMainLooper())
    internal val filterExec = Executors.newSingleThreadExecutor()
    @Volatile internal var filterGen = 0
    internal val adapter = DocAdapter()

    internal var tabDocs = true
    internal var cat = Cat.ALL
    internal var sort = Order.NEWEST
    /** La vista dei Documenti: 0 elenco, 2/3/4 per riga, come negli altri posti. */
    private var docCols = 0
    private lateinit var libBar: StatusBar.Buttons
    internal var query = ""

    internal val deleter = Deleter(this, onDeleted = ::afterDelete, onRestored = { renderLibrary(); Gallery.refresh(this); if (::folders.isInitialized) folders.afterDelete() }, onDeletedMany = ::afterDeleteMany)

    // ---- 151 Storage: i posti
    internal var place = PLACE_PHOTOS
    internal lateinit var photos: PhotosPane
    internal lateinit var folders: FoldersPane
    internal lateinit var cloud: CloudPane
    internal val panes get() = mapOf(PLACE_PHOTOS to photos, PLACE_FOLDERS to folders, PLACE_CLOUD to cloud)
    internal val pane: Pane? get() = panes[place]
    internal lateinit var placesRow: LinearLayout
    internal lateinit var selBar: LinearLayout
    internal val placeTabs = HashMap<String, View>()
    private val upListener: () -> Unit = { main.post { if (!isDestroyed) renderUploads() } }
    internal var upDoneShownUntil = 0L
    internal val protonPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) { Recents.tryPersist(this, uri); open(uri) }
    }
    internal val notifPerm = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (!ok) Toast.makeText(this, R.string.notif_needed, Toast.LENGTH_LONG).show()
    }

    /** Selezione (v6.1): tenere premuto un file lo seleziona; i percorsi scelti, nell'ordine. */
    internal val selected = LinkedHashMap<String, LibFile>()
    internal val selecting get() = selected.isNotEmpty()
    internal val backSelection = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = clearSelection()
    }
    private val libListener: () -> Unit = { main.post { if (!isDestroyed) renderLibrary() } }

    private val picker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            // il selettore concede sempre un permesso persistente: così il file resta nei recenti
            Recents.tryPersist(this, uri)
            open(uri)
        }
    }

    /** Android 8–10: niente «Accesso a tutti i file», bastano i permessi di storage classici. */
    private val legacyPerm = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        updateAccess()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // Prova del registratore di crash, SOLO su APK debuggable e solo da adb:
        //   adb shell am start -n com.the151universe.storage/.MainActivity --ez crash_test true
        if ((applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0 &&
            intent?.getBooleanExtra("crash_test", false) == true
        ) {
            intent.removeExtra("crash_test")
            throw IllegalStateException("test crash (crash_test)")
        }
        setContentView(R.layout.activity_main)
        root = findViewById(R.id.root)
        toolbar = findViewById(R.id.toolbar)
        fab = findViewById(R.id.fab)
        scroll = findViewById(R.id.scroll)
        list = findViewById(R.id.list)
        empty = findViewById(R.id.empty)
        // #sg06 onda 2: Recent vuoto dice cosa fare e lo fa fare (il bottone è lo stesso «Open a file» in basso)
        empty.mostra(getString(R.string.recents_empty_title), getString(R.string.recents_empty_body), R.drawable.ic_documents,
            getString(R.string.open_file)) { picker.launch(arrayOf("*/*")) }
        libPane = findViewById(R.id.libPane)
        libInvite = findViewById(R.id.libInvite)
        libList = findViewById(R.id.libList)
        libEmpty = findViewById(R.id.libEmpty)
        libStatus = findViewById(R.id.libStatus)
        libSearch = findViewById(R.id.libSearch)
        chips = findViewById(R.id.chips)
        libBoard = findViewById(R.id.libBoard)
        libPull = findViewById(R.id.libPull)

        placesRow = findViewById(R.id.places)
        selBar = findViewById(R.id.selBar)
        photos = PhotosPane(this)
        folders = FoldersPane(this)
        cloud = CloudPane(this)
        // girato il telefono (o la app ripresa dopo che
        // Android l'aveva chiusa) la schermata rinasce: la pila delle cartelle del Cloud torna com'era, Indietro ritrova la strada
        savedInstanceState?.getStringArrayList(STATO_PILA)?.let { cloud.rimettiPila(it) }
        // il posto chiesto da fuori (notifica) vale solo al primo avvio, non quando Android ricrea la schermata
        place = (if (savedInstanceState == null) intent?.getStringExtra(EXTRA_PLACE) else null) ?: prefs.getString("place", PLACE_PHOTOS) ?: PLACE_PHOTOS
        cat = try { Cat.valueOf(prefs.getString("libCat", Cat.ALL.name)!!) } catch (_: Exception) { Cat.ALL }
        if (cat.name in SettingsActivity.hiddenDocs(this)) cat = Cat.ALL
        sort = Order.get(this, "docs", Order.NEWEST)
        docCols = MediaGrid.cols(this, "docs", 0)
        tabDocs = true // via «Recent»: i Documenti sono solo la libreria

        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val b = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            toolbar.updatePadding(left = b.left, top = b.top, right = b.right)
            findViewById<View>(R.id.placeHost).updatePadding(left = b.left, right = b.right)
            scroll.updatePadding(bottom = dp(96))
            libList.updatePadding(bottom = dp(96))
            findViewById<View>(R.id.bottomHost).updatePadding(left = b.left, right = b.right, bottom = b.bottom)
            insets
        }

        CatenaTelefono.ascolta += catenaCambiata
        toolbar.setOnMenuItemClickListener {
            if (it.itemId == R.id.action_settings) { settingsPage.launch(android.content.Intent(this, SettingsActivity::class.java)); return@setOnMenuItemClickListener true }
            // #cl12 il bottone Undo: l'ultimo gesto della catena (anche di prima di riaprire l'app)
            // #rd13 Redo, alla sua destra: l'ultimo gesto disfatto, rifatto (stessa catena, anche dopo aver riaperto l'app)
            if (it.itemId == R.id.undo || it.itemId == R.id.redo) {
                val redo = it.itemId == R.id.redo
                val dopo: (CatenaGesti.Disfatto?) -> Unit = { d ->
                    if (!isDestroyed) {
                        Ask.toast(this, d?.esito?.testo ?: getString(if (redo) R.string.redo_nothing else R.string.undo_nothing))
                        if (d?.voce != null) { for (p in listOf(photos, folders, cloud)) p.sortModeChanged(); cloud.uploadsChanged() }
                    }
                }
                if (redo) CatenaTelefono.rifaiUltimo(this, undoIo, dopo) else CatenaTelefono.disfaUltimo(this, undoIo, dopo)
                return@setOnMenuItemClickListener true
            }
            if (place != PLACE_DOCS) {
                if (it.itemId == R.id.sel_all) { pane?.selectAll(); return@setOnMenuItemClickListener true }
                return@setOnMenuItemClickListener pane?.onMenu(it.itemId) ?: false
            }
            when (it.itemId) {
                R.id.action_clear -> MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.clear_recents)
                    .setNegativeButton(R.string.cancel, null)
                    .setPositiveButton(R.string.ok) { _, _ -> Recents.clear(this); render() }
                    .show()
                R.id.action_rescan -> Library.refresh(this, force = true)
                // un cestino solo: quello di Phone, dove si sceglie, si ripristina e si svuota;
                // il foglietto resta solo se Phone è nascosto nelle Impostazioni
                R.id.action_trash -> if (PLACE_FOLDERS in SettingsActivity.hiddenPlaces(this)) deleter.showTrash() else { showPlace(PLACE_FOLDERS, true); folders.openTrash() }
                R.id.sel_all -> { for (f in adapter.visible()) selected[f.path] = f; docsSelectionChanged() }
                else -> return@setOnMenuItemClickListener false
            }
            true
        }
        fab.setOnClickListener { if (place == PLACE_DOCS) picker.launch(arrayOf("*/*")) else pane?.onFab() }
        onBackPressedDispatcher.addCallback(this, backSelection)
        onBackPressedDispatcher.addCallback(this, backPlace)
        fab.stateListAnimator = null // il pulsante è cartoncino col filo d'inchiostro: nessuna ombra
        fab.elevation = 0f

        val tabs = findViewById<TabLayout>(R.id.tabs)
        tabs.addTab(tabs.newTab().setText(R.string.tab_docs), tabDocs)
        tabs.addTab(tabs.newTab().setText(R.string.tab_recents), !tabDocs)
        tabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(t: TabLayout.Tab) {
                tabDocs = t.position == 0
                clearSelection()
                prefs.edit().putBoolean("tabDocs", tabDocs).apply()
                hideKeyboard()
                showTab()
            }
            override fun onTabUnselected(t: TabLayout.Tab) {}
            override fun onTabReselected(t: TabLayout.Tab) { if (tabDocs) libList.scrollToPosition(0) }
        })

        setupLibrary()
        findViewById<View>(R.id.inviteGrant).setOnClickListener { requestAccess() }
        findViewById<View>(R.id.upRow).setOnClickListener { JobsSheet.show(this) }
        buildPlaces()
        showPlace(place, animate = false)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.getStringExtra(EXTRA_PLACE)?.let { showPlace(it, animate = false) }
    }

    override fun onStart() {
        super.onStart()
        Library.addListener(libListener)
        Uploads.addListener(upListener)
        renderUploads()
        // una coda lasciata a metà (app chiusa, aggiornata, tempo di Android finito) riparte da sola all'apertura
        // anteprime di tutto il cloud: a ogni apertura, finché non ci sono tutte; ma non mentre si carica
        // (prima partivano insieme e le anteprime aspettavano col telefono sveglio)
        val app = applicationContext
        Thread({
            try { if (Uploads.tidy(app).any { it.state == UpJob.WAIT }) UploadService.start(app) else ThumbService.start(app) }
            catch (x: Throwable) { android.util.Log.w("151Storage", "coda/anteprime all'apertura", x) }
        }, "coda-riprende").start()
        LinkJob.kick(this) // cartelle collegate: un giro all'apertura, poi da sole (LinkJob)
        Trashes.sweepIfDue(this) // il cestino del cloud si svuota da solo dopo 30 giorni (lo fa l'app, non più un altro programma)
        // #4wbx lo spazio delle cartelle del cloud si misura dall'apertura dell'app (~2 s lassù): aperto il Cloud, è già vero
        SpazioCloud.chiedi(this, "") { if (!isDestroyed && ::cloud.isInitialized) cloud.spazioArrivato() }
    }

    override fun onStop() {
        Library.removeListener(libListener)
        Uploads.removeListener(upListener)
        super.onStop()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putStringArrayList(STATO_PILA, cloud.pilaDaSalvare())
    }

    override fun onResume() {
        super.onResume()
        if (CrashLog.showIfPending(this)) return
        render()
        updateAccess()
        TrashHandoff.pending?.let { TrashHandoff.pending = null; afterDelete(it) }
        pane?.onResume()
        showAccessInvite()
    }

    override fun onDestroy() {
        CatenaTelefono.ascolta -= catenaCambiata; undoIo.shutdown()
        filterExec.shutdownNow()
        deleter.shutdown()
        panes.values.forEach { it.destroy() }
        super.onDestroy()
    }

    internal fun showTab() {
        if (place != PLACE_DOCS) return
        scroll.isVisible = !tabDocs
        empty.isVisible = !tabDocs && Recents.list(this).isEmpty()
        val access = Storage.hasAccess(this)
        libPane.isVisible = tabDocs && access
        libInvite.isVisible = tabDocs && !access
        toolbar.menu.findItem(R.id.action_rescan)?.isVisible = tabDocs && access
        toolbar.menu.findItem(R.id.action_trash)?.isVisible = tabDocs && access && Build.VERSION.SDK_INT >= 30
        toolbar.menu.findItem(R.id.action_clear)?.isVisible = !tabDocs
        StatusBar.activate(this, place)
        if (tabDocs && !access && !prefs.getBoolean("accessAsked", false)) {
            // primo uso: chiediamo una volta, con il perché in una riga. Se dice no resta l'invito.
            prefs.edit().putBoolean("accessAsked", true).apply()
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.access_title)
                .setMessage(R.string.access_why)
                .setNegativeButton(R.string.not_now, null)
                .setPositiveButton(R.string.grant_access) { _, _ -> requestAccess() }
                .show()
        }
    }

    private fun requestAccess() {
        if (Build.VERSION.SDK_INT >= 30) Deleter.openAccessSettings(this)
        else legacyPerm.launch(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE))
    }

    /** Il permesso puo' cambiare mentre siamo fuori (Impostazioni): lo si ricontrolla a ogni ritorno. */
    private fun updateAccess() {
        if (Storage.hasAccess(this)) {
            Library.refresh(this)
        } else if (Library.files.isNotEmpty() || Library.loadedFromCache || Library.hasCache(this)) {
            Library.forget(this) // revocato: niente elenco di file che non possiamo piu' leggere
        }
        showTab()
        renderLibrary()
    }

    // ---------------------------------------------------------------- libreria

    private fun setupLibrary() {
        libList.layoutManager = androidx.recyclerview.widget.GridLayoutManager(this, maxOf(1, docCols))
        libBar = StatusBar.attach(libStatus, PLACE_DOCS, ready = { tabDocs && Storage.hasAccess(this) }, onSort = {
            sort = Order.cycle(this, "docs", sort); libBar.show(sort, docCols); renderLibrary(scrollTop = true)
        }, onView = {
            docCols = MediaGrid.cycle(this, "docs", 0)
            (libList.layoutManager as androidx.recyclerview.widget.GridLayoutManager).spanCount = maxOf(1, docCols)
            libBar.show(sort, docCols); adapter.viewChanged(); libList.invalidateItemDecorations()
        })
        libBar.show(sort, docCols)
        libList.adapter = adapter
        Liste.prepara(libList)
        Liste.scalda(libList, (if (docCols > 0) 1 else 0) to 12)
        libList.setHasFixedSize(true)
        libList.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrollStateChanged(rv: RecyclerView, state: Int) {
                if (state == RecyclerView.SCROLL_STATE_DRAGGING) hideKeyboard()
            }
        })
        findViewById<View>(R.id.libGrant).setOnClickListener { requestAccess() }
        // i tipi si spostano trascinandoli e l'ordine resta; «All» resta prima
        val drag = TabDrag(chips, fixed = 1) { order -> TabDrag.save(prefs, "libOrder", order.drop(1)); chips.post { revealTab() } }
        val kinds = listOf(Cat.ALL) + TabDrag.arrange(Cat.entries.filter { it != Cat.ALL }, TabDrag.saved(prefs, "libOrder")) { it.name }
        for (c in kinds) {
            val chip = sectionTab(c)
            chipOf[c] = chip
            chips.addView(chip)
            if (c != Cat.ALL) drag.draggable(chip)
        }
        paintBoard(animate = false)
        chips.setOnCheckedStateChangeListener { _, ids ->
            val c = chipOf.entries.firstOrNull { it.value.id == ids.firstOrNull() }?.key ?: return@setOnCheckedStateChangeListener
            if (c == cat) return@setOnCheckedStateChangeListener
            // il foglio entra dal lato della linguetta scelta, sia toccandola sia strisciando
            val dir = chips.indexOfChild(chipOf[c]) - chips.indexOfChild(chipOf[cat])
            cat = c
            clearSelection()
            prefs.edit().putString("libCat", c.name).apply()
            paintBoard(animate = true)
            renderLibrary(scrollTop = true, enter = dir)
        }
        libList.addItemDecoration(LeafLines())
        TabSwipe.attach(libList, chips)
        // tirare in giù il foglio rilegge i documenti, come «Rescan» nel menu
        Pull.style(libPull)
        libPull.setOnRefreshListener { if (Storage.hasAccess(this)) Library.refresh(this, force = true) else libPull.isRefreshing = false }
        chips.post { revealTab() }
    }

    private fun afterDeleteMany(m: DeletedMany) {
        if (place == PLACE_PHOTOS) photos.afterDelete()
        if (place == PLACE_FOLDERS) folders.afterDelete()
        Gallery.refresh(this)
        selected.clear()
        if (place == PLACE_DOCS) docsSelectionChanged() else placeChromeChanged()
        render()
        renderLibrary()
        val parts = mutableListOf<String>()
        if (m.trashed.isNotEmpty()) parts += resources.getQuantityString(R.plurals.moved_many, m.trashed.size, m.trashed.size)
        if (m.gone > 0) parts += resources.getQuantityString(R.plurals.deleted_many, m.gone, m.gone)
        if (m.failed > 0) parts += resources.getQuantityString(R.plurals.failed_many, m.failed, m.failed)
        if (parts.isEmpty()) return
        val bar = Snackbar.make(root, parts.joinToString(" · "), Snackbar.LENGTH_LONG)
        if (m.trashed.isNotEmpty()) bar.setAction(R.string.undo) { deleter.undoMany(m) }
        bar.duration = 8000 // «Annulla» deve restare il tempo di pensarci
        bar.anchorView = if (fab.isShown) fab else findViewById(R.id.bottomHost)
        bar.show()
    }

    private fun afterDelete(d: Deleted) {
        render()
        renderLibrary()
        val bar = Snackbar.make(root, if (d.inTrash) R.string.moved_to_trash else R.string.deleted, Snackbar.LENGTH_LONG)
        if (d.inTrash) bar.setAction(R.string.undo) { deleter.undo(d) }
        bar.duration = 8000 // «Annulla» deve restare il tempo di pensarci
        bar.anchorView = if (fab.isShown) fab else findViewById(R.id.bottomHost)
        bar.show()
    }

    internal inner class DocAdapter : RecyclerView.Adapter<DocAdapter.VH>() {
        init { setHasStableIds(true) }
        private var items: List<LibFile> = emptyList()

        fun submit(l: List<LibFile>) {
            items = l
            @Suppress("NotifyDataSetChanged") notifyDataSetChanged()
        }

        override fun getItemCount() = items.size

        fun visible(): List<LibFile> = items
        @Suppress("NotifyDataSetChanged") fun viewChanged() = notifyDataSetChanged()

        override fun getItemId(position: Int) = Liste.id(items[position].path)
        override fun getItemViewType(position: Int) = if (docCols > 0) 1 else 0
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
            VH(layoutInflater.inflate(if (viewType == 1) R.layout.item_doc_tile else R.layout.item_doc, parent, false))

        override fun onBindViewHolder(h: VH, pos: Int) {
            val f = items[pos]
            h.file = f
            Sections.paintBadge(h.badge, f.cat, badgeText(f), resources.getDimension(if (docCols > 0) R.dimen.radius_tile else R.dimen.radius_cut))
            h.name.text = f.name
            val date = Dates.short(dataDoc(f))
            if (docCols > 0) {
                h.badge.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, resources.getDimension(when (docCols) { 2 -> R.dimen.text_tile_badge_2; 3 -> R.dimen.text_tile_badge_3; else -> R.dimen.text_tile_badge_4 }))
                h.meta.text = date
            } else h.meta.text = "${f.folder} · $date · ${Sizes.short(f.size)}"
            val on = selected.containsKey(f.path)
            h.itemView.isActivated = on
            h.check.isVisible = selecting
            h.check.isChecked = on
            h.check.contentDescription = getString(R.string.select_file) + " " + f.name
        }

        inner class VH(v: View) : RecyclerView.ViewHolder(v) {
            val badge: TextView = v.findViewById(R.id.badge)
            val name: TextView = v.findViewById(R.id.name)
            val meta: TextView = v.findViewById(R.id.meta)
            val check: MaterialCheckBox = v.findViewById(R.id.check)
            var file: LibFile? = null

            init {
                v.setOnClickListener { file?.let { if (selecting) toggle(it) else openFile(it) } }
                v.setOnLongClickListener { file?.let { toggle(it) }; true }
                check.setOnClickListener { file?.let { toggle(it) } }
                check.setOnLongClickListener { toggleAll(); true }
            }
        }
    }

    /** Indietro: prima il posto (cartella su di un livello, selezione), poi l'app si chiude. */
    internal val backPlace = object : OnBackPressedCallback(true) {
        override fun handleOnBackPressed() {
            if (indietroNelPosto()) return
            isEnabled = false
            onBackPressedDispatcher.onBackPressed()
            isEnabled = true
        }
    }

    /** Le Impostazioni: al ritorno si rilegge cosa è nascosto (posti, tipi di Docs, album). */
    private val settingsPage = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) { applySections() }

    /** La lente nella barra in alto: ogni posto cerca a modo suo ([Pane.onQuery]). */
    // ---- una ricerca sola: la lente in alto a destra in ogni posto; cerca nel posto aperto e, sulle
    // linguette, dice quanti risultati ci sono negli altri. Cambiando posto la ricerca resta aperta, con lo stesso testo.

    internal var searchText = ""
    internal var rebuildingMenu = false
    private val searchExec = java.util.concurrent.Executors.newSingleThreadExecutor()
    @Volatile private var searchGen = 0
    /** dove il bottone Undo può stare (un posto con la barra piena, non Docs). */
    internal var undoPieno = false
    private val undoIo = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val catenaCambiata: () -> Unit = { runOnUiThread { if (!isDestroyed) undoRedo() } }

    /** Quanti risultati in ogni posto, scritti sulle linguette («Cloud · 5»); senza ricerca, i nomi soli. */
    internal fun countEverywhere() {
        val q = searchText.lowercase(Locale.ROOT)
        val g = ++searchGen
        if (q.isEmpty()) { paintPlaceLabels(emptyMap()); return }
        val testo = searchText
        searchExec.execute {
            val n = HashMap<String, Int>()
            n[PLACE_PHOTOS] = photos.quanteTrova(q) // la stessa regola della griglia di Media
            n[PLACE_DOCS] = Library.files.count { it.nameKey.contains(q) }
            // #cl12 lotto D: uno in più del tetto, per sapere se il tetto è stato toccato («500+», mai un «500» che sembra esatto)
            n[PLACE_CLOUD] = Clouds.drive(this)?.let { d -> try { Index.search(this, d, q, limit = Index.TETTO_RICERCA + 1)?.size } catch (_: Exception) { null } } ?: 0
            // #cl12 lotto E: Phone col suo numero (prima mai calcolato: «PHONE» nudo), la stessa ricerca della sua griglia;
            // per ultimo, perché gira sul disco: un tasto nuovo lo ferma
            if (::folders.isInitialized) n[PLACE_FOLDERS] = folders.quanteTrova(testo) { g == searchGen }
            main.post { if (g == searchGen && !isDestroyed) paintPlaceLabels(n) }
        }
    }

    /** Selezione in Foto, Cartelle o Cloud: la barra delle azioni prende il posto delle linguette (spec §5). */
    /** Trascinando il dito la barra «N SELECTED» si rifà al più ogni 120 ms, non a ogni passo. */
    internal var selPronta = false

    // ---- azioni comuni ai posti

    internal val ops = java.util.concurrent.Executors.newSingleThreadExecutor()

    /** Righe del foglio: un filo da 1 dp fra le voci, dal nome in poi (il bollino resta libero). */
    private inner class LeafLines : RecyclerView.ItemDecoration() {
        private val paint = Paint().apply { color = ContextCompat.getColor(this@MainActivity, R.color.seam) }
        override fun onDraw(c: Canvas, parent: RecyclerView, state: RecyclerView.State) {
            val left = dp(70).toFloat()
            val right = parent.width.toFloat()
            val h = maxOf(1f, resources.displayMetrics.density)
            if (docCols > 0) return // nella griglia niente righe: i riquadri bastano
            for (i in 0 until parent.childCount - 1) {
                val v = parent.getChildAt(i)
                val y = v.bottom + v.translationY
                c.drawRect(left, y - h, right, y, paint)
            }
        }
    }

    internal fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    companion object {
        /** I gruppi dei posti in res/menu/places.xml (uno acceso alla volta; g_account va col Cloud). */
        /** #rd13 Undo o Redo senza niente da fare: l'icona resta al suo posto, spenta (~35%). */
        const val SPENTO_ALPHA = 90
        internal val GRUPPI = intArrayOf(R.id.g_docs, R.id.g_photos, R.id.g_folders, R.id.g_cloud)
        internal const val TAB_H = 46 // come album (PhotosPane) e briciole del Cloud: stessa linguetta, stessa altezza
        internal const val TAB_DROP = 6
        internal const val HINGE_MS = 90L
        internal val HINGE = TimeInterpolator { t -> if (t < 0.5f) 0.5f else 1f }
        const val EXTRA_PLACE = "place"
        /** la pila delle cartelle del Cloud nello stato della schermata. */
        const val STATO_PILA = "pilaCloud"
        const val PLACE_PHOTOS = "photos"
        const val PLACE_DOCS = "docs"
        const val PLACE_FOLDERS = "folders"
        /** le linguette in basso, in quest'ordine */
        val PLACES get() = listOf(PLACE_PHOTOS, PLACE_DOCS, PLACE_FOLDERS, PLACE_CLOUD)
        const val PLACE_CLOUD = "cloud"

    }
}
