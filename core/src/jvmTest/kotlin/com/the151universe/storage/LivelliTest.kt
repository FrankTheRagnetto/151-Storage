package com.the151universe.storage

import com.the151universe.storage.Livelli.Livello
import kotlin.test.Test
import kotlin.test.assertEquals

/** il livello di una cartella e le sottocartelle sempre A–Z. */
class LivelliTest {
    @Test fun ilLivello() {
        assertEquals(Livello.CARTELLE, Livelli.di(12, 0, 0), "Camera: solo anni")
        assertEquals(Livello.FOTO, Livelli.di(3, 200, 1), "un mese con qualche sottocartella")
        assertEquals(Livello.FOTO, Livelli.di(0, 1, 1))
        assertEquals(Livello.ALTRO, Livelli.di(2, 1, 5), "documenti")
        assertEquals(Livello.ALTRO, Livelli.di(0, 0, 0), "vuota")
        val v = listOf("2019/", "2021/", "a.jpg", "b.mp4", "c.pdf")
        assertEquals(Livello.FOTO, Livelli.di(v, { it.endsWith("/") }, { it.endsWith(".jpg") || it.endsWith(".mp4") }))
    }

    @Test fun cartelleSempreANomeIFileComeScelto() {
        val v = listOf("b.jpg", "2021", "a.jpg", "2019", "Zeta", "alfa")
        val giu = Comparator<String> { x, y -> y.compareTo(x) }
        assertEquals(listOf("2019", "2021", "alfa", "Zeta", "b.jpg", "a.jpg"), Livelli.ordina(v, { !it.contains('.') }, { it }, giu))
    }
}
