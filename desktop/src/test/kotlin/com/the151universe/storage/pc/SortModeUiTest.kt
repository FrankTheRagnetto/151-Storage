package com.the151universe.storage.pc

import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.*
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * SORT MODE acceso,
 * la vista (una cartella del cloud, una cartella del PC) non mostra le foto già giudicate e A le fa sparire subito; spento,
 * tutto torna. Con i tasti e il clic veri. Il vecchio codice (niente SORT MODE) fallisce al primo passo.
 */
@OptIn(ExperimentalTestApi::class)
class SortModeUiTest {
    private fun jpg(colore: Int): ByteArray {
        val s = org.jetbrains.skia.Surface.makeRasterN32Premul(80, 60)
        s.canvas.clear(colore)
        return s.makeImageSnapshot().encodeToData(org.jetbrains.skia.EncodedImageFormat.JPEG, 85)!!.bytes
    }
    private fun foto(n: String) = File(System.getProperty("user.dir"), "build/$n").also { it.parentFile.mkdirs() }
    /** L'elenco messo per vedere i nomi non resta alle prove dopo (stessa casa delle prove): viste.json com'era. */
    private val viste = File(Casa.config, "viste.json")
    private val visteDiPrima = try { viste.readText() } catch (_: Exception) { null }
    private fun rimettiViste() { try { if (visteDiPrima == null) viste.delete() else viste.writeText(visteDiPrima) } catch (_: Exception) {} }
    private fun dimentica() { try { com.the151universe.storage.Index.forget(Lista.casa); com.the151universe.storage.CloudList.forget(Lista.casa) } catch (_: Exception) {} }

    @Test fun nelCloudLeConfermateSpariscono() = runComposeUiTest { try {
        ModoPc.cambia(false)
        val dir = Files.createTempDirectory("nube-sortmode").toFile()
        val nube = NubeFinta(dir)
        val m = File(dir, "ProvaSM/03 2021").apply { mkdirs() }
        val nomi = listOf("20210301_100000.jpg", "20210302_100000.jpg", "20210303_100000.jpg")
        nomi.forEachIndexed { i, n -> File(m, n).writeBytes(jpg(0xFF2E86C1.toInt() + i * 0x202020)) }
        // una già confermata prima (A su un altro apparecchio)
        Giudice.visti.metti(listOf("cloud:ProvaSM/03 2021/20210301_100000.jpg"), true)
        Casa.salvaVista("cloud", "AZ", 0)   // l'elenco: i nomi a schermo
        var dove by androidx.compose.runtime.mutableStateOf("ProvaSM/03 2021")
        setContent { Vestito(1f) { androidx.compose.runtime.key(dove) { Pannello(nube, "CLOUD", null, dove) } } }
        waitUntil(timeoutMillis = 20_000) { onAllNodesWithText("20210302_100000.jpg").fetchSemanticsNodes().isNotEmpty() }
        assertTrue(onAllNodesWithText("20210301_100000.jpg").fetchSemanticsNodes().isNotEmpty(), "spento: anche la confermata si vede")

        // acceso col clic vero: la confermata esce
        onNodeWithText("SORT MODE").performClick(); waitForIdle()
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText("20210301_100000.jpg").fetchSemanticsNodes().isEmpty() }
        assertTrue(ModoPc.acceso)
        // nel visore: 2 da giudicare; A → sparisce, resta 1
        dove = "ProvaSM/03 2021#0"   // il visore sulla prima della vista (le prove aprono così, come GiudiceUiTest)
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithText("1 of 2", substring = true).fetchSemanticsNodes().isNotEmpty() }
        onRoot().performKeyInput { pressKey(Key.A) }; waitForIdle()
        waitUntil(timeoutMillis = 5000) { onAllNodesWithTag("visore 1 of 1").fetchSemanticsNodes().isNotEmpty() }
        assertTrue(Giudice.visti.ha("cloud:ProvaSM/03 2021/20210302_100000.jpg"))
        javax.imageio.ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", foto("foto-sortmode-visore.png"))
        // l'ultima: A chiude il visore, la cartella resta senza foto da giudicare
        onRoot().performKeyInput { pressKey(Key.A) }; waitForIdle()
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText("of 1", substring = true).fetchSemanticsNodes().isEmpty() }
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText("20210303_100000.jpg").fetchSemanticsNodes().isEmpty() }
        javax.imageio.ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", foto("foto-sortmode-vuota.png"))

        // spento: tutte di nuovo
        onNodeWithText("SORT MODE").performClick(); waitForIdle()
        waitUntil(timeoutMillis = 5000) { nomi.all { n -> onAllNodesWithText(n).fetchSemanticsNodes().isNotEmpty() } }
        assertFalse(ModoPc.acceso)
        } finally { ModoPc.cambia(false); dimentica(); rimettiViste() }
    }

    @Test fun inThisPcAncheSenzaCloudEDalTelefono() = runComposeUiTest { try {
        ModoPc.cambia(true)
        val casa = Files.createTempDirectory("pc-sortmode").toFile()
        val pc = File(casa, "Nuove").apply { mkdirs() }
        val a = File(pc, "a.jpg").apply { writeBytes(jpg(0xFFC0392B.toInt())) }
        File(pc, "b.jpg").writeBytes(jpg(0xFF27AE60.toInt()))
        Casa.salvaVista("pc", "AZ", 0)
        var dove by androidx.compose.runtime.mutableStateOf("Nuove")
        setContent { Vestito(1f) { androidx.compose.runtime.key(dove) { val d = DiscoPc(casa); Pannello(d, "HOME", d, dove) } } }
        waitUntil(timeoutMillis = 20_000) { onAllNodesWithText("a.jpg").fetchSemanticsNodes().isNotEmpty() }
        // il «Pull from the phone» del vecchio Sorter ora sta qui
        onNodeWithText("FROM THE PHONE").assertExists()
        dove = "Nuove#0"
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithText("1 of 2", substring = true).fetchSemanticsNodes().isNotEmpty() }
        onRoot().performKeyInput { pressKey(Key.A) }; waitForIdle()
        waitUntil(timeoutMillis = 5000) { onAllNodesWithTag("visore 1 of 1").fetchSemanticsNodes().isNotEmpty() }
        assertTrue(Giudice.visti.ha(Giudice.chiave(com.the151universe.storage.CloudEntry(a.path, a.name, false, a.length(), a.lastModified(), null, a.path))))
        assertTrue(a.exists(), "A non tocca il file")
        } finally { ModoPc.cambia(false); rimettiViste() }
    }

    @Test fun randomDayLeFrecceRestanoViveDopoAeD() = runComposeUiTest { try {
        //: in Sort mode / Random day, dopo un confirm o un delete «I cannot use the arrows anymore»
        // la lista di una classe prima (fresca ma coi suoi file già cestinati) non è la mia: via, si rifà qui
        dimentica()
        ModoPc.cambia(true)
        val dir = Files.createTempDirectory("nube-sortmode-rd").toFile()
        val nube = NubeFinta(dir)
        val nomi = listOf("2019", "2020", "2021", "2022").map { a -> "Camera/$a/${a}0714_120000.jpg" }
        nomi.forEachIndexed { i, n -> File(dir, n).apply { parentFile.mkdirs(); writeBytes(jpg(0xFF2E86C1.toInt() + i * 0x303030)) } }
        setContent { Vestito(1f) { Pannello(nube, "CLOUD", null, "v:randomday#3") } }
        try { waitUntil(timeoutMillis = 90_000) { onAllNodesWithText("4 of 4", substring = true).fetchSemanticsNodes().isNotEmpty() } }
        catch (t: Throwable) { javax.imageio.ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", foto("foto-sortmode-rd-fallita.png")); throw t }
        // A sull'ultima: sparisce, si vede quella prima
        onRoot().performKeyInput { pressKey(Key.A) }; waitForIdle()
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText("3 of 3", substring = true).fetchSemanticsNodes().isNotEmpty() }
        // ← deve andare davvero indietro (prima il segno restava oltre la fine e ← non cambiava foto)
        onRoot().performKeyInput { pressKey(Key.DirectionLeft) }; waitForIdle()
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText("2 of 3", substring = true).fetchSemanticsNodes().isNotEmpty() }
        onRoot().performKeyInput { pressKey(Key.DirectionRight) }; waitForIdle()
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText("3 of 3", substring = true).fetchSemanticsNodes().isNotEmpty() }
        // D sull'ultima: poi ← → vanno ancora
        onRoot().performKeyInput { pressKey(Key.D) }; waitForIdle()
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithText("of 2", substring = true).fetchSemanticsNodes().isNotEmpty() }
        onRoot().performKeyInput { pressKey(Key.DirectionLeft) }; waitForIdle()
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText("1 of 2", substring = true).fetchSemanticsNodes().isNotEmpty() }
        onRoot().performKeyInput { pressKey(Key.DirectionRight) }; waitForIdle()
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText("2 of 2", substring = true).fetchSemanticsNodes().isNotEmpty() }
        } finally { ModoPc.cambia(false); dimentica() }
    }
}
