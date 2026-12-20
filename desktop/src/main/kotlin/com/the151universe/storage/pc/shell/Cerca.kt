package com.the151universe.storage.pc

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.*
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import com.the151universe.storage.CloudEntry

// La casella di ricerca e i risultati raccolti per cartella (dal Pannello, #cc13 tappa 3: solo spostato).

@Composable
fun Cerca(testo: String, fuoco: (Boolean) -> Unit = {}, dove: String = "Search this folder", cambia: (String) -> Unit) {
    // il campo di ricerca alto quanto i bottoni (40), taglio 4 come in DESIGN.md
    // un clic OVUNQUE sul campo (icona, margini, suggerimento) ci mette il cursore; col fuoco il bordo d'inchiostro
    // dice che si scrive lì (prima solo la riga del testo prendeva il clic e niente mostrava il fuoco)
    val richiesta = remember { androidx.compose.ui.focus.FocusRequester() }
    var dentro by remember { mutableStateOf(false) }
    Row(Modifier.width(220.dp).height(40.dp).clip(Forme.taglio).background(Tinte.softButton)
        .border(1.dp, if (dentro) Tinte.ink else Color.Transparent, Forme.taglio)
        .premi(onClick = { try { richiesta.requestFocus() } catch (_: Exception) {} }).semantics { contentDescription = "search field" }
        .padding(horizontal = Spazi.medio), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icone["ic_search"], null, tint = Tinte.ink, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(Spazi.piccolo))
        Box(Modifier.weight(1f)) {
            if (testo.isEmpty()) Text(dove, fontFamily = Caratteri.archivo, fontSize = Testo.label, color = Tinte.inkMuted, maxLines = 1)
            BasicTextField(testo, cambia, singleLine = true, textStyle = TextStyle(fontFamily = Caratteri.archivo, fontSize = Testo.label, color = Tinte.ink),
                cursorBrush = SolidColor(Tinte.ink), modifier = Modifier.fillMaxWidth().focusRequester(richiesta).scrive().onFocusChanged { dentro = it.isFocused; fuoco(it.isFocused) })
        }
    }
}

/**
 * #cl12 i risultati della ricerca di tutto il cloud raccolti sotto la LORO cartella («clear… to know where it
 * actually is»): un titolo per cartella («Camera › 2019 › 05 2019», «3 items»), nell'ordine in cui la ricerca li trova.
 */
fun trovatiPerCartella(l: List<CloudEntry>): List<CloudEntry> {
    val pre = com.the151universe.storage.Index.prefix.trim('/')
    val gruppi = LinkedHashMap<String, MutableList<CloudEntry>>()
    for (e in l) gruppi.getOrPut(e.path.trim('/').removePrefix(pre).trim('/').substringBeforeLast('/', "")) { ArrayList() } += e
    var i = 0
    return gruppi.flatMap { (d, v) -> listOf(Speciali.titolo(30_000 + i++, if (d.isEmpty()) "Cloud" else d.replace("/", " › "),
        numero(v.size) + if (v.size == 1) " item" else " items")) + v }
}
