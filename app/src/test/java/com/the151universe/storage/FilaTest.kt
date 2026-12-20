package com.the151universe.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** la fila delle funzioni del Cloud = tutte, Trash compreso, ognuna con la sua icona e il suo nome. */
class FilaTest {
    @Test fun tutteInUnaFila() {
        assertEquals(listOf("v:all", "v:random", "v:randomday", "v:today", "v:dups", "v:similar", "v:trash"), Fila.icone(true, true, true))
    }
    @Test fun ilCestinoCeSempre() {
        assertEquals(listOf("v:trash"), Fila.icone(false, false, false))
    }
    @Test fun iconeTutteDiverse() {
        val f = Fila.icone(true, true, true)
        assertEquals(f.size, f.map { Fila.icona(it) }.toSet().size)
        assertEquals(f.size, f.map { Fila.nome(it) }.toSet().size)
        assertTrue(f.size <= 7) // 7 quadrati da 44 dp in 360 dp: una riga sola anche sul telefono più stretto
    }
}
