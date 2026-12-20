package com.the151universe.storage.pc

import androidx.compose.ui.test.*
import java.io.File
import kotlin.test.Test

/**
 * Selezione come sul telefono («if I hold the click button on a picture I should select»): il mouse
 * tenuto premuto su una voce la sceglie e accende la selezione multipla; poi ogni clic aggiunge o toglie. Gesti veri del
 * mouse sulla finestra disegnata in memoria, file anonimi fatti al momento nella casa delle prove.
 */
@OptIn(ExperimentalTestApi::class)
class SelezioneUiTest {
    private fun casa(): File {
        val m = File(System.getenv("XDG_DATA_HOME"), "sel-" + System.nanoTime()); m.mkdirs()
        listOf("uno.txt", "due.txt", "tre.txt").forEach { File(m, it).writeText(it) }
        return m
    }

    private fun ComposeUiTest.tieni(nome: String) = onNodeWithText(nome).performMouseInput { moveTo(center); press(); advanceEventTime(1500); release() }
    private fun ComposeUiTest.clicca(nome: String) { onNodeWithText(nome).performMouseInput { moveTo(center); click() }; mainClock.advanceTimeBy(600) }

    @Test fun tenerePremutoPoiClicAggiungono() = runComposeUiTest {
        val m = casa()
        setContent { Vestito(1f) { val d = DiscoPc(m); Pannello(d, "HOME", d, "") } }
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText("uno.txt").fetchSemanticsNodes().isNotEmpty() }
        tieni("uno.txt"); waitForIdle()
        onNodeWithText("1 selected", substring = true).assertExists()
        clicca("due.txt"); waitForIdle()
        onNodeWithText("2 selected", substring = true).assertExists()
        clicca("tre.txt"); waitForIdle()
        onNodeWithText("3 selected", substring = true).assertExists()
        clicca("uno.txt"); waitForIdle()                       // un clic su una scelta la toglie
        onNodeWithText("2 selected", substring = true).assertExists()
        clicca("due.txt"); clicca("tre.txt"); waitForIdle()     // niente più scelto: la selezione multipla si spegne
        clicca("uno.txt"); clicca("due.txt"); waitForIdle()     // e il clic torna quello del computer: solo questa
        onNodeWithText("1 selected", substring = true).assertExists()
    }

    @Test fun barraComeIlTelefono() = runComposeUiTest {
        val m = casa()
        setContent { Vestito(1f) { val d = DiscoPc(m); Pannello(d, "HOME", d, "") } }
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText("uno.txt").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("SELECT ALL").assertDoesNotExist()                 // niente scelto: niente barra
        tieni("uno.txt"); waitForIdle()
        onNodeWithText("1 SELECTED").assertExists()
        onNodeWithText("SELECT ALL").performMouseInput { click() }; waitForIdle()
        onNodeWithText("3 SELECTED").assertExists()
        onNodeWithText("UPLOAD").assertExists()                            // dal PC al cloud, come «Upload» del telefono
        // DELETE c'è e (lo provano CestinoUiTest e CatenaPersisteUiTest) butta subito, senza domanda
        onNodeWithText("DELETE").assertExists()
        onNodeWithText("MORE").performMouseInput { click() }; waitForIdle()
        onNodeWithText("Move 3 items to…").assertExists()
    }

    @Test fun clicNelVuotoTogliePoiNiente() = runComposeUiTest {
        val m = casa()
        setContent { Vestito(1f) { val d = DiscoPc(m); Pannello(d, "HOME", d, "") } }
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText("uno.txt").fetchSemanticsNodes().isNotEmpty() }
        clicca("uno.txt"); waitForIdle()
        onNodeWithText("1 SELECTED").assertExists()
        // sotto l'ultima riga (A–Z: due, tre, uno), nel vuoto della griglia
        onNodeWithText("uno.txt").performMouseInput { click(center.copy(y = center.y + 120f)) }; mainClock.advanceTimeBy(600); waitForIdle()
        onNodeWithText("SELECTED", substring = true).assertDoesNotExist()
    }
}
