package com.the151universe.storage.pc

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.*
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * #cl12 («deletes should be instantaneous with an always available option to undo… even after closing and
 * reopening the app»), coi tasti veri su un cloud finto:
 *  - DELETE nel visore = nel cestino SUBITO, senza «Move to trash?» (prima chiedeva);
 *  - la catena di Ctrl+Z è su disco: «chiusa» l'app (il pannello via, la catena riletta dal file) Ctrl+Z disfa ancora,
 *    nell'ordine giusto (prima la catena viveva nel pannello e si perdeva chiudendolo);
 *  - un gesto non più disfabile (il file sparito dal cestino) si salta e lo si dice.
 * disfatti i due gesti e RIAPERTA l'app, Ctrl+Shift+Z rifà il
 * cestino di a e Ctrl+Y la ✓ di b; poi Ctrl+Z li disfa di nuovo, nell'ordine giusto.
 */
@OptIn(ExperimentalTestApi::class)
class CatenaPersisteUiTest {
    private fun jpg(colore: Int): ByteArray {
        val s = org.jetbrains.skia.Surface.makeRasterN32Premul(80, 60)
        s.canvas.clear(colore)
        return s.makeImageSnapshot().encodeToData(org.jetbrains.skia.EncodedImageFormat.JPEG, 85)!!.bytes
    }
    private fun ComposeUiTest.ce(t: String, sub: Boolean = true) = onAllNodesWithText(t, substring = sub).fetchSemanticsNodes().isNotEmpty()
    private fun ComposeUiTest.radice() = onAllNodes(isRoot()).onFirst()   // un aiuto (tooltip) sotto il mouse è un secondo «root»
    private fun ComposeUiTest.ctrlZ() { radice().performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.Z) } }; waitForIdle() }
    private fun ComposeUiTest.ctrlShiftZ() { radice().performKeyInput { withKeyDown(Key.CtrlLeft) { withKeyDown(Key.ShiftLeft) { pressKey(Key.Z) } } }; waitForIdle() }
    private fun ComposeUiTest.ctrlY() { radice().performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.Y) } }; waitForIdle() }
    private fun ComposeUiTest.tasto(k: Key) { radice().performKeyInput { pressKey(k) }; waitForIdle() }

    @Test fun ctrlZDopoLaRiapertura() = runComposeUiTest { try {
        CatenaPc.catena.svuota()
        ModoPc.cambia(false)
        val dir = Files.createTempDirectory("nube-cl12").toFile()
        val nube = NubeFinta(dir)
        val m = File(dir, "Cl12/04 2021").apply { mkdirs() }
        val (a, b, c) = listOf("20210401_100000.jpg", "20210402_100000.jpg", "20210403_100000.jpg")
        listOf(a, b, c).forEachIndexed { i, n -> File(m, n).apply { writeBytes(jpg(0xFF2E86C1.toInt() + i * 0x202020)); setLastModified(1_617_300_000_000L + i * 86_400_000L) } }
        var aperta by mutableStateOf(true)
        setContent { Vestito(1f) { if (aperta) Pannello(nube, "CLOUD", null, "Cl12/04 2021#0") } }
        waitUntil(timeoutMillis = 15_000) { ce(a) }

        // DELETE (il bottone del visore): via subito, nessuna domanda, UNDO a schermo
        onAllNodesWithText("DELETE").onLast().performMouseInput { click() }; waitForIdle()
        assertFalse(ce("Move to trash?"), "DELETE non deve più chiedere")
        waitUntil(timeoutMillis = 10_000) { !File(m, a).exists() }
        waitUntil(timeoutMillis = 10_000) { ce("UNDO", false) }
        // poi A sulla foto dopo (b): ✓
        waitUntil(timeoutMillis = 10_000) { ce(b, false) && !ce(a, false) }
        mainClock.advanceTimeBy(500); waitForIdle()
        onNodeWithText("KEEP").performMouseInput { click() }; waitForIdle()   // = A, col bottone del visore
        waitUntil(timeoutMillis = 10_000) { Giudice.visti.ha("cloud:Cl12/04 2021/$b") }
        assertTrue(CatenaPc.file.isFile, "la catena è scritta su disco")

        // «chiusa e riaperta»: il pannello sparisce, la catena si rilegge DAL FILE, il pannello torna
        aperta = false; waitForIdle()
        CatenaPc.ricarica()
        aperta = true; waitForIdle()
        waitUntil(timeoutMillis = 15_000) { ce(b) }

        // Ctrl+Z disfa nell'ordine giusto: prima la ✓ di b, poi il cestino di a
        println("CATENA dopo la riapertura: " + CatenaPc.catena.tutte().map { it.tipo + ":" + it.nome })
        ctrlZ()
        try { waitUntil(timeoutMillis = 10_000) { !Giudice.visti.ha("cloud:Cl12/04 2021/$b") } } catch (x: Throwable) {
            println("TESTI: " + onAllNodes(hasText("", substring = true)).fetchSemanticsNodes().map { n -> n.config.firstOrNull { it.key.name == "Text" }?.value.toString() })
            println("CATENA: " + CatenaPc.catena.tutte().map { it.tipo + ":" + it.nome + ":" + it.dati })
            throw x }
        assertFalse(File(m, a).exists(), "il primo Ctrl+Z ha disfatto il gesto sbagliato")
        ctrlZ()
        waitUntil(timeoutMillis = 10_000) { File(m, a).exists() }
        waitUntil(timeoutMillis = 10_000) { ce("Back where it was") }

        // #rd13 Redo, dopo un'altra chiusura e riapertura: la pila da rifare sta nello stesso file
        aperta = false; waitForIdle(); CatenaPc.ricarica(); aperta = true; waitForIdle()
        waitUntil(timeoutMillis = 15_000) { ce(a) }
        assertTrue(CatenaPc.catena.daRifare(), "la pila da rifare si è persa chiudendo l'app")
        ctrlShiftZ()
        waitUntil(timeoutMillis = 10_000) { !File(m, a).exists() }   // il cestino di a, rifatto (era l'ultimo disfatto)
        assertFalse(Giudice.visti.ha("cloud:Cl12/04 2021/$b"), "Ctrl+Shift+Z ha rifatto il gesto sbagliato")
        waitUntil(timeoutMillis = 10_000) { ce("in the trash again") }
        ctrlY()
        waitUntil(timeoutMillis = 10_000) { Giudice.visti.ha("cloud:Cl12/04 2021/$b") }   // la ✓ di b, rifatta
        assertFalse(CatenaPc.catena.daRifare())
        ctrlZ()
        waitUntil(timeoutMillis = 10_000) { !Giudice.visti.ha("cloud:Cl12/04 2021/$b") }
        assertFalse(File(m, a).exists(), "dopo il Redo, Ctrl+Z ha disfatto il gesto sbagliato")
        ctrlZ()
        waitUntil(timeoutMillis = 10_000) { File(m, a).exists() }

        // un gesto non più disfabile: nel cestino e poi svuotato per sempre → Ctrl+Z lo salta e lo dice
        // nel visore, fino a c, e Canc (anche lui subito)
        for (i in 0 until 3) { if (ce(c, false)) break; tasto(Key.DirectionRight); mainClock.advanceTimeBy(400); waitForIdle() }
        waitUntil(timeoutMillis = 10_000) { ce(c, false) }
        tasto(Key.Delete)
        waitUntil(timeoutMillis = 10_000) { !File(m, c).exists() }
        File(dir, ".151-storage-trash").deleteRecursively(); File(dir, ".trash").deleteRecursively()
        File(dir, "active/.trash").deleteRecursively()
        Thread.sleep(300)
        ctrlZ()
        waitUntil(timeoutMillis = 10_000) { ce("isn't in the trash any more") }
        assertFalse(File(m, c).exists())
        waitForIdle(); Thread.sleep(400); waitForIdle()
    } finally { CatenaPc.catena.svuota() } }
}
