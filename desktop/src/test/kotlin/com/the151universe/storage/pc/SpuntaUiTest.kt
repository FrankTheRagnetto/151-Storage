package com.the151universe.storage.pc

import androidx.compose.ui.test.*
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * La spunta della scelta anche su cartelle e righe dei file (A7), come sul telefono: prima solo le miniature la
 * avevano, cartelle e righe solo lo sfondo colorato. Gesti veri del mouse, file anonimi nella casa delle prove.
 */
@OptIn(ExperimentalTestApi::class)
class SpuntaUiTest {
    @Test fun cartellaERigaScelteHannoLaSpunta() = runComposeUiTest {
        val m = File(System.getenv("XDG_DATA_HOME"), "spunta-" + System.nanoTime()); m.mkdirs()
        File(m, "cartellina").mkdirs(); File(m, "uno.txt").writeText("uno")
        setContent { Vestito(1f) { val d = DiscoPc(m); Pannello(d, "HOME", d, "") } }
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText("uno.txt").fetchSemanticsNodes().isNotEmpty() }
        fun spunte() = onAllNodesWithContentDescription("selected").fetchSemanticsNodes().size
        assertEquals(0, spunte(), "niente scelto, niente spunte")
        onNodeWithText("cartellina").performMouseInput { moveTo(center); press(); advanceEventTime(1500); release() }; waitForIdle()
        onNodeWithText("1 SELECTED").assertExists()
        assertEquals(1, spunte(), "la cartella scelta ha la spunta")
        onNodeWithText("uno.txt").performMouseInput { moveTo(center); click() }; mainClock.advanceTimeBy(600); waitForIdle()
        onNodeWithText("2 SELECTED").assertExists()
        assertEquals(2, spunte(), "anche la riga del file scelta ha la spunta")
        onNodeWithText("cartellina").performMouseInput { moveTo(center); click() }; mainClock.advanceTimeBy(600); waitForIdle()
        assertEquals(1, spunte(), "tolta la cartella, resta la spunta del file")
    }
}
