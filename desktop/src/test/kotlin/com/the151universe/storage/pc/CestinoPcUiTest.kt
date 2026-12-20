package com.the151universe.storage.pc

import androidx.compose.ui.test.*
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * «This PC» ha il posto TRASH come il telefono (buco del 01/12: un file cancellato tornava solo con l'Undo di 8 s).
 * Il cestino è quello FINTO della casa delle prove (XDG_DATA_HOME), riempito con il `gio trash` vero. Una prova a schermo per classe.
 */
@OptIn(ExperimentalTestApi::class)
class CestinoPcUiTest {
    @Test fun unFileButtatoSiVedeETornaConRestore() = runComposeUiTest {
        val m = File(System.getenv("XDG_DATA_HOME"), "cp-" + System.nanoTime()).apply { mkdirs() }
        val f = File(m, "buttato-${System.nanoTime()}.txt").apply { writeText("ciao") }
        File(m, "resta.txt").writeText("r")
        val d = DiscoPc(m)
        assertEquals(emptyList(), d.cestina(listOf(d.info(f.path)!!)))
        setContent { Vestito(1f) { Pannello(d, "HOME", d, "") } }
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText("resta.txt").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText(f.name).assertDoesNotExist()
        onNodeWithText("TRASH").performMouseInput { click() }
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText(f.name).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("from " + m.path).assertExists()                 // da dove
        onNodeWithText("DELETED").assertExists()                         // e la colonna del quando
        onNodeWithText("EMPTY TRASH").assertExists()
        onNodeWithText(f.name).performMouseInput { click() }; mainClock.advanceTimeBy(600); waitForIdle()
        onNodeWithText("RESTORE").performMouseInput { click() }
        waitUntil(timeoutMillis = 5000) { f.exists() }
        assertEquals("ciao", f.readText())
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText(f.name).fetchSemanticsNodes().isEmpty() }
        waitForIdle(); Thread.sleep(400); waitForIdle()
    }
}
