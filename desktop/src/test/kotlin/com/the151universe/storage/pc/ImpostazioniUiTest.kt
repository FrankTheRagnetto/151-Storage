package com.the151universe.storage.pc

import androidx.compose.ui.test.*
import java.io.File
import kotlin.test.Test
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Le impostazioni del telefono sul PC: account del cloud, «Disconnect» con conferma (il PC dimentica solo il collegamento). */
@OptIn(ExperimentalTestApi::class)
class ImpostazioniUiTest {
    @Test fun infoListaSenzaLista() {
        val c = Collegamento("cloud.finto.invalid", 23, "prova", File(System.getenv("XDG_DATA_HOME"), "nessuna-chiave").path, "/dev/null", label = "Finto")
        val t0 = System.currentTimeMillis(); val t = InfoLista.testo(c)
        println("INFO in ${System.currentTimeMillis() - t0} ms: $t")
        assertTrue(t.contains("hasn't made its list"), t)
    }

    @Test fun accountEScollega() = runComposeUiTest {
        val c = Collegamento("cloud.finto.invalid", 23, "prova", File(System.getenv("XDG_DATA_HOME"), "nessuna-chiave").path, "/dev/null", label = "Finto")
        Casa.salvaCloud(c)
        var scollegato = false
        setContent { Vestito(1f) { Impostazioni(Casa.cloud(), {}, scollega = { Casa.scollega(); scollegato = true }, cambia = {}) } }
        waitForIdle()
        onNodeWithText("Finto · prova@cloud.finto.invalid").assertExists()
        onNodeWithText("hasn't made its list", substring = true).assertExists()
        onNodeWithText("DISCONNECT").performMouseInput { click() }; waitForIdle()
        assertTrue(!scollegato, "il primo clic chiede soltanto")
        onNodeWithText("Only this PC forgets the cloud", substring = true).assertExists()
        onNodeWithText("SURE? DISCONNECT").performMouseInput { click() }; waitForIdle()
        assertTrue(scollegato); assertNull(Casa.cloud())
        waitForIdle(); Thread.sleep(300); waitForIdle()
    }
}
