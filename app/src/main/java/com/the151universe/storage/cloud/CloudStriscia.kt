package com.the151universe.storage

import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import com.google.android.material.dialog.MaterialAlertDialogBuilder

// Il Cloud, #fd06 la striscia della cartella aperta: contatore, perché, FIX DATES, DOWNLOAD / REMOVE DOWNLOAD.
// Pezzi di [CloudPane] (lo stato della striscia resta là).
// ------------------------------------------------------------ #fd06 la striscia della cartella aperta

/** Una cartella vera del cloud: non la radice, non Random/Oggi/Doppioni/Preferiti/cestino, non una ricerca. */
internal fun CloudPane.cartellaVera(): Boolean {
    val top = stack.lastOrNull() ?: return false
    return stack.size > 1 && !top.first.startsWith("v:") && query.isEmpty() && top.second.trim('/').isNotEmpty()
}

internal fun CloudPane.entryOfDir(): CloudEntry {
    val (ref, path) = stack.last()
    val p = path.trim('/')
    return CloudEntry(if (ref.startsWith("offline:")) WebDav.encPath(p) else ref, p.substringAfterLast('/'), true, -1, 0, null, p)
}

/**
 * Il contatore («16 to judge · 6 dates to confirm»), sotto il perché a parole e i gesti: FIX DATES (solo se qualche data
 * è da confermare), DOWNLOAD / REMOVE DOWNLOAD (= «Keep on phone» di questa cartella). I conti fuori dal filo dello schermo
 * e senza letture del cloud (le voci sono quelle già mostrate); si rifanno quando cambiano visti, stelle, date o voci.
 */
internal fun CloudPane.renderFolderStrip() {
    // nel cestino «Empty trash» è un gesto in testa (come il bottone del PC), non una riga vestita da file
    if (stack.lastOrNull()?.first == "v:trash" && query.isEmpty()) {
        folderStrip.isVisible = trashItems.isNotEmpty(); stripKey = ""; dcPath = ""; dc = null
        counter.isVisible = false; why.isVisible = false
        bar.scarica(null) {}; (folderBtns.parent as View).isVisible = true
        if (!(folderBtns.childCount == 1 && folderBtns.getChildAt(0).tag == "f:emptytrash")) {
            folderBtns.removeAllViews()
            folderBtns.addView(chip("f:emptytrash", act.getString(R.string.trash_empty_all), R.drawable.ic_delete) { emptyTrash() })
            paintFns(boardHue)
        }
        return
    }
    if (!cartellaVera()) { folderStrip.isVisible = false; stripKey = ""; bar.scarica(null) {}; return }
    val top = stack.last()
    val path = top.second.trim('/')
    // dove non si giudica niente «to judge» né «dates to confirm» (né FIX DATES): restano i gesti della cartella
    if (!Giudice.siGiudica(act, path)) {
        dc = null; dcPath = path; stripKey = ""; counter.isVisible = false; why.isVisible = false
        renderFolderBtns(path)
        folderStrip.isVisible = folderBtns.childCount > 0
        return
    }
    if (dcPath != path) {
        dc = null; dcPath = path; stripKey = ""
        // l'ultimo
        // contatore saputo di questa cartella c'è SUBITO, al suo posto; il conto nuovo lo sostituisce senza spostare
        val ultima = striscia.getString(path, null)?.split('\u0001')
        counter.isVisible = ultima != null; counter.text = ultima?.getOrNull(0) ?: ""
        // un perché salvato prima (era «To judge: …») non si mostra più; quello delle date torna col conto nuovo
        val perche = ultima?.getOrNull(1)?.takeUnless { it.startsWith("To judge") }
        why.isVisible = !perche.isNullOrEmpty(); why.text = perche ?: ""
    }
    renderFolderBtns(path)
    // senza DOWNLOAD (salito nella riga in alto) la striscia c'è solo se ha qualcosa da dire
    folderStrip.isVisible = counter.isVisible || why.isVisible || folderBtns.childCount > 0
    if (shownFor != top.first) return // le righe di questa cartella non sono ancora arrivate
    // contate tutte, anche quelle che il Sort mode nasconde
    val voci = tuttiItems.filter { !it.isDir && (real(it) != null || it.ref.startsWith("offline:")) }
    val conDentro = tuttiItems.any { it.isDir && !it.ref.startsWith("v:") }
    val rifDir = top.first
    val v = Giudice.versione(act)
    val key = "$path@$v@${voci.size}@${voci.hashCode()}"
    if (key == stripKey) return
    stripKey = key
    val g = ++stripGen
    val app = act.applicationContext
    try {
        conti.lavora {
            // una cartella con sottocartelle si conta sull'albero intero (come il suo colore); FIX DATES vale per tutto
            val r = try {
                val tutti = if (!conDentro) voci else Clouds.drive(app)?.let { d -> Giudice.memo.albero(path, { Giudizio.leggiAlbero(d, rifDir, path) }) { voci } }?.filter { !it.isDir } ?: voci
                Giudizio.dateDi(path, tutti, { it.name }, { Giudice.giudicata(app, it) }, { CloudList.eletta(app, it) }, { it.path.trim('/').substringBeforeLast('/', "") })
            } catch (_: Exception) { null }
            act.runOnUiThread {
                if (g != stripGen || act.isDestroyed || dcPath != path || r == null) return@runOnUiThread
                dc = r
                counter.isVisible = r.media > 0
                counter.text = r.contatore()
                val parole = if (r.media > 0) r.parole(conDove = false) else null  // niente «To judge: …»
                why.isVisible = parole != null
                why.text = parole ?: ""
                if (r.media > 0) striscia.edit().putString(path, r.contatore() + "\u0001" + (parole ?: "")).apply() else striscia.edit().remove(path).apply()
                renderFolderBtns(path)
                folderStrip.isVisible = counter.isVisible || why.isVisible || folderBtns.childCount > 0
            }
        }
    } catch (_: Exception) {}
}

internal fun CloudPane.renderFolderBtns(path: String) {
    val fix = (dc?.takeIf { dcPath == path }?.daConfermare ?: 0) > 0
    // DOWNLOAD / REMOVE DOWNLOAD nella riga in alto, solo icona (StatusBar); qui resta FIX DATES
    val kept = Offline.isPinned(act, path)
    bar.scarica(kept) { if (Offline.isPinned(act, dcPath)) removeDownload() else downloadFolder() }
    val want = listOfNotNull("f:fix".takeIf { fix })
    if (folderBtns.childCount == want.size && (0 until folderBtns.childCount).all { folderBtns.getChildAt(it).tag == want[it] }) return
    folderBtns.removeAllViews()
    for (w in want) folderBtns.addView(chip(w, "Fix dates", R.drawable.ic_today) { fixDates() })
    (folderBtns.parent as View).isVisible = want.isNotEmpty()
    paintFns(boardHue)
}

/** DOWNLOAD = «Keep on phone» di questa cartella (scaricare per smistare è «very fucking fast»). */
internal fun CloudPane.downloadFolder() {
    if (!cartellaVera()) return
    act.askNotifications()
    Offline.pin(act, listOf(entryOfDir()))
    renderFolderBtns(dcPath); statusLine()
    Toast.makeText(act, R.string.offline_pinned, Toast.LENGTH_LONG).show()
}

/** REMOVE DOWNLOAD: via la copia sul telefono (il cloud tiene tutto), dopo una domanda. */
internal fun CloudPane.removeDownload() {
    if (!cartellaVera()) return
    val path = stack.last().second.trim('/')
    val roots = Offline.rootsOf(act, path).toSet()
    if (roots.isEmpty()) { renderFolderBtns(path); return }
    val nomi = roots.joinToString(", ") { it.substringAfterLast('/').ifEmpty { "Cloud" } }
    MaterialAlertDialogBuilder(act).setTitle("Remove the download of «$nomi»?")
        .setMessage(R.string.offline_unpin_root_body)
        .setNegativeButton(R.string.cancel, null)
        .setPositiveButton("Remove download") { _, _ ->
            Offline.unpinPaths(act, roots)
            renderFolderBtns(path); statusLine(); adapter.refresh()
            Ask.toast(act, act.getString(R.string.offline_removed))
        }.show()
}

/**
 * FIX DATES: le foto senza data (dentro o nel nome) e quelle che dicono un altro mese, una riga ciascuna (un tocco la
 * apre nel visore, dove la riga ⚠ sistema). «Keep <mese> for these N» conferma a mano la data mostrata adesso di ogni
 * foto senza data; «One date for all…» ne mette una sola a tutte. Poi UNDO.
 */
internal fun CloudPane.fixDates() {
    val r = dc ?: return
    val path = dcPath
    val box = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; setPadding(act.dp(24), act.dp(4), act.dp(24), act.dp(4)) }
    lateinit var dlg: androidx.appcompat.app.AlertDialog
    fun riga(e: CloudEntry, el: LeggeData.Eletta?, dice: String) {
        val v = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, act.dp(8), 0, act.dp(8))
            background = ContextCompat.getDrawable(act, android.util.TypedValue().also { act.theme.resolveAttribute(android.R.attr.selectableItemBackground, it, true) }.resourceId)
            addView(TextView(act).apply { text = e.name; setTextAppearance(R.style.TextAppearance_Viewer_Body); isSingleLine = true; ellipsize = android.text.TextUtils.TruncateAt.MIDDLE })
            addView(TextView(act).apply {
                text = (if (el == null) "No date" else (if (el.oraVera) Dates.withTime(el.ms) else Dates.short(el.ms))) + " · " + dice
                setTextAppearance(R.style.TextAppearance_Viewer_Meta)
            })
            setOnClickListener { dlg.dismiss(); shownItems.firstOrNull { it.path == e.path }?.let { open(it) } ?: open(e) }
        }
        box.addView(v)
    }
    fun titolo(t: String) = box.addView(TextView(act).apply { text = t; setTextAppearance(R.style.TextAppearance_Viewer_Tab); isAllCaps = true; setPadding(0, act.dp(12), 0, act.dp(2)) })
    if (r.senza.isNotEmpty()) {
        titolo("No date inside · ${r.senza.size}")
        for ((e, el) in r.senza) riga(e, el, el?.fonte?.parole?.let { "a guess $it" } ?: "nothing says when it was shot")
    }
    // le
    // foto di un altro mese, una domanda per cartella e mese; una risposta = un tocco
    val domande = r.domande()
    if (domande.isNotEmpty()) titolo("Another month · ${r.fuori.size} in ${domande.size} " + if (domande.size == 1) "question" else "questions")
    for (q in domande) {
        val periodo = LeggeData.cartella(q.cartella)
        val dove = r.mediaDove.keys.filter { d -> d != q.cartella && LeggeData.cartella(d)?.let { Giudizio.meseDi(it.first) == q.mese && it.second - it.first > 86_400_000L * 2 } == true }
            .minByOrNull { it.substringAfterLast('/').length }
        box.addView(TextView(act).apply {
            text = q.testo(); setTextAppearance(R.style.TextAppearance_Viewer_Body); setPadding(0, act.dp(10), 0, act.dp(2))
            background = ContextCompat.getDrawable(act, android.util.TypedValue().also { act.theme.resolveAttribute(android.R.attr.selectableItemBackground, it, true) }.resourceId)
            setOnClickListener { dlg.dismiss(); q.voci.first().first.let { e -> shownItems.firstOrNull { it.path == e.path }?.let { open(it) } ?: open(e) } }
        })
        box.addView(TextView(act).apply {
            text = q.voci.take(3).joinToString(" · ") { (e, el) -> e.name + " " + Dates.short(el.ms) } + if (q.voci.size > 3) " …" else ""
            setTextAppearance(R.style.TextAppearance_Viewer_Meta); isSingleLine = true; ellipsize = android.text.TextUtils.TruncateAt.END
        })
        fun risposta(t: String, go: () -> Unit) = box.addView(com.google.android.material.button.MaterialButton(act, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = t; isAllCaps = false; setOnClickListener { dlg.dismiss(); go() }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        risposta("It belongs here") { scriviDate(path, q.voci.map { (e, el) -> Triple(realOf(e), el.ms, el.ms as Long?) }, "", qui = true) }
        if (periodo != null && q.meseCartella != null) risposta("The camera was wrong: ${q.meseCartella}") {
            scriviDate(path, q.voci.map { (e, el) -> Triple(realOf(e), Giudizio.spostaNelMese(el.ms, periodo), el.ms as Long?) }, "") }
        risposta(if (dove != null) "Move to ${dove.substringAfterLast('/')}" else "Move…") { spostaDomanda(path, q.voci.map { realOf(it.first) }, dove) }
    }
    val tenibili = r.senza.mapNotNull { (e, el) -> el?.let { Triple<CloudEntry, Long, Long?>(realOf(e), it.ms, it.ms) } }
    val saltate = r.senza.count { it.second == null }
    // i due gesti in cima, a tutta larghezza: come bottoni del dialogo andavano in pila e «One date for all…» usciva
    // dallo schermo (telefono di prova 06/12)
    var at = 0
    fun gesto(t: String, pieno: Boolean, go: () -> Unit) = box.addView(
        com.google.android.material.button.MaterialButton(act, null, if (pieno) com.google.android.material.R.attr.materialButtonStyle else com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = t; isAllCaps = false; setOnClickListener { dlg.dismiss(); go() }
        }, at++, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    if (tenibili.isNotEmpty()) gesto(if (r.mese != null) "Keep ${r.mese} for these ${tenibili.size}" else "Keep these dates for ${tenibili.size}", true) {
        scriviDate(path, tenibili, if (saltate > 0) " · $saltate skipped: no date to keep" else "")
    }
    if (r.senza.isNotEmpty()) gesto("One date for all ${r.senza.size}…", false) { unaData(path, r) }
    if (r.senza.isEmpty()) box.addView(TextView(act).apply { text = "One question per folder and month, one tap answers it. Tap a question to look at the photos first."; setTextAppearance(R.style.TextAppearance_Viewer_Prose); setPadding(0, act.dp(4), 0, act.dp(4)) }, 0)
    dlg = MaterialAlertDialogBuilder(act).setTitle(r.contatore())
        .setView(ScrollView(act).apply { addView(box) })
        .setNegativeButton(R.string.cancel, null)
        .show()
}

/** La voce vera del cloud: quelle lette dalla copia sul telefono hanno un riferimento «offline:». */
internal fun CloudPane.realOf(e: CloudEntry) = if (e.ref.startsWith("offline:")) e.copy(ref = WebDav.encPath(e.path).trimEnd('/')) else e

/** «One date for all…»: un giorno (alle 12:00, ora del posto) per tutte le foto senza data. */
internal fun CloudPane.unaData(path: String, r: Giudizio.DateCartella<CloudEntry>) {
    val da = LeggeData.cartella(path)?.first ?: r.senza.firstNotNullOfOrNull { it.second?.ms } ?: System.currentTimeMillis()
    val c = java.util.Calendar.getInstance().apply { timeInMillis = da }
    android.app.DatePickerDialog(act, { _, y, mo, g ->
        val ms = java.util.Calendar.getInstance().apply { clear(); set(y, mo, g, 12, 0, 0) }.timeInMillis
        scriviDate(path, r.senza.map { (e, el) -> Triple(realOf(e), ms, el?.ms) }, "")
    }, c.get(java.util.Calendar.YEAR), c.get(java.util.Calendar.MONTH), c.get(java.util.Calendar.DAY_OF_MONTH)).apply {
        datePicker.maxDate = System.currentTimeMillis() + 86_400_000L
        setTitle("One date for ${r.senza.size}")
    }.show()
}

/** #dt06 «Move to <mese>» di una domanda: dritto nella sua cartella, o (senza una cartella nota) la scelta di sempre. */
internal fun CloudPane.spostaDomanda(path: String, items: List<CloudEntry>, dest: String?) {
    val drive = Clouds.drive(act) ?: return
    val go = { dests: List<String> ->
        cloudOp {
            for ((d, comeCopia) in Cartelle.piano(dests, false)) {
                val esiti = drive.transferMany(items, d, comeCopia, SPOSTA_INSIEME)
                for ((e, r) in items.zip(esiti)) r.onSuccess { nr -> if (!comeCopia) { val np = android.net.Uri.decode(nr).trim('/'); CloudState.moved(act, e.path, np); CloudThumbs.follow(act, e.path, np) } }
                esiti.firstNotNullOfOrNull { it.exceptionOrNull() }?.let { throw it }
            }
            Giudice.memo.dimentica(path)
            act.getString(R.string.done_moved, items.size)
        }
    }
    if (dest != null) go(listOf(dest)) else FolderPicker.show(act, drive, path, R.string.move_here, piu = go) { d -> go(listOf(d)) }
}

/** Le date nel registro (un viaggio solo), poi il messaggio con UNDO; contatore, colori e barre si rifanno. */
internal fun CloudPane.scriviDate(path: String, voci: List<Triple<CloudEntry, Long, Long?>>, nota: String, qui: Boolean = false) {
    val drive = Clouds.drive(act) ?: return
    val reg = RegistroDate.attivo ?: return
    io.lavora {
        val (n, msg) = try { CorreggiData.cloudTutte(drive, reg, voci, qui = qui) } catch (e: Exception) { 0 to Parole.vista(e) }
        act.runOnUiThread {
            if (act.isDestroyed) return@runOnUiThread
            dopoDate()
            val sb = com.google.android.material.snackbar.Snackbar.make(root, msg + nota, com.google.android.material.snackbar.Snackbar.LENGTH_LONG)
            // anche le date nella catena dell'Undo (su disco); l'UNDO di 8 s disfa la stessa voce
            if (n > 0) { val v = CatenaTelefono.date(act, voci.map { it.first })
                sb.setDuration(8000).setAction("UNDO") { CatenaTelefono.disfa(act, v, io) { e -> if (!act.isDestroyed) { dopoDate(); e?.let { Ask.toast(act, it.testo) } } } } }
            sb.show()
        }
    }
}

// una data sistemata RIORDINA anche (prima solo ridisegno: in Oldest la foto portata al 2019 restava in fondo)
internal fun CloudPane.dopoDate() { stripKey = ""; if (tuttiItems.isNotEmpty()) show(tuttiItems) else { renderFolderStrip(); adapter.refresh() } }
