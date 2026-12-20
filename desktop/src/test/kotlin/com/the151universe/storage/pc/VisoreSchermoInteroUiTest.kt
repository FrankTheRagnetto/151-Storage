package com.the151universe.storage.pc

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.*
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Il video a tutto schermo sul PC (C37, come «pFull» del telefono): nel visore di un video c'è «FULL SCREEN»,
 * premuto il visore prende tutta la finestra (via lato e briciole, qui «HOME»), Esc o lo stesso bottone tornano come
 * prima col visore ancora aperto, e passare a una foto esce da solo. La finestra vera (WindowPlacement) qui non c'è.
 */
@OptIn(ExperimentalTestApi::class)
class VisoreSchermoInteroUiTest {
    @Test fun bottoneEsc() = runComposeUiTest {
        val casa = File(System.getenv("XDG_DATA_HOME"), "intero-" + System.nanoTime()); val m = File(casa, "Album"); m.mkdirs()
        val v = File(m, "a_clip.mp4")
        ProcessBuilder("ffmpeg", "-loglevel", "error", "-y", "-f", "lavfi", "-i", "testsrc=size=320x240:rate=30:duration=2", "-pix_fmt", "yuv420p", v.path).start().waitFor()
        assertTrue(v.length() > 0, "video di prova fatto")
        val b = BufferedImage(400, 300, BufferedImage.TYPE_INT_RGB); val g = b.createGraphics(); g.color = Color(0x2E86C1); g.fillRect(0, 0, 400, 300); g.dispose()
        ImageIO.write(b, "jpg", File(m, "b_foto.jpg"))
        setContent { Vestito(1f) { val d = DiscoPc(casa); Pannello(d, "HOME", d, "Album#0") } }
        waitUntil(timeoutMillis = 15000) { onAllNodesWithText("of 2", substring = true).fetchSemanticsNodes().isNotEmpty() }
        // si parte dal video: se l'ordine della vista mette prima la foto, si va avanti di una
        if (onAllNodesWithText("FULL SCREEN").fetchSemanticsNodes().isEmpty()) { onNodeWithContentDescription("Next").performMouseInput { click() }; waitForIdle() }
        fun home() = onAllNodesWithText("HOME").fetchSemanticsNodes().size
        assertTrue(home() > 0, "prima: lato e briciole ci sono")
        onNodeWithText("FULL SCREEN").performMouseInput { click() }; waitForIdle()
        onNodeWithText("EXIT FULL SCREEN").assertExists()
        assertTrue(home() == 0, "a tutto schermo il visore prende tutta la finestra")
        // Esc esce dal tutto schermo, non dal visore
        onRoot().performKeyInput { pressKey(Key.Escape) }; waitForIdle()
        onNodeWithText("FULL SCREEN").assertExists()
        onNodeWithText("of 2", substring = true).assertExists()
        assertTrue(home() > 0, "dopo Esc lato e briciole tornano")
        // lo stesso bottone entra ed esce
        onNodeWithText("FULL SCREEN").performMouseInput { click() }; waitForIdle()
        onNodeWithText("EXIT FULL SCREEN").performMouseInput { click() }; waitForIdle()
        onNodeWithText("FULL SCREEN").assertExists(); assertTrue(home() > 0, "dopo il bottone lato e briciole tornano")
        // a tutto schermo si passa alla foto: si torna come prima da soli (stopVideo del telefono), e sulla foto il bottone non c'è
        onNodeWithText("FULL SCREEN").performMouseInput { click() }; waitForIdle()
        val altra = if (onAllNodesWithContentDescription("Next").fetchSemanticsNodes().isNotEmpty()) "Next" else "Previous"
        onNodeWithContentDescription(altra).performMouseInput { click() }; waitForIdle()
        onNodeWithText("ROTATE").assertExists()
        onNodeWithText("FULL SCREEN", substring = true).assertDoesNotExist()
        assertTrue(home() > 0, "sulla foto lato e briciole sono tornati")
    }
}
