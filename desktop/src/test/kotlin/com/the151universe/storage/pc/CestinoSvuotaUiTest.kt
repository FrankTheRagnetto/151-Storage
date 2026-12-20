package com.the151universe.storage.pc

import androidx.compose.ui.test.*
import java.io.File
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** EMPTY TRASH del cestino del computer: prima chiede, «Cancel» non tocca niente, poi svuota per sempre. Cestino FINTO delle prove. */
@OptIn(ExperimentalTestApi::class)
class CestinoSvuotaUiTest {
    @Test fun emptyChiedePoiSvuota() = runComposeUiTest {
        val m = File(System.getenv("XDG_DATA_HOME"), "cs-" + System.nanoTime()).apply { mkdirs() }
        val a = File(m, "a-${System.nanoTime()}.txt").apply { writeText("a") }
        val b = File(m, "b-${System.nanoTime()}.txt").apply { writeText("b") }
        val d = DiscoPc(m)
        d.cestina(listOf(d.info(a.path)!!, d.info(b.path)!!))
        val cestino = CestinoSistema()
        assertTrue(cestino.list().any { it.origRel == a.path } && cestino.list().any { it.origRel == b.path })
        setContent { Vestito(1f) { Pannello(d, "HOME", d, "") } }
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText("TRASH").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("TRASH").performMouseInput { click() }
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText(a.name).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("EMPTY TRASH").performMouseInput { click() }; waitForIdle()
        onNodeWithText("Delete forever?").assertExists()
        onNodeWithText("This can't be undone.", substring = true).assertExists()
        onNodeWithText("CANCEL").performMouseInput { click() }; waitForIdle()
        assertTrue(cestino.list().any { it.origRel == a.path })      // annullato: niente toccato
        onNodeWithText("EMPTY TRASH").performMouseInput { click() }; waitForIdle()
        onNodeWithText("DELETE FOREVER").performMouseInput { click() }
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText("What you delete waits here for 30 days.").fetchSemanticsNodes().isNotEmpty() }
        assertTrue(cestino.list().isEmpty())
        assertFalse(a.exists() || b.exists())
        waitForIdle(); Thread.sleep(400); waitForIdle()
    }
}
