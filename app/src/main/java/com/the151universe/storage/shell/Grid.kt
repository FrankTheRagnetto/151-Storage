package com.the151universe.storage

import android.graphics.Bitmap
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView

/**
 * La griglia delle foto, uguale ovunque («coerenza»). Media è sempre a griglia; in Telefono e nel Cloud
 * una cartella dove almeno metà dei file sono foto o video si vede a griglia (le sottocartelle e gli altri file restano
 * righe sopra e sotto), a meno che l'utente non scelga «Mostra come elenco» o «come griglia» dal menu.
 */
object MediaGrid {
    const val CELL = 2
    /** #zqj2 una cartella nella griglia (2/3/4 per riga, item_folder_tile): diversa da 0, 1, [CELL] e dal giorno del Cloud (3). */
    const val CARTELLA = 4

    /**
     * La vista, uguale in Media, Cloud e Telefono: 0 = elenco, 2/3/4 = foto e video in griglia con tanti per
     * riga. Il bottone in alto la fa girare: elenco → 2 → 3 → 4 → elenco. Ogni posto ricorda la sua.
     * (Prima c'era solo «griglia o elenco», a 4: `view_<posto>` 1 = elenco, 2 = griglia; si legge una volta sola.)
     */
    fun cols(ctx: android.content.Context, place: String, default: Int): Int {
        val p = ctx.getSharedPreferences("settings", 0)
        if (p.contains("cols_$place")) return p.getInt("cols_$place", default)
        return when (p.getInt("view_$place", 0)) { 1 -> 0; 2 -> 4; else -> default }
    }

    fun cycle(ctx: android.content.Context, place: String, default: Int): Int {
        val next = when (cols(ctx, place, default)) { 0 -> 2; 2 -> 3; 3 -> 4; else -> 0 }
        ctx.getSharedPreferences("settings", 0).edit().putInt("cols_$place", next).apply()
        return next
    }

    /** L'icona del bottone dice la vista di adesso. */
    fun icon(cols: Int) = when (cols) { 0 -> R.drawable.ic_view_list; 2 -> R.drawable.ic_view_grid2; 3 -> R.drawable.ic_view_grid3; else -> R.drawable.ic_view_grid4 }

    /** Una griglia dove le righe che non sono celle prendono tutta la larghezza; [setCols] cambia quante per riga. */
    fun layout(rv: RecyclerView, cols: Int = 3): GridLayoutManager {
        val glm = GridLayoutManager(rv.context, maxOf(1, cols))
        glm.spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
            override fun getSpanSize(position: Int): Int {
                val a = rv.adapter ?: return glm.spanCount
                return when (a.getItemViewType(position)) {
                    CELL -> 1
                    // l'ultima cartella di una fila prende il resto della riga (la tessera resta larga una cella,
                    // item_folder_tile): le foto ricominciano a capo, mai una foto accanto a una cartella
                    CARTELLA -> if (position + 1 < a.itemCount && a.getItemViewType(position + 1) == CARTELLA) 1 else {
                        var i = position; while (i > 0 && a.getItemViewType(i - 1) == CARTELLA) i--
                        glm.spanCount - ((position - i) % glm.spanCount)
                    }
                    else -> glm.spanCount
                }
            }
        }
        rv.layoutManager = glm
        return glm
    }

    fun setCols(rv: RecyclerView, cols: Int) {
        (rv.layoutManager as? GridLayoutManager)?.let { if (it.spanCount != maxOf(1, cols)) it.spanCount = maxOf(1, cols) }
    }

    /** Veste una cella (item_photo): miniatura o icona, durata dei video, segno, casella di selezione. */
    fun bind(v: View, key: String, px: Int, isVideo: Boolean, duration: String?, mark: Int, selecting: Boolean, on: Boolean,
             quick: (() -> Bitmap?)? = null, durationLater: (() -> String?)? = null, seen: Boolean = false, make: () -> Bitmap?) {
        val thumb = v.findViewById<ImageView>(R.id.thumb)
        val dur = v.findViewById<TextView>(R.id.duration)
        val cloud = v.findViewById<FrameLayout>(R.id.cloudMark)
        val check = v.findViewById<ImageView>(R.id.check)
        thumb.scaleType = ImageView.ScaleType.CENTER_CROP
        val same = thumb.tag == key // la stessa cella ridisegnata (scelta, tolta): la scala si muove; una cella nuova no
        Thumbs.load(thumb, key, px, fallback = { placeholder(v, isVideo) }, quick = quick) {
            val b = make()
            // la durata arriva insieme all'anteprima: se la cella è ancora lei, si scrive
            if (isVideo && duration == null) durationLater?.invoke()?.let { s -> v.post { if (thumb.tag == key) dur.text = s } }
            b
        }
        dur.isVisible = isVideo
        dur.text = duration ?: "▶"
        cloud.isVisible = mark != 0
        if (mark != 0) (cloud.getChildAt(0) as ImageView).setImageResource(mark)
        seenMark(v, seen, mark != 0)
        if (same) Motion.fade(check, selecting) else Motion.setShown(check, selecting) // entrando in selezione le caselle sfumano
        check.background = ContextCompat.getDrawable(v.context, if (on) R.drawable.cell_check_on else R.drawable.cell_check_off)
        Motion.scale(thumb, if (on) 0.84f else 1f, animate = same) // rientra morbida
    }

    /** #so05 il ✓ «vista» (A) della cella: in basso a destra, a sinistra della stella / nuvola quando c'è anche lei. */
    fun seenMark(v: View, seen: Boolean, beside: Boolean) {
        val s = v.findViewById<View>(R.id.seenMark) ?: return
        s.isVisible = seen
        if (!seen) return
        val lp = s.layoutParams as FrameLayout.LayoutParams
        val end = v.context.dp(if (beside) 25 else 4)
        if (lp.marginEnd != end) { lp.marginEnd = end; s.layoutParams = lp }
    }

    /** Senza miniatura (HEIC, PNG, video del cloud): l'icona del tipo, disegnata una volta sola. */
    private val placeholders = HashMap<Boolean, Bitmap>()
    private fun placeholder(v: View, video: Boolean): Bitmap? = synchronized(placeholders) {
        placeholders.getOrPut(video) {
            val ctx = v.context
            val size = ctx.dp(96)
            val b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val c = android.graphics.Canvas(b)
            c.drawColor(ContextCompat.getColor(ctx, R.color.acetate_sunk))
            val d = ContextCompat.getDrawable(ctx, if (video) R.drawable.ic_play else R.drawable.ic_photos)!!.mutate()
            d.setTint(ContextCompat.getColor(ctx, R.color.ink_muted))
            val i = ctx.dp(32); d.setBounds((size - i) / 2, (size - i) / 2, (size + i) / 2, (size + i) / 2); d.draw(c)
            b
        }
    }
}

/**
 * L'ordine, uguale in Media, Cloud, Telefono e Documenti: il bottone accanto a quello della vista lo cambia
 * a ogni tocco (niente finestre) e dice a parole com'è ordinato. Ogni posto ricorda il suo, anche chiudendo l'app.
 * 0 dal più nuovo, 1 dal più vecchio, 2 nome, 3 dal più grande, 4 tipo (non in Media: lì sono tutte foto e video).
 * Le cartelle restano sempre in cima.
 */
object Order {
    const val NEWEST = Livelli.NEWEST; const val OLDEST = Livelli.OLDEST; const val NAME = Livelli.NAME; const val SIZE = Livelli.SIZE; const val TYPE = Livelli.TYPE
    private val SHORT = arrayOf("Newest", "Oldest", "A–Z", "Largest", "Type")
    private val LONG = arrayOf("newest first", "oldest first", "A–Z", "largest first", "by type")
    /** #zqj2 la parola sotto l'icona del bottone: l'ordine di adesso a colpo d'occhio. */
    private val WORD = arrayOf("New", "Old", "A–Z", "Size", "Type")

    /** Prima ogni posto aveva i suoi numeri (`clSort`/`fdSort`: 0 nome, 1 data, 2 dimensione, 3 tipo; `libSort`: 0 data,
     *  1 nome, 2 dimensione; `phSort` = questi): si leggono una volta. */
    fun get(ctx: android.content.Context, place: String, default: Int): Int {
        val p = ctx.getSharedPreferences("settings", 0)
        if (p.contains("order_$place")) return valid(place, p.getInt("order_$place", default))
        val old = mapOf("photos" to "phSort", "cloud" to "clSort", "folders" to "fdSort", "docs" to "libSort")[place] ?: return default
        if (!p.contains(old)) return default
        val v = p.getInt(old, 0)
        return when (place) {
            "photos" -> valid(place, v)
            "docs" -> when (v) { 1 -> NAME; 2 -> SIZE; else -> NEWEST }
            else -> when (v) { 1 -> NEWEST; 2 -> SIZE; 3 -> TYPE; else -> NAME }
        }
    }

    /** Gli ordini di un posto: in Media niente A–Z né tipo. */
    fun choices(place0: String) = place0.substringBefore('@').let { place -> when {
        // nel Cloud A–Z anche nelle cartelle di foto ([Livelli.scelteCloud]); il posto «cloud…@cartella» = quella cartella
        place == "cloud" + Livelli.Livello.FOTO.chiave -> Livelli.scelteCloud(Livelli.Livello.FOTO).toIntArray()
        // le scelte per livello sono di core ([Livelli.scelte]): il posto dice il livello col suo suffisso
        place == "photos" || place.endsWith(Livelli.Livello.FOTO.chiave) -> Livelli.scelte(Livelli.Livello.FOTO).toIntArray()
        // nel Cloud una cartella di sole cartelle (Camera, gli anni) si ordina anche lei, A–Z di base
        place == "cloud" + Livelli.Livello.CARTELLE.chiave -> Livelli.SCELTE_CARTELLE_TELEFONO.toIntArray()
        // altrove (Phone) una cartella di sole cartelle sta sempre A–Z
        place.endsWith(Livelli.Livello.CARTELLE.chiave) -> Livelli.scelte(Livelli.Livello.CARTELLE).toIntArray()
        // «Whole library» del Cloud, dalla più nuova o dalla più vecchia
        place.endsWith("/all") -> intArrayOf(NEWEST, OLDEST)
        else -> Livelli.scelte(Livelli.Livello.ALTRO).toIntArray()
    } }

    /** Un ordine che il posto non ha più (Media su «nome», di prima) torna al primo. */
    fun valid(place: String, order: Int) = if (order in choices(place)) order else choices(place)[0]

    fun cycle(ctx: android.content.Context, place: String, current: Int): Int {
        val c = choices(place)
        val next = c[(c.indexOf(current) + 1) % c.size]
        ctx.getSharedPreferences("settings", 0).edit().putInt("order_$place", next).apply()
        return next
    }

    fun short(order: Int) = SHORT[order.coerceIn(0, 4)]
    fun long(order: Int) = LONG[order.coerceIn(0, 4)]
    fun parola(order: Int) = WORD[order.coerceIn(0, 4)]
}

/**
 * La riga del conteggio: UNA sola, sotto la barra in alto, sempre nello stesso posto qualunque sezione sia aperta
 * La linea non si sposta passando da una sezione all'altra. A sinistra il testo
 * del posto aperto («3 folders · 12 files»), a destra i bottoni: l'ordine (solo icona dal #c38m;
 * il tocco dice l'ordine nuovo), Sort mode e la vista (elenco, 2, 3, 4 per riga). Un tocco = il prossimo. Ogni posto registra il suo testo e
 * i suoi gesti; [activate] mostra quelli del posto aperto. Il riquadro è un velo più scuro, più scuro ancora al tocco.
 */
object StatusBar {
    private class Entry(val status: TextView, val onSort: () -> Unit, val onView: () -> Unit, val ready: () -> Boolean) {
        var order = 0; var cols = 0
        /** il bottone si mostra solo dove cambia qualcosa («tocco A-Z e la vista, l'elenco non cambia»). */
        var ordina = true; var vista = true
        /** #zqj2 DOWNLOAD della cartella: null = non c'è (non è una cartella vera del Cloud), false = da scaricare, true = scaricata. */
        var scarica: Boolean? = null; var onScarica: (() -> Unit)? = null
    }
    private val entries = HashMap<String, Entry>()
    private var current: String? = null

    /** Quello che un posto tiene in mano: aggiorna la parola e l'icona quando cambiano. */
    class Buttons(private val act: android.app.Activity, private val place: String) {
        fun show(order: Int, cols: Int, ordina: Boolean = true, vista: Boolean = true) {
            entries[place]?.let { it.order = order; it.cols = cols; it.ordina = ordina; it.vista = vista }
            if (current == place) render(act)
        }
        /** #zqj2 il bottone DOWNLOAD nella riga: [stato] null = nascosto; [tocco] lo scarica o ne toglie la copia. */
        fun scarica(stato: Boolean?, tocco: () -> Unit) {
            entries[place]?.let { if (it.scarica == stato && it.onScarica != null) { it.onScarica = tocco; return }; it.scarica = stato; it.onScarica = tocco }
            if (current == place) render(act)
        }
    }

    fun attach(status: TextView, place: String, onSort: () -> Unit, onView: () -> Unit, ready: () -> Boolean = { true }): Buttons {
        val act = status.context as android.app.Activity
        // il foglio sotto resta staccato dal bordo della sua lastra, come quando la riga stava lì
        (status.parent as? ViewGroup)?.let { old -> old.setPadding(old.paddingLeft, act.dp(8), old.paddingRight, old.paddingBottom); old.removeView(status) }
        val slot = act.findViewById<android.widget.FrameLayout>(R.id.statusSlot)
        status.setTextColor(ink ?: androidx.core.content.ContextCompat.getColor(act, R.color.on_hue_dark))
        dueRighe(status)
        status.isVisible = false
        slot.addView(status, android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        entries[place] = Entry(status, onSort, onView, ready)
        // il bottone è solo l'icona: il tocco dice l'ordine nuovo
        act.findViewById<View>(R.id.sortBtn).setOnClickListener { current?.let { entries[it] }?.let { e -> e.onSort(); Ask.toast(act, "Order: " + Order.long(e.order)) } }
        act.findViewById<View>(R.id.viewBtn).setOnClickListener { current?.let { entries[it] }?.onView?.invoke() }
        act.findViewById<View>(R.id.downloadBtn).setOnClickListener { current?.let { entries[it] }?.onScarica?.invoke() }
        return Buttons(act, place)
    }

    /**
     * #cl12 lotto D (telefono di prova: «8 folders · 0/8 folders j…», «20 files · 20 at random w…») — UNA regola per ogni riga di stato
     * del telefono: niente puntini su un testo che informa. Su uno schermo stretto la riga va a capo, su DUE righe, e solo
     * fra un pezzo e l'altro (dopo «·»): dentro un pezzo gli spazi non si spezzano («0/8 folders judged» resta insieme).
     * Fatto alla vista ([android.text.method.TransformationMethod]), così vale per ogni testo che un posto ci scrive.
     * I puntini restano solo oltre la seconda riga. Il PC ha la sua riga larga: non cambia.
     */
    private fun dueRighe(status: TextView) {
        status.isSingleLine = false
        status.maxLines = 2
        status.ellipsize = android.text.TextUtils.TruncateAt.END
        // due righe dentro la fila alta 52dp: l'aria sopra e sotto si stringe (una riga sola resta al centro della fila)
        status.setPadding(status.paddingLeft, status.context.dp(2), status.paddingRight, status.context.dp(2))
        status.transformationMethod = object : android.text.method.TransformationMethod {
            // #cl12 lotto E (telefono di prova: «…at random wi / th their…»): la larghezza della riga, perché un pezzo che da solo non ci
            // sta resti spezzabile ai suoi spazi ([Scritte.capoFraPezzi]); ancora senza larghezza = la regola di prima
            override fun getTransformation(source: CharSequence?, view: View?): CharSequence? = source?.let {
                val tv = view as? TextView
                val w = tv?.let { v -> v.width - v.totalPaddingLeft - v.totalPaddingRight } ?: 0
                capoFraPezzi(it, if (w > 0) w.toFloat() else Float.POSITIVE_INFINITY) { t -> tv?.paint?.measureText(t) ?: 0f }
            }
            override fun onFocusChanged(view: View?, sourceText: CharSequence?, focused: Boolean, direction: Int, previouslyFocusedRect: android.graphics.Rect?) {}
        }
        // la trasformazione si fa allo scrivere il testo: la riga che prende (o cambia) larghezza lo riscrive, misurato
        status.addOnLayoutChangeListener { v, l, _, r, _, ol, _, orr, _ -> if (r - l != orr - ol) v.post { status.text = status.text } }
    }

    /** [Scritte.capoFraPezzi] sul testo della riga, tenendo gli span (le icone dentro il testo). */
    private fun capoFraPezzi(s: CharSequence, w: Float, misura: (String) -> Float): CharSequence {
        val t = Scritte.capoFraPezzi(s.toString(), w, misura)
        if (s !is android.text.Spanned) return t
        val b = android.text.SpannableStringBuilder(s)
        for (i in t.indices) if (t[i] != s[i]) b.replace(i, i + 1, t[i].toString())
        return b
    }

    private var ink: Int? = null // finché [tint] non l'ha detto: l'inchiostro sopra una tinta chiara (R.color.on_hue_dark)

    /** Il colore del testo e dei bottoni sopra la tinta del posto aperto. */
    fun tint(act: android.app.Activity, color: Int) {
        ink = color
        for (e in entries.values) e.status.setTextColor(color)
        val c = android.content.res.ColorStateList.valueOf(color)
        act.findViewById<ImageView>(R.id.sortIcon).imageTintList = c
        act.findViewById<TextView>(R.id.sortWord).setTextColor(color)
        act.findViewById<ImageView>(R.id.downloadBtn).imageTintList = c
        act.findViewById<ImageView>(R.id.viewBtn).imageTintList = c
        sortMode(act, ModoSmista.acceso)
    }

    /** #rd13 il bottone Sort mode della riga: spento = come l'ordine (inchiostro della riga, il vassoio); acceso = la spunta
     *  sul verde del giudice, scritta chiara (come «SORT MODE» del PC e la ✓ delle foto giudicate). */
    fun sortMode(act: android.app.Activity, on: Boolean) {
        val b = act.findViewById<View>(R.id.sortModeBtn) ?: return
        val ctx = act
        val su = if (on) androidx.core.content.ContextCompat.getColor(ctx, R.color.on_hue_light) else ink ?: androidx.core.content.ContextCompat.getColor(ctx, R.color.on_hue_dark)
        // il fondo nuovo azzera l'aria dentro il bottone (Android prende quella del disegno): la si rimette (telefono di prova 13/12)
        val pad = intArrayOf(b.paddingLeft, b.paddingTop, b.paddingRight, b.paddingBottom)
        b.setBackgroundResource(if (on) R.drawable.soft_button_tall_on else R.drawable.soft_button_tall)
        b.setPadding(pad[0], pad[1], pad[2], pad[3])
        act.findViewById<TextView>(R.id.sortModeText).setTextColor(su)
        act.findViewById<ImageView>(R.id.sortModeIcon).apply { setImageResource(if (on) R.drawable.ic_check else R.drawable.ic_smista); imageTintList = android.content.res.ColorStateList.valueOf(su) }
        b.isActivated = on
        b.contentDescription = act.getString(R.string.sort_mode) + if (on) ": on. Tap to show everything." else ": off. Tap to hide what you've judged."
    }

    /** Il posto aperto (o cambiato il suo stato: cloud collegato, permesso dato…): testo e bottoni suoi. */
    fun activate(act: android.app.Activity, place: String) {
        current = place
        for ((k, e) in entries) e.status.isVisible = k == place
        render(act)
    }

    private fun render(act: android.app.Activity) {
        val e = current?.let { entries[it] }
        val on = e != null && e.ready()
        val sort = act.findViewById<View>(R.id.sortBtn)
        val view = act.findViewById<android.widget.ImageButton>(R.id.viewBtn)
        // invisibili, non spariti: la riga non si muove. anche dove toccarli non cambierebbe niente (una cartella di
        // sole cartelle sta sempre A–Z, #so08; righe di cartelle non hanno griglia; le viste speciali hanno il loro ordine)
        // l'ordine invece SPARISCE (telefono di prova: «7 folders · 0/7 fol…» dietro il suo posto vuoto): Sort mode e la vista,
        // ancorati a destra, restano fermi; il testo prende lo spazio
        sort.visibility = if (on && e!!.ordina) View.VISIBLE else View.GONE
        // DOWNLOAD sta per primo e sparisce davvero dove non serve (gli altri restano fermi a destra)
        val dl = act.findViewById<ImageView>(R.id.downloadBtn)
        val stato = if (on) e!!.scarica else null
        dl.visibility = if (stato != null) View.VISIBLE else View.GONE
        if (stato != null) {
            dl.setImageResource(if (stato) R.drawable.ic_cloud_done else R.drawable.ic_download)
            dl.contentDescription = if (stato) "Downloaded on this phone. Tap to remove the download." else "Download this folder to the phone"
        }
        view.visibility = if (on && e!!.vista) View.VISIBLE else View.INVISIBLE
        e?.status?.isVisible = e.ready()
        if (e == null) return
        sort.contentDescription = "Order: " + Order.long(e.order) + ". Tap to change."
        act.findViewById<TextView>(R.id.sortWord).text = Order.parola(e.order)
        view.setImageResource(MediaGrid.icon(e.cols))
        view.contentDescription = (if (e.cols == 0) "View: list" else "View: ${e.cols} per row") + ". Tap to change."
    }
}

/**
 * I colori a cascata dello schedario (scendendo, sotto-colori della stessa famiglia, tutto collegato): la linguetta del posto ha il suo colore; sotto, le sotto-linguette (album, tipi, cartelle) stanno su quel
 * colore — quella scelta ha un sotto-colore della stessa famiglia e si fonde col foglio sotto, le altre stanno dietro,
 * un po' più scure e più corte.
 */
object Shades {
    private val steps = floatArrayOf(0.26f, 0.40f, 0.18f, 0.34f, 0.48f)
    fun lighter(c: Int, f: Float) = androidx.core.graphics.ColorUtils.blendARGB(c, android.graphics.Color.WHITE, f)
    fun darker(c: Int, f: Float) = androidx.core.graphics.ColorUtils.blendARGB(c, android.graphics.Color.BLACK, f)
    /** Il sotto-colore della linguetta numero [i]: sempre della famiglia del posto, mai uguale al posto. */
    fun sub(ctx: android.content.Context, hue: Int, i: Int) = legible(ctx, lighter(hue, steps[((i % steps.size) + steps.size) % steps.size]))

    /**
     * Il nome sopra un sotto-colore si legge almeno a 4,5:1: di notte «ALL» degli album (ottanio schiarito del 26%) stava
     * a 4,2:1. Se non basta, il colore si sposta a piccoli passi dalla parte opposta all'inchiostro.
     */
    fun legible(ctx: android.content.Context, c: Int): Int {
        var bg = c or 0xFF000000.toInt()
        repeat(8) {
            val ink = Sections.onHue(ctx, bg)
            if (androidx.core.graphics.ColorUtils.calculateContrast(ink, bg) >= 4.5) return bg
            // blendARGB arrotonda anche l'alfa (0xFE): calculateContrast vuole un fondo pieno, se no si chiude l'app
            bg = (if (androidx.core.graphics.ColorUtils.calculateLuminance(ink) < 0.5) lighter(bg, 0.04f) else darker(bg, 0.04f)) or 0xFF000000.toInt()
        }
        return bg
    }
    /** Una linguetta non scelta: dietro, un po' più scura del colore su cui sta. */
    fun behind(hue: Int) = darker(hue, 0.20f)
    /** Il foglio a profondità [d] (Cloud: più si scende nelle cartelle, più è chiaro). */
    fun depth(hue: Int, d: Int) = lighter(hue, (0.20f + 0.11f * d).coerceAtMost(0.70f))

    /** Veste una linguetta (Chip a forma di linguetta): scelta = [sub] e attaccata sotto; no = dietro e più corta. */
    fun paintTab(c: com.google.android.material.chip.Chip, on: Boolean, rowHue: Int, sub: Int) {
        val bg = if (on) sub else behind(rowHue)
        c.chipBackgroundColor = android.content.res.ColorStateList.valueOf(bg)
        val ink = Sections.onHue(c.context, bg)
        // dietro il testo si smorza un poco, ma mai sotto 4,5:1
        val soft = androidx.core.graphics.ColorUtils.setAlphaComponent(ink, 0xCC)
        val softOk = androidx.core.graphics.ColorUtils.calculateContrast(androidx.core.graphics.ColorUtils.compositeColors(soft, bg or 0xFF000000.toInt()), bg or 0xFF000000.toInt()) >= 4.5
        c.setTextColor(if (on || !softOk) ink else soft)
        c.chipIconTint = android.content.res.ColorStateList.valueOf(ink)
        c.translationY = if (on) 0f else c.context.dp(6).toFloat()
    }
}
