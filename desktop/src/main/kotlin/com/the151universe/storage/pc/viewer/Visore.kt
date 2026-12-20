package com.the151universe.storage.pc

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.the151universe.storage.CloudDrive
import com.the151universe.storage.CloudEntry
import com.the151universe.storage.mimePerNome
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Image as SkImage
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * La foto grande dentro l'app, come il visore del telefono: ← → la prima e la successiva della vista, Esc chiude.
 * Le foto si leggono intere e si riducono a 2560 px con vips (HEIC compresi, girate come dice l'EXIF), in cache; i video
 * mostrano l'anteprima e si guardano col lettore (mpv), che sul PC fa meglio di qualunque lettore dentro la finestra.
 */
object Grandi {
    private val cartella = File(Anteprime.cartella.parentFile, "grandi")
    private val memoria = object : LinkedHashMap<String, ImageBitmap>(8, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, ImageBitmap>?) = size > 6
    }
    private val inCorso = ConcurrentHashMap<String, Any>()

    fun inMemoria(e: CloudEntry): ImageBitmap? = synchronized(memoria) { memoria[Anteprime.chiave(e)] }

    fun prendi(drive: CloudDrive, e: CloudEntry): ImageBitmap? {
        val k = Anteprime.chiave(e)
        inMemoria(e)?.let { return it }
        val lock = inCorso.computeIfAbsent(k) { Any() }
        synchronized(lock) {
            inMemoria(e)?.let { return it }
            val f = File(cartella, "$k.jpg")
            if (!f.isFile) {
                cartella.mkdirs()
                // una foto appena cancellata (D) o sparita lassù: niente foto intera, mai un'eccezione che esce dal
                // LaunchedEffect del visore (sera: dopo un D «the arrows don't work»)
                val src = try { if (drive is DiscoPc) File(e.ref) else Apri.scarica(drive, e) } catch (_: Exception) { return null }
                val part = File(cartella, "$k.part.jpg")
                val p = ProcessBuilder("vipsthumbnail", src.path, "-s", "2560x2560>", "-o", part.path + "[Q=90]")
                    .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
                if (!p.waitFor(90, TimeUnit.SECONDS)) { p.destroyForcibly(); part.delete(); return null }
                if (p.exitValue() != 0 || part.length() < 100 || !part.renameTo(f)) { part.delete(); return null }
            }
            return try { SkImage.makeFromEncoded(f.readBytes()).toComposeImageBitmap().also { synchronized(memoria) { memoria[k] = it } } } catch (_: Exception) { null }
        }
    }
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun Visore(drive: CloudDrive, voci: List<CloudEntry>, i: Int, stellata: Boolean,
           vai: (Int) -> Unit, chiudi: () -> Unit, stella: (() -> Unit)?, cestina: (() -> Unit)?,
           azioni: List<androidx.compose.foundation.ContextMenuItem> = emptyList(),
           // #so05 passo 2: il giudice (A/S/D, null = una copia di un'email: niente giudizio); #jd06 le uguali/simili (percorsi,
           // lei compresa) sono già una dopo l'altra in [voci]; l'avviso del pannello e il suo «Undo» anche qui sopra
           giudica: ((Char) -> Unit)? = null, gemelle: List<String> = emptyList(),
           // #ts08 Random: oltre la prima / l'ultima si passa al mucchio prima / dopo (null = la fila finisce lì)
           prima: (() -> Unit)? = null, dopo: (() -> Unit)? = null,
           avviso: String? = null, annulla: (() -> Unit)? = null,
           // false = niente riga «⚠ T or
           // click = fix date» (Random, Random day, On this day); T e FIX DATE restano (F = la cartella della foto)
           rigaData: Boolean = true,
           // il visore sta sfumando via: mpv (una finestra X sopra a tutto, non sfuma) si toglie subito e resta l'anteprima
           uscendo: Boolean = false) {
    val e = voci[i]
    // data per titolo, KEEP, i tasti del giudizio e «fix date» solo dove si giudica; altrove il nome del file
    val giudicaQui = drive is DiscoPc || com.the151universe.storage.pc.Giudice.siGiudica(e)
    val video = mimePerNome(e.name).startsWith("video/")
    var img by remember(e.ref) { mutableStateOf(if (video) Anteprime.inMemoria(e) else Grandi.inMemoria(e) ?: Anteprime.inMemoria(e)) }
    var pronta by remember(e.ref) { mutableStateOf(!video && Grandi.inMemoria(e) != null) }
    // come il telefono (Widgets.kt ZoomImageView): doppio clic 2,5×, trascina per guardare, Ctrl+rotella; ruota solo la vista.
    // fra simili lo zoom e il punto guardato restano (guardare lo stesso dettaglio dell'una e dell'altra)
    val famiglia = gemelle.takeIf { it.size > 1 }?.minOrNull() ?: e.ref
    var zoom by remember(famiglia) { mutableStateOf(1f) }
    var spost by remember(famiglia) { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    var giro by remember(e.ref) { mutableStateOf(0f) }
    var comandi by remember { mutableStateOf(true) }
    var riquadro by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    // la data della legge (la stessa di ogni vista e di ogni apparecchio), e «Fix date» da qui
    var sistema by remember { mutableStateOf(false) }
    var nota by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(nota) { if (nota != null) { kotlinx.coroutines.delay(5000); nota = null } }
    // la data letta dentro arriva quando la foto intera è scesa ([pronta]): allora si rielegge (e «date?» può sparire)
    var scesa by remember(e.ref) { mutableStateOf(0) }
    val dataEDubbio by produceState<Pair<String, String?>?>(null, e.ref, DateVive.giro, scesa) {
        value = withContext(Dispatchers.IO) { try {
            val el = if (drive is DiscoPc) com.the151universe.storage.LeggeData.di(File(e.ref)) else com.the151universe.storage.CloudList.eletta(Lista.casa, e)
            val dir = if (drive is DiscoPc) File(e.ref).parent ?: "" else e.path.trim('/').substringBeforeLast('/', "")
            // il perché a parole (null = data vera); il visore aggiunge il gesto
            // un'ipotesi col «?» ([Giudizio.dataDetta], la stessa del telefono)
            (el?.let { com.the151universe.storage.Giudizio.dataDetta(it, dir) } ?: giorno(e.mtime)) to com.the151universe.storage.Giudizio.perche(el, dir)
        } catch (_: Exception) { null } }
    }
    val data = dataEDubbio?.first?.takeIf { giudicaQui }
    // quale delle simili è questa (nell'ordine della fila) e dove sta, se le simili stanno in cartelle diverse
    val simile = remember(e.ref, gemelle, voci) { gemelle.takeIf { it.size > 1 }?.toSet()?.let { set ->
        val pos = voci.indices.filter { voci[it].path.trim('/') in set }
        val cartelle = pos.map { voci[it].path.trim('/').substringBeforeLast('/', "") }.distinct()
        Triple(pos.indexOf(i) + 1, pos.size, if (cartelle.size > 1) e.path.trim('/').substringBeforeLast('/', "").substringAfterLast('/') else null).takeIf { it.first > 0 && it.second > 1 }
    } }
    // la foto e il video di una Live Photo, uno dopo l'altro nella fila: «LIVE 1 of 2» (la foto) · «LIVE 2 of 2» (il video)
    val viva = remember(e.ref, voci) { try { com.the151universe.storage.FotoVive.posto(voci.map { it.path.trim('/') }, i) } catch (_: Exception) { null } }
    // T = Fix date, come il clic su «date?» (prima era F, ora F apre la cartella della foto; il tasto lo legge CloudPane)
    DisposableEffect(giudicaQui) { VisoreTasti.fixDate = if (giudicaQui) ({ sistema = true }) else null; onDispose { VisoreTasti.fixDate = null } }
    val visto = giudica != null && Giudice.visto(e)   // un clic sulla foto li nasconde e li rimette, come un tocco sul telefono
    // tutto schermo solo col video: su una foto o a visore chiuso si torna come prima (stopVideo del telefono)
    val intero = LocalSchermoIntero.current
    LaunchedEffect(video) { if (!video) intero.metti(false) }
    DisposableEffect(Unit) { onDispose { intero.metti(false) } }
    LaunchedEffect(e.ref) {
        // video: solo un'anteprima già pronta: farne una adesso accenderebbe un ffmpeg sulla stessa rete di mpv
        if (video) { if (img == null) img = withContext(Dispatchers.IO) { Anteprime.giaPronta(e) }; return@LaunchedEffect }
        // subito l'anteprima del disco (fatta in sottofondo), poi la foto intera: niente «Loading…»
        if (img == null) img = withContext(Dispatchers.IO) { Anteprime.grande(drive, e) }
        if (!pronta) withContext(Dispatchers.IO) { Grandi.prendi(drive, e) }?.let { img = it; pronta = true }
        // la foto è scesa intera per vederla: la data scritta dentro si legge adesso, gratis (la legge la usa ovunque)
        if (drive !is DiscoPc && pronta) withContext(Dispatchers.IO) { try {
            if (com.the151universe.storage.CloudList.embedded(Lista.casa, e.path, e.size) == null) {
                com.the151universe.storage.CloudList.note(Lista.casa, e, com.the151universe.storage.CloudList.fileDate(Apri.scarica(drive, e)))
                Anteprime.salvaDate(); scesa++
            }
        } catch (_: Exception) {} }
        // GIF e WebP animate si muovono (prima il primo fotogramma fermo)
        if (Animata.forse(e.name)) withContext(Dispatchers.IO) { Animata.fotogrammi(drive, e) }?.let { f ->
            while (true) for ((b, ms) in f) { img = b; kotlinx.coroutines.delay(ms.toLong()) }
        }
        // le vicine pronte prima di arrivarci
        withContext(Dispatchers.IO) {
            for (j in listOf(i + 1, i - 1)) voci.getOrNull(j)?.takeIf { !mimePerNome(it.name).startsWith("video/") }?.let { try { Grandi.prendi(drive, it) } catch (_: Exception) {} }
        }
    }
    // fondo pieno, la griglia sotto non traspare più (prima 95%)
    Box(Modifier.fillMaxSize().background(Tinte.fondoVisore)) {
        // il video si guarda qui dentro («open natively inside»): mpv nella finestra, la sua barra col mouse,
        // Spazio pausa (CloudPane); dal cloud passa dal piccolo server del PC, un file del PC si legge dov'è
        val sorgente = remember(e.ref) { if (!video) null else if (drive is DiscoPc) e.ref else try {
            // qui si suona davvero: testa e coda partono mentre mpv si avvia (solo il visore: mai in uriFor)
            drive.streamUri(e)?.first?.also { com.the151universe.storage.LocalStream.scaldaUri(it) }
        } catch (_: Exception) { null } }
        // la tela di mpv sta sopra a tutto (finestra X): sotto la testata, anche quando c'è la riga della data
        val sopra = if (giudica != null && giudicaQui && rigaData && dataEDubbio?.second != null) 88.dp else 64.dp
        if (video && sorgente != null && !uscendo) Box(Modifier.fillMaxSize().padding(start = 70.dp, end = 70.dp, top = sopra, bottom = 64.dp)) {
            // sotto il lettore: l'anteprima e «Starting…» finché mpv non ha il primo fotogramma (prima, nero muto)
            img?.let { Image(it, e.name, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
            // se mpv non parte lo dice (prima «Starting…» per sempre «the videos are still not playing»)
            var rotto by remember(e.ref) { mutableStateOf<String?>(null) }
            // il motivo di mpv resta nel registro (Lettore), qui una frase
            Text(if (rotto != null) "This video can't play here. More › Open with… plays it outside the app." else "Starting…",
                Modifier.align(Alignment.Center).clip(Forme.taglio).background(Tinte.velo60).padding(horizontal = Spazi.medio, vertical = Spazi.stretto),
                color = if (rotto != null) Tinte.ink else Tinte.inkMuted, fontFamily = if (rotto != null) Caratteri.garamond else Caratteri.mono, fontSize = if (rotto != null) Testo.title else Testo.meta)
            LettoreVideo(sorgente, { VisoreVideo.mpv = it }, visore = true, rotto = { rotto = it })
        } else img?.let {
            // girata di lato, la foto deve stare ancora tutta nel riquadro: il rapporto fra le due misure «adatta»
            val k = if (giro % 180f == 0f || riquadro.width == 0) 1f else {
                val bw = riquadro.width.toFloat(); val bh = riquadro.height.toFloat(); val iw = it.width.toFloat(); val ih = it.height.toFloat()
                minOf(bw / ih, bh / iw) / minOf(bw / iw, bh / ih)
            }
            Image(it, e.name, Modifier.fillMaxSize().padding(horizontal = 70.dp, vertical = 64.dp).onSizeChanged { riquadro = it }
                .onPointerEvent(androidx.compose.ui.input.pointer.PointerEventType.Scroll) { ev ->
                    val d = ev.changes.first().scrollDelta.y
                    if (ev.keyboardModifiers.isCtrlPressed) { zoom = (zoom * if (d < 0) 1.25f else 0.8f).coerceIn(1f, 8f); if (zoom == 1f) spost = androidx.compose.ui.geometry.Offset.Zero }
                    else if (zoom == 1f) { if (d > 0) { if (i < voci.lastIndex) vai(i + 1) else dopo?.invoke() } else if (d < 0) { if (i > 0) vai(i - 1) else prima?.invoke() } }
                }
                .pointerInput(e.ref) { detectDragGestures { c, drag -> if (zoom > 1f) { c.consume(); spost += drag } } }
                .pointerInput(e.ref) { detectTapGestures(onTap = { comandi = !comandi }, onDoubleTap = { if (zoom > 1f) { zoom = 1f; spost = androidx.compose.ui.geometry.Offset.Zero } else zoom = 2.5f }) }
                .graphicsLayer { scaleX = zoom * k; scaleY = zoom * k; translationX = spost.x; translationY = spost.y; rotationZ = giro },
                contentScale = ContentScale.Fit)
        }
        // niente «Loading…» nudo: la parola arriva solo se l'attesa dura più di 400 ms
        val lenta by produceState(false, e.ref, img == null) { value = false; if (img == null) { kotlinx.coroutines.delay(Moto.PAROLA_DI_ATTESA); value = true } }
        if (!video && img == null && lenta) Text("Loading the photo…", Modifier.align(Alignment.Center), color = Tinte.inkMuted, fontFamily = Caratteri.mono, fontSize = Testo.meta)
        if (video && sorgente == null) Text("This video can't be played here.", Modifier.align(Alignment.Center), color = Tinte.inkMuted, style = Testo.prosa)
        if (comandi) {
            // in alto: nome e posizione, stella e ruota come la barra del telefono
            // l'icona vera per chiudere (col suo nome dopo 500 ms), tutti i bottoni in alto alti 40 con
            // icona ed etichetta; le chip in oro (un avviso, non un errore: il vermiglio è dell'errata)
            Row(Modifier.fillMaxWidth().align(Alignment.TopStart).background(Tinte.velo90).padding(horizontal = Spazi.largo, vertical = Spazi.piccolo), verticalAlignment = Alignment.CenterVertically) {
                Bottone("", "ic_close", aiuto = "Close (Esc)") { chiudi() }
                Spacer(Modifier.width(Spazi.largo))
                Column(Modifier.weight(1f)) {
                    // il titolo è la data, come sul telefono ([Giudizio.dataDetta]); il nome scende nella
                    // riga sotto. Finché la legge non risponde, il nome (mai una data inventata dall'orologio del file)
                    Text(data ?: e.name, fontFamily = Caratteri.archivo, fontWeight = FontWeight.Medium, fontSize = Testo.title, color = Tinte.ink, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.MiddleEllipsis)
                    // la posizione nella fila resta leggibile alle prove anche quando la riga non la scrive più («1 of 1»)
                    Row(Modifier.testTag("visore ${i + 1} of ${voci.size}"), verticalAlignment = Alignment.CenterVertically) {
                        // #cl12 lotto D: se LOOK-ALIKE o LIVE sono già tutta la fila, il conto lo dicono loro ([Scritte.contoFila])
                        val fila = com.the151universe.storage.Scritte.contoFila(i + 1, voci.size, listOfNotNull(simile?.second, viva?.second))
                        val conti = listOfNotNull(fila, if (e.size >= 0) misura(e.size) else null).joinToString(" · ")
                        Text(conti + (if (data != null && conti.isNotEmpty()) " · " else ""),
                            fontFamily = Caratteri.mono, fontSize = Testo.meta, color = Tinte.inkMuted, maxLines = 1)
                        // il nome tecnico, un pezzo a sé (si accorcia lui nel mezzo, mai il conto)
                        if (data != null) Text(e.name, fontFamily = Caratteri.mono, fontSize = Testo.meta, color = Tinte.inkMuted, maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.MiddleEllipsis, modifier = Modifier.weight(1f, fill = false))
                        // simili una dopo l'altra, dette: «LOOK-ALIKE 1 of 2» (e la cartella, se sta altrove)
                        simile?.let { (k, n, dove) -> Text("LOOK-ALIKE $k of $n" + (dove?.let { " · in $it" } ?: ""), Modifier.padding(start = Spazi.medio).clip(Forme.taglio)
                            .background(Tinte.oro).padding(horizontal = Spazi.piccolo - 2.dp, vertical = 1.dp), fontFamily = Caratteri.mono, fontSize = Testo.meta, color = Tinte.onHue(Tinte.oro), maxLines = 1) }
                        viva?.let { (k, n) -> Text("LIVE $k of $n", Modifier.padding(start = Spazi.medio).clip(Forme.taglio)
                            .background(Tinte.oro).padding(horizontal = Spazi.piccolo - 2.dp, vertical = 1.dp), fontFamily = Caratteri.mono, fontSize = Testo.meta, color = Tinte.onHue(Tinte.oro), maxLines = 1) }
                        // i tre tasti, per ultimi: in una finestra stretta si accorciano loro, mai la data
                        if (giudica != null && giudicaQui) Text("   ·   A keep · S star · D delete · M move · F folder · Q back", Modifier.weight(1f, fill = false), fontFamily = Caratteri.mono, fontSize = Testo.meta,
                            color = Tinte.inkMuted, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    }
                    // «date?» detto a parole e col gesto («What the fuck is this?»); solo quando la data è un'ipotesi
                    if (giudica != null && giudicaQui && rigaData) dataEDubbio?.second?.let { p -> Text("T or click = fix date  ·  $p", Modifier.padding(top = Spazi.minimo).clip(Forme.taglio)
                        .background(Tinte.oro).clickableSemplice { sistema = true }.padding(horizontal = Spazi.piccolo - 2.dp, vertical = 1.dp),
                        fontFamily = Caratteri.mono, fontSize = Testo.meta, color = Tinte.onHueDark, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) }
                }
                // KEEP (A) accanto alla stella (S), in alto: la barra in basso del telefono resta com'è
                giudica?.takeIf { giudicaQui }?.let { gd ->
                    // KEPT si clicca per togliere la ✓ messa per sbaglio, come tenere premuto Kept sul telefono
                    if (visto) Bottone("KEPT", "ic_check", acceso = true, aiuto = "Remove the keep mark") { gd('U') }
                    else Bottone("KEEP", "ic_check", aiuto = "Keep (A)") { gd('A') }
                    Spacer(Modifier.width(Spazi.piccolo))
                }
                // null: una copia aperta da un'email o da un archivio (Dentro.kt), niente stella né cestino
                // una parola per funzione, quella del telefono: «Favourite» (prima STAR / STARRED)
                stella?.let { s -> Bottone("FAVOURITE", if (stellata) "ic_star" else "ic_star_border", acceso = stellata, aiuto = if (stellata) "Remove from favourites (S)" else "Add to favourites (S)") { s() }; Spacer(Modifier.width(Spazi.piccolo)) }
                if (!video) { Bottone("ROTATE", "ic_rotate") { giro = (giro + 90f) % 360f }; Spacer(Modifier.width(Spazi.piccolo)) }
                if (video) {
                    // i comandi del video a schermo, come la barra del telefono (pBack · pToggle · pFwd): non solo tastiera
                    Bottone("−10s", "ic_back10") { VisoreVideo.salta(-10) }; Spacer(Modifier.width(Spazi.piccolo))
                    Bottone(if (VisoreVideo.inPausa) "PLAY" else "PAUSE", if (VisoreVideo.inPausa) "ic_play" else "ic_pause") { VisoreVideo.pausa() }; Spacer(Modifier.width(Spazi.piccolo))
                    Bottone("+10s", "ic_fwd10") { VisoreVideo.salta(10) }; Spacer(Modifier.width(Spazi.piccolo))
                    Bottone(if (intero.acceso) "EXIT FULL SCREEN" else "FULL SCREEN", "ic_fullscreen") { intero.metti(!intero.acceso) }; Spacer(Modifier.width(Spazi.piccolo))
                }
            }
            // in basso la stessa barra del telefono: Download o Upload · Delete · Info · More
            Row(Modifier.fillMaxWidth().align(Alignment.BottomStart).background(Tinte.velo90).padding(horizontal = Spazi.largo, vertical = Spazi.piccolo),
                horizontalArrangement = Arrangement.spacedBy(Spazi.piccolo, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
                val su = azioni.firstOrNull { it.label == "Download" || it.label.startsWith("Upload") }
                val info = azioni.firstOrNull { it.label == "Info" }
                val condividi = azioni.firstOrNull { it.label == "Share" }
                val altre = azioni.filter { it !== su && it !== info && it !== condividi && !it.label.endsWith("trash") }
                // Share · Upload/Download · Delete · Info · More, l'ordine del telefono
                condividi?.let { v -> Bottone("SHARE", "ic_share") { v.onClick() } }
                su?.let { v -> Bottone(if (v.label == "Download") "DOWNLOAD" else "UPLOAD", if (v.label == "Download") "ic_download" else "ic_upload") { v.onClick() } }
                cestina?.let { c -> Bottone("DELETE", "ic_delete") { c() } }
                info?.let { v -> Bottone("INFO", "ic_info") { v.onClick() } }
                // null = una copia aperta da un'email o da un archivio: la sua data non è di nessuno
                if (stella != null && giudicaQui) Bottone("FIX DATE", "ic_today", aiuto = "Fix date (T)") { sistema = true } // #88nd
                if (altre.isNotEmpty()) Box {
                    var aperto by remember { mutableStateOf(false) }
                    Bottone("MORE", "ic_more") { aperto = true }
                    androidx.compose.material3.DropdownMenu(aperto, { aperto = false }, containerColor = Tinte.raised, shape = Forme.taglio) {
                        for (v in altre) androidx.compose.material3.DropdownMenuItem(text = { Text(v.label, color = Tinte.ink, fontFamily = Caratteri.archivo, fontSize = Testo.label) }, onClick = { aperto = false; v.onClick() }, modifier = Modifier.mano())
                    }
                }
            }
            (nota ?: avviso)?.let { Row(Modifier.align(Alignment.BottomCenter).padding(bottom = 64.dp).clip(Forme.taglio).background(Tinte.velo90).padding(horizontal = Spazi.largo, vertical = Spazi.piccolo), verticalAlignment = Alignment.CenterVertically) {
                Text(it, color = Tinte.ink, fontFamily = Caratteri.archivo, fontSize = Testo.label)
                // UNDO è un'azione, inchiostro
                if (nota == null) annulla?.let { u -> Text("UNDO", Modifier.padding(start = Spazi.medio).clickableSemplice(u), fontFamily = Caratteri.condensed, fontWeight = FontWeight.Bold, fontSize = Testo.label, letterSpacing = Testo.passo, color = Tinte.ink) }
            } }
            // le frecce vere (24 dentro un cerchio di 44 velato) al posto dei glifi da 48 sp
            if (i > 0 || prima != null) Freccia("ic_chevron_left", "Previous", "Previous (←)", Modifier.align(Alignment.CenterStart)) { if (i > 0) vai(i - 1) else prima?.invoke() }
            if (i < voci.lastIndex || dopo != null) Freccia("ic_chevron_right", "Next", "Next (→)", Modifier.align(Alignment.CenterEnd)) { if (i < voci.lastIndex) vai(i + 1) else dopo?.invoke() }
        }
    }
    if (sistema) SistemaData(drive, e, chiudi = { sistema = false }) { msg -> sistema = false; nota = msg }
}

private fun Modifier.clickableSemplice(f: () -> Unit) = this.premi(onClick = f)

/** La freccia del visore: 24 dentro un cerchio di 44 velato, col suo nome dopo 500 ms; sotto il mouse il cerchio si scurisce. */
@Composable
private fun Freccia(icona: String, nome: String, aiuto: String, modifier: Modifier, tocca: () -> Unit) {
    val h = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val sopra by h.collectIsHoveredAsState()
    val fondo by androidx.compose.animation.animateColorAsState(if (sopra) Tinte.velo90 else Tinte.velo60, Moto.corto())
    Suggerimento(aiuto, modifier.padding(Spazi.medio)) {
        Box(Modifier.size(44.dp).clip(androidx.compose.foundation.shape.CircleShape).background(fondo).hoverable(h).clickableSemplice(tocca)
            .semantics { contentDescription = nome }, contentAlignment = Alignment.Center) {
            Icon(Icone[icona], null, tint = Tinte.ink, modifier = Modifier.size(24.dp))
        }
    }
}

/**
 * Il video a tutto schermo (C37), come «pFull» del telefono (MediaActivity.fullscreen): la FINESTRA va a tutto
 * schermo e l'app toglie intestazione, lato, briciole e barra in fondo, così il visore la riempie. Lo stesso bottone o
 * Esc tornano come prima; lasciare il video (una foto, il visore chiuso) esce da solo, come `stopVideo` del telefono.
 * La tela del video non cambia: SwingPanel misura il suo posto come sempre, il posto è solo più grande.
 */
class SchermoIntero {
    var acceso by mutableStateOf(false); private set
    /** Chi porta davvero la finestra a tutto schermo e indietro (`finestra` in Main.kt); nelle prove nessuno. */
    var finestra: ((Boolean) -> Unit)? = null

    fun metti(su: Boolean) { if (su != acceso) { acceso = su; finestra?.invoke(su) } }

    /** La finestra è uscita dal tutto schermo da sé (il gestore delle finestre): solo lo stato, niente da rifare. */
    fun uscita() { acceso = false }
}

/** Il tutto schermo della finestra; senza finestra vera (le prove) uno suo, che cambia solo l'app. */
val LocalSchermoIntero = staticCompositionLocalOf { SchermoIntero() }

/**
 * Il lettore del video aperto nel visore: lo comandano i tasti della vista (Spazio, ↑/↓, CloudPane) e i bottoni a
 * schermo del visore (PLAY/PAUSE, −10s/+10s, come pBack/pToggle/pFwd del telefono). Una strada sola per tutti e due.
 */
object VisoreVideo {
    @Volatile var mpv: Mpv? = null
    /** Lo dice mpv (proprietà «pause»), così il bottone non mente se la pausa arriva da Spazio o dalla barra di mpv. */
    var inPausa by mutableStateOf(false)
    /** Nelle prove: chi riceve i comandi al posto di mpv (senza finestra vera mpv non c'è). */
    internal var finto: ((String) -> Unit)? = null

    fun pausa() { finto?.let { it("pausa"); return }; mpv?.pausa() }
    fun salta(s: Int) { finto?.let { it("salta $s"); return }; mpv?.salta(s) }
}

/** GIF e WebP animate nel visore del PC: i fotogrammi letti da Skia (Codec), con la loro durata. */
object Animata {
    fun forse(nome: String) = nome.endsWith(".gif", true) || nome.endsWith(".webp", true)
    /** null = non è animata (o non si legge): resta la foto ferma. Massimo 400 fotogrammi e 2048 px. */
    fun fotogrammi(drive: CloudDrive, e: CloudEntry): List<Pair<ImageBitmap, Int>>? = try {
        val byte = if (drive is DiscoPc) java.io.File(e.ref).readBytes() else drive.open(e).use { it.readBytes() }
        val c = org.jetbrains.skia.Codec.makeFromData(org.jetbrains.skia.Data.makeFromBytes(byte))
        if (c.frameCount < 2 || c.frameCount > 400 || maxOf(c.width, c.height) > 2048) null
        else (0 until c.frameCount).map { i ->
            val b = org.jetbrains.skia.Bitmap().apply { allocPixels(c.imageInfo) }
            c.readPixels(b, i)
            org.jetbrains.skia.Image.makeFromBitmap(b).toComposeImageBitmap() to (c.framesInfo[i].duration.takeIf { it > 10 } ?: 100)
        }
    } catch (_: Throwable) { null }
}

/** T nel visore = Fix date (prima F); il visore aperto mette qui il suo gesto. */
object VisoreTasti { @Volatile var fixDate: (() -> Unit)? = null }
