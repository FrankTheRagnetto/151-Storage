package com.the151universe.storage.pc

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.ContextMenuArea
import androidx.compose.foundation.ContextMenuItem
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.the151universe.storage.CloudDrive
import com.the151universe.storage.CloudEntry
import com.the151universe.storage.Tipi
import com.the151universe.storage.mimePerNome
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlinx.coroutines.flow.first
import java.util.Locale

// Il contenuto di un posto: tessere, righe, miniature, la griglia e il suo vuoto (dal Pannello, #cc13 tappa 3: solo spostato).

/** Come il telefono ma da computer: cartelle in tessere, foto e video in griglia, gli altri file in colonne (nome, peso, data). */
/** i video delle Live Photo di [v] (foto e video con lo stesso nome nella stessa cartella): «LIVE» in griglia. */
@Composable
fun viviQui(v: List<CloudEntry>): Set<String> = remember(v) { val k = v.filter { !it.isDir }.associateBy { it.path.trim('/') }
    com.the151universe.storage.FotoVive.coppie(k.keys).values.flatten().filter { com.the151universe.storage.FotoVive.eVideo(it) }.mapNotNull { k[it]?.ref }.toSet() }

@Composable
fun Contenuto(drive: CloudDrive, v: List<CloudEntry>, lato: Int, scelti: Set<String>, giro: Int, stellata: (CloudEntry) -> Boolean,
              menu: (CloudEntry) -> List<ContextMenuItem>, clic: (CloudEntry) -> Unit, doppio: (CloudEntry) -> Unit, lungo: (CloudEntry) -> Unit = {},
              vuoto: () -> Unit = {}, titolo: (CloudEntry) -> Unit = {}, banda: Banda? = null, smista: Boolean = false,
              mostra: Pair<String, Int>? = null) {
    val vivi = viviQui(v)   // #ph09
    if (v.any { Speciali.eTitolo(it) }) return ContenutoGruppi(drive, v, lato, scelti, giro, stellata, menu, clic, doppio, lungo, vuoto, titolo, banda, smista)
    val cestino = v.filter { it.ref.startsWith("t:") }
    val cartelle = v.filter { it.isDir && !it.ref.startsWith("t:") }
    // elenco (lato 0): anche foto e video in righe, come la vista a elenco del telefono
    val media = if (lato == 0) emptyList() else v.filter { !it.isDir && !it.ref.startsWith("t:") && Tipi.isMedia(it.name) }
    val altri = v.filter { !it.isDir && !it.ref.startsWith("t:") && (lato == 0 || !Tipi.isMedia(it.name)) }
    // la voce [mostra] portata a metà schermo (F dal visore: la foto fra le sue vicine)
    val stato = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
    LaunchedEffect(mostra, v.size, lato) { val m = mostra?.first ?: return@LaunchedEffect
        val testa = if (cartelle.isNotEmpty()) 1 else 0
        val idx = media.indexOfFirst { it.ref == m }.takeIf { it >= 0 }?.let { testa + it }
            ?: (altri + cestino).indexOfFirst { it.ref == m }.takeIf { it >= 0 }?.let { testa + 1 + it } ?: return@LaunchedEffect
        // prima la griglia misurata con tutte le sue voci: uno scroll prima della prima misura rompe la composizione
        // («pending composition has not been applied», visto nella prova del 08/12)
        kotlinx.coroutines.withTimeoutOrNull(3000) { androidx.compose.runtime.snapshotFlow { stato.layoutInfo.totalItemsCount }.first { it > idx } } ?: return@LaunchedEffect
        androidx.compose.runtime.withFrameNanos { }
        stato.scrollToItem(idx)
        androidx.compose.runtime.withFrameNanos { }
        stato.layoutInfo.visibleItemsInfo.firstOrNull { it.index == idx }?.let { it ->
            val alto = stato.layoutInfo.viewportEndOffset - stato.layoutInfo.viewportStartOffset
            stato.scrollBy(it.offset.y - (alto - it.size.height) / 2f) }
    }
    LazyVerticalGrid(GridCells.Adaptive(maxOf(lato, 125).dp), Modifier.fillMaxSize().nelVuoto(vuoto, banda), stato, contentPadding = SPAZIO_GRIGLIA,
        horizontalArrangement = Arrangement.spacedBy(Spazi.piccolo), verticalArrangement = Arrangement.spacedBy(Spazi.piccolo)) {
        // le cartelle in tessere larghe almeno [TESSERA_MIN], su più colonne (sul telefono una riga ciascuna)
        if (cartelle.isNotEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
            Tessere(cartelle, scelti, stellata, giro, menu, clic, doppio, lungo, banda)
        }
        items(media, key = { it.ref }) { e ->
            // in Sort mode la foto giudicata si dissolve in 150 ms e la fila si chiude in 200
            Box(Modifier.segnaPosto(banda, e.ref).then(if (smista) Modifier.animateItem(fadeInSpec = null, placementSpec = Moto.medio(), fadeOutSpec = Moto.corto()) else Modifier)) { ContextMenuArea(items = { menu(e) }) { Miniatura(drive, e, e.ref in scelti, stellata(e) && giro >= 0, { clic(e) }, { doppio(e) }, { lungo(e) }, vivo = e.ref in vivi) } }
        }
        if (altri.isNotEmpty() || cestino.isNotEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { Intestazione(cestino.isNotEmpty()) }
        items(altri + cestino, key = { it.ref }, span = { GridItemSpan(maxLineSpan) }) { e ->
            Box(Modifier.segnaPosto(banda, e.ref)) { ContextMenuArea(items = { menu(e) }) { RigaFile(e, e.ref in scelti, stellata(e) && giro >= 0, { clic(e) }, { doppio(e) }, { lungo(e) }) } }
        }
    }
}

/** Una vista coi titoli dei gruppi (anni di «Oggi», doppioni): ogni titolo su tutta la riga, sotto le sue foto in griglia. */
@Composable
fun ContenutoGruppi(drive: CloudDrive, v: List<CloudEntry>, lato: Int, scelti: Set<String>, giro: Int, stellata: (CloudEntry) -> Boolean,
                    menu: (CloudEntry) -> List<ContextMenuItem>, clic: (CloudEntry) -> Unit, doppio: (CloudEntry) -> Unit, lungo: (CloudEntry) -> Unit = {},
                    vuoto: () -> Unit = {}, titolo: (CloudEntry) -> Unit = {}, banda: Banda? = null, smista: Boolean = false) {
    val vivi = viviQui(v)   // #ph09
    LazyVerticalGrid(GridCells.Adaptive(maxOf(lato, 125).dp), Modifier.fillMaxSize().nelVuoto(vuoto, banda), contentPadding = SPAZIO_GRIGLIA,
        horizontalArrangement = Arrangement.spacedBy(Spazi.piccolo), verticalArrangement = Arrangement.spacedBy(Spazi.piccolo)) {
        // la stessa foto può stare in due gruppi (doppioni): la chiave è la posizione
        itemsIndexed(v, key = { i, e -> "$i|${e.ref}" }, span = { _, e -> if (Speciali.eTitolo(e) || !Tipi.isMedia(e.name) || lato == 0) GridItemSpan(maxLineSpan) else GridItemSpan(1) }) { _, e ->
            when {
                Speciali.eTitolo(e) -> Row(Modifier.fillMaxWidth().padding(start = Spazi.stretto, end = Spazi.piccolo, top = Spazi.largo, bottom = 2.dp)
                    .clip(Forme.taglio).premi(onClick = { titolo(e) }).semantics { contentDescription = "select " + e.name }, verticalAlignment = Alignment.Bottom) {
                    Text(e.name.uppercase(Locale.UK), fontFamily = Caratteri.archivo, fontWeight = FontWeight.Bold, fontSize = Testo.title, color = Tinte.ink, modifier = Modifier.weight(1f))
                    Text(e.mime.orEmpty(), fontFamily = Caratteri.mono, fontSize = Testo.meta, color = Tinte.inkMuted)
                }
                Tipi.isMedia(e.name) && lato > 0 -> Box(Modifier.segnaPosto(banda, e.ref).then(if (smista) Modifier.animateItem(fadeInSpec = null, placementSpec = Moto.medio(), fadeOutSpec = Moto.corto()) else Modifier)) { ContextMenuArea(items = { menu(e) }) { Miniatura(drive, e, e.ref in scelti, stellata(e) && giro >= 0, { clic(e) }, { doppio(e) }, { lungo(e) }, vivo = e.ref in vivi) } }
                else -> Box(Modifier.segnaPosto(banda, e.ref)) { ContextMenuArea(items = { menu(e) }) { RigaFile(e, e.ref in scelti, stellata(e) && giro >= 0, { clic(e) }, { doppio(e) }, { lungo(e) }) } }
            }
        }
    }
}

@Composable
fun Tessere(cartelle: List<CloudEntry>, scelti: Set<String>, stellata: (CloudEntry) -> Boolean, giro: Int,
            menu: (CloudEntry) -> List<ContextMenuItem>, clic: (CloudEntry) -> Unit, doppio: (CloudEntry) -> Unit, lungo: (CloudEntry) -> Unit = {}, banda: Banda? = null) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // una tessera è larga almeno [TESSERA_MIN]: la riga più lunga («0/139,621 judged · dates 0/139,621», ~265 px)
        // ci sta intera (prima 250 dp: al testo restavano ~192 px e «dates …» spariva in 6 tessere su 8)
        val colonne = (maxWidth / TESSERA_MIN).toInt().coerceAtLeast(1)
        Column(verticalArrangement = Arrangement.spacedBy(Spazi.piccolo)) {
            for (riga in cartelle.chunked(colonne)) Row(horizontalArrangement = Arrangement.spacedBy(Spazi.piccolo)) {
                for (e in riga) Box(Modifier.weight(1f).segnaPosto(banda, e.ref)) {
                    ContextMenuArea(items = { menu(e) }) { Cartella(e, e.ref in scelti, stellata(e) && giro >= 0, { clic(e) }, { doppio(e) }, { lungo(e) }) }
                }
                repeat(colonne - riga.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** #cl12 la larghezza minima di una tessera di cartella: 2×12 di margine + bollino 32 + 14 + la riga più lunga (~265) + aria. */
val TESSERA_MIN = 340.dp
private val COL_PESO = 100.dp
/** Intorno alla griglia; in fondo lo spazio della barra della selezione, che ora sale sopra la griglia. */
private val SPAZIO_GRIGLIA = PaddingValues(start = Spazi.medio, end = Spazi.medio, top = Spazi.medio, bottom = 72.dp)
private val COL_DATA = 150.dp

@Composable
fun Intestazione(cestino: Boolean) {
    Row(Modifier.fillMaxWidth().padding(start = 64.dp, end = Spazi.medio, top = Spazi.piccolo, bottom = 2.dp)) {
        Text("NAME", Modifier.weight(1f), fontFamily = Caratteri.mono, fontSize = Testo.badge, color = Tinte.inkMuted)
        Text("SIZE", Modifier.width(COL_PESO), fontFamily = Caratteri.mono, fontSize = Testo.badge, color = Tinte.inkMuted)
        Text(if (cestino) "DELETED" else "DATE", Modifier.width(COL_DATA), fontFamily = Caratteri.mono, fontSize = Testo.badge, color = Tinte.inkMuted)
    }
}

/** Fondo di una voce: scelta, sotto il mouse, o niente. */
@Composable
private fun fondo(scelta: Boolean, h: MutableInteractionSource): Color {
    val sopra by h.collectIsHoveredAsState()
    // il sorvolo in 150 ms, non un taglio
    val c by animateColorAsState(when { scelta -> LocalTono.current.base.copy(alpha = 0.55f); sopra -> Tinte.rowSelected; else -> Tinte.rowSelected.copy(alpha = 0f) }, Moto.corto())
    return c
}

/**
 * #sg06 (audit §4) la riga sotto il nome di una cartella, corta perché ci stia tutta: «0/115 judged · dates ✓» quando ogni
 * data è sicura, «· dates 34/115» se no (prima «dates 115/115» perdeva il numero senza puntini in 14 tessere su 24).
 */
fun rigaTessera(a: com.the151universe.storage.Giudizio.Avanzamento): String = a.testo() // la riga di core, la stessa del telefono

/** #88nd la riga di una cartella del cloud, come il telefono: «1.2 GB · 3/8 judged · dates ✓» dove si giudica,
 *  «7 folders · 177.6 GiB» altrove («just very simply how many folders, how much storage»). */
@Composable
fun rigaCartella(drive: CloudDrive, e: CloudEntry, av: com.the151universe.storage.Giudizio.Avanzamento?): String =
    if (av != null) listOfNotNull(SpazioPc.peso(drive, e), rigaTessera(av)).joinToString(" · ") else SpazioPc.riga(drive, e) ?: ""

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Cartella(e: CloudEntry, scelta: Boolean, stella: Boolean, clic: () -> Unit, doppio: () -> Unit, lungo: () -> Unit = {}) {
    val h = remember { MutableInteractionSource() }
    val sopra by h.collectIsHoveredAsState()
    // taglio 4 come le miniature; sotto il mouse sale di 2 dp e il bordo si schiarisce, in 150 ms
    val su by animateDpAsState(if (sopra) (-2).dp else 0.dp, Moto.corto())
    val bordo by animateColorAsState(if (sopra) Tinte.seamStrong else Tinte.seam, Moto.corto())
    Row(Modifier.fillMaxWidth().height(60.dp).offset(y = su).clip(Forme.taglio).background(fondo(scelta, h)).border(1.dp, bordo, Forme.taglio)
        .hoverable(h).voce(e.ref).premi(onDoubleClick = doppio, onLongClick = lungo, onClick = clic).padding(horizontal = Spazi.medio), verticalAlignment = Alignment.CenterVertically) {
        // verde (giudicata), blu (date vere), oro (tutte e due) vince sul segno messo a mano; la barra sotto il nome
        val nube = LocalCloudDelleBarre.current
        // date e «judged» solo dove si giudica; ogni cartella del cloud dice il suo spazio (misurato sul cloud)
        val vera = nube != null && !e.ref.startsWith("v:") && !e.ref.startsWith("t:")
        val giudica = vera && Giudice.siGiudica(e.path)
        val av = if (giudica) Giudice.avanzamento(nube!!, e) else null
        if (vera) ChiediSpazio(nube!!, e)
        val segno = Giudice.colore(av)
        // il bollino sempre 32 (neutro `sunk` senza colore): nome e numeri allo stesso posto in ogni tessera
        // scelta, la spunta prende il posto del bollino (prima stava in fondo alla riga e toglieva 32 px al testo:
        // «876/21,180 judged · …» perdeva «dates ✓»)
        Box(Modifier.size(32.dp).clip(Forme.taglio).background(segno ?: Tinte.sunk), contentAlignment = Alignment.Center) {
            if (scelta) Spunta() else Icon(Icone["ic_folder"], if (segno != null) "marked" else null, tint = if (segno != null) Tinte.onHue(segno) else Tinte.ink, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(e.name, fontFamily = Caratteri.archivo, fontWeight = FontWeight.Medium, fontSize = Testo.body, color = Tinte.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(if (vera) rigaCartella(nube!!, e, av) else giorno(DateVive.mostrata(e)), fontFamily = Caratteri.mono, fontSize = Testo.meta, color = Tinte.inkMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            // il binario c'è sempre (anche vuoto): ogni tessera ha la stessa pila
            if (av != null) BarraGiudizio(av, Modifier.padding(top = Spazi.minimo, end = Spazi.piccolo))
            else if (vera && !giudica) Spacer(Modifier.padding(top = Spazi.minimo).height(3.dp)) // niente da giudicare: niente binario
            else Box(Modifier.padding(top = Spazi.minimo, end = Spazi.piccolo).fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)).background(Tinte.seam))
        }
        if (stella) Icon(Icone["ic_star"], "favourite", tint = Tinte.ink, modifier = Modifier.size(16.dp))
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun RigaFile(e: CloudEntry, scelta: Boolean, stella: Boolean, clic: () -> Unit, doppio: () -> Unit, lungo: () -> Unit = {}) {
    val h = remember { MutableInteractionSource() }
    val cestino = e.ref.startsWith("t:")
    val nube = LocalCloudDelleBarre.current
    val vera = e.isDir && nube != null && !e.ref.startsWith("v:") && !cestino
    val av = if (vera && Giudice.siGiudica(e.path)) Giudice.avanzamento(nube!!, e) else null
    if (vera) ChiediSpazio(nube!!, e)
    val hue = if (e.isDir) Giudice.colore(av) ?: Tinte.sunk else Tinte.hue(Tipi.catOfName(e.name))
    Row(Modifier.fillMaxWidth().clip(Forme.taglio).background(fondo(scelta, h)).hoverable(h)
        .voce(e.ref).premi(onDoubleClick = doppio, onLongClick = lungo, onClick = clic).padding(horizontal = Spazi.medio, vertical = Spazi.stretto), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(38.dp).clip(Forme.taglio).background(hue), contentAlignment = Alignment.Center) {
            if (e.isDir) Icon(Icone["ic_folder"], null, tint = if (hue == Tinte.sunk) Tinte.ink else Tinte.onHue(hue), modifier = Modifier.size(20.dp))
            else Text(Tipi.badgeText(e.name), fontFamily = Caratteri.mono, fontWeight = FontWeight.Medium, fontSize = Testo.badge, color = Tinte.onHue(hue))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            // una foto o un video si presenta con la sua data (la legge, come ogni vista), il nome sotto
            // solo dove si giudica ([Giudice.siGiudica]); altrove il nome del file
            val quando = if (!e.isDir && !cestino && Tipi.isMedia(e.name) && Giudice.siGiudica(e)) DateVive.mostrata(e).takeIf { it > 0 }?.let(::giorno) else null
            if (quando != null) {
                Text(quando, fontFamily = Caratteri.archivo, fontSize = Testo.body, color = Tinte.ink, maxLines = 1)
                Text(e.name, fontFamily = Caratteri.mono, fontSize = Testo.meta, color = Tinte.inkMuted, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
            } else Text(e.name, fontFamily = Caratteri.archivo, fontSize = Testo.body, color = Tinte.ink, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
            if (cestino) Text("from " + e.path.substringBeforeLast('/', "").ifEmpty { "/" }, fontFamily = Caratteri.mono, fontSize = Testo.meta, color = Tinte.inkMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            av?.let { Text(rigaTessera(it), fontFamily = Caratteri.mono, fontSize = Testo.meta, color = Tinte.inkMuted, maxLines = 1, overflow = TextOverflow.Ellipsis); BarraGiudizio(it, Modifier.padding(top = Spazi.minimo, end = Spazi.piccolo)) }
        }
        if (stella) { Icon(Icone["ic_star"], "favourite", tint = Tinte.ink, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(Spazi.medio)) }
        else if (!e.isDir && Giudice.visto(e)) { Icon(Icone["ic_check"], "kept", tint = Tinte.giudicata, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(Spazi.medio)) }
        // accanto alla stella: il nome si stringe, le colonne di peso e data restano allineate all'intestazione
        if (scelta) { Spunta(); Spacer(Modifier.width(Spazi.medio)) }
        Text(if (vera) SpazioPc.peso(nube!!, e) ?: "" else if (e.isDir) "" else misura(e.size), Modifier.width(COL_PESO), fontFamily = Caratteri.mono, fontSize = Testo.meta, color = Tinte.inkMuted)
        // nel cestino la colonna DELETED dice quando è stato cestinato (la scheda), mai la data della foto; senza «—»
        Text(if (cestino) dataCestino(e) else giorno(DateVive.mostrata(e)), Modifier.width(COL_DATA), fontFamily = Caratteri.mono, fontSize = Testo.meta, color = Tinte.inkMuted, maxLines = 1)
    }
}

/** #cl12 la data della colonna DELETED: quella della scheda del cestino ([Speciali.voceCestino] la mette in mtime), o «—». */
fun dataCestino(e: CloudEntry): String = if (e.mtime > 0) giorno(e.mtime) else "—"

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Miniatura(drive: CloudDrive, e: CloudEntry, scelta: Boolean, stella: Boolean, clic: () -> Unit, doppio: () -> Unit, lungo: () -> Unit = {}, vivo: Boolean = false) {
    var img by remember(e.ref) { mutableStateOf<ImageBitmap?>(Anteprime.inMemoria(e)) }
    LaunchedEffect(e.ref) { if (img == null) img = Anteprime.chiedi(drive, e) } // in coda, annullata se la cella esce
    val h = remember { MutableInteractionSource() }
    val sopra by h.collectIsHoveredAsState()
    Box(Modifier.aspectRatio(1f).clip(Forme.taglio).clipToBounds().background(Tinte.sunk).hoverable(h)
        .voce(e.ref).premi(onDoubleClick = doppio, onLongClick = lungo, onClick = clic)) {
        img?.let { Image(it, e.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        if (img == null) Text(Tipi.badgeText(e.name), Modifier.align(Alignment.Center), fontFamily = Caratteri.mono, fontSize = Testo.meta, color = Tinte.inkMuted)
        if (mimePerNome(e.name).startsWith("video/")) {
            // la durata come sul telefono («3:00»), appena l'anteprima l'ha letta; prima il ▶
            var ms by remember(e.ref) { mutableStateOf(Durate.di(Anteprime.chiave(e))) }
            LaunchedEffect(e.ref, img) { if (img != null && ms == null) ms = withContext(Dispatchers.IO) { Anteprime.durata(drive, e) } }
            val d = ms
            // le velature e il bianco della tavolozza (prima 0x99/0xCC scritti qui e Color.White)
            if (d != null) Text(durataTesto(d), Modifier.align(Alignment.BottomStart).padding(Spazi.piccolo).clip(Forme.taglio).background(Tinte.velo60).padding(horizontal = Spazi.stretto + 2.dp, vertical = 2.dp),
                fontFamily = Caratteri.mono, fontSize = Testo.meta, color = Tinte.onHueLight)
            else Icon(Icone["ic_play"], null, tint = Tinte.onHueLight, modifier = Modifier.align(Alignment.BottomStart).padding(Spazi.piccolo).size(20.dp))
        }
        // il video di una Live Photo, accanto alla sua foto: «LIVE» (in alto a sinistra, dove sta la spunta se scelta)
        if (vivo && !scelta) Text("LIVE", Modifier.align(Alignment.TopStart).padding(Spazi.piccolo).clip(Forme.taglio).background(Tinte.oro)
            .padding(horizontal = Spazi.piccolo - 2.dp, vertical = 1.dp), fontFamily = Caratteri.mono, fontSize = Testo.meta, color = Tinte.onHue(Tinte.oro), maxLines = 1)
        if (stella) Icon(Icone["ic_star"], "favourite", tint = Tinte.onHueLight, modifier = Modifier.align(Alignment.TopEnd).padding(Spazi.piccolo).size(18.dp))
        // tenuta dall'utente (A): il segno sottile verde; la stella vale già come giudicata
        else if (Giudice.visto(e)) Box(Modifier.align(Alignment.TopEnd).padding(Spazi.piccolo).size(20.dp).clip(CircleShape).background(Tinte.giudicata), contentAlignment = Alignment.Center) {
            Icon(Icone["ic_check"], "kept", tint = Tinte.onHueLight, modifier = Modifier.size(14.dp))
        }
        // un file del PC già caricato: la nuvoletta del telefono («Already in the cloud»)
        val suCloud = remember(e.ref, e.size, e.mtime) { e.path.startsWith("/") && Caricati.ha(File(e.ref)) }
        if (suCloud) Icon(Icone["ic_cloud_done"], "already in the cloud", tint = Tinte.onHueLight, modifier = Modifier.align(Alignment.BottomEnd).padding(Spazi.piccolo).size(18.dp))
        // sotto il mouse il nome, come un'etichetta: sul computer non si tiene premuto per sapere cos'è (in 150 ms)
        androidx.compose.animation.AnimatedVisibility(sopra, Modifier.align(Alignment.BottomCenter).fillMaxWidth(), enter = androidx.compose.animation.fadeIn(Moto.corto()), exit = androidx.compose.animation.fadeOut(Moto.corto())) {
            Text(e.name, Modifier.fillMaxWidth().background(Tinte.velo90).padding(horizontal = Spazi.piccolo, vertical = Spazi.stretto),
                fontFamily = Caratteri.archivo, fontSize = Testo.meta, color = Tinte.ink, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
        }
        if (scelta) Box(Modifier.fillMaxSize().background(LocalTono.current.base.copy(alpha = 0.3f)).border(3.dp, LocalTono.current.velo, Forme.taglio))
        // la spunta come sul telefono (Grid.kt), in alto a sinistra
        if (scelta) Spunta(Modifier.align(Alignment.TopStart).padding(Spazi.piccolo))
    }
}

/**
 * La spunta di una voce scelta, come sul telefono (Grid.kt `cell_check_on`, la casella delle righe): la stessa per le
 * miniature, le cartelle e le righe dei file (A7: prima cartelle e righe avevano solo lo sfondo colorato).
 */
@Composable
fun Spunta(modifier: Modifier = Modifier) {
    Box(modifier.size(24.dp).clip(CircleShape).background(LocalTono.current.velo), contentAlignment = Alignment.Center) {
        Icon(Icone["ic_check"], "selected", tint = Tinte.onHueDark, modifier = Modifier.size(16.dp))
    }
}

/**
 * Nel vuoto della griglia (non su una voce): un clic toglie la selezione, come Indietro sul telefono; trascinare disegna
 * un riquadro e sceglie ciò che tocca, come tieni-e-scorri del telefono.
 */
private fun Modifier.nelVuoto(vuoto: () -> Unit, b: Banda?): Modifier = this
    .then(if (b == null) Modifier else Modifier.onGloballyPositioned { b.origine = it.positionInRoot() }.drawWithContent {
        drawContent()
        b.rett?.let { r ->
            // il blu del Cloud al 20% col bordo del suo velo (prima un blu fuori tavolozza)
            drawRect(Tinte.bandaFondo, r.topLeft, r.size)
            drawRect(Tinte.bandaBordo, r.topLeft, r.size, style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()))
        }
    })
    .pointerInput(vuoto, b) {
        awaitEachGesture {
            val giu = awaitFirstDown(pass = PointerEventPass.Final)
            if (giu.isConsumed) return@awaitEachGesture   // la voce l'ha preso: non è vuoto
            var trascina = false
            try {
                while (true) {
                    val ev = awaitPointerEvent(PointerEventPass.Final)
                    val c = ev.changes.firstOrNull { it.id == giu.id } ?: break
                    if (!c.pressed) { if (!trascina && !c.isConsumed) vuoto(); break }
                    if (b != null && !trascina && (c.position - giu.position).getDistance() > 8f) trascina = true
                    if (b != null && trascina) {
                        val r = androidx.compose.ui.geometry.Rect(minOf(giu.position.x, c.position.x), minOf(giu.position.y, c.position.y),
                            maxOf(giu.position.x, c.position.x), maxOf(giu.position.y, c.position.y))
                        b.rett = r
                        val inRadice = r.translate(b.origine)
                        b.scegli(b.posti.filter { it.value.overlaps(inRadice) }.keys)
                        c.consume()
                    }
                }
            } finally { b?.rett = null }
        }
    }
