package com.the151universe.storage.pc

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.*
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * #fd06 (dopo la prova sul Camera vero) con i gesti veri su un cloud finto ([NubeFinta], dati anonimi fatti qui):
 *  - in cima alla cartella il contatore «N to judge · M dates to confirm», il perché a parole e FIX DATES, che conferma in un
 *    colpo le date indovinate (e UNDO le rimette), o ne mette una sola a tutte;
 *  - dopo D il visore segue l'ultima freccia (← = quella prima);
 *  - DOWNLOAD / REMOVE DOWNLOAD della cartella in cima; D su un file scaricato butta anche la copia sul PC, UNDO le rimette;
 *  - «Sort this folder» non c'è più sulle cartelle del cloud;
 *  - in Random la riga «⚠ T or click = fix date» non c'è (nella cartella sì).
 */
@OptIn(ExperimentalTestApi::class)
class CartellaFd06UiTest {
    /** Una JPEG di rumore (seme diverso = foto diversa anche per i «simili»). */
    private fun jpg(seme: Int): ByteArray {
        val r = java.util.Random(seme.toLong())
        val b = java.awt.image.BufferedImage(64, 48, java.awt.image.BufferedImage.TYPE_INT_RGB)
        for (y in 0 until 48) for (x in 0 until 64) b.setRGB(x, y, r.nextInt(0xFFFFFF))
        return java.io.ByteArrayOutputStream().also { javax.imageio.ImageIO.write(b, "jpg", it) }.toByteArray()
    }

    private fun dimentica() { try { com.the151universe.storage.Index.forget(Lista.casa); com.the151universe.storage.CloudList.forget(Lista.casa) } catch (_: Exception) {} }

    private fun ComposeUiTest.foto(nome: String) {
        val d = File(System.getProperty("user.dir"), "build/fd06").apply { mkdirs() }
        // con un dialogo aperto le radici sono due (la finestra e il dialogo): una foto per ognuna
        val radici = onAllNodes(isRoot())
        for (i in radici.fetchSemanticsNodes().indices) javax.imageio.ImageIO.write(radici[i].captureToImage().toAwtImage(), "png", File(d, if (i == 0) "$nome.png" else "$nome-$i.png"))
    }

    private fun ComposeUiTest.ce(t: String, sub: Boolean = true) = onAllNodesWithText(t, substring = sub).fetchSemanticsNodes().isNotEmpty()

    @Test fun ilContatoreEFixDatesConUndo() = runComposeUiTest { try {
        val n = System.nanoTime() % 100000
        val dir = Files.createTempDirectory("nube-fd06a").toFile()
        val nube = NubeFinta(dir)
        val rel = "Fd06a$n/2021/01 2021"
        val mese = File(dir, rel).apply { mkdirs() }
        // due col giorno nel nome (sicure), tre senza niente (la data viene dalla cartella), una che dice marzo (un altro mese)
        listOf("20210105_120000.jpg", "20210106_120000.jpg", "aaa.jpg", "bbb.jpg", "ccc.jpg", "20210315_120000.jpg")
            .forEachIndexed { i, x -> File(mese, x).writeBytes(jpg(i + 1)) }
        val chiave = { x: String -> "cloud:$rel/$x" }
        // il contatore solo dove si giudica: la cartella in cima nella lista del cloud ([DoveSiGiudica])
        com.the151universe.storage.DoveSiGiudica.metti(Lista.casa, nube, listOf("Fd06a$n"), true)
        setContent { Vestito(1f) { Pannello(nube, "CLOUD", null, rel) } }

        waitUntil(timeoutMillis = 20_000) { ce("6 to judge · 4 dates to confirm", false) }
        assertTrue(ce("3 photos have no date written inside or in the name, so the app guesses January 2021 from the folder"), "il perché a parole")
        assertTrue(ce("1 photo says it was taken in another month than January 2021"))
        onNodeWithText("DOWNLOAD").assertExists()
        foto("striscia")

        // FIX DATES: l'elenco con le tre senza data e quella di marzo; «KEEP JANUARY 2021 FOR THESE 3»
        onNodeWithText("FIX DATES").performMouseInput { click() }; waitForIdle()
        waitUntil(timeoutMillis = 5000) { ce("KEEP JANUARY 2021 FOR THESE 3", false) }
        assertTrue(ce("aaa.jpg", false) && ce("ccc.jpg", false))
        // quella di marzo è una domanda, con le sue tre risposte
        assertTrue(ce("01 2021: 1 photo says March 2021 (the folder says January 2021)"), "la domanda")
        assertTrue(ce("IT BELONGS HERE", false) && ce("THE CAMERA WAS WRONG: JANUARY 2021", false) && ce("MOVE…", false))
        foto("fix-dates")
        onNodeWithText("KEEP JANUARY 2021 FOR THESE 3").performMouseInput { click() }
        waitUntil(timeoutMillis = 10_000) { ce("3 dates fixed") }
        for (x in listOf("aaa.jpg", "bbb.jpg", "ccc.jpg")) assertNotNull(Casa.date.data(chiave(x)), "$x non confermata")
        assertNull(Casa.date.data(chiave("20210315_120000.jpg")), "quella di marzo non si tocca da qui")
        waitUntil(timeoutMillis = 10_000) { ce("6 to judge · 1 date to confirm", false) }
        foto("dopo-fix")

        // UNDO: tutte e tre tornano com'erano, il contatore pure
        onAllNodesWithText("UNDO").onFirst().performMouseInput { click() }
        waitUntil(timeoutMillis = 10_000) { ce("3 dates put back") }
        for (x in listOf("aaa.jpg", "bbb.jpg", "ccc.jpg")) assertNull(Casa.date.data(chiave(x)), "$x non rimessa")
        waitUntil(timeoutMillis = 10_000) { ce("6 to judge · 4 dates to confirm", false) }

        // «One date for all»: una data sola alle tre
        onNodeWithText("FIX DATES").performMouseInput { click() }; waitForIdle()
        waitUntil(timeoutMillis = 5000) { ce("One date for all 3…", false) }
        onNode(hasSetTextAction() and hasText("2021-01-09", substring = true)).performTextInput("2021-01-20")
        onNodeWithText("SET").performMouseInput { click() }
        waitUntil(timeoutMillis = 10_000) { ce("3 dates fixed") }
        val atteso = com.the151universe.storage.LeggeData.leggiTesto("2021-01-20")
        for (x in listOf("aaa.jpg", "bbb.jpg", "ccc.jpg")) assertEquals(atteso, Casa.date.data(chiave(x)), x)

        // un clic su quella di marzo apre il visore su di lei
        waitUntil(timeoutMillis = 10_000) { ce("6 to judge · 1 date to confirm", false) }
        onNodeWithText("FIX DATES").performMouseInput { click() }; waitForIdle()
        waitUntil(timeoutMillis = 5000) { ce("Another month") }
        onNodeWithText("1 photo says March 2021", substring = true).performMouseInput { click() }; waitForIdle()
        waitUntil(timeoutMillis = 10_000) { ce(" of 6 ·") }
        onNodeWithText("20210315_120000.jpg").assertExists()
        onNodeWithText("A keep · S star · D delete", substring = true).assertExists()

        // A nel visore: il contatore scende a 5 (lo si vede chiuso il visore)
        onRoot().performKeyInput { pressKey(Key.A) }; waitForIdle()
        onRoot().performKeyInput { pressKey(Key.Escape) }; waitForIdle()
        waitUntil(timeoutMillis = 10_000) { ce("5 to judge · 1 date to confirm", false) }

        // #dt06 «BELONGS HERE»: la sua data resta (marzo), ma sta bene qui → tutte le date sicure
        onNodeWithText("FIX DATES").performMouseInput { click() }; waitForIdle()
        waitUntil(timeoutMillis = 5000) { ce("IT BELONGS HERE", false) }
        foto("domanda")
        onNodeWithText("IT BELONGS HERE").performMouseInput { click() }
        waitUntil(timeoutMillis = 10_000) { ce("1 date fixed") }
        assertTrue(Casa.date.qui(chiave("20210315_120000.jpg")), "segnata «sta bene qui»")
        assertEquals(com.the151universe.storage.LeggeData.leggiTesto("2021-03-15 12:00"), Casa.date.data(chiave("20210315_120000.jpg")), "la data resta la sua")
        waitUntil(timeoutMillis = 10_000) { ce("5 to judge · all dates sure", false) }
        } finally { dimentica() }
    }

    @Test fun dopoDSiSegueLUltimaFreccia() = runComposeUiTest { try {
        val n = System.nanoTime() % 100000
        val dir = Files.createTempDirectory("nube-fd06b").toFile()
        val nube = NubeFinta(dir)
        val rel = "Fd06b$n"
        val m = File(dir, rel).apply { mkdirs() }
        for ((i, x) in listOf("a.jpg", "b.jpg", "c.jpg", "d.jpg").withIndex()) File(m, x).writeBytes(jpg(100 + i))
        setContent { Vestito(1f) { Pannello(nube, "CLOUD", null, "$rel#0") } }
        waitUntil(timeoutMillis = 20_000) { ce("1 of 4") }
        // → → ← : siamo su b, l'ultima freccia è ←
        onRoot().performKeyInput { pressKey(Key.DirectionRight) }; waitForIdle()
        onRoot().performKeyInput { pressKey(Key.DirectionRight) }; waitForIdle()
        onRoot().performKeyInput { pressKey(Key.DirectionLeft) }; waitForIdle()
        waitUntil(timeoutMillis = 5000) { ce("2 of 4") }
        onNodeWithText("b.jpg").assertExists()
        onRoot().performKeyInput { pressKey(Key.D) }; waitForIdle()
        waitUntil(timeoutMillis = 10_000) { !File(m, "b.jpg").exists() }
        // a sinistra: la a (prima la c, la «dopo»)
        waitUntil(timeoutMillis = 5000) { ce("1 of 3") }
        onNodeWithText("a.jpg").assertExists()
        foto("dopo-d-sinistra")
        // → poi D: a destra, come prima
        onRoot().performKeyInput { pressKey(Key.DirectionRight) }; waitForIdle()
        waitUntil(timeoutMillis = 5000) { ce("2 of 3") }
        onNodeWithText("c.jpg").assertExists()
        onRoot().performKeyInput { pressKey(Key.D) }; waitForIdle()
        waitUntil(timeoutMillis = 10_000) { !File(m, "c.jpg").exists() }
        waitUntil(timeoutMillis = 5000) { ce("2 of 2") }
        onNodeWithText("d.jpg").assertExists()
        } finally { dimentica() }
    }

    @Test fun downloadInCimaEDCancellaAncheLaCopia() = runComposeUiTest { try {
        val n = System.nanoTime() % 100000
        val dir = Files.createTempDirectory("nube-fd06c").toFile()
        val nube = NubeFinta(dir)
        val madre = "Fd06c$n"; val rel = "$madre/Gita"
        val gita = File(dir, rel).apply { mkdirs() }
        File(gita, "uno.jpg").writeBytes(jpg(201)); File(gita, "due.jpg").writeBytes(jpg(202))
        var dove by mutableStateOf(madre)
        setContent { Vestito(1f) { androidx.compose.runtime.key(dove) { Pannello(nube, "CLOUD", null, dove) } } }

        // il clic destro su una cartella del cloud: «Keep on this PC» sì, «Sort this folder» no
        waitUntil(timeoutMillis = 20_000) { ce("Gita", false) }
        onNodeWithText("Gita").performMouseInput { rightClick() }; waitForIdle()
        waitUntil(timeoutMillis = 5000) { ce("Keep on this PC", false) }
        assertFalse(ce("Sort this folder"), "«Sort this folder» ancora sulle cartelle del cloud")

        // dentro (il menu si chiude con la vista che cambia): DOWNLOAD in cima porta giù la cartella; poi il bottone diventa REMOVE DOWNLOAD
        dove = rel
        waitUntil(timeoutMillis = 20_000) { ce("DOWNLOAD", false) }
        onNodeWithText("DOWNLOAD").performMouseInput { click() }
        waitUntil(timeoutMillis = 20_000) { ce("Kept on this PC: 2 downloaded") }
        waitUntil(timeoutMillis = 10_000) { ce("REMOVE DOWNLOAD", false) }
        val giu = File(Casa.dati, "offline/$rel")
        assertTrue(File(giu, "due.jpg").isFile && File(giu, "uno.jpg").isFile)
        foto("scaricata")

        // D sulla prima (due.jpg in A–Z): via nel cloud E la copia sul PC; UNDO le rimette tutte e due
        dove = "$rel#0"
        waitUntil(timeoutMillis = 20_000) { ce("1 of 2") }
        onNodeWithText("due.jpg").assertExists()
        onRoot().performKeyInput { pressKey(Key.D) }; waitForIdle()
        waitUntil(timeoutMillis = 10_000) { !File(gita, "due.jpg").exists() }
        waitUntil(timeoutMillis = 10_000) { !File(giu, "due.jpg").exists() }
        assertTrue(File(giu, "uno.jpg").isFile, "toccata la copia sbagliata")
        waitUntil(timeoutMillis = 5000) { ce("its copy on this PC too") }
        foto("cancellata-con-copia")
        // il visore copre il posto intero: l'UNDO che si vede (e si clicca) è il suo, l'ultimo
        onAllNodesWithText("UNDO").onLast().performMouseInput { click() }
        waitUntil(timeoutMillis = 10_000) { File(gita, "due.jpg").isFile && File(giu, "due.jpg").isFile }
        waitUntil(timeoutMillis = 5000) { ce("Back where it was") }

        // REMOVE DOWNLOAD: la copia sul PC va via (con la domanda), il cloud resta, il bottone torna DOWNLOAD
        dove = rel
        waitUntil(timeoutMillis = 20_000) { ce("REMOVE DOWNLOAD", false) }
        onNodeWithText("REMOVE DOWNLOAD").performMouseInput { click() }; waitForIdle()
        waitUntil(timeoutMillis = 5000) { ce("Remove the download?", false) }
        onAllNodesWithText("REMOVE DOWNLOAD").onLast().performMouseInput { click() }
        waitUntil(timeoutMillis = 10_000) { !giu.exists() }
        assertTrue(File(gita, "uno.jpg").isFile && File(gita, "due.jpg").isFile, "il cloud non si tocca")
        assertFalse(rel in SulPc.tenute())
        waitUntil(timeoutMillis = 10_000) { ce("DOWNLOAD", false) }
        } finally { dimentica() }
    }

    @Test fun inRandomNienteRigaDellaData() = runComposeUiTest { try {
        val n = System.nanoTime() % 100000
        val dir = Files.createTempDirectory("nube-fd06d").toFile()
        val nube = NubeFinta(dir)
        val rel = "Fd06d$n"
        File(dir, "$rel/senza.jpg").apply { parentFile.mkdirs(); writeBytes(jpg(301)) }
        com.the151universe.storage.DoveSiGiudica.metti(Lista.casa, nube, listOf(rel), true) // la riga della data solo dove si giudica
        var dove by mutableStateOf("$rel#0")
        setContent { Vestito(1f) { androidx.compose.runtime.key(dove) { Pannello(nube, "CLOUD", null, dove) } } }
        // nella cartella la riga c'è (data solo dall'orologio)
        waitUntil(timeoutMillis = 20_000) { onAllNodesWithTag("visore 1 of 1").fetchSemanticsNodes().isNotEmpty() }
        waitUntil(timeoutMillis = 10_000) { ce("T or click = fix date") }
        // in Random no; T apre lo stesso Fix the date
        dove = "v:random"
        waitUntil(timeoutMillis = 30_000) { onAllNodesWithContentDescription("senza.jpg").fetchSemanticsNodes().isNotEmpty() || ce("JPG", false) }
        val nodo = onAllNodesWithContentDescription("senza.jpg").fetchSemanticsNodes().let { if (it.isNotEmpty()) onAllNodesWithContentDescription("senza.jpg").onFirst() else onAllNodesWithText("JPG").onFirst() }
        nodo.performMouseInput { doubleClick() }; waitForIdle()
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag("visore 1 of 1").fetchSemanticsNodes().isNotEmpty() }
        Thread.sleep(1500); waitForIdle()
        assertFalse(ce("T or click = fix date"), "in Random la riga della data c'è ancora")
        foto("random-senza-riga")
        onRoot().performKeyInput { pressKey(Key.T) }; waitForIdle()
        waitUntil(timeoutMillis = 10_000) { ce("Fix the date", false) }
        } finally { dimentica() }
    }
}
