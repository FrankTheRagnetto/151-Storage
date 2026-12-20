package com.the151universe.storage.pc

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.the151universe.storage.CloudDrive
import com.the151universe.storage.CloudEntry
import kotlinx.coroutines.flow.first

// Le strisce in cima a una cartella e alle viste del Cloud (dal Pannello, #cc13 tappa 3: solo spostato).

/**
 * #fd06 la striscia in cima a una cartella del cloud («here I have 16 files to confirm… I would like a counter»;
 * «put Download and Remove download at the top»): «16 to judge · 6 dates to confirm», sotto il perché a parole, e i gesti
 * della cartella intera. [dc] null = ancora da contare (o niente foto né video): solo i bottoni.
 */
@Composable
fun StrisciaCartella(dc: com.the151universe.storage.Giudizio.DateCartella<CloudEntry>?, coperta: String?, percorso: String,
                     fixDate: () -> Unit, scarica: () -> Unit, togli: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = ALTEZZA_STRISCIA).background(Tinte.raised).padding(horizontal = Spazi.largo, vertical = Spazi.piccolo), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            if (dc != null && dc.media > 0) {
                Text(dc.contatore(), fontFamily = Caratteri.condensed, fontWeight = FontWeight.Bold, fontSize = Testo.title, color = Tinte.ink, maxLines = 1)
                // il perché è una frase: Garamond («Garamond explains»)
                dc.parole()?.let { Text(it, style = Testo.prosaPiccola, color = Tinte.inkMuted, maxLines = 4, overflow = TextOverflow.Ellipsis) }
            } else if (coperta != null) Text("On this PC", fontFamily = Caratteri.condensed, fontWeight = FontWeight.Bold, fontSize = Testo.body, color = Tinte.inkMuted)
        }
        if (dc != null && dc.daConfermare > 0) { Spacer(Modifier.width(Spazi.medio)); Bottone("FIX DATES", "ic_today") { fixDate() } }
        Spacer(Modifier.width(Spazi.piccolo))
        if (coperta == null) Bottone("DOWNLOAD", "ic_download") { scarica() } else Bottone("REMOVE DOWNLOAD", "ic_delete") { togli() }
    }
}

/** La striscia alta quanto un bottone e il suo margine: la stessa in ogni vista del Cloud. */
private val ALTEZZA_STRISCIA = 56.dp

/**
 * #sg06 (audit §7) la striscia delle viste del Cloud che non sono una cartella (radice, Random, i giorni, Duplicates…):
 * c'è sempre, alta come quella delle cartelle, così la griglia non salta entrando e uscendo; dice in una riga cosa si guarda.
 */
@Composable
fun StrisciaVista(riga: String?, frase: Boolean = false) {
    Row(Modifier.fillMaxWidth().heightIn(min = ALTEZZA_STRISCIA).background(Tinte.raised).padding(horizontal = Spazi.largo, vertical = Spazi.piccolo), verticalAlignment = Alignment.CenterVertically) {
        // #cl12 «Garamond explains» (Tema.kt): la frase che apre Trash, Duplicates, Similar… è l'app che spiega → Garamond,
        // come sul telefono; un conto («2/7 folders judged») resta in Condensed
        if (riga != null) {
            if (frase) Text(riga, style = Testo.prosa, color = Tinte.ink, maxLines = 3, overflow = TextOverflow.Ellipsis)
            else Text(riga, fontFamily = Caratteri.condensed, fontWeight = FontWeight.Bold, fontSize = Testo.title, color = Tinte.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** La riga della [StrisciaVista]: in radice «2/7 folders judged» (dai conti già fatti, nessuna lettura del cloud). */
fun rigaVista(drive: CloudDrive, ref: String, voci: List<CloudEntry>?): String? = when (ref) {
    Speciali.FAVS -> "Favourites from every device"
    Speciali.ALL -> "Every photo and video, month by month"
    Speciali.TRASH -> "Kept for 30 days, then deleted"
    Speciali.RANDOM -> com.the151universe.storage.Index.rigaRandom + " · past the last one, ${MazzoRandom.QUANTE} new ones"
    Speciali.RANDOMDAY -> "One day at random, every year"
    Speciali.TODAY -> "This day, every year"
    // la nota del telefono, in Garamond (l'app che spiega), con la data della lista
    Speciali.DUPS -> "List from ${com.the151universe.storage.Scritte.giorno(com.the151universe.storage.Index.dupsBuiltAt)}. «Same file»: byte-identical copies, the oldest first. " +
        "Select what you don't need and delete it: it goes to the cloud trash. A folder where copies are normal: right-click it, Hide from Duplicates."
    Speciali.SIMILAR -> "Shots of the same day that look almost the same, the best (biggest) first. Select what you don't need and delete it: it goes to the cloud trash."
    Speciali.CERCA -> "Found everywhere in the cloud"
    // in radice quanto del cloud è usato; «judged» conta solo le cartelle dove si giudica (nessuna = niente)
    else -> listOfNotNull(SpazioPc.uso(drive).takeIf { ref == drive.rootRef }, voci?.filter { it.isDir && !it.name.startsWith(".") && Giudice.siGiudica(it.path) }?.takeIf { it.isNotEmpty() }?.let { d ->
        val fatte = d.count { e -> try { Giudice.subito(drive, e)?.let { it.media > 0 && it.giudicate >= it.media } == true } catch (_: Exception) { false } }
        "${numero(fatte)}/${numero(d.size)} " + (if (d.size == 1) "folder" else "folders") + " judged"
    }).joinToString(" · ").ifEmpty { null }
}
