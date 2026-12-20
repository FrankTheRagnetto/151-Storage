package com.the151universe.storage.pc

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

/**
 * La finestra di una cartella che scende dal cloud («Keep on this PC»; era anche del Sorter, tolto #sm06): la barra coi
 * byte arrivati, STOP; [lavoro] torna "" = riuscito ([fatto]), se no il motivo resta scritto e il bottone diventa CLOSE.
 */
@Composable
fun BarraScarico(titolo: String, testo: String, lavoro: ((Long, Long) -> Unit, () -> Boolean) -> String, chiudi: () -> Unit, fatto: () -> Unit) {
    var arrivati by remember { mutableStateOf(0L to 0L) }
    var errore by remember { mutableStateOf<String?>(null) }
    val stop = remember { AtomicBoolean(false) }
    LaunchedEffect(Unit) {
        val e = withContext(Dispatchers.IO) { try { lavoro({ a, t -> arrivati = a to t }, { stop.get() }) } catch (x: Exception) { Sbagli.riga("It stopped", x) } }
        if (e.isEmpty()) fatto() else errore = e
    }
    CopriVideo()   // il dialogo sopra il video (la tela di mpv è una finestra a parte)
    // il dialogo dell'app, la barra d'inchiostro su `seam` (prima vermiglia), la frase in Garamond
    Dialogo({}, titolo, conferma = { BottoneDialogo(if (errore != null) "Close" else "Stop", if (errore != null) Peso.Primario else Peso.Testo) { if (errore != null) chiudi() else stop.set(true) } }) {
        Column(Modifier.width(520.dp), verticalArrangement = Arrangement.spacedBy(Spazi.medio)) {
            Spiega(testo)
            val (a, t) = arrivati
            if (t > 0) LinearProgressIndicator({ (a.toFloat() / t).coerceIn(0f, 1f) }, Modifier.fillMaxWidth(), color = Tinte.ink, trackColor = Tinte.seam)
            else if (errore == null) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Tinte.ink, trackColor = Tinte.seam)
            if (t > 0) Text("${misura(a)} of ${misura(t)}", color = Tinte.inkMuted, fontFamily = Caratteri.mono, fontSize = Testo.meta)
            errore?.let { Spiega(it, colore = Tinte.vermilion) }
        }
    }
}
