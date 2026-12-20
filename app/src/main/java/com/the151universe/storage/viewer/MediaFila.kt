package com.the151universe.storage

import com.the151universe.storage.MediaActivity.Companion.SETTLE_MS

// MediaActivity, la fila delle foto: Random che continua a mucchi, la foto tolta dalla fila, la data di ogni foto e le simili in fila.

/** Le foto del mucchio [j] ancora vive (e non giudicate in Sort mode), che la fila non ha già. Fuori dal filo dello schermo. */
internal fun MediaActivity.fotoDel(j: Int, drive: CloudDrive): List<MediaItem> {
    val gia = items.mapNotNull { it.cloud?.path?.trim('/') }.toHashSet()
    return MucchiRandom.mucchio(j).mapNotNull { Index.vivo(it) }.distinct()
        .map { MediaItem.ofCloud(Index.entry(this, drive, it), this) }
        .filter { it.cloud?.path?.trim('/') !in gia && (!ModoSmista.acceso || !Giudice.giudicata(this, it)) }
}

/** Il mucchio dopo l'ultimo della fila (già pescato, o 20 nuove), in fondo; poi [poi]. */
internal fun MediaActivity.caricaDopo(poi: (() -> Unit)? = null) {
    if (caricando) { poi?.let { p -> tick.postDelayed({ if (!isDestroyed) caricaDopo(p) }, 200) }; return }
    val drive = Clouds.drive(this) ?: return run { poi?.invoke() }
    val ultimo = items.lastOrNull()?.let { mucchioDi[it] } ?: return run { poi?.invoke() }
    caricando = true
    io.lavora {
        val nuove = try {
            var j = MucchiRandom.dopo(ultimo) { p -> Index.vivo(p) != null }
            var l = if (j >= 0) fotoDel(j, drive) else emptyList()
            if (l.isEmpty()) { j = MucchiRandom.nuovo(if (ModoSmista.acceso) { x -> !Giudice.giudicata(this, Index.entry(this, drive, x.path)) } else null); l = if (j >= 0) fotoDel(j, drive) else emptyList() }
            j to l
        } catch (_: Exception) { -1 to emptyList() }
        runOnUiThread {
            caricando = false
            if (isDestroyed) return@runOnUiThread
            val (j, l) = nuove
            if (l.isNotEmpty()) {
                val at = items.size
                items.addAll(l); l.forEach { mucchioDi[it] = j }
                pager.adapter?.notifyItemRangeInserted(at, l.size)
                updateTitle()
            } else if (poi == null) Ask.toast(this, getString(R.string.judge_last))
            poi?.invoke()
        }
    }
}

/** Dalla prima della fila: il mucchio prima in testa, e si resta sulla stessa foto (← porta all'ultima di quello). */
internal fun MediaActivity.caricaPrima() {
    if (caricando) return
    val drive = Clouds.drive(this) ?: return
    val primo = items.firstOrNull()?.let { mucchioDi[it] } ?: return
    caricando = true
    io.lavora {
        val (j, l) = try { MucchiRandom.prima(primo) { p -> Index.vivo(p) != null }.let { j -> j to (if (j >= 0) fotoDel(j, drive) else emptyList()) } } catch (_: Exception) { -1 to emptyList() }
        runOnUiThread {
            caricando = false
            if (isDestroyed || l.isEmpty()) return@runOnUiThread
            val ora = pager.currentItem
            togliendo = true
            try {
                items.addAll(0, l); l.forEach { mucchioDi[it] = j }
                pager.adapter?.notifyItemRangeInserted(0, l.size)
                pager.setCurrentItem(ora + l.size, false)
            } finally { togliendo = false }
            lastPos = pager.currentItem
            updateTitle()
        }
    }
}

internal fun MediaActivity.removeCurrent(m: MediaItem) {
    if (isDestroyed) return
    val i = items.indexOf(m).takeIf { it >= 0 } ?: return
    stopVideo()
    if (items.size == 1) {
        // l'ultima di Random giudicata: prima il mucchio dopo, poi via lei (il visore resta aperto)
        if (random && !finendo) { finendo = true; caricaDopo { finendo = false; if (!isDestroyed) { if (items.size > 1) removeCurrent(m) else { items.remove(m); finish() } } }; return }
        items.removeAt(i); finish(); return
    }
    togliendo = true
    try {
        // l'ultimo passo era indietro → si mostra quella prima; avanti (o nessuno) → quella dopo, come prima
        val indietro = lastDir < 0 && i > 0 && pager.currentItem == i
        if (indietro) pager.setCurrentItem(i - 1, false)
        items.removeAt(i)
        pager.adapter?.notifyItemRemoved(i)
    } finally { togliendo = false }
    // l'ultima della fila tolta: il pager scende da solo a quella prima, e non vale come «indietro»
    lastPos = pager.currentItem.coerceAtMost(items.size - 1)
    updateTitle()
    // la dopo che scivola al posto della giudicata non è una pagina nuova (niente onPageSelected):
    // se è un video parte da sé, dall'inizio, come arrivandoci col dito
    tick.removeCallbacks(autoPlay); tick.postDelayed(autoPlay, SETTLE_MS)
}

internal fun MediaActivity.elettaDi(m: MediaItem): LeggeData.Eletta? = try {
    m.cloud?.let { CloudList.eletta(this, realEntry(it)) } ?: m.path?.let { LeggeData.di(java.io.File(it), altroDentro = m.taken) }
} catch (_: Exception) { null }

/** #so05 «Fix date» ([SistemaData], lo stesso del Sorter del telefono). */
internal fun MediaActivity.fixDate() {
    val m = current ?: return
    SistemaData.mostra(this, m.name, m.cloud?.let { realEntry(it) }, m.path?.let { java.io.File(it) }, m.taken, m.time) {
        elette.remove(m.uri.toString()); if (!isDestroyed) updateTitle()
    }
}

/** Questa foto fra le sue simili: (k, n) nell'ordine della fila; null = è sola. */
internal fun MediaActivity.sosia(m: MediaItem): Pair<Int, Int>? {
    val p = m.cloud?.path?.trim('/') ?: return null
    val g = gruppi[p]?.toSet()?.takeIf { it.size > 1 } ?: return null
    val pos = items.indices.filter { items[it].cloud?.path?.trim('/') in g }
    val k = pos.indexOf(items.indexOf(m)) + 1
    return if (k > 0 && pos.size > 1) k to pos.size else null
}

/**
 * le uguali e le simili della foto a schermo vengono subito dopo di lei, a tutto schermo, e si
 * passa dall'una all'altra col dito o con ← →: A/S/D (e Delete) valgono sempre per quella a schermo. Quelle che la
 * vista non ha (Random, un'altra cartella) entrano in fila come ospiti; quelle già più avanti si spostano qui.
 */
internal fun MediaActivity.vicini(m: MediaItem) {
    val c = m.cloud ?: return
    val drive = Clouds.drive(this) ?: return
    val e0 = realEntry(c)
    if (gruppi.containsKey(e0.path.trim('/'))) return
    try {
        vic.lavora {
            val (g, ospiti) = try {
                if (!Index.available) Index.load(this, drive)
                val g = Index.vicini(e0.path).map { it.trim('/') }
                g to (if (g.size > 1) g.filter { p -> p != e0.path.trim('/') && items.none { it.cloud?.path?.trim('/') == p } }
                    .mapNotNull { p -> Index.entryFull(this, drive, p)?.let { p to it } }.toMap() else emptyMap())
            } catch (_: Exception) { emptyList<String>() to emptyMap() }
            runOnUiThread { if (!isDestroyed) mettiInFila(m, e0.path.trim('/'), g, ospiti) }
        }
    } catch (_: Exception) {}
}

internal fun MediaActivity.mettiInFila(m: MediaItem, qui: String, g: List<String>, ospiti: Map<String, CloudEntry>) {
    gruppi[qui] = g
    for (p in g) gruppi[p] = g
    if (g.size < 2) return
    // la fila intera è già stata fatta da chi ha aperto il visore: qui solo il nome del gruppo («LOOK-ALIKE k of n»)
    if (filaPronta) { if (current === m || current?.cloud?.path?.trim('/') in g) updateTitle(); return }
    var at = items.indexOf(m).takeIf { it >= 0 } ?: return
    val a = pager.adapter ?: return
    for (p in g) {
        if (p == qui) continue
        val i = items.indexOfFirst { it.cloud?.path?.trim('/') == p }
        when {
            i == at + 1 -> at++
            i > at + 1 -> { items.add(at + 1, items.removeAt(i)); a.notifyItemMoved(i, at + 1); at++ }
            // in Sort mode una simile già giudicata non entra
            i < 0 -> ospiti[p]?.takeIf { e -> !(ModoSmista.acceso && Giudice.giudicata(this, e)) }?.let { e -> items.add(at + 1, MediaItem.ofCloud(e, this)); a.notifyItemInserted(at + 1); at++ }
            // già prima di questa: vista, resta dov'è
        }
    }
    if (current === m || current?.cloud?.path?.trim('/') in g) updateTitle()
}
