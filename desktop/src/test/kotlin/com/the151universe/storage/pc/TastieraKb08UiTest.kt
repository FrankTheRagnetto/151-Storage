package com.the151universe.storage.pc

import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.*
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * #kb08 («A = confirm · S = star AND confirm · D = delete · Q = back to the last page/place he was · E = open
 * whatever is under focus · arrows = move focus across ALL buttons and items, focus always visible»), cloud finto, tasti veri:
 * 1. in una cartella, senza mouse: → porta il fuoco (che si VEDE: il bordo d'inchiostro) su una voce, che diventa la scelta;
 *    A tiene, S stella e tiene, D cestina — fuori dal visore, e il fuoco passa alla dopo;
 * 2. E apre la sottocartella sotto il fuoco, Q torna alla cartella di prima; E su una foto apre il visore, Q lo chiude;
 * 3. scrivendo nella ricerca, A/D/Backspace sono lettere: niente giudizi, la cartella resta.
 * Sulla versione di prima: le frecce fuori dal visore non facevano niente, A/S/D/E/Q nemmeno.
 */
@OptIn(ExperimentalTestApi::class)
class TastieraKb08UiTest {
    private fun jpg(colore: Int): ByteArray {
        val s = org.jetbrains.skia.Surface.makeRasterN32Premul(80, 60)
        s.canvas.clear(colore)
        return s.makeImageSnapshot().encodeToData(org.jetbrains.skia.EncodedImageFormat.JPEG, 85)!!.bytes
    }
    /** le viste salvate da altre prove (stessa casa delle prove: «cloud/photos» Oldest, lati…) la facevano rossa nel
     *  giro intero e verde da sola (riprodotto mettendo le loro viste.json): parte dalle viste di base, poi le rimette. */
    private val viste = File(Casa.config, "viste.json")
    private val visteDiPrima = try { viste.readText() } catch (_: Exception) { null }
    private fun rimettiViste() { try { if (visteDiPrima == null) viste.delete() else viste.writeText(visteDiPrima) } catch (_: Exception) {} }
    private fun dimentica() {
        try { com.the151universe.storage.Index.forget(Lista.casa); com.the151universe.storage.CloudList.forget(Lista.casa) } catch (_: Exception) {}
        Tastiera.dimentica()
    }
    private fun ComposeUiTest.ce(t: String, sub: Boolean = true) = onAllNodesWithText(t, substring = sub).fetchSemanticsNodes().isNotEmpty()
    private fun ComposeUiTest.premi(k: Key) { onRoot().performKeyInput { pressKey(k) }; waitForIdle() }
    private fun ComposeUiTest.scelte() = onAllNodesWithContentDescription("selected").fetchSemanticsNodes()
    /** Il nome della foto che ha la spunta (la sua tessera ha la descrizione col nome). */
    private fun ComposeUiTest.sceltaFra(nomi: List<String>): String? {
        val s = scelte().singleOrNull()?.boundsInRoot ?: return null
        return nomi.firstOrNull { n -> onAllNodesWithContentDescription(n).fetchSemanticsNodes().any { it.boundsInRoot.overlaps(s) } }
    }

    @Test fun frecceELettereFuoriDalVisore() = runComposeUiTest { try {
        dimentica(); viste.delete()
        val n = System.nanoTime() % 100000
        val dir = Files.createTempDirectory("nube-kb08").toFile()
        val nube = NubeFinta(dir)
        val rel = "Kb08$n/Mese"
        val nomi = (1..5).map { "2021010${it}_120000.jpg" }
        nomi.forEachIndexed { i, nome -> File(dir, "$rel/$nome").apply { parentFile.mkdirs(); writeBytes(jpg(0xFF2E86C1.toInt() + i * 0x0A1F05)) } }
        File(dir, "$rel/Dentro/20210201_120000.jpg").apply { parentFile.mkdirs(); writeBytes(jpg(0xFFC0392B.toInt())) }
        setContent { Vestito(1f) { Pannello(nube, "CLOUD", null, rel) } }
        waitUntil(timeoutMillis = 20_000) { ce("Dentro", false) && onAllNodesWithContentDescription(nomi.last()).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(scelte().isEmpty())

        // 1. → : il fuoco entra (prima voce: la cartella «Dentro»), ↓ : la foto sotto di lei, scelta e col bordo che si vede
        premi(Key.DirectionRight)
        waitUntil(timeoutMillis = 5000) { scelte().size == 1 }
        premi(Key.DirectionDown)
        waitUntil(timeoutMillis = 5000) { sceltaFra(nomi) == nomi[0] }
        mainClock.advanceTimeBy(500); waitForIdle()
        val spunta = scelte().single().boundsInRoot
        val tessera = onAllNodesWithContentDescription(nomi[0]).fetchSemanticsNodes().map { it.boundsInRoot }.first { it.overlaps(spunta) }
        val img = onRoot().captureToImage().toAwtImage().let { javax.imageio.ImageIO.write(it, "png", File(System.getProperty("user.dir"), "build/kb08-fuoco.png").also { f -> f.parentFile.mkdirs() }); it }
        val bordo = java.awt.Color(img.getRGB(tessera.left.toInt() + 1, tessera.center.y.toInt()))
        val ink = Tinte.fuoco
        assertTrue(kotlin.math.abs(bordo.red - (ink.red * 255).toInt()) < 40 && kotlin.math.abs(bordo.green - (ink.green * 255).toInt()) < 40,
            "il fuoco non si vede: il bordo della tessera è $bordo")

        // A tiene e passa alla dopo; S stella e tiene; D nel cestino senza domande
        premi(Key.A)
        waitUntil(timeoutMillis = 5000) { Giudice.visti.ha("cloud:$rel/${nomi[0]}") }
        waitUntil(timeoutMillis = 5000) { sceltaFra(nomi) == nomi[1] }
        premi(Key.S)
        waitUntil(timeoutMillis = 5000) { Casa.stelle.ha("cloud:$rel/${nomi[1]}") && Giudice.visti.ha("cloud:$rel/${nomi[1]}") }
        waitUntil(timeoutMillis = 5000) { sceltaFra(nomi) == nomi[2] }
        premi(Key.D)
        waitUntil(timeoutMillis = 10_000) { !File(dir, "$rel/${nomi[2]}").exists() }
        assertFalse(ce("Move to trash?"), "D sulla foto non deve chiedere")

        // 2. E sulla foto col fuoco = il visore; Q lo chiude (il posto di prima)
        waitUntil(timeoutMillis = 5000) { sceltaFra(nomi) == nomi[3] }
        premi(Key.E)
        // il visore che si apre sotto carico (giro intero, cantiere a un core) passava i 5 s: 2 rossi su 2 giri interi, verde da sola
        waitUntil(timeoutMillis = 10_000) { ce("of 4") }
        mainClock.advanceTimeBy(400); waitForIdle()
        premi(Key.Q)
        waitUntil(timeoutMillis = 5000) { !ce("of 4") }
        // E sulla cartella «Dentro» la apre, Q torna qui
        mainClock.advanceTimeBy(400); waitForIdle()
        // chiuso il visore il fuoco è sulla foto appena vista; ↑ porta alla cartella sopra
        waitUntil(timeoutMillis = 5000) { sceltaFra(nomi) == nomi[3] }
        premi(Key.DirectionUp)
        waitUntil(timeoutMillis = 5000) { scelte().size == 1 && sceltaFra(nomi) == null }
        premi(Key.E)
        waitUntil(timeoutMillis = 10_000) { ce("DENTRO", false) && onAllNodesWithContentDescription("20210201_120000.jpg").fetchSemanticsNodes().isNotEmpty() }
        mainClock.advanceTimeBy(400); waitForIdle()
        premi(Key.Q)
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithContentDescription(nomi.last()).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(Storia.richiesta == null)
        } finally { dimentica(); rimettiViste() }
    }

    @Test fun nellaRicercaLeLettereSiScrivono() = runComposeUiTest { try {
        dimentica(); viste.delete()
        val n = System.nanoTime() % 100000
        val dir = Files.createTempDirectory("nube-kb08b").toFile()
        val nube = NubeFinta(dir)
        val rel = "Kb08b$n/Mese"
        val foto = File(dir, "$rel/20210301_120000.jpg").apply { parentFile.mkdirs(); writeBytes(jpg(0xFF2E86C1.toInt())) }
        setContent { Vestito(1f) { Pannello(nube, "CLOUD", null, rel) } }
        waitUntil(timeoutMillis = 20_000) { onAllNodesWithContentDescription(foto.name).fetchSemanticsNodes().isNotEmpty() }
        premi(Key.DirectionRight)
        waitUntil(timeoutMillis = 5000) { scelte().size == 1 }
        // la ricerca col fuoco: a, d, s, Backspace sono della casella
        onAllNodes(hasSetTextAction()).onFirst().performClick()
        onAllNodes(hasSetTextAction()).onFirst().performKeyInput { pressKey(Key.A); pressKey(Key.D); pressKey(Key.S); pressKey(Key.Backspace) }
        waitForIdle()
        assertTrue(foto.exists(), "D scritto nella ricerca ha cancellato la foto")
        assertFalse(Giudice.visti.ha("cloud:$rel/${foto.name}"))
        assertFalse(Casa.stelle.ha("cloud:$rel/${foto.name}"))
        assertEquals(0, Storia.quanti(), "Backspace nella ricerca è uscito dalla cartella")
        assertTrue(ce("MESE", false), "la cartella non c'è più")
        } finally { dimentica(); rimettiViste() }
    }
}
