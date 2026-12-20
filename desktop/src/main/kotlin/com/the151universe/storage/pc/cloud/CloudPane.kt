package com.the151universe.storage.pc

import com.the151universe.storage.Chiavi
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.ContextMenuItem
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.the151universe.storage.CloudDrive
import com.the151universe.storage.CloudEntry
import com.the151universe.storage.Livelli
import com.the151universe.storage.Tipi
import com.the151universe.storage.TrashItem
import com.the151universe.storage.Trashes
import com.the151universe.storage.mimePerNome
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlinx.coroutines.flow.first
import java.util.Locale
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.awtTransferable
import androidx.compose.foundation.draganddrop.dragAndDropTarget

/**
 * un gesto del
 * giudice (A tieni · S stella · D cestino · M sposta) da disfare. [disfa] lavora fuori dal filo dello schermo e dice com'è
 * andata; [visore] = fatto nel visore (si riapre lì), se no il fuoco torna sulla voce; [mucchio] = il mucchio di Random.
 */
class Gesto(val foto: CloudEntry, val visore: Boolean, val mucchio: Int)

@OptIn(ExperimentalComposeUiApi::class, ExperimentalFoundationApi::class)
@Composable
fun CloudPane(c: Collegamento, iniziale: String = "") {
    val drive: CloudDrive = remember(c) { c.apri() }
    Pannello(drive, c.label.ifBlank { c.host }.uppercase(Locale.ROOT), null, iniziale)
}

/** «This PC»: le cartelle del computer nella stessa finestra del Cloud, coi suoi gesti (come «Phone» sul telefono). */
@Composable
fun QuestoPc(iniziale: String = "") {
    val d = remember { DiscoPc(File(System.getProperty("user.home"))) }
    CompositionLocalProvider(LocalTono provides TonoPc) { Pannello(d, "HOME", d, iniziale) }
}

/** Media o Docs del PC: le foto e i video (o i documenti) delle cartelle dell'utente, come sul telefono («A»). */
@Composable
fun RaccoltaPc(kind: String, iniziale: String = "") {
    val d = remember { DiscoPc(File(System.getProperty("user.home"))) }
    val r = remember(kind) { Raccolta(kind) }
    CompositionLocalProvider(LocalTono provides if (kind == "media") TonoMedia else TonoDocs) {
        Pannello(d, if (kind == "media") "MEDIA" else "DOCS", d, iniziale, r)
    }
}

/** La finestra di un posto: il cloud ([disco] null) o le cartelle del PC ([disco]). */
@OptIn(ExperimentalComposeUiApi::class, ExperimentalFoundationApi::class)
@Composable
fun Pannello(drive: CloudDrive, radice: String, disco: DiscoPc?, iniziale0: String, raccolta: Raccolta? = null) {
    // «cartella#3» (le foto delle prove): la cartella, poi la quarta foto nel visore
    val iniziale = iniziale0.substringBefore('#')
    val apriN = iniziale0.substringAfter('#', "").toIntOrNull()
    var dopoF by remember { mutableStateOf(false) }
    val radiceRef = if (raccolta != null) "r:" + raccolta.kind else drive.rootRef
    var pila by remember { mutableStateOf(listOf(Triple(radiceRef, "", radice))) }
    // Media/Docs: tutti i file letti una volta per giro, l'album scelto ("" = tutti)
    // ordine e vista ricordati per posto, come sul telefono; Media e Docs partono dai più nuovi
    val posto = raccolta?.kind ?: if (disco != null) "pc" else "cloud"
    val riscaldo = LocalRiscaldo.current
    // tornando su un posto, l'ultima lista vista subito (poi si rilegge dietro): prima «…» a ogni linguetta
    var tutto by remember { mutableStateOf(UltimeListe.tutto[posto] ?: emptyList()) }
    var album by remember { mutableStateOf("") }
    var voci by remember { mutableStateOf<List<CloudEntry>?>(UltimeListe.voci["$posto|$radiceRef|"]) }
    // l'errore vero, tradotto a schermo da Parole.errore nel foglietto d'errata (mai più e.message nudo)
    var errore by remember { mutableStateOf<Throwable?>(null) }
    val ricordata = remember(posto) { Casa.vista(posto) }
    fun ricordato(n: String?, scelte: List<Ordine>) = n?.let { x -> Ordine.entries.firstOrNull { it.name == x } }?.takeIf { it in scelte }
    // Media e Docs: un ordine solo; Cloud e This PC: uno per livello, «ALTRO» è il ricordo di prima
    var ordineSolo by remember { mutableStateOf(ricordato(ricordata.first, Ordine.scelte(posto == "media")) ?: if (raccolta != null) Ordine.Newest else Ordine.AZ) }
    var ordiniLivello by remember(posto) { mutableStateOf(mapOf<Livelli.Livello, Ordine>()) }
    var lato by remember { mutableStateOf(ricordata.second ?: 170) }   // 0 = elenco, poi foto grandi, medie, piccole
    // il livello della cartella aperta, dalle sue voci; mentre si legge resta quello di prima (il bottone non salta)
    val perLivello = raccolta == null
    val livelloTenuto = remember { arrayOf(Livelli.Livello.ALTRO) }
    val livello = remember(voci) { voci?.let { v -> Livelli.di(v.filter { !Speciali.eTitolo(it) }, { it.isDir }, { Tipi.isMedia(it.name) }, { it.name }) }?.also { livelloTenuto[0] = it } ?: livelloTenuto[0] }
    // nel Cloud A–Z in ogni cartella, anche di foto ([Livelli.scelteCloud]); i file numerati («1. Suono…») A–Z di base
    val scelteLivello = if (posto == "cloud") Livelli.scelteCloud(livello).map { Ordine.entries[it] } else Ordine.scelte(livello)
    val numerata = remember(voci) { posto == "cloud" && voci?.let { v -> Livelli.numerati(v.filter { !Speciali.eTitolo(it) }.map { it.name }) } == true }
    val ricordatoLivello = remember(posto, livello, numerata) { if (numerata) Ordine.AZ else ricordato(if (livello == Livelli.Livello.ALTRO) ricordata.first else Casa.vista(posto + livello.chiave).first, scelteLivello) ?: Ordine.base(livello) }
    val ordine: Ordine = if (!perLivello) ordineSolo else ordiniLivello[livello] ?: ricordatoLivello
    val scelteOrdine = if (perLivello) scelteLivello else Ordine.scelte(posto == "media")
    fun scegliOrdine(o: Ordine) { if (perLivello) ordiniLivello = ordiniLivello + (livello to o) else ordineSolo = o }
    // #cl12 Whole library ha il suo ordine, Newest ↔ Oldest, ricordato come sul telefono («cloud/all»)
    var ordineTutta by remember { mutableStateOf(if (Casa.vista("cloud/all").first == Ordine.Oldest.name) Ordine.Oldest else Ordine.Newest) }
    LaunchedEffect(ordine, lato, livello) { withContext(Dispatchers.IO) {
        if (perLivello && livello != Livelli.Livello.ALTRO) Casa.salvaVista(posto + livello.chiave, ordine.name, lato)
        val altro = if (!perLivello) ordine else ordiniLivello[Livelli.Livello.ALTRO] ?: ricordato(ricordata.first, Ordine.scelte(Livelli.Livello.ALTRO)) ?: Ordine.AZ
        Casa.salvaVista(posto, altro.name, lato)
    } }
    var avviso by remember { mutableStateOf<String?>(null) }
    var giro by remember { mutableStateOf(0) }
    var cestinati by remember { mutableStateOf<Map<String, TrashItem>>(emptyMap()) }
    var purga by remember { mutableStateOf<List<CloudEntry>?>(null) }     // «Delete forever?» sulle voci del cestino
    var nuova by remember { mutableStateOf(false) }                          // «New folder»
    var apriCon by remember { mutableStateOf<CloudEntry?>(null) }
    var documento by remember { mutableStateOf<CloudEntry?>(null) }
    // i file tirati fuori dal documento (allegati, voci d'archivio) aperti uno sopra l'altro; Esc chiude il più in alto
    val dentro = remember { mutableStateListOf<java.io.File>() }
    var caricamenti by remember { mutableStateOf(false) }
    var foglio by remember { mutableStateOf<List<CloudEntry>?>(null) }         // il foglio «Upload»                     // la lista dei caricamenti          // il documento aperto dentro l'app            // «Open with…»: la scelta del programma
    var annulla by remember { mutableStateOf<(() -> Unit)?>(null) }          // «Undo» per 8 s dopo il cestino, come sul telefono
    // 8 s veri (l'orologio del muro, non quello del disegno), contati sul filo dello schermo
    LaunchedEffect(annulla) { if (annulla != null) { val fine = System.currentTimeMillis() + 8000; while (System.currentTimeMillis() < fine) kotlinx.coroutines.delay(250); annulla = null } }
    var rinomina by remember { mutableStateOf<CloudEntry?>(null) }
    var tieni by remember { mutableStateOf<CloudEntry?>(null) }             // «Keep on this PC»: la cartella che sta scendendo
    var collega by remember { mutableStateOf<Pair<CloudDrive, File>?>(null) }  // #cl12 (voce 25) «Link to cloud» da This PC
    var tieniDopo by remember { mutableStateOf(listOf<CloudEntry>()) }      // le altre scelte, una dopo l'altra
    var trasporta by remember { mutableStateOf<Pair<List<CloudEntry>, Boolean>?>(null) } // (voci, copia)
    var info by remember { mutableStateOf<Pair<CloudEntry, String?>?>(null) }
    var guarda by remember { mutableStateOf<Int?>(null) } // la foto aperta nel visore, nella lista [visibili]
    // #fd06 («if the last movement was the right arrow and then I delete something I should be moved to the right»):
    // l'ultima freccia del visore; true = ←, e dopo un cestino si va alla foto prima
    var indietro by remember { mutableStateOf(false) }
    // Random è un mucchio FISSO (~20 + i loro gruppi, [MazzoRandom]): un giudizio non rimescola;
    // [pescata] = quale mucchio si guarda (avanti, indietro, MORE AT RANDOM, mucchio finito in Sort mode)
    var pescata by remember { mutableStateOf(if (MazzoRandom.drive == drive.label) MazzoRandom.mostrato.coerceAtLeast(0) else 0) }
    // il visore resta aperto mentre arrivano le 20 nuove (la fila vuota per un attimo non lo chiude)
    var attendoMucchio by remember { mutableStateOf(false) }
    var fixDate by remember { mutableStateOf(false) }   // #fd06 il foglio «Fix dates» della cartella
    // [cerco] = la voce da trovare
    // nella cartella appena aperta (scelta e portata a schermo: [mostra], col giro per rifarlo sulla stessa); [ritorno] =
    // (la vista lasciata, la foto) per riaprirci il visore tornando indietro (Backspace o le briciole)
    var cerco by remember { mutableStateOf<CloudEntry?>(null) }
    var mostra by remember { mutableStateOf<Pair<String, Int>?>(null) }
    var ritorno by remember { mutableStateOf<Pair<String, String>?>(null) }
    var dalTelefono by remember { mutableStateOf<File?>(null) }   // #sm06 «FROM THE PHONE» in This PC: dove nascono le tre cartelle
    var togliGiu by remember { mutableStateOf(false) }  // #fd06 «Remove download?»
    // #q4ns sposta/copia a schermo subito: chi parte (ref) esce dalla lista, le copie che arrivano qui ci sono già (cartella → voce)
    var partiti by remember { mutableStateOf(setOf<String>()) }
    var arrivi by remember { mutableStateOf(listOf<Pair<String, CloudEntry>>()) }
    var viaggio by remember { mutableStateOf<String?>(null) }   // la riga in fondo mentre il lavoro va dietro
    var viaggi by remember { mutableStateOf(0) }
    var viaggiNumero by remember { mutableStateOf(0) }
    var scelti by remember { mutableStateOf(setOf<String>()) }
    var ancora by remember { mutableStateOf<String?>(null) }
    /** Selezione multipla accesa da una pressione lunga (come sul telefono): si spegne quando non resta niente di scelto. */
    var multipla by remember { mutableStateOf(false) }
    // ogni voce col suo fuoco; presa dalle frecce
    // diventa la scelta (A/S/D/F/M/Canc agiscono su di lei); [contenitore] = il fuoco è sul pannello (dopo un clic),
    // [fuocoSu] = la voce che deve prendere il fuoco appena c'è (la dopo una giudicata)
    val fuochi = remember { Fuochi { r -> if (!multipla) { scelti = setOf(r); ancora = r } } }
    var contenitore by remember { mutableStateOf(false) }
    var fuocoSu by remember { mutableStateOf<String?>(null) }
    var rivedi by remember { mutableStateOf<Gesto?>(null) }   // #so08 la foto del gesto disfatto, da rimettere a schermo appena la vista la riha
    // trascinare nel vuoto disegna un riquadro e sceglie ciò che tocca (sul telefono: tieni e scorri, DragSelect.kt)
    val banda = remember { Banda() }
    banda.scegli = { refs -> if (refs.isNotEmpty()) multipla = true; scelti = refs }
    LaunchedEffect(scelti) { if (scelti.isEmpty()) multipla = false }
    var cerca by remember { mutableStateOf("") }
    var scrivendo by remember { mutableStateOf(false) }   // #q4ns la casella «Search this folder» ha il fuoco: M è una lettera
    // nel Cloud si cerca di
    // base in TUTTO il cloud (la lista del PC, come il telefono), coi risultati raccolti sotto la LORO cartella; da una
    // cartella vera «ONLY THIS FOLDER» cerca solo lì. Il vecchio EVERYWHERE (un doppione) resta solo a This PC.
    var soloQui by remember { mutableStateOf(false) }
    val stelle = if (disco != null) Casa.stellePc else Casa.stelle
    val stellaDi: (CloudEntry) -> String = { e -> CatenaPc.stellaDi(e, disco != null) }
    // la lista di tutto il cloud (Random, Oggi, Doppioni): pronta subito se fresca, se no la fa il PC in sottofondo
    var lista by remember { mutableStateOf(com.the151universe.storage.Index.available) }
    var listaPasso by remember { mutableStateOf<String?>(null) }
    var doppioni by remember { mutableStateOf(false) }
    var simili by remember { mutableStateOf(false) }
    var giornoChiave by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val fuoco = remember { FocusRequester() }
    // aperta col doppio clic, il fuoco
    // restava sulla sua tessera; in Sort mode A la toglie dalla griglia e il fuoco spariva con lei (tasti a nessuno).
    // Aperto il visore, e a ogni foto, il fuoco torna al pannello che legge i tasti.
    LaunchedEffect(guarda) { if (guarda != null) try { fuoco.requestFocus() } catch (_: Exception) {} }
    val finestra = LocalWindowInfo.current
    val densita = LocalDensity.current
    // le stelle messe altrove (telefono) arrivano all'apertura del Cloud
    LaunchedEffect(drive) { if (disco == null && withContext(Dispatchers.IO) { stelle.allinea(drive) }) giro++ }
    // le date sistemate altrove (telefono, un altro PC) arrivano all'apertura e poi ogni minuto
    LaunchedEffect(drive) { if (disco == null) while (true) { withContext(Dispatchers.IO) { try { Casa.date.allinea(drive) } catch (_: Exception) {} }
        // le date lette dentro i file da un altro apparecchio (o dalla passata della flotta), ogni mezz'ora
        if (withContext(Dispatchers.IO) { try { com.the151universe.storage.CloudList.allineaDentroSeServe(Lista.casa, drive) } catch (_: Exception) { 0 } } > 0) DateVive.giro++
        kotlinx.coroutines.delay(60_000) } }
    // #so05 passo 2: i «visti» (A) e le stelle messi sul telefono arrivano all'apertura e poi ogni minuto
    LaunchedEffect(drive) { if (disco == null) while (true) {
        val cambi = withContext(Dispatchers.IO) { try { Giudice.visti.allinea(drive) or stelle.allinea(drive) } catch (_: Exception) { false } } or
            // ciò che un altro apparecchio ha messo nel cestino del cloud dopo la lista di qui sparisce anche qui
            withContext(Dispatchers.IO) { try { com.the151universe.storage.CloudState.dalCestino(Lista.casa, drive) } catch (_: Exception) { false } }
        if (cambi) giro++
        kotlinx.coroutines.delay(60_000)
    } }
    // i file arrivati nel cloud dal PC: la cartella aperta si rilegge
    LaunchedEffect(Carica.arrivati) { if (disco == null && Carica.arrivati > 0) giro++ }
    LaunchedEffect(drive) {
        if (disco != null) return@LaunchedEffect // Random, Oggi, Doppioni: solo del cloud
        withContext(Dispatchers.IO) { Nube.accesa(drive) }
        val ok = withContext(Dispatchers.IO) {
            try { Lista.prepara(drive) { listaPasso = it } } catch (x: Exception) { System.err.println("lista: ${x.message}"); com.the151universe.storage.Index.available }
        }
        listaPasso = null; lista = ok
        // la colonna conta i Favourites come la vista: chi il cloud non ha più esce dal numero subito, non al primo clic
        if (ok && withContext(Dispatchers.IO) { com.the151universe.storage.Preferiti.verificaNuove(drive, stelle.tutte()) }) giro++
        // il file dei giorni di scatto e il giornale salgono a lista pronta, poi dopo ogni gesto (filo a parte)
        if (ok) withContext(Dispatchers.IO) { try { GiornalePc.giro(drive, forza = true) } catch (x: Exception) { System.err.println("giornale: ${x.message}") } }
        GiornalePc.usa(drive)
        // il travaso: le anteprime già fatte dal telefono scendono sul disco del PC, dietro
        if (ok) withContext(Dispatchers.IO) { Anteprime.portaCondivise(drive, com.the151universe.storage.Index.tuttiMedia().map { Lista.voce(drive, it.path) }) }
        // le cartelle tolte da Duplicates (anche dal telefono), rilette dal cloud
        if (ok) withContext(Dispatchers.IO) { com.the151universe.storage.Index.fuoriAdesso(com.the151universe.storage.FuoriDoppioni.leggi(Lista.casa, drive)) }
        // dove si giudica (la lista nel cloud, la stessa del telefono); assente = scritta dai ✓ allineati
        if (ok) withContext(Dispatchers.IO) { try { Giudice.visti.allinea(drive); com.the151universe.storage.DoveSiGiudica.leggi(Lista.casa, drive) { Giudice.visti.tutte().asSequence() } } catch (x: Exception) { System.err.println("dove si giudica: ${x.message}") } }
        doppioni = ok && withContext(Dispatchers.IO) { com.the151universe.storage.Index.hasDups(leggi = true) }
        simili = ok && withContext(Dispatchers.IO) { com.the151universe.storage.Index.hasSimilar(leggi = true) }
        if (pila.last().first in Speciali.FUNZIONI.map { it.first }) giro++
        if (ok && withContext(Dispatchers.IO) { Lista.doppioni(drive) { listaPasso = it } } != null) {
            listaPasso = null
            doppioni = withContext(Dispatchers.IO) { com.the151universe.storage.Index.hasDups(leggi = true) }
            simili = withContext(Dispatchers.IO) { com.the151universe.storage.Index.hasSimilar(leggi = true) }
            if (pila.last().first == Speciali.DUPS || pila.last().first == Speciali.SIMILAR) giro++
        }
        listaPasso = null
    }
    LaunchedEffect(iniziale) {
        // una cartella data all'avvio: le briciole dalla radice, come se ci si fosse entrati
        if (iniziale.startsWith("v:")) pila = listOf(Triple(drive.rootRef, "", radice), Triple(iniziale, "", Speciali.nome(iniziale)))
        else if (iniziale.isNotBlank()) withContext(Dispatchers.IO) {
            val pezzi = iniziale.trim('/').split('/')
            pila = listOf(Triple(drive.rootRef, "", radice)) + pezzi.indices.mapNotNull { i ->
                val rel = pezzi.take(i + 1).joinToString("/")
                drive.resolveDir(rel, false)?.let { Triple(it, rel, pezzi[i].uppercase(Locale.ROOT)) }
            }
        }
    }
    val (ref, percorso) = pila.last()
    LaunchedEffect(ref) { voci = UltimeListe.voci["$posto|$ref|$percorso"]; scelti = emptySet(); ancora = null; cerca = ""; soloQui = false; guarda = null; documento = null; dentro.clear(); fixDate = false; togliGiu = false 
        // entrando in una vista il fuoco sta sul pannello (la voce che l'aveva è sparita con la vista di prima):
        // i tasti arrivano sempre, e la prima freccia va alla scelta o alla prima voce
        if (!riscaldo) try { fuoco.requestFocus() } catch (_: Exception) {} }
    // arrivata la cartella (anche la lista ricordata, prima della rilettura), la foto è scelta e portata a schermo
    LaunchedEffect(ref, voci) { val c = cerco ?: return@LaunchedEffect; val v = voci ?: return@LaunchedEffect
        v.firstOrNull { it.ref == c.ref || (c.path.isNotEmpty() && it.path.trim('/') == c.path.trim('/')) }?.let { t ->
            cerco = null; scelti = setOf(t.ref); ancora = t.ref; mostra = t.ref to ((mostra?.second ?: 0) + 1)
            if (ModoPc.acceso && Giudice.giudicata(t)) avviso = "«${t.name}» is judged: Sort mode hides it here" } }
    LaunchedEffect(ref, giro) {
        errore = null
        try {
            voci = withContext(Dispatchers.IO) {
                when (ref) {
                    Speciali.FAVS -> if (disco != null) stelle.tutte().mapNotNull { drive.info(it.removePrefix(Chiavi.PC).trimEnd('/')) } else com.the151universe.storage.Preferiti.voci(drive, stelle.tutte()) // la lista del telefono, Machine compresa
                    Speciali.TRASH -> CestinoSistema.per(drive).list().also { l -> cestinati = l.associateBy { "t:" + it.id } }.map { Speciali.voceCestino(it) }
                    radiceRef -> if (raccolta != null) raccolta.leggi().also { tutto = it }.let { raccolta.voci(it, album, ordine) { e -> stelle.ha(stellaDi(e)) } } else drive.list(ref, percorso).filter { !com.the151universe.storage.Nascosti.fuoriVista(it.name) }
                    Speciali.CERCA -> if (disco != null) disco.cerca(percorso) else com.the151universe.storage.Index.search(Lista.casa, drive, percorso) ?: emptyList()
                    // #rd07 Random: il mucchio si pesca solo quando [pescata] cambia; un giro (giudizio, allinea, F5)
                    // RISOLVE lo stesso mucchio (le eliminate escono, le spostate si seguono), mai un rimescolo
                    Speciali.RANDOM -> {
                        MazzoRandom.cambiaCloud(drive.label)
                        val j = pescata.coerceIn(0, MazzoRandom.mucchi.size)
                        if (j == MazzoRandom.mucchi.size) com.the151universe.storage.Index.mucchio(MazzoRandom.QUANTE,
                            if (ModoPc.acceso) ({ x -> !Giudice.giudicataCloud(com.the151universe.storage.Index.prefix + x.path.trim('/')) }) else null)
                            .takeIf { it.isNotEmpty() }?.let { MazzoRandom.mucchi += it }   // lista non ancora pronta: niente mucchio vuoto in fila
                        if (j != MazzoRandom.mostrato && j < MazzoRandom.mucchi.size) { MazzoRandom.mostrato = j; MazzoRandom.fresco = true }
                        (MazzoRandom.mucchi.getOrNull(j) ?: emptyList()).mapNotNull { p -> com.the151universe.storage.Index.vivo(p)?.let { Lista.voce(drive, it) } }
                    }
                    Speciali.ALL -> Speciali.funzione(drive, ref, "", vecchie = ordineTutta == Ordine.Oldest)
                    in Speciali.FUNZIONI.map { it.first } -> {
                        if (giornoChiave.isEmpty()) giornoChiave = if (ref == Speciali.TODAY) com.the151universe.storage.Index.mmdd(java.util.Calendar.getInstance())
                            else com.the151universe.storage.Index.randomDay() ?: ""
                        Speciali.funzione(drive, ref, giornoChiave)
                    }
                    else -> drive.list(ref, percorso).filter { !com.the151universe.storage.Nascosti.fuoriVista(it.name) }
                }
            }
            if (album.isEmpty() && cerca.isBlank()) voci?.let { UltimeListe.voci["$posto|$ref|$percorso"] = it }
            // arrivate le 20 nuove, il visore riparte dalla prima (la «21ª» è la prima del mucchio nuovo)
            // tornando indietro di un mucchio, all'ultima foto (quella appena prima della prima di adesso)
            if (ref == Speciali.RANDOM && MazzoRandom.fresco) { MazzoRandom.fresco = false; attendoMucchio = false
                if (guarda != null) guarda = if (MazzoRandom.allaFine) Int.MAX_VALUE else 0; MazzoRandom.allaFine = false }   // MAX = l'ultima: il visore la riporta dentro la fila
            // la cartella appena letta conta anche la sua barra (niente seconda lettura del cloud)
            if (disco == null && raccolta == null && !ref.startsWith("v:") && ref != radiceRef) voci?.let { Giudice.memo.letta(percorso, it) }
            if (raccolta != null && ref == radiceRef) { UltimeListe.tutto[posto] = tutto; if (raccolta.kind == "media" && !riscaldo) withContext(Dispatchers.IO) { Anteprime.preparaTutte(drive, tutto.map { it.first }) } }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e // ricaricata (la lista è arrivata): non è un errore
        } catch (e: Exception) { System.err.println("151Storage: lettura di $percorso: $e"); errore = e; attendoMucchio = false }
        try { fuoco.requestFocus() } catch (_: Exception) {}
        // «cartella#3»: la vista d'avvio; dopo un F no (la cartella della foto si apriva col visore sulla 4ª)
        if (apriN != null && !dopoF && guarda == null && pila.size > 1) guarda = apriN
    }
    /** Le azioni su [l] (la voce [e] o la selezione): il menu del clic destro, la barra della selezione, il visore. */
    var menuPer: (CloudEntry, List<CloudEntry>) -> List<ContextMenuItem> = { _, _ -> emptyList() }
    // ciò che viene dalla lista (10 000 voci in Media) si rifà quando la lista cambia, non a ogni ricomposizione: prima
    // 4-6 giri sulle voci a ogni fotogramma che toccava il pannello, i blocchi da 20-60 ms all'apertura di Media
    // #sm06 Sort mode: le giudicate (✓ ★) escono dalla vista; A e S le fanno sparire (rifatta a ogni giudizio, [Giudice.giro])
    // Favourites fuori dal filtro come il cestino (le stelle SONO giudicate: filtrarle = vista sempre vuota)
    val smista = ModoPc.acceso && ref != Speciali.TRASH && ref != Speciali.FAVS
    val giroSmista = if (smista) Giudice.giro else 0
    /** questa vista sa cercare in tutto il cloud (il Cloud con la lista pronta; il cestino cerca in sé). */
    val cercaOvunque = disco == null && raccolta == null && lista && ref != Speciali.TRASH
    /** Una cartella vera (non la radice né una vista): qui ha senso «solo in questa cartella». */
    val cartellaQui = !ref.startsWith("v:") && ref != radiceRef
    val universale = cercaOvunque && cerca.isNotBlank() && !(soloQui && cartellaQui)
    // #cl12 lotto D: la ricerca ha toccato il tetto ([Index.TETTO_RICERCA]) → «500+ found», mai un 500 che sembra esatto
    var trovatiOltre by remember { mutableStateOf(false) }
    val trovati by produceState<List<CloudEntry>?>(null, cerca, universale, giro) {
        value = null
        if (!universale) return@produceState
        kotlinx.coroutines.delay(200)   // una parola, non ogni lettera
        val tetto = com.the151universe.storage.Index.TETTO_RICERCA
        val r = withContext(Dispatchers.IO) { try { com.the151universe.storage.Index.search(Lista.casa, drive, cerca.trim(), limit = tetto + 1) ?: emptyList() } catch (_: Exception) { emptyList() } }
        trovatiOltre = r.size > tetto
        value = trovatiPerCartella(r.take(tetto))
    }
    // anche la lista prima del filtro del Sort mode: il conto in basso separa la ricerca dal modo
    val coppiaMostrate: Pair<List<CloudEntry>, List<CloudEntry>> = remember(voci, cerca, ordine, ref, partiti, arrivi, smista, giroSmista, universale, trovati) { if (universale) (trovati ?: emptyList()).let { t ->
        t to ricontaTitoli(com.the151universe.storage.ModoSmista.filtra(t, { !it.isDir && Tipi.isMedia(it.name) && Giudice.giudicata(it) }, Speciali::eTitolo, smista)) } else (voci ?: emptyList()).let { v0 ->
        // ciò che sta partendo non c'è già più, le copie in arrivo qui ci sono già
        val qui = if (disco != null) ref else percorso.trim('/')
        val v = (if (partiti.isEmpty()) v0 else v0.filter { it.ref !in partiti }) + arrivi.filter { it.first == qui && raccolta == null && !ref.startsWith("v:") }.map { it.second }
        // in Media e Docs anche il nome dell'album, come la ricerca di Media del telefono («by name or album»)
        val f = if (cerca.isBlank()) v else v.filter { it.name.contains(cerca.trim(), ignoreCase = true) ||
            (raccolta != null && !Speciali.eTitolo(it) && raccolta.nomeAlbum(raccolta.albumDi(it)).contains(cerca.trim(), ignoreCase = true)) }
        val o = if (ref.startsWith("v:") || raccolta != null) f else ordina(f, ordine)
        o to ricontaTitoli(com.the151universe.storage.ModoSmista.filtra(o, { !it.isDir && Tipi.isMedia(it.name) && Giudice.giudicata(it) }, Speciali::eTitolo, smista))
    } }
    val mostrate: List<CloudEntry> = coppiaMostrate.second
    val perRef = remember(mostrate) { PerLista.di(mostrate, "perRef") { mostrate.associateBy { it.ref } } }
    /** Ciò che si può scegliere: i titoli dei gruppi (mesi, giorni, doppioni) no, come sul telefono. */
    val sceglibili = remember(mostrate) { PerLista.di(mostrate, "sceglibili") { mostrate.filter { !Speciali.eTitolo(it) } } }
    /** Un titolo di gruppo cliccato: sceglie (o toglie) tutto il suo gruppo, come il mese sul telefono. */
    fun gruppo(t: CloudEntry): List<String> {
        val i = mostrate.indexOfFirst { it.ref == t.ref && it.name == t.name }
        if (i < 0) return emptyList()
        return mostrate.drop(i + 1).takeWhile { !Speciali.eTitolo(it) }.map { it.ref }
    }
    /** Le foto e i video della vista, nell'ordine dello schermo: quelli fra cui si scorre nel visore. */
    fun visibili(): List<CloudEntry> = mostrate.filter { !it.isDir && !it.ref.startsWith("t:") && !it.ref.startsWith("q:") && !Speciali.eTitolo(it) && Tipi.isMedia(it.name) }
    /**
     * #jd06 la fila del visore: le foto della vista con le uguali e le simili subito dopo, una per volta a tutto schermo
     * («I much preferred when similar pictures were just one after the other»); quelle che la vista non ha
     * (Random, un'altra cartella) entrano come ospiti. ← → passano dall'una all'altra, A/S/D valgono per quella a schermo.
     */
    // la fila si rifà solo quando la vista cambia, non a ogni tasto
    val filaFatta = remember { arrayOfNulls<Any>(2) }
    fun filaNuova(): List<CloudEntry> {
        val v = visibili()
        if (disco != null || !lista) return v
        // le simili già giudicate non entrano come ospiti
        return try { com.the151universe.storage.Giudizio.inFila(v, { it.path.trim('/') },
            { x -> com.the151universe.storage.Index.vicini(x.path) },
            { p -> com.the151universe.storage.Index.entryFull(Lista.casa, drive, p) }).let { f -> if (smista) f.filter { !Giudice.giudicata(it) } else f } } catch (_: Exception) { v }
    }
    fun fila(): List<CloudEntry> {
        // D toglie la foto dallo schermo
        // subito, ma l'indice dei simili la dimentica un attimo dopo (CloudState.deleted, fuori dal filo dello schermo): la
        // fila rifatta in mezzo la rimetteva come ospite e restava così finché la vista non cambiava. Anche la versione di
        // CloudState fa rifare la fila.
        val chiave = listOf(System.identityHashCode(mostrate), lista, smista, giroSmista, disco == null, com.the151universe.storage.CloudState.version)
        @Suppress("UNCHECKED_CAST") if (filaFatta[0] == chiave) return filaFatta[1] as List<CloudEntry>
        return filaNuova().also { filaFatta[0] = chiave; filaFatta[1] = it }
    }
    // tornati sulla vista lasciata con F, il visore si riapre sulla stessa foto; lasciata per altre strade, si dimentica
    // [mostrate] di questo giro: appena cambiata la vista è ancora quella della cartella lasciata (le voci nuove arrivano
    // un giro dopo), e l'indice cercato lì apriva la foto sbagliata: si aspetta che lista e voci siano le stesse
    val vociDiQuesto = voci
    LaunchedEffect(ref, mostrate) { val (dove, foto) = ritorno ?: return@LaunchedEffect
        if (pila.none { it.first == dove }) { ritorno = null; return@LaunchedEffect }
        if (dove != ref || vociDiQuesto == null || vociDiQuesto !== voci) return@LaunchedEffect
        fila().indexOfFirst { it.ref == foto }.takeIf { it >= 0 }?.let { guarda = it; ritorno = null } }
    // disfatto un gesto, QUELLA foto di nuovo a schermo (nel visore se era lì, se no col fuoco) appena la vista la ha
    LaunchedEffect(rivedi, mostrate) { val g = rivedi ?: return@LaunchedEffect
        val f = g.foto
        fun eLei(x: CloudEntry) = x.ref == f.ref || (f.path.isNotEmpty() && x.path.trim('/') == f.path.trim('/'))
        if (g.visore) fila().indexOfFirst(::eLei).takeIf { it >= 0 }?.let { guarda = it; rivedi = null }
        else mostrate.firstOrNull(::eLei)?.let { x -> scelti = setOf(x.ref); ancora = x.ref; fuocoSu = x.ref; rivedi = null } }
    /** la cartella vera di [e] (il mese, dove sta davvero), con [e] scelta e a schermo; indietro si torna qui. */
    val allaCartella: (CloudEntry) -> Unit = { e ->
        val dir = if (disco != null) File(e.ref).parent else e.path.trim('/').substringBeforeLast('/', "")
        val qui = if (disco != null) ref else percorso.trim('/')
        when {
            dir == null || e.isDir || e.ref.startsWith("q:") || e.ref.startsWith("t:") || Speciali.eTitolo(e) -> {}
            // già nella sua cartella: il visore si chiude su di lei
            dir == qui && !ref.startsWith("v:") && ref != radiceRef && ref != Speciali.CERCA -> {
                guarda = null; scelti = setOf(e.ref); ancora = e.ref; mostra = e.ref to ((mostra?.second ?: 0) + 1) }
            else -> scope.launch {
                val r = if (disco != null) dir else if (dir.isEmpty()) drive.rootRef else withContext(Dispatchers.IO) { try { drive.resolveDir(dir, false) } catch (_: Exception) { null } }
                if (r == null) { avviso = "Couldn't open the folder of «${e.name}»"; return@launch }
                ritorno = ref to e.ref; cerco = e; dopoF = true
                pila = pila + Triple(r, dir, (if (dir.isEmpty()) radice else File(dir).name.uppercase(Locale.ROOT)))
            }
        }
    }
    // la voce che aspetta il fuoco (la dopo una giudicata, la foto appena chiusa) lo prende appena è a schermo
    LaunchedEffect(fuocoSu, mostrate, guarda) { val r = fuocoSu ?: return@LaunchedEffect
        if (guarda != null) return@LaunchedEffect
        androidx.compose.runtime.withFrameNanos { }
        if (fuochi.dai(r) || perRef[r] == null) fuocoSu = null }
    // #kb08 Q («back to the last page/place he was»): ogni posto visto va nella [Storia] (le foto sfogliate
    // no, il visore aperto sì), contato a cose ferme: F cambia briciole e visore in due giri, è un posto solo
    val fotoQui = guarda?.let { fila().getOrNull(it)?.ref }
    if (!riscaldo) LaunchedEffect(pila, album, fotoQui) { kotlinx.coroutines.delay(150); Storia.qui(Luogo(posto, pila, album, fotoQui)) }
    val richiesta = Storia.richiesta
    if (!riscaldo) LaunchedEffect(richiesta) { val r = richiesta?.takeIf { it.posto == posto } ?: return@LaunchedEffect
        Storia.presa(r)
        documento = null; dentro.clear()
        if (raccolta != null && album != r.album) { album = r.album; giro++ }
        // stessa vista: si apre o si chiude il visore (chiuso, il fuoco sulla foto appena vista, come Esc)
        if (r.pila == pila) { val vista = fotoQui; guarda = r.foto?.let { f -> fila().indexOfFirst { it.ref == f }.takeIf { it >= 0 } }; if (guarda == null && vista != null) fuocoSu = vista }
        else { guarda = null; ritorno = r.foto?.let { r.pila.last().first to it }; pila = r.pila }
    }
    val apri: (CloudEntry) -> Unit = { e ->
        when {
            e.ref.startsWith("q:") -> avviso = "«${e.name}» is still arriving"   // #q4ns una copia in viaggio
            e.ref.startsWith("t:") -> { multipla = true; scelti = if (e.ref in scelti) scelti - e.ref else scelti + e.ref } // come sul telefono: un tocco sceglie, poi Restore / Delete forever
            !e.isDir && Tipi.isMedia(e.name) -> guarda = fila().indexOfFirst { it.ref == e.ref }.takeIf { it >= 0 }
            e.isDir -> pila = pila + Triple(e.ref, e.path, e.name.uppercase(Locale.ROOT))
            // come i Docs del telefono: il documento si legge dentro l'app (PDF, Office, testo, audio)
            else -> { documento = e; if (raccolta != null || disco != null) Recenti.aperto(e.ref) }
        }
    }
    /** Su cosa agisce un gesto: la selezione se la voce ne fa parte, se no solo la voce. */
    fun bersaglio(e: CloudEntry): List<CloudEntry> = if (e.ref in scelti) scelti.mapNotNull { perRef[it] } else listOf(e)
    /** Una voce cambiata di posto o di nome: chi la mostrava (Random, Oggi, stelle) la segue ([CatenaPc.segui]). */
    fun segui(e: CloudEntry, nuovo: String) = CatenaPc.segui(e, nuovo, disco != null)
    fun scattoDi(e: CloudEntry): String? = if (e.isDir || !Tipi.isMedia(e.name)) null
        else if (disco != null) conOra(com.the151universe.storage.ShotDate.of(e.ref, e.name, mimePerNome(e.name), 0, e.mtime))
        else com.the151universe.storage.CloudList.shotDay(Lista.casa, e, e.path)?.let { (d, src) -> d + when (src) { "mtime" -> " (file date)"; "utente" -> " (set by hand)"; "path" -> " (from the folder)"; else -> "" } }
    /**
     * in più cartelle = una copia in ognuna tranne l'ultima, dove va l'originale ([Cartelle.piano]); prima le copie.
     * a schermo
     * subito — ciò che parte esce dalla lista ([partiti]), le copie nella cartella aperta ci sono già ([arrivi]) — e il lavoro
     * vero va dietro, con la sua riga in fondo ([viaggio]); se non riesce, ciò che non è partito torna con l'errore.
     * Il lavoro finisce anche se si cambia posto (NonCancellable).
     */
    // #so08 → #cl12 la catena dei gesti: UNA per tutta l'app e su disco ([CatenaPc]): Ctrl+Z disfa l'ultimo non ancora
    // disfatto, poi quello prima, anche dopo aver chiuso e riaperto l'app
    val postoCatena = if (disco != null) CatenaPc.PC else CatenaPc.CLOUD
    /** Un gesto nuovo è in cima alla catena: l'«Undo» di 8 s di un gesto di prima non vale più (la catena sì). */
    fun ricorda(v: com.the151universe.storage.CatenaGesti.Voce): com.the151universe.storage.CatenaGesti.Voce { annulla = null; return v }
    /** Disfatto [v] (null = solo voci saltate): la frase, e QUELLA foto di nuovo a schermo se è di questo posto. */
    fun dopoDisfatto(v: com.the151universe.storage.CatenaGesti.Voce?, testo: String) = scope.launch {
        avviso = testo
        if (v?.tipo == com.the151universe.storage.CatenaGesti.DATE || v?.tipo == com.the151universe.storage.CatenaGesti.RIDATE) DateVive.giro++
        val g = v?.takeIf { it.posto == postoCatena && it.path.isNotEmpty() }?.let { Gesto(CloudEntry(it.path, it.nome, false, -1, 0, null, it.path), it.visore, it.mucchio) }
        // in Random la foto era in un altro mucchio (A sull'ultima ne porta 20 nuove): si torna a quello
        if (g != null && ref == Speciali.RANDOM && g.mucchio != pescata) { attendoMucchio = true; pescata = g.mucchio }
        if (g != null) rivedi = g
        giro++
        // mai trovata (uscita dalla vista per altre strade): non salta a schermo più tardi
        if (g != null) { kotlinx.coroutines.delay(15_000); if (rivedi === g) rivedi = null }
    }
    val cloudCatena: CloudDrive? = if (disco == null) drive else null
    /** L'«Undo» a schermo di [v]: lo stesso gesto di Ctrl+Z (una volta sola). */
    fun disfa(v: com.the151universe.storage.CatenaGesti.Voce) { scope.launch {
        val e = withContext(Dispatchers.IO) { CatenaPc.catena.disfa(v) { CatenaPc.esegui(it, cloudCatena, disco) } } ?: return@launch
        dopoDisfatto(v, e.testo)
    } }
    /** Ctrl+Z: l'«Undo» ancora a schermo (sempre del gesto più recente), se no l'ultimo gesto della catena. */
    fun disfaUltimo() { annulla?.let { u -> annulla = null; u(); return }
        scope.launch {
            val d = withContext(Dispatchers.IO) { CatenaPc.catena.disfaUltimo { CatenaPc.esegui(it, cloudCatena, disco) } }
            if (d == null) avviso = "Nothing to undo" else dopoDisfatto(d.voce, d.esito.testo)
        } }
    /** #rd13 Ctrl+Shift+Z / Ctrl+Y: l'ultimo gesto disfatto, rifatto (la stessa catena, anche dopo aver riaperto l'app). */
    fun rifaiUltimo() = scope.launch {
        val d = withContext(Dispatchers.IO) { CatenaPc.catena.rifaiUltimo { CatenaPc.esegui(it, cloudCatena, disco) } }
        if (d == null) avviso = "Nothing to redo" else dopoDisfatto(d.voce, d.esito.testo)
    }
    fun rinominaIn(e: CloudEntry, nome: String) = scope.launch {
        var fatta: CloudEntry? = null
        avviso = withContext(Dispatchers.IO) { try {
            val r = drive.rename(e, nome)
            val np = if (disco != null) r else (e.path.substringBeforeLast('/', "").let { if (it.isEmpty()) "" else "$it/" } + nome)
            segui(e, np)
            if (disco == null) { stelle.allinea(drive); Casa.date.allinea(drive); Giudice.memo.dimentica(e.path.trim('/').substringBeforeLast('/', "")) } // l'albero contato ha il nome vecchio
            fatta = e.copy(ref = r, name = np.substringAfterLast('/').ifEmpty { nome }, path = np)
            "Renamed"
        } catch (x: Exception) { Sbagli.riga("Couldn't rename it", x, disco != null) } }
        // la rinomina entra nella catena: Ctrl+Z rinomina INDIETRO (prima disfaceva a sorpresa un gesto più vecchio)
        fatta?.let { nuova -> ricorda(withContext(Dispatchers.IO) { CatenaPc.rinomina(e, nuova, disco != null, guarda != null, pescata) }) }
        giro++
    }
    fun trasportaIn(lista: List<CloudEntry>, dests: List<String>, copia: Boolean) {
        val piano = com.the151universe.storage.Cartelle.piano(dests, copia)
        val qui = if (disco != null) ref else percorso.trim('/')
        fun eQui(d: String) = if (disco != null) d == ref else d.trim('/') == qui
        val sposta = piano.any { (d, c) -> !c && !eQui(d) }
        val via = if (sposta) lista.map { it.ref }.toSet() else emptySet()
        // le copie che arrivano nella cartella aperta: col nome libero che avranno, subito
        val nomi = HashSet<String>().apply { voci?.forEach { add(it.name) }; arrivi.forEach { add(it.second.name) } }
        val segnaposto = piano.filter { (d, c) -> c && eQui(d) }.flatMap { _ -> lista.map { e ->
            val n = com.the151universe.storage.freeName(e.name) { it in nomi }.also { nomi += it }
            qui to e.copy(ref = "q:" + (++viaggiNumero) + ":" + e.ref, name = n)
        } }
        partiti = partiti + via; arrivi = arrivi + segnaposto
        viaggi++
        viaggio = (if (copia) "Copying " else "Moving ") + (if (lista.size == 1) "«${lista[0].name}»" else "${lista.size} items") +
            (if (piano.size > 1) " to ${piano.size} folders" else "") + "…"
        scelti = emptySet()
        val nelVisore = guarda != null; val mucchioOra = pescata
        var gestoSposta: List<Pair<CloudEntry, String>>? = null
        scope.launch {
            val (msg, fatti) = withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) {
                var ok = 0; var msg: String? = null
                val fatti = HashSet<String>()
                val arrivati = ArrayList<Pair<CloudEntry, String>>()
                for ((passo, p) in piano.withIndex()) {
                    val (dest, comeCopia) = p
                    ok = 0
                    if (piano.size > 1) viaggio = (if (comeCopia) "Copying" else "Moving") + " · folder ${passo + 1} of ${piano.size}…"
                    // tutta la selezione insieme: la cartella di arrivo letta una volta, più file alla volta
                    val esiti = try { drive.transferMany(lista, dest, comeCopia, if (comeCopia) com.the151universe.storage.COPIA_INSIEME else com.the151universe.storage.SPOSTA_INSIEME) }
                        catch (x: Exception) { lista.map { Result.failure<String>(x) } }
                    for ((e, r) in lista.zip(esiti)) r.fold({
                        if (!comeCopia) { segui(e, if (disco != null) it else com.the151universe.storage.uriDecode(it).trim('/')); fatti += e.ref; arrivati += e to it }
                        ok++
                    }, { msg = Sbagli.perche(it, disco != null).also { _ -> System.err.println("151Storage: trasporto: $it") } })
                    // una copia non riuscita: l'originale resta dov'è
                    if (msg != null) break
                }
                if (disco == null && !copia) try { stelle.allinea(drive); Casa.date.allinea(drive) } catch (_: Exception) {}
                // spostate in una cartella sola → Ctrl+Z le riporta dov'erano (ognuna nella sua)
                if (!copia && piano.size == 1 && arrivati.isNotEmpty()) gestoSposta = arrivati.toList()
                (msg?.let { "${lista.size - ok} not ${if (copia) "copied" else "moved"} · $it" }
                    ?: if (piano.size > 1) "Done: $ok in ${piano.size} folders" else ((if (copia) "Copied " else "Moved ") + "$ok")) to fatti
            }
            // partiti davvero: fuori anche dalla lista letta (niente lampo fino alla rilettura); gli altri tornano
            if (fatti.isNotEmpty()) voci = voci?.filter { it.ref !in fatti }
            gestoSposta?.let { a -> gestoSposta = null; ricorda(withContext(Dispatchers.IO) { CatenaPc.sposta(a, disco != null, nelVisore, mucchioOra) }) }
            partiti = partiti - via
            arrivi = arrivi - segnaposto.toSet()
            viaggi--
            if (viaggi == 0) viaggio = null
            avviso = msg
            // l'albero contato per colori e date non è più quello (MOVE TO <mese> dalle domande): si rilegge
            // anche le cartelle di ARRIVO (prima solo quella aperta: barre e colori della destinazione stantii)
            if (fatti.isNotEmpty() && disco == null) { Giudice.memo.dimentica(percorso.trim('/')); piano.forEach { (d, _) -> Giudice.memo.dimentica(d.trim('/')) } }
            giro++
        }
    }
    /** «Download» come sul telefono: i file del cloud in [dir] (Download/151 Storage se non si sceglie), nomi liberi, `.part`. */
    fun scaricaIn(lista: List<CloudEntry>, dir: File) = scope.launch {
        val f = lista.filter { !it.isDir }
        if (f.isEmpty()) { avviso = "Folders can't be downloaded yet: open them and pick the files"; return@launch }
        avviso = "Downloading ${f.size}…"
        avviso = withContext(Dispatchers.IO) {
            val (ok, err) = com.the151universe.storage.Scarica.inCartella(drive, f, dir, Carica.INSIEME)
            err?.let { "${f.size - ok} not downloaded · " + Sbagli.testo(it) } ?: "Downloaded $ok to ${dir.path.replace(System.getProperty("user.home"), "~")}"
        }
        scelti = emptySet()
    }
    fun scaricaDove(lista: List<CloudEntry>) {
        val ch = javax.swing.JFileChooser(Casa.scaricati()).apply { fileSelectionMode = javax.swing.JFileChooser.DIRECTORIES_ONLY; dialogTitle = "Download to…" }
        if (ch.showDialog(null, "Download here") == javax.swing.JFileChooser.APPROVE_OPTION) scaricaIn(lista, ch.selectedFile)
    }
    fun nuovaIn(nome: String) = scope.launch {
        val n = nome.trim().replace('/', '-')
        if (n.isEmpty() || n.startsWith('.')) return@launch
        avviso = withContext(Dispatchers.IO) { try {
            drive.resolveDir(if (disco != null) File(ref, n).path else (percorso.trim('/') + "/" + n).trim('/'), create = true) ?: error("Couldn't create the folder")
            "Folder «$n» created"
        } catch (x: Exception) { Sbagli.riga("Couldn't create the folder", x, disco != null) } }
        giro++
    }
    fun purgaOra(lista: List<CloudEntry>) = scope.launch {
        avviso = withContext(Dispatchers.IO) {
            var ok = 0; var msg: String? = null
            for (e in lista) { val t = cestinati[e.ref] ?: continue; try { CestinoSistema.per(drive).purge(t); ok++ } catch (x: Exception) { msg = Sbagli.riga("${lista.size - ok} not deleted", x, disco != null) } }
            msg ?: "Deleted forever"
        }
        scelti = emptySet(); giro++
    }
    /** Nel cestino, poi «Undo» per 8 s: il cloud rimette le voci appena buttate, il PC le riprende dal cestino del computer. */
    fun cestinaOra(scelta: List<CloudEntry>, detto: String? = null, nelVisore: Boolean = guarda != null, mucchioOra: Int = pescata) = scope.launch {
        // da Duplicates va nel cestino tutto ciò che è scelto, anche tutte le copie di un file; restano
        // fuori solo le copertine e le pagine che un lettore usa, che Duplicates non offre ([com.the151universe.storage.Index.duplicates])
        val lista = scelta
        // via subito dallo schermo; se non riesce, il giro dopo le rimette (rilettura)
        val via = lista.map { it.ref }.toSet()
        voci = voci?.filter { it.ref !in via }
        // il lavoro sul disco o sul cloud fuori dal filo dello schermo; lo stato (avviso, Undo) si scrive solo qui, sul filo dello schermo
        val (msg, voce) = withContext(Dispatchers.IO) {
            if (disco != null) disco.cestina(lista).let { no ->
                // l'Undo vale per le riuscite anche se una fallisce (prima una sola toglieva l'Undo a tutte)
                val andate = lista.map { it.ref }.filter { it !in no }
                (if (no.isEmpty()) "Moved to the computer's trash" else "${no.size} not moved to the trash") to
                    (if (andate.isEmpty()) null else CatenaPc.cestinoPc(lista.first { it.ref in andate }, andate, nelVisore, mucchioOra)) }
            else try {
                val t = Trashes.forDrive(drive)
                // Undo dalle voci appena messe nel cestino (deleteOne dice dove): prima si leggeva il cestino INTERO due
                // volte, una scheda alla volta (278 voci sulil cloud = decine di secondi per un Delete, #f89k)
                val ora = System.currentTimeMillis()
                // una che non riesce non cancella la memoria delle riuscite (prima: niente Undo, niente
                // CloudState.deleted e copie non buttate per quelle già andate nel cestino — fantasmi in Random e Oggi)
                val nuove = ArrayList<com.the151universe.storage.TrashItem>(); val andate = ArrayList<CloudEntry>(); var errore: Exception? = null
                for (e in lista) try { val entry = t.deleteOne(e)
                    nuove += com.the151universe.storage.TrashItem(entry.substringAfterLast('/'), e.name, e.path.trim('/'), e.isDir, e.size.coerceAtLeast(0), ora, "$entry/${e.name}")
                    andate += e
                } catch (x: Exception) { errore = x }
                // via ovunque, subito: Random, Oggi, Doppioni (come il telefono)
                if (andate.isNotEmpty()) com.the151universe.storage.CloudState.deleted(Lista.casa, andate.map { it.path })
                // la copia scesa con «Keep on this PC» va nel cestino del computer insieme a lei (e torna con l'Undo)
                val copie = try { SulPc.buttaCopie(andate.filter { !it.isDir }.map { it.path }) } catch (_: Exception) { emptyList() }
                // le cartelle delle cancellate si ricontano (prima la barra della sottocartella contava ancora le buttate)
                andate.forEach { Giudice.memo.dimentica(it.path.trim('/').substringBeforeLast('/', "")) }
                val testa = errore?.let { Sbagli.riga("${lista.size - andate.size} not moved to the trash", it) } ?: "Moved to trash"
                // nella catena su disco (Ctrl+Z anche dopo aver riaperto l'app): bastano le schede del cestino
                (if (copie.isEmpty()) testa else "$testa · " + (if (copie.size == 1) "its copy on this PC too" else "${copie.size} copies on this PC too")) to
                    (if (nuove.isEmpty()) null else CatenaPc.cestinoCloud(andate[0], nuove, copie, nelVisore, mucchioOra))
            } catch (x: Exception) { Sbagli.riga("Couldn't move it to the trash", x) to null }
        }
        avviso = if (voce != null && detto != null && disco == null) detto + msg.removePrefix("Moved to trash").let { if (it.isEmpty()) "" else " · " + it.removePrefix(" · ") }
            else if (voce != null && disco != null && msg == "Moved to the computer's trash") "$msg · Ctrl+Z brings it back" else msg
        // nella catena; l'«Undo» a schermo e Ctrl+Z disfano lo stesso gesto (una volta sola)
        annulla = voce?.let { v -> ricorda(v); { disfa(v) } }
        scelti = emptySet(); giro++
    }
    /**
     * DELETE, Canc e D
     * mettono nel cestino SUBITO, senza «Move to trash?» (prima solo D era immediato): UNDO a schermo e Ctrl+Z, anche
     * dopo aver riaperto l'app ([CatenaPc]). Nel visore si va da dove arrivava l'ultima freccia.
     */
    fun buttaSubito(l: List<CloudEntry>) {
        val v = l.filter { !it.ref.startsWith("t:") && !it.ref.startsWith("q:") && !it.ref.startsWith("v:") && !Speciali.eTitolo(it) }
        if (v.isEmpty()) return
        cestinaOra(v, (if (v.size == 1) "«${v[0].name}»" else "${numero(v.size)} items") + " in the trash (30 days) · Ctrl+Z brings it back")
        guarda?.let { g -> if (indietro && g > 0 && v.size == 1) guarda = g - 1 }
    }
    // #ts08 i passi fra i mucchi di Random ([MazzoRandom]): avanti = il mucchio dopo già visto (in fondo, uno nuovo),
    // indietro = l'ultima del mucchio prima; un mucchio senza più niente da vedere (eliminate, giudicate in Sort mode) si salta
    val restaRandom: (String) -> Boolean = { p -> com.the151universe.storage.Index.vivo(p)?.let { v -> !smista || !Giudice.giudicataCloud(com.the151universe.storage.Index.prefix + v) } == true }
    fun mucchioDopo() { attendoMucchio = true; pescata = MazzoRandom.dopo(pescata, restaRandom); giro++ }
    fun mucchioNuovo() { pescata = MazzoRandom.mucchi.size; giro++ }
    fun mucchioPrima() {
        val j = MazzoRandom.prima(pescata, restaRandom)
        if (j < 0) { avviso = "That was the first one"; return }
        attendoMucchio = true; MazzoRandom.allaFine = true; pescata = j; giro++
    }
    /**
     * #so05 passo 2, il giudice: A = tengo (✓), S = stella (★, vale anche come tenuta), D = nel cestino, subito
     * (30 giorni e «Undo»/Ctrl+Z: niente domanda in mezzo al flusso). Dopo A e S la foto dopo; dopo D la dopo arriva da sola.
     */
    /** prima di A o S, com'era [e] (tenuta, stella): Ctrl+Z lo rimette così. */
    /** un giudizio su più scelte = UN gesto nella catena (prima N gesti: N Ctrl+Z, ogni volta su una foto diversa). */
    fun gestoGiudizi(lista: List<CloudEntry>, nelVisore: Boolean) {
        if (lista.isEmpty()) return
        ricorda(CatenaPc.giudizio(lista.map { e -> Triple(e, stelle.ha(stellaDi(e)), Giudice.visto(e)) }, disco != null, nelVisore, pescata))
    }
    fun gestoGiudizio(e: CloudEntry, nelVisore: Boolean) = gestoGiudizi(listOf(e), nelVisore)
    fun stellaSu(lista: List<CloudEntry>) {
        gestoGiudizi(lista, guarda != null) // anche la stella dal menu/Ctrl+D entra nella catena di Ctrl+Z
        val on = stelle.cambia(lista.map(stellaDi))
        avviso = if (on) "Added to favourites" else "Removed from favourites"
        giro++
        if (disco == null) scope.launch(Dispatchers.IO) { stelle.allinea(drive) }
    }
    fun giudica(e: CloudEntry, tasto: Char, g: Int, quante: Int) {
        // in Sort mode la giudicata sparisce e la dopo scivola al suo posto (g resta); fuori, si va alla dopo
        // in Random, finito il mucchio, ne arrivano 20 nuove da sole (il flusso «senza fine» che piace all'utente)
        val avanti = { if (smista) { if (quante <= 1) { if (ref == Speciali.RANDOM) mucchioDopo() else avviso = "All judged here" } } else if (g < quante - 1) guarda = g + 1 else avviso = "That was the last one here" }
        val dove = if (disco == null) drive else null
        when (tasto) {
            'A' -> { if (!Giudice.siGiudica(e)) return; gestoGiudizio(e, true); Giudice.tieni(e, dove); avanti() } // #88nd
            // KEPT cliccato nel visore toglie la ✓ (Ctrl+Z la rimette), si resta sulla foto
            'U' -> { gestoGiudizio(e, true); Giudice.togli(e, dove); avviso = "Keep mark removed"; giro++ }
            'S' -> {
                gestoGiudizio(e, true)
                val on = stelle.cambia(listOf(stellaDi(e)))
                if (on) Giudice.tieni(e, dove) else if (disco == null) Giudice.spingi(drive)
                avviso = if (on) "Added to favourites" else "Removed from favourites" // le parole del telefono
                giro++
                if (on) avanti()
            }
            // detto per nome, e se resta una simile lo si sa (cancellata una gemella «non capisco cosa succede»)
            'D' -> {
                val restano = if (disco != null || !lista) 0 else try { com.the151universe.storage.Index.vicini(e.path).count { it != e.path.trim('/') } } catch (_: Exception) { 0 }
                cestinaOra(listOf(e), "«${e.name}» in the trash (30 days) · Ctrl+Z brings it back" +
                    when (restano) { 0 -> ""; 1 -> " · its look-alike stays"; else -> " · $restano look-alikes stay" })
                // dopo ← si va a quella prima (la fila perde questa, quella prima resta a g - 1); dopo → la dopo arriva da sola
                if (indietro && g > 0) guarda = g - 1
                // D sull'ultima del mucchio di Random = 20 nuove da sole, come A e S (prima il visore si chiudeva)
                else if (smista && quante <= 1 && ref == Speciali.RANDOM) mucchioDopo()
            }
        }
    }
    /** le voci nell'ordine in cui le mostra la vista (cartelle, foto, altri file, cestino; o i gruppi così come sono). */
    fun inOrdine(): List<CloudEntry> = if (mostrate.any { Speciali.eTitolo(it) }) sceglibili
        else sceglibili.sortedBy { e -> when { e.ref.startsWith("t:") -> 3; e.isDir -> 0; lato > 0 && Tipi.isMedia(e.name) -> 1; else -> 2 } }
    /**
     * A/S/D anche fuori dal visore, sulla scelta (la voce col fuoco delle frecce): A tengo, S stella e
     * tengo, D nel cestino subito (Ctrl+Z la riporta) — con una cartella dentro si chiede prima, come Canc. Poi, come nel
     * visore, il fuoco passa alla voce dopo.
     */
    fun giudicaScelti(tasto: Char) {
        if (ref == Speciali.TRASH) return
        val l = scelti.mapNotNull { perRef[it] }.filter { !it.ref.startsWith("q:") && !it.ref.startsWith("t:") && !Speciali.eTitolo(it) }
        if (l.isEmpty()) return
        val ordine = inOrdine().map { it.ref }
        val posti = l.map { ordine.indexOf(it.ref) }.filter { it >= 0 }
        val dopo = if (multipla || posti.isEmpty()) null else ordine.drop(posti.max() + 1).firstOrNull { it !in scelti } ?: ordine.take(posti.min()).lastOrNull { it !in scelti }
        val file = l.filter { !it.isDir }
        when (tasto) {
            'A' -> {
                if (file.isEmpty()) { avviso = "A keeps photos and files: open the folder first"; return }
                if (file.any { !Giudice.siGiudica(it) }) return // fuori da dove si giudica, A non segna
                gestoGiudizi(file, false) // un solo Ctrl+Z per tutta la selezione
                file.forEach { Giudice.tieni(it, if (disco == null) drive else null) }
                avviso = if (file.size == 1) "«${file[0].name}» kept" else "${file.size} kept"
            }
            'S' -> {
                gestoGiudizi(l, false) // un solo Ctrl+Z per tutta la selezione
                val on = stelle.cambia(l.map(stellaDi))
                if (on) file.forEach { Giudice.tieni(it, if (disco == null) drive else null) } else if (disco == null) Giudice.spingi(drive)
                avviso = if (on) "Added to favourites" else "Removed from favourites" // le parole del telefono
                giro++
                if (!on) return
            }
            // anche con una cartella dentro, subito (UNDO e Ctrl+Z la riportano), come Canc
            'D' -> buttaSubito(l)
        }
        if (dopo != null) fuocoSu = dopo
    }
    fun ripristina(lista: List<CloudEntry>) = scope.launch {
        avviso = withContext(Dispatchers.IO) {
            var ok = 0; var msg: String? = null
            for (e in lista) { val t = cestinati[e.ref] ?: continue; try { CestinoSistema.per(drive).restore(t); if (disco == null) com.the151universe.storage.CloudState.revived(Lista.casa, listOf(t.origRel)); ok++ } catch (x: Exception) { msg = Sbagli.riga("${lista.size - ok} not restored", x, disco != null) } }
            msg ?: ("Restored $ok " + if (ok == 1) "item" else "items")
        }
        giro++
    }
    val menu: (CloudEntry) -> List<ContextMenuItem> = { e -> menuPer(e, bersaglio(e)) }
    menuPer = { e, l ->
        if (l.any { it.ref.startsWith("q:") }) emptyList()   // #q4ns una copia ancora in viaggio: niente gesti finché non arriva
        else if (e.ref.startsWith("t:")) listOf(ContextMenuItem(if (l.size > 1) "Restore ${l.size} items" else "Restore") { ripristina(l) },
            ContextMenuItem("Delete forever") { purga = l })
        else listOfNotNull(
            ContextMenuItem("Open") { apri(e) }.takeIf { l.size == 1 },
            ContextMenuItem(if (l.all { stelle.ha(stellaDi(it)) }) "Remove from favourites" else "Add to favourites") { stellaSu(l) },
            ContextMenuItem("Rename  (F2)") { rinomina = e }.takeIf { l.size == 1 },
            ContextMenuItem(if (l.size > 1) "Move ${l.size} items to…" else "Move to…") { trasporta = l to false },
            ContextMenuItem(if (l.size > 1) "Copy ${l.size} items to…" else "Copy to…") { trasporta = l to true },
            // «Share» del telefono: sul PC i file vanno negli appunti, si incollano in qualunque programma (Ctrl+V)
            ContextMenuItem(if (l.size > 1) "Share ${l.size} items" else "Share") { scope.launch {
                avviso = "Getting ${l.size} ready…"
                avviso = withContext(Dispatchers.IO) { try { Condividi.appunti(l.filter { !it.isDir }.map { if (disco != null) File(it.ref) else Apri.scarica(drive, it) }) } catch (x: Exception) { Sbagli.riga("Couldn't share it", x, disco != null) } }
            } }.takeIf { l.any { !it.isDir } && !e.ref.startsWith("v:") },
            ContextMenuItem("Open with…") { apriCon = e }.takeIf { l.size == 1 && !e.isDir },
            ContextMenuItem("Remove from recents") { Recenti.togli(l.map { it.ref }); giro++ }.takeIf { raccolta != null && album == Raccolta.RECENTI },
            ContextMenuItem("Info") { scope.launch { info = e to withContext(Dispatchers.IO) { scattoDi(e) } } }.takeIf { l.size == 1 },
            ContextMenuItem(if (l.size > 1) "Download ${l.size} items" else "Download") { scaricaIn(l, Casa.scaricati()) }.takeIf { disco == null && l.any { !it.isDir } },
            ContextMenuItem("Download to…") { scaricaDove(l) }.takeIf { disco == null && l.any { !it.isDir } },
            // il foglio «Upload» del telefono: dove (ognuno nel suo mese, o una cartella), e se togliere dal PC dopo
            ContextMenuItem(if (l.size > 1) "Upload ${l.size} items to the cloud" else "Upload to the cloud") {
                // il Cloud mai aperto: il collegamento si accende adesso, come lo accende lui
                scope.launch {
                    val r: Any = withContext(Dispatchers.IO) { try { Nube.accendi() ?: "No cloud connected: connect one in the Cloud tab first" } catch (x: Exception) { Sbagli.riga("Couldn't upload", x) } }
                    if (r is CloudDrive) foglio = l else avviso = r.toString()
                }
            }.takeIf { disco != null },
            // collegare una cartella del PC al cloud dalla selezione, come Phone › Link to cloud
            ContextMenuItem("Link to cloud…") { scope.launch {
                val n = withContext(Dispatchers.IO) { try { Nube.accendi() } catch (_: Exception) { null } }
                if (n == null) avviso = "No cloud connected: connect one in the Cloud tab first" else collega = n to File(e.ref)
            } }.takeIf { disco != null && raccolta == null && l.size == 1 && e.isDir },
            // niente più Sorter; ogni vista si giudica dov'è col «Sort mode» (A/S/D, Fix dates)
            // «Keep on phone» del telefono: la cartella scende nell'app e in Media è un album; di nuovo = aggiorna (solo ciò che manca)
            // anche più cartelle insieme, come il telefono (scendono una dopo l'altra)
            ContextMenuItem(if (l.size > 1) "Keep ${l.size} folders on this PC" else "Keep on this PC") { tieni = l[0]; tieniDopo = l.drop(1) }
                .takeIf { disco == null && raccolta == null && l.all { it.isDir && !it.ref.startsWith("t:") && !it.ref.startsWith("v:") && it.path.trim('/').isNotEmpty() } },
            ContextMenuItem(if (l.size > 1) "Move ${l.size} items to trash" else "Move to trash") { buttaSubito(l) },
        ) + (if (disco == null && raccolta == null && l.all { it.isDir && !it.ref.startsWith("v:") && !it.ref.startsWith("t:") })
            // niente «Mark as…»,
            // il colore della cartella lo dà il lavoro (verde/blu/oro, [Giudice.colore]) e DOWNLOAD/REMOVE DOWNLOAD dice se è qui
                // una cartella dove le copie sono normali esce da Duplicates e Similar, anche sul telefono
                l.filter { it.path.trim('/').isNotEmpty() }.takeIf { it.size == l.size }?.let { c ->
                    val tutte = c.all { com.the151universe.storage.FuoriDoppioni.dentro(it.path, com.the151universe.storage.Index.fuori) }
                    listOf(ContextMenuItem(if (tutte) "Show in Duplicates" else "Hide from Duplicates") {
                        scope.launch { avviso = withContext(Dispatchers.IO) { Lista.fuoriDoppioni(drive, c.map { it.path }, !tutte) }
                            doppioni = withContext(Dispatchers.IO) { com.the151universe.storage.Index.hasDups(leggi = true) }; giro++ } }) +
                    // dove si giudica (✓, date da confermare, la data per titolo) lo sceglie chi usa l'app, anche sul telefono
                    c.all { Giudice.siGiudica(it.path) }.let { si -> listOf(ContextMenuItem(if (si) "Stop judging here" else "Judge photos here") {
                        scope.launch { avviso = withContext(Dispatchers.IO) { Lista.giudicaQui(drive, c.map { it.path }, !si) }; giro++ } }) }
                }.orEmpty()
            else emptyList())
    }
    /** Una cartella vera, dove si può creare (non Random, Oggi, cestino, cerca, né la radice di Media/Docs). */
    val puoCreare = !ref.startsWith("v:") && !ref.startsWith("t:") && raccolta == null
    /** una cartella vera del cloud (non la radice, Random, Oggi, cestino, cerca): ha la striscia in cima. */
    val cartellaVera = disco == null && raccolta == null && !ref.startsWith("v:") && !ref.startsWith("t:") && ref != radiceRef && percorso.trim('/').isNotEmpty()
    // il contatore dalle voci che la vista ha già (nessuna lettura in più del cloud), rifatto dopo A/S/D e dopo le date
    val giriGiudice = Giudice.giro + DateVive.giro
    val dc by produceState<Pair<String, com.the151universe.storage.Giudizio.DateCartella<CloudEntry>?>?>(null, ref, voci, giro, giriGiudice) {
        val v = voci
        // dove non si giudica niente contatore «to judge / dates to confirm» (né FIX DATES)
        value = if (!cartellaVera || v == null || !Giudice.siGiudica(percorso)) null else ref to withContext(Dispatchers.IO) { try {
            // #sm06 (cartelle non blu dove «it doesn't let me do anything… although there is stuff to confirm»):
            // una cartella con sottocartelle si conta sull'albero intero, come il suo colore; FIX DATES vale per tutto
            val p = percorso.trim('/')
            val tutti = if (v.none { it.isDir }) v else Giudice.memo.albero(p, { com.the151universe.storage.Giudizio.leggiAlbero(drive, ref, p, Giudice.TETTO_CARTELLE, Giudice.TETTO_BYTE) }) { v }
            com.the151universe.storage.Giudizio.dateDi(p, tutti.filter { !it.isDir }, { it.name }, Giudice::giudicata, { x -> com.the151universe.storage.CloudList.eletta(Lista.casa, x) },
                { x -> x.path.trim('/').substringBeforeLast('/', "") })
        } catch (_: Exception) { null } }
    }
    val dcQui = dc?.takeIf { it.first == ref }?.second
    // la cartella è già su questo PC («Keep on this PC», lei o una sopra): DOWNLOAD o REMOVE DOWNLOAD
    val giu by produceState<Pair<String, String?>?>(null, ref, tieni, togliGiu, giro) {
        value = if (!cartellaVera) null else ref to withContext(Dispatchers.IO) { try { SulPc.coperta(percorso) } catch (_: Exception) { null } }
    }
    val giuQui = giu?.takeIf { it.first == ref }?.second
    // il video a tutto schermo (C37): la finestra intera al visore, senza lato, briciole e barra in fondo
    val intero = LocalSchermoIntero.current
    val pieno = intero.acceso
    val tasti: (KeyEvent) -> Boolean = { k ->
        // sparita l'ultima, il segno restava oltre la fine
        // della fila e le frecce non andavano più da nessuna parte; ora si legge sempre dentro la fila
        val v = fila(); val g = guarda?.let { if (v.isEmpty()) null else it.coerceIn(0, v.lastIndex) }
        val lettera = !Tastiera.scrive() && !k.isCtrlPressed && !k.isAltPressed
        if (k.type == KeyEventType.KeyDown && k.key in FRECCE) Tastiera.tasto()
        if (k.type != KeyEventType.KeyDown) false
        // Esc a tutto schermo prima esce dal tutto schermo (il visore resta aperto), come il gesto del telefono
        else if (k.key == Key.Escape && intero.acceso) { intero.metti(false); true }
        else if (documento != null) { if (k.key == Key.Escape || k.key == Key.Backspace) { if (dentro.isNotEmpty()) dentro.removeAt(dentro.lastIndex) else documento = null; true } else false }
        else if (g != null) when {
            // nel visore: ← → le vicine, Esc chiude, Canc nel cestino, Ctrl+D la stella
            k.key == Key.DirectionLeft -> { indietro = true; if (g > 0) guarda = g - 1 else if (ref == Speciali.RANDOM) mucchioPrima(); true }
            // la stessa strada dei bottoni a schermo del visore (VisoreVideo)
            k.key == Key.Spacebar -> { Thread { VisoreVideo.pausa() }.start(); true }
            k.key == Key.DirectionUp -> { Thread { VisoreVideo.salta(10) }.start(); true }   // ±10 s come i bottoni del telefono
            k.key == Key.DirectionDown -> { Thread { VisoreVideo.salta(-10) }.start(); true }
            // in Random, la freccia oltre l'ultima porta 20 nuove (dalla «20» alla «21» = mucchio nuovo)
            k.key == Key.DirectionRight -> { indietro = false; if (g < v.lastIndex) guarda = g + 1 else if (ref == Speciali.RANDOM) mucchioDopo(); true }
            // chiuso il visore, il fuoco (e la scelta) sulla foto appena vista: le frecce ripartono da lì
            k.key == Key.Escape || k.key == Key.Backspace -> { v.getOrNull(g)?.let { fuocoSu = it.ref }; guarda = null; true }
            k.key == Key.Delete -> { v.getOrNull(g)?.let { buttaSubito(listOf(it)) }; true }
            k.isCtrlPressed && k.key == Key.D -> { v.getOrNull(g)?.let { stellaSu(listOf(it)) }; true }
            k.isCtrlPressed && (k.key == Key.Y || (k.isShiftPressed && k.key == Key.Z)) -> { rifaiUltimo(); true }
            k.isCtrlPressed && k.key == Key.Z -> { disfaUltimo(); true }
            // Move di quella a schermo
            !k.isCtrlPressed && !k.isAltPressed && k.key == Key.M -> { v.getOrNull(g)?.takeIf { !it.ref.startsWith("q:") }?.let { trasporta = listOf(it) to false }; true }
            // F = la cartella della foto, posati su di lei; Fix date passa a T (il clic sulla riga resta)
            !k.isCtrlPressed && !k.isAltPressed && k.key == Key.F -> { v.getOrNull(g)?.let(allaCartella); true }
            !k.isCtrlPressed && !k.isAltPressed && k.key == Key.T -> { VisoreTasti.fixDate?.invoke(); true }
            // #so05 il giudice: A tengo · S stella · D cestino (solo nel visore, senza Ctrl/Alt)
            !k.isCtrlPressed && !k.isAltPressed && (k.key == Key.A || k.key == Key.S || k.key == Key.D) ->
                { v.getOrNull(g)?.let { giudica(it, when (k.key) { Key.A -> 'A'; Key.S -> 'S'; else -> 'D' }, g, v.size) }; try { fuoco.requestFocus() } catch (_: Exception) {}; true }
            // Invio non porta più fuori (tutto dentro l'app); fuori solo col bottone «OPEN WITH…»
            else -> false
        } else when {
            // le frecce dal pannello stesso (dopo un clic, entrando in una cartella): il fuoco va alla scelta, se no alla prima voce
            contenitore && k.key in FRECCE && !k.isAltPressed -> (ancora?.takeIf(fuochi::ha) ?: inOrdine().firstOrNull { fuochi.ha(it.ref) }?.ref)?.let(fuochi::dai) ?: false
            // mentre si scrive nella ricerca Backspace, Invio e Canc sono della casella (prima Backspace usciva dalla cartella)
            Tastiera.scrive() && (k.key == Key.Backspace || k.key == Key.Enter || k.key == Key.Delete || (k.isCtrlPressed && k.key == Key.A)) -> false
            k.key == Key.Backspace || (k.isAltPressed && k.key == Key.DirectionUp) -> { if (pila.size > 1) pila = pila.dropLast(1); true }
            k.key == Key.Enter -> { scelti.singleOrNull()?.let { perRef[it] }?.let(apri); true }
            // #kb08 A ✓ · S ★ · D cestino sulla scelta; F la sua cartella; E apre ciò che ha il fuoco o il mouse (se no la scelta)
            lettera && (k.key == Key.A || k.key == Key.S || k.key == Key.D) -> { giudicaScelti(when (k.key) { Key.A -> 'A'; Key.S -> 'S'; else -> 'D' }); true }
            lettera && k.key == Key.F -> { scelti.singleOrNull()?.let { perRef[it] }?.takeIf { !it.isDir }?.let(allaCartella); true }
            lettera && k.key == Key.E -> { if (!Tastiera.apri()) scelti.singleOrNull()?.let { perRef[it] }?.let(apri); true }
            k.key == Key.Delete -> { scelti.mapNotNull { perRef[it] }.filter { !it.ref.startsWith("t:") }.takeIf { it.isNotEmpty() }?.let { buttaSubito(it) }; true }
            k.isCtrlPressed && k.key == Key.A -> { scelti = sceglibili.map { it.ref }.toSet(); true }
            k.isCtrlPressed && k.key == Key.D -> { scelti.mapNotNull { perRef[it] }.takeIf { it.isNotEmpty() && ref != Speciali.TRASH }?.let { stellaSu(it) }; true }
            k.key == Key.Escape -> { scelti = emptySet(); cerca = ""; true }
            !scrivendo && k.isCtrlPressed && (k.key == Key.Y || (k.isShiftPressed && k.key == Key.Z)) -> { rifaiUltimo(); true }
            !scrivendo && k.isCtrlPressed && k.key == Key.Z -> { disfaUltimo(); true }
            k.key == Key.F5 || (k.isCtrlPressed && k.key == Key.R) -> { giro++; true }
            // #q4ns M = Move della selezione (non mentre si scrive nella ricerca)
            !scrivendo && !k.isCtrlPressed && !k.isAltPressed && k.key == Key.M -> {
                scelti.mapNotNull { perRef[it] }.filter { !it.ref.startsWith("t:") && !it.ref.startsWith("v:") && !it.ref.startsWith("q:") && !Speciali.eTitolo(it) }
                    .takeIf { it.isNotEmpty() }?.let { trasporta = it to false }; true }
            k.key == Key.F2 -> { scelti.singleOrNull()?.let { perRef[it] }?.takeIf { !it.ref.startsWith("t:") && !it.ref.startsWith("v:") }?.let { rinomina = it }; true }
            k.isCtrlPressed && k.isShiftPressed && k.key == Key.N -> { if (puoCreare) nuova = true; true }
            else -> false
        }
    }

    // file e cartelle trascinati da Dolphin (o dal desktop) dentro il Cloud: caricati, dove si è o al loro posto
    val caduta = remember(drive, ref, percorso) {
        object : DragAndDropTarget {
            override fun onDrop(event: DragAndDropEvent): Boolean {
                val t = event.awtTransferable
                if (disco != null || !t.isDataFlavorSupported(java.awt.datatransfer.DataFlavor.javaFileListFlavor)) return false
                @Suppress("UNCHECKED_CAST") val files = t.getTransferData(java.awt.datatransfer.DataFlavor.javaFileListFlavor) as List<File>
                val qui = Carica.qui(ref, percorso)
                scope.launch { avviso = "Getting ${files.size} ready to upload…"; avviso = withContext(Dispatchers.IO) {
                    try { "${Carica.aggiungi(drive, files, qui)} files in the upload queue" } catch (x: Exception) { Sbagli.riga("Couldn't upload", x) } } }
                return true
            }
        }
    }
    // il verso del cammino per l'entrata della vista nuova (più dentro da destra, indietro da sinistra)
    var profondita by remember { mutableStateOf(pila.size) }
    val verso = remember(ref) { (pila.size - profondita).coerceIn(-1, 1).also { profondita = pila.size } }
    // «Reading the cloud…» solo dopo 400 ms di attesa; prima bastano i segnaposti fermi
    val attesaLunga by produceState(false, voci == null, ref) { value = false; if (voci == null) { kotlinx.coroutines.delay(Moto.PAROLA_DI_ATTESA); value = true } }
    // il visore copre tutto il posto (lato e briciole non restano accesi dietro): il pannello è una pila
    Box(Modifier.fillMaxSize().onPreviewKeyEvent(tasti).focusRequester(fuoco).onFocusChanged { contenitore = it.isFocused }.focusable()
        .dragAndDropTarget(shouldStartDragAndDrop = { disco == null }, target = caduta)) {
    Row(Modifier.fillMaxSize()) {
        // ci sono
        // dall'avvio; aperte prima che la lista sia pronta dicono «Reading the whole cloud…». Duplicates e Similar, in
        // fondo, solo quando c'è qualcosa da mostrare (arrivando non spostano niente).
        val funzioni = if (disco != null) emptyList() else Speciali.FUNZIONI.filter { f -> when (f.first) {
            Speciali.DUPS -> lista && doppioni; Speciali.SIMILAR -> lista && simili; else -> true } }
        if (!pieno) { if (raccolta != null) LatoRaccolta(raccolta, tutto, album, { album = it; giro++ }, { giro++ }, remember(tutto, giro) { PerLista.di(tutto, "stelle " + stelle.tutte().hashCode()) { tutto.count { stelle.ha(stellaDi(it.first)) } } }) else
        // il numero della vista Favourites (stelle vive + Machine, meno quelle che il cloud non ha più), non le chiavi
        Lato(ref, if (disco != null) stelle.tutte().size else com.the151universe.storage.Preferiti.conta(drive.label, stelle.tutte()), giro, funzioni, listaPasso, disco?.posti() ?: emptyList(), tutte = if (disco != null) "HOME" else "ALL FOLDERS") { dove ->
            giornoChiave = ""
            pila = listOf(Triple(drive.rootRef, "", radice)) + when {
                dove.isEmpty() -> emptyList()
                dove.startsWith("/") -> listOf(Triple(dove, dove, File(dove).name.uppercase(Locale.ROOT)))
                else -> listOf(Triple(dove, "", Speciali.nome(dove)))
            }
            if (dove == ref) { if (ref == Speciali.RANDOM) mucchioNuovo() else giro++ } // di nuovo sulla stessa: Random pesca di nuovo, Un giorno a caso cambia giorno
        } }
        Column(Modifier.fillMaxSize()) {
            if (!pieno) Row(Modifier.fillMaxWidth().padding(start = Spazi.piccolo, end = Spazi.largo, top = Spazi.medio), verticalAlignment = Alignment.Bottom) {
                Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Spazi.stretto), verticalAlignment = Alignment.Bottom) {
                    pila.forEachIndexed { i, (_, _, nome) ->
                        val ultima = i == pila.lastIndex
                        val h = remember { MutableInteractionSource() }; val sopra by h.collectIsHoveredAsState()
                        // ogni briciola alta 40 e con lo stesso carattere: la scelta la dice solo il fondo (prima
                        // un segmento passava da 44 a 38 e scendeva di 6 px quando non era più l'ultimo)
                        val fondo by animateColorAsState(if (ultima) LocalTono.current.velo else if (sopra) LocalTono.current.base else LocalTono.current.scuro, Moto.corto())
                        Row(Modifier.height(40.dp).clip(Forme.linguetta).background(fondo)
                            .hoverable(h).premi(enabled = !ultima, onClick = { pila = pila.take(i + 1) })
                            .padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (i == 0) { Icon(Icone[LocalTono.current.icona], null, tint = if (ultima) Tinte.onHueDark else Tinte.ink, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(Spazi.piccolo)) }
                            Text(nome, fontFamily = Caratteri.condensed, fontWeight = FontWeight.Bold, fontSize = Testo.label, letterSpacing = Testo.passo,
                                color = if (ultima) Tinte.onHueDark else Tinte.ink, maxLines = 1)
                        }
                    }
                }
                Row(Modifier.padding(bottom = Spazi.piccolo, start = Spazi.medio), verticalAlignment = Alignment.CenterVertically) {
                    if (ref == Speciali.TODAY || ref == Speciali.RANDOMDAY) {
                        // ‹ giorno ›, come la riga in cima del telefono (audit §8: le icone vere al posto dei glifi)
                        Bottone("", "ic_chevron_left", aiuto = "Previous day") { giornoChiave = Speciali.sposta(giornoChiave, -1); giro++ }
                        Text(Speciali.giorno(giornoChiave), fontFamily = Caratteri.condensed, fontWeight = FontWeight.Bold, fontSize = Testo.title, color = Tinte.ink,
                            modifier = Modifier.padding(horizontal = Spazi.medio).widthIn(min = 110.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                        Bottone("", "ic_chevron_right", aiuto = "Next day") { giornoChiave = Speciali.sposta(giornoChiave, 1); giro++ }
                        Spacer(Modifier.width(Spazi.piccolo))
                        if (ref == Speciali.RANDOMDAY) { Bottone("ANOTHER DAY", "ic_shuffle") { giornoChiave = ""; giro++ }; Spacer(Modifier.width(Spazi.piccolo)) }
                    }
                    if (ref == Speciali.RANDOM) { Bottone("MORE AT RANDOM", "ic_shuffle") { mucchioNuovo() }; Spacer(Modifier.width(Spazi.piccolo)) }
                    // dal campo di ricerca, tutto il cloud (la lista del PC), come la ricerca del telefono
                    // nel Cloud la ricerca è già di tutto il cloud; da una cartella si può restringere a lei
                    if (cercaOvunque && cartellaQui && cerca.isNotBlank()) {
                        Bottone("ONLY THIS FOLDER", "ic_folder", acceso = soloQui, aiuto = if (soloQui) "Search the whole cloud again" else "Search only in this folder") { soloQui = !soloQui }
                        Spacer(Modifier.width(Spazi.piccolo))
                    }
                    if (raccolta == null && cerca.isNotBlank() && disco != null && ref != Speciali.CERCA) {
                        Bottone("EVERYWHERE", "ic_search") { val q = cerca.trim(); pila = listOf(Triple(drive.rootRef, "", radice), Triple(Speciali.CERCA, q, "«$q»")) }
                        Spacer(Modifier.width(Spazi.piccolo))
                    }
                    if (ref == Speciali.TRASH && (voci?.isNotEmpty() == true)) { Bottone("EMPTY TRASH", "ic_delete") { purga = voci }; Spacer(Modifier.width(Spazi.piccolo)) }
                    // ogni vista si smista dov'è; acceso vale per tutte, finché lo si spegne
                    // la sua icona (il vassoio con la spunta), non più quella dell'ordinamento
                    // nei Docs Sort mode non filtra niente (giudica solo foto e video): niente bottone, come il telefono
                    if (ref != Speciali.TRASH && raccolta?.media != false) { Bottone("SORT MODE", if (ModoPc.acceso) "ic_check" else "ic_smista", acceso = ModoPc.acceso) { ModoPc.cambia(!ModoPc.acceso) }; Spacer(Modifier.width(Spazi.piccolo)) }
                    // «Pull from the phone» del vecchio Sorter: le tre cartelle nascono nella cartella del PC aperta
                    if (disco != null && !ref.startsWith("v:") && !ref.startsWith("t:")) { Bottone("FROM THE PHONE", "ic_phone_storage") { dalTelefono = File(ref) }; Spacer(Modifier.width(Spazi.piccolo)) }
                    if (puoCreare) { Bottone("NEW FOLDER", "ic_new_folder") { nuova = true }; Spacer(Modifier.width(Spazi.piccolo)) }
                    Bottone("REFRESH") { giro++ }; Spacer(Modifier.width(Spazi.piccolo))
                    // la casella dice dove cerca (prima «Search this folder» anche in Random, Media, Docs)
                    val doveCerca = when {
                        // dice sempre DOVE cerca, come la linguetta del telefono («Search · whole cloud»)
                        cercaOvunque && !(soloQui && cartellaQui) -> "Search · whole cloud"
                        cercaOvunque -> "Search · in ${percorso.trim('/').substringAfterLast('/')}"
                        raccolta != null -> if (raccolta.kind == "media") "Search Media" else "Search Docs"
                        ref == Speciali.TRASH -> "Search the trash"
                        ref == Speciali.FAVS -> "Search favourites"
                        ref == Speciali.CERCA -> "Search these results"
                        // la parola giusta per quello che c'è (Duplicates ha anche mp3, wav…; prima sempre «photos»)
                        ref.startsWith("v:") -> if (voci?.any { !it.isDir && !Speciali.eTitolo(it) && !Tipi.isMedia(it.name) } == true) "Search these files" else "Search these photos"
                        else -> "Search this folder"
                    }
                    Cerca(cerca, { scrivendo = it }, doveCerca) { cerca = it }
                    Spacer(Modifier.width(Spazi.piccolo))
                    var aperto by remember { mutableStateOf(false) }
                    // un ordine solo (una cartella di sole cartelle sta A–Z) = niente bottone, come il telefono
                    val tutta = ref == Speciali.ALL
                    val scelteQui = if (tutta) listOf(Ordine.Newest, Ordine.Oldest) else scelteOrdine
                    val ordineQui = if (tutta) ordineTutta else ordine
                    if ((tutta || !ref.startsWith("v:")) && scelteQui.size > 1) Box {
                        Bottone(ordineQui.nome, "ic_sort", Modifier.widthIn(min = 120.dp)) { aperto = true }
                        // il menu si apre a sinistra del bottone, sopra
                        // il vuoto della striscia, e la scelta di adesso ha la sua spunta
                        DropdownMenu(aperto, { aperto = false }, Modifier.width(MENU_ORDINE), offset = androidx.compose.ui.unit.DpOffset(-(MENU_ORDINE + Spazi.piccolo), (-40).dp),
                            containerColor = Tinte.raised, shape = Forme.taglio) {
                            for (o in scelteQui) DropdownMenuItem(text = { Text(o.nome, color = Tinte.ink, fontFamily = Caratteri.condensed, fontWeight = FontWeight.Bold, fontSize = Testo.label, letterSpacing = Testo.passo) },
                                trailingIcon = { if (o == ordineQui) Icon(Icone["ic_check"], "current order", tint = Tinte.ink, modifier = Modifier.size(18.dp)) },
                                onClick = { aperto = false
                                    if (tutta) { if (o != ordineTutta) { ordineTutta = o; val l = lato; scope.launch(Dispatchers.IO) { Casa.salvaVista("cloud/all", o.name, l) }; giro++ } }
                                    else { scegliOrdine(o); if (raccolta != null) giro++ } }, modifier = Modifier.mano())
                        }
                    }
                    Spacer(Modifier.width(Spazi.piccolo))
                    // elenco → 2 → 3 → 4 per riga → elenco, come il bottone del telefono
                    Bottone("", if (lato == 0) "ic_view_list" else if (lato >= 220) "ic_view_grid2" else if (lato >= 170) "ic_view_grid3" else "ic_view_grid4", aiuto = "Grid / List") {
                        lato = when (lato) { 0 -> 220; 220 -> 170; 170 -> 125; else -> 0 }
                    }
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth().background(LocalTono.current.velo).padding(start = if (pieno) 0.dp else Spazi.piccolo, end = if (pieno) 0.dp else Spazi.medio, top = if (pieno) 0.dp else Spazi.piccolo)) {
                Box(Modifier.fillMaxSize().clip(Forme.linguetta).background(Tinte.carta)) {
                    Column(Modifier.fillMaxSize()) {
                    // #fd06 la striscia in cima a una cartella vera del cloud: il contatore, il perché, Fix dates e Download
                    // nel Cloud la striscia c'è sempre (anche in radice e nelle viste): la griglia non scende
                    // più di 60 px entrando in una sottocartella
                    if (cartellaVera && !pieno) StrisciaCartella(dcQui, giuQui, percorso.trim('/'), fixDate = { fixDate = true },
                        scarica = { tieni = CloudEntry(ref, percorso.trim('/').substringAfterLast('/'), true, -1, 0, null, percorso.trim('/')) },
                        togli = { togliGiu = true })
                    else if (disco == null && raccolta == null && !pieno) {
                        // in radice lo spazio del cloud, misurato a ogni apertura
                        if (ref == radiceRef) LaunchedEffect(drive, SpazioPc.giro) { try { SpazioPc.chiedi(drive, "") } catch (_: Exception) {} }
                        StrisciaVista(remember(ref, voci, giro, Giudice.giro, SpazioPc.giro) { rigaVista(drive, ref, voci) }, frase = ref.startsWith("v:"))
                    }
                    Box(Modifier.weight(1f).fillMaxWidth().entrata(ref, verso)) {
                    when {
                        errore != null -> Box(Modifier.fillMaxSize().padding(Spazi.ampio), contentAlignment = Alignment.Center) {
                            Errata(errore!!.let { x -> if (disco != null) com.the151universe.storage.Parole.Errore("Can't open this folder",
                                "This PC didn't let the app read it. Check that it's still there, then try again.", "${x::class.simpleName}: ${x.message}")
                                else com.the151universe.storage.Parole.errore(x) }, riprova = { giro++ })
                        }
                        voci == null || (universale && trovati == null) -> Segnaposti(lato)
                        // un foglietto centrato che dice perché è vuoto e cosa fare
                        mostrate.isEmpty() -> {
                            val nascoste = voci?.count { !it.isDir && Tipi.isMedia(it.name) } ?: 0
                            when {
                                cerca.isNotBlank() -> Foglietto("ic_search", if (universale) "Nothing called «${cerca.trim()}» in the cloud" else "Nothing called «${cerca.trim()}» here",
                                    when { universale -> "Try another word."; cercaOvunque && soloQui -> "Turn off ONLY THIS FOLDER to look in the whole cloud."
                                        raccolta == null && disco != null && ref != Speciali.CERCA -> "EVERYWHERE looks for it in the whole PC."; else -> "Try another word." },
                                    "Clear search") { cerca = "" }
                                smista && nascoste > 0 -> Foglietto("ic_check", if (nascoste == 1) "The only one is judged" else "All ${numero(nascoste)} judged",
                                    "Sort mode hides what you've already decided. Well done — nothing is left to judge here.", "Show all") { ModoPc.cambia(false) }
                                // il mucchio pesca solo fra le NON giudicate: vuoto = non ne restano in tutto il cloud
                                smista && ref == Speciali.RANDOM && lista -> Foglietto("ic_check", "Nothing left to judge",
                                    "Sort mode shows only what you haven't decided on, and Random found nothing new. The whole cloud is judged — well done.", "Show all") { ModoPc.cambia(false) }
                                // le parole del telefono e la sua via d'uscita
                                ref == Speciali.TRASH -> Foglietto("ic_delete", "Trash is empty", "What you delete waits here for 30 days.", "Go back") { if (pila.size > 1) pila = pila.dropLast(1) }
                                // la lista di tutto il cloud non c'è ancora: si dice a che punto è (prima «No photos or videos yet»)
                                ref.startsWith("v:") && ref != Speciali.FAVS && !lista && disco == null -> Foglietto("ic_shuffle", "Reading the whole cloud…",
                                    listaPasso ?: "This PC is making the list of every photo and video. Random and the days arrive when it's ready.")
                                ref == Speciali.FAVS -> Foglietto("ic_star_border", "No favourites yet", "Right-click something → Add to favourites, or press S on a photo.", "Go back") { if (pila.size > 1) pila = pila.dropLast(1) }
                                ref == Speciali.TODAY || ref == Speciali.RANDOMDAY -> Foglietto(if (ref == Speciali.RANDOMDAY) "ic_dice" else "ic_today", "Nothing from this day", "No photos or videos from this day. The arrows go to the days around it.", "Go back") { pila = pila.take(1) }
                                ref == Speciali.DUPS -> Foglietto("ic_copy", "No duplicates", "Every file is in the cloud only once.", "Go back") { pila = pila.take(1) }
                                ref == Speciali.SIMILAR -> Foglietto("ic_compare", "No similar photos", "No two photos look alike.", "Go back") { pila = pila.take(1) }
                                ref.startsWith("v:") -> Foglietto("ic_photos", "No photos or videos yet", null)
                                raccolta != null -> Foglietto(if (raccolta.media) "ic_photos" else "ic_documents", if (raccolta.media) "No photos or videos here" else "No documents here",
                                    "ADD A FOLDER… on the left brings in another folder of this PC.")
                                else -> if (pila.size > 1) Foglietto("ic_folder_open", "Empty folder", "Nothing has been put in this folder yet.", "Go back") { pila = pila.dropLast(1) }
                                    else Foglietto("ic_folder_open", "Empty folder", "Nothing has been put in this folder yet.")
                            }
                        }
                        else -> CompositionLocalProvider(LocalCloudDelleBarre provides (if (disco == null && raccolta == null && ref != Speciali.TRASH) drive else null), LocalFuochi provides fuochi) { Contenuto(drive, mostrate, lato, scelti, giro, { stelle.ha(stellaDi(it)) }, menu, vuoto = { scelti = emptySet() }, banda = banda, mostra = mostra,
                            titolo = { t -> val g = gruppo(t); multipla = true; scelti = if (g.isNotEmpty() && scelti.containsAll(g)) scelti - g.toSet() else scelti + g },
                            clic = { e ->
                                val m = finestra.keyboardModifiers
                                // come sul telefono: dopo una pressione lunga ogni clic aggiunge o toglie
                                scelti = scegli(sceglibili.map { it.ref }, scelti, ancora, e.ref, m.isCtrlPressed || multipla, m.isShiftPressed)
                                if (!m.isShiftPressed) ancora = e.ref
                                if (scelti.isEmpty()) multipla = false
                                try { fuoco.requestFocus() } catch (_: Exception) {}
                            }, doppio = { e -> if (!multipla) apri(e) }, lungo = { e ->
                                multipla = true; scelti = scelti + e.ref; ancora = e.ref
                                try { fuoco.requestFocus() } catch (_: Exception) {}
                            }, smista = smista) }
                    }
                    // la selezione come sul telefono: «N SELECTED», Select all, le azioni principali e «More»
                    // la barra sale SOPRA la griglia (prima la schiacciava di 57 px), dissolvenza e 12 dp in 150 ms
                    val primo = scelti.firstOrNull()?.takeIf { guarda == null && documento == null }?.let { perRef[it] }
                    var ultimaBarra by remember { mutableStateOf<Pair<Int, CloudEntry>?>(null) }
                    if (primo != null) ultimaBarra = scelti.size to primo
                    androidx.compose.animation.AnimatedVisibility(primo != null, Modifier.align(Alignment.BottomCenter).padding(Spazi.medio),
                        enter = androidx.compose.animation.fadeIn(Moto.corto()) + androidx.compose.animation.slideInVertically(Moto.corto()) { with(densita) { 12.dp.roundToPx() } },
                        exit = androidx.compose.animation.fadeOut(tween(Moto.CERNIERA))) {
                        ultimaBarra?.let { (n, p) -> BarraScelta(n, if (primo != null) menu(p) else emptyList(), chiudi = { scelti = emptySet() }, tutti = { multipla = true; scelti = sceglibili.map { it.ref }.toSet() }) }
                    }
                    }
                    }
                    rinomina?.let { e -> Rinomina(e, { rinomina = null }) { n -> rinomina = null; rinominaIn(e, n) } }
                    trasporta?.let { (l, copia) ->
                        ScegliCartella(drive, (if (copia) "Copy " else "Move ") + (if (l.size == 1) "«${l[0].name}»" else "${l.size} items"), if (copia) "Copy here" else "Move here",
                            { trasporta = null }, piu = { ds -> trasporta = null; trasportaIn(l, ds, copia) }) { dest -> trasporta = null; trasportaIn(l, listOf(dest.ifEmpty { if (disco != null) drive.rootRef else "" }), copia) }
                    }
                    info?.let { (e, sc) -> Info(e, sc, { info = null }, stella = stelle.ha(stellaDi(e))) }
                    // finito, la cartella delle foto si apre qui, pronta per il Sort mode
                    dalTelefono?.let { b -> TiraDalTelefono(b, chiudi = { dalTelefono = null; giro++ }) { foto ->
                        dalTelefono = null; pila = pila + Triple(foto.path, foto.path, foto.name.uppercase(Locale.ROOT)) } }
                    documento?.let { d ->
                        Documento(drive, d, menuPer(d, listOf(d)).filter { it.label != "Open" }, chiudi = { dentro.clear(); documento = null; try { fuoco.requestFocus() } catch (_: Exception) {} },
                            cestina = { documento = null; dentro.clear(); buttaSubito(listOf(d)) }, apri = { dentro.add(it) })
                        dentro.forEachIndexed { i, f ->
                            key(i, f.path) { DentroFile(f, apri = { dentro.add(it) }, chiudi = { while (dentro.size > i) dentro.removeAt(dentro.lastIndex); try { fuoco.requestFocus() } catch (_: Exception) {} }) }
                        }
                    }
                }
            }
            purga?.let { lista ->
                CopriVideo()   // il dialogo sopra il video (la tela di mpv è una finestra a parte)
                // il solo «sì» vermiglio dell'app: non si torna indietro (DESIGN.md «Irreversible»)
                Dialogo({ purga = null }, "Delete forever?",
                    conferma = { BottoneDialogo("Delete forever", Peso.Irreversibile) { purga = null; purgaOra(lista) } },
                    annulla = { BottoneDialogo("Cancel") { purga = null } }) {
                    Column(verticalArrangement = Arrangement.spacedBy(Spazi.piccolo)) {
                        Text(if (lista.size == 1) "«${lista[0].name}»" else "${numero(lista.size)} items", color = Tinte.ink, fontFamily = Caratteri.archivo, fontSize = Testo.body, maxLines = 2, overflow = TextOverflow.MiddleEllipsis)
                        Spiega("This can't be undone.")
                    }
                }
            }
            tieni?.let { e ->
                val gia = remember(e) { SulPc.tenuta(e.path) }
                val esito = remember(e) { java.util.concurrent.atomic.AtomicReference<SulPc.Esito?>() }
                BarraScarico(if (gia) "Updating the copy on this PC" else "Keeping it on this PC",
                    "«${e.name}» comes down into this app and shows in Media as an album. " +
                        (if (gia) "Only what is missing comes down; what is already here is skipped." else "Nothing changes in the cloud. Keep on this PC again later to bring down only what is new."),
                    { avanti, stop -> SulPc.tieni(drive, e.path, avanti, stop).also { esito.set(it) }.let { r -> if (r.errore == null) "" else r.riga() } },
                    { tieni = null; tieniDopo = emptyList(); esito.get()?.let { avviso = it.riga() } }) {
                    avviso = esito.get()?.riga()
                    tieni = tieniDopo.firstOrNull(); tieniDopo = tieniDopo.drop(1) }
            }
            if (fixDate) dcQui?.let { d -> SistemaDateCartella(drive, d, chiudi = { fixDate = false },
                apri = { e -> fixDate = false
                    val i = fila().indexOfFirst { it.ref == e.ref }
                    // una foto di una sottocartella: si entra nella sua cartella e si apre lì
                    if (i >= 0) guarda = i else { val dir = e.path.trim('/').substringBeforeLast('/', "")
                        scope.launch { val r = withContext(Dispatchers.IO) { drive.resolveDir(dir, false) }
                            if (r != null) pila = pila + Triple(r, dir, dir.substringAfterLast('/').uppercase(Locale.ROOT)) } }
                },
                // «MOVE TO <mese>» dritto nella sua cartella; senza una cartella nota, il Move di sempre
                sposta = { l, dest -> if (dest != null) trasportaIn(l, listOf(dest), false) else { fixDate = false; trasporta = l to false } }) { msg, file ->
                // come il telefono: il dialogo si chiude, così UNDO è lì sotto; FIX DATES di nuovo = le domande che restano
                fixDate = false; avviso = msg
                // anche le date nella catena di Ctrl+Z (su disco), non solo l'UNDO di 8 s
                if (file.isNotEmpty()) scope.launch { val v = withContext(Dispatchers.IO) { CatenaPc.date(file) }; annulla = ricorda(v).let { { disfa(it) } } }
                giro++
            } }
            if (togliGiu) {
                val nome = percorso.trim('/').substringAfterLast('/')
                val sopra = giuQui?.takeIf { it != percorso.trim('/') }
                CopriVideo()   // il dialogo sopra il video (la tela di mpv è una finestra a parte)
                // il cloud tiene tutto: si riscarica quando si vuole, quindi inchiostro (audit §2)
                Dialogo({ togliGiu = false }, "Remove the download?",
                    conferma = { BottoneDialogo("Remove download", Peso.Primario) {
                        val p = percorso
                        scope.launch { avviso = withContext(Dispatchers.IO) { try { SulPc.togli(p) } catch (x: Exception) { Sbagli.riga("Couldn't remove it", x, pc = true) } }; togliGiu = false }
                    } },
                    annulla = { BottoneDialogo("Cancel") { togliGiu = false } }) {
                    Column(Modifier.invioEsc({ val p = percorso
                        scope.launch { avviso = withContext(Dispatchers.IO) { try { SulPc.togli(p) } catch (x: Exception) { Sbagli.riga("Couldn't remove it", x, pc = true) } }; togliGiu = false } }, { togliGiu = false }),
                        verticalArrangement = Arrangement.spacedBy(Spazi.piccolo)) {
                        FuocoDialogo()
                        Spiega("«$nome» is deleted from this PC. The cloud keeps everything.")
                        sopra?.let { Spiega("It came down with «${it.substringAfterLast('/')}»: keeping that one on this PC again brings it back.", colore = Tinte.inkMuted) }
                    }
                }
            }
            collega?.let { (n, f) -> CollegaCon(n, f, { Casa.cloud()?.apri() }, { avviso = it }) { collega = null } }
            if (nuova) NuovaCartella({ nuova = false }) { n -> nuova = false; nuovaIn(n) }
            foglio?.let { l -> Nube.drive?.let { nube -> FoglioCarica(nube, l, { foglio = null }) { qui, dopo ->
                foglio = null
                scope.launch { avviso = withContext(Dispatchers.IO) { try { "${Carica.aggiungi(nube, l.map { File(it.ref) }, qui, dopo)} files in the upload queue" } catch (x: Exception) { Sbagli.riga("Couldn't upload", x) } }; scelti = emptySet() }
            } } }
            if (caricamenti) Caricamenti({ caricamenti = false }, riprova = { Nube.drive?.let { Carica.riprova(it) }; caricamenti = false }, pulisci = { Carica.pulisci(); caricamenti = false })
            apriCon?.let { e -> ScegliProgramma(e.name, { apriCon = null }) { app -> apriCon = null; scope.launch {
                avviso = "Opening ${e.name}…"
                avviso = withContext(Dispatchers.IO) { try { ApriCon.lancia(app, if (disco != null) File(e.ref) else Apri.scarica(drive, e)) } catch (x: Exception) { Sbagli.riga("Couldn't open it", x, disco != null) } }
            } } }
            // la barra in fondo, come in ogni programma di file: quanti, quanti scelti, quanto pesano
            if (!pieno) Row(Modifier.fillMaxWidth().background(Tinte.sunk).heightIn(min = 32.dp).padding(horizontal = Spazi.largo, vertical = Spazi.stretto), verticalAlignment = Alignment.CenterVertically) {
                val sel = scelti.mapNotNull { perRef[it] }
                val peso = sel.sumOf { it.size.coerceAtLeast(0) }
                // nei Doppioni la riga del telefono: quanti gruppi, quanto si libera, quanti simili
                val riassunto = if (ref == Speciali.DUPS) com.the151universe.storage.Index.duplicates().let { d ->
                    "${numero(d.size)} " + (if (d.size == 1) "group" else "groups") + " · " + misura(d.sumOf { it.wasted }) + " to free" }
                    else if (ref == Speciali.SIMILAR) com.the151universe.storage.Index.similar().size.let { n -> "${numero(n)} " + if (n == 1) "group" else "groups" }
                    // #cl12 Whole library: il conto onesto, quante foto e video vivi mostra adesso (lo stesso di «About the cloud list»)
                    else if (ref == Speciali.ALL && lista) remember(voci) { com.the151universe.storage.Index.quanteInLibreria() }.let { n -> "${numero(n)} photos and videos" } else null
                val quante = if (universale) trovati?.let { t -> t.count { !Speciali.eTitolo(it) }.let { n -> "${com.the151universe.storage.Scritte.contoTetto(if (trovatiOltre) n + 1 else n, com.the151universe.storage.Index.TETTO_RICERCA)} found in the whole cloud" } }
                    else remember(voci) { voci?.let { v -> PerLista.di(v, "conta") { conta(v) } } }
                // il conto non contraddice lo schermo («24 files» con 0 foto visibili in Sort mode)
                // nascoste DAL MODO = prima/dopo il SOLO filtro del modo (prima ci finivano dentro anche la ricerca e i file in partenza)
                val nascosteDalModo = if (!smista || voci == null) 0 else remember(coppiaMostrate) { coppiaMostrate.first.count { !it.isDir && Tipi.isMedia(it.name) } - mostrate.count { !it.isDir && Tipi.isMedia(it.name) } }
                val conto = when {
                    voci == null -> if (attesaLunga) (if (disco != null) "Reading this PC…" else "Reading the cloud…") else null
                    nascosteDalModo > 0 && mostrate.none { !it.isDir && Tipi.isMedia(it.name) } -> (riassunto ?: quante) + " · all hidden by Sort mode"
                    nascosteDalModo > 0 -> (riassunto ?: quante) + " · ${numero(nascosteDalModo)} hidden by Sort mode"
                    else -> riassunto ?: quante
                }
                // «N SELECTED» lo dice già la barra della selezione; qui solo quanto pesa, se pesa
                Text(listOfNotNull(conto, if (sel.isNotEmpty() && peso > 0) "${numero(sel.size)} selected · " + misura(peso) else null).joinToString(" · "), // lo stesso «·» ovunque (prima 26 px qui e 11 px dentro)
                    fontFamily = Caratteri.mono, fontSize = Testo.meta, color = Tinte.inkMuted, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Carica.riga?.let { r ->
                    // un clic: la lista dei caricamenti, come il foglio «Uploads» del telefono (Try again, Clear)
                    Text(r, fontFamily = Caratteri.mono, fontSize = Testo.meta, color = Tinte.ink, modifier = Modifier.padding(end = Spazi.medio).premi(onClick = { caricamenti = true }))
                    if (r.startsWith("Uploading")) Text("STOP", fontFamily = Caratteri.condensed, fontWeight = FontWeight.Bold, fontSize = Testo.label, letterSpacing = Testo.passo, color = Tinte.ink,
                        modifier = Modifier.padding(end = Spazi.medio).premi(onClick = { Carica.ferma() }))
                }
                // #q4ns il lavoro di sposta/copia che va dietro
                viaggio?.let { Text(it, fontFamily = Caratteri.mono, fontSize = Testo.meta, color = Tinte.ink, modifier = Modifier.padding(end = Spazi.medio)) }
                avviso?.let { Text(it, fontFamily = Caratteri.mono, fontSize = Testo.meta, color = Tinte.ink, modifier = Modifier.premi(onClick = { avviso = null })) }
                // UNDO è un'azione, inchiostro (il vermiglio è dell'errata)
                annulla?.let { u -> Text("UNDO", fontFamily = Caratteri.condensed, fontWeight = FontWeight.Bold, fontSize = Testo.label, letterSpacing = Testo.passo, color = Tinte.ink,
                    modifier = Modifier.padding(start = Spazi.medio).premi(onClick = { annulla = null; u() })) }
            }
        }
    }
    // il visore copre il posto intero ed entra in dissolvenza con la scala 0.97 → 1 in 200 ms;
    // e chiudendo esce allo stesso modo in 150 ms (prima spariva a taglio): l'ultima foto resta il tempo di sfumare
    var ultimaGuardata by remember { mutableStateOf<Int?>(null) }
    guarda?.let { if (it != ultimaGuardata) SideEffect { ultimaGuardata = it } }
    androidx.compose.animation.AnimatedVisibility(guarda != null, Modifier.fillMaxSize(),
        enter = androidx.compose.animation.fadeIn(Moto.medio()) + androidx.compose.animation.scaleIn(Moto.medio(), initialScale = 0.97f),
        exit = androidx.compose.animation.fadeOut(Moto.corto()) + androidx.compose.animation.scaleOut(Moto.corto(), targetScale = 0.97f)) {
    (guarda ?: ultimaGuardata)?.let { g0 ->
        val uscendo = guarda == null
        val v = fila()
        if (v.isEmpty()) { if (!uscendo && !attendoMucchio) guarda = null; return@let }   // aperto finché arrivano le 20 nuove
        val g = g0.coerceIn(0, v.lastIndex)
        if (g != g0 && !uscendo) SideEffect { guarda = g }   // il segno torna dentro la fila
        val e = v[g]
        // il posto sotto non sente i clic né la rotella (come DentroFile): il visore lo copre tutto
        Box(Modifier.fillMaxSize().pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } }) { Visore(drive, v, g, stelle.ha(stellaDi(e)) && giro >= 0,
            vai = { indietro = it < g; guarda = it; try { fuoco.requestFocus() } catch (_: Exception) {} }, chiudi = { guarda = null; try { fuoco.requestFocus() } catch (_: Exception) {} },
            stella = { stellaSu(listOf(e)) }, cestina = { buttaSubito(listOf(e)) },
            azioni = menuPer(e, listOf(e)).filter { it.label != "Open" && !it.label.startsWith("Add to fav") && !it.label.startsWith("Remove from fav") },
            // dopo ogni giudizio la tastiera torna al pannello (frecce e A/S/D sempre vive)
            giudica = { t -> giudica(e, t, g, v.size); try { fuoco.requestFocus() } catch (_: Exception) {} },
            // in Random le frecce e la rotella passano anche da un mucchio all'altro, come ← →
            prima = if (ref == Speciali.RANDOM && pescata > 0) ({ indietro = true; mucchioPrima(); try { fuoco.requestFocus() } catch (_: Exception) {} }) else null,
            dopo = if (ref == Speciali.RANDOM) ({ indietro = false; mucchioDopo(); try { fuoco.requestFocus() } catch (_: Exception) {} }) else null,
            // le uguali e le simili (percorsi), già una dopo l'altra nella fila: il visore dice «look-alike 1 of 2»
            gemelle = remember(e.path, lista, giro) { if (disco != null || !lista) emptyList() else try {
                com.the151universe.storage.Index.vicini(e.path) } catch (_: Exception) { emptyList() } },
            // l'avviso e «Undo» anche sopra la foto: prima solo nella riga in fondo, sotto il visore («I'm afraid I'm deleting wrong stuff»)
            avviso = avviso, annulla = annulla?.let { u -> { annulla = null; u() } },
            // in Random, Random day e On this day la riga della data no (F resta)
            rigaData = ref != Speciali.RANDOM && ref != Speciali.RANDOMDAY && ref != Speciali.TODAY, uscendo = uscendo) }
    }
    }
    }
}

/** #cl12 la larghezza del menu dell'ordine (la parola più lunga, «OLDEST», più la spunta). */
private val MENU_ORDINE = 150.dp
