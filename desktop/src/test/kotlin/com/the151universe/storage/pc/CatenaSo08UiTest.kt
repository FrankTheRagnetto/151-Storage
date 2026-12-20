package com.the151universe.storage.pc

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.*
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * #so08 coi tasti veri su un cloud finto:
 * - Ctrl+Z a catena in Sort mode: «A,B,C: accetto A, vedo B, Ctrl+Z → A di nuovo», e così per D (torna dal cestino), S e
 *   M; due gesti, due Ctrl+Z, all'indietro. Il vecchio codice: Ctrl+Z disfaceva solo un cestino e lasciava la foto dopo.
 * - l'ordine per livello: una cartella di sole cartelle A–Z, una di foto dalla più vecchia, anche se il posto ricordava A–Z.
 */
@OptIn(ExperimentalTestApi::class)
class CatenaSo08UiTest {
    private fun jpg(colore: Int): ByteArray {
        val s = org.jetbrains.skia.Surface.makeRasterN32Premul(80, 60)
        s.canvas.clear(colore)
        return s.makeImageSnapshot().encodeToData(org.jetbrains.skia.EncodedImageFormat.JPEG, 85)!!.bytes
    }
    private val viste = File(Casa.config, "viste.json")
    private val visteDiPrima = try { viste.readText() } catch (_: Exception) { null }
    private fun rimettiViste() { try { if (visteDiPrima == null) viste.delete() else viste.writeText(visteDiPrima) } catch (_: Exception) {} }
    private fun dimentica() { try { com.the151universe.storage.Index.forget(Lista.casa); com.the151universe.storage.CloudList.forget(Lista.casa) } catch (_: Exception) {} }
    private fun ComposeUiTest.aSchermo(n: String) = waitUntil(timeoutMillis = 15_000) { onAllNodesWithText(n).fetchSemanticsNodes().isNotEmpty() }
    /** [a] viene prima di [b] a schermo (posizioni, non l'ordine dei nodi). */
    private fun ComposeUiTest.sopra(a: String, b: String): Boolean {
        val x = onAllNodesWithText(a).onFirst().fetchSemanticsNode().boundsInRoot; val y = onAllNodesWithText(b).onFirst().fetchSemanticsNode().boundsInRoot
        // in lettura: più in alto, o sulla stessa riga più a sinistra (griglia)
        return x.top < y.top - 1 || (kotlin.math.abs(x.top - y.top) <= 1 && x.left < y.left)
    }
    private fun ComposeUiTest.ctrlZ() { onRoot().performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.Z) } }; waitForIdle() }
    private fun ComposeUiTest.tasto(k: Key) { onRoot().performKeyInput { pressKey(k) }; waitForIdle() }

    @Test fun ctrlZaCatenaRimostraLaFoto() = runComposeUiTest { try {
        CatenaPc.catena.svuota()   // la catena è su disco, la casa delle prove la tiene fra una classe e l'altra
        ModoPc.cambia(true)
        val dir = Files.createTempDirectory("nube-so08").toFile()
        val nube = NubeFinta(dir)
        val m = File(dir, "ProvaZ/04 2021").apply { mkdirs() }
        File(dir, "ProvaZ/altrove").mkdirs()
        val (a, b, c) = listOf("20210401_100000.jpg", "20210402_100000.jpg", "20210403_100000.jpg")
        listOf(a, b, c).forEachIndexed { i, n -> File(m, n).apply { writeBytes(jpg(0xFF2E86C1.toInt() + i * 0x202020)); setLastModified(1_617_000_000_000L + i * 60_000L) } }
        fun k(n: String) = "cloud:ProvaZ/04 2021/$n"
        setContent { Vestito(1f) { Pannello(nube, "CLOUD", null, "ProvaZ/04 2021#0") } }
        aSchermo(a)

        // A su A → B; Ctrl+Z → A di nuovo, senza ✓
        tasto(Key.A); aSchermo(b)
        assertTrue(Giudice.visti.ha(k(a)))
        ctrlZ(); aSchermo(a)
        waitUntil(timeoutMillis = 5000) { !Giudice.visti.ha(k(a)) }

        // catena: A su A, A su B → C; Ctrl+Z → B; Ctrl+Z → A
        tasto(Key.A); aSchermo(b); tasto(Key.A); aSchermo(c)
        ctrlZ(); aSchermo(b); assertFalse(Giudice.visti.ha(k(b))); assertTrue(Giudice.visti.ha(k(a)))
        ctrlZ(); aSchermo(a); waitUntil(timeoutMillis = 5000) { !Giudice.visti.ha(k(a)) }

        // S: stella e ✓; Ctrl+Z → niente stella, niente ✓, di nuovo A
        tasto(Key.S); aSchermo(b)
        assertTrue(Casa.stelle.ha(k(a)))
        ctrlZ(); aSchermo(a)
        waitUntil(timeoutMillis = 5000) { !Casa.stelle.ha(k(a)) && !Giudice.visti.ha(k(a)) }

        // D: nel cestino DAVVERO; Ctrl+Z → il file torna e A è di nuovo a schermo
        tasto(Key.D)
        waitUntil(timeoutMillis = 10_000) { !File(m, a).exists() }
        aSchermo(b)
        ctrlZ()
        waitUntil(timeoutMillis = 10_000) { File(m, a).exists() }
        aSchermo(a)

        // niente più da disfare: lo dice, non tocca niente
        ctrlZ(); aSchermo("Nothing to undo")
        assertTrue(File(m, a).exists() && File(m, b).exists() && File(m, c).exists())
        } finally { ModoPc.cambia(false); dimentica() }
    }

    @Test fun ordinePerLivello() = runComposeUiTest { try {
        // il posto ricordava A–Z (scelto dall'utente per gli anni): prima passava anche alle foto
        Casa.salvaVista("cloud", "AZ", 0)
        val dir = Files.createTempDirectory("nube-so08-ordine").toFile()
        val nube = NubeFinta(dir)
        // gli anni: 2019 più nuova di 2021 sul disco, eppure A–Z
        File(dir, "Liv/2021").apply { mkdirs(); setLastModified(1_600_000_000_000L) }
        File(dir, "Liv/2019").apply { mkdirs(); setLastModified(1_700_000_000_000L) }
        val mese = File(dir, "Liv/2021/05 2021").apply { mkdirs() }
        // «z_» la più vecchia, «a_» la più nuova: dalla più vecchia = z_ poi a_ (per nome sarebbe al contrario)
        // orologi DENTRO il mese della cartella (la legge della data: un orologio fuori dal mese non vota,
        // vale il mese stesso — con due orologi bugiardi qui le foto sarebbero pari e in fila per nome)
        File(mese, "z_vecchia.jpg").apply { writeBytes(jpg(0xFF2E86C1.toInt())); setLastModified(1_620_000_000_000L) }  // 3 mag 2021
        File(mese, "a_nuova.jpg").apply { writeBytes(jpg(0xFFC0392B.toInt())); setLastModified(1_621_500_000_000L) }   // 20 mag 2021
        var dove by androidx.compose.runtime.mutableStateOf("Liv")
        setContent { Vestito(1f) { androidx.compose.runtime.key(dove) { Pannello(nube, "CLOUD", null, dove) } } }
        aSchermo("2019")
        // una cartella di sole cartelle ha un ordine solo (A–Z) e niente bottone, come il telefono
        assertTrue(onAllNodesWithText("A–Z").fetchSemanticsNodes().isEmpty(), "un ordine solo: niente bottone")
        assertTrue(sopra("2019", "2021"), "anni non in fila")
        dove = "Liv/2021/05 2021"
        aSchermo("z_vecchia.jpg"); aSchermo("OLDEST")
        assertTrue(sopra("z_vecchia.jpg", "a_nuova.jpg"), "le foto non partono dalla più vecchia")
        // il ricordo di prima (A–Z) resta ai documenti, le foto hanno il loro
        assertEquals("AZ", Casa.vista("cloud").first)
        waitUntil(timeoutMillis = 5000) { Casa.vista("cloud/photos").first == "Oldest" }
        } finally { rimettiViste(); dimentica() }
    }
}
