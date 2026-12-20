package com.the151universe.storage.pc

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.*
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * #abm9 (Sort mode sul PC: «I click A to confirm and then the arrows stop working… if I confirm or delete it
 * doesn't go through right away so then the next arrow click does nothing»). Le mani dell'utente: la foto aperta col doppio clic
 * vero, i tasti di fila senza aspettare lo schermo fra l'uno e l'altro.
 */
@OptIn(ExperimentalTestApi::class)
class SortModeVeloceUiTest {
    private fun jpg(colore: Int): ByteArray {
        val s = org.jetbrains.skia.Surface.makeRasterN32Premul(80, 60)
        s.canvas.clear(colore)
        return s.makeImageSnapshot().encodeToData(org.jetbrains.skia.EncodedImageFormat.JPEG, 85)!!.bytes
    }
    private val viste = File(Casa.config, "viste.json")
    private val visteDiPrima = try { viste.readText() } catch (_: Exception) { null }
    private fun rimettiViste() { try { if (visteDiPrima == null) viste.delete() else viste.writeText(visteDiPrima) } catch (_: Exception) {} }
    private fun dimentica() { try { com.the151universe.storage.Index.forget(Lista.casa); com.the151universe.storage.CloudList.forget(Lista.casa) } catch (_: Exception) {} }

    private fun cartella(nome: String, quante: Int): Pair<NubeFinta, List<String>> {
        val dir = Files.createTempDirectory("nube-veloce").toFile()
        val m = File(dir, "ProvaV/$nome").apply { mkdirs() }
        val nomi = (1..quante).map { i -> "202104%02d_100000.jpg".format(i) }
        nomi.forEachIndexed { i, n -> File(m, n).writeBytes(jpg(0xFF2E86C1.toInt() + i * 0x181818)) }
        return NubeFinta(dir) to nomi
    }
    private fun chiave(nome: String, n: String) = "cloud:ProvaV/$nome/$n"

    @Test fun aDiFilaGiudicaUnaDopoLAltra() = runComposeUiTest { try {
        ModoPc.cambia(true); Casa.salvaVista("cloud", "AZ", 0)
        val (nube, nomi) = cartella("04 2021 a", 4)
        setContent { Vestito(1f) { Pannello(nube, "CLOUD", null, "ProvaV/04 2021 a#0") } }
        waitUntil(timeoutMillis = 20_000) { onAllNodesWithText("1 of 4", substring = true).fetchSemanticsNodes().isNotEmpty() }
        // due A di fila, come le dita: la seconda vale per la foto arrivata al posto della prima
        onRoot().performKeyInput { pressKey(Key.A); pressKey(Key.A) }; waitForIdle()
        assertTrue(Giudice.visti.ha(chiave("04 2021 a", nomi[0])), "la prima giudicata")
        assertTrue(Giudice.visti.ha(chiave("04 2021 a", nomi[1])), "la seconda A vale per la seconda foto, non di nuovo per la prima")
        // A poi → subito: la freccia porta alla foto dopo quella arrivata, e A la giudica
        onRoot().performKeyInput { pressKey(Key.DirectionLeft) }; waitForIdle()
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText("1 of 2", substring = true).fetchSemanticsNodes().isNotEmpty() }
        onRoot().performKeyInput { pressKey(Key.DirectionRight); pressKey(Key.A) }; waitForIdle()
        assertTrue(Giudice.visti.ha(chiave("04 2021 a", nomi[3])), "→ poi A: la quarta")
        assertTrue(!Giudice.visti.ha(chiave("04 2021 a", nomi[2])), "la terza non toccata")
        } finally { ModoPc.cambia(false); dimentica(); rimettiViste() }
    }

    @Test fun apertaColDoppioClicLeFrecceVannoDopoA() = runComposeUiTest { try {
        ModoPc.cambia(true); Casa.salvaVista("cloud", "AZ", 0)
        val (nube, nomi) = cartella("04 2021 b", 4)
        setContent { Vestito(1f) { Pannello(nube, "CLOUD", null, "ProvaV/04 2021 b") } }
        waitUntil(timeoutMillis = 20_000) { onAllNodesWithText(nomi[0]).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText(nomi[0]).performMouseInput { doubleClick() }; waitForIdle()
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithText("1 of 4", substring = true).fetchSemanticsNodes().isNotEmpty() }
        onRoot().performKeyInput { pressKey(Key.A) }; waitForIdle()
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText("1 of 3", substring = true).fetchSemanticsNodes().isNotEmpty() }
        // la tessera cliccata è sparita dalla griglia: le frecce devono andare lo stesso
        onRoot().performKeyInput { pressKey(Key.DirectionRight) }; waitForIdle()
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText("2 of 3", substring = true).fetchSemanticsNodes().isNotEmpty() }
        onRoot().performKeyInput { pressKey(Key.D) }; waitForIdle()
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithText("of 2", substring = true).fetchSemanticsNodes().isNotEmpty() }
        onRoot().performKeyInput { pressKey(Key.DirectionLeft) }; waitForIdle()
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText("1 of 2", substring = true).fetchSemanticsNodes().isNotEmpty() }
        } finally { ModoPc.cambia(false); dimentica(); rimettiViste() }
    }
}
