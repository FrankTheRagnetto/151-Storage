package com.the151universe.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** girato il telefono, Indietro nel Cloud ritrova la cartella di prima invece della radice. */
class PilaCloudTest {
    @Test fun andataERitorno() {
        val pila = listOf("/" to "", "/Camera/" to "Camera", "/Camera/2021/" to "Camera/2021", "v:random" to "Random")
        assertEquals(pila, pilaDaRighe(pila.map { pilaRiga(it.first, it.second) }))
    }

    @Test fun righeRotteNienteMezzePile() {
        assertTrue(pilaDaRighe(emptyList()).isEmpty())
        assertTrue(pilaDaRighe(listOf("/Camera/\tCamera")).isEmpty()) // senza radice
        assertTrue(pilaDaRighe(listOf("/\t", "rotta")).isEmpty())
    }
}
