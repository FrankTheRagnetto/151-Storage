package com.the151universe.storage

import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.isVisible
import com.the151universe.storage.MediaActivity.Companion.actionButton

// MediaActivity, le barre d'acetato: il titolo con la data, il menu in alto (stella, ruota, Undo/Redo) e la barra in basso.

internal fun MediaActivity.updateTitle() {
    val m = current ?: return
    val el = elette[m.uri.toString()]
    // la foto si presenta con la sua data (la stessa legge di tutte le viste); il nome tecnico scende nella riga sotto
    // prima che la legge risponda, niente data inventata dall'orologio del file (diceva «12:00» o l'ora del
    // caricamento): il titolo resta il nome, la data arriva un attimo dopo
    // una data che è un'ipotesi si dice col «?» e senza ora ([Giudizio.dataDetta], la stessa del PC)
    val cartellaM = m.cloud?.path?.trim('/')?.substringBeforeLast('/', "") ?: m.path?.substringBeforeLast('/') ?: ""
    // la data per titolo, Keep e «Tap to fix the date» solo dove si giudica; altrove il nome del file
    val giudicaQui = Giudice.siGiudica(this, m)
    val quando = el?.takeIf { giudicaQui }?.let { Giudizio.dataDetta(it, cartellaM, it.oraVera) }
    toolbar.title = quando ?: m.name
    val parts = ArrayList<String>()
    if (Giudice.visto(Giudice.chiave(m))) parts += "✓" // già giudicata (A)
    // le simili una dopo l'altra, dette per prime (la riga si taglia a destra) — «I much preferred when similar pictures were just one after the other»
    val gruppi = ArrayList<Int>()
    sosia(m)?.let { (k, n) -> parts += "LOOK-ALIKE $k of $n"; gruppi += n }
    // la foto e il video di una Live Photo, uno dopo l'altro («so i see them together»);
    // LIVE anche quando è una look-alike, insieme, come il PC
    FotoVive.posto(items.map { it.cloud?.path?.trim('/') ?: it.path ?: "" }, pager.currentItem)?.let { (k, n) -> parts += "LIVE $k of $n"; gruppi += n }
    // in Random il conto è del mucchio (le 20 nuove non cambiano «k of n» sotto le mani, #ph09)
    // lotto D (telefono di prova, dalla ricerca: «LOOK-ALIKE 1 of 2 · 1 of 2»): se il gruppo è già tutta la fila, una voce sola ([Scritte.contoFila])
    val pos = pager.currentItem
    if (random) mucchioDi[m]?.let { j -> val nel = items.indices.filter { mucchioDi[items[it]] == j }; Scritte.contoFila(nel.indexOf(pos) + 1, nel.size, gruppi)?.let { parts += it } }
    else Scritte.contoFila(pos + 1, items.size, gruppi)?.let { parts += it }
    if (m.size > 0) parts += Sizes.short(m.size)
    if (quando != null) parts += m.name
    // #sg06 onda 2: la spunta «già giudicata» è l'icona ic_check, non il glifo ✓
    toolbar.subtitle = Icone.dentro(this, parts.joinToString(" · "), "✓", R.drawable.ic_check, ContextCompat.getColor(this, R.color.ink_muted),
        (resources.getDimension(R.dimen.text_meta) * 1.15f).toInt())
    // la data della legge (la stessa del PC, di On this day e dell'elenco), letta fuori dal filo dello schermo
    if (el == null) io.lavora { elettaDi(m)?.let { e -> elette[m.uri.toString()] = e; runOnUiThread { if (!isDestroyed && current === m) updateTitle() } } }
    // #so05 «date?» solo quando la data è un'ipotesi (cartella, orologio, o fuori dal periodo della sua cartella)
    val cartella = m.cloud?.path?.trim('/')?.substringBeforeLast('/', "") ?: m.path?.substringBeforeLast('/') ?: ""
    findViewById<TextView>(R.id.mDateTag).apply {
        isVisible = rigaData && giudicaQui && el != null && (m.path != null || m.cloud != null) && Giudizio.dataDubbia(el, cartella)
        // il gesto e il perché a parole («date? … what the fuck is this?»)
        // #sg06 onda 2: l'icona vera dell'avviso, non il glifo ⚠ scritto come lettera
        text = if (isVisible) Icone.dentro(this, "⚠ Tap to fix the date · " + Giudizio.perche(el, cartella), "⚠", R.drawable.ic_warning) else ""
    }
    vicini(m)
    // la stella e il ruota si rifanno DOPO il layout: dentro il cambio di pagina restavano invisibili sulla prima foto
    pager.post { if (!isDestroyed) buildMenu() }
    // il cambio di pagina arriva durante il layout del pager: ricostruire la barra lì la lascia a 0 px
    pager.post { if (!isDestroyed) buildActions() }
}

internal fun MediaActivity.buildMenu() {
    toolbar.menu.clear()
    val m0 = current
    if (m0 != null && favKey(m0) != null) toolbar.menu.add(0, 1, 1, R.string.fav_toggle)
        .setIcon(if (Favorites.has(this, favKey(m0)!!)) R.drawable.ic_star else R.drawable.ic_star_border)
        .setShowAsAction(android.view.MenuItem.SHOW_AS_ACTION_ALWAYS)
    if (m0 != null && !m0.isVideo) toolbar.menu.add(0, 2, 2, R.string.rotate).setIcon(R.drawable.ic_rotate).setShowAsAction(android.view.MenuItem.SHOW_AS_ACTION_ALWAYS)
    // Undo a schermo, finché c'è un gesto da disfare (anche di prima di riaprire l'app)
    // primo con l'ordine 0 (prima -1: Android lo rifiuta, «order does not contain a valid category», e il visore crollava dopo ogni ✓)
    // #rd13 Redo alla destra di Undo, insieme; quello senza niente da fare resta al suo posto, spento (come la barra di MainActivity)
    val k = CatenaTelefono.catena(this); val disfa = !k.vuota(); val rifai = k.daRifare()
    if (disfa || rifai) for ((id, testo, icona, on) in listOf(Quattro(3, R.string.undo, R.drawable.ic_undo, disfa), Quattro(4, R.string.redo, R.drawable.ic_redo, rifai)))
        toolbar.menu.add(0, id, 0, testo).setIcon(icona).setEnabled(on).also { it.setShowAsAction(android.view.MenuItem.SHOW_AS_ACTION_ALWAYS) }
            .icon?.mutate()?.alpha = if (on) 255 else MainActivity.SPENTO_ALPHA
}

internal fun MediaActivity.buildActions() {
    val row = findViewById<LinearLayout>(R.id.mActions)
    row.removeAllViews()
    val m = current
    val inCloud = m != null && Uploads.isUploaded(this, m.path ?: m.uri.toString(), m.size)
    val acts = ArrayList<Triple<Int, Int, () -> Unit>>()
    // la stessa barra ovunque, negli stessi posti («un solo visore»): Condividi · Carica/Scarica · Elimina ·
    // Info · Altro. Cambia solo la seconda: una foto del telefono si carica, una del cloud si scarica.
    acts += Triple(R.string.sel_share, R.drawable.ic_share) { share() }
    if (m?.cloud != null) acts += Triple(R.string.sel_download, R.drawable.ic_download) { saveCloud() }
    else acts += Triple(if (inCloud) R.string.media_in_cloud else R.string.upload_short, if (inCloud) R.drawable.ic_cloud_done else R.drawable.ic_upload) { upload() }
    // Keep (A) accanto a Delete (D); la stella (S) resta in alto
    val k = m?.takeIf { Giudice.siGiudica(this, it) }?.let { Giudice.chiave(it) }
    val kept = Giudice.visto(k)
    if (k != null) acts += Triple(if (kept) R.string.judge_kept else R.string.judge_keep, R.drawable.ic_check) { keep() }
    acts += Triple(R.string.sel_delete, R.drawable.ic_delete) { delete() }
    acts += Triple(R.string.media_info, R.drawable.ic_info) { info() }
    val canDelete = m != null && (m.cloud != null || m.path != null)
    for ((label, icon, run) in acts) row.addView(actionButton(this, label, icon, run,
        enabled = !(label == R.string.media_in_cloud) && !(label == R.string.sel_delete && !canDelete)).also { b ->
            if (label == R.string.judge_kept) b.setOnLongClickListener { unkeep(); true }
        },
        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
    lateinit var moreBtn: View
    moreBtn = actionButton(this, R.string.more, R.drawable.ic_more, { more(moreBtn) })
    row.addView(moreBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
}

internal fun MediaActivity.toggleChrome() {
    chrome = !chrome
    val c = WindowCompat.getInsetsController(window, window.decorView)
    c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    if (chrome) c.show(WindowInsetsCompat.Type.systemBars()) else c.hide(WindowInsetsCompat.Type.systemBars())
    // le barre sfumano invece di sparire a scatto
    Motion.fade(top, chrome)
    Motion.fade(bottom, chrome)
    controls?.let { Motion.fade(it, chrome && (video != null || exo != null)) }
}

/** #rd13 le quattro cose di un bottone della barra del visore (id, parola, icona, acceso). */
private data class Quattro(val id: Int, val testo: Int, val icona: Int, val on: Boolean)
