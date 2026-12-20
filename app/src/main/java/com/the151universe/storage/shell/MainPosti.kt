package com.the151universe.storage

import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import com.the151universe.storage.MainActivity.Companion.HINGE_MS
import com.the151universe.storage.MainActivity.Companion.HINGE
import com.the151universe.storage.MainActivity.Companion.PLACE_PHOTOS
import com.the151universe.storage.MainActivity.Companion.PLACE_DOCS
import com.the151universe.storage.MainActivity.Companion.PLACE_FOLDERS
import com.the151universe.storage.MainActivity.Companion.PLACES
import com.the151universe.storage.MainActivity.Companion.PLACE_CLOUD

// MainActivity, i quattro posti: le linguette in basso, il posto aperto, la sua barra e il suo pulsante.

// ---------------------------------------------------------------- 151 Storage: i quattro posti

/**
 * Un passo indietro dentro il posto (Indietro, o un tocco sulla sua linguetta): prima si chiude la selezione, in ogni
 * posto (in Media mancava: Indietro chiudeva l'app con la selezione aperta), poi il posto ([Pane.onBack]).
 */
internal fun MainActivity.indietroNelPosto(): Boolean {
    val p = pane ?: return false
    if (p.selectedCount > 0) { p.clearSelection(); return true }
    return p.onBack()
}

fun MainActivity.applySections() {
    val off = SettingsActivity.hiddenPlaces(this)
    for ((k, tab) in placeTabs) tab.isVisible = k !in off
    if (place in off) showPlace(place, animate = false)
    if (cat.name in SettingsActivity.hiddenDocs(this)) chipOf[Cat.ALL]?.isChecked = true // il suo ascoltatore ridisegna
    renderLibrary()
    photos.albumsChanged()
}

internal fun MainActivity.buildPlaces() {
    placesRow.removeAllViews()
    val defs = listOf(
        Triple(PLACE_PHOTOS, R.string.place_photos, R.drawable.ic_photos),
        Triple(PLACE_DOCS, R.string.place_docs, R.drawable.ic_documents),
        // Telefono di nuovo («1b»): le cartelle vere del telefono, da spostare e caricare intere
        Triple(PLACE_FOLDERS, R.string.place_folders, R.drawable.ic_folder),
        Triple(PLACE_CLOUD, R.string.place_cloud, R.drawable.ic_cloud),
    )
    for ((key, label, icon) in defs) {
        // icona e nome uno accanto all'altro, con aria intorno (il testo non deve toccare i bordi)
        val tab = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER
            setPadding(dp(8), dp(2), dp(8), 0)
            background = ContextCompat.getDrawable(context, R.drawable.place_tab_top)?.mutate()
            isClickable = true
            isFocusable = true
            contentDescription = getString(label)
            setOnClickListener { if (place != key) showPlace(key, animate = true) else indietroNelPosto() }
        }
        val iv = ImageView(this).apply { setImageResource(icon); importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = android.view.Gravity.CENTER_VERTICAL }
        val hole = ImageView(this).apply { setImageResource(R.drawable.punch_hole); importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }
        val tv = TextView(this).apply {
            setText(label)
            setTextAppearance(R.style.TextAppearance_Viewer_Tab)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END // «CLOUD · 1,234» su un telefono stretto: puntini, non lettere tagliate
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        row.addView(hole, LinearLayout.LayoutParams(dp(8), dp(8)).apply { marginEnd = dp(6) })
        row.addView(iv, LinearLayout.LayoutParams(dp(20), dp(20)).apply { marginEnd = dp(7) })
        row.addView(tv)
        tab.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        tab.tag = Triple(iv, tv, hole)
        placesRow.addView(tab, LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginStart = dp(2); marginEnd = dp(2) })
        tab.isVisible = key !in SettingsActivity.hiddenPlaces(this)
        placeTabs[key] = tab
    }
}

/** La tinta della lastra del posto aperto: Documenti prende la sezione scelta. */
internal fun MainActivity.placeHue(key: String): Int = if (key == PLACE_DOCS) ContextCompat.getColor(this, R.color.place_docs) else panes[key]!!.boardColor()

/** La riga del conteggio prende il colore del posto aperto: la linguetta scelta ci scende dentro (schedario). */
internal fun MainActivity.paintStatusRow() {
    val hue = placeHue(place)
    findViewById<View>(R.id.statusRow).setBackgroundColor(hue)
    StatusBar.tint(this, Sections.onHue(this, hue))
}

internal fun MainActivity.paintPlaces() {
    paintStatusRow()
    // la fila delle linguette vive sulla banda del posto aperto; le altre linguette
    // sono la stessa banda più scura, non più isole nere con la banda che le attraversa a metà
    val hueNow = placeHue(place)
    // la fila è la banda un passo più scura: la scelta (tinta piena) si stacca e si fonde con la riga sotto
    placesRow.setBackgroundColor(androidx.core.graphics.ColorUtils.blendARGB(hueNow, android.graphics.Color.BLACK, 0.30f))
    val spenta = androidx.core.graphics.ColorUtils.blendARGB(hueNow, android.graphics.Color.BLACK, 0.52f)
    // l'inchiostro di una linguetta spenta si sceglie sul SUO fondo (la banda
    // scurita), non sulla tinta del posto aperto: Docs è chiaro (inchiostro scuro) ma la sua linguetta spenta è scura
    val inkSpenta = androidx.core.graphics.ColorUtils.setAlphaComponent(Sections.onHue(this, spenta), 200)
    for ((key, tab) in placeTabs) {
        @Suppress("UNCHECKED_CAST") val parts = tab.tag as Triple<ImageView, TextView, ImageView>
        val (iv, tv, hole) = parts
        val on = key == place
        val hue = placeHue(key)
        val ink = if (on) Sections.onHue(this, hue) else inkSpenta
        (tab.background as? android.graphics.drawable.GradientDrawable)?.setColor(if (on) hue else spenta)
        iv.imageTintList = Sections.tint(ink)
        tv.setTextColor(ink)
        // la scelta ha il foro AL POSTO dell'icona, come le sotto-linguette («● ALL»): foro e icona insieme non ci
        // stavano e il nome si tagliava («ME…», «PH…», «CL…» sul telefono di prova, #g9z7); così la scelta non si allarga mai
        hole.isVisible = on
        iv.isVisible = !on && searchText.isEmpty() // cercando le linguette lasciano il posto al conto
        tab.isSelected = on
        tab.elevation = 0f
        val target = if (on) 0f else dp(6).toFloat()
        tab.animate().translationY(target).setDuration(HINGE_MS).setInterpolator(HINGE).start()
    }
}

fun MainActivity.showPlace(key0: String, animate: Boolean) {
    val key1 = key0
    if (key1 !in PLACES) return
    // un posto nascosto nelle Impostazioni non si apre: si va al primo acceso
    val off = SettingsActivity.hiddenPlaces(this)
    val key = if (key1 !in off) key1 else PLACES.firstOrNull { it !in off } ?: PLACE_PHOTOS
    android.os.Trace.beginSection("151 showPlace $key") // si vede nelle tracce Perfetto del banco
    try {
    clearSelection()
    pane?.clearSelection()
    android.os.Trace.beginSection("151 onHide"); pane?.onHide(); android.os.Trace.endSection()
    val order = PLACES
    val dir = order.indexOf(key) - order.indexOf(place)
    place = key
    prefs.edit().putString("place", key).apply()
    hideKeyboard()
    findViewById<View>(R.id.placeDocs).isVisible = key == PLACE_DOCS
    for ((k, p) in panes) p.root.isVisible = k == key
    android.os.Trace.beginSection("151 onShow"); pane?.onShow(); android.os.Trace.endSection()
    applyQuery(key, searchText) // la ricerca segue chi cambia posto
    if (key == PLACE_DOCS) { showTab(); renderLibrary() }
    android.os.Trace.beginSection("151 chrome"); placeChromeChanged(); android.os.Trace.endSection()
    showAccessInvite()
    // il posto nuovo entra scivolando dal lato della sua linguetta (prima era uno scambio secco)
    if (animate && dir != 0) {
        val shown = when {
            findViewById<View>(R.id.accessInvite).isVisible -> findViewById<View>(R.id.accessInvite)
            key == PLACE_DOCS -> libList
            else -> pane?.sheet
        }
        shown?.let { Motion.slideIn(it, dir, distDp = 24) }
    }
    } finally { android.os.Trace.endSection() }
}

/** Barra in alto, pulsante e linguette del posto aperto (cambiano anche dentro un posto, es. Cloud collegato). */
fun MainActivity.placeChromeChanged() {
    StatusBar.activate(this, place)
    if (place == PLACE_DOCS) {
        if (!selecting) { menuDelPosto(R.id.g_docs); showTab() }
        fab.text = getString(R.string.open_file); fab.setIconResource(R.drawable.ic_folder_open); fab.show()
    } else {
        toolbar.title = getString(R.string.app_name)
        toolbar.navigationIcon = null
        menuDelPosto(pane?.menuGroup ?: 0)
        val f = pane?.fab
        if (f != null) { fab.setText(f.first); fab.setIconResource(f.second); fab.show() } else fab.hide()
    }
    paintPlaces()
}

/** Solo il pulsante in basso a destra (senza toccare il menu: rifarlo chiuderebbe la ricerca mentre si scrive). */
fun MainActivity.refreshFab() {
    if (place == PLACE_DOCS || selecting || (pane?.selectedCount ?: 0) > 0) return
    val f = pane?.fab
    if (f != null) { fab.setText(f.first); fab.setIconResource(f.second); fab.show() } else fab.hide()
}

/** Foto e Cartelle senza «Accesso a tutti i file»: il foglietto-invito al posto della lastra. */
internal fun MainActivity.showAccessInvite() {
    val need = (place == PLACE_PHOTOS || place == PLACE_FOLDERS) && !Storage.hasAccess(this)
    findViewById<View>(R.id.accessInvite).isVisible = need
    if (need) {
        pane?.root?.isVisible = false
        findViewById<TextView>(R.id.inviteTitle).setText(if (place == PLACE_PHOTOS) R.string.photos_invite_title else R.string.folders_invite_title)
        findViewById<ImageView>(R.id.inviteIcon).apply {
            setImageResource(if (place == PLACE_PHOTOS) R.drawable.ic_photos else R.drawable.ic_folder)
            imageTintList = Sections.tint(placeHue(place))
        }
    } else pane?.root?.isVisible = true
}
