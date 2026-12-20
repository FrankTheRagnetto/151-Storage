package com.the151universe.storage.pc

import androidx.compose.ui.test.*
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/** «Move to…» come sul telefono: cartella nuova dal selettore, poi le ultime destinazioni in cima. Gesti veri, file anonimi. */
@OptIn(ExperimentalTestApi::class)
class SpostaUiTest {
    @Test fun nuovaCartellaPoiRecenti() = runComposeUiTest {
        val m = File(System.getenv("XDG_DATA_HOME"), "sp-" + System.nanoTime()); m.mkdirs()
        listOf("uno.txt", "due.txt").forEach { File(m, it).writeText(it) }
        setContent { Vestito(1f) { val d = DiscoPc(m); Pannello(d, "HOME", d, "") } }
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText("uno.txt").fetchSemanticsNodes().isNotEmpty() }
        fun sposta(nome: String) {
            onNodeWithText(nome).performMouseInput { click() }; mainClock.advanceTimeBy(600); waitForIdle()
            onNodeWithText("MORE").performMouseInput { click() }; waitForIdle()
            onNodeWithText("Move to…").performMouseInput { click() }; waitForIdle()
        }
        sposta("uno.txt")
        onNodeWithText("+ NEW FOLDER").performMouseInput { click() }; waitForIdle()
        onAllNodes(hasSetTextAction()).filterToOne(hasText("Folder name", substring = true) or hasAnyDescendant(hasText("Folder name"))).performTextInput("Archivio")
        onNodeWithText("OK").performMouseInput { click() }
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText("Archivio", substring = true).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("MOVE HERE").performMouseInput { click() }
        waitUntil(timeoutMillis = 5000) { File(m, "Archivio/uno.txt").isFile }
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText("due.txt").fetchSemanticsNodes().isNotEmpty() }
        sposta("due.txt")
        onNodeWithText("RECENT").assertExists()
        // la riga subito sotto «RECENT» (la stessa cartella c'è anche nell'elenco di tutte e dietro, nella finestra)
        val sotto = onNodeWithText("RECENT").fetchSemanticsNode().boundsInRoot.bottom
        val nodi = onAllNodesWithText("Archivio").fetchSemanticsNodes()
        val i = nodi.indices.filter { nodi[it].boundsInRoot.top >= sotto }.minBy { nodi[it].boundsInRoot.top }
        onAllNodesWithText("Archivio")[i].performMouseInput { click() }
        waitUntil(timeoutMillis = 5000) { File(m, "Archivio/due.txt").isFile }
        assertTrue(!File(m, "due.txt").exists())
        waitForIdle(); Thread.sleep(400); waitForIdle()
    }
}
