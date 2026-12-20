package com.the151universe.storage.pc

import androidx.compose.ui.test.*
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/** Il cestino del PC con «Undo» per 8 s, come il telefono. In una classe sua: ogni classe gira nel suo processo (build.gradle.kts). Gesti veri, file anonimi nella casa delle prove. */
@OptIn(ExperimentalTestApi::class)
class CestinoUiTest {
    private fun casa(): File {
        val m = File(System.getenv("XDG_DATA_HOME"), "az-" + System.nanoTime()); m.mkdirs()
        listOf("uno.txt", "due.txt").forEach { File(m, it).writeText(it) }
        return m
    }
    private fun ComposeUiTest.apri(m: File) {
        setContent { Vestito(1f) { val d = DiscoPc(m); Pannello(d, "HOME", d, "") } }
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText("uno.txt").fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun cestinoPoiUndo() = runComposeUiTest {
        val m = casa(); apri(m)
        onNodeWithText("uno.txt").performMouseInput { click() }; mainClock.advanceTimeBy(600); waitForIdle()
        onNodeWithText("DELETE").performMouseInput { click() }; waitForIdle()
        // subito, nessuna domanda
        // «Undo» resta 8 s veri (non del disegno): la prova lo trova senza fermare l'orologio
        waitUntil(timeoutMillis = 7000) { !File(m, "uno.txt").exists() && onAllNodesWithText("UNDO").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("UNDO").performMouseInput { click() }
        waitUntil(timeoutMillis = 8000) { File(m, "uno.txt").exists() }
        // il lavoro dell'Undo finisce prima della prova dopo (un lavoro ancora vivo scriveva nello schermo della prova seguente)
        waitUntil(timeoutMillis = 8000) { onAllNodesWithText("Back where it was").fetchSemanticsNodes().isNotEmpty() && onAllNodesWithText("uno.txt").fetchSemanticsNodes().isNotEmpty() }
        waitForIdle()
    }
}
