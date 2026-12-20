package com.the151universe.storage

import java.nio.file.Files
import java.util.TimeZone
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * «Oldest» deve mettere le foto in fila per la data vera; prima le date lette dentro valevano solo il
 * giorno (mezzogiorno finto) e nello stesso giorno le foto si spargevano, le simili lontane. Dati inventati qui.
 * Ogni test era ROSSO sul codice di prima (vedi il log del 10/12).
 */
class Sj8zTest {
    private var tz: TimeZone? = null
    @BeforeTest fun fuso() { tz = TimeZone.getDefault(); TimeZone.setDefault(TimeZone.getTimeZone("Europe/Rome")) }
    @AfterTest fun via() { tz?.let { TimeZone.setDefault(it) } }

    private fun ms(s: String) = java.time.LocalDateTime.parse(s).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()

    @Test fun laListaTieneAncheLOra() {
        assertEquals("2024-12-19T18:10:19", CloudList.ymdOra("2024:12:19 18:10:19"))
        assertEquals("2024-12-19", CloudList.ymdOra("2024:12:19 00:00:00"), "00:00:00 = chi non sa l'ora: solo il giorno")
        assertEquals("2024-12-19", CloudList.ymdOra("2024:12:19"))
        assertEquals("2024-12-19T18:10:19", CloudList.exifDateDi(listOf(null, "2024:12:19 18:10:19")))
        val qt = "xx com.apple.quicktime.creationdate 2024-05-31T18:58:29-0400 yy".toByteArray()
        assertEquals("2024-05-31T18:58:29", CloudList.qtDate(qt), "l'ora dell'orologio di dove si girava, come l'EXIF")
        assertEquals("2024-12-19T18:10:19", LeggeData.momentoTesto(ms("2024-12-19T18:10:19")))
        assertEquals(ms("2024-12-19T18:10:19") to true, LeggeData.dentroDaTesto("2024-12-19T18:10:19"))
        assertEquals(ms("2024-12-19T12:00:00") to false, LeggeData.dentroDaTesto("2024-12-19"))
    }

    @Test fun ilGiornoDentroPrendeLOraDelNomeDelloStessoGiorno() {
        val nome = LeggeData.nome("20241209_190908248_iOS.heic")!!
        val giorno = ms("2024-12-09T12:00:00")
        val el = LeggeData.elegge(null, giorno, nome, null, ms("2024-12-14T18:00:00"), dentroSoloGiorno = true)!!
        assertEquals(ms("2024-12-09T20:09:08"), el.ms); assertEquals(LeggeData.Fonte.DENTRO, el.fonte); assertTrue(el.oraVera)
        // un altro giorno nel nome: vince il giorno dentro, senza ora
        val altro = LeggeData.elegge(null, ms("2024-12-08T12:00:00"), nome, null, 0L, dentroSoloGiorno = true)!!
        assertEquals(ms("2024-12-08T12:00:00"), altro.ms)
    }

    @Test fun lOraVinceIlSoloGiornoMaNonIlContrario() {
        val ctx = CasaDati(Files.createTempDirectory("sj8z").toFile())
        val p = "sj8z-a/12 2024/IMG_9001.HEIC"
        CloudList.notaDentro(ctx, p, 100, "2024-12-09")
        CloudList.notaDentro(ctx, p, 100, "2024-12-09T20:09:30")
        assertEquals("2024-12-09T20:09:30", CloudList.embedded(ctx, p, 100))
        // una copertina vecchia (solo il giorno nel suo commento) non toglie l'ora
        CloudList.note(ctx, CloudEntry(p, "IMG_9001.HEIC", false, 100, 0, null, p), "2024-12-09")
        assertEquals("2024-12-09T20:09:30", CloudList.embedded(ctx, p, 100))
        // un altro giorno con l'ora non scavalca il giorno già saputo (lettori diversi: si tiene il primo)
        val q = "sj8z-a/12 2024/IMG_9002.HEIC"
        CloudList.notaDentro(ctx, q, 100, "2024-12-09")
        CloudList.notaDentro(ctx, q, 100, "2024-12-10T01:00:00")
        assertEquals("2024-12-09", CloudList.embedded(ctx, q, 100))
    }

    /** Il difetto visto dall'utente: una raffica del 9/12 caricata il 14/12, metà con l'ora dentro e metà col solo giorno. */
    @Test fun oldestInFilaVeraNelloStessoGiorno() {
        val ctx = CasaDati(Files.createTempDirectory("sj8z").toFile())
        val dir = "sj8z-b/12 2024/"
        val caricata = ms("2024-12-14T18:00:00")
        fun e(n: String, dentro: String): CloudEntry {
            CloudList.notaDentro(ctx, dir + n, 100, dentro)
            return CloudEntry(dir + n, n, false, 100, caricata, null, dir + n)
        }
        val v = listOf(
            e("IMG_0001.HEIC", "2024-12-09T20:09:30"),
            e("20241209_190908248_iOS.heic", "2024-12-09"),
            e("IMG_0002.HEIC", "2024-12-09T08:00:00"),
            e("IMG_0003.HEIC", "2024-12-09T20:10:00"),
            e("IMG_0004.JPG", "2024-12-09T12:30:00"),
        )
        val oldest = v.sortedWith(compareBy<CloudEntry> { CloudList.dataOrdine(ctx, it) }.thenBy { it.name.lowercase() }).map { it.name }
        assertEquals(listOf("IMG_0002.HEIC", "IMG_0004.JPG", "20241209_190908248_iOS.heic", "IMG_0001.HEIC", "IMG_0003.HEIC"), oldest)
        // e il giorno mostrato resta quello vero per tutte
        assertTrue(v.all { CloudList.eletta(ctx, it)!!.let { el -> LeggeData.giorno(el.ms) == "2024-12-09" } })
    }
}
