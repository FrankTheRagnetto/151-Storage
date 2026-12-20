package com.the151universe.storage.pc

import com.the151universe.storage.Chiavi
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import androidx.compose.ui.window.WindowPlacement
import kotlin.system.exitProcess
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.res.painterResource
import java.io.File
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** I quattro posti del telefono, coi suoi nomi e le sue icone; «Phone» sul PC sono le cartelle del PC. */
enum class Posto(val nome: String, val icona: String, val tinta: Color) {
    Media("MEDIA", "ic_photos", Tinte.photo),
    Docs("DOCS", "ic_documents", Tinte.docs),
    Pc("THIS PC", "ic_folder", Tinte.folder),
    Cloud("CLOUD", "ic_cloud", Tinte.cloud);
    /** Il nome del posto nella [Storia] (Q): lo stesso che usa il pannello. */
    val chiave: String get() = name.lowercase()
}

fun main(args: Array<String>) {
    com.the151universe.storage.Ospite.app = Lista.OspitePc
    // la legge della data legge il registro delle date sistemate a mano; le copie del Sorter sono file del cloud
    Casa.date
    // le date scelte dei lavori a metà nel registro, prima che una pulizia le butti (poi salgono col primo giro)
    Thread({ try { val n = com.the151universe.storage.sort.Lavori(File(Casa.datiSorter, "lavori.json")).raccogliDate(Casa.date); if (n > 0) System.err.println("151Storage: $n date scelte nel registro") } catch (_: Exception) {} }, "151-date-scelte").apply { isDaemon = true }.start()
    try { Casa.cloud()?.takeIf { it.base.isBlank() }?.let { c -> com.the151universe.storage.LeggeData.copieDelCloud = listOf(Nuvola.cartellaLocale(c.label + ":", "").path to "") } } catch (_: Exception) {}
    // i gesti dell'utente (A, S, cestino, spostamenti del cloud) nel giornale del giorno di questo PC
    com.the151universe.storage.Giornale.attivo = com.the151universe.storage.Giornale(Casa.dati, "pc")
    // #cl12 lotto F: le stelle di file spariti già imparate: la colonna dei Favourites a freddo ha già il numero della vista
    com.the151universe.storage.Preferiti.carica(File(Casa.config, "preferiti-mancanti.json"))
    // la cartella di «Move to Club» (tolto il 02/12, #mv02): niente di quella scelta resta sul PC
    try { File(Casa.config, "anni.json").delete() } catch (_: Exception) {}
    // `--data <file>`: la data di scatto letta dentro un file del PC, con la regola del telefono.
    if (args.firstOrNull() == "--data") { println(com.the151universe.storage.CloudList.fileDate(File(args[1])) ?: "illeggibile"); exitProcess(0) }
    // `--cerca <remote rclone> <parole>`: la ricerca in tutto il cloud dalla lista del PC (sola lettura).
    if (args.firstOrNull() == "--cerca") {
        val c = DaRclone.remote()[args.getOrNull(1)] ?: run { System.err.println("no cloud"); exitProcess(2) }
        val d = c.apri(); Lista.prepara(d); val t0 = System.nanoTime()
        val r = com.the151universe.storage.Index.search(Lista.casa, d, args.drop(2).joinToString(" ")) ?: emptyList()
        println("${r.size} trovati in ${(System.nanoTime() - t0) / 1_000_000} ms: " + r.take(4).joinToString(" | ") { it.path })
        exitProcess(0)
    }
    // `--lista <remote rclone> [forza]`: la lista di tutto il cloud fatta dal PC (cloud in sola lettura), Oggi e Random, ed esce.
    if (args.firstOrNull() == "--lista") {
        val c = DaRclone.remote()[args.getOrNull(1)] ?: run { System.err.println("no cloud"); exitProcess(2) }
        val d = c.apri(); val t0 = System.nanoTime()
        val ok = Lista.prepara(d, forza = "forza" in args) { println(it) }
        val I = com.the151universe.storage.Index
        val oggi = I.mmdd(java.util.Calendar.getInstance())
        val m = com.the151universe.storage.CloudList.meta(Lista.casa, d)
        println("lista ${if (ok) "pronta" else "NON pronta"} in ${(System.nanoTime() - t0) / 1_000_000} ms: ${m?.optInt("media")} foto e video, ${m?.optInt("files")} file, ${m?.optInt("dirs")} cartelle")
        println("oggi $oggi: " + I.onThisDay(oggi).joinToString(", ") { (y, l) -> "$y ${l.size}" }.ifEmpty { "niente" })
        println("random: " + I.random(3).joinToString(" | ") { it.path })
        println("un giorno a caso: ${I.randomDay()}")
        if ("senza-doppioni" !in args) { val t1 = System.nanoTime(); Lista.doppioni(d) { println(it) }
            println("doppioni: ${I.duplicates().size} gruppi in ${(System.nanoTime() - t1) / 1_000_000} ms") }
        println("simili: ${I.similar().size} gruppi")
        // `fuori=<cartella>`: quanti doppioni resterebbero senza quella cartella (solo in memoria: il cloud non si tocca)
        args.firstOrNull { it.startsWith("fuori=") }?.let { a -> I.fuoriAdesso(I.fuori + a.removePrefix("fuori=").trim('/'))
            println("senza ${I.fuori}: doppioni ${I.duplicates().size} gruppi, simili ${I.similar().size} gruppi") }
        exitProcess(0)
    }
    // #8uqu `--giornale <remote>`: la lista, visti/stelle/date allineati, il file dei giorni di scatto e il giornale di questo
    // PC nel cloud (le sole due scritture); una riga: foto, giudicate, giorni, giorni tutti giudicati.
    if (args.firstOrNull() == "--giornale") {
        val c = DaRclone.remote()[args.getOrNull(1)] ?: run { System.err.println("no cloud"); exitProcess(2) }
        val d = c.apri(); val t0 = System.nanoTime()
        val ok = Lista.prepara(d)
        if (!ok) { System.err.println("list not ready"); exitProcess(1) }
        Giudice.visti.allinea(d); Casa.stelle.allinea(d); Casa.date.allinea(d)
        val g = GiornalePc.conto(d) ?: run { System.err.println("list not ready"); exitProcess(1) }
        val scritto = com.the151universe.storage.Giornale.pubblicaGiorni(d, "pc", g)
        val gn = com.the151universe.storage.Giornale.attivo!!
        val salito = gn.sali(d)
        val oggi = com.the151universe.storage.Giornale.giorno(System.currentTimeMillis())
        println("giornale: ${g.media} media · ${g.giudicate} judged · ${g.shot.size} days · ${g.shot.values.count { it[1] >= it[0] }} all judged · " +
            "days file ${if (scritto) "written" else "unchanged"} · ${gn.dev} today ${gn.di(oggi)} · journal ${if (salito) "written" else "already up"} · ${(System.nanoTime() - t0) / 1_000_000} ms")
        exitProcess(0)
    }
    // #rf06 `--stati <remote> <cartella> [sottocartella]`: quanto ci mette lo stato (judged, colori, date) delle cartelle a
    // comparire, aprendo <cartella>, poi una sua sottocartella, poi di nuovo <cartella>: la stessa strada delle righe del
    // PC ([Giudice.subito] e [Giudice.conta]). Sola lettura del cloud.
    if (args.firstOrNull() == "--stati") {
        val c = DaRclone.remote()[args.getOrNull(1)] ?: run { System.err.println("no cloud"); exitProcess(2) }
        val d = c.apri(); Giudice.visti.allinea(d); Casa.stelle.allinea(d); Casa.date.allinea(d)
        val dir = args.getOrNull(2)?.trim('/') ?: run { System.err.println("which folder?"); exitProcess(2) }
        fun apri(p: String): List<com.the151universe.storage.CloudEntry> {
            val ref = d.resolveDir(p, false) ?: run { System.err.println("not found: $p"); exitProcess(2) }
            val t0 = System.nanoTime()
            val sotto = d.list(ref, p).filter { it.isDir && !it.name.startsWith(".") }
            val tElenco = (System.nanoTime() - t0) / 1_000_000
            val subito = sotto.count { Giudice.subito(d, it) != null }
            val tempi: List<Long> = runBlocking {
                sotto.map { e -> async(Dispatchers.IO) { Giudice.conta(d, e); (System.nanoTime() - t0) / 1_000_000 } }.map { it.await() }
            }
            println("apri $p: elenco $tElenco ms · ${sotto.size} cartelle · stato già lì $subito/${sotto.size} · ultimo stato a ${tempi.maxOrNull() ?: 0} ms" +
                (if (tempi.isNotEmpty()) " (mediana ${tempi.sorted()[tempi.size / 2]} ms)" else ""))
            return sotto
        }
        val sotto = apri(dir)
        val figlia = args.getOrNull(3)?.trim('/')?.let { "$dir/$it" } ?: sotto.firstOrNull()?.path?.trim('/')
        if (figlia != null) apri(figlia)
        apri(dir)
        Giudice.memo.salva()
        exitProcess(0)
    }
    // `--elenca <remote rclone>`: prova senza finestra, elenca la radice del cloud (sola lettura) ed esce.
    if (args.firstOrNull() == "--elenca") {
        val c = DaRclone.remote()[args.getOrNull(1)] ?: Casa.cloud() ?: run { System.err.println("no cloud"); exitProcess(2) }
        val t0 = System.nanoTime()
        val v = c.apri().list("/", "")
        println("cloud ok: ${v.size} voci nella radice, ${v.count { it.isDir }} cartelle, ${(System.nanoTime() - t0) / 1_000_000} ms")
        exitProcess(0)
    }
    // `--stella <remote> <percorso> on|off` e `--stelle <remote>`: le stelle dal PC senza finestra (prove fra apparecchi).
    if (args.firstOrNull() == "--stella" || args.firstOrNull() == "--stelle") {
        val c = DaRclone.remote()[args.getOrNull(1)] ?: run { System.err.println("no cloud"); exitProcess(2) }
        val d = c.apri(); val s = Casa.stelle
        s.allinea(d)
        if (args[0] == "--stella") { s.metti(listOf(Chiavi.CLOUD + args[2].trimStart('/')), args.getOrNull(3) != "off"); s.allinea(d) }
        println("stelle: " + s.tutte().joinToString(", ").ifEmpty { "nessuna" })
        exitProcess(0)
    }
    // #so05 passo 2 `--visti <remote> <cartella> [file on|off]`: i «visti» (A) di una cartella del cloud e la sua barra, dal PC
    // senza finestra (lo stesso registro e la stessa legge del visore); con un file, A (on) o toglierlo (off). Prove fra apparecchi.
    if (args.firstOrNull() == "--visti") {
        val c = DaRclone.remote()[args.getOrNull(1)] ?: run { System.err.println("no cloud"); exitProcess(2) }
        val d = c.apri(); val v = Giudice.visti
        v.allinea(d); Casa.stelle.allinea(d); Casa.date.allinea(d)
        val dir = args.getOrNull(2)?.trim('/') ?: run { System.err.println("which folder?"); exitProcess(2) }
        args.getOrNull(3)?.let { f -> v.metti(listOf(Chiavi.CLOUD + "$dir/" + f.trim('/')), args.getOrNull(4) != "off"); v.allinea(d) }
        val ref = d.resolveDir(dir, false) ?: run { System.err.println("not found: $dir"); exitProcess(2) }
        val voci = d.list(ref, dir).filter { !it.name.startsWith(".") }
        for (e in voci.filter { !it.isDir && com.the151universe.storage.Tipi.isMedia(it.name) })
            println((if (Casa.stelle.ha(Chiavi.cloud(e.path))) "★ " else if (v.ha(Chiavi.cloud(e.path))) "✓ " else "  ") + e.name)
        val a = com.the151universe.storage.Giudizio.di(dir, voci, Giudice::giudicata) { x -> com.the151universe.storage.CloudList.eletta(Lista.casa, x) }
        println("cartella: " + a.testo() + " · " + a.colore)
        exitProcess(0)
    }
    // #so05 `--data <remote> <percorso> [AAAA-MM-GG hh:mm | undo]`: la data di un file del cloud secondo la legge, e il suo
    // «Fix date» / «Undo last fix» dal PC senza finestra (la stessa strada del visore: CorreggiData), per le prove fra apparecchi.
    if (args.firstOrNull() == "--data-cloud") {
        val c = DaRclone.remote()[args.getOrNull(1)] ?: run { System.err.println("no cloud"); exitProcess(2) }
        val d = c.apri(); val reg = Casa.date; reg.allinea(d)
        val p = args[2].trim('/')
        val e = d.info(com.the151universe.storage.WebDav.encPath(p).trimEnd('/')) ?: d.info(p) ?: run { System.err.println("not found: $p"); exitProcess(2) }
        val el = com.the151universe.storage.CloudList.eletta(Lista.casa, e)
        fun riga(x: com.the151universe.storage.LeggeData.Eletta?) = x?.let { com.the151universe.storage.LeggeData.testo(it.ms) + " (" + it.fonte.parole + ")" } ?: "none"
        println("prima: " + riga(el) + " · orologio lassù " + com.the151universe.storage.LeggeData.testo(e.mtime))
        val cosa = args.drop(3).joinToString(" ")
        if (cosa.isNotEmpty()) {
            val r = if (cosa == "undo") com.the151universe.storage.CorreggiData.annullaCloud(d, reg, e, el?.ms)
                else com.the151universe.storage.CorreggiData.cloud(d, reg, e, com.the151universe.storage.LeggeData.leggiTesto(cosa) ?: run { System.err.println("bad date"); exitProcess(2) }, el?.ms)
            println("esito: " + r.messaggio)
            val dopo = d.info(e.ref) ?: e
            println("dopo: " + riga(com.the151universe.storage.CloudList.eletta(Lista.casa, dopo)) + " · orologio lassù " + com.the151universe.storage.LeggeData.testo(dopo.mtime))
        }
        exitProcess(0)
    }
    // #sj8z `--ordine <remote> <cartella> [oldest|newest]`: la fila che la finestra mostra (ordina vero), con la data
    // mostrata e il momento con cui ordina — sola lettura, per misurare prima/dopo sulle cartelle vere
    if (args.firstOrNull() == "--ordine") {
        val c = DaRclone.remote()[args.getOrNull(1)] ?: run { System.err.println("no cloud"); exitProcess(2) }
        val d = c.apri(); Lista.prepara(d); Casa.date.allinea(d)
        com.the151universe.storage.CloudList.allineaDentro(Lista.casa, d)
        val p = args.getOrNull(2)?.trim('/') ?: run { System.err.println("which folder?"); exitProcess(2) }
        val v = d.list(com.the151universe.storage.WebDav.encPath(p), p)
        val o = if (args.getOrNull(3) == "newest") Ordine.Newest else Ordine.Oldest
        for (e in ordina(v, o)) if (!e.isDir) println(e.name + "\t" + giorno(DateVive.mostrata(e)) + "\t" +
            com.the151universe.storage.LeggeData.momentoTesto(com.the151universe.storage.Livelli.momento(DateVive.mostrata(e), e.mtime)))
        exitProcess(0)
    }
    // #dt06 `--passata-date <remote> <cartella> <mount in sola lettura> [--scrivi]`: la passata della flotta sulle date.
    if (args.firstOrNull() == "--passata-date") { PassataDate.via(args.drop(1)); exitProcess(0) }
    // #dt06 `--esegui-lista <remote> <file.tsv>`: righe «percorso\tcartella di arrivo» (o «-» = cestino dell'app), dopo il sì dell'utente
    if (args.firstOrNull() == "--esegui-lista") { PassataDate.esegui(args.drop(1)); exitProcess(0) }
    // `--foto <file.png> <remote rclone> [cartella]`: la finestra disegnata senza schermo, per le prove (sola lettura).
    if (args.firstOrNull() == "--foto") { Foto.scatta(File(args[1]), DaRclone.remote()[args.getOrNull(2)], args.drop(3).joinToString(" ")); Anteprime.salvaDate(); exitProcess(0) }
    // `pc:<cartella>`, `media:`, `docs:`, `cloud:<cartella>`: la finestra si apre già lì (prove su uno schermo finto, «Apri con»)
    finestra(args.firstOrNull { a -> listOf("pc:", "media:", "docs:", "cloud:").any { a.startsWith(it) } } ?: "")
}

/** Il tema di tutta la finestra, alla scala dello schermo. Usato anche dalle foto delle prove. */
@Composable
fun Vestito(scala: Float, dentro: @Composable () -> Unit) {
    val base = LocalDensity.current
    // se Java sa già la scala (un giorno sotto Wayland vero) non la si raddoppia
    val d = if (base.density >= 1.2f) base else Density(scala, 1f)
    // tieni premuto a 300 ms invece dei 500 di fabbrica («tieni premuto lento»): vale per tutta l'app
    val vcBase = androidx.compose.ui.platform.LocalViewConfiguration.current
    val vc = remember(vcBase) { object : androidx.compose.ui.platform.ViewConfiguration by vcBase { override val longPressTimeoutMillis = 300L } }
    CompositionLocalProvider(LocalDensity provides d, androidx.compose.ui.platform.LocalViewConfiguration provides vc) {
        MaterialTheme(
            // l'azione è inchiostro, come `colorPrimary` del telefono; il vermiglio resta all'errata
            colorScheme = darkColorScheme(primary = Tinte.ink, onPrimary = Tinte.board, secondary = Tinte.ink, onSecondary = Tinte.board,
                background = Tinte.board, surface = Tinte.raised, onSurface = Tinte.ink, surfaceVariant = Tinte.seam, outline = Tinte.seamStrong,
                error = Tinte.vermilion),
            // ogni scritta senza carattere (campi, etichette, menu di Material) cade su Archivo, non sul
            // carattere di sistema (prima 52 Text su 219)
            typography = Typography().let { t ->
                fun a(x: TextStyle) = x.copy(fontFamily = Caratteri.archivo)
                Typography(displayLarge = a(t.displayLarge), displayMedium = a(t.displayMedium), displaySmall = a(t.displaySmall),
                    headlineLarge = a(t.headlineLarge), headlineMedium = a(t.headlineMedium), headlineSmall = a(t.headlineSmall),
                    titleLarge = a(t.titleLarge), titleMedium = a(t.titleMedium), titleSmall = a(t.titleSmall),
                    bodyLarge = a(t.bodyLarge), bodyMedium = TextStyle(fontFamily = Caratteri.archivo, color = Tinte.ink), bodySmall = a(t.bodySmall),
                    labelLarge = a(t.labelLarge), labelMedium = a(t.labelMedium), labelSmall = a(t.labelSmall))
            },
        ) {
            // il fuoco che si vede su ogni bottone e voce, e frecce/E/Q dove nessuno dentro li prende
            CompositionLocalProvider(androidx.compose.foundation.LocalIndication provides AnelloFuoco) {
                Box(Modifier.fillMaxSize().tastiera(), propagateMinConstraints = true) { dentro() }
            }
        }
    }
}

/** #cl12 l'area utile dello schermo (senza pannelli), in unità della finestra; null senza schermo (prove). */
object Schermo {
    fun area(): Pair<Int, Int>? = try {
        if (java.awt.GraphicsEnvironment.isHeadless()) null
        else java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().maximumWindowBounds.let { it.width to it.height }.takeIf { it.first > 0 && it.second > 0 }
    } catch (_: Exception) { null }

    /** [misura] stretta dentro [area]: mai più larga né più alta dello schermo. */
    fun dentro(misura: Pair<Int, Int>, area: Pair<Int, Int>? = area()): Pair<Int, Int> =
        if (area == null) misura else minOf(misura.first, area.first) to minOf(misura.second, area.second)
}

fun finestra(cartella: String = "") {
    val scala = Scala.leggi()
    // #cl12 (finestra.json diceva 2550×1374 su uno schermo da 1920: la finestra si apriva più larga dello schermo)
    val (w, h) = Schermo.dentro(Casa.finestra())
    application {
        // si apre ingrandita come un altro programma (electron `win.maximize`) e
        // Health; la misura salvata è quella che torna togliendo l'ingrandimento
        val stato = rememberWindowState(placement = WindowPlacement.Maximized, width = w.dp, height = h.dp)
        // il video a tutto schermo (C37): la finestra va a tutto schermo e torna com'era (anche ingrandita)
        val intero = remember { SchermoIntero() }
        var prima by remember { mutableStateOf(WindowPlacement.Floating) }
        intero.finestra = { su ->
            if (su) { prima = stato.placement; stato.placement = WindowPlacement.Fullscreen }
            else stato.placement = prima.takeIf { it != WindowPlacement.Fullscreen } ?: WindowPlacement.Floating
        }
        // uscita dal tutto schermo fatta dal gestore delle finestre: l'app rimette intestazione e lato
        LaunchedEffect(stato.placement) { if (stato.placement != WindowPlacement.Fullscreen && intero.acceso) intero.uscita() }
        Window(onCloseRequest = {
            Anteprime.salvaDate(); Giudice.memo.salva()
            // chiusa ingrandita o a tutto schermo: si ricorda la misura della finestra libera, non quella dello schermo
            if (stato.placement == WindowPlacement.Floating) Casa.salvaFinestra(stato.size.width.value.toInt(), stato.size.height.value.toInt())
            exitApplication()
        }, title = "151 Storage", state = stato, icon = painterResource("icona.png")) {
            window.minimumSize = java.awt.Dimension((820 * scala).toInt(), (560 * scala).toInt())
            // un clic sulla barra di mpv porta il fuoco sulla tela AWT del video: Compose non sente più i tasti
            // e Esc «non usciva» dal tutto schermo (la finestra restava piena, barra sparita). Qui Esc si prende a
            // livello di finestra, qualunque cosa abbia il fuoco. Provato sul kwin finto che l'uscita rimette barra e misura.
            androidx.compose.runtime.DisposableEffect(Unit) {
                val kfm = java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager()
                val disp = java.awt.KeyEventDispatcher { ev ->
                    if (ev.id == java.awt.event.KeyEvent.KEY_PRESSED && ev.keyCode == java.awt.event.KeyEvent.VK_ESCAPE && intero.acceso) { intero.metti(false); true } else false
                }
                kfm.addKeyEventDispatcher(disp)
                onDispose { kfm.removeKeyEventDispatcher(disp) }
            }
            Box {
                SalitaGpu() // sotto l'app: le anteprime scaldate salgono sulla scheda video, invisibili (vedi Riscaldo)
                CompositionLocalProvider(LocalFinestraVera provides true, LocalSchermoIntero provides intero) { Vestito(scala) { App(cartella = cartella) } }
            }
            // mostrata, mai più grande dello schermo (un gestore delle finestre che non ingrandisce la lascia libera
            // alla misura salvata): si stringe all'area utile
            LaunchedEffect(Unit) { Schermo.area()?.let { (sw, sh) ->
                if (stato.placement == WindowPlacement.Floating && (window.width > sw || window.height > sh)) {
                    val (cw, ch) = Schermo.dentro(window.width to window.height, sw to sh)
                    stato.size = androidx.compose.ui.unit.DpSize((stato.size.width.value * cw / window.width).dp, (stato.size.height.value * ch / window.height).dp)
                }
            } }
            // Media scaldato dietro appena la finestra c'è (se non si apre già su Media): vedi Riscaldo
            LaunchedEffect(Unit) { if (cartella != "media:") { delay(Riscaldo.DOPO_MS); Riscaldo.media(scala, window.contentPane.width, window.contentPane.height) } }
        }
    }
}

/**
 * La prima apertura di Media in un'app appena avviata perdeva 3-4 fotogrammi (blocchi del filo dello schermo di 20-89 ms,
 * #f89k, banco 01/12): la lista letta dopo il clic, e la griglia composta col codice ancora interpretato (non classi da
 * caricare: con l'archivio CDS delle classi uguale). Allora, poco dopo l'avvio, Media si compone e si disegna una volta
 * in memoria, fuori dallo schermo e fuori dal suo filo (come `Foto`): lista, griglia, celle, anteprime. Al clic su MEDIA
 * la lista c'è già (`UltimeListe`, come dopo una visita), i conti su tutta la lista pure ([PerLista]) e il codice ha già
 * girato. Niente di visibile: le anteprime in sottofondo (`preparaTutte`) partono solo dal Media vero ([LocalRiscaldo]).
 */
object Riscaldo {
    const val DOPO_MS = 1500L
    private const val TETTO_MS = 15_000L
    private const val SALITA_TETTO = 120

    /**
     * La scena qui sopra disegna in memoria: le anteprime restano immagini della RAM, e il primo fotogramma del Media vero
     * le caricava tutte sulla scheda video (le 20 in vista nel banco, 320 px, `_nDrawPicture`). Finito il riscaldo, le stesse immagini
     * (stessa istanza = stessa texture nella cache di Skia) passano dal disegno vero della finestra ([SalitaGpu]).
     */
    val daSalire = mutableStateOf<List<androidx.compose.ui.graphics.ImageBitmap>>(emptyList())

    fun media(scala: Float, w: Int, h: Int) {
        if (w < 200 || h < 200) return
        Thread({
            try {
                val scena = androidx.compose.ui.ImageComposeScene(w, h, Density(1f)) {
                    CompositionLocalProvider(LocalRiscaldo provides true) {
                        Vestito(scala) { Box(Modifier.fillMaxSize().background(Posto.Media.tinta)) { RaccoltaPc("media") } }
                    }
                }
                // un fotogramma ogni 50 ms finché la lista è arrivata e la griglia disegnata, poi qualche altro per le anteprime
                var t = 0L; val fine = System.currentTimeMillis() + TETTO_MS; var dopo = -1
                while (System.currentTimeMillis() < fine && dopo != 0) {
                    Thread.sleep(50); t += 50_000_000L; scena.render(t).close()
                    if (dopo < 0 && UltimeListe.tutto["media"] != null) dopo = 20 else if (dopo > 0) dopo--
                }
                scena.close()
                daSalire.value = Anteprime.ultimeInMemoria(SALITA_TETTO)
            } catch (e: Throwable) { System.err.println("riscaldo: $e") }
        }, "riscaldo-media").apply { isDaemon = true; priority = Thread.MIN_PRIORITY; start() }
    }
}

/**
 * Le anteprime di [Riscaldo.daSalire] disegnate dalla finestra vera, 8 per fotogramma, in un punto solo sotto l'app e
 * quasi trasparenti: Skia le carica sulla scheda video adesso, a finestra ferma, non al primo clic su MEDIA.
 */
@Composable
fun SalitaGpu() {
    val tutte = Riscaldo.daSalire.value
    if (tutte.isEmpty()) return
    var da by remember(tutte) { mutableStateOf(0) }
    val pezzo = tutte.subList(da, minOf(da + 8, tutte.size))
    androidx.compose.foundation.Canvas(Modifier.size(1.dp)) {
        pezzo.forEach { drawImage(it, dstSize = androidx.compose.ui.unit.IntSize(1, 1), alpha = 0.02f) }
    }
    LaunchedEffect(tutte, da) {
        androidx.compose.runtime.withFrameNanos { }
        if (da + 8 >= tutte.size) Riscaldo.daSalire.value = emptyList() else da += 8
    }
}

/** Vero dentro la composizione di [Riscaldo]: niente lavori che solo il Media vero deve far partire. */
val LocalRiscaldo = staticCompositionLocalOf { false }

@Composable
fun App(primo: Collegamento? = null, cartella: String = "") {
    // «pc:<cartella>» (le foto delle prove) apre This PC
    var posto by remember { mutableStateOf(when { cartella.startsWith("pc:") -> Posto.Pc; cartella == "media:" -> Posto.Media; cartella == "docs:" -> Posto.Docs; else -> Posto.Cloud }) }
    // un solo cloud SFTP con chiave già pronto in rclone: si usa quello, senza domande; più di uno → si sceglie
    var collegamento by remember { mutableStateOf(primo ?: Casa.cloud() ?: DaRclone.remote().values.singleOrNull()?.also { Casa.salvaCloud(it) }) }
    var impostazioni by remember { mutableStateOf(false) }
    // le cartelle collegate girano solo ad app aperta: subito all'apertura, poi ogni pochi minuti (ad app chiusa niente)
    LaunchedEffect(collegamento) {
        val c = collegamento ?: return@LaunchedEffect
        while (true) {
            withContext(Dispatchers.IO) {
                try { Collegate.giroTutti { try { c.apri() } catch (e: Exception) { System.err.println("collegate: ${e.message}"); null } } }
                catch (e: Throwable) { System.err.println("collegate: ${e.message}") }
            }
            delay(Collegate.OGNI_MS)
        }
    }
    // il posto aperto nascosto in Settings › Sections: si mostra il primo ancora acceso (come `applySections` del telefono)
    val qui = if (posto in Sezioni.nascosti) Sezioni.primo() else posto
    // #kb08 Q: il posto di prima sta in un'altra linguetta → si apre quella, il suo pannello si rimette com'era
    val richiesta = Storia.richiesta
    LaunchedEffect(richiesta) { richiesta?.let { r -> Posto.entries.firstOrNull { it.chiave == r.posto }?.let { posto = it } } }
    Column(Modifier.fillMaxSize().background(Tinte.acetate)) {
        // sul computer titolo e linguette stanno su una riga sola: l'altezza va al contenuto; a tutto schermo via (C37)
        if (!LocalSchermoIntero.current.acceso) Row(Modifier.fillMaxWidth().padding(start = 22.dp, end = 14.dp, top = 10.dp), verticalAlignment = Alignment.Bottom) {
            Text("151 STORAGE", fontFamily = Caratteri.condensed, fontWeight = FontWeight.Bold, fontSize = Testo.display, color = Tinte.ink,
                modifier = Modifier.padding(bottom = 12.dp))
            Spacer(Modifier.width(28.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(Spazi.piccolo), verticalAlignment = Alignment.Bottom) {
                // Settings › Sections: i posti nascosti non hanno linguetta
                for (p in Posto.entries) if (p !in Sezioni.nascosti) Linguetta(p, p == qui) { posto = p }
            }
            Spacer(Modifier.weight(1f))
            // le impostazioni del telefono (menu ⋮ e Settings): account del cloud, scollega, la lista del cloud
            Box(Modifier.padding(bottom = 10.dp)) { Bottone("SETTINGS", "ic_more") { impostazioni = true } }
        }
        if (impostazioni) Impostazioni(collegamento, { impostazioni = false }, scollega = { Casa.scollega(); collegamento = null; impostazioni = false; posto = Posto.Cloud },
            cambia = { Casa.scollega(); collegamento = null; impostazioni = false; posto = Posto.Cloud })
        // cambiando posto la tinta gira come la cerniera del telefono (metà subito, il resto in 90 ms) e il
        // posto nuovo entra in dissolvenza; prima un taglio secco
        Box(Modifier.fillMaxSize().background(cerniera(qui.tinta)).entrata(qui, durata = Moto.CERNIERA)) {
            when (qui) {
                Posto.Cloud -> collegamento?.let { CloudPane(it, cartella.removePrefix("cloud:").takeIf { cartella.startsWith("cloud:") } ?: "") } ?: Collega { collegamento = it }
                Posto.Media -> RaccoltaPc("media")
                Posto.Docs -> RaccoltaPc("docs")
                Posto.Pc -> QuestoPc(cartella.removePrefix("pc:").takeIf { cartella.startsWith("pc:") } ?: "")
            }
        }
    }
}

/** Una linguetta da cartellina come sul telefono: quella scelta prende la tinta del suo posto ed è più alta. */
@Composable
fun Linguetta(p: Posto, su: Boolean, tocca: () -> Unit) {
    // il pallino della scelta sta in una casella di 20 come l'icona (prima le linguette dopo saltavano di
    // 12 px); il fondo segue la cerniera; mano e sorvolo
    val h = remember { MutableInteractionSource() }
    val sopra by h.collectIsHoveredAsState()
    Row(
        Modifier.clip(Forme.linguetta).background(cerniera(if (su) p.tinta else if (sopra) Tinte.raised else Tinte.sunk))
            .hoverable(h).premi(onClick = tocca).padding(horizontal = Spazi.largo, vertical = if (su) Spazi.medio else 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) {
            if (su) Box(Modifier.size(8.dp).clip(CircleShape).background(Tinte.onHueDark))
            else Icon(Icone[p.icona], null, tint = Tinte.inkMuted, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(Spazi.medio))
        Text(p.nome, fontFamily = Caratteri.condensed, fontWeight = FontWeight.Bold, fontSize = Testo.body, letterSpacing = Testo.passo,
            color = if (su) Tinte.onHueLight else Tinte.inkMuted)
    }
}

/** Primo avvio: quale cloud. Chi ha rclone sceglie un suo remote SFTP; il resto a mano. */
@Composable
fun Collega(fatto: (Collegamento) -> Unit) {
    val remote = remember { DaRclone.remote() }
    var host by remember { mutableStateOf("") }
    var port by remember { mutableStateOf("22") }
    var user by remember { mutableStateOf("") }
    var key by remember { mutableStateOf(System.getProperty("user.home") + "/.ssh/id_ed25519") }
    var known by remember { mutableStateOf(System.getProperty("user.home") + "/.ssh/known_hosts") }
    var errore by remember { mutableStateOf<com.the151universe.storage.Parole.Errore?>(null) }
    var prova by remember { mutableStateOf(0) }
    Column(Modifier.padding(Spazi.ampio).widthIn(max = 520.dp), verticalArrangement = Arrangement.spacedBy(Spazi.medio)) {
        Text("Connect your cloud", fontSize = Testo.headline, fontFamily = Caratteri.condensed, fontWeight = FontWeight.Bold, color = Tinte.ink)
        for ((nome, c) in remote) Bottone("Use $nome (${c.host})") { Casa.salvaCloud(c); fatto(c) }
        OutlinedTextField(host, { host = it }, label = { Text("Server") }, singleLine = true, modifier = Modifier.scrive())
        OutlinedTextField(port, { port = it }, label = { Text("Port") }, singleLine = true, modifier = Modifier.scrive())
        OutlinedTextField(user, { user = it }, label = { Text("User") }, singleLine = true, modifier = Modifier.scrive())
        OutlinedTextField(key, { key = it }, label = { Text("Key file") }, singleLine = true, modifier = Modifier.scrive())
        OutlinedTextField(known, { known = it }, label = { Text("Known hosts file") }, singleLine = true, modifier = Modifier.scrive())
        // il motivo a parole nel foglietto d'errata, il testo tecnico dietro DETAILS
        val connetti: () -> Unit = {
            val c = Collegamento(host.trim(), port.trim().toIntOrNull() ?: 22, user.trim(), key.trim(), known.trim())
            val no = try { c.apri().check()?.let { com.the151universe.storage.Parole.errore("", it) } } catch (e: Exception) { com.the151universe.storage.Parole.errore(e) }
            if (no == null) { Casa.salvaCloud(c); fatto(c) } else { errore = no; prova++ }
        }
        errore?.let { Box(Modifier.entrata(prova, durata = Moto.CORTO)) { Errata(it, riprova = connetti) } }
        Bottone("CONNECT") { connetti() }
    }
}

/** Il bottone morbido del telefono (`soft_button`): fondo velato, bordo chiaro, scritta condensata. */
@Composable
fun Bottone(testo: String, icona: String? = null, modifier: Modifier = Modifier, acceso: Boolean = false, aiuto: String? = null, cliccabile: Boolean = true, tocca: () -> Unit) {
    // [acceso]: un interruttore acceso (SORT MODE, KEPT nel visore) prende il verde del giudice
    // alto 40, taglio 4, etichetta 14 col passo delle maiuscole, mano, sorvolo in 150 ms;
    // [aiuto] = il nome detto dopo 500 ms (obbligatorio per i bottoni solo-icona), e per i lettori di schermo
    val su = if (acceso) Tinte.onHueLight else Tinte.ink
    val h = remember { MutableInteractionSource() }
    val sopra by h.collectIsHoveredAsState()
    val fondo by animateColorAsState(if (acceso) Tinte.giudicata else if (sopra && cliccabile) Tinte.softEdge else Tinte.softButton, Moto.corto())
    Suggerimento(aiuto, modifier) {
        Row(
            Modifier.height(40.dp).clip(Forme.taglio).background(fondo).hoverable(h).premi(enabled = cliccabile, onClick = tocca)
                .then(if (aiuto != null && testo.isEmpty()) Modifier.semantics { contentDescription = aiuto } else Modifier)
                .padding(horizontal = if (testo.isEmpty()) 10.dp else Spazi.largo),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icona != null) { Icon(Icone[icona], null, tint = su, modifier = Modifier.size(20.dp)); if (testo.isNotEmpty()) Spacer(Modifier.width(Spazi.piccolo)) }
            if (testo.isNotEmpty()) Text(testo, fontFamily = Caratteri.condensed, fontWeight = FontWeight.Bold, fontSize = Testo.label, letterSpacing = Testo.passo, color = su, maxLines = 1)
        }
    }
}

/** Le impostazioni del telefono sul PC: il cloud collegato (cambia, scollega), com'è la lista del cloud. */
@Composable
fun Impostazioni(c: Collegamento?, chiudi: () -> Unit, scollega: () -> Unit, cambia: () -> Unit) {
    var sicuro by remember { mutableStateOf(false) }
    // un file piccolo letto dal disco del PC (la scheda della lista), niente rete: si legge subito
    val lista = remember(c) { c?.let { InfoLista.testo(it) } }
    CopriVideo()   // il dialogo sopra il video (la tela di mpv è una finestra a parte)
    Dialogo(chiudi, "Settings", conferma = { BottoneDialogo("OK", Peso.Primario) { chiudi() } }) {
        // «LINK A FOLDER…» non resta più tagliato dal bordo: aria in fondo e 16 dp di sfumatura che
        // dicono «c'è altro sotto»
        val scorri = rememberScrollState()
        Box(Modifier.width(540.dp).heightIn(max = 640.dp)) {
            Column(Modifier.verticalScroll(scorri).padding(bottom = Spazi.ampio), verticalArrangement = Arrangement.spacedBy(Spazi.medio)) {
                Etichetta("CLOUD ACCOUNT")
                Text(c?.let { "${it.label.ifBlank { it.host }} · ${it.user}@${it.host}" } ?: "No cloud connected", color = Tinte.ink, fontFamily = Caratteri.archivo, fontSize = Testo.body)
                if (c != null) Row(horizontalArrangement = Arrangement.spacedBy(Spazi.piccolo)) {
                    Bottone("CHANGE CLOUD") { cambia() }
                    Bottone(if (sicuro) "SURE? DISCONNECT" else "DISCONNECT") { if (sicuro) scollega() else sicuro = true }
                }
                if (sicuro) Spiega("Only this PC forgets the cloud: nothing in the cloud is deleted, and you can connect again.", colore = Tinte.inkMuted)
                Etichetta("ABOUT THE CLOUD LIST", Modifier.padding(top = Spazi.piccolo))
                Text(lista ?: if (c == null) "—" else "Reading the list…", color = Tinte.ink, fontFamily = Caratteri.archivo, fontSize = Testo.label)
                SezioniImpostazioni()
                // le cartelle collegate del telefono, sul PC («A»): un cloud nuovo per ogni giro, chiuso alla fine
                CartelleCollegate(c?.let { cc -> { cc.apri() } })
            }
            if (scorri.canScrollForward) Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(Spazi.largo)
                .background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Tinte.raised.copy(alpha = 0f), Tinte.raised))))
        }
    }
}
