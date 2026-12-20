package com.the151universe.storage.pc

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.material3.ripple
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DelegatingNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * il PC tutto da tastiera. «A = confirm · S = star AND confirm · D = delete · F = go to folder ·
 * Q = back to the last page/place he was · E = open whatever is under focus/hover · arrows = move focus across ALL
 * buttons and items in every screen, focus always visible · Esc = close an open window».
 * Qui i pezzi comuni a ogni schermata: [Tastiera] (chi ha il fuoco o il mouse sopra, chi sta scrivendo), [Storia] (Q),
 * [premi] (il clic di ogni bottone e voce), [AnelloFuoco] (il fuoco che si vede) e [tastiera] (frecce, E, Q).
 * A/S/D/F/M/T stanno nel pannello (CloudPane.kt, `tasti`): agiscono su ciò che è scelto o aperto.
 */
object Tastiera {
    /** Un bottone o una voce: [apri] = ciò che fa E (per le voci il doppio clic, per i bottoni il clic). */
    class Bersaglio { var apri: (() -> Unit)? = null }
    private var conFuoco: Bersaglio? = null
    private var sotto: Bersaglio? = null
    private var ultimo: Bersaglio? = null
    private val scriventi = HashSet<Any>()

    /** Vero mentre le frecce spostano il fuoco: la voce che lo riceve sa che viene dai tasti (e diventa la scelta). */
    var daTasti = false; private set
    fun <T> coiTasti(f: () -> T): T { daTasti = true; try { return f() } finally { daTasti = false } }

    fun fuoco(b: Bersaglio, on: Boolean) { if (on) { conFuoco = b; ultimo = b } else if (conFuoco === b) { conFuoco = null; if (ultimo === b) ultimo = sotto } }
    fun sopra(b: Bersaglio, on: Boolean) { if (on) { sotto = b; ultimo = b } else if (sotto === b) { sotto = null; if (ultimo === b) ultimo = conFuoco } }
    fun via(b: Bersaglio) { if (conFuoco === b) conFuoco = null; if (sotto === b) sotto = null; if (ultimo === b) ultimo = conFuoco ?: sotto }
    /** Una freccia: conta di nuovo il fuoco, non il mouse rimasto fermo sopra qualcosa. */
    fun tasto() { ultimo = conFuoco }
    /** E: apre ciò che ha avuto per ultimo il fuoco o il mouse; false se non c'è niente. */
    fun apri(): Boolean = ultimo?.apri?.let { it(); true } ?: false

    /** Una casella di testo ha il fuoco: le lettere sono lettere, non comandi ([scrive]). */
    fun scrive(): Boolean = scriventi.isNotEmpty()
    fun scrive(chi: Any, on: Boolean) { if (on) scriventi.add(chi) else scriventi.remove(chi) }

    /** Nelle prove: niente resta da una all'altra. */
    fun dimentica() { conFuoco = null; sotto = null; ultimo = null; scriventi.clear(); Storia.dimentica() }
}

/** Le quattro frecce: muovono il fuoco (fuori dal visore) o le foto (nel visore). */
val FRECCE = setOf(Key.DirectionLeft, Key.DirectionRight, Key.DirectionUp, Key.DirectionDown)

/** Un posto dove si è stati: il posto (cloud, pc, media, docs), le briciole, l'album e la foto aperta nel visore. */
data class Luogo(val posto: String, val pila: List<Triple<String, String, String>>, val album: String = "", val foto: String? = null)

/**
 * Q («back to the last page/place he was»): i posti visti, in fila. Un posto nuovo mette in fila quello di
 * prima; le foto sfogliate nel visore non sono posti nuovi (il visore aperto sì). Q riprende l'ultimo: [richiesta] lo
 * porta al pannello del suo posto (anche passando da una linguetta all'altra), che lo rimette com'era.
 */
object Storia {
    private val prima = ArrayList<Luogo>()
    private var adesso: Luogo? = null
    private var attesa: Luogo? = null
    var richiesta by mutableStateOf<Luogo?>(null); private set
    private const val TETTO = 200

    private fun stesso(a: Luogo, b: Luogo) = a.posto == b.posto && a.pila == b.pila && a.album == b.album && (a.foto != null) == (b.foto != null)

    fun qui(l: Luogo) {
        attesa?.let { a ->
            // il posto ripreso con Q arriva in più passi (briciole, poi il visore): finché è sulla strada non è un posto nuovo
            if (a.posto == l.posto && a.pila == l.pila && a.album == l.album) { if (stesso(a, l)) { attesa = null; adesso = l }; return }
            attesa = null
        }
        val ora = adesso
        if (ora == null || stesso(ora, l)) { adesso = l; return }
        prima.add(ora); if (prima.size > TETTO) prima.removeAt(0)
        adesso = l
    }
    fun indietro(): Boolean {
        val p = prima.removeLastOrNull() ?: return false
        adesso = p; attesa = p; richiesta = p
        return true
    }
    /** Il pannello del posto l'ha rimesso com'era. */
    fun presa(l: Luogo) { if (richiesta === l) richiesta = null }
    fun quanti() = prima.size
    fun dimentica() { prima.clear(); adesso = null; attesa = null; richiesta = null }
}

/**
 * Il clic di ogni bottone e voce dell'app: lo stesso di prima (combinedClickable, mano) più il fuoco delle frecce e E.
 * [apri] = ciò che fa E (se manca: il doppio clic, poi il clic).
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)
fun Modifier.premi(enabled: Boolean = true, onDoubleClick: (() -> Unit)? = null, onLongClick: (() -> Unit)? = null,
                   apri: (() -> Unit)? = null, onClick: () -> Unit): Modifier = composed {
    val b = remember { Tastiera.Bersaglio() }
    b.apri = if (enabled) (apri ?: onDoubleClick ?: onClick) else null
    DisposableEffect(b) { onDispose { Tastiera.via(b) } }
    this.onFocusChanged { Tastiera.fuoco(b, it.isFocused) }
        .onPointerEvent(PointerEventType.Enter) { Tastiera.sopra(b, true) }
        .onPointerEvent(PointerEventType.Exit) { Tastiera.sopra(b, false) }
        .combinedClickable(enabled = enabled, onDoubleClick = onDoubleClick, onLongClick = onLongClick, onClick = onClick)
        .mano(enabled)
}

/** Una casella di testo: mentre ha il fuoco le lettere (A, S, D, E, Q…) si scrivono e basta. */
fun Modifier.scrive(): Modifier = composed {
    val chi = remember { Any() }
    DisposableEffect(chi) { onDispose { Tastiera.scrive(chi, false) } }
    this.onFocusChanged { Tastiera.scrive(chi, it.isFocused) }
}

/**
 * Le voci di una vista (foto, file, cartelle): ognuna col suo [FocusRequester] per nome, così il pannello porta il fuoco
 * su una voce precisa (la scelta, la dopo una giudicata). [preso] = una voce ha preso il fuoco dalle frecce.
 */
class Fuochi(val preso: (String) -> Unit) {
    val mappa = HashMap<String, FocusRequester>()
    fun ha(ref: String) = ref in mappa
    fun dai(ref: String): Boolean = mappa[ref]?.let { try { Tastiera.coiTasti { it.requestFocus() }; true } catch (_: Exception) { false } } ?: false
}
val LocalFuochi = staticCompositionLocalOf<Fuochi?> { null }

/** Prima di [premi] su una voce: la registra in [LocalFuochi] e, presa dalle frecce, la fa diventare la scelta. */
fun Modifier.voce(ref: String): Modifier = composed {
    val f = LocalFuochi.current ?: return@composed this
    val fr = remember { FocusRequester() }
    DisposableEffect(ref, f) { f.mappa[ref] = fr; onDispose { if (f.mappa[ref] === fr) f.mappa.remove(ref) } }
    this.focusRequester(fr).onFocusChanged { if (it.isFocused && Tastiera.daTasti) f.preso(ref) }
}

/**
 * Frecce, E e Q dove nessuno più dentro li ha presi: le frecce spostano il fuoco al vicino in quella direzione (ogni
 * bottone e voce, [premi]); E apre ciò che ha il fuoco o il mouse; Q torna al posto di prima ([Storia]).
 * Sta sotto tutta l'app ([Vestito]) e dentro ogni dialogo ([Dialogo]), che ha la sua radice dei tasti.
 */
@OptIn(ExperimentalComposeUiApi::class)
fun Modifier.tastiera(): Modifier = composed {
    val fm = LocalFocusManager.current
    this.onKeyEvent { k ->
        if (k.type != KeyEventType.KeyDown || k.isCtrlPressed || k.isAltPressed) return@onKeyEvent false
        val verso = when (k.key) {
            Key.DirectionLeft -> FocusDirection.Left; Key.DirectionRight -> FocusDirection.Right
            Key.DirectionUp -> FocusDirection.Up; Key.DirectionDown -> FocusDirection.Down
            else -> null
        }
        when {
            verso != null -> { Tastiera.tasto(); Tastiera.coiTasti { fm.moveFocus(verso) || fm.moveFocus(FocusDirection.Enter) || fm.moveFocus(FocusDirection.Next) } }
            Tastiera.scrive() -> false
            k.key == Key.E -> Tastiera.apri()
            k.key == Key.Q -> Storia.indietro()
            else -> false
        }
    }
}

/**
 * Il fuoco che si vede («focus always visible»): un bordo d'inchiostro di 2 dp dentro la forma del bottone o
 * della voce, finché ha il fuoco; sotto resta l'increspatura di Material al clic. Dato a tutta l'app da [Vestito].
 */
object AnelloFuoco : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = Nodo(interactionSource)
    override fun equals(other: Any?) = other === this
    override fun hashCode() = 151

    private class Nodo(val sorgente: InteractionSource) : DelegatingNode(), DrawModifierNode {
        private var fuochi = 0
        init { delegate(ripple().create(sorgente)) }
        override fun onAttach() {
            coroutineScope.launch {
                sorgente.interactions.collect { i ->
                    when (i) { is FocusInteraction.Focus -> fuochi++; is FocusInteraction.Unfocus -> fuochi = maxOf(0, fuochi - 1); else -> return@collect }
                    invalidateDraw()
                }
            }
        }
        override fun ContentDrawScope.draw() {
            drawContent()
            if (fuochi > 0) { val w = 2.dp.toPx(); drawRect(Tinte.fuoco, Offset(w / 2, w / 2), Size(size.width - w, size.height - w), style = Stroke(w)) }
        }
    }
}
