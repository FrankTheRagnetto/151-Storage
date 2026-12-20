package com.the151universe.storage.pc

import kotlin.test.Test
import kotlin.test.assertEquals

/** ‹ giorno › di «On this day» e «Random day»: come il telefono, anche attraverso fine anno e 29 febbraio. */
class GiorniTest {
    @Test fun nome() = assertEquals("31 MAY", Speciali.giorno("05-31"))
    @Test fun avantiEIndietro() {
        assertEquals("01-01", Speciali.sposta("12-31", 1))
        assertEquals("12-31", Speciali.sposta("01-01", -1))
        assertEquals("02-29", Speciali.sposta("03-01", -1))
    }
    @Test fun funzioniColNomeDelTelefono() = assertEquals(listOf("WHOLE LIBRARY", "RANDOM", "RANDOM DAY", "ON THIS DAY", "DUPLICATES", "SIMILAR"), Speciali.FUNZIONI.map { it.second }) // #cl12 Whole library anche sul PC
}

class DurataTest {
    @Test fun daFfmpeg() {
        assertEquals(180_040L, durataDa("  Duration: 00:03:00.04, start: 0.000000, bitrate: 1 kb/s"))
        assertEquals(null, durataDa("Duration: N/A, bitrate: N/A"))
        assertEquals("3:00", durataTesto(180_040)); assertEquals("1:02:05", durataTesto(3_725_000)); assertEquals("0:07", durataTesto(7_400))
    }
}
