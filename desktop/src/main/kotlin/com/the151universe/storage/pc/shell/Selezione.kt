package com.the151universe.storage.pc

import androidx.compose.foundation.ContextMenuItem
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.key.*
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

// La selezione col mouse: clic/Ctrl/Maiusc, il riquadro trascinato, la barra della selezione (dal Pannello, #cc13 tappa 3: solo spostato).

/** La selezione al clic, come in ogni programma del computer: clic = solo questa, Ctrl = aggiungi/togli, Maiusc = intervallo. */
fun scegli(ordine: List<String>, scelti: Set<String>, ancora: String?, ref: String, ctrl: Boolean, shift: Boolean): Set<String> = when {
    shift && ancora != null && ancora in ordine && ref in ordine -> {
        val a = ordine.indexOf(ancora); val b = ordine.indexOf(ref)
        (if (ctrl) scelti else emptySet()) + ordine.subList(minOf(a, b), maxOf(a, b) + 1)
    }
    ctrl -> if (ref in scelti) scelti - ref else scelti + ref
    else -> setOf(ref)
}

/** Dove sta ogni voce sullo schermo e il riquadro che si sta trascinando: per scegliere col mouse ciò che il riquadro tocca. */
class Banda {
    val posti = HashMap<String, androidx.compose.ui.geometry.Rect>()
    var origine = androidx.compose.ui.geometry.Offset.Zero
    var rett by mutableStateOf<androidx.compose.ui.geometry.Rect?>(null)
    var scegli: (Set<String>) -> Unit = {}
}

/** La posizione di una voce per la [Banda]; tolta quando la voce esce dallo schermo (una voce lontana non si sceglie da sola). */
@Composable
fun Modifier.segnaPosto(b: Banda?, ref: String): Modifier {
    if (b == null) return this
    DisposableEffect(b, ref) { onDispose { b.posti.remove(ref) } }
    return onGloballyPositioned { b.posti[ref] = it.boundsInRoot() }
}

/**
 * La barra della selezione, come sul telefono (MainActivity.renderSelBar): ✕, «N SELECTED», Select all; poi le azioni
 * principali (Download o Upload, Delete o Restore) e «More» con tutte le altre del menu della voce.
 */
@Composable
fun BarraScelta(n: Int, voci: List<ContextMenuItem>, chiudi: () -> Unit, tutti: () -> Unit) {
    fun principale(l: String) = l.startsWith("Share") || l.endsWith("trash") || l.startsWith("Upload") || l.startsWith("Restore") || (l.startsWith("Download") && !l.endsWith("…"))
    val prime = voci.filter { principale(it.label) }
    val altre = voci - prime.toSet()
    // un foglio sopra la griglia (raised, bordo seam, raggio 6), non più una fascia che la schiaccia
    Row(Modifier.fillMaxWidth().clip(Forme.foglio).background(Tinte.raised).border(1.dp, Tinte.seam, Forme.foglio).padding(horizontal = Spazi.medio, vertical = Spazi.piccolo),
        verticalAlignment = Alignment.CenterVertically) {
        Bottone("", "ic_close", aiuto = "Clear the selection (Esc)") { chiudi() }
        Text("${numero(n)} SELECTED", fontFamily = Caratteri.condensed, fontWeight = FontWeight.Bold, fontSize = Testo.title, letterSpacing = Testo.passo, color = Tinte.ink, modifier = Modifier.padding(horizontal = Spazi.medio))
        Bottone("SELECT ALL", "ic_select_all") { tutti() }
        Spacer(Modifier.weight(1f))
        for (v in prime) {
            val (testo, icona) = when {
                v.label.startsWith("Share") -> "SHARE" to "ic_share"
                v.label.endsWith("trash") -> "DELETE" to "ic_delete"
                v.label.startsWith("Upload") -> "UPLOAD" to "ic_upload"
                v.label.startsWith("Restore") -> "RESTORE" to "ic_upload"
                else -> "DOWNLOAD" to "ic_download"
            }
            Bottone(testo, icona) { v.onClick() }; Spacer(Modifier.width(Spazi.piccolo))
        }
        if (altre.isNotEmpty()) Box {
            var aperto by remember { mutableStateOf(false) }
            Bottone("MORE", "ic_more") { aperto = true }
            DropdownMenu(aperto, { aperto = false }, containerColor = Tinte.raised, shape = Forme.taglio) {
                for (v in altre) DropdownMenuItem(text = { Text(v.label, color = Tinte.ink, fontFamily = Caratteri.archivo, fontSize = Testo.label) }, onClick = { aperto = false; v.onClick() }, modifier = Modifier.mano())
            }
        }
    }
}
