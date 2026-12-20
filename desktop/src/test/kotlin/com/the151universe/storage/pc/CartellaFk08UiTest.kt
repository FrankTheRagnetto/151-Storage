package com.the151universe.storage.pc

import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.*
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * #fk08 («press F → the folder where the photo lives, on that very item, to see its neighbours; a way back to
 * Random where I left it»), cloud finto ([NubeFinta]), tasti veri:
 * 1. dai Favourites la stellata è l'ultima di 90 nel suo mese: F → la cartella del mese, lei scelta e A SCHERMO (la griglia
 *    è scesa fin lì), il visore chiuso; Backspace → di nuovo i Favourites col visore su di lei;
 * 2. in Random: F → il mese della foto a schermo, scelta; Backspace → Random, lo stesso mucchio, il visore sulla stessa foto.
 * Sulla versione di prima F apriva «Fix the date»: la prova cade al primo passo.
 */
@OptIn(ExperimentalTestApi::class)
class CartellaFk08UiTest {
    private fun jpg(colore: Int): ByteArray {
        val s = org.jetbrains.skia.Surface.makeRasterN32Premul(80, 60)
        s.canvas.clear(colore)
        return s.makeImageSnapshot().encodeToData(org.jetbrains.skia.EncodedImageFormat.JPEG, 85)!!.bytes
    }
    private fun dimentica() {
        try { com.the151universe.storage.Index.forget(Lista.casa); com.the151universe.storage.CloudList.forget(Lista.casa) } catch (_: Exception) {}
        MazzoRandom.mucchi.clear(); MazzoRandom.drive = ""; MazzoRandom.mostrato = -1; MazzoRandom.fresco = false; MazzoRandom.allaFine = false
    }
    /** [n] foto di giorni diversi da gennaio 2021, nomi in ordine di data; torna i nomi. */
    private fun mese(dir: File, rel: String, n: Int): List<String> {
        val g = java.util.Calendar.getInstance().apply { clear(); set(2021, 0, 1, 12, 0) }
        return (0 until n).map { i ->
            val nome = String.format(java.util.Locale.ROOT, "%1\$tY%1\$tm%1\$td_%2\$02d0000.jpg", g, i % 24)
            File(dir, "$rel/$nome").apply { parentFile.mkdirs(); writeBytes(jpg(0xFF000000.toInt() or (i * 0x050B13 and 0xFFFFFF))) }
            if (i % 3 == 2) g.add(java.util.Calendar.DAY_OF_MONTH, 1)
            nome
        }
    }
    private fun foto(nome: String, t: ComposeUiTest) = javax.imageio.ImageIO.write(t.onRoot().captureToImage().toAwtImage(), "png",
        File(System.getProperty("user.dir"), "build/fk08-$nome.png").also { it.parentFile.mkdirs() })

    @Test fun dallaStellaAllaSuaCartellaEIndietro() = runComposeUiTest { try {
        dimentica()
        val n = System.nanoTime() % 100000
        val dir = Files.createTempDirectory("nube-fk08a").toFile()
        val nube = NubeFinta(dir)
        val rel = "Fk08a$n/2021/01 2021"
        val nomi = mese(dir, rel, 90)
        val ultima = nomi.max()
        Casa.stelle.metti(listOf("cloud:$rel/$ultima"), true)
        fun ce(t: String, sub: Boolean = true) = onAllNodesWithText(t, substring = sub).fetchSemanticsNodes().isNotEmpty()
        fun premi(k: Key) { onRoot().performKeyInput { pressKey(k) }; waitForIdle() }
        // #cl12 lotto D: una sola foto, la riga non dice più «1 of 1» (Scritte.contoFila): la posizione sta nel tag del visore
        fun visore1() = onAllNodesWithTag("visore 1 of 1").fetchSemanticsNodes().isNotEmpty()
        setContent { Vestito(1f) { Pannello(nube, "CLOUD", null, "v:favs#0") } }
        waitUntil(timeoutMillis = 30_000) { visore1() && ce(ultima) }
        onNodeWithText("F folder", substring = true).assertExists()

        // F: la cartella del mese, il visore chiuso, la stellata scelta e a schermo (ultima di 90: la griglia è scesa)
        premi(Key.F)
        waitUntil(timeoutMillis = 20_000) { ce("01 2021", false) && !visore1() }
        assertTrue(!ce("Fix the date", false), "F apre ancora Fix the date")
        // la scelta (la spunta) è una sola, è la stellata (la stella sulla stessa tessera) ed è a schermo: la 90ª, la griglia è scesa
        waitUntil(timeoutMillis = 20_000) { onAllNodesWithContentDescription("selected").fetchSemanticsNodes().isNotEmpty() }
        assertEquals(1, onAllNodesWithContentDescription("selected").fetchSemanticsNodes().size, "una sola scelta")
        onNodeWithContentDescription("selected").assertIsDisplayed()
        onNodeWithContentDescription("favourite").assertIsDisplayed()
        val spunta = onNodeWithContentDescription("selected").fetchSemanticsNode().boundsInRoot
        val stella = onNodeWithContentDescription("favourite").fetchSemanticsNode().boundsInRoot
        assertTrue(kotlin.math.abs(spunta.top - stella.top) < 40f, "spunta e stella su tessere diverse: $spunta $stella")
        foto("cartella", this)

        // Backspace: di nuovo i Favourites, il visore sulla stessa foto
        premi(Key.Backspace)
        waitUntil(timeoutMillis = 20_000) { visore1() && ce(ultima) }
        } finally { dimentica() }
    }

    @Test fun daRandomAlMeseEIndietroSullaStessaFoto() = runComposeUiTest { try {
        dimentica()
        val n = System.nanoTime() % 100000
        val dir = Files.createTempDirectory("nube-fk08b").toFile()
        val nube = NubeFinta(dir)
        val rel = "Fk08b$n/2021/01 2021"
        mese(dir, rel, 30)
        fun ce(t: String, sub: Boolean = true) = onAllNodesWithText(t, substring = sub).fetchSemanticsNodes().isNotEmpty()
        fun premi(k: Key) { onRoot().performKeyInput { pressKey(k) }; waitForIdle() }
        setContent { Vestito(1f) { Pannello(nube, "CLOUD", null, "v:random#0") } }
        waitUntil(timeoutMillis = 90_000) { ce("1 of 20") }
        premi(Key.DirectionRight); premi(Key.DirectionRight)
        waitUntil(timeoutMillis = 5000) { ce("3 of 20") }
        val mucchio = MazzoRandom.mucchi.toList()
        val qui = mucchio[MazzoRandom.mostrato][2].substringAfterLast('/')
        waitUntil(timeoutMillis = 5000) { ce(qui, false) }

        premi(Key.F)
        waitUntil(timeoutMillis = 20_000) { ce("01 2021", false) && !ce("of 20") }
        waitUntil(timeoutMillis = 20_000) { onAllNodesWithContentDescription("selected").fetchSemanticsNodes().isNotEmpty() }
        assertEquals(1, onAllNodesWithContentDescription("selected").fetchSemanticsNodes().size)
        onNodeWithContentDescription("selected").assertIsDisplayed()

        // indietro: Random, lo stesso mucchio, il visore sulla foto lasciata
        premi(Key.Backspace)
        try { waitUntil(timeoutMillis = 20_000) { ce("3 of 20") && ce(qui, false) } } catch (x: Throwable) { foto("random-tornata-ROSSA", this); throw x }
        assertEquals(mucchio, MazzoRandom.mucchi.toList(), "tornando, Random non deve ripescare")
        foto("random-tornata", this)
        } finally { dimentica() }
    }
}
