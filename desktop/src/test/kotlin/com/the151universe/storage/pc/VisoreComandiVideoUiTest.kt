package com.the151universe.storage.pc

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.*
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.File
import java.util.Collections
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * I comandi del video a schermo nel visore del PC (parità C37): sul telefono un video ha −10 s · play/pausa ·
 * +10 s (pBack/pToggle/pFwd); sul PC prima solo la tastiera. Ora sul video ci sono «−10s», «PAUSE» (o «PLAY» se mpv
 * è in pausa) e «+10s» accanto a FULL SCREEN, e il clic manda il comando a mpv; su una foto non ci sono. Senza finestra
 * vera mpv non nasce: i comandi li raccoglie [VisoreVideo.finto]. Anche i tasti passano dalla stessa strada.
 */
@OptIn(ExperimentalTestApi::class)
class VisoreComandiVideoUiTest {
    @Test fun bottoniDelVideo() = runComposeUiTest {
        val casa = File(System.getenv("XDG_DATA_HOME"), "comandi-" + System.nanoTime()); val m = File(casa, "Album"); m.mkdirs()
        val v = File(m, "a_clip.mp4")
        ProcessBuilder("ffmpeg", "-loglevel", "error", "-y", "-f", "lavfi", "-i", "testsrc=size=320x240:rate=30:duration=2", "-pix_fmt", "yuv420p", v.path).start().waitFor()
        assertTrue(v.length() > 0, "video di prova fatto")
        val b = BufferedImage(400, 300, BufferedImage.TYPE_INT_RGB); val g = b.createGraphics(); g.color = Color(0x2E86C1); g.fillRect(0, 0, 400, 300); g.dispose()
        ImageIO.write(b, "jpg", File(m, "b_foto.jpg"))
        val mandati = Collections.synchronizedList(mutableListOf<String>())
        VisoreVideo.finto = { mandati += it }
        VisoreVideo.inPausa = false
        try {
            setContent { Vestito(1f) { val d = DiscoPc(casa); Pannello(d, "HOME", d, "Album#0") } }
            waitUntil(timeoutMillis = 15000) { onAllNodesWithText("of 2", substring = true).fetchSemanticsNodes().isNotEmpty() }
            // si parte dal video: se l'ordine della vista mette prima la foto, si va avanti di una
            if (onAllNodesWithText("FULL SCREEN").fetchSemanticsNodes().isEmpty()) { onNodeWithContentDescription("Next").performMouseInput { click() }; waitForIdle() }
            onNodeWithText("FULL SCREEN").assertExists()

            // sul video: i tre comandi, e ognuno manda il suo a mpv
            onNodeWithText("−10s").performMouseInput { click() }; waitForIdle()
            onNodeWithText("PAUSE").performMouseInput { click() }; waitForIdle()
            onNodeWithText("+10s").performMouseInput { click() }; waitForIdle()
            assertEquals(listOf("salta -10", "pausa", "salta 10"), mandati.toList())

            // mpv dice «in pausa» (anche se la pausa è arrivata da Spazio o dalla sua barra): il bottone diventa PLAY
            runOnUiThread { VisoreVideo.inPausa = true }; waitForIdle()
            onNodeWithText("PLAY").assertExists(); onNodeWithText("PAUSE").assertDoesNotExist()
            onNodeWithText("PLAY").performMouseInput { click() }; waitForIdle()
            assertEquals("pausa", mandati.last())

            // i tasti passano dalla stessa strada (prima solo loro, direttamente a mpv)
            val prima = mandati.size
            onRoot().performKeyInput { pressKey(Key.DirectionUp) }; waitForIdle()
            waitUntil(timeoutMillis = 3000) { mandati.size > prima }
            assertEquals("salta 10", mandati.last())

            // il tutto schermo resta com'era: entra ed esce, i comandi restano lì
            onNodeWithText("FULL SCREEN").performMouseInput { click() }; waitForIdle()
            onNodeWithText("EXIT FULL SCREEN").assertExists(); onNodeWithText("+10s").assertExists()
            onNodeWithText("EXIT FULL SCREEN").performMouseInput { click() }; waitForIdle()

            // sulla foto i comandi del video non ci sono
            val altra = if (onAllNodesWithContentDescription("Next").fetchSemanticsNodes().isNotEmpty()) "Next" else "Previous"
            onNodeWithContentDescription(altra).performMouseInput { click() }; waitForIdle()
            onNodeWithText("ROTATE").assertExists()
            for (t in listOf("−10s", "+10s", "PLAY", "PAUSE")) onNodeWithText(t).assertDoesNotExist()
        } finally {
            VisoreVideo.finto = null; VisoreVideo.inPausa = false
        }
    }
}
