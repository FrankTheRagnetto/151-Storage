package com.the151universe.storage.pc

import androidx.compose.ui.test.*
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * in Random day il Delete sposta il file nel cestino del cloud
 * (con la sua scheda), non solo via dallo schermo. Cloud finto ([NubeFinta]), gesti veri.
 */
@OptIn(ExperimentalTestApi::class)
class RandomDayUiTest {

    private fun jpg(): ByteArray {
        val s = org.jetbrains.skia.Surface.makeRasterN32Premul(80, 60)
        s.canvas.clear(0xFF2E86C1.toInt())
        return s.makeImageSnapshot().encodeToData(org.jetbrains.skia.EncodedImageFormat.JPEG, 85)!!.bytes
    }

    @Test fun cancellareDaRandomDayAccadeDavvero() = runComposeUiTest { try {
        val dir = Files.createTempDirectory("nube-rd").toFile()
        val nube = NubeFinta(dir)
        val foto = File(dir, "Camera/2024/IMG_20240531_120000.jpg").apply { parentFile.mkdirs(); writeBytes(jpg()) }
        setContent { Vestito(1f) { Pannello(nube, "CLOUD", null, "v:randomday") } }
        // la lista di tutto il cloud la fa il PC adesso; l'unico giorno è il 31/05, la cella appare (anteprima o «JPG»)
        fun cella() = onAllNodesWithContentDescription("IMG_20240531_120000.jpg") to onAllNodesWithText("JPG")
        waitUntil(timeoutMillis = 20_000) { cella().let { (a, b) -> a.fetchSemanticsNodes().isNotEmpty() || b.fetchSemanticsNodes().isNotEmpty() } }
        val nodo = cella().let { (a, b) -> if (a.fetchSemanticsNodes().isNotEmpty()) a.onFirst() else b.onFirst() }
        // tieni premuto = selezione, poi DELETE e la conferma
        nodo.performMouseInput { moveTo(center); press(); advanceEventTime(1500); release() }; waitForIdle()
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText("DELETE").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("DELETE").performMouseInput { click() }; waitForIdle()
        // subito, senza la conferma (UNDO a schermo)
        // DAVVERO: il file non è più al suo posto ed è nel cestino del cloud con la sua scheda
        waitUntil(timeoutMillis = 10_000) { !foto.exists() }
        val cestino = File(dir, ".151-storage-trash").takeIf { it.isDirectory } ?: File(dir, ".trash")
        assertTrue(cestino.isDirectory, "il cestino del cloud non è nato")
        val voce = cestino.listFiles()?.firstOrNull { it.isDirectory && File(it, "IMG_20240531_120000.jpg").isFile }
        assertTrue(voce != null, "il file non è nel cestino del cloud")
        assertTrue(File(voce, "meta.json").isFile, "la scheda del cestino manca: non si potrebbe rimettere a posto")
        // e non torna: la vista si rilegge e resta vuota (CloudState lo sa anche a lista vecchia)
        waitUntil(timeoutMillis = 10_000) {
            cella().let { (a, b) -> a.fetchSemanticsNodes().isEmpty() && b.fetchSemanticsNodes().isEmpty() }
        }
        waitForIdle()
        // la lista fresca (col suo unico file ormai cestinato) non resta alla classe dopo: una prova in v:randomday
        // che la eredita vede «nessun giorno» per sempre (visto nella suite del 07/12, rosso anche sul tree pulito)
        } finally { try { com.the151universe.storage.Index.forget(Lista.casa); com.the151universe.storage.CloudList.forget(Lista.casa) } catch (_: Exception) {} }
    }
}
