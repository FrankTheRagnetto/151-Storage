package com.the151universe.storage.pc

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Settings › Sections del telefono (SettingsActivity, «hiddenPlaces»): i posti in alto si mostrano o si nascondono.
 * Sul PC sono Media, Docs, This PC e Cloud (SORT resta sempre); almeno uno resta acceso. Salvati in
 * `sezioni.json` nella config dell'app; [nascosti] è uno stato: le linguette cambiano subito, senza riavvio.
 */
object Sezioni {
    /** I posti che si possono nascondere, nell'ordine delle linguette. */
    val scelte = listOf(Posto.Media, Posto.Docs, Posto.Pc, Posto.Cloud)
    private val file get() = File(Casa.config, "sezioni.json")

    var nascosti by mutableStateOf(leggi())
        private set

    private fun leggi(): Set<Posto> = try {
        JSONObject(file.readText()).getJSONArray("nascosti").let { a -> (0 until a.length()).mapNotNull { i -> scelte.firstOrNull { it.name == a.getString(i) } }.toSet() }
    } catch (_: Exception) { emptySet() }

    /** Rilegge dal disco (le prove, o un'altra finestra). */
    fun rileggi() { nascosti = leggi() }

    /** Mostra o nasconde [p]; l'ultimo acceso non si spegne (come `lockLastPlace` del telefono). */
    fun metti(p: Posto, visibile: Boolean) {
        if (p !in scelte) return
        val nuovi = if (visibile) nascosti - p else nascosti + p
        if (scelte.all { it in nuovi }) return
        nascosti = nuovi
        try { Casa.scriviAtomico(file, JSONObject().put("nascosti", JSONArray(nuovi.map { it.name })).toString()) } catch (_: Exception) {}
    }

    /** Il posto da mostrare quando quello aperto è stato nascosto: il primo ancora acceso. */
    fun primo(): Posto = scelte.first { it !in nascosti }

    /** Le parole del telefono (`place_*`), «This PC» al posto di «Phone». */
    fun nome(p: Posto) = when (p) { Posto.Media -> "Media"; Posto.Docs -> "Docs"; Posto.Pc -> "This PC"; Posto.Cloud -> "Cloud" }
}

/** Il gruppo «Sections» delle impostazioni: una riga per posto, col bollino della sua tinta e la spunta. */
@Composable
fun SezioniImpostazioni() {
    val via = Sezioni.nascosti
    Etichetta("SECTIONS", Modifier.padding(top = Spazi.piccolo))
    for (p in Sezioni.scelte) {
        val acceso = p !in via
        // l'ultimo acceso resta acceso: la spunta non si toglie
        val bloccato = acceso && Sezioni.scelte.count { it !in via } == 1
        // la casella è inchiostro (primary del tema, audit §2), la riga ha la mano
        Row(Modifier.fillMaxWidth().clip(Forme.foglio).premi(enabled = !bloccato) { Sezioni.metti(p, !acceso) }.padding(end = Spazi.piccolo),
            verticalAlignment = Alignment.CenterVertically) {
            Checkbox(acceso, { Sezioni.metti(p, it) }, enabled = !bloccato)
            Box(Modifier.size(12.dp).clip(Forme.taglio).background(p.tinta))
            Spacer(Modifier.width(Spazi.medio))
            Text(Sezioni.nome(p), color = if (bloccato) Tinte.inkMuted else Tinte.ink, fontFamily = Caratteri.archivo, fontSize = Testo.body)
        }
    }
}
