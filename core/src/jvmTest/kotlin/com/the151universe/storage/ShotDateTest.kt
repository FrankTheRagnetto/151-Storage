package com.the151universe.storage

import java.nio.file.Files
import java.util.Calendar
import kotlin.test.Test
import kotlin.test.assertEquals

/** La regola del Sorter per il mese d'arrivo, ora comune: nome, data dentro il video, data del file; il giorno più vecchio vince. */
class ShotDateTest {
    private fun giorno(t: Long) = Calendar.getInstance().apply { timeInMillis = t }.let { "%04d-%02d-%02d".format(it.get(Calendar.YEAR), it.get(Calendar.MONTH) + 1, it.get(Calendar.DAY_OF_MONTH)) }
    private val adesso = System.currentTimeMillis()

    @Test fun dalNome() = assertEquals("2024-05-31", giorno(ShotDate.of(null, "IMG_20240531_120000.jpg", "image/jpeg", 0, adesso)))
    @Test fun ilWhatsappEIlGiornoDiArrivo() = assertEquals("2026-04-12", giorno(ShotDate.of(null, "IMG-20260412-WA0003.jpg", "image/jpeg", 0, adesso)))
    @Test fun senzaNienteLaDataDelFile() {
        val t = Calendar.getInstance().apply { clear(); set(2021, 2, 3, 10, 0) }.timeInMillis
        assertEquals("2021-03-03", giorno(ShotDate.of(null, "foto.jpg", "image/jpeg", 0, t)))
    }
    @Test fun dentroIlVideo() {
        val dir = Files.createTempDirectory("shot").toFile()
        try {
            val v = java.io.File(dir, "clip.mp4")
            assertEquals(0, ProcessBuilder("ffmpeg", "-nostdin", "-loglevel", "error", "-f", "lavfi", "-i", "color=c=black:s=64x64:d=1",
                "-metadata", "creation_time=2023-07-14T10:00:00Z", v.path).start().waitFor())
            assertEquals("2023-07-14", giorno(ShotDate.of(v.path, v.name, "video/mp4", 0, adesso)))
            assertEquals("Camera/2023/07 2023", ShotDate.fill(Destinazioni.MEDIA, ShotDate.of(v.path, v.name, "video/mp4", 0, adesso)))
        } finally { dir.deleteRecursively() }
    }
}
