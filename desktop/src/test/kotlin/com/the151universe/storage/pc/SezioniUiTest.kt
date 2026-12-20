package com.the151universe.storage.pc

import androidx.compose.ui.test.*
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Settings › Sections sul PC (parità col telefono): una sezione spenta sparisce dalle linguette subito, riaccesa
 * torna; il posto aperto nascosto lascia il posto al primo acceso; l'ultimo acceso non si spegne; la scelta sta su disco.
 * Gesti veri del mouse; casa finta (user.home nella casa delle prove: Media e Docs non leggono i file veri).
 */
@OptIn(ExperimentalTestApi::class)
class SezioniUiTest {
    private fun ComposeUiTest.tocca(t: String) { onNodeWithText(t).performMouseInput { click() }; waitForIdle() }
    /** Le linguette in alto (cliccabili): il nome del posto aperto c'è anche nelle briciole, spente. */
    private fun ComposeUiTest.linguetta(t: String) = onAllNodesWithText(t).filter(isEnabled()).fetchSemanticsNodes().size == 1

    @Test fun spentaSparisceRiaccesaTorna() = runComposeUiTest {
        val casa = File(System.getenv("XDG_DATA_HOME"), "sez-" + System.nanoTime()).apply { mkdirs() }
        System.setProperty("user.home", casa.path)
        Casa.scollega(); File(Casa.config, "sezioni.json").delete(); Sezioni.rileggi()
        setContent { Vestito(1f) { App() } }
        waitForIdle()
        for (t in listOf("MEDIA", "DOCS", "THIS PC", "CLOUD")) assertTrue(linguetta(t), t)
        assertTrue(!linguetta("SORT"), "SORT")   // il Sorter non c'è più

        tocca("SETTINGS")
        onNodeWithText("SECTIONS").assertExists()
        tocca("Media")
        assertTrue(!linguetta("MEDIA"), "MEDIA")                     // subito, senza riavvio
        Sezioni.rileggi(); assertEquals(setOf(Posto.Media), Sezioni.nascosti, "salvata su disco")
        tocca("Media")
        assertTrue(linguetta("MEDIA"), "MEDIA")

        // il posto aperto (Cloud, non collegato) nascosto: si va al primo acceso
        onNodeWithText("Connect your cloud").assertExists()
        tocca("Cloud")
        assertTrue(!linguetta("CLOUD"), "CLOUD")
        onNodeWithText("Connect your cloud").assertDoesNotExist()

        // l'ultimo acceso resta acceso
        tocca("Docs"); tocca("This PC"); tocca("Media")
        assertEquals(setOf(Posto.Docs, Posto.Pc, Posto.Cloud), Sezioni.nascosti)
        assertTrue(linguetta("MEDIA"), "MEDIA")

        for (t in listOf("Docs", "This PC", "Cloud")) tocca(t)
        tocca("OK")
        for (t in listOf("MEDIA", "DOCS", "THIS PC", "CLOUD")) assertTrue(linguetta(t), t)
        assertTrue(Sezioni.nascosti.isEmpty())
        waitForIdle(); Thread.sleep(400); waitForIdle()
    }
}
