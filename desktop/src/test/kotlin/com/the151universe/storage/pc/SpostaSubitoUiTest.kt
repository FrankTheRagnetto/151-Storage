package com.the151universe.storage.pc

import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.*
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * su un cloud finto
 * LENTO ([NubeFinta.lento], 2,5 s per ogni sposta/copia) il file sparisce dalla lista appena si sceglie dove, mentre il
 * lavoro vero va dietro con la sua riga; una copia nella cartella aperta c'è subito; se non riesce, il file torna con
 * l'errore. Gesti veri, dati anonimi fatti qui.
 */
@OptIn(ExperimentalTestApi::class)
class SpostaSubitoUiTest {
    private fun ComposeUiTest.ce(t: String, sub: Boolean = false) = onAllNodesWithText(t, substring = sub).fetchSemanticsNodes().isNotEmpty()
    private fun ComposeUiTest.foto(nome: String) {
        val d = File(System.getProperty("user.dir"), "build/q4ns").apply { mkdirs() }
        javax.imageio.ImageIO.write(onAllNodes(isRoot()).onFirst().captureToImage().toAwtImage(), "png", File(d, "$nome.png"))
    }

    @Test fun spostaInDueCartelleSubitoACopiaQuiEErroreCheTorna() = runComposeUiTest {
        val n = System.nanoTime() % 1000000
        val dir = Files.createTempDirectory("nube-q4ns").toFile()
        val nube = NubeFinta(dir)
        val qui = "Q4src$n"; val uno = "Uno$n"; val due = "Due$n"
        File(dir, uno).mkdirs(); File(dir, due).mkdirs()
        val src = File(dir, qui).apply { mkdirs() }
        File(src, "alfa.txt").writeText("a"); File(src, "beta.txt").writeText("b"); File(src, "gamma.txt").writeText("c")
        nube.lento = 2500
        setContent { Vestito(1f) { Pannello(nube, "CLOUD", null, qui) } }
        waitUntil(timeoutMillis = 10_000) { ce("alfa.txt") }

        // 1. Move in due cartelle: via dalla lista SUBITO, il file è ancora al suo posto (il lavoro va dietro)
        onNodeWithText("alfa.txt").performMouseInput { rightClick() }; waitForIdle()
        onNodeWithText("Move to…").performMouseInput { click() }; waitForIdle()
        waitUntil(timeoutMillis = 5000) { ce(uno) && ce(due) }
        onNodeWithText(uno).performMouseInput { longClick() }; waitForIdle()
        onNodeWithText(due).performMouseInput { longClick() }; waitForIdle()
        val t0 = System.nanoTime()
        onNodeWithText("MOVE TO 2 FOLDERS").performMouseInput { click() }; waitForIdle()
        val ms = (System.nanoTime() - t0) / 1_000_000
        assertTrue(!ce("alfa.txt"), "alfa.txt ancora nella lista dopo $ms ms: lo spostamento non è a schermo subito")
        assertTrue(File(src, "alfa.txt").exists(), "il lavoro non è andato dietro: il file è già partito")
        assertTrue(ce("to 2 folders…", true) || ce("folder 1 of 2", true), "manca la riga del lavoro in corso")
        foto("sposta-subito")
        waitUntil(timeoutMillis = 20_000) { File(dir, "$due/alfa.txt").isFile }
        assertEquals("a", File(dir, "$uno/alfa.txt").readText(), "una copia nella prima")
        waitUntil(timeoutMillis = 10_000) { ce("Done: 1 in 2 folders") }
        assertTrue(!ce("alfa.txt"), "tornata dopo la rilettura")

        // 2. Copy nella cartella aperta: la copia c'è subito col nome che avrà
        val nuovo = com.the151universe.storage.freeName("beta.txt") { it == "beta.txt" }
        onNodeWithText("beta.txt").performMouseInput { rightClick() }; waitForIdle()
        onNodeWithText("Copy to…").performMouseInput { click() }; waitForIdle()
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText(qui).fetchSemanticsNodes().isNotEmpty() }
        onAllNodesWithText(qui).onLast().performMouseInput { click() }; waitForIdle()
        waitUntil(timeoutMillis = 5000) { ce("COPY HERE") }
        onNodeWithText("COPY HERE").performMouseInput { click() }; waitForIdle()
        assertTrue(ce(nuovo), "la copia «$nuovo» non c'è subito")
        assertTrue(!File(src, nuovo).exists(), "la copia è già arrivata: la prova non prova niente")
        waitUntil(timeoutMillis = 20_000) { File(src, nuovo).isFile }
        waitUntil(timeoutMillis = 10_000) { ce("Copied 1") }
        assertEquals(1, onAllNodesWithText(nuovo).fetchSemanticsNodes().size, "la copia due volte")

        // 3. Non riesce: sparisce subito, poi torna con l'errore
        nube.rompi = "gamma.txt"
        onNodeWithText("gamma.txt").performMouseInput { rightClick() }; waitForIdle()
        onNodeWithText("Move to…").performMouseInput { click() }; waitForIdle()
        waitUntil(timeoutMillis = 5000) { ce(uno) }
        onAllNodesWithText(uno).onLast().performMouseInput { click() }; waitForIdle()
        waitUntil(timeoutMillis = 5000) { ce("MOVE HERE") }
        onNodeWithText("MOVE HERE").performMouseInput { click() }; waitForIdle()
        assertTrue(!ce("gamma.txt"), "gamma.txt non è sparita subito")
        waitUntil(timeoutMillis = 20_000) { ce("1 not moved · ", true) }
        waitUntil(timeoutMillis = 10_000) { ce("gamma.txt") }
        assertTrue(File(src, "gamma.txt").isFile)
        foto("errore-torna")
        waitForIdle(); Thread.sleep(400); waitForIdle()
    }

    /** tasti veri. */
    @Test fun mSpostaEInvioConferma() = runComposeUiTest {
        val n = System.nanoTime() % 1000000
        val dir = Files.createTempDirectory("nube-q4ns-tasti").toFile()
        val nube = NubeFinta(dir)
        val qui = "Q4keys$n"; val dest = "Dest$n"
        File(dir, dest).mkdirs()
        val src = File(dir, qui).apply { mkdirs() }
        val s = org.jetbrains.skia.Surface.makeRasterN32Premul(40, 30); s.canvas.clear(0xFF2E86C1.toInt())
        File(src, "foto.jpg").writeBytes(s.makeImageSnapshot().encodeToData(org.jetbrains.skia.EncodedImageFormat.JPEG, 85)!!.bytes)
        File(src, "uno.txt").writeText("1"); File(src, "due.txt").writeText("2"); File(src, "via.txt").writeText("3")
        // «cartella#0» riaprirebbe il visore a ogni rilettura: il visore si apre col doppio clic vero
        setContent { Vestito(1f) { Pannello(nube, "CLOUD", null, qui) } }
        fun radice() = onAllNodes(isRoot()).onLast()
        // un clic sulla riga la sceglie (si aspetta che il doppio clic non arrivi)
        fun scegli(nome: String) {
            onNodeWithText(nome).performMouseInput { click() }; mainClock.advanceTimeBy(600); waitForIdle()
            assertTrue(ce("1 selected", true), "$nome non si sceglie col clic")
        }

        // nel visore: M apre Move per la foto a schermo, Esc lo chiude, Esc chiude il visore
        waitUntil(timeoutMillis = 20_000) { onAllNodesWithContentDescription("foto.jpg").fetchSemanticsNodes().isNotEmpty() || ce("JPG") }
        (if (onAllNodesWithContentDescription("foto.jpg").fetchSemanticsNodes().isNotEmpty()) onAllNodesWithContentDescription("foto.jpg").onFirst() else onAllNodesWithText("JPG").onFirst())
            .performMouseInput { doubleClick() }; waitForIdle()
        waitUntil(timeoutMillis = 20_000) { onAllNodesWithTag("visore 1 of 1").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("M move", substring = true).assertExists()
        onRoot().performKeyInput { pressKey(Key.M) }; waitForIdle()
        waitUntil(timeoutMillis = 5000) { ce("Move «foto.jpg»") }
        radice().performKeyInput { pressKey(Key.Escape) }; waitForIdle()
        waitUntil(timeoutMillis = 5000) { !ce("Move «foto.jpg»") }
        onRoot().performKeyInput { pressKey(Key.Escape) }; waitForIdle()
        waitUntil(timeoutMillis = 5000) { ce("uno.txt") }

        // nella lista: scelta uno.txt, M → Move; la «m» non finisce nella ricerca; scrivo, Invio entra nella prima trovata, Invio sposta
        scegli("uno.txt")
        onRoot().performKeyInput { pressKey(Key.M) }; waitForIdle()
        waitUntil(timeoutMillis = 5000) { ce("Move «uno.txt»") }
        assertTrue(onAllNodes(hasSetTextAction() and hasText("m")).fetchSemanticsNodes().isEmpty(), "la M è finita nella ricerca")
        onAllNodes(hasSetTextAction()).onLast().performTextInput(dest)
        Thread.sleep(300); waitForIdle()
        radice().performKeyInput { pressKey(Key.Enter) }; waitForIdle()
        // Invio cercando: dentro la prima trovata (la ricerca si svuota, in cima il suo percorso)
        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasSetTextAction() and hasText(dest, substring = true)).fetchSemanticsNodes().isEmpty() && ce(dest) }
        assertTrue(File(src, "uno.txt").exists(), "Invio cercando ha già spostato")
        radice().performKeyInput { pressKey(Key.Enter) }; waitForIdle()
        waitUntil(timeoutMillis = 10_000) { File(dir, "$dest/uno.txt").isFile }
        assertTrue(!File(src, "uno.txt").exists())

        // Rinomina: F2, il nome nuovo, Invio
        waitUntil(timeoutMillis = 5000) { ce("due.txt") }
        scegli("due.txt")
        onRoot().performKeyInput { pressKey(Key.F2) }; waitForIdle()
        try { waitUntil(timeoutMillis = 5000) { ce("Rename") } } catch (x: Throwable) {
            foto("f2-rotto")
            println("TESTI: " + onAllNodes(hasText("", substring = true)).fetchSemanticsNodes().map { n -> n.config.firstOrNull { it.key.name == "Text" }?.value.toString() })
            println("FUOCO: " + onAllNodes(isFocused()).fetchSemanticsNodes().map { it.config.toString().take(200) })
            throw x
        }
        onAllNodes(hasSetTextAction()).onLast().performTextReplacement("tre.txt")
        radice().performKeyInput { pressKey(Key.Enter) }; waitForIdle()
        waitUntil(timeoutMillis = 10_000) { File(src, "tre.txt").isFile }
        assertTrue(!File(src, "due.txt").exists())
        // e Esc annulla
        waitUntil(timeoutMillis = 5000) { ce("tre.txt") }
        scegli("tre.txt")
        onRoot().performKeyInput { pressKey(Key.F2) }; waitForIdle()
        waitUntil(timeoutMillis = 5000) { ce("Rename") }
        onAllNodes(hasSetTextAction()).onLast().performTextReplacement("quattro.txt")
        radice().performKeyInput { pressKey(Key.Escape) }; waitForIdle()
        waitUntil(timeoutMillis = 5000) { !ce("Rename") }
        Thread.sleep(500)
        assertTrue(File(src, "tre.txt").isFile && !File(src, "quattro.txt").exists(), "Esc ha rinominato")

        // Canc → nel cestino SUBITO, senza «Move to trash?» (UNDO e Ctrl+Z)
        scegli("via.txt")
        onRoot().performKeyInput { pressKey(Key.Delete) }; waitForIdle()
        assertTrue(!ce("Move to trash?"), "Canc non deve più chiedere")
        waitUntil(timeoutMillis = 10_000) { !File(src, "via.txt").exists() }
        waitForIdle(); Thread.sleep(400); waitForIdle()
    }
}
