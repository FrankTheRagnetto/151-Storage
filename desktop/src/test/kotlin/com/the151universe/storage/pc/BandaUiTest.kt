package com.the151universe.storage.pc

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import java.io.File
import kotlin.test.Test

/** Trascinare nel vuoto sceglie ciò che il riquadro tocca (come tieni-e-scorri del telefono). Mouse vero, file anonimi. */
@OptIn(ExperimentalTestApi::class)
class BandaUiTest {
    @Test fun riquadroSceglieLeRigheToccate() = runComposeUiTest {
        val m = File(System.getenv("XDG_DATA_HOME"), "bd-" + System.nanoTime()); m.mkdirs()
        listOf("uno.txt", "due.txt", "tre.txt").forEach { File(m, it).writeText(it) }
        setContent { Vestito(1f) { val d = DiscoPc(m); Pannello(d, "HOME", d, "") } }
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText("uno.txt").fetchSemanticsNodes().isNotEmpty() }
        // A–Z: due, tre, uno. Dal vuoto sotto «uno» su fino a «tre»: due righe
        val uno = onNodeWithText("uno.txt").fetchSemanticsNode().boundsInRoot
        val tre = onNodeWithText("tre.txt").fetchSemanticsNode().boundsInRoot
        onRoot().performMouseInput {
            moveTo(Offset(uno.center.x, uno.bottom + 120f)); press()
            for (k in 1..10) moveTo(Offset(uno.center.x, uno.bottom + 120f + (tre.center.y - uno.bottom - 120f) * k / 10f))
            release()
        }
        waitForIdle()
        onNodeWithText("2 SELECTED").assertExists()
        waitForIdle(); Thread.sleep(300); waitForIdle()
    }
}
