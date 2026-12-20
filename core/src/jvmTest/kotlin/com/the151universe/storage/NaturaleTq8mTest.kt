package com.the151universe.storage

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** l'A–Z naturale e le cartelle numerate, una regola PC e telefono. */
class NaturaleTq8mTest {
    @Test fun numeriComeNumeri() {
        val nomi = listOf("10. Ten.png", "2. Two.png", "1.1. One bis.jpg", "1. One.png", "0. Intro.png", "9. Nine.png", "3.2. Three b.jpg", "3. Three.png", "Zeta.png", "alpha.png")
        assertEquals(listOf("0. Intro.png", "1. One.png", "1.1. One bis.jpg", "2. Two.png", "3. Three.png", "3.2. Three b.jpg", "9. Nine.png", "10. Ten.png", "alpha.png", "Zeta.png"),
            nomi.sortedWith(Livelli.perNome { it }))
    }

    @Test fun maiuscoleZeriEStabile() {
        assertTrue(Livelli.naturale("img_2", "IMG_10") < 0)
        assertTrue(Livelli.naturale("track 007", "track 7") != 0)           // stesso numero: deciso, mai pari
        assertTrue(Livelli.naturale("a", "a1") < 0)
        assertEquals(0, Livelli.naturale("same", "same"))
        assertTrue(Livelli.naturale("Song", "song") != 0)
    }

    @Test fun cartelleNumerate() {
        assertTrue(Livelli.numerati(listOf("0. A.png", "1. B.png", "1.1. C.jpg", "2. D.png")))
        assertTrue(Livelli.numerati(listOf("01 - Intro.mp3", "02 - Song.mp3", "cover.jpg", "03 - End.mp3")))
        assertFalse(Livelli.numerati(listOf("IMG_0001.JPG", "IMG_0002.JPG")))
        assertFalse(Livelli.numerati(listOf("2021-07-01 12.00.00.jpg", "2021-07-02 08.00.00.jpg")))
        assertFalse(Livelli.numerati(listOf("01-07-2021 mare.jpg", "02-07-2021 mare.jpg")))
        assertFalse(Livelli.numerati(listOf("20210701_120000.jpg", "20210702_080000.jpg")))
        assertFalse(Livelli.numerati(listOf("1. Solo.png")))
        // una cartella di cartelle numerate e un file sciolto (le copertine: «0. Levels» … «6. Unique», «Special», un PNG)
        assertTrue(Livelli.numerati(listOf("0. L", "1. E", "2. V", "3. R", "4. A", "5. G", "6. U", "Special", "Cover.png")))
        assertEquals(Livelli.NAME, Livelli.baseCloud(Livelli.Livello.FOTO, listOf("1. A.png", "2. B.png")))
        assertEquals(Livelli.OLDEST, Livelli.baseCloud(Livelli.Livello.FOTO, listOf("IMG_1.JPG", "IMG_2.JPG")))
    }

    @Test fun aZNelCloudNonInMedia() {
        assertTrue(Livelli.NAME in Livelli.scelteCloud(Livelli.Livello.FOTO))
        assertFalse(Livelli.NAME in Livelli.scelte(Livelli.Livello.FOTO))
    }
}
