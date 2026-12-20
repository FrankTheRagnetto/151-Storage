package com.the151universe.storage.pc

import androidx.compose.ui.test.*
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * «Upload to the cloud» da This PC con la scheda Cloud MAI aperta (01/12): prima diceva «Open the Cloud tab once
 * first»; adesso il collegamento si accende da solo (come lo accende il Cloud) e il file sale. Cloud finto nella casa
 * delle prove, mai il cloud. Senza cloud collegato: il messaggio chiaro.
 */
@OptIn(ExperimentalTestApi::class)
class CaricaSenzaCloudUiTest {
    private fun casa(nome: String) = File(System.getenv("XDG_DATA_HOME"), "$nome-" + System.nanoTime()).apply { mkdirs() }

    private fun ComposeUiTest.caricaUno(pc: File) {
        File(pc, "uno.txt").writeText("uno")
        setContent { Vestito(1f) { val d = DiscoPc(pc); Pannello(d, "HOME", d, "") } }
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText("uno.txt").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("uno.txt").performMouseInput { rightClick() }; waitForIdle()
        onNodeWithText("Upload to the cloud").performMouseInput { click() }; waitForIdle()
    }

    @Test fun cloudMaiApertoSiAccendeEIlFileSale() = runComposeUiTest {
        Nube.drive = null
        val pc = casa("su-pc"); val nube = casa("su-nube")
        var aperture = 0
        Nube.apri = { aperture++; NubeFinta(nube) }
        caricaUno(pc)
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText("Upload «uno.txt»").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("UPLOAD").performMouseInput { click() }; waitForIdle()
        waitUntil(timeoutMillis = 10_000) { nube.walkTopDown().any { it.isFile && it.name == "uno.txt" } }
        assertEquals(1, aperture, "acceso una volta sola")
        waitForIdle(); Thread.sleep(400); waitForIdle()
    }

    @Test fun senzaCloudIlMessaggio() = runComposeUiTest {
        Nube.drive = null
        Nube.apri = { null }
        caricaUno(casa("su-niente"))
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText("No cloud connected", substring = true).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Upload «uno.txt»").assertDoesNotExist()
        assertNull(Nube.drive)
        waitForIdle(); Thread.sleep(400); waitForIdle()
    }
}
