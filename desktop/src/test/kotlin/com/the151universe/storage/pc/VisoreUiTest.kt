package com.the151universe.storage.pc

import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.*
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertTrue

/** Il visore del PC con la barra del telefono: Upload · Delete · Info · More, Rotate, un clic nasconde i comandi. */
@OptIn(ExperimentalTestApi::class)
class VisoreUiTest {
    @Test fun barraDelTelefono() = runComposeUiTest {
        val casa = File(System.getenv("XDG_DATA_HOME"), "vis-" + System.nanoTime()); val m = File(casa, "Album"); m.mkdirs()
        for ((i, c) in listOf(Color(0xC0392B), Color(0x2E86C1)).withIndex()) {
            val b = BufferedImage(800, 400, BufferedImage.TYPE_INT_RGB); val g = b.createGraphics(); g.color = c; g.fillRect(0, 0, 800, 400)
            g.color = Color.WHITE; g.fillRect(0, 0, 200, 100); g.dispose(); ImageIO.write(b, "jpg", File(m, "foto$i.jpg"))
        }
        setContent { Vestito(1f) { val d = DiscoPc(casa); Pannello(d, "HOME", d, "Album#0") } }
        waitUntil(timeoutMillis = 15000) { onAllNodesWithText("1 of 2", substring = true).fetchSemanticsNodes().isNotEmpty() }
        waitUntil(timeoutMillis = 30000) { onAllNodesWithText("Loading the photo…").fetchSemanticsNodes().isEmpty() }
        onNodeWithText("UPLOAD").assertExists(); onNodeWithText("DELETE").assertExists(); onNodeWithText("INFO").assertExists()
        onNodeWithText("ROTATE").performMouseInput { click() }; waitForIdle()
        ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", File(System.getProperty("user.dir"), "build/foto-visore.png"))
        onNodeWithText("MORE").performMouseInput { click() }; waitForIdle()
        onNodeWithText("Rename  (F2)").assertExists(); onNodeWithText("Move to…").assertExists(); onNodeWithText("Open with…").assertExists()
        onNodeWithText("Move to…").performMouseInput { click() }; waitForIdle()
        onNodeWithText("MOVE HERE").assertExists()
    }

    /** chiudendo, il visore sfuma via (150 ms) come entra; prima spariva a taglio. */
    @Test fun chiudendoSfuma() = runComposeUiTest {
        val casa = File(System.getenv("XDG_DATA_HOME"), "vis-" + System.nanoTime()); val m = File(casa, "Album"); m.mkdirs()
        for (i in 0..1) { val b = BufferedImage(400, 200, BufferedImage.TYPE_INT_RGB); val g = b.createGraphics(); g.color = Color(0x2E86C1); g.fillRect(0, 0, 400, 200); g.dispose(); ImageIO.write(b, "jpg", File(m, "foto$i.jpg")) }
        setContent { Vestito(1f) { val d = DiscoPc(casa); Pannello(d, "HOME", d, "Album#0") } }
        waitUntil(timeoutMillis = 15000) { onAllNodesWithText("1 of 2", substring = true).fetchSemanticsNodes().isNotEmpty() }
        waitForIdle()
        mainClock.autoAdvance = false
        onRoot().performKeyInput { pressKey(Key.Escape) }
        mainClock.advanceTimeBy(48)
        assertTrue(onAllNodesWithText("1 of 2", substring = true).fetchSemanticsNodes().isNotEmpty(), "a metà della dissolvenza il visore c'è ancora")
        mainClock.autoAdvance = true; mainClock.advanceTimeBy(600); waitForIdle()
        assertTrue(onAllNodesWithText("1 of 2", substring = true).fetchSemanticsNodes().isEmpty(), "finita la dissolvenza il visore non c'è più")
    }
}
