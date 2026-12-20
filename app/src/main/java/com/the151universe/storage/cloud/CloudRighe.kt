package com.the151universe.storage

import android.graphics.Bitmap
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.checkbox.MaterialCheckBox
import com.google.android.material.progressindicator.LinearProgressIndicator

// Il Cloud, le righe del foglio: elenco, griglia di foto, tessere delle cartelle, titoli, la riga ‹ giorno ›, e le anteprime.
// Le voci e lo stato le dà [CloudPane] ([p]).
// ------------------------------------------------------------ anteprime: le fa il telefono (CloudThumbs)

/** #tq8m la chiede una cella che si vede: rete caduta = [CloudThumbs.Riprova], la cella riprova da sola. */
internal fun CloudPane.thumb(drive: CloudDrive, e: CloudEntry): Bitmap? = CloudThumbs.get(act, drive, e, schermo = true)

internal class EntryAdapter(private val p: CloudPane) : RecyclerView.Adapter<EntryAdapter.VH>() {
    init { setHasStableIds(true) }
    private var rows: List<CloudEntry> = emptyList()
    private val px = p.act.dp(88)
    var grid = false
    fun submit(l: List<CloudEntry>) {
        grid = p.cols > 0 && p.query.isEmpty() && p.stack.lastOrNull()?.first != "v:trash"
        tessere = grid && p.cartellaVera()
        // in griglia, fra un titolo (o una cartella) e il prossimo, prima foto e video poi gli altri file
        rows = if (grid) Livelli.inGriglia(l, { it.isDir || it.ref.startsWith("v:") || it.ref.startsWith("h:") || it.ref == p.DAYNAV }, { Thumbs.isMedia(it.name) }) else l
        // i video delle Live Photo (stesso nome della foto, stessa cartella), per il bollino LIVE
        vivi = try { val k = rows.filter { !it.isDir && !it.ref.startsWith("v:") && !it.ref.startsWith("h:") }.associateBy { it.path.trim('/') }
            FotoVive.coppie(k.keys).values.flatten().filter { FotoVive.eVideo(it) }.mapNotNull { k[it]?.ref }.toHashSet() } catch (_: Exception) { emptySet() }
        @Suppress("NotifyDataSetChanged") notifyDataSetChanged()
    }
    private var vivi: Set<String> = emptySet()
    fun refresh() = notifyItemRangeChanged(0, rows.size)
    fun positionOf(ref: String) = rows.indexOfFirst { it.ref == ref }
    fun at(pos: Int): CloudEntry? = rows.getOrNull(pos)
    /** Toglie solo queste voci, con l'animazione di Android (le vicine scorrono al posto lasciato libero). */
    fun remove(refs: Set<String>) {
        for (i in rows.indices.reversed()) if (rows[i].ref in refs) { rows = rows.toMutableList().also { it.removeAt(i) }; notifyItemRemoved(i) }
    }
    override fun getItemCount() = rows.size
    override fun getItemId(position: Int) = Liste.id(rows[position].ref)
    /** in una cartella vera e in griglia anche le sottocartelle sono celle (tessere). */
    private var tessere = false
    override fun getItemViewType(position: Int) = rows[position].let {
        if (it.ref.startsWith("h:")) 1 else if (it.ref == p.DAYNAV) p.DAYNAV_TYPE else if (grid && !it.isDir && !it.ref.startsWith("v:") && Thumbs.isMedia(it.name)) MediaGrid.CELL
        else if (tessere && it.isDir && !it.ref.startsWith("v:")) MediaGrid.CARTELLA else 0
    }
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        VH(p.act.layoutInflater.inflate(when (viewType) { 1 -> R.layout.item_month; p.DAYNAV_TYPE -> R.layout.item_daynav; MediaGrid.CELL -> R.layout.item_photo; MediaGrid.CARTELLA -> R.layout.item_folder_tile; else -> R.layout.item_entry }, parent, false))

    override fun onBindViewHolder(h: VH, pos: Int) {
        val e = rows[pos]
        h.entry = e
        if (getItemViewType(pos) == MediaGrid.CELL) {
            val fav = Favorites.has(p.act, Favorites.cloud(e.path, e.isDir))
            val onPhone = Offline.copyOf(p.act, e) != null
            val d = Clouds.drive(p.act)
            val cellPx = p.act.resources.displayMetrics.widthPixels / maxOf(2, p.cols)
            val video = Thumbs.mimeOf(e.name).startsWith("video/")
            MediaGrid.bind(h.itemView, "c" + e.path + e.size + (if (p.cols == 2) "@2" else ""), cellPx, video,
                if (video) VideoLength.label(VideoLength.get(p.act, e.path)) else null,
                if (fav) R.drawable.ic_star else if (onPhone) R.drawable.ic_phone_storage else 0,
                p.selected.isNotEmpty(), p.selected.containsKey(e.ref), quick = { CloudThumbs.onPhone(p.act, e) },
                durationLater = { VideoLength.label(VideoLength.get(p.act, e.path)) },
                seen = Giudice.visto(Favorites.cloud(e.path))) { d?.let { p.thumb(it, e) } }
            h.itemView.contentDescription = e.name
            h.itemView.findViewById<View>(R.id.liveMark)?.isVisible = e.ref in vivi && p.selected.isEmpty()
            return
        }
        if (e.ref == p.DAYNAV) {
            h.itemView.findViewById<TextView>(R.id.dayName).text = e.name
            h.itemView.findViewById<View>(R.id.dayPrev).setOnClickListener { p.shiftDay(-1) }
            h.itemView.findViewById<View>(R.id.dayNext).setOnClickListener { p.shiftDay(1) }
            h.itemView.findViewById<View>(R.id.dayAnother).apply {
                isVisible = p.stack.lastOrNull()?.first == "v:randomday"
                setOnClickListener { p.todayKey = ""; p.load() }
            }
            return
        }
        if (e.ref.startsWith("h:")) {
            val t = h.itemView.findViewById<TextView>(R.id.month)
            val note = e.ref.startsWith("h:-1:") // la spiegazione dei Doppioni: una frase, non un'intestazione
            t.text = e.name; t.isSingleLine = !note; t.maxLines = if (note) 5 else 1; t.isAllCaps = !note
            t.setTextAppearance(if (note) R.style.TextAppearance_Viewer_Prose else R.style.TextAppearance_Viewer_Tab)
            h.itemView.layoutParams.height = if (note) ViewGroup.LayoutParams.WRAP_CONTENT else p.act.dp(44)
            h.itemView.setPadding(p.act.dp(12), if (note) p.act.dp(10) else 0, p.act.dp(12), if (note) p.act.dp(10) else 0)
            h.itemView.findViewById<TextView>(R.id.count).text = e.mime ?: ""; return
        }
        // la data in riga = la LeggeData (registro > dentro già letta > nome > cartella > orologio),
        // la stessa dell'ordine e del visore; prima registro ?: orologio e la stessa foto diceva due date
        val mostrata = if (e.isDir || e.ref.startsWith("t:")) e.mtime else CloudList.dataOrdine(p.act, e)
        // una foto si presenta con la sua data, il nome tecnico scende nella riga sotto (mockup del 07/12)
        // solo dove si giudica ([DoveSiGiudica]); altrove il nome del file
        val dataTitolo = !e.isDir && !e.ref.startsWith("t:") && Thumbs.isMedia(e.name) && mostrata > 0 && p.real(e) != null && Giudice.siGiudica(p.act, e.path)
        h.name.text = if (dataTitolo) Dates.short(mostrata) else e.name
        val icon = when {
            // le stesse icone della fila (Fila.icona): il dado è Random day, il calendario On this day
            e.ref == "v:random" || e.ref == "v:again" -> R.drawable.ic_shuffle
            e.ref.startsWith("v:") && e.ref != "v:favs" && e.ref != "v:emptytrash" && e.ref != "v:trash" -> Fila.icona(e.ref); e.ref == "v:favs" -> R.drawable.ic_star
            e.ref == "v:trash" || e.ref == "v:emptytrash" -> R.drawable.ic_delete
            else -> 0
        }
        RowPaint.paint(p.act, h.badge, h.icon, h.thumb, e.isDir, icon, e.name)
        // il colore della cartella lo dà solo il lavoro (verde/blu/oro), niente segni messi a mano
        // una cartella vera del cloud dice il suo spazio; date e «judged» solo dove si giudica ([DoveSiGiudica])
        val vera = e.isDir && icon == 0 && p.real(e) != null && !e.ref.startsWith("offline:")
        val giudica = vera && Giudice.siGiudica(p.act, e.path)
        val av = if (giudica) Clouds.drive(p.act)?.let { d ->
            Giudice.cartella(p.act, d, e, ancora = { h.entry?.path == e.path }) { a -> if (h.entry?.path == e.path) paintJudged(h, a) }
        } else null
        paintJudged(h, av)
        val date = if (mostrata > 0) Dates.short(mostrata) else ""
        val pct = p.downloading[e.ref]
        val conPercorso = p.percorsoMeta[e.ref] ?: if (pct == null && p.specialMeta[e.ref] == null && !e.ref.startsWith("v:") &&
            (p.query.isNotEmpty() || p.stack.lastOrNull()?.first?.startsWith("v:") == true) && e.path.contains('/'))
            Triple("", e.path.substringBeforeLast('/').trim('/'), if (dataTitolo) e.name else "") else null
        if (conPercorso != null) h.meta.conPercorso(conPercorso.first, conPercorso.second, conPercorso.third)
        else h.meta.tag = null // una riga riusata: il suo vecchio percorso non la riscrive più
        if (conPercorso == null) h.meta.text = when {
            p.specialMeta[e.ref] != null -> p.specialMeta[e.ref]
            e.ref.startsWith("v:") -> ""
            pct != null -> p.act.getString(R.string.cloud_downloading, pct)
            // una cartella con foto dice quanto è giudicata («3/8 judged · dates 8/8», come il PC)
            e.isDir -> if (vera) metaCartella(e, av, giudica, false) else date
            // e una foto tenuta (A) il suo ✓ anche nell'elenco, non solo nella griglia
            else -> listOf(if (Thumbs.isMedia(e.name) && Giudice.visto(Favorites.cloud(e.path))) "✓" else "", Sizes.short(e.size),
                if (dataTitolo) e.name else date).filter { it.isNotEmpty() }.joinToString(" · ")
        }
        // #sg06 onda 2: la spunta della foto tenuta (A) è l'icona ic_check, non il glifo ✓
        if (!e.isDir && h.meta.text.startsWith("✓")) h.meta.text = Icone.dentro(h.meta, h.meta.text, "✓", R.drawable.ic_check)
        h.meta.isVisible = !h.meta.text.isNullOrEmpty()
        if (pct != null) { h.progress.isVisible = true; h.progress.setIndicatorColor(ContextCompat.getColor(p.act, R.color.ink)); h.progress.setProgressCompat(pct, false) }
        else if (!e.isDir) h.progress.isVisible = false
        if (!e.isDir) Clouds.drive(p.act)?.let { d ->
            if (Thumbs.isMedia(e.name)) { // foto E video (prima solo le foto)
                h.thumb.isVisible = true
                val t = if (e.ref.startsWith("t:")) p.trashItems[e.ref] else null
                if (t == null) Thumbs.load(h.thumb, "c" + e.path + e.size, px, quick = { CloudThumbs.onPhone(p.act, e) }) { p.thumb(d, e) }
                else {
                    // nel cestino: l'anteprima di quando la foto era al suo posto (stesso percorso) se c'è; se no si fa
                    // dal file dentro il cestino e si salva col percorso di prima, così torna buona dopo il ripristino
                    val before = CloudEntry(WebDav.encPath(t.loc).trimEnd('/'), t.name, false, t.size, 0, null, t.origRel)
                    Thumbs.load(h.thumb, "c" + t.origRel + t.size, px, quick = { CloudThumbs.onPhone(p.act, before) }) { p.thumb(d, before) }
                }
            }
        }
        // segno «sul telefono»: la cartella tenuta, e ogni file che ha la sua copia
        val onPhone = !e.ref.startsWith("v:") && (if (e.isDir) Offline.isPinned(p.act, e.path) else Offline.copyOf(p.act, e) != null)
        val fav = !e.ref.startsWith("v:") && Favorites.has(p.act, Favorites.cloud(e.path, e.isDir))
        h.mark.isVisible = onPhone || fav
        h.mark.setImageResource(if (fav) R.drawable.ic_star else R.drawable.ic_phone_storage)
        val on = p.selected.containsKey(e.ref)
        h.itemView.isActivated = on
        h.check.isVisible = p.selected.isNotEmpty() && !e.ref.startsWith("v:")
        h.check.isChecked = on
        if (h.itemViewType == MediaGrid.CARTELLA) tessera(h, av, vera, giudica)
    }

    /**
     * #88nd la riga sotto il nome di una cartella vera: dove si giudica «1.2 GB · 3/8 judged · dates 8/8», altrove «7 folders
     * · 177.6 GiB» («just very simply how many folders, how much storage»). Lo spazio viene dal cloud
     * ([SpazioCloud]); chiesto qui, arriva da solo. Vuota finché la prima misura non c'è.
     */
    private fun metaCartella(e: CloudEntry, av: Giudizio.Avanzamento?, giudica: Boolean, tessera: Boolean): String {
        SpazioCloud.chiedi(p.act, e.path.trim('/').substringBeforeLast('/', "")) { p.spazioArrivato() }
        val giud = if (giudica) av?.takeIf { it.media > 0 }?.let { if (tessera) metaTessera(it) else it.testo() } else null
        // lo spazio davanti: su un telefono stretto la coda della riga si taglia («dates 20,553/20,5…»), lo spazio no
        return if (giud != null) listOfNotNull(SpazioCloud.peso(p.act, e), giud).joinToString(" · ") else SpazioCloud.riga(p.act, e) ?: ""
    }

    /** #zqj2 il conto della tessera: «7/864 judged» a 2 per riga (telefono di prova: «· dates…» tagliato), «7/864» a 3-4. */
    private fun metaTessera(a: Giudizio.Avanzamento) = "${Scritte.numero(a.giudicate)}/${Scritte.numero(a.media)}" + if (p.cols <= 2) " judged" else ""

    /** #zqj2 la tessera di una cartella (designer 14/12): larga una cella anche quando chiude la fila, l'icona ~36% del
     *  lato, nome 15sp a 2 per riga e 12sp a 3-4; il conto corto («7/864») a 3-4 per riga. */
    private fun tessera(h: VH, av: Giudizio.Avanzamento?, vera: Boolean, giudica: Boolean) {
        val c = maxOf(2, p.cols)
        val w = (p.list.width.takeIf { it > 0 } ?: p.act.resources.displayMetrics.widthPixels) / c
        val t = h.itemView.findViewById<View>(R.id.tile)
        (t.layoutParams as ViewGroup.MarginLayoutParams).let { lp -> val m = p.act.dp(2); if (lp.width != w - 2 * m) { lp.width = w - 2 * m; t.layoutParams = lp } }
        val i = p.act.dp(when (c) { 2 -> 64; 3 -> 40; else -> 28 })
        h.icon.layoutParams.let { lp -> if (lp.width != i) { lp.width = i; lp.height = i; h.icon.layoutParams = lp } }
        h.name.textSize = if (c == 2) 15f else 12f
        val e = h.entry ?: return
        if (vera) h.meta.text = metaCartella(e, if (giudica) av ?: Giudice.memo.ultimo(e.path.trim('/')) else null, giudica, true)
        h.meta.isVisible = !h.meta.text.isNullOrEmpty()
    }

    /**
     * #so05 la cartella giudicata: il quadratino prende verde/blu/oro ([Giudizio.Colore]) e sotto il nome una barra
     * sottile = quanto è giudicato. Niente giudizio = il bollino di sempre; nessuna foto = niente barra.
     */
    private fun paintJudged(h: VH, av: Giudizio.Avanzamento?) {
        val judged = av?.let { Giudice.colore(it.colore) }?.let { ContextCompat.getColor(p.act, it) }
        val tint = judged
        h.badge.backgroundTintList = tint?.let { android.content.res.ColorStateList.valueOf(it) }
        h.icon.imageTintList = android.content.res.ColorStateList.valueOf(if (tint != null) Sections.onHue(p.act, tint) else ContextCompat.getColor(p.act, R.color.ink))
        val bar = av != null && av.media > 0
        h.progress.isVisible = bar
        if (bar) {
            h.progress.setIndicatorColor(judged ?: ContextCompat.getColor(p.act, R.color.judged_green))
            h.progress.setProgressCompat((av!!.quota * 100).toInt().coerceIn(0, 100), false)
            h.progress.contentDescription = av.testo()
            // contata dopo (in sottofondo): la riga sotto il nome si aggiorna anche lei
            h.meta.text = h.entry?.let { metaCartella(it, av, true, h.itemViewType == MediaGrid.CARTELLA) } ?: av.testo()
            h.meta.isVisible = true
        }
    }

    inner class VH(v: View) : RecyclerView.ViewHolder(v) {
        val badge: TextView by lazy { v.findViewById(R.id.badge) }
        val icon: ImageView by lazy { v.findViewById(R.id.icon) }
        val thumb: ImageView by lazy { v.findViewById(R.id.thumb) }
        val name: TextView by lazy { v.findViewById(R.id.name) }
        val meta: TextView by lazy { v.findViewById(R.id.meta) }
        val mark: ImageView by lazy { v.findViewById(R.id.mark) }
        val progress: LinearProgressIndicator by lazy { v.findViewById(R.id.progress) }
        val check: MaterialCheckBox by lazy { v.findViewById(R.id.check) }
        var entry: CloudEntry? = null
        init {
            v.setOnClickListener { val e = entry ?: return@setOnClickListener; if (p.selected.isNotEmpty()) { if (!e.ref.startsWith("v:") && !e.ref.startsWith("h:")) p.toggle(e) } else p.open(e, v) }
            v.setOnLongClickListener { entry?.takeIf { p.pickable(it) }?.let { p.toggle(it); p.dragSel.start(bindingAdapterPosition) }; true }
            // nelle celle della griglia «check» è un'immagine, non una casella: il tocco lo gestisce la cella
            if (v.findViewById<View?>(R.id.check) is MaterialCheckBox) check.setOnClickListener { entry?.let { p.toggle(it) } }
        }
    }
}
