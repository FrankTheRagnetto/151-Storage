package com.the151universe.storage.pc

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.*
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * «Keep on this PC» (parità con «Keep on phone»): il clic destro su una cartella del Cloud la porta giù nella casa
 * dati dell'app (`151-storage/offline/<percorso>`), la cartella scesa è un album in Media, e un secondo giro scende solo ciò
 * che manca (uguale = saltato, mai riscaricato). Gesti veri del mouse; cloud finto e casa finta delle prove, mai il cloud.
 */
@OptIn(ExperimentalTestApi::class)
class TieniSulPcUiTest {
    private fun foto(f: File, colore: Int) {
        f.parentFile.mkdirs()
        val b = BufferedImage(40, 30, BufferedImage.TYPE_INT_RGB); val g = b.createGraphics(); g.color = java.awt.Color(colore); g.fillRect(0, 0, 40, 30); g.dispose()
        ImageIO.write(b, "png", f)
    }

    private fun ComposeUiTest.tieni() {
        onNodeWithText("Gita").performMouseInput { rightClick() }; waitForIdle()
        onNodeWithText("Keep on this PC").performMouseInput { click() }; waitForIdle()
    }

    @Test fun scendeEInMediaESecondoGiroSoloIlNuovo() = runComposeUiTest {
        val n = System.nanoTime()
        val casa = File(System.getenv("XDG_DATA_HOME"), "kp-casa-$n").apply { mkdirs() }
        System.setProperty("user.home", casa.path)   // Media legge solo la casa finta
        val nube = File(System.getenv("XDG_DATA_HOME"), "kp-nube-$n").apply { mkdirs() }
        val gita = File(nube, "Foto/Gita")
        foto(File(gita, "a.png"), 0xff0000); foto(File(gita, "b.png"), 0x00ff00); foto(File(gita, "Sera/c.png"), 0x0000ff)
        File(gita, "nota.txt").writeText("ciao")
        val d = NubeFinta(nube)
        var dove by mutableStateOf("cloud")
        setContent { Vestito(1f) { if (dove == "cloud") Pannello(d, "CLOUD", null, "Foto") else RaccoltaPc("media") } }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithText("Gita").fetchSemanticsNodes().isNotEmpty() }

        // 1) la voce c'è sul menu di una cartella del cloud, e il clic porta giù tutto nel posto dell'app
        tieni()
        waitUntil(timeoutMillis = 20_000) { onAllNodesWithText("Kept on this PC", substring = true).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Kept on this PC: 4 downloaded").assertExists()
        val giu = File(Casa.dati, "offline/Foto/Gita")
        for (p in listOf("a.png", "b.png", "Sera/c.png", "nota.txt")) assertEquals(File(gita, p).readBytes().toList(), File(giu, p).readBytes().toList(), p)
        assertTrue(giu.walkTopDown().none { it.name.endsWith(".part") }, "nessun provvisorio rimasto")
        assertEquals(File(gita, "a.png").lastModified() / 1000, File(giu, "a.png").lastModified() / 1000, "la data è quella del cloud")

        // 2) secondo giro: solo il nuovo scende; ciò che c'è (stesso nome, stessa misura) è saltato, non riscaricato
        val segno = ByteArray(File(giu, "a.png").length().toInt()) { 7 }
        File(giu, "a.png").writeBytes(segno)
        foto(File(gita, "d.png"), 0xffff00)
        tieni()
        waitUntil(timeoutMillis = 20_000) { onAllNodesWithText("Kept on this PC: 1 downloaded · 4 already here").fetchSemanticsNodes().isNotEmpty() }
        assertTrue(File(giu, "a.png").readBytes().contentEquals(segno), "a.png non riscaricato")
        assertTrue(File(giu, "d.png").isFile, "il nuovo è sceso")
        assertEquals(listOf("Foto/Gita"), SulPc.tenute())

        // 3) in Media la cartella scesa è un album (le sottocartelle dentro di lei, come «Keep on phone»)
        dove = "media"
        waitUntil(timeoutMillis = 20_000) { onAllNodesWithText("Gita").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Sera").assertDoesNotExist()
        val r = Raccolta("media"); val tutto = r.leggi()
        assertEquals(listOf(giu.path to 4), r.album(tutto), "un album, le quattro foto (la nota no: non è una foto)")
        waitForIdle(); Thread.sleep(400); waitForIdle()
    }
}
