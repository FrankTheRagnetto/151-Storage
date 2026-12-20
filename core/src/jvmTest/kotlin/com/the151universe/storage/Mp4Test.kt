package com.the151universe.storage

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** la durata dei video del cloud dalle sole intestazioni, coi file fatti come le Canon e i .MOV dell'iPhone a pezzi. */
class Mp4Test {
    private fun box(tipo: String, corpo: ByteArray): ByteArray =
        ByteBuffer.allocate(8 + corpo.size).putInt(8 + corpo.size).put(tipo.toByteArray(Charsets.ISO_8859_1)).put(corpo).array()

    private fun mvhd0(scala: Int, conto: Int, creazione: Int = 3_700_000_000.toInt()) =
        box("mvhd", ByteBuffer.allocate(100).putInt(0).putInt(creazione).putInt(creazione).putInt(scala).putInt(conto).array())

    private fun mvhd1(scala: Int, conto: Long) =
        box("mvhd", ByteBuffer.allocate(112).putInt(0x01000000).putLong(3_700_000_000L).putLong(3_700_000_000L).putInt(scala).putLong(conto).array())

    private fun file(vararg pezzi: ByteArray) = ByteArrayOutputStream().apply { pezzi.forEach { write(it) } }.toByteArray()

    /** Legge come il cloud: conta le richieste. */
    private class Lettore(val f: ByteArray) {
        var richieste = 0
        fun at(pos: Long, len: Int): ByteArray { richieste++; return f.copyOfRange(pos.toInt(), minOf(f.size, pos.toInt() + len)) }
    }

    private val ftyp = box("ftyp", ByteArray(12))

    @Test fun canonAnteprimaPrimaDiMvhd() {
        // MVI_….MP4 misurato sul cloud: moov[uuid 65626, udta 2056, mvhd, trak, trak, free]
        val moov = box("moov", file(box("uuid", ByteArray(65618)), box("udta", ByteArray(2048)), mvhd0(1000, 61_440), box("trak", ByteArray(500))))
        val f = file(ftyp, moov, box("mdat", ByteArray(4000)))
        val l = Lettore(f)
        assertEquals(61_440L, Mp4.mvhd(f.size.toLong(), l::at)?.durataMs)
        assertTrue(l.richieste <= 8, "poche richieste: ${l.richieste}")
    }

    @Test fun iphoneAPezziMoovInFondo() {
        // IMG_….MOV misurato: wide+mdat ripetuti, 494 salti prima di moov, moov ultima scatola
        val pezzi = (1..300).flatMap { listOf(box("wide", ByteArray(0)), box("mdat", ByteArray(64))) }.toTypedArray()
        val f = file(ftyp, *pezzi, box("moov", file(mvhd1(600, 600L * 95))))
        val l = Lettore(f)
        assertEquals(95_000L, Mp4.mvhd(f.size.toLong(), l::at)?.durataMs)
        assertTrue(l.richieste <= 60, "la coda evita i 600 salti: ${l.richieste}")
    }

    @Test fun aPezziSenzaMoovInFondoCamminaLoStesso() {
        // moov prima di un ultimo «free»: la coda non la prende, il cammino sì
        val pezzi = (1..100).flatMap { listOf(box("wide", ByteArray(0)), box("mdat", ByteArray(64))) }.toTypedArray()
        val f = file(ftyp, *pezzi, box("moov", file(mvhd0(1000, 7_000))), box("free", ByteArray(32)))
        assertEquals(7_000L, Mp4.mvhd(f.size.toLong(), Lettore(f)::at)?.durataMs)
    }

    @Test fun normaleEZero() {
        val f = file(ftyp, box("moov", file(mvhd0(90_000, 90_000 * 12))), box("mdat", ByteArray(100)))
        val m = Mp4.mvhd(f.size.toLong(), Lettore(f)::at)
        assertEquals(12_000L, m?.durataMs); assertEquals(3_700_000_000L, m?.creazione)
        val z = file(ftyp, box("mdat", ByteArray(10)), box("moov", file(mvhd0(1000, 0))))
        assertNull(Mp4.mvhd(z.size.toLong(), Lettore(z)::at)?.durataMs)
        val rotto = file(ftyp, ByteBuffer.allocate(8).putInt(3).put("junk".toByteArray()).array())
        assertNull(Mp4.mvhd(rotto.size.toLong(), Lettore(rotto)::at))
    }
}
