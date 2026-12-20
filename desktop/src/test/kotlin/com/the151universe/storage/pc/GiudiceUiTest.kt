package com.the151universe.storage.pc

import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.*
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.the151universe.storage.Visti
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * #so05 passo 2, il giudice sul PC («A = keep · S = star · D = trash»), con i tasti veri nel visore su un cloud
 * finto ([NubeFinta]): A accende ✓ e va avanti, S la stella, D nel cestino del cloud senza domande; il «visto» sale nel
 * cloud (`.151-storage-seen.json`) e un altro apparecchio lo ritrova; la cartella si colora (blu → oro) con la sua barra.
 */
@OptIn(ExperimentalTestApi::class)
class GiudiceUiTest {
    private fun jpg(colore: Int): ByteArray {
        val s = org.jetbrains.skia.Surface.makeRasterN32Premul(80, 60)
        s.canvas.clear(colore)
        return s.makeImageSnapshot().encodeToData(org.jetbrains.skia.EncodedImageFormat.JPEG, 85)!!.bytes
    }

    @Test fun treTastiPoiLaCartellaDiventaOro() = runComposeUiTest { try {
        val dir = Files.createTempDirectory("nube-giudice").toFile()
        val nube = NubeFinta(dir)
        val mese = File(dir, "Prova/2021/01 2021").apply { mkdirs() }
        // date nel nome, tutte di gennaio 2021: la cartella è blu prima ancora di giudicare
        val nomi = listOf("20210105_120000.jpg", "20210106_120000.jpg", "20210107_120000.jpg", "20210108_120000.jpg")
        nomi.forEachIndexed { i, n -> File(mese, n).writeBytes(jpg(0xFF2E86C1.toInt() + i * 0x101010)) }
        // date e «judged» solo dove si giudica: «Prova» nella lista del cloud ([DoveSiGiudica])
        com.the151universe.storage.DoveSiGiudica.metti(Lista.casa, nube, listOf("Prova"), true)
        var dove by androidx.compose.runtime.mutableStateOf("Prova/2021")
        setContent { Vestito(1f) { androidx.compose.runtime.key(dove) { Pannello(nube, "CLOUD", null, dove) } } }

        // 1. la cartella del mese: blu, «0/4 judged · dates ✓», la barra vuota
        waitUntil(timeoutMillis = 20_000) { onAllNodesWithText("0/4 judged · dates ✓").fetchSemanticsNodes().isNotEmpty() }
        assertEquals(Tinte.dateVere, Giudice.colore(Giudice.memo.conto("Prova/2021/01 2021", Giudice.versione())))

        // 2. dentro, il visore sulla prima: A, S, D, A con i tasti veri
        dove = "Prova/2021/01 2021#0"
        waitUntil(timeoutMillis = 20_000) { onAllNodesWithText("1 of 4", substring = true).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("KEEP").assertExists()
        onNodeWithText("A keep · S star · D delete", substring = true).assertExists()
        onRoot().performKeyInput { pressKey(Key.A) }; waitForIdle()
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText("2 of 4", substring = true).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(Giudice.visti.ha("cloud:Prova/2021/01 2021/20210105_120000.jpg"), "A non ha acceso il visto: " + Giudice.visti.tutte() + " · " + onAllNodesWithText("of 4", substring = true).fetchSemanticsNodes().map { it.config.toString().take(200) })
        onRoot().performKeyInput { pressKey(Key.S) }; waitForIdle()
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText("3 of 4", substring = true).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(Casa.stelle.ha("cloud:Prova/2021/01 2021/20210106_120000.jpg"), "S non ha messo la stella")
        // D: nel cestino del cloud DAVVERO, senza la domanda; la foto dopo arriva da sola
        onRoot().performKeyInput { pressKey(Key.D) }; waitForIdle()
        waitUntil(timeoutMillis = 10_000) { !File(mese, "20210107_120000.jpg").exists() }
        assertTrue(onAllNodesWithText("Move to trash?").fetchSemanticsNodes().isEmpty(), "D non deve chiedere")
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText("3 of 3", substring = true).fetchSemanticsNodes().isNotEmpty() }
        onRoot().performKeyInput { pressKey(Key.A) }; waitForIdle()
        waitUntil(timeoutMillis = 5000) { Giudice.visti.ha("cloud:Prova/2021/01 2021/20210108_120000.jpg") }
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText("KEPT").fetchSemanticsNodes().isNotEmpty() }
        javax.imageio.ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", File(System.getProperty("user.dir"), "build/foto-giudice-visore.png").also { it.parentFile.mkdirs() })

        // 3. il visto sale nel cloud (poco dopo, una volta per la raffica) e un altro apparecchio lo ritrova
        waitUntil(timeoutMillis = 15_000) { File(dir, Visti.REMOTE).isFile && File(dir, Visti.REMOTE).readText().contains("20210108_120000.jpg") }
        val altro = Visti(Files.createTempDirectory("telefono").toFile())
        assertTrue(altro.allinea(nube))
        assertTrue(altro.ha("cloud:Prova/2021/01 2021/20210105_120000.jpg")); assertTrue(altro.ha("cloud:Prova/2021/01 2021/20210108_120000.jpg"))
        assertFalse(altro.ha("cloud:Prova/2021/01 2021/20210107_120000.jpg"))

        // 4. fuori: tutto giudicato e date vere = ORO, «3/3 judged»
        dove = "Prova/2021"
        waitUntil(timeoutMillis = 20_000) { onAllNodesWithText("3/3 judged · dates ✓").fetchSemanticsNodes().isNotEmpty() }
        assertEquals(Tinte.oro, Giudice.colore(Giudice.memo.conto("Prova/2021/01 2021", Giudice.versione())))
        File(System.getProperty("user.dir"), "build").mkdirs()
        javax.imageio.ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", File(System.getProperty("user.dir"), "build/foto-giudice-cartella.png"))
        } finally { dimentica() }
    }

    /** La lista di tutto il cloud «finta» resta nella casa delle prove: le prove dopo (Random day) la troverebbero fresca. */
    private fun dimentica() { try { com.the151universe.storage.Index.forget(Lista.casa); com.the151universe.storage.CloudList.forget(Lista.casa) } catch (_: Exception) {} }

    @Test fun ilTestoDellaDataNonGiudica() = runComposeUiTest { try {
        // scrivere una data nel FIX DATE (la «a» di «aug», una «d») non deve tenere, stellare o cancellare la foto
        val dir = Files.createTempDirectory("nube-giudice2").toFile()
        val nube = NubeFinta(dir)
        val mese = File(dir, "Prova2/IMG_0001.jpg").apply { parentFile.mkdirs(); writeBytes(jpg(0xFF2E86C1.toInt())) }
        File(dir, "Prova2/IMG_0002.jpg").writeBytes(jpg(0xFFC0392B.toInt()))
        com.the151universe.storage.DoveSiGiudica.metti(Lista.casa, nube, listOf("Prova2"), true) // Fix date solo dove si giudica
        setContent { Vestito(1f) { Pannello(nube, "CLOUD", null, "Prova2#0") } }
        waitUntil(timeoutMillis = 20_000) { onAllNodesWithText("1 of 2", substring = true).fetchSemanticsNodes().isNotEmpty() }
        // data solo dall'orologio: #jd06 detto a parole, col gesto (prima un «date?» muto che l'utente non capiva)
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithText("Date is a guess", substring = true).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("T or click = fix date", substring = true).assertExists()
        // T apre Fix date come il clic (F ora porta alla cartella)
        onRoot().performKeyInput { pressKey(Key.T) }; waitForIdle()
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithText("Fix the date").fetchSemanticsNodes().isNotEmpty() }
        onAllNodes(hasSetTextAction()).onFirst().performKeyInput { pressKey(Key.A); pressKey(Key.D); pressKey(Key.S) }; waitForIdle()
        assertTrue(mese.exists(), "D scritto nel campo ha cancellato la foto")
        assertFalse(Giudice.visti.ha("cloud:Prova2/IMG_0001.jpg"), "A scritto nel campo ha tenuto la foto")
        assertFalse(Casa.stelle.ha("cloud:Prova2/IMG_0001.jpg"))
        } finally { dimentica() }
    }

    @Test fun leSimiliUnaDopoLAltra() = runComposeUiTest { try {
        // A e la sua copia C non
        // sono vicine per nome (B in mezzo); nel visore la copia viene subito dopo, a tutto schermo, detta «LOOK-ALIKE 2 of 2»;
        // ← → la scelgono, D cancella solo quella a schermo e lo dice per nome
        val dir = Files.createTempDirectory("nube-giudice3").toFile()
        val nube = NubeFinta(dir)
        val b = jpg(0xFF27AE60.toInt())
        val m = File(dir, "Prova3/02 2021").apply { mkdirs() }
        File(m, "20210201_100000.jpg").writeBytes(b)
        File(m, "20210202_100000.jpg").writeBytes(jpg(0xFF8E44AD.toInt()))
        File(m, "20210203_090000.jpg").writeBytes(b)
        setContent { Vestito(1f) { Pannello(nube, "CLOUD", null, "Prova3/02 2021#0") } }
        waitUntil(timeoutMillis = 20_000) { onAllNodesWithText("1 of 3", substring = true).fetchSemanticsNodes().isNotEmpty() }
        waitUntil(timeoutMillis = 30_000) { onAllNodesWithText("LOOK-ALIKE 1 of 2", substring = true).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(onAllNodesWithText("side by side", substring = true).fetchSemanticsNodes().isEmpty(), "ancora la vista raggruppata")
        onRoot().performKeyInput { pressKey(Key.DirectionRight) }; waitForIdle()
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText("20210203_090000.jpg").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("2 of 3", substring = true).assertExists()
        onNodeWithText("LOOK-ALIKE 2 of 2", substring = true).assertExists()
        javax.imageio.ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", File(System.getProperty("user.dir"), "build/foto-giudice-simili.png").also { it.parentFile.mkdirs() })
        // ← torna alla prima, → di nuovo la copia: la selezione segue le frecce
        onRoot().performKeyInput { pressKey(Key.DirectionLeft) }; waitForIdle()
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText("20210201_100000.jpg").fetchSemanticsNodes().isNotEmpty() }
        onRoot().performKeyInput { pressKey(Key.DirectionRight) }; waitForIdle()
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText("20210203_090000.jpg").fetchSemanticsNodes().isNotEmpty() }
        // D: solo la copia a schermo; l'avviso sopra la foto dice quale, e che l'altra resta
        onRoot().performKeyInput { pressKey(Key.D) }; waitForIdle()
        waitUntil(timeoutMillis = 10_000) { !File(m, "20210203_090000.jpg").exists() }
        assertTrue(File(m, "20210201_100000.jpg").exists(), "D ha toccato la gemella")
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithText("«20210203_090000.jpg» in the trash", substring = true).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(onAllNodesWithText("its look-alike stays", substring = true).fetchSemanticsNodes().isNotEmpty())
        onAllNodesWithText("UNDO").fetchSemanticsNodes().isNotEmpty().let { assertTrue(it, "niente UNDO sopra la foto") }
        javax.imageio.ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", File(System.getProperty("user.dir"), "build/foto-giudice-cancellata.png"))
        } finally { dimentica() }
    }

    /** due simili, D subito sulla prima → le frecce restano vive, la cancellata non torna né nella
     *  fila né uscendo e rientrando. In Sort mode e fuori. */
    private fun dSubitoSullaSimile(smista: Boolean) = runComposeUiTest { try {
        ModoPc.cambia(smista)
        val dir = Files.createTempDirectory("nube-giudice-rf06").toFile()
        val nube = NubeFinta(dir)
        val b = jpg(0xFF27AE60.toInt())
        val m = File(dir, "Prova4/02 2021").apply { mkdirs() }
        File(m, "20210201_100000.jpg").writeBytes(b)
        File(m, "20210202_100000.jpg").writeBytes(jpg(0xFF8E44AD.toInt()))
        File(m, "20210203_090000.jpg").writeBytes(b)
        File(m, "20210204_100000.jpg").writeBytes(jpg(0xFFC0392B.toInt()))
        var dove by androidx.compose.runtime.mutableStateOf("Prova4/02 2021#0")
        setContent { Vestito(1f) { androidx.compose.runtime.key(dove) { Pannello(nube, "CLOUD", null, dove) } } }
        waitUntil(timeoutMillis = 30_000) { onAllNodesWithText("LOOK-ALIKE 1 of 2", substring = true).fetchSemanticsNodes().isNotEmpty() }
        fun aSchermo() = listOf("20210201_100000.jpg", "20210202_100000.jpg", "20210203_090000.jpg", "20210204_100000.jpg").filter { onAllNodesWithText(it).fetchSemanticsNodes().isNotEmpty() }
        onRoot().performKeyInput { pressKey(Key.D) }; waitForIdle()
        waitUntil(timeoutMillis = 10_000) { !File(m, "20210201_100000.jpg").exists() }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithText("of 3", substring = true).fetchSemanticsNodes().isNotEmpty() }
        val giri = ArrayList<String>()
        repeat(3) {
            onRoot().performKeyInput { pressKey(Key.DirectionRight) }; waitForIdle(); Thread.sleep(300); waitForIdle()
            giri += aSchermo().joinToString("+") + " · " + onAllNodesWithText(" of ", substring = true).fetchSemanticsNodes().map { it.config.toString().take(40) }
        }
        repeat(3) {
            onRoot().performKeyInput { pressKey(Key.DirectionLeft) }; waitForIdle(); Thread.sleep(300); waitForIdle()
            giri += aSchermo().joinToString("+")
        }
        javax.imageio.ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", File(System.getProperty("user.dir"), "build/foto-rf06-dopo-d-$smista.png").also { it.parentFile.mkdirs() })
        assertTrue(giri.none { "20210201_100000.jpg" in it }, "la cancellata torna nella fila: $giri")
        assertTrue(giri.map { it.substringBefore(" · ") }.distinct().size >= 2, "le frecce non cambiano foto: $giri")
        // fuori e di nuovo dentro: la cancellata non c'è
        onRoot().performKeyInput { pressKey(Key.Escape) }; waitForIdle()
        dove = "Prova4/02 2021"; waitForIdle(); Thread.sleep(500); waitForIdle()
        dove = "Prova4/02 2021#0"; waitForIdle()
        waitUntil(timeoutMillis = 20_000) { onAllNodesWithText("of 3", substring = true).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(onAllNodesWithText("20210201_100000.jpg").fetchSemanticsNodes().isEmpty(), "riaprendo il visore la cancellata è ancora nella fila")
        } finally { ModoPc.cambia(false); dimentica() }
    }
    @Test fun dSubitoSullaSimileFuoriDalSortMode() = dSubitoSullaSimile(false)
    @Test fun dSubitoSullaSimileInSortMode() = dSubitoSullaSimile(true)
}
