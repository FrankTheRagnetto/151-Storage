package com.the151universe.storage.pc

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** la curva del movimento non lancia mai (la vecchia CubicBezierEasing(0,0,.33,1) moriva a 0.99997…). */
class CurvaTest {
    @Test fun ogniPuntoHaUnValore() {
        var prima = -1f
        var i = 0
        while (i <= 1_000_000) {
            val v = Moto.curva.transform(i / 1_000_000f)
            assertTrue(v >= prima && v in 0f..1f, "monotona e dentro 0..1 a ${i / 1_000_000f}")
            prima = v; i++
        }
        for (x in listOf(0.9999422f, 0.9999785f, 1f, 1.0000001f, -0.0000001f)) Moto.curva.transform(x)
        assertEquals(0f, Moto.curva.transform(0f)); assertEquals(1f, Moto.curva.transform(1f))
    }
}
