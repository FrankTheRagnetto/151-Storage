package com.the151universe.storage.pc

import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.*
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.the151universe.storage.CloudDrive
import com.the151universe.storage.Spazio
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * #88nd (date e «judged» solo dove si giudica; ogni cartella il suo spazio; quanto del cloud è usato) sul
 * Pannello vero, cloud finto ([NubeFinta]) che risponde a `uso`/`pesi` come il cloud. Dati anonimi fatti qui.
 */
@OptIn(ExperimentalTestApi::class)
class Spazio88ndUiTest {
    @Test fun soloDoveSiGiudicaEOgniCartellaIlSuoSpazio() = runComposeUiTest { try {
        val n = System.nanoTime() % 100000
        val dir = Files.createTempDirectory("nube-88nd").toFile()
        val nube = NubeFinta(dir)
        val foto = "Foto$n"; val film = "Film$n"
        File(dir, "$foto/2021/01 2021").mkdirs(); File(dir, "$foto/2021/01 2021/20210105_120000.jpg").writeBytes(ByteArray(10))
        File(dir, film).mkdirs(); File(dir, "$film/v.mp4").writeBytes(ByteArray(10))
        nube.putSmall(com.the151universe.storage.DoveSiGiudica.REMOTE, "{\"sort\":[]}".toByteArray()) // la lista vuota, poi la scelta
        com.the151universe.storage.DoveSiGiudica.metti(Lista.casa, nube, listOf(foto), true) // in «Foto» si giudica, in «Film» no (la lista nel cloud)
        val box = object : CloudDrive by nube {
            override fun uso() = Spazio.Uso(5L shl 40, 4L shl 40)
            override fun pesi(relDir: String, prima: Map<String, Spazio.Peso>) = if (relDir.isEmpty()) mapOf(foto to Spazio.Peso(3L shl 30, 1, 3), film to Spazio.Peso(5L shl 30, 0, 1)) else null
        }
        setContent { Vestito(1f) { Pannello(box, "CLOUD", null, "") } }
        fun ce(t: String) = onAllNodesWithText(t, substring = true).fetchSemanticsNodes().isNotEmpty()

        waitUntil(timeoutMillis = 30_000) { ce("4.00 of 5.00 TiB used") }
        waitUntil(timeoutMillis = 20_000) { ce("1 file · 5 GiB") } // la cartella dove non si giudica: solo file e spazio
        assertTrue(ce("0/1 folder judged"), "in radice si contano solo le cartelle dove si giudica")
        waitUntil(timeoutMillis = 20_000) { ce("3 GiB · 0/1 judged · dates ✓") } // dove si giudica: judged, date e spazio
        assertFalse(ce("5 GiB · 0/1 judged"), "Film senza judged né date")
        javax.imageio.ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", File(System.getProperty("user.dir"), "build/foto-88nd-radice.png").also { it.parentFile.mkdirs() })
        } finally { try { com.the151universe.storage.Index.forget(Lista.casa); com.the151universe.storage.CloudList.forget(Lista.casa) } catch (_: Exception) {} }
    }

    /**
     * #88nd riaperta (13:17, «Projects › … › Covers › Techno»): una cartella profonda FUORI dalla lista, con
     * una data sistemata dentro (una foto arrivata da dove si giudica), non ha «to judge», date da confermare né FIX
     * DATES, e il visore dice il nome del file. La regola di prima (una data accende la cima) qui era rossa.
     */
    @Test fun fuoriDallaListaNienteGiudizioNeDate() = runComposeUiTest { try {
        val n = System.nanoTime() % 100000
        val dir = Files.createTempDirectory("nube-88nd-b").toFile()
        val nube = NubeFinta(dir)
        val rel = "Lavori$n/Arte/Covers/Techno"
        File(dir, rel).mkdirs()
        listOf("aaa.jpg", "bbb.jpg", "ccc.jpg").forEach { File(dir, "$rel/$it").writeBytes(ByteArray(10)) }
        File(dir, "Foto$n").mkdirs()
        nube.putSmall(com.the151universe.storage.DoveSiGiudica.REMOTE, "{\"sort\":[]}".toByteArray()) // la lista vuota, poi la scelta
        com.the151universe.storage.DoveSiGiudica.metti(Lista.casa, nube, listOf("Foto$n"), true)
        Casa.date.metti("cloud:$rel/aaa.jpg", 1_600_000_000_000L, null) // la data sistemata che accendeva tutto
        var dove by androidx.compose.runtime.mutableStateOf("$rel#0")
        setContent { Vestito(1f) { androidx.compose.runtime.key(dove) { Pannello(nube, "CLOUD", null, dove) } } }
        fun ce(t: String) = onAllNodesWithText(t, substring = true).fetchSemanticsNodes().isNotEmpty()
        // il visore sulla foto con la data sistemata: il titolo è il nome, niente «fix date», niente KEEP
        waitUntil(timeoutMillis = 20_000) { onAllNodesWithTag("visore 1 of 3").fetchSemanticsNodes().isNotEmpty() }
        waitForIdle(); Thread.sleep(1500); waitForIdle() // la data arriva dietro: le si dà il tempo di sbagliare
        assertTrue(onAllNodesWithText("aaa.jpg").fetchSemanticsNodes().isNotEmpty(), "il titolo è il nome del file")
        assertFalse(ce("Sep 2020"), "nessuna data per titolo"); assertFalse(ce("fix date"), "nessuna riga «fix date»")
        assertFalse(ce("Date is a guess")); assertFalse(ce("KEEP"), "nessun KEEP fuori dalla lista"); assertFalse(ce("FIX DATE"), "nessun bottone FIX DATE nel visore")
        javax.imageio.ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", File(System.getProperty("user.dir"), "build/foto-88nd-techno-visore.png").also { it.parentFile.mkdirs() })
        // la cartella: niente «to judge», date da confermare, FIX DATES
        dove = rel
        Thread.sleep(4000); waitForIdle(); javax.imageio.ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", File(System.getProperty("user.dir"), "build/foto-88nd-techno-cartella.png"))
        waitUntil(timeoutMillis = 20_000) { onAllNodesWithTag("visore 1 of 3").fetchSemanticsNodes().isEmpty() && (ce("bbb.jpg") || ce("JPG")) } // finti: niente anteprima, il nome
        waitForIdle(); Thread.sleep(1500); waitForIdle() // il contatore arriva dietro
        assertFalse(ce("to judge"), "niente «to judge» fuori dalla lista"); assertFalse(ce("dates to confirm"), "niente date da confermare")
        assertFalse(ce("FIX DATES"), "niente FIX DATES")
        assertTrue(!com.the151universe.storage.pc.Giudice.siGiudica(rel) && com.the151universe.storage.pc.Giudice.siGiudica("Foto$n/2021"))
        javax.imageio.ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", File(System.getProperty("user.dir"), "build/foto-88nd-techno.png").also { it.parentFile.mkdirs() })
        } finally { try { com.the151universe.storage.Index.forget(Lista.casa); com.the151universe.storage.CloudList.forget(Lista.casa) } catch (_: Exception) {} }
    }
}
