package com.the151universe.storage.pc

import androidx.compose.ui.graphics.ImageBitmap
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Gli strumenti del visore PDF sul PC senza schermo: password, ricerca con i riquadri, rotazione. */
class SfogliaTest {
    private val m = File(System.getenv("XDG_DATA_HOME"), "sfoglia-" + System.nanoTime()).apply { mkdirs() }

    @Test fun passwordGiustaApreSbagliataNo() {
        val f = File(m, "chiuso.pdf"); PdfFinti.scrivi(f, listOf("Secret plan"), password = "segreto")
        assertEquals(Sfoglia.Esito.SERVE_PASSWORD, Sfoglia.prova(f))
        assertEquals(0, Pagine.quante(f))
        assertNull(Sfoglia.apri(f, "sbagliata"))
        val c = assertNotNull(Sfoglia.apri(f, "segreto"))
        assertEquals(1, Pagine.quante(f, c))
        assertNotNull(Pagine.pagina(f, 1, c))
        // la pagina aperta non resta in chiaro nella cache
        assertTrue(File(Pagine.cache, Pagine.chiave(f)).listFiles().orEmpty().none { it.name.endsWith(".png") })
        assertEquals(listOf(1), Sfoglia.cerca(Sfoglia.fogli(f, c), "secret").map { it.pagina })
        // un PDF senza password si apre e basta
        val a = File(m, "aperto.pdf"); PdfFinti.scrivi(a, listOf("Hello"))
        assertEquals(Sfoglia.Esito.APERTO, Sfoglia.prova(a))
    }

    @Test fun cercaSenzaMaiuscoleNeAccentiAncheACavallo() {
        val f = File(m, "tre.pdf"); PdfFinti.scrivi(f, listOf("Alpha banana", "Città nuova", "banana split\nmore banana"))
        val fogli = Sfoglia.fogli(f)
        assertEquals(3, fogli.size)
        assertEquals(listOf(1, 3, 3), Sfoglia.cerca(fogli, "BANANA").map { it.pagina })
        assertEquals(listOf(2), Sfoglia.cerca(fogli, "citta").map { it.pagina })
        // a cavallo di due parole: due riquadri
        val due = Sfoglia.cerca(fogli, "alpha  ban")
        assertEquals(1, due.size); assertEquals(2, due[0].riquadri.size)
        // il riquadro segue la parte di parola: «ban» è meno largo di «banana»
        val tutta = Sfoglia.cerca(fogli, "banana")[0].riquadri[0]
        val pezzo = due[0].riquadri[1]
        assertTrue(pezzo.x1 - pezzo.x0 < tutta.x1 - tutta.x0)
        assertTrue(Sfoglia.cerca(fogli, "kiwi").isEmpty())
        assertEquals(listOf(0, 8), Sfoglia.occorrenze("Uno due UNÒ", "uno"))
    }

    @Test fun ruotaGiraPaginaERiquadri() {
        val img = ImageBitmap(30, 40)
        assertEquals(40 to 30, Sfoglia.ruota(img, 90).let { it.width to it.height })
        assertEquals(30 to 40, Sfoglia.ruota(img, 180).let { it.width to it.height })
        val r = Sfoglia.Riquadro(10f, 20f, 30f, 25f)
        // pagina 300×400 girata di 90° in senso orario: diventa 400×300, l'alto-sinistra va in alto a destra
        assertEquals(Sfoglia.Riquadro(375f, 10f, 380f, 30f), Sfoglia.gira(r, 300f, 400f, 90))
        assertEquals(Sfoglia.Riquadro(270f, 375f, 290f, 380f), Sfoglia.gira(r, 300f, 400f, 180))
        assertEquals(Sfoglia.Riquadro(20f, 270f, 25f, 290f), Sfoglia.gira(r, 300f, 400f, 270))
        assertEquals(r, Sfoglia.gira(r, 300f, 400f, 0))
    }
}
