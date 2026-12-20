package com.the151universe.storage.pc

import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.*
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Il visore documenti del PC fa quello che fa il telefono (parità 01/12): cerca e salta alle occorrenze, vai a
 * pagina, pagine scure, ruota, PDF con password (giusta apre, sbagliata no). Clic e tasti veri sul pannello vero.
 */
@OptIn(ExperimentalTestApi::class)
class DocumentoStrumentiUiTest {
    private fun ComposeUiTest.apri(m: File, nome: String) {
        setContent { Vestito(1f) { val d = DiscoPc(m); Pannello(d, "HOME", d, "") } }
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText(nome).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText(nome).performMouseInput { doubleClick() }; waitForIdle()
    }
    /** Il campo che sta scrivendo (il pannello ha già il suo campo di ricerca, non a fuoco). */
    private fun ComposeUiTest.campo(): SemanticsNodeInteraction {
        aspetta(5000) { onAllNodesWithTag("campo-documento").fetchSemanticsNodes().size == 1 }
        val n = onNodeWithTag("campo-documento")
        // un clic vero lo mette a fuoco se il fuoco automatico non è arrivato (finestra di prova senza fuoco)
        if (!n.fetchSemanticsNode().config.getOrElse(androidx.compose.ui.semantics.SemanticsProperties.Focused) { false }) { n.performMouseInput { click() }; waitForIdle() }
        return n
    }
    private fun ComposeUiTest.c(t: String, sub: Boolean = false) = onAllNodesWithText(t, substring = sub).fetchSemanticsNodes().isNotEmpty()
    private fun ComposeUiTest.d(t: String) = onAllNodesWithContentDescription(t).fetchSemanticsNodes().isNotEmpty()
    /** Aspetta [cond]; se non arriva stampa cosa c'è sullo schermo (per capire la prova rossa). */
    private fun ComposeUiTest.aspetta(ms: Long = 20000, cond: () -> Boolean) = try { waitUntil(timeoutMillis = ms, condition = cond) }
        catch (x: Throwable) { System.err.println(onAllNodes(isRoot()).printToString()); throw x }
    /** La luce media al centro di una pagina (0 nero, 255 bianco). */
    private fun ComposeUiTest.luceCentro(desc: String): Int {
        val px = onNodeWithContentDescription(desc).captureToImage().toPixelMap()
        val c = px[px.width / 2, px.height / 2]
        return ((c.red + c.green + c.blue) / 3 * 255).toInt()
    }

    @Test fun cercaVaiScuroRuota() = runComposeUiTest {
        val m = File(System.getenv("XDG_DATA_HOME"), "strumenti-" + System.nanoTime()); m.mkdirs()
        PdfFinti.scrivi(File(m, "quattro.pdf"), listOf("Alpha banana", "Beta", "Gamma banana split", "Delta"))
        apri(m, "quattro.pdf")
        aspetta { c("4 pages", true) && d("page 1") }
        assertTrue(!d("page 3"), "la pagina 3 non è ancora sullo schermo")

        // 1 cerca: senza maiuscole, conta, evidenzia, salta
        onNodeWithText("FIND").performMouseInput { click() }; waitForIdle()
        campo().performTextInput("Bananax")
        aspetta { c("No matches") }
        // Backspace scrive nel campo, non chiude il documento (il pannello usa Backspace per chiudere)
        campo().performKeyInput { pressKey(Key.Backspace) }
        aspetta { c("1 of 2") }
        assertTrue(c("4 pages", true), "il documento è ancora aperto")
        aspetta { d("1 match on page 1") }
        onNodeWithContentDescription("Next match").performMouseInput { click() }
        aspetta { c("2 of 2") && d("page 3") && d("1 match on page 3") }
        // Esc chiude la striscia, la ricerca resta accesa nell'intestazione
        campo().performKeyInput { pressKey(Key.Escape) }
        aspetta(5000) { onAllNodesWithTag("campo-documento").fetchSemanticsNodes().isEmpty() }
        assertTrue(c("2 of 2") && c("4 pages", true))
        onNodeWithContentDescription("Next match").performMouseInput { click() }
        aspetta { c("1 of 2") && d("page 1") }
        onNodeWithContentDescription("Close search").performMouseInput { click() }
        aspetta(5000) { !d("1 match on page 1") }

        // 2 vai a pagina
        onNodeWithText("GO TO").performMouseInput { click() }; waitForIdle()
        campo().performTextInput("4")
        onNodeWithText("GO").performMouseInput { click() }
        aspetta { d("page 4") && !d("page 1") }

        // 3 pagine scure: il foglio bianco diventa scuro, e torna
        aspetta { luceCentro("page 4") > 200 }
        onNodeWithText("DARK PAGES").performMouseInput { click() }
        aspetta(5000) { luceCentro("page 4") < 60 }
        onNodeWithText("LIGHT PAGES").performMouseInput { click() }
        aspetta(5000) { luceCentro("page 4") > 200 }

        // 4 ruota: la pagina in piedi si mette di traverso
        val prima = onNodeWithContentDescription("page 4").fetchSemanticsNode().size
        assertTrue(prima.height > prima.width, "in piedi prima: $prima")
        onNodeWithText("ROTATE").performMouseInput { click() }
        aspetta(5000) { d("page 4") && onNodeWithContentDescription("page 4").fetchSemanticsNode().size.let { it.width > it.height } }
        onNodeWithContentDescription("Close (Esc)").performMouseInput { click() }; waitForIdle(); Thread.sleep(300); waitForIdle()
    }

    @Test fun passwordGiustaApreSbagliataNo() = runComposeUiTest {
        val m = File(System.getenv("XDG_DATA_HOME"), "chiuso-" + System.nanoTime()); m.mkdirs()
        PdfFinti.scrivi(File(m, "chiuso.pdf"), listOf("Secret plan"), password = "segreto")
        apri(m, "chiuso.pdf")
        aspetta { c("Protected PDF") }
        campo().performTextInput("sbagliata")
        onNodeWithText("OK").performMouseInput { click() }
        aspetta { c("Wrong password, try again.") }
        assertTrue(!d("page 1"))
        campo().performTextInput("segreto")
        onNodeWithText("OK").performMouseInput { click() }
        aspetta { c("1 page", true) && d("page 1") && !c("Protected PDF") }
        // anche la ricerca legge il PDF aperto con la password
        onNodeWithText("FIND").performMouseInput { click() }; waitForIdle()
        campo().performTextInput("secret")
        aspetta { c("1 of 1") }
        campo().performKeyInput { pressKey(Key.Escape) }; waitForIdle()
        onNodeWithContentDescription("Close (Esc)").performMouseInput { click() }; waitForIdle(); Thread.sleep(300); waitForIdle()
    }

    @Test fun cercaNelTesto() = runComposeUiTest {
        val m = File(System.getenv("XDG_DATA_HOME"), "testo-" + System.nanoTime()); m.mkdirs()
        File(m, "note.txt").writeText("uno due\nUno tre\nquattro uno")
        apri(m, "note.txt")
        aspetta(5000) { c("quattro", true) }
        onNodeWithText("FIND").performMouseInput { click() }; waitForIdle()
        campo().performTextInput("uno")
        aspetta(5000) { c("1 of 3") }
        campo().performKeyInput { pressKey(Key.Enter) }
        aspetta(5000) { c("2 of 3") }
        campo().performKeyInput { pressKey(Key.Escape) }; waitForIdle()
        onNodeWithContentDescription("Close (Esc)").performMouseInput { click() }; waitForIdle(); Thread.sleep(300); waitForIdle()
    }
}
