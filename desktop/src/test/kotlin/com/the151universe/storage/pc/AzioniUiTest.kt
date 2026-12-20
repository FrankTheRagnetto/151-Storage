package com.the151universe.storage.pc

import androidx.compose.ui.test.*
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/** Le azioni del telefono sul PC: Refresh. Una prova a schermo per classe: ogni classe nel suo processo (build.gradle.kts). Gesti veri, file anonimi nella casa delle prove. */
@OptIn(ExperimentalTestApi::class)
class AzioniUiTest {
    private fun casa(): File {
        val m = File(System.getenv("XDG_DATA_HOME"), "az-" + System.nanoTime()); m.mkdirs()
        listOf("uno.txt", "due.txt").forEach { File(m, it).writeText(it) }
        return m
    }
    private fun ComposeUiTest.apri(m: File) {
        setContent { Vestito(1f) { val d = DiscoPc(m); Pannello(d, "HOME", d, "") } }
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText("uno.txt").fetchSemanticsNodes().isNotEmpty() }
    }

    /** A fine prova i lavori sul disco (rilettura, vista salvata) finiscono prima che parta la prova seguente nello stesso processo. */
    private fun ComposeUiTest.assesta() { waitForIdle(); Thread.sleep(400); waitForIdle() }

    @Test fun refreshVedeIFileNuovi() = runComposeUiTest {
        val m = casa(); apri(m)
        File(m, "tre.txt").writeText("x")
        onNodeWithText("REFRESH").performMouseInput { click() }
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText("tre.txt").fetchSemanticsNodes().isNotEmpty() }
        assesta()
    }
}
