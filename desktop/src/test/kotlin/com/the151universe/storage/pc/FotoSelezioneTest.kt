package com.the151universe.storage.pc

import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.*
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test

/** Una foto della selezione col gesto vero (foto anonime colorate fatte qui), salvata in build/ per guardarla: niente sullo schermo dell'utente. */
@OptIn(ExperimentalTestApi::class)
class FotoSelezioneTest {
    @Test fun fotoDellaBarra() = runComposeUiTest {
        val m = File(System.getenv("XDG_DATA_HOME"), "foto-" + System.nanoTime()); m.mkdirs()
        listOf(Color(0xC0392B), Color(0x2E86C1), Color(0x27AE60), Color(0xF1C40F), Color(0x8E44AD), Color(0xE67E22)).forEachIndexed { i, c ->
            val b = BufferedImage(400, 300, BufferedImage.TYPE_INT_RGB); val g = b.createGraphics(); g.color = c; g.fillRect(0, 0, 400, 300); g.dispose()
            ImageIO.write(b, "jpg", File(m, "foto$i.jpg"))
        }
        File(m, "Viaggio").mkdirs(); File(m, "note.txt").writeText("x")
        setContent { Vestito(1f) { val d = DiscoPc(m); Pannello(d, "HOME", d, "") } }
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText("note.txt").fetchSemanticsNodes().isNotEmpty() }
        Thread.sleep(3000); waitForIdle()   // le anteprime
        val celle = onAllNodes(hasClickAction())
        onNodeWithText("note.txt").performMouseInput { moveTo(center); press(); advanceEventTime(1500); release() }; waitForIdle()
        onNodeWithText("SELECT ALL").performMouseInput { click() }; waitForIdle()
        onNodeWithText("note.txt").performMouseInput { click() }; mainClock.advanceTimeBy(600); waitForIdle()
        val out = File(System.getProperty("user.dir"), "build/foto-selezione.png")
        ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", out)
        println("FOTO " + out)
    }
}
