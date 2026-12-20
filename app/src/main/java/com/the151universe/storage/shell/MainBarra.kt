package com.the151universe.storage

import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import com.the151universe.storage.MainActivity.Companion.SPENTO_ALPHA
import com.the151universe.storage.MainActivity.Companion.GRUPPI
import com.the151universe.storage.MainActivity.Companion.PLACE_PHOTOS
import com.the151universe.storage.MainActivity.Companion.PLACE_DOCS
import com.the151universe.storage.MainActivity.Companion.PLACE_FOLDERS
import com.the151universe.storage.MainActivity.Companion.PLACES

// MainActivity, la barra in alto: la lente, il menu del posto, Sort mode, Undo e Redo; e la barra della selezione in basso.

internal fun MainActivity.applyQuery(key: String, q: String) {
    if (key == PLACE_DOCS) { if (q != query) { query = q; clearSelection(); renderLibrary(scrollTop = true) } }
    else panes[key]?.onQuery(q)
}

/**
 * La barra in alto: UN menu per tutti i posti (res/menu/places.xml), gonfiato una volta; cambiando posto si accende
 * il gruppo [gruppo] del posto. Prima si buttava e rifaceva, ricerca compresa, a ogni posto: «151 chrome» ~10 ms
 * nel fotogramma del tocco sul telefono di prova.
 */
internal fun MainActivity.menuDelPosto(gruppo: Int) {
    val m = toolbar.menu
    if (m.findItem(R.id.search) == null) { toolbar.inflateMenu(R.menu.places); wireSearch() }
    val proton = gruppo == R.id.g_proton
    val pieno = gruppo != 0 && !proton // senza un cloud aperto: né ricerca né impostazioni, come prima
    if (!pieno) chiudiRicerca()
    for (g in GRUPPI) m.setGroupVisible(g, g == gruppo)
    m.setGroupVisible(R.id.g_account, gruppo == R.id.g_cloud || proton)
    m.findItem(R.id.sel_all).isVisible = false
    m.findItem(R.id.action_settings).isVisible = pieno
    // Sort mode nella riga del conteggio, invisibile (non sparito: la riga non si muove) dove non filtra niente
    findViewById<View>(R.id.sortModeBtn).visibility = if (pieno && gruppo != R.id.g_docs) View.VISIBLE else View.INVISIBLE
    dipingiSortMode()
    undoPieno = pieno && gruppo != R.id.g_docs
    undoRedo()
    val item = m.findItem(R.id.search)
    item.isVisible = pieno
    (item.actionView as? androidx.appcompat.widget.SearchView)?.queryHint = getString(pane?.searchHint ?: R.string.lib_search_hint)
    // la ricerca resta aperta cambiando posto, con lo stesso testo; riaperta se una selezione l'aveva chiusa
    if (pieno && searchText.isNotEmpty() && !item.isActionViewExpanded) {
        item.expandActionView(); (item.actionView as? androidx.appcompat.widget.SearchView)?.apply { setQuery(searchText, false); clearFocus() }
    }
}

/** Sort mode a vista, con la parola; acceso = la spunta sul verde del giudice, come «SORT MODE» del PC.
 *  nella riga del conteggio accanto alla vista (StatusBar.sortMode lo dipinge coi colori della riga). */
internal fun MainActivity.dipingiSortMode() {
    val b = findViewById<View>(R.id.sortModeBtn)
    if (!b.hasOnClickListeners()) b.setOnClickListener { cambiaSortMode() }
    StatusBar.sortMode(this, ModoSmista.acceso)
}

/** #sm06 il gesto del Sort mode, uno per tutte le viste. */
internal fun MainActivity.cambiaSortMode() {
    val on = !ModoSmista.acceso
    Giudice.cambiaModo(this, on); dipingiSortMode()
    Ask.toast(this, getString(if (on) R.string.sort_mode_on else R.string.sort_mode_off))
    for (p in listOf(photos, folders, cloud)) p.sortModeChanged()
}

/** #rd13 Undo e Redo appaiono INSIEME (Undo a sinistra, Redo a destra: nessuno dei due salta di posto quando l'altro
 *  si accende); quello senza niente da fare resta spento, chiaro. */
internal fun MainActivity.undoRedo() {
    val k = CatenaTelefono.catena(this)
    val disfa = !k.vuota(); val rifai = k.daRifare()
    val m = toolbar.menu
    for ((id, on) in listOf(R.id.undo to disfa, R.id.redo to rifai)) m.findItem(id)?.let {
        it.isVisible = undoPieno && (disfa || rifai); it.isEnabled = on
        it.icon?.mutate()?.alpha = if (on) 255 else SPENTO_ALPHA
    }
}

/** #sg06 onda 2: «SHOW ALL» dei foglietti vuoti = lo stesso gesto del bottone Sort mode, spento. */
fun MainActivity.spegniSortMode() {
    if (!ModoSmista.acceso) return
    Giudice.cambiaModo(this, false)
    dipingiSortMode()
    Ask.toast(this, getString(R.string.sort_mode_off))
    for (p in listOf(photos, folders, cloud)) p.sortModeChanged()
}

/** #sg06 onda 2: «CLEAR SEARCH» dei foglietti vuoti = la ✕ della lente, poi la lente si chiude. */
fun MainActivity.svuotaRicerca() {
    val item = toolbar.menu.findItem(R.id.search) ?: return
    (item.actionView as? androidx.appcompat.widget.SearchView)?.setQuery("", true)
    if (item.isActionViewExpanded) item.collapseActionView()
}

/** Chiude la lente senza perdere il testo cercato (la selezione, un posto senza barra). */
internal fun MainActivity.chiudiRicerca() {
    val item = toolbar.menu.findItem(R.id.search) ?: return
    if (item.isActionViewExpanded) { rebuildingMenu = true; item.collapseActionView(); rebuildingMenu = false }
}

/** In selezione resta solo «Select all». */
internal fun MainActivity.menuSelezione() {
    if (toolbar.menu.findItem(R.id.search) == null) toolbar.inflateMenu(R.menu.places).also { wireSearch() }
    chiudiRicerca()
    val m = toolbar.menu
    for (i in 0 until m.size()) m.getItem(i).let { it.isVisible = it.itemId == R.id.sel_all }
}

/** Una volta sola, appena gonfiato il menu: chi ascolta la lente. */
internal fun MainActivity.wireSearch() {
    val item = toolbar.menu.findItem(R.id.search) ?: return
    val sv = item.actionView as? androidx.appcompat.widget.SearchView ?: return
    sv.maxWidth = Int.MAX_VALUE
    sv.setOnQueryTextListener(object : androidx.appcompat.widget.SearchView.OnQueryTextListener {
        override fun onQueryTextSubmit(q: String?): Boolean { sv.clearFocus(); return true }
        override fun onQueryTextChange(q: String?): Boolean {
            searchText = q.orEmpty().trim(); applyQuery(place, searchText); countEverywhere(); return true
        }
    })
    item.setOnActionExpandListener(object : android.view.MenuItem.OnActionExpandListener {
        override fun onMenuItemActionExpand(i: android.view.MenuItem) = true
        override fun onMenuItemActionCollapse(i: android.view.MenuItem): Boolean {
            if (rebuildingMenu) return true // il menu si rifà cambiando posto: la ricerca resta
            searchText = ""; for (k in PLACES) applyQuery(k, ""); countEverywhere(); return true
        }
    })
}

internal fun MainActivity.paintPlaceLabels(n: Map<String, Int>) {
    for ((key, tab) in placeTabs) {
        @Suppress("UNCHECKED_CAST") val tv = (tab.tag as Triple<ImageView, TextView, ImageView>).second
        val base = getString(when (key) { PLACE_PHOTOS -> R.string.place_photos; PLACE_DOCS -> R.string.place_docs; PLACE_FOLDERS -> R.string.place_folders; else -> R.string.place_cloud })
        // cercando, via l'icona e il numero sempre intero;
        // se non ci sta si accorcia il NOME («ME… · 226»), mai il conto, che è l'unica cosa nuova
        (tab.tag as Triple<*, *, *>).first.let { (it as ImageView).isVisible = n.isEmpty() && key != place }
        val num = n[key]?.let { Scritte.contoTetto(it, Index.TETTO_RICERCA) }
        // #cl12 lotto D (telefono di prova: «● · 258», «· 0»): misurato sulla LINGUETTA (larghezza fissa, un quarto della fila), non
        // sul testo che si restringeva a ogni giro; la regola comune tiene sempre almeno la prima lettera del nome
        val t3 = tab.tag as Triple<*, *, *>; val iv = t3.first as ImageView; val hole = t3.third as ImageView
        // #cl12 lotto F (telefono di prova: la scelta «M… · 258», «C… · 500+»): il conto era già giusto (linguetta 248 px − aria
        // 42 − foro 37 = 168 px: «ME… · 258» ne chiede ~171). Lo spazio va RIPRESO: cercando, l'aria ai lati della
        // linguetta e quella del foro si stringono (8→3 dp, 6→3 dp: +34 px, «MEDIA · 258»/«CLOUD · 500+» o quasi);
        // e lo spazio si misura dal layout vero (aria, foro e icona con i loro margini), mai da dp ricopiati
        val aria = dp(if (num != null) 3 else 8)
        if (tab.paddingLeft != aria) tab.setPadding(aria, tab.paddingTop, aria, tab.paddingBottom)
        (hole.layoutParams as? ViewGroup.MarginLayoutParams)?.let { lp ->
            val m = dp(if (num != null) 3 else 6)
            if (lp.marginEnd != m) { lp.marginEnd = m; hole.layoutParams = lp }
        }
        if (num != null) tv.aMisura({ tab.width - tab.paddingLeft - tab.paddingRight - occupa(hole) - occupa(iv) }) { w, misura -> Scritte.linguetta(base, num, w, misura) }
        else { tv.tag = null; tv.text = base }
    }
}

/** Quanto occupa in riga una vista accanto al nome: la sua larghezza (data dal layout) più i suoi margini; 0 se nascosta. */
internal fun MainActivity.occupa(v: View): Int {
    if (!v.isVisible) return 0
    val lp = v.layoutParams as? ViewGroup.MarginLayoutParams
    val w = lp?.width?.takeIf { it > 0 } ?: v.width
    return w + (lp?.marginStart ?: 0) + (lp?.marginEnd ?: 0)
}
fun MainActivity.selectionChangedSoon() {
    if (selPronta) return
    selPronta = true
    main.postDelayed({ selPronta = false; if (!isDestroyed) selectionChanged() }, 120)
}

fun MainActivity.selectionChanged() {
    val p = pane ?: return
    backSelection.isEnabled = false
    renderSelBar(p.selectedCount, if (p.selectedCount > 0) p.selectionActions() else emptyList()) { p.clearSelection() }
}

/**
 * La selezione è uguale in tutti e quattro i posti («coerenza»): in alto «N SELEZIONATI», la X e
 * «Seleziona tutto»; in basso, al posto delle linguette, le azioni principali e «Altro».
 */
internal fun MainActivity.renderSelBar(n: Int, acts: List<SelAction>, close: () -> Unit) {
    // svuotata solo per rifarla: uscendo dalla selezione i bottoni restano mentre la barra sfuma
    if (n > 0) selBar.removeAllViews()
    if (n > 0) {
        // Share, Upload/Download, Delete, More; le altre azioni dopo, nel loro ordine
        val rank = { a: SelAction -> when (a.label) { R.string.sel_share -> 0; R.string.sel_upload, R.string.sel_download -> 1; R.string.sel_delete -> 2; else -> 3 } }
        val main = acts.filter { it.primary }.sortedBy(rank).take(3)
        val more = acts - main.toSet()
        for (a in main) selBar.addView(MediaActivity.actionButton(this, a.label, a.icon, a.run),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        if (more.isNotEmpty()) {
            lateinit var btn: View
            btn = MediaActivity.actionButton(this, R.string.more, R.drawable.ic_more, {
                val pm = androidx.appcompat.widget.PopupMenu(this, btn, android.view.Gravity.END)
                more.forEachIndexed { i, a -> pm.menu.add(0, i, i, a.label) }
                pm.setOnMenuItemClickListener { more[it.itemId].run(); true }
                pm.show()
            })
            selBar.addView(btn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        }
        toolbar.title = resources.getQuantityString(R.plurals.selected_count, n, n)
        toolbar.setNavigationIcon(R.drawable.ic_close)
        toolbar.setNavigationContentDescription(R.string.selection_close)
        toolbar.setNavigationOnClickListener { close() }
        menuSelezione()
        fab.hide()
        findViewById<View>(R.id.bottomSeam).setBackgroundColor(ContextCompat.getColor(this, R.color.ink))
    } else {
        findViewById<View>(R.id.bottomSeam).setBackgroundColor(ContextCompat.getColor(this, R.color.seam))
        placeChromeChanged()
    }
    Motion.fade(selBar, n > 0, riseDp = 12)
    // in basso resta solo la barra della selezione (e lo spazio della barra di Android); il filo solo con lei
    Motion.fade(findViewById(R.id.bottomSeam), n > 0)
}
