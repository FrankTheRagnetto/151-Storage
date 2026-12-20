package com.the151universe.storage.pc

import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.*
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * il Move unico sul PC. Nel dialogo della cartella si cerca (risultati mentre si scrive, anche
 * cartelle in fondo), tenendo premute due cartelle il file va in tutte e due: una copia nella prima, l'originale nella
 * seconda. E «Move to Club» non c'è più. Gesti veri, file anonimi nella casa delle prove; una prova a schermo per classe.
 */
@OptIn(ExperimentalTestApi::class)
class SpostaInPiuUiTest {
    @Test fun cercaETieniPremutoDueCartelle() = runComposeUiTest {
        val m = File(System.getenv("XDG_DATA_HOME"), "mv-" + System.nanoTime())
        listOf("sub/Arrivo-Uno", "sub/Arrivo-Due", "sub/altro/Arrivo-Tre").forEach { File(m, it).mkdirs() }
        File(m, "prova.txt").writeText("ciao")
        setContent { Vestito(1f) { val d = DiscoPc(m); Pannello(d, "HOME", d, "") } }
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText("prova.txt").fetchSemanticsNodes().isNotEmpty() }

        onNodeWithText("prova.txt").performMouseInput { rightClick() }; waitForIdle()
        onAllNodesWithText("Club", substring = true).assertCountEquals(0)
        onAllNodesWithText("school years", substring = true).assertCountEquals(0)
        onNodeWithText("Move to…").performMouseInput { click() }; waitForIdle()

        // la ricerca: risultati mentre si scrive, anche due cartelle più in fondo
        onAllNodes(hasSetTextAction()).filterToOne(hasAnyDescendant(hasText("Search folders")) or hasText("Search folders")).performTextInput("arrivo")
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText("Arrivo-Tre").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Arrivo-Uno").assertExists(); onNodeWithText("Arrivo-Due").assertExists()

        // tenere premuto sceglie, non entra
        onNodeWithText("Arrivo-Uno").performMouseInput { longClick() }; waitForIdle()
        onNodeWithText("Arrivo-Due").performMouseInput { longClick() }; waitForIdle()
        onNodeWithText("Chosen: Arrivo-Uno, Arrivo-Due", substring = true).assertExists()
        javax.imageio.ImageIO.write(onAllNodes(isRoot()).onLast().captureToImage().toAwtImage(), "png", File(System.getProperty("user.dir"), "build/sposta-in-piu.png")) // il dialogo è una seconda radice
        onNodeWithText("MOVE TO 2 FOLDERS").performMouseInput { click() }

        waitUntil(timeoutMillis = 5000) { File(m, "sub/Arrivo-Due/prova.txt").isFile }
        assertEquals("ciao", File(m, "sub/Arrivo-Uno/prova.txt").readText(), "una copia nella prima")
        assertEquals("ciao", File(m, "sub/Arrivo-Due/prova.txt").readText(), "l'originale nella seconda")
        assertFalse(File(m, "prova.txt").exists(), "spostato, non copiato")
        assertTrue(File(m, "sub/altro/Arrivo-Tre").list()!!.isEmpty())
        waitForIdle(); Thread.sleep(400); waitForIdle()
    }
}
