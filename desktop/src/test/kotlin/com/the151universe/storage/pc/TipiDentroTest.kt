package com.the151universe.storage.pc

import androidx.compose.ui.test.*
import com.the151universe.storage.Tipi
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * «Ogni tipo di file si apre e si vede DENTRO l'app» (stress test #f89k, 01/12). Prima di questa cura sul PC
 * AVIF, MTS/M2TS, WMV, MPG, SVG, TIFF, archivi, APK, EPUB, email, vCard e iCal finivano in «can't be shown here».
 * I campioni sono quelli veri del repo (tools/samples); niente dati dell'utente.
 */
@OptIn(ExperimentalTestApi::class)
class TipiDentroTest {
    private val campioni = File(System.getProperty("user.dir"), "../tools/samples").canonicalFile
    private fun c(n: String) = File(campioni, n).also { assertTrue(it.isFile, "manca il campione $n") }

    @Test fun fotoEVideoVannoAlVisore() {
        for (n in listOf("a.avif", "a.heic", "a.dng", "a.cr2", "a.mts", "a.m2ts", "a.mkv", "a.wmv", "a.flv", "a.mpg", "a.vob", "a.ogv", "a.avi", "a.3gp", "a.webm"))
            assertTrue(Tipi.isMedia(n), "$n deve aprirsi nel visore")
    }

    @Test fun nessunCampioneFiniscePiuNelMessaggio() {
        val tutti = (campioni.listFiles().orEmpty().toList() + File(campioni, "v5").listFiles().orEmpty().toList()).filter { it.isFile }
        assertTrue(tutti.size > 40, "campioni trovati: ${tutti.size}")
        // restano fuori solo i binari che non sono un documento da leggere (font, torrent, firme digitali): il telefono li
        // mostra coi suoi moduli di doc.html, sul PC «Open with…» (scritto nella TABELLA come cosa che resta)
        val fuori = tutti.filter { !Tipi.isMedia(it.name) && Pagine.modo(it.name) == Pagine.Modo.NIENTE && !Pagine.sembraTesto(it) }.map { it.name }.toSet()
        assertEquals(setOf("carattere.ttf", "raccolta.torrent", "contratto.pdf.p7m", "IT01234567890_00001.xml.p7m"), fuori,
            "questi campioni finiscono ancora in «can't be shown here»")
        for (n in listOf("x.zip", "x.7z", "x.rar", "x.tar", "x.gz", "x.apk")) assertEquals(Pagine.Modo.ELENCO, Pagine.modo(n), n)
        for (n in listOf("x.svg", "x.tif", "x.tiff", "x.psd", "x.eps", "x.ai")) assertEquals(Pagine.Modo.IMMAGINE, Pagine.modo(n), n)
        for (n in listOf("x.vcf", "x.ics")) assertEquals(Pagine.Modo.TESTO, Pagine.modo(n), n)
        // 01/12: l'email impaginata e la pagina HTML disegnata (TipiApertiTest)
        assertEquals(Pagine.Modo.POSTA, Pagine.modo("x.eml")); assertEquals(Pagine.Modo.PAGINA, Pagine.modo("x.html"))
        assertEquals(Pagine.Modo.LIBRO, Pagine.modo("x.epub"))
    }

    @Test fun archiviLibroImmagini() {
        val z = Pagine.elenco(c("archivio.zip"))
        assertTrue(z.startsWith("5 items"), z); assertTrue("documenti/documento.docx" in z, z)
        assertTrue("cartella/script.py" in Pagine.elenco(c("v5/archivio.7z")))
        assertTrue("pag1.jpg" in Pagine.elenco(c("v5/fumetto.cbr")), "RAR")
        assertTrue(Pagine.elenco(c("v5/archivio.tar.gz")).lines().size > 2)
        val l = Pagine.libro(c("libro.epub"))
        assertTrue(l.startsWith("Libro di prova"), l.take(200)); assertTrue("Capitolo 1" in l && "Vai al capitolo 2" in l, l.take(400))
        assertTrue("document.body" !in l, "lo script del capitolo non è testo del libro")
        for (n in listOf("v5/disegno.svg", "v5/fax-multipagina.tif", "v5/scansione-lzw.tif", "v5/grafica.psd", "v5/logo-anteprima.eps", "v5/illustrazione.ai"))
            assertNotNull(Pagine.immagine(c(n)), n)
        assertTrue(Pagine.sembraTesto(c("contatto.vcf"))); assertTrue(!Pagine.sembraTesto(c("immagine.png")))
    }

    /** Doppio clic vero nel pannello: l'archivio mostra le sue voci, l'EPUB il suo testo, l'SVG la sua figura. */
    @Test fun dentroLaFinestra() = runComposeUiTest {
        val m = File(System.getenv("XDG_DATA_HOME"), "tipi-" + System.nanoTime()); m.mkdirs()
        for (n in listOf("archivio.zip", "libro.epub", "v5/disegno.svg", "contatto.vcf")) c(n).copyTo(File(m, n.substringAfter('/')))
        setContent { Vestito(1f) { val d = DiscoPc(m); Pannello(d, "HOME", d, "") } }
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText("archivio.zip").fetchSemanticsNodes().isNotEmpty() }
        fun apri(n: String) { onNodeWithText(n).performMouseInput { doubleClick() }; waitForIdle() }
        fun chiudi() { onAllNodesWithContentDescription("Close (Esc)").onLast().performMouseInput { click() }; waitForIdle() }
        fun vede(t: String) = waitUntil(timeoutMillis = 20000) { onAllNodesWithText(t, substring = true).fetchSemanticsNodes().isNotEmpty() }

        apri("archivio.zip"); vede("documenti/documento.docx"); chiudi()
        apri("libro.epub"); vede("Capitolo 1"); chiudi()
        apri("contatto.vcf"); vede("BEGIN:VCARD"); chiudi()
        apri("disegno.svg"); waitUntil(timeoutMillis = 20000) { onAllNodesWithContentDescription("disegno.svg").fetchSemanticsNodes().isNotEmpty() }
        onAllNodesWithText("can't be shown here", substring = true).assertCountEquals(0)
        chiudi()
        waitForIdle(); Thread.sleep(300); waitForIdle()
    }
}
