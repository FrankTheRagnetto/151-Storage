package com.the151universe.storage.pc

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.*
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * in RANDOM
 * 1. una lista del cloud rifatta dietro (doppioni, simili, le 6 ore) NON cambia il mucchio sotto le mani: prima il giro
 *    dopo (un giudizio, F5) pescava 20 nuove e «going back jumps into the new 20»;
 * 2. ← dalla prima foto di un mucchio torna all'ultima del mucchio prima (la foto appena vista), → la riporta avanti
 *    sullo STESSO mucchio, senza ripescare.
 * Cloud finto ([NubeFinta]), 45 foto anonime di giorni diversi (niente simili fra loro), tasti veri.
 */
@OptIn(ExperimentalTestApi::class)
class RandomMucchiUiTest {
    private fun jpg(colore: Int): ByteArray {
        val s = org.jetbrains.skia.Surface.makeRasterN32Premul(80, 60)
        s.canvas.clear(colore)
        return s.makeImageSnapshot().encodeToData(org.jetbrains.skia.EncodedImageFormat.JPEG, 85)!!.bytes
    }
    private fun dimentica() {
        try { com.the151universe.storage.Index.forget(Lista.casa); com.the151universe.storage.CloudList.forget(Lista.casa) } catch (_: Exception) {}
        MazzoRandom.mucchi.clear(); MazzoRandom.drive = ""; MazzoRandom.mostrato = -1; MazzoRandom.fresco = false; MazzoRandom.allaFine = false
    }

    @Test fun indietroTraIMucchiEListaRifattaSenzaRimescolo() = runComposeUiTest { try {
        dimentica()
        val dir = Files.createTempDirectory("nube-ts08").toFile()
        val nube = NubeFinta(dir)
        val giorno = java.util.Calendar.getInstance().apply { clear(); set(2020, 0, 1, 12, 0) }
        repeat(45) { i ->
            val nome = String.format(java.util.Locale.ROOT, "%1\$tY%1\$tm%1\$td_120000.jpg", giorno)
            File(dir, "Camera/2020/$nome").apply { parentFile.mkdirs(); writeBytes(jpg(0xFF000000.toInt() or (i * 0x050B13 and 0xFFFFFF))) }
            giorno.add(java.util.Calendar.DAY_OF_MONTH, 3)
        }
        setContent { Vestito(1f) { Pannello(nube, "CLOUD", null, "v:random#0") } }
        fun vede(t: String) = onAllNodesWithText(t, substring = true).fetchSemanticsNodes().isNotEmpty()
        fun premi(k: Key) { onRoot().performKeyInput { pressKey(k) }; waitForIdle() }
        waitUntil(timeoutMillis = 90_000) { vede("1 of 20") }
        assertEquals(1, MazzoRandom.mucchi.size)
        val primo = MazzoRandom.mucchi[0]
        // fino all'ultima, poi oltre: 20 nuove
        repeat(19) { premi(Key.DirectionRight) }
        waitUntil(timeoutMillis = 5000) { vede("20 of 20") }
        premi(Key.DirectionRight)
        waitUntil(timeoutMillis = 10_000) { MazzoRandom.mucchi.size == 2 && vede("1 of 20") }
        val secondo = MazzoRandom.mucchi[1]

        // 1. la lista del cloud si rifà dietro (come dopo i doppioni e i simili), poi un giro (F5): stesso mucchio
        com.the151universe.storage.Index.load(Lista.casa, nube, force = true)
        premi(Key.F5)
        waitForIdle()
        assertEquals(2, MazzoRandom.mucchi.size, "una lista rifatta non pesca un mucchio nuovo")
        assertEquals(secondo, MazzoRandom.mucchi[1])
        assertEquals(1, MazzoRandom.mostrato)
        waitUntil(timeoutMillis = 5000) { vede("1 of 20") }

        // 2. ← dalla prima del mucchio 2 = l'ultima del mucchio 1, la foto appena vista
        premi(Key.DirectionLeft)
        waitUntil(timeoutMillis = 10_000) { MazzoRandom.mostrato == 0 && vede("20 of 20") }
        waitUntil(timeoutMillis = 5000) { onAllNodesWithContentDescription(primo.last().substringAfterLast('/')).fetchSemanticsNodes().isNotEmpty() }
        // → di nuovo: il mucchio 2 già visto, non uno nuovo
        premi(Key.DirectionRight)
        waitUntil(timeoutMillis = 10_000) { MazzoRandom.mostrato == 1 && vede("1 of 20") }
        assertEquals(2, MazzoRandom.mucchi.size, "avanti su un mucchio già visto non ripesca")
        assertEquals(secondo, MazzoRandom.mucchi[1])
        } finally { dimentica() }
    }
}
