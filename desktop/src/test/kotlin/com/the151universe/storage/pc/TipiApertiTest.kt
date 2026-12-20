package com.the151universe.storage.pc

import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.*
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Tre tipi che il telefono apre per bene e il PC no («It should open it natively inside this app»):
 * la pagina HTML disegnata (prima il sorgente), l'email impaginata coi suoi allegati (prima il testo grezzo), una voce
 * di un archivio aperta col visore dell'app (prima solo l'elenco). Gesti veri nel pannello; i campioni sono quelli del
 * repo (tools/samples), niente dati dell'utente.
 */
@OptIn(ExperimentalTestApi::class)
class TipiApertiTest {
    private val campioni = File(System.getProperty("user.dir"), "../tools/samples").canonicalFile
    private fun c(n: String) = File(campioni, n).also { assertTrue(it.isFile, "manca il campione $n") }
    private fun cartella(vararg n: String): File {
        val m = File(System.getenv("XDG_DATA_HOME"), "aperti-" + System.nanoTime()); m.mkdirs()
        for (x in n) c(x).copyTo(File(m, x.substringAfter('/')))
        return m
    }
    private fun foto(t: ComposeUiTest, nome: String) =
        ImageIO.write(t.onRoot().captureToImage().toAwtImage(), "png", File(System.getProperty("user.dir"), "build/$nome.png"))

    private fun ComposeUiTest.apri(n: String) { onNodeWithText(n).performMouseInput { doubleClick() }; waitForIdle() }
    private fun ComposeUiTest.vede(t: String, ms: Long = 20000) = waitUntil(timeoutMillis = ms) { onAllNodesWithText(t, substring = true).fetchSemanticsNodes().isNotEmpty() }
    private fun ComposeUiTest.vedeFigura(d: String, ms: Long = 20000) = waitUntil(timeoutMillis = ms) { onAllNodesWithContentDescription(d).fetchSemanticsNodes().isNotEmpty() }
    /** Chiude quello che sta più in alto (il file aperto dentro, poi il documento). */
    private fun ComposeUiTest.chiudi() { onAllNodesWithContentDescription("Close (Esc)").onLast().performMouseInput { click() }; waitForIdle() }

    /** La pagina disegnata, non il sorgente: niente script né rete, la figura e il foglio di stile accanto dentro. */
    @Test fun paginaHtmlDisegnata() = runComposeUiTest {
        val m = cartella("pagina.html", "pagina.css", "immagine.png")
        setContent { Vestito(1f) { val d = DiscoPc(m); Pannello(d, "HOME", d, "") } }
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText("pagina.html").fetchSemanticsNodes().isNotEmpty() }
        apri("pagina.html")
        vedeFigura("page 1", 120000)
        vede("1 page")
        onAllNodesWithText("<!doctype", substring = true, ignoreCase = true).assertCountEquals(0)
        onAllNodesWithText("<script", substring = true, ignoreCase = true).assertCountEquals(0)
        foto(this, "foto-html")
        // quello che è andato a LibreOffice: niente script, niente dalla rete, la figura e lo stile accanto dentro la pagina
        val pulita = File(System.getenv("XDG_CACHE_HOME")).walk().first { it.name == "pagina.html" }.readText()
        assertTrue("<script" !in pulita && "fetch(" !in pulita, "lo script è rimasto")
        assertTrue("remota.png" !in pulita && "remoto.css" !in pulita, "una risorsa dalla rete è rimasta")
        assertTrue("data:image/png;base64," in pulita, "la figura accanto non è entrata")
        assertTrue("#ffe066" in pulita, "il foglio di stile accanto non è entrato")
        chiudi()
        waitForIdle(); Thread.sleep(300); waitForIdle()
    }

    /** Da, A, Oggetto, Data decodificati; il corpo; l'allegato elencato e aperto dentro l'app. */
    @Test fun emailImpaginataConAllegati() = runComposeUiTest {
        val m = cartella("email.eml")
        setContent { Vestito(1f) { val d = DiscoPc(m); Pannello(d, "HOME", d, "") } }
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText("email.eml").fetchSemanticsNodes().isNotEmpty() }
        apri("email.eml")
        vede("Prova email con allegato — è ok")
        vede("Mario Rossi <mario@example.com>")
        vede("Anna <anna@example.com>")
        vede("29 Sep 2026")
        onAllNodesWithText("=?UTF-8?", substring = true).assertCountEquals(0)
        onAllNodesWithText("Content-Type", substring = true).assertCountEquals(0)
        vede("1 attachment")
        // il corpo HTML disegnato (con la figura cid: dentro)
        vedeFigura("page 1", 120000)
        foto(this, "foto-email")
        onNodeWithText("allegato.txt").performMouseInput { click() }
        vede("Questo è l'allegato di testo.")
        foto(this, "foto-email-allegato")
        chiudi()
        // di nuovo l'email, sotto
        vede("Prova email con allegato — è ok")
        onAllNodesWithText("Questo è l'allegato di testo.", substring = true).assertCountEquals(0)
        chiudi()
        waitForIdle(); Thread.sleep(300); waitForIdle()
    }

    /** Un clic su una voce dell'archivio la apre col visore dell'app; le cartelle no. zip, 7z, rar, tar.gz. */
    @Test fun voceDiUnArchivioSiApre() = runComposeUiTest {
        val m = cartella("archivio.zip", "v5/archivio.7z", "v5/fumetto.cbr", "v5/archivio.tar.gz")
        setContent { Vestito(1f) { val d = DiscoPc(m); Pannello(d, "HOME", d, "") } }
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText("archivio.zip").fetchSemanticsNodes().isNotEmpty() }

        apri("archivio.zip"); vede("5 items")
        onNodeWithText("leggimi.txt").performMouseInput { click() }
        vede("File di testo dentro lo zip.")
        chiudi()
        onNodeWithText("note/immagine.png").performMouseInput { click() }
        vedeFigura("immagine.png")
        foto(this, "foto-archivio-voce")
        chiudi(); chiudi()

        apri("archivio.7z"); vede("cartella/script.py")
        onNodeWithText("cartella/").performMouseInput { click() }; waitForIdle()
        onAllNodesWithText("Opening", substring = true).assertCountEquals(0)
        onNodeWithText("cartella/script.py").performMouseInput { click() }
        vede("print('ciao da un archivio')")
        chiudi(); chiudi()

        apri("fumetto.cbr"); vede("pag1.jpg")
        onNodeWithText("pag1.jpg").performMouseInput { click() }
        vedeFigura("pag1.jpg")
        chiudi(); chiudi()

        apri("archivio.tar.gz"); vede("leggimi.md")
        onNodeWithText("leggimi.md").performMouseInput { click() }
        vede("Archivio di prova")
        chiudi(); chiudi()
        onAllNodesWithText("can't be", substring = true).assertCountEquals(0)
        waitForIdle(); Thread.sleep(300); waitForIdle()
    }
}
