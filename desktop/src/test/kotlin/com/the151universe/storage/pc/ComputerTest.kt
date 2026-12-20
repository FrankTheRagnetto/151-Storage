package com.the151universe.storage.pc

import kotlin.test.Test
import kotlin.test.assertEquals

/** Le regole da computer: selezione col mouse e scala dello schermo. */
class ComputerTest {
    private val o = listOf("a", "b", "c", "d", "e")

    @Test fun clicSemplice() = assertEquals(setOf("c"), scegli(o, setOf("a", "b"), "a", "c", ctrl = false, shift = false))
    @Test fun ctrlAggiungeETogle() {
        assertEquals(setOf("a", "c"), scegli(o, setOf("a"), "a", "c", ctrl = true, shift = false))
        assertEquals(setOf("a"), scegli(o, setOf("a", "c"), "a", "c", ctrl = true, shift = false))
    }
    @Test fun maiuscIntervalloAnchePerIndietro() {
        assertEquals(setOf("b", "c", "d"), scegli(o, setOf("b"), "b", "d", ctrl = false, shift = true))
        assertEquals(setOf("b", "c", "d"), scegli(o, setOf("d"), "d", "b", ctrl = false, shift = true))
        assertEquals(setOf("a", "c", "d", "e"), scegli(o, setOf("a"), "c", "e", ctrl = true, shift = true))
    }
    @Test fun scalaDaXft() {
        assertEquals(144f, Scala.daXrdb("Xcursor.size:\t36\nXft.dpi:\t144\nXft.hinting:\t1"))
        assertEquals(null, Scala.daXrdb("Xcursor.size:\t36"))
    }
}
