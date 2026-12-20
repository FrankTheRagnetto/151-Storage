package com.the151universe.storage.pc

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.SwingPanel
import androidx.compose.ui.unit.IntOffset
import com.sun.jna.Native
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.awt.Canvas
import java.awt.Color
import java.io.File
import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.ByteBuffer
import java.nio.channels.SocketChannel
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Il video che parte da solo dentro il Sorter, come nel Sorter Python (in loop, col suono): mpv disegna nella finestra
 * X di un Canvas (`--wid`, il PC gira in XWayland) e si comanda dal suo canale (`--input-ipc-server`): Spazio pausa,
 * ↑/↓ ±2 s. Un mpv solo per tutto il lavoro: cambiare file = `loadfile`, niente processo nuovo a ogni video.
 *
 * 30/11 («videos come up slow and buggy… they open in a separate window»), misurato sul finto kwin:
 * - dopo ogni foto il pannello usciva dalla composizione → mpv chiuso e riacceso: 1072-1208 ms di nero al video dopo
 *   (video→video 77-166 ms). Ora il pannello [SchermoVideo] resta sempre lì (fuori dalla finestra quando non c'è video).
 * - i comandi andavano sul filo dell'interfaccia e aspettavano l'accensione di mpv sotto lo stesso lucchetto: ora una
 *   coda sua, nessun chiamante aspetta mai.
 * - la tela nera copriva l'anteprima finché mpv non aveva il primo fotogramma: ora dopo una foto la tela entra solo
 *   quando mpv dice «playback-restart» ([inOnda]); prima si vede l'anteprima. Fra due video resta e mpv cambia quadro.
 * - una finestra a parte: solo uscite X (`--vo=gpu-next,gpu,x11`, mai Wayland/SDL/DRM che ignorano `--wid`), niente
 *   WAYLAND_DISPLAY/WAYLAND_SOCKET, e senza DISPLAY o senza una tela sullo schermo mpv non parte ([guasto]). Una `wid`
 *   sbagliata fa uscire mpv (BadWindow, provato), mai una finestra sua.
 */
/** [visore] = il video del visore («open natively inside»): una volta sola, con la barra di mpv per il mouse. */
class Mpv(private val wid: Long?, private val visore: Boolean = false) {
    private val sock = File(System.getProperty("java.io.tmpdir"), "151-storage-mpv-${ProcessHandle.current().pid()}-${wid ?: "audio"}.sock")
    private var proc: Process? = null
    @Volatile private var canale: SocketChannel? = null
    /** I comandi vanno in fila su un filo suo: chi chiama (anche l'interfaccia) non aspetta mai mpv. */
    private val coda = Executors.newSingleThreadExecutor { r -> Thread(r, "mpv-ipc").apply { isDaemon = true } }
    @Volatile private var percorso: String? = null
    /** Il file che ha già un fotogramma sullo schermo (null = niente da mostrare). */
    @Volatile var inOnda: String? = null; private set
    /** mpv non può disegnare dentro l'app (manca lo schermo X o non parte): si mostra l'anteprima con un messaggio. */
    @Volatile var guasto = false; private set
    /** mpv è in pausa (la sua proprietà «pause»): da Spazio, dal bottone del visore o dalla sua barra. */
    @Volatile var inPausa = false; private set
    /** Chiamato (da un altro filo) quando [inOnda], [guasto] o [inPausa] cambiano. */
    @Volatile var cambiato: () -> Unit = {}

    /** Gli argomenti di mpv: dentro l'app solo uscite X e la finestra tenuta accesa fra un video e l'altro. */
    internal fun argomenti(): List<String> = buildList {
        add("mpv")
        if (wid != null) { add("--wid=$wid"); add("--vo=gpu-next,gpu,x11"); add("--force-window=yes") } else { add("--no-video"); add("--force-window=no") }
        addAll(listOf("--idle=yes", if (visore) "--loop-file=no" else "--loop-file=inf", "--keep-open=yes", if (visore) "--osc=yes" else "--no-osc",
            "--no-input-default-bindings", "--input-vo-keyboard=no", "--no-terminal", if (System.getenv("STORAGE_MPV_MUTO") == "1") "--ao=null" else "--ao=",
            "--hwdec=auto-safe", "--input-ipc-server=${sock.path}"))
    }

    @Synchronized private fun avvia(): Boolean {
        if (proc?.isAlive == true && canale?.isConnected == true) return true
        if (wid != null && System.getenv("DISPLAY").isNullOrBlank()) { segnaGuasto("no X display"); return false }
        sock.delete()
        proc = try {
            ProcessBuilder(argomenti())
                // nella sessione Wayland mpv vedrebbe WAYLAND_DISPLAY, sceglierebbe Wayland e ignorerebbe --wid (una finestra X)
                .also { if (wid != null) { it.environment().remove("WAYLAND_DISPLAY"); it.environment().remove("WAYLAND_SOCKET") } }
                // quello che mpv dice resta in ~/.cache/151-storage/mpv.log (l'ultimo avvio): prima buttato, il video
                // fermo su «Starting…» non lasciava traccia
                .redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.to(registro())).start()
        } catch (x: Exception) { segnaGuasto("mpv doesn't start: " + (x.message ?: x.javaClass.simpleName)); return false }
        // se l'app muore, il suo mpv non resta acceso da solo
        proc?.let { p -> Runtime.getRuntime().addShutdownHook(Thread { if (p.isAlive) p.destroyForcibly() }) }
        repeat(200) {
            if (sock.exists()) try {
                val c = SocketChannel.open(StandardProtocolFamily.UNIX).apply { connect(UnixDomainSocketAddress.of(sock.toPath())) }
                canale = c
                c.write(ByteBuffer.wrap("{\"command\":[\"observe_property\",1,\"path\"]}\n".toByteArray()))
                c.write(ByteBuffer.wrap("{\"command\":[\"observe_property\",2,\"pause\"]}\n".toByteArray()))
                ascolta(c)
                return true
            } catch (_: Exception) {}
            if (proc?.isAlive != true) { segnaGuasto("mpv stopped at once (exit ${proc?.exitValue()})"); return false }
            Thread.sleep(10)
        }
        segnaGuasto("mpv didn't answer in 2 s"); return false
    }

    /** Perché il video non si vede, a parole (null = va). */
    @Volatile var perche: String? = null; private set
    private fun segnaGuasto(p: String) {
        System.err.println("151Video: guasto: $p"); perche = p
        if (wid != null) { guasto = true; cambiato() }
    }
    private fun registro() = File(System.getProperty("user.home"), ".cache/151-storage/mpv.log").also { it.parentFile.mkdirs() }

    /** Gli eventi di mpv: quale file sta suonando e quando il suo primo fotogramma è sullo schermo. */
    private fun ascolta(c: SocketChannel) = Thread({
        val b = ByteBuffer.allocate(16384); val riga = StringBuilder()
        try {
            while (true) {
                b.clear(); val n = c.read(b); if (n < 0) break
                riga.append(String(b.array(), 0, n))
                while (true) {
                    val i = riga.indexOf("\n"); if (i < 0) break
                    val l = riga.substring(0, i); riga.delete(0, i + 1)
                    val o = try { JSONObject(l) } catch (_: Exception) { continue }
                    when (o.optString("event")) {
                        "property-change" -> when (o.optString("name")) {
                            "path" -> percorso = o.opt("data") as? String
                            "pause" -> o.optBoolean("data").let { p -> if (p != inPausa) { inPausa = p; cambiato() } }
                        }
                        // fra due video la tela resta aperta sull'ultimo fotogramma finché arriva il nuovo: niente lampo
                        "idle" -> metti(null)
                        "playback-restart" -> metti(percorso)
                    }
                }
            }
        } catch (_: Exception) {}
        metti(null)
    }, "mpv-eventi").apply { isDaemon = true; start() }

    private fun metti(p: String?) { if (inOnda != p) { inOnda = p; cambiato() } }

    private fun manda(a: List<Any>) {
        if (!avvia()) return
        try { canale!!.write(ByteBuffer.wrap((JSONObject().put("command", JSONArray(a)).toString() + "\n").toByteArray())) } catch (_: Exception) { canale = null }
    }

    fun comando(vararg a: Any) { val l = a.toList(); try { coda.execute { manda(l) } } catch (_: Exception) {} }

    /** Accende mpv senza file: il primo video poi parte subito. */
    fun accendi() { try { coda.execute { avvia() } } catch (_: Exception) {} }

    fun carica(f: File) = carica(f.path)
    /**
     * Un file o un indirizzo (il cloud passa dal piccolo server del PC, `LocalStream`). la pausa di prima non passa al video dopo (mpv la
     * tiene fra un file e l'altro), e lo stesso video ricaricato riparte da 0.
     */
    fun carica(sorgente: String) { comando("set_property", "pause", false); comando("loadfile", sorgente, "replace", -1, "start=0") }
    fun pausa() = comando("cycle", "pause")
    fun salta(s: Int) = comando("seek", s, "relative")
    fun ferma() = comando("stop")

    /** Chiude solo se è acceso: chiudere non deve mai accendere un mpv nuovo. Aspetta i comandi già in fila. */
    fun chiudi() {
        try { coda.submit { chiudi0() }.get(3, TimeUnit.SECONDS) } catch (_: Exception) { chiudi0() }
        coda.shutdown()
    }

    @Synchronized private fun chiudi0() {
        if (proc?.isAlive != true) { sock.delete(); return }
        try { canale?.write(ByteBuffer.wrap("{\"command\":[\"quit\"]}\n".toByteArray())) } catch (_: Exception) {}
        proc?.let { p -> if (!p.waitFor(1, TimeUnit.SECONDS)) p.destroyForcibly() }
        try { canale?.close() } catch (_: Exception) {}
        sock.delete()
    }
}

/**
 * Lo schermo del video: la tela X e il suo mpv, nati una volta e tenuti per tutto il lavoro (anche fra le foto). Si
 * chiude con [chiudi] quando chi l'ha creato se ne va.
 */
class SchermoVideo(val visore: Boolean = false) {
    // un clic sul video dava il fuoco della tastiera alla
    // tela AWT, e Compose non sentiva più frecce né A/S/D. La tela non lo prende mai.
    internal val tela = Canvas().apply { background = Color.BLACK; isFocusable = false }
    var mpv by mutableStateOf<Mpv?>(null); private set
    /** Il file mostrato ora dentro la tela (segue [Mpv.inOnda], letto da Compose). */
    var inOnda by mutableStateOf<String?>(null); private set
    var guasto by mutableStateOf(false); private set
    /** perché il video non parte, detto sullo schermo (prima «Starting…» per sempre). */
    var perche by mutableStateOf<String?>(null); private set
    private fun rotto(p: String) { System.err.println("151Video: guasto: $p"); perche = p; guasto = true }

    internal suspend fun nasci() {
        if (mpv != null) return
        // la finestra X del Canvas esiste solo quando la tela è sullo schermo: senza, niente mpv (mai una finestra sua)
        // si aspettava `isShowing`, ma finché mpv non ha il primo
        // fotogramma la tela sta fuori dalla finestra e Compose nasconde il suo contenitore → mai «showing», mpv mai
        // acceso, «Starting…» per sempre (misurato sul PC: showing=false dopo 10 s, displayable=true). Basta la
        // finestra X della tela (displayable): mpv ci disegna anche mentre è fuori vista, poi la tela entra.
        for (k in 0 until 150) { if (tela.isDisplayable) break; delay(20) }
        if (!tela.isDisplayable) { rotto("the video surface never showed up"); return }
        var errore: Throwable? = null
        val m = withContext(Dispatchers.IO) { try { Mpv(Native.getComponentID(tela), visore) } catch (t: Throwable) { errore = t; null } }
        if (m == null) { rotto("no window for the video: " + (errore?.message ?: errore?.javaClass?.simpleName)); return }
        m.cambiato = { javax.swing.SwingUtilities.invokeLater { inOnda = m.inOnda; guasto = m.guasto; if (m.guasto) perche = m.perche; if (visore) VisoreVideo.inPausa = m.inPausa } }
        m.accendi()
        mpv = m
    }

    internal fun senzaFinestra() { perche = "no real window here"; guasto = true }

    fun chiudi() { val m = mpv ?: return; mpv = null; Thread { m.chiudi() }.start() }
}

/** true solo dentro la finestra vera dell'app (`finestra` in Main.kt): lì c'è una finestra X per la tela del video. */
val LocalFinestraVera = staticCompositionLocalOf { false }

/**
 * La tela del video in un posto fisso: [sorgente] null = niente video (mpv fermo, tela fuori dalla finestra, si vede ciò
 * che c'è sotto). Dopo una foto la tela entra solo col primo fotogramma: prima si vede l'anteprima.
 */
@Composable
fun TelaVideo(schermo: SchermoVideo, sorgente: String?, modifier: Modifier = Modifier) {
    // senza una finestra vera (disegnata in memoria) non c'è una finestra X dove disegnare: anteprima e frase, mai mpv
    if (!LocalFinestraVera.current) { LaunchedEffect(Unit) { schermo.senzaFinestra() }; return }
    // aperta se c'è un video e mpv ha un fotogramma (anche del video prima, finché il nuovo arriva: niente lampo nero)
    // un dialogo aperto ([Coperture]) la manda fuori scena, se no gli starebbe sopra
    val pronta = sorgente != null && schermo.inOnda != null && !schermo.guasto && Coperture.aperte == 0
    // chiusa = spostata fuori dalla finestra, non nascosta: nascondere e rimostrare la finestra X faceva un lampo bianco
    // e uno nero (~66 ms, filmato il 30/11); spostarla no
    // SwingPanel passa da Compose ad AWT con la scala del suo posto: quella vera di Java (la dice lo schermo AWT), non
    // quella ingrandita di [Vestito] (al 150% la tela usciva a 2/3, in alto a sinistra: #aj36). Presa QUI e non da un
    // CompositionLocal su tutta la finestra: quello rendeva ballerino il banco di Compose (SpostaUiTest 4 rossi su 6
    // contro 0 su 5 senza, 01/12). La misura del posto resta quella della scheda.
    val densitaAwt = androidx.compose.ui.unit.Density(runCatching {
        (schermo.tela.graphicsConfiguration ?: java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice.defaultConfiguration)
            .defaultTransform.scaleX.toFloat()
    }.getOrDefault(1f))
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides densitaAwt) {
        SwingPanel(background = androidx.compose.ui.graphics.Color.Black, factory = { schermo.tela },
            modifier = modifier.fillMaxSize().let { if (pronta) it else it.offset { IntOffset(-100_000, 0) } })
    }
    LaunchedEffect(Unit) { schermo.nasci() }
    val m = schermo.mpv
    LaunchedEffect(m, sorgente) { if (m != null) { if (sorgente != null) m.carica(sorgente) else m.ferma() } }
}

/** Il pannello del video: nato una volta, resta lì; [file] null = fermo e nascosto sotto l'anteprima. */
@Composable
fun LettoreVideo(file: File?, comandi: (Mpv?) -> Unit = {}, modifier: Modifier = Modifier) = LettoreVideo(file?.path, comandi, modifier, visore = false)

@Composable
fun LettoreVideo(sorgente: String?, comandi: (Mpv?) -> Unit = {}, modifier: Modifier = Modifier, visore: Boolean, rotto: (String?) -> Unit = {}) {
    val schermo = remember { SchermoVideo(visore) }
    TelaVideo(schermo, sorgente, modifier)
    val perche = schermo.perche
    LaunchedEffect(perche) { rotto(perche) }
    val m = schermo.mpv
    LaunchedEffect(m) { if (m != null) comandi(m) }
    DisposableEffect(Unit) { onDispose { comandi(null); schermo.chiudi() } }
}
