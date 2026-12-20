package com.the151universe.storage.pc

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.first

// La colonna a sinistra dei posti del PC (dal Pannello, #cc13 tappa 3: solo spostato).

/** La colonna a sinistra del computer: i posti speciali del Cloud sempre a un clic (sul telefono stanno in cima alla radice). */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Lato(ref: String, stelle: Int, giro: Int, funzioni: List<Pair<String, String>>, passo: String?, posti: List<Pair<String, String>> = emptyList(),
         cestino: Boolean = true, tutte: String = "ALL FOLDERS", vai: (String) -> Unit) {
    // lo stesso lato (220) in ogni posto: prima 210 qui e 230 in Media/Docs, il foglio saltava di 20 px
    Column(Modifier.width(LATO).fillMaxHeight().padding(start = Spazi.medio, top = Spazi.largo, end = Spazi.stretto), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        VoceLato(ref == Speciali.FAVS, "FAVOURITES", "ic_star", if (stelle > 0 && giro >= 0) numero(stelle) else null) { vai(Speciali.FAVS) }
        if (cestino) VoceLato(ref == Speciali.TRASH, "TRASH", "ic_delete", null) { vai(Speciali.TRASH) }
        Spacer(Modifier.height(Spazi.medio))
        VoceLato(!ref.startsWith("v:") && posti.none { it.first == ref }, tutte, "ic_folder", null) { vai("") }
        for ((p, nome) in posti) VoceLato(ref == p, nome, "ic_folder", null) { vai(p) }
        if (funzioni.isNotEmpty()) Spacer(Modifier.height(Spazi.medio))
        for ((r, nome) in funzioni) VoceLato(ref == r, nome, Speciali.icona(r), null) { vai(r) }
        // la prima volta la lista di tutto il cloud si fa adesso: si dice a che punto è
        if (passo != null) Text(passo, fontFamily = Caratteri.mono, fontSize = Testo.meta, color = Tinte.inkMuted, modifier = Modifier.padding(start = Spazi.medio, top = Spazi.medio))
    }
}

/** il lato di ogni posto (Cloud, This PC, Media, Docs), uno solo. */
val LATO = 220.dp

/**
 * Una voce del lato. [tinta]: al posto dell'icona il quadratino di 12 della sua tinta (le categorie di Docs, audit §8);
 * [nomeVero]: un nome scritto da qualcuno (un album) resta com'è, in Archivo SemiBold, non in maiuscolo (audit §12).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun VoceLato(su: Boolean, nome: String, icona: String, nota: String?, tinta: Color? = null, nomeVero: Boolean = false, tocca: () -> Unit) {
    val h = remember { MutableInteractionSource() }; val sopra by h.collectIsHoveredAsState()
    val fondo by animateColorAsState(if (su) LocalTono.current.velo else if (sopra) Tinte.softButton else Color.Transparent, Moto.corto())
    Row(Modifier.fillMaxWidth().clip(Forme.foglio).background(fondo)
        .hoverable(h).premi(onClick = tocca).padding(horizontal = Spazi.medio, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) {
            if (tinta != null) Box(Modifier.size(12.dp).clip(Forme.taglio).background(tinta).then(if (su) Modifier.border(1.dp, Tinte.onHueDark, Forme.taglio) else Modifier))
            else Icon(Icone[icona], null, tint = if (su) Tinte.onHueDark else Tinte.ink, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(Spazi.medio))
        if (nomeVero) Text(nome, fontFamily = Caratteri.archivo, fontWeight = FontWeight.SemiBold, fontSize = Testo.label, color = if (su) Tinte.onHueDark else Tinte.ink, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        else Text(nome, fontFamily = Caratteri.condensed, fontWeight = FontWeight.Bold, fontSize = Testo.body, letterSpacing = Testo.passo, color = if (su) Tinte.onHueDark else Tinte.ink, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (nota != null) Text(nota, fontFamily = Caratteri.mono, fontSize = Testo.meta, color = if (su) Tinte.onHueDark else Tinte.inkMuted)
    }
}
