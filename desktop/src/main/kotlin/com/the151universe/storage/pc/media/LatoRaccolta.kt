package com.the151universe.storage.pc

import androidx.compose.foundation.ContextMenuArea
import androidx.compose.foundation.ContextMenuItem
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.the151universe.storage.CloudEntry
import kotlinx.coroutines.flow.first

// La colonna di Media e Docs del PC, con gli album trascinabili (dal Pannello, #cc13 tappa 3: solo spostato).

/** La colonna di Media e Docs: Tutti, gli album (cartelle o tipi) coi numeri, i nascosti in fondo, aggiungi una cartella. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LatoRaccolta(r: Raccolta, tutto: List<Pair<CloudEntry, Long>>, scelto: String, scegli: (String) -> Unit, cambiato: () -> Unit, preferite: Int = 0) {
    val nasc = Sorgenti.nascosti(r.kind)
    // gli album come li mostra la colonna: nell'ordine trascinato dall'utente su questo PC, i nuovi dopo (i più pieni prima).
    // I conti (un giro su tutti i file) solo quando la lista cambia; l'ordine si rilegge sempre
    val conti = remember(tutto) { PerLista.di(tutto, "album " + r.kind) { r.album(tutto) } }.let { c ->
        // in Docs l'ordine di DESIGN.md (PDF, Word, Excel, PowerPoint, Audio, Text, Archives, Other) finché
        // l'utente non trascina il suo
        if (r.media) c else c.sortedBy { (a, _) -> ORDINE_DOCS.indexOf(a).let { if (it < 0) ORDINE_DOCS.size else it } }
    }
    val album = Sorgenti.inOrdine(conti, Sorgenti.ordine(r.kind)) { it.first }
    val conta = album.toMap()
    val trascina = remember(r.kind) { TrascinaAlbum { Sorgenti.salvaOrdine(r.kind, it) } }
    val visibili = album.map { it.first }.filter { it !in nasc }
    if (trascina.preso == null) trascina.lista = visibili
    Column(Modifier.width(LATO).fillMaxHeight().padding(start = Spazi.medio, top = Spazi.largo, end = Spazi.stretto).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        VoceLato(scelto.isEmpty(), "ALL", if (r.media) "ic_photos" else "ic_documents", numero(conti.sumOf { (a, n) -> if (a in nasc) 0 else n })) { scegli("") }
        // in Docs né RECENT né FAVOURITES, come il telefono
        if (r.media) VoceLato(scelto == Raccolta.PREFERITI, "FAVOURITES", "ic_star", if (preferite > 0) numero(preferite) else null) { scegli(Raccolta.PREFERITI) }
        Spacer(Modifier.height(Spazi.piccolo))
        // tieni premuto e trascina = sposta l'album (TabDrag del telefono); clic destro = nascondi, com'era
        for (a in (if (trascina.preso != null) trascina.lista else visibili)) key(a) {
            Box(Modifier.trascinabile(trascina, a)) {
                ContextMenuArea(items = { listOf(ContextMenuItem("Hide from ${if (r.media) "Media" else "Docs"}") { Sorgenti.nascondi(r.kind, a, true); if (scelto == a) scegli("") else cambiato() }) }) {
                    // l'album col suo nome com'è; in Docs il quadratino della sua tinta come sul telefono
                    VoceLato(scelto == a, r.nomeAlbum(a), "ic_folder", numero(conta[a] ?: 0), tinta = tintaAlbum(r, a), nomeVero = true) { scegli(a) }
                }
            }
        }
        val h = album.filter { it.first in nasc }
        if (h.isNotEmpty()) {
            Etichetta("HIDDEN", Modifier.padding(start = Spazi.medio, top = Spazi.largo, bottom = Spazi.stretto))
            for ((a, n) in h) ContextMenuArea(items = { listOf(ContextMenuItem("Show again") { Sorgenti.nascondi(r.kind, a, false); cambiato() }) }) {
                VoceLato(scelto == a, r.nomeAlbum(a), "ic_folder", numero(n), tinta = tintaAlbum(r, a), nomeVero = true) { scegli(a) }
            }
        }
        Spacer(Modifier.height(Spazi.largo))
        Bottone("ADD A FOLDER…", "ic_folder") {
            val ch = javax.swing.JFileChooser(System.getProperty("user.home")).apply { fileSelectionMode = javax.swing.JFileChooser.DIRECTORIES_ONLY; dialogTitle = "Add a folder to ${if (r.media) "Media" else "Docs"}" }
            if (ch.showOpenDialog(null) == javax.swing.JFileChooser.APPROVE_OPTION) { Sorgenti.aggiungi(ch.selectedFile); cambiato() }
        }
        for (d in Sorgenti.aggiunte()) ContextMenuArea(items = { listOf(ContextMenuItem("Remove this folder") { Sorgenti.togli(d); cambiato() }) }) {
            Text("+ " + d.name, fontFamily = Caratteri.mono, fontSize = Testo.meta, color = Tinte.inkMuted, modifier = Modifier.padding(start = Spazi.medio, top = Spazi.piccolo))
        }
    }
}

/** L'ordine delle categorie di Docs in DESIGN.md. */
private val ORDINE_DOCS = listOf(com.the151universe.storage.Cat.PDF, com.the151universe.storage.Cat.WORD, com.the151universe.storage.Cat.EXCEL,
    com.the151universe.storage.Cat.PPT, com.the151universe.storage.Cat.AUDIO, com.the151universe.storage.Cat.TEXT,
    com.the151universe.storage.Cat.ARCHIVE, com.the151universe.storage.Cat.OTHER).map { it.name }

/** La tinta di un album di Docs (una categoria), null in Media (cartelle). */
private fun tintaAlbum(r: Raccolta, a: String): Color? =
    if (r.media) null else try { Tinte.hue(com.the151universe.storage.Cat.valueOf(a)) } catch (_: Exception) { null }

/**
 * Gli album della colonna di Media e Docs si spostano trascinandoli, come le linguette del telefono (TabDrag.kt, l'utente
 * 10/10 e 30/11): premi e trascina un album → segue il mouse e gli altri gli fanno posto; lasciato → [salva] con l'ordine
 * nuovo (niente se è tornato dov'era). L'ordine è solo di questo PC.
 */
class TrascinaAlbum(private val salva: (List<String>) -> Unit) {
    var lista by mutableStateOf<List<String>>(emptyList())
    var preso by mutableStateOf<String?>(null)
    /** Dove sta ogni album nella finestra; [fermo] = dopo uno scambio, finché le posizioni nuove non sono arrivate. */
    val posti = HashMap<String, androidx.compose.ui.geometry.Rect>()
    private var fermo = false
    private var prima = emptyList<String>()

    fun inizia(a: String) { preso = a; prima = lista; fermo = false }

    /** L'album [a] va dove sta il mouse ([y] nella finestra): dopo ogni altro album il cui centro è più su. */
    fun segui(a: String, y: Float) {
        if (fermo) return   // le posizioni di prima dello scambio mentirebbero
        val altri = lista.filter { it != a }
        var at = 0
        for ((j, o) in altri.withIndex()) { val r = posti[o] ?: continue; if (y > r.center.y) at = j + 1 }
        if (lista.indexOf(a) == at) return
        lista = altri.toMutableList().apply { add(at, a) }
        fermo = true
    }

    fun posto(a: String, r: androidx.compose.ui.geometry.Rect) { if (posti[a] != r) { posti[a] = r; if (a == preso) fermo = false } }

    fun fine() { val ora = lista; preso = null; if (ora != prima) salva(ora) }
}

private fun Modifier.trascinabile(t: TrascinaAlbum, a: String): Modifier = this
    .onGloballyPositioned { t.posto(a, it.boundsInRoot()) }
    .graphicsLayer { alpha = if (t.preso == a) 0.45f else 1f }
    .pointerInput(t, a) {
        detectDragGestures(
            onDragStart = { t.inizia(a) },
            onDrag = { c, _ -> c.consume(); t.posti[a]?.let { r -> t.segui(a, r.top + c.position.y) } },
            onDragEnd = { t.fine() },
            onDragCancel = { t.fine() },
        )
    }
