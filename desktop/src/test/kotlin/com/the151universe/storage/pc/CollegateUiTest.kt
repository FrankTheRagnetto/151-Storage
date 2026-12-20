package com.the151universe.storage.pc

import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.*
import com.the151universe.storage.LinkPlan
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Settings › Linked folders sul PC coi gesti veri del mouse: lo stato in parole, «Sync now», le cancellazioni ferme
 * («Bring them back»), «Unlink» con conferma (i file restano). Cartella anonima della casa delle prove ⇄ cloud finto.
 */
@OptIn(ExperimentalTestApi::class)
class CollegateUiTest {
    @Test fun statoSyncFermeScollega() = runComposeUiTest {
        for (c in Collegate.tutte()) Collegate.togli(c.id)
        val casa = File(System.getenv("XDG_DATA_HOME")); val n = System.nanoTime()
        val pc = File(casa, "ui-pc-$n").apply { mkdirs() }
        val nube = File(casa, "ui-nube-$n").apply { mkdirs(); File(this, ".trash").mkdirs() }
        val d = NubeFinta(nube)
        val tot = LinkPlan.MAX_DELETE + 3
        for (i in 1..tot) File(pc, "n$i.md").writeText("note $i")
        val l = Collegate.aggiungi(pc, "Notes")
        setContent { Vestito(1f) { androidx.compose.foundation.layout.Column { CartelleCollegate({ d }) } } }
        waitForIdle()
        onNodeWithText("${pc.name}  ⇄  Notes").assertExists()
        onNodeWithText("Not synced yet").assertExists()

        onNodeWithText("SYNC NOW").performMouseInput { click() }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithText("In sync", substring = true).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(tot, File(nube, "Notes").list()!!.size, "tutto nel cloud")

        // troppe cancellazioni sul PC: si fermano e si chiede
        for (i in 1..LinkPlan.MAX_DELETE + 1) File(pc, "n$i.md").delete()
        onNodeWithText("SYNC NOW").performMouseInput { click() }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithText("deletions waiting for your OK", substring = true).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(tot, File(nube, "Notes").list()!!.size, "nel cloud niente è andato via")
        javax.imageio.ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", File(System.getProperty("user.dir"), "build/collegate-ferme.png"))
        onNodeWithText("BRING THEM BACK").performMouseInput { click() }
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithText("In sync", substring = true).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(tot, pc.list()!!.size, "tornati sul PC")
        onNodeWithText("BRING THEM BACK").assertDoesNotExist()

        // Unlink chiede, poi scollega; i file restano da tutte e due le parti
        onNodeWithText("UNLINK").performMouseInput { click() }; waitForIdle()
        onNodeWithText("Files stay on both sides", substring = true).assertExists()
        assertEquals(1, Collegate.tutte().size, "il primo clic chiede soltanto")
        onNodeWithText("SURE? UNLINK").performMouseInput { click() }; waitForIdle()
        assertTrue(Collegate.tutte().none { it.id == l.id })
        onNodeWithText("${pc.name}  ⇄  Notes").assertDoesNotExist()
        assertEquals(tot, pc.list()!!.size); assertEquals(tot, File(nube, "Notes").list()!!.size)
        waitForIdle(); Thread.sleep(300); waitForIdle()
    }
}
