package com.the151universe.storage.pc

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.TooltipArea
import androidx.compose.foundation.TooltipPlacement
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import com.the151universe.storage.Parole
import java.util.Locale

/**
 * #sg06 i pezzi del vestito d'oro del PC:
 * mano e suggerimenti (§13), il bottone e il dialogo dell'app (§5), il foglietto d'errata (§1), il foglietto dei vuoti e i
 * segnaposti (§6), la cerniera e l'entrata (§3). Le misure stanno in Tema.kt (Tinte, Testo, Forme, Spazi, Moto).
 */

/** La mano su tutto ciò che si clicca (audit §13: prima 0 su 69). */
fun Modifier.mano(attivo: Boolean = true): Modifier = if (attivo) this.pointerHoverIcon(PointerIcon.Hand) else this

/** Il nome di un bottone solo-icona, dopo 500 ms sotto il mouse: fondo `raised`, taglio 4, Archivo 12. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Suggerimento(testo: String?, modifier: Modifier = Modifier, contenuto: @Composable () -> Unit) {
    if (testo == null) { Box(modifier) { contenuto() }; return }
    TooltipArea(
        tooltip = {
            Text(testo, Modifier.clip(Forme.taglio).background(Tinte.raised).border(1.dp, Tinte.seam, Forme.taglio)
                .padding(horizontal = Spazi.piccolo, vertical = Spazi.stretto), fontFamily = Caratteri.archivo, fontSize = Testo.meta, color = Tinte.ink)
        },
        modifier = modifier,
        delayMillis = Moto.SUGGERIMENTO,
        tooltipPlacement = TooltipPlacement.CursorPoint(offset = DpOffset(0.dp, 20.dp)),
    ) { contenuto() }
}

/** Il peso di un bottone di dialogo: il primario è inchiostro pieno, l'irreversibile (solo «Delete forever») vermiglio. */
enum class Peso { Primario, Testo, Irreversibile }

/**
 * Il solo bottone dei dialoghi (audit §5): Archivo Condensed Bold 14, maiuscolo, +0.04em, alto 40. Prima 17 dialoghi
 * col bottone di Material, metà maiuscoli e metà no, il «sì» vermiglio anche quando non distruggeva niente (§2).
 */
@Composable
fun BottoneDialogo(testo: String, peso: Peso = Peso.Testo, attivo: Boolean = true, modifier: Modifier = Modifier, tocca: () -> Unit) {
    val h = remember { MutableInteractionSource() }
    val sopra by h.collectIsHoveredAsState()
    val fondo by animateColorAsState(when {
        peso == Peso.Primario -> if (attivo) Tinte.ink else Tinte.softEdge
        sopra && attivo -> Tinte.softButton
        else -> Color.Transparent
    }, Moto.corto())
    val colore = when { !attivo -> Tinte.inkMuted; peso == Peso.Primario -> Tinte.board; peso == Peso.Irreversibile -> Tinte.vermilion; else -> Tinte.ink }
    Box(modifier.height(40.dp).clip(Forme.taglio).background(fondo).hoverable(h, attivo).premi(enabled = attivo, onClick = tocca)
        .padding(horizontal = if (peso == Peso.Primario) 20.dp else Spazi.medio), contentAlignment = Alignment.Center) {
        Text(testo.uppercase(Locale.ROOT), fontFamily = Caratteri.condensed, fontWeight = FontWeight.Bold, fontSize = Testo.label,
            letterSpacing = Testo.passo, color = colore, maxLines = 1)
    }
}

/**
 * Il dialogo nel vestito dell'app (audit §5): foglio `raised` raggio 6 con bordo 1 `seam` (prima il 28 di Material),
 * titolo Archivo Condensed 22. [conferma] e [annulla] sono [BottoneDialogo].
 */
@Composable
fun Dialogo(chiudi: () -> Unit, titolo: String, conferma: @Composable RowScope.() -> Unit = {}, annulla: (@Composable RowScope.() -> Unit)? = null,
            contenuto: @Composable () -> Unit) {
    // il dialogo ha la sua radice dei tasti: frecce, E e Q anche qui dentro
    AlertDialog(onDismissRequest = chiudi, shape = Forme.foglio, containerColor = Tinte.raised, tonalElevation = 0.dp,
        modifier = Modifier.border(1.dp, Tinte.seam, Forme.foglio).tastiera(),
        title = { Text(titolo, color = Tinte.ink, fontFamily = Caratteri.condensed, fontWeight = FontWeight.Bold, fontSize = Testo.headline) },
        text = contenuto,
        confirmButton = { Row(horizontalArrangement = Arrangement.spacedBy(Spazi.piccolo), verticalAlignment = Alignment.CenterVertically, content = conferma) },
        dismissButton = annulla?.let { a -> { Row(horizontalArrangement = Arrangement.spacedBy(Spazi.piccolo), verticalAlignment = Alignment.CenterVertically, content = a) } })
}

/** Una frase che spiega, in Garamond 17/24 («Garamond explains»). */
@Composable
fun Spiega(testo: String, modifier: Modifier = Modifier, colore: Color = Tinte.ink) {
    Text(testo, modifier, style = Testo.prosa, color = colore)
}

/** Le etichette dei gruppi nei dialoghi e nelle impostazioni («CLOUD ACCOUNT», «WHERE»): Mono 11 come prima, una sola. */
@Composable
fun Etichetta(testo: String, modifier: Modifier = Modifier) {
    Text(testo, modifier, fontFamily = Caratteri.mono, fontSize = Testo.badge, color = Tinte.inkMuted)
}

/**
 * Il foglietto d'errata (audit §1, DESIGN.md «Errata Slip»): carta 420 centrata, fondo vermiglio di notte, bordo 1
 * vermiglio, raggio 6, dentro 24/22/22; il titolo e la spiegazione di [Parole.errore], «TRY AGAIN» e «DETAILS» (il testo
 * tecnico, da copiare). Prima: `java.net.ConnectException: Connection refused` in rosso in alto a sinistra.
 */
@Composable
fun Errata(err: Parole.Errore, riprova: (() -> Unit)?, modifier: Modifier = Modifier) {
    var dettagli by remember(err) { mutableStateOf(false) }
    Column(modifier.widthIn(max = 420.dp).fillMaxWidth().clip(Forme.foglio).background(Tinte.vermilionWash).border(1.dp, Tinte.vermilion, Forme.foglio)
        .padding(start = Spazi.foglio, end = Spazi.foglio, top = Spazi.ampio, bottom = Spazi.foglio)) {
        Text(err.titolo.uppercase(Locale.ROOT), fontFamily = Caratteri.condensed, fontWeight = FontWeight.Bold, fontSize = Testo.headline, color = Tinte.ink)
        Spacer(Modifier.height(Spazi.piccolo))
        Spiega(err.spiega, colore = Tinte.inkSuErrata)
        Spacer(Modifier.height(Spazi.largo))
        Row(horizontalArrangement = Arrangement.spacedBy(Spazi.piccolo), verticalAlignment = Alignment.CenterVertically) {
            // sempre una via d'uscita: anche quando riprovare da solo non basta, il bottone c'è (non primario)
            if (riprova != null) BottoneDialogo("Try again", if (err.riprovabile) Peso.Primario else Peso.Testo) { riprova() }
            BottoneDialogo(if (dettagli) "Hide details" else "Details") { dettagli = !dettagli }
            if (dettagli) BottoneDialogo("Copy") { copiaTesto(err.dettaglio) }
        }
        if (dettagli) SelectionContainer(Modifier.padding(top = Spazi.piccolo)) {
            Text(err.dettaglio, fontFamily = Caratteri.mono, fontSize = Testo.meta, color = Tinte.inkSuErrata)
        }
    }
}

/** Negli appunti del PC, come Ctrl+C. */
fun copiaTesto(t: String) = try {
    java.awt.Toolkit.getDefaultToolkit().systemClipboard.setContents(java.awt.datatransfer.StringSelection(t), null)
} catch (_: Exception) {}

/**
 * Il foglietto dei vuoti (audit §6): centrato, largo al massimo 420; l'icona della vista 40 `inkMuted`, il titolo in
 * Archivo Condensed, la frase in Garamond 16/22, un bottone se c'è qualcosa da fare. Prima una riga grigia 15 sp in alto
 * a sinistra su un foglio di 1680×840.
 */
@Composable
fun Foglietto(icona: String?, titolo: String, frase: String?, bottone: String? = null, tocca: (() -> Unit)? = null) {
    Box(Modifier.fillMaxSize().padding(Spazi.ampio), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 420.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (icona != null) Icon(Icone[icona], null, tint = Tinte.inkMuted, modifier = Modifier.size(40.dp))
            Spacer(Modifier.height(Spazi.piccolo))
            Text(titolo.uppercase(Locale.ROOT), fontFamily = Caratteri.condensed, fontWeight = FontWeight.Bold, fontSize = Testo.headline,
                color = Tinte.ink, textAlign = TextAlign.Center)
            if (frase != null) Text(frase, Modifier.padding(top = Spazi.stretto), style = Testo.prosaPiccola, color = Tinte.inkMuted, textAlign = TextAlign.Center)
            if (bottone != null && tocca != null) { Spacer(Modifier.height(Spazi.largo)); BottoneDialogo(bottone, Peso.Primario) { tocca() } }
        }
    }
}

/** Le tessere ferme in `sunk` mentre la cartella si legge (audit §6): niente animazione infinita, niente «…». */
@Composable
fun Segnaposti(lato: Int) {
    LazyVerticalGrid(GridCells.Adaptive(maxOf(lato, 125).dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(Spazi.medio),
        horizontalArrangement = Arrangement.spacedBy(Spazi.piccolo), verticalArrangement = Arrangement.spacedBy(Spazi.piccolo), userScrollEnabled = false) {
        items(if (lato == 0) 10 else 18, span = { if (lato == 0) androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) else androidx.compose.foundation.lazy.grid.GridItemSpan(1) }) {
            Box(Modifier.fillMaxWidth().then(if (lato == 0) Modifier.height(44.dp) else Modifier.aspectRatio(1f)).clip(Forme.taglio).background(Tinte.sunk))
        }
    }
}

/**
 * La cerniera di DESIGN.md («The Hinge»): cambiando posto il colore fa metà strada subito e il resto in 90 ms, senza curva,
 * come un foglio che gira sugli anelli. Prima un taglio secco.
 */
@Composable
fun cerniera(arrivo: Color): Color {
    var da by remember { mutableStateOf(arrivo) }
    var a by remember { mutableStateOf(arrivo) }
    val f = remember { Animatable(1f) }
    LaunchedEffect(arrivo) {
        if (arrivo == a) return@LaunchedEffect
        da = lerp(da, a, f.value); a = arrivo
        f.snapTo(0.5f); f.animateTo(1f, tween(Moto.CERNIERA, easing = LinearEasing))
    }
    return lerp(da, a, f.value)
}

/**
 * L'entrata di una vista nuova (audit §3): dissolvenza e 24 dp di scivolata nel verso del cammino ([verso] 1 = più dentro,
 * -1 = indietro, 0 = solo dissolvenza), 200 ms decelerate. Si rifà a ogni [chiave] nuova; la vista vecchia esce subito
 * (le liste sono di tutto il pannello: due viste insieme mostrerebbero le voci nuove anche in quella che esce).
 */
@Composable
fun Modifier.entrata(chiave: Any?, verso: Int = 0, durata: Int = Moto.MEDIO, scala: Float = 1f): Modifier {
    val f = remember { Animatable(1f) }
    var prima by remember { mutableStateOf(true) }
    LaunchedEffect(chiave) {
        if (prima) { prima = false; if (scala == 1f) return@LaunchedEffect }
        f.snapTo(0f); f.animateTo(1f, tween(durata, easing = Moto.curva))
    }
    val passo = with(LocalDensity.current) { 24.dp.toPx() }
    return this.graphicsLayer {
        val t = f.value
        alpha = t
        translationX = (1f - t) * passo * verso
        if (scala != 1f) { val s = scala + (1f - scala) * t; scaleX = s; scaleY = s }
    }
}

/**
 * Le righe d'errore della barra in fondo (audit §1): cosa non è riuscito · perché a parole; il testo tecnico va nel
 * registro (stderr), mai a schermo. Il cloud parla con [Parole.errore]; i file del PC con le loro parole ([pc]).
 */
object Sbagli {
    fun riga(cosa: String, x: Throwable?, pc: Boolean = false): String {
        if (x != null) System.err.println("151Storage: $cosa: $x")
        return "$cosa · " + perche(x, pc)
    }

    /** Il perché da solo, con la maiuscola: «Can't reach the cloud», «This PC doesn't allow it there». */
    fun perche(x: Throwable?, pc: Boolean = false): String = when {
        x == null -> "Something went wrong."
        pc -> delPc("${x::class.simpleName}: ${x.message}")
        else -> Parole.errore(x).titolo
    }

    /** Un messaggio già in testo (lo stato di un collegamento, un caricamento fallito): stessa traduzione. */
    fun testo(m: String?, pc: Boolean = false): String = when {
        m.isNullOrBlank() -> "Something went wrong."
        pc -> delPc(m)
        else -> Parole.errore("", m).titolo
    }

    private fun delPc(t0: String): String {
        val t = t0.lowercase(Locale.ROOT)
        return when {
            "permission denied" in t || "accessdenied" in t || "access denied" in t -> "This PC doesn't allow it there"
            "no space" in t || "enospc" in t || "disk full" in t -> "The disk of this PC is full"
            "already exists" in t || "filealreadyexists" in t -> "Something with that name is already there"
            "nosuchfile" in t || "no such file" in t || "not found" in t || "filenotfound" in t -> "It isn't there any more"
            else -> "Something went wrong."
        }
    }
}
