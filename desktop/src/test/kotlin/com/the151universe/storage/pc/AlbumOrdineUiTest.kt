package com.the151universe.storage.pc

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.*
import com.the151universe.storage.CloudEntry
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Album riordinabili sul PC come le linguette del telefono (TabDrag.kt; «B»): un album della colonna di Media
 * trascinato col mouse va in un posto nuovo, l'ordine resta (anche riaperta la colonna), un clic senza muovere apre
 * l'album come prima, il clic destro «Hide» c'è ancora. Album finti in memoria: nessun file dell'utente.
 */
@OptIn(ExperimentalTestApi::class)
class AlbumOrdineUiTest {
    private fun f(p: String) = CloudEntry(p, p.substringAfterLast('/'), false, 10, 0, null, p) to 0L
    // Viaggi 3, Sprite 2, Mare 1: senza un ordine salvato, i più pieni prima
    private val tutto = listOf(f("/c/Viaggi/a.jpg"), f("/c/Viaggi/b.jpg"), f("/c/Viaggi/c.jpg"), f("/c/Sprite/s.png"), f("/c/Sprite/t.png"), f("/c/Mare/m.jpg"))

    private fun ComposeUiTest.su(nome: String) = onNodeWithText(nome).fetchSemanticsNode().boundsInRoot.top

    @Test fun trascinaUnAlbumInCima() = runComposeUiTest {
        Sorgenti.salvaOrdine("media", emptyList())
        var scelto by mutableStateOf("")
        var aperta by mutableStateOf(true)
        setContent { Vestito(1f) { if (aperta) LatoRaccolta(Raccolta("media"), tutto, scelto, { scelto = it }, {}) } }
        waitForIdle()
        assertTrue(su("Viaggi") < su("Sprite") && su("Sprite") < su("Mare"), "all'inizio i più pieni prima")

        // un clic senza muovere apre l'album, come prima
        onNodeWithText("Mare").performMouseInput { click() }; mainClock.advanceTimeBy(600); waitForIdle()
        assertEquals("/c/Mare", scelto)
        assertEquals(emptyList(), Sorgenti.ordine("media"), "un clic non è uno spostamento")

        // premi su Mare e trascina fin sopra Viaggi, a piccoli passi come una mano vera
        val da = onNodeWithText("Mare").fetchSemanticsNode().boundsInRoot
        val a = onNodeWithText("Viaggi").fetchSemanticsNode().boundsInRoot
        onRoot().performMouseInput {
            moveTo(da.center); press()
            for (k in 1..12) { moveTo(Offset(da.center.x, da.center.y + (a.top + 2f - da.center.y) * k / 12f)); advanceEventTime(30) }
            release()
        }
        mainClock.advanceTimeBy(600); waitForIdle()
        assertEquals(listOf("/c/Mare", "/c/Viaggi", "/c/Sprite"), Sorgenti.ordine("media"))
        assertTrue(su("Mare") < su("Viaggi") && su("Viaggi") < su("Sprite"), "a schermo nel nuovo ordine")
        javax.imageio.ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", java.io.File(System.getProperty("user.dir"), "build/album-ordine.png"))
        assertEquals("/c/Mare", scelto, "trascinare non cambia l'album aperto")

        // richiusa e riaperta: l'ordine è quello trascinato (salvato su questo PC)
        aperta = false; waitForIdle(); aperta = true; waitForIdle()
        assertTrue(su("Mare") < su("Viaggi") && su("Viaggi") < su("Sprite"), "l'ordine resta")

        // nascondere col clic destro c'è ancora
        onNodeWithText("Sprite").performMouseInput { rightClick() }; waitForIdle()
        onNodeWithText("Hide from Media").assertExists()
    }

    @Test fun ordineSalvatoTieneINascostiEINuovi() {
        Sorgenti.salvaOrdine("docs", listOf("PDF", "Word", "Sheet"))
        // a schermo solo PDF e Word (Sheet nascosto): l'utente mette Word prima; Sheet resta dopo, non si perde
        Sorgenti.salvaOrdine("docs", listOf("Word", "PDF"))
        assertEquals(listOf("Word", "PDF", "Sheet"), Sorgenti.ordine("docs"))
        // un album mai spostato (nuovo) va dopo quelli in ordine, nell'ordine di sempre
        assertEquals(listOf("Sheet", "PDF", "Nuovo", "Altro"), Sorgenti.inOrdine(listOf("Nuovo", "PDF", "Altro", "Sheet"), listOf("Sheet", "PDF")) { it })
        assertEquals(emptyList(), Sorgenti.ordine("media").filter { it == "Word" }, "Media e Docs hanno ordini separati")
    }
}
