package com.the151universe.storage

import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.util.Locale

// Il Cloud, la navigazione intelligente: la radice coi Preferiti, la fila delle funzioni, Random / On this day / Duplicates /
// Similar / Whole library, la ricerca, le linguette, Nuova cartella. Pezzi di [CloudPane] (lo stato resta là).
// ------------------------------------------------------------ navigazione intelligente e funzioni di un altro programma

internal fun CloudPane.special(ref: String, label: Int, meta: String): CloudEntry {
    specialMeta[ref] = meta
    return CloudEntry(ref, act.getString(label), true, -1, 0, null, act.getString(label))
}

/**
 * Com'è la lista del cloud fatta dal telefono, e quanto combacia con quella di un altro apparecchio finché un altro apparecchio la fa ancora
 * («finché la lista del telefono non è provata, quella di un altro apparecchio resta»). Si legge e basta.
 */
internal fun CloudPane.listInfo() {
    val d = Clouds.drive(act) ?: return
    val m = CloudList.meta(act, d)
    val n = { k: String -> String.format(java.util.Locale.UK, "%,d", m?.optLong(k) ?: 0) }
    val msg = if (m == null || !m.has("builtAt")) "This phone hasn't made its list yet: it does it when the app opens.\nIn use now: " +
        (if (Index.source == "pi") "the Pi's list" else "none") else buildString {
        append("Made by this phone ").append(Dates.withTime(m.optLong("builtAt"))).append(".\n")
        append(Index.righeLista(m.optLong("media"), m.optLong("files"), m.optLong("dirs"))).append("\n") // il numero di Whole library
        if (m.has("dupsAt")) append(plural(Index.gruppiDoppioni(m.optInt("dupGroups")), "group", "groups")).append(" of duplicates").append(if (m.optBoolean("dupExact")) " (checked by the cloud, exact)" else " (start and end compared)").append(".\n")
        append("In use now: ").append(if (Index.source == "phone") "this phone's list" else if (Index.source == "pi") "the Pi's list" else "none").append(".\n")
        if (m.has("favsImported")) {
            append("\nMachine favourites: ").append(m.optInt("favsKept")).append(" are now stars")
            val mv = m.optJSONArray("favsMoved")?.length() ?: 0
            if (mv > 0) append(" (").append(mv).append(" found where they were moved)")
            append(".")
            m.optJSONArray("favsMissing")?.let { a -> if (a.length() > 0) { append(" Not found:"); for (i in 0 until a.length()) append("\n· ").append(a.getString(i).substringAfterLast('/')) } }
            append("\n")
        }
        if (lastOpen.isNotEmpty()) append("\nLast opened · ").append(lastOpen).append(".\n")
        append("\n").append(VideoLength.summary(act)).append(".\n")
        if (m.has("datesImported")) append("\nShot dates copied once from the Pi: ").append(n("datesImported")).append(". The Pi isn't needed any more.")
    }
    com.google.android.material.dialog.MaterialAlertDialogBuilder(act).setTitle(R.string.cloud_list).setMessage(msg).setPositiveButton(R.string.ok, null).show()
}

/**
 * Alla radice: in cima i Preferiti, sotto le cartelle. Le funzioni (Random, Un giorno a caso, Oggi negli
 * anni, Doppioni) non sono più righe come cartelle: stanno nella riga di bottoni sopra il foglio ([renderFns]).
 */
/** La radice di nuovo, dalle righe che ha già (niente rete): i conti nuovi delle sue righe speciali. */
internal fun CloudPane.ridipingiRadice() { cache[stack.first().first]?.let { show(decorateRoot(it)) } }

/**
 * #cl12 lotto E (telefono di prova: radice 31 finché non apri la vista, poi 22) — i preferiti che il cloud non ha ancora confermato
 * si chiedono dietro; poi si confronta col numero che la radice MOSTRA (non col risultato della domanda, che non
 * vede ciò che è stato dipinto nel frattempo) e, se diverso, la radice si ridipinge. Chiamata da [decorateRoot] e
 * quando la lista del cloud (e con lei i preferiti di un altro programma) è pronta.
 */
internal fun CloudPane.verificaPreferiti(drive: CloudDrive) {
    if (!Preferiti.daVerificare(drive.label, Favorites.stelle(act).tutte())) return
    sfondo.lavora {
        Preferiti.verificaNuove(drive, Favorites.stelle(act).tutte())
        val ora = Preferiti.conta(drive.label, Favorites.stelle(act).tutte())
        act.runOnUiThread { if (!act.isDestroyed && stack.size == 1 && query.isEmpty() && contoRadice >= 0 && ora != contoRadice) ridipingiRadice() }
    }
}

internal fun CloudPane.decorateRoot(items: List<CloudEntry>): List<CloudEntry> {
    // solo le stelle ancora VIVE (una cancellata o spostata via non conta più: prima la radice diceva 30 e la vista 19)
    // il numero della vista ([Preferiti.conta]: stelle vive + Machine, una volta per percorso, meno le sparite), lo stesso del PC
    val drive = Clouds.drive(act)
    val stelle = Favorites.stelle(act).tutte()
    val n = if (drive == null) 0 else Preferiti.conta(drive.label, stelle)
    contoRadice = n
    // #cl12 lotto D: un preferito che il cloud non ha ancora confermato (quelli di un altro programma arrivano con la lista, DOPO
    // l'apertura del Cloud) si chiede adesso, dietro; se il numero cambia la radice si ridipinge da sola
    if (drive != null) verificaPreferiti(drive)
    // il cestino sempre in vista, non solo nel menu («no way to see the trash in the app»)
    // il cestino sta nella fila delle icone, sempre in vista; qui solo le cartelle (e le stelle)
    if (n > 0) return listOf(special("v:favs", R.string.v_favs, plural(n, "item", "items"))) + items
    return items
}

/**
 * La riga delle funzioni («little square icon buttons… fit in one single line»): solo alla radice,
 * senza ricerca; icone quadrate senza parole, tutte in UNA riga a larghezza piena (prima chip con parole che si
 * scorrevano di lato: se ne vedevano 3). Il nome a un tocco lungo (suggerimento) e per chi legge lo schermo. Il cestino
 * c'è sempre; le viste della lista solo se c'è la lista del cloud.
 */
internal fun CloudPane.renderFns() {
    val on = stack.size == 1 && query.isEmpty()
    fnStrip.isVisible = on
    if (!on) return
    val want = Fila.icone(Index.available, Index.hasDups(), Index.hasSimilar())
    if (fns.childCount == want.size && (0 until fns.childCount).all { fns.getChildAt(it).tag == want[it] }) return
    fns.removeAllViews()
    for (ref in want) fns.addView(fnIcon(ref))
    paintFns(Shades.depth(boardColor(), 0))
}

internal fun CloudPane.fnIcon(ref: String) = com.google.android.material.button.MaterialButton(act, null, com.google.android.material.R.attr.materialIconButtonStyle).apply {
    tag = ref
    val nome = act.getString(Fila.nome(ref))
    icon = ContextCompat.getDrawable(act, Fila.icona(ref))
    iconSize = act.dp(22)
    iconPadding = 0
    iconGravity = com.google.android.material.button.MaterialButton.ICON_GRAVITY_TEXT_START
    insetTop = 0; insetBottom = 0
    minWidth = 0; minimumWidth = 0; minHeight = act.dp(44); minimumHeight = act.dp(44)
    setPadding(0, 0, 0, 0)
    cornerRadius = act.dp(6)
    contentDescription = nome
    androidx.appcompat.widget.TooltipCompat.setTooltipText(this, nome)
    layoutParams = LinearLayout.LayoutParams(0, act.dp(44), 1f).apply { marginEnd = act.dp(4) }
    setOnClickListener {
        if (stack.size != 1) return@setOnClickListener
        todayKey = ""
        if (ref == "v:trash") clearSelection()
        push(ref, nome)
    }
}

/** Un bottone a chip del Cloud (le funzioni della radice, i gesti della cartella aperta): lo stesso aspetto. */
internal fun CloudPane.chip(ref: String, label: String, icon: Int, click: () -> Unit) = com.google.android.material.chip.Chip(act).apply {
    tag = ref
    setEnsureMinTouchTargetSize(false)
    chipMinHeight = act.dp(46).toFloat()
    setTextAppearance(R.style.TextAppearance_Viewer_Tab)
    chipStrokeWidth = 0f
    // il colore del Cloud: si vede che sono bottoni (funzioni), non cartelle né linguette
    chipBackgroundColor = android.content.res.ColorStateList.valueOf(boardColor())
    Sections.onHue(act, boardColor()).let { ink -> setTextColor(ink); chipIconTint = android.content.res.ColorStateList.valueOf(ink) }
    elevation = 0f
    stateListAnimator = null
    text = label.uppercase(Locale.UK)
    chipIcon = ContextCompat.getDrawable(act, icon)
    isChipIconVisible = true
    chipIconSize = act.dp(16).toFloat()
    contentDescription = text
    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = act.dp(3) }
    setOnClickListener { click() }
}

/** «2024-12» → «December 2024»; «» → «No date». */
internal fun CloudPane.meseLabel(m: String): String = try {
    java.time.YearMonth.parse(m).let { Scritte.meseAnno(it.monthValue, it.year) }
} catch (_: Exception) { "No date" }

/** Intestazione di gruppo: a sinistra il titolo (Archivo), a destra la misura (Mono), come «OTTOBRE 2026 … 17». */
internal fun CloudPane.header(label: String, n: Int, count: String = "") = CloudEntry("h:$n:$label", label, false, -1, 0, count.ifEmpty { null }, "")

internal fun CloudPane.loadVirtual(drive: CloudDrive, ref: String) {
    // il visore può aver portato a un altro mucchio (oltre l'ultima foto, o indietro): allora quello
    val kept = keepRandom.takeIf { ref == "v:random" && keepRandomMucchio == MucchiRandom.mostrato && !nuovoMucchio }
    keepRandom = null
    if (kept != null) { ++gen; spin.isVisible = false; show(kept); return }
    lavagnaPulita(ref)
    spin.isVisible = !pull.isRefreshing
    val g = ++gen
    val t0 = android.os.SystemClock.elapsedRealtime()
    // le cartelle tolte dall'altro apparecchio: si rilegge dietro, e se sono cambiate si ridisegna
    if (ref == "v:dups" || ref == "v:similar") sfondo.lavora {
        val prima = Index.fuori
        val ora = FuoriDoppioni.leggi(act, drive)
        if (ora != prima) { Index.fuoriAdesso(ora); act.runOnUiThread { if (g == gen) load() } }
        // e i doppioni già tolti da un altro apparecchio (nel cestino del cloud) spariscono anche qui
        if (try { CloudState.dalCestino(act, drive) } catch (_: Exception) { false }) act.runOnUiThread { if (g == gen) load() }
    }
    (if (ref == "v:favs") io else quick).lavora {
        val t1 = android.os.SystemClock.elapsedRealtime()
        val items: List<CloudEntry> = try {
            when {
                // «Random» pesca prima fra le foto che hanno già l'anteprima sul telefono: istantaneo anche a giro in corso
                // lo stesso mucchio del PC: 20 a caso E le loro simili intere, decise ADESSO. Prima 16 e le
                // simili entravano nel visore una a una mentre si scorreva: «1 of 16» → «3 of 17» → «of 18»
                // i mucchi ricordati come sul PC ([MucchiRandom]): tornando su Random si
                // ritrova quello che si guardava (anche quello a cui il visore è arrivato); «More at random» ne pesca uno nuovo
                ref == "v:random" -> {
                    MucchiRandom.cambiaCloud(drive.label)
                    if (nuovoMucchio || MucchiRandom.mostrato !in 0 until MucchiRandom.quanti()) {
                        nuovoMucchio = false
                        MucchiRandom.nuovo(if (ModoSmista.acceso) { i -> !Giudice.giudicata(act, Index.entry(act, drive, i.path)) } else null).takeIf { it >= 0 }?.let { MucchiRandom.mostrato = it }
                    }
                    listOf(special("v:again", R.string.v_again, "")) +
                        MucchiRandom.mucchio(MucchiRandom.mostrato).mapNotNull { Index.vivo(it) }.distinct().map { Index.entry(act, drive, it) }
                }
                // #ph09 «tutta la libreria»: un titolo per mese; #sj8z dalla più nuova o dalla più vecchia
                ref == "v:all" -> Index.libreria(vecchie = Order.get(act, "cloud/all", Order.NEWEST) == Order.OLDEST).groupBy { it.date.take(7) }.entries.flatMapIndexed { i, (mese, l) ->
                    listOf(header(meseLabel(mese), 20_000 + i, plural(l.size, "item", "items"))) + l.map { Index.entry(act, drive, it.path) }
                }
                ref == "v:today" || ref == "v:randomday" -> {
                    if (todayKey.isEmpty()) todayKey = if (ref == "v:today") Index.mmdd(java.util.Calendar.getInstance()) else Index.randomDay() ?: ""
                    val days = Index.onThisDay(todayKey)
                    // una riga sola in cima: ‹ giorno › (prima due righe e il giorno solo nella riga del conteggio)
                    listOf(CloudEntry(DAYNAV, dayLabel(todayKey), false, -1, 0, null, "")) +
                        days.flatMapIndexed { i, (y, l) -> listOf(header(y, i, plural(l.size, "item", "items"))) + l.map { Index.entry(act, drive, it.path) } }
                }
                ref == "v:dups" -> listOf(header(act.getString(R.string.dups_note, Scritte.giorno(Index.dupsBuiltAt)), -1)) +
                    Index.duplicates().take(200).flatMapIndexed { i, gr ->
                        listOf(header("Same file · " + plural(gr.copie, "copy", "copies"), i, Sizes.short(gr.size) + " each")) +
                            gr.files.map { Index.entry(act, drive, it) }
                    }
                // dal 151 Sorter: le foto quasi uguali vicine, la migliore (la più grande) per prima
                ref == "v:similar" -> listOf(header(act.getString(R.string.similar_note), -1)) +
                    Index.similar().take(300).flatMapIndexed { i, gr ->
                        listOf(header(gr.titolo, 10_000 + i, Scritte.giorno(gr.day))) +
                            gr.files.map { (p, _) -> Index.entry(act, drive, p) }
                    }
                // la lista e il numero di core ([Preferiti]), gli stessi del PC
                ref == "v:favs" -> Preferiti.voci(drive, Favorites.stelle(act).tutte())
                else -> emptyList()
            }
        } catch (e: Exception) { emptyList() }
        act.runOnUiThread {
            if (g != gen || act.isDestroyed) return@runOnUiThread
            spin.isVisible = false
            pull.isRefreshing = false
            show(items)
            trace(ref, items, t0, t1)
            if (ref == "v:random" || ref == "v:today" || ref == "v:randomday") dropVanished(drive, items, g)
            if (ref == "v:random") popIn() // «Random» e «More at random»: le foto entrano una dopo l'altra
        }
    }
}

/**
 * la lista del telefono si rifà al più ogni
 * 6 ore, e una cartella spostata da un'altra parte (PC, un'altra app) restava in Random e Oggi nel posto vecchio,
 * con l'anteprima di prima. Dopo averle mostrate, un controllo per file (fuori dal thread principale): quelle che il
 * cloud dice di NON avere spariscono e restano via finché la lista non le rivede ([CloudState.deleted]). Un errore
 * di rete non toglie niente.
 */
internal fun CloudPane.dropVanished(drive: CloudDrive, items: List<CloudEntry>, g: Int) {
    if (!drive.knowsInfo) return
    val files = items.filter { !it.isDir && !it.ref.startsWith("v:") && !it.ref.startsWith("h:") && !it.ref.startsWith("offline:") && it.ref != DAYNAV }
    if (files.isEmpty()) return
    io.lavora {
        val gone = files.filter { e -> try { drive.info(e.ref) == null } catch (_: Exception) { false } }
        if (gone.isEmpty()) return@lavora
        CloudState.deleted(act, gone.map { it.path })
        act.runOnUiThread {
            if (g != gen || act.isDestroyed) return@runOnUiThread
            val refs = gone.map { it.ref }.toSet()
            show(tuttiItems.filter { it.ref !in refs })
        }
    }
}

/**
 * Il tracciante delle aperture («misura dove va il tempo»): attesa in coda, lista fatta, e quante anteprime
 * erano già sul telefono (quelle che mancano arrivano dalla rete, una per una). Si legge in ⋮ › About the cloud list.
 */
internal fun CloudPane.trace(ref: String, items: List<CloudEntry>, t0: Long, t1: Long) {
    val now = android.os.SystemClock.elapsedRealtime()
    val media = items.filter { !it.ref.startsWith("v:") && !it.ref.startsWith("h:") && Thumbs.isMedia(it.name) }.take(48) // le prime sullo schermo
    val ready = media.count { CloudThumbs.fileFor(act, it.path).isFile }
    val name = when (ref) { "v:all" -> "Whole library"; "v:random" -> "Random"; "v:today" -> "On this day"; "v:randomday" -> "Random day"; "v:dups" -> "Duplicates"; "v:similar" -> "Similar"; else -> "Favourites" }
    lastOpen = String.format(java.util.Locale.UK, "%s: waited %.2f s, list %.2f s, %d of %d previews already on the phone", name,
        (t1 - t0) / 1000.0, (now - t1) / 1000.0, ready, media.size)
    android.util.Log.i("151Storage", "apertura $lastOpen")
}

/** Entrata leggera della griglia (dissolvenza + piccolo ingrandimento, 16 celle in ~0,4 s): non ferma niente. */
internal fun CloudPane.popIn() {
    val a = android.view.animation.AnimationSet(true).apply {
        addAnimation(android.view.animation.AlphaAnimation(0f, 1f))
        addAnimation(android.view.animation.ScaleAnimation(0.92f, 1f, 0.92f, 1f, android.view.animation.Animation.RELATIVE_TO_SELF, 0.5f, android.view.animation.Animation.RELATIVE_TO_SELF, 0.5f))
        duration = 200; interpolator = android.view.animation.DecelerateInterpolator()
    }
    list.layoutAnimation = android.view.animation.LayoutAnimationController(a, 0.08f)
    list.scheduleLayoutAnimation()
}

internal fun CloudPane.dayLabel(key: String): String {
    val p = key.split('-'); if (p.size != 2) return ""
    return "${p[1].toInt()} ${Scritte.MESI[p[0].toInt() - 1]}".uppercase(java.util.Locale.UK)
}

internal fun CloudPane.shiftDay(by: Int) {
    val p = todayKey.split('-'); if (p.size != 2) return
    val c = java.util.Calendar.getInstance().apply { set(2024, p[0].toInt() - 1, p[1].toInt()); add(java.util.Calendar.DAY_OF_MONTH, by) }
    todayKey = Index.mmdd(c)
    load()
}

/** Ricerca: con l'indice di un altro programma in tutto il cloud, altrimenti dentro la cartella aperta e sotto (fino a 300 cartelle). */
internal fun CloudPane.searchCloud(drive: CloudDrive, q: String) {
    spin.frase = act.getString(R.string.cloud_searching)
    spin.isVisible = !pull.isRefreshing
    val g = ++gen
    val (ref0, path) = stack.last()
    io.lavora {
        // #cl12 lotto D: uno in più del tetto, per dire «500+ results» e non un 500 che sembra esatto
        val res0 = (if (Index.available) Index.search(act, drive, q, limit = Index.TETTO_RICERCA + 1) else null) ?: run {
            val words = q.lowercase().split(' ').filter { it.isNotBlank() }
            val out = ArrayList<CloudEntry>()
            val todo = ArrayDeque(listOf(if (ref0.startsWith("v:")) "/" to "" else ref0 to path))
            var n = 0
            while (todo.isNotEmpty() && n < 300 && out.size <= Index.TETTO_RICERCA && q == query) {
                val (r, p) = todo.removeFirst(); n++
                val kids = try { drive.list(r, p) } catch (_: Exception) { continue }
                for (k in kids) { if (k.isDir) todo.addLast(k.ref to k.path); if (words.all { k.name.lowercase().contains(it) }) out += k }
            }
            out
        }
        val res = res0.take(Index.TETTO_RICERCA)
        act.runOnUiThread { if (g == gen && !act.isDestroyed) { spin.isVisible = false; pull.isRefreshing = false; oltreTetto = res0.size > res.size; show(res) } }
    }
}

/**
 * Dove sei, a linguette (la fascia grigia «dice solo in che cartella sei»): la radice e ogni cartella
 * aperta sono linguette sul blu del Cloud; l'ultima è la scelta e si fonde col foglio, che schiarisce scendendo.
 * Un tocco su una linguetta di prima torna lì.
 */
internal fun CloudPane.renderCrumbs(drive: CloudDrive) {
    val first = drive.label.substringBefore(" · ").ifEmpty { "Cloud" }
    // cercando, la
    // linguetta dice dove si cerca; ogni risultato dice la SUA cartella nella riga sotto il nome
    val ovunque = query.isNotEmpty()
    // senza la lista del cloud la ricerca cammina dalla cartella aperta: lo dice
    val qui = stack.lastOrNull()?.takeIf { !Index.available && stack.size > 1 && !it.first.startsWith("v:") }?.second?.substringAfterLast('/')
    val labels = if (ovunque) listOf(first, if (qui == null) act.getString(R.string.search_everywhere_tab) else act.getString(R.string.search_here_tab, qui))
        else listOf(first) + stack.drop(1).map { it.second.substringAfterLast('/').ifEmpty { it.second } }
    val boardHue = Crumbs.tabs(crumbs, strip, labels, R.drawable.ic_cloud, boardColor()) { i -> if (!ovunque) popTo(i + 1) }
    board.setBackgroundColor(boardHue)
    fnStrip.setBackgroundColor(boardHue)
    folderStrip.setBackgroundColor(boardHue)
    this.boardHue = boardHue
    Sections.onHue(act, boardHue).let { ink -> counter.setTextColor(ink); why.setTextColor(ink) }
    paintFns(boardHue)
    renderFolderStrip() // entrando in un'altra cartella, la striscia di quella (o nessuna)
}

/** I bottoni delle funzioni sul foglio: lo stesso velo dei bottoni di ordine e vista. */
internal fun CloudPane.paintFns(boardHue: Int) {
    val ink = Sections.onHue(act, boardHue)
    // il velo è trasparente: un Chip lo stende sopra il SUO fondo (colorSurface, scuro di notte), non sopra il foglio.
    // Di notte usciva #34322E con l'inchiostro scuro sopra, 1,1:1 → il velo si fonde qui col foglio, pieno
    val veil = ContextCompat.getColor(act, R.color.soft_button)
    val veilDown = ContextCompat.getColor(act, R.color.soft_button_pressed)
    val opaque = boardHue or 0xFF000000.toInt()
    val bg = android.content.res.ColorStateList(
        arrayOf(intArrayOf(android.R.attr.state_pressed), intArrayOf()),
        intArrayOf(androidx.core.graphics.ColorUtils.compositeColors(veilDown, opaque), androidx.core.graphics.ColorUtils.compositeColors(veil, opaque)),
    )
    for (k in 0 until fns.childCount) (fns.getChildAt(k) as? com.google.android.material.button.MaterialButton)?.apply {
        backgroundTintList = bg
        strokeWidth = act.dp(1)
        strokeColor = ContextCompat.getColorStateList(act, R.color.soft_button_edge)
        iconTint = android.content.res.ColorStateList.valueOf(ink)
    }
    // i gesti della cartella (DOWNLOAD, FIX DATES) pieni d'inchiostro, non più velature fantasma;
    // le viste (RANDOM, ON THIS DAY…) restano chip velati: lì si naviga, qui si agisce
    val gestoBg = ContextCompat.getColor(act, R.color.ink)
    val gestoInk = Sections.onHue(act, gestoBg)
    for (k in 0 until folderBtns.childCount) (folderBtns.getChildAt(k) as? com.google.android.material.chip.Chip)?.apply {
        chipBackgroundColor = android.content.res.ColorStateList.valueOf(gestoBg)
        chipStrokeWidth = 0f
        setTextColor(gestoInk); chipIconTint = android.content.res.ColorStateList.valueOf(gestoInk)
    }
}

internal fun CloudPane.newFolder() {
    val drive = Clouds.drive(act) ?: return
    val input = EditText(act).apply { setSingleLine(); hint = act.getString(R.string.new_folder_name) }
    val box = FrameLayout(act).apply { setPadding(act.dp(22), act.dp(8), act.dp(22), 0); addView(input) }
    MaterialAlertDialogBuilder(act).setTitle(R.string.new_folder).setView(box)
        .setNegativeButton(R.string.cancel, null)
        .setPositiveButton(R.string.ok) { _, _ ->
            val name = input.text.toString().trim().replace('/', '-')
            if (name.isEmpty() || name.startsWith('.')) return@setPositiveButton
            val path = (currentPath.trim('/') + "/" + name).trim('/')
            io.lavora {
                val err = try { drive.resolveDir(path, create = true); null } catch (e: Exception) { act.getString(R.string.folder_not_created) + ": " + Parole.vista(e) }
                act.runOnUiThread { if (err != null) Toast.makeText(act, err, Toast.LENGTH_LONG).show(); cache.remove(stack.last().first); load() }
            }
        }.show()
}
