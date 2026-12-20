package com.the151universe.storage

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/** Una foto spostata: fuori da Camera/ esce dalle foto, l'anteprima la segue. Dati finti fatti qui. */
class SpostatoTest {
    private val ctx = TestCtx(File(System.getProperty("java.io.tmpdir"), "spostato-test-" + System.nanoTime() + "/files"))

    // spostate fuori dalle foto, restavano in Random / Un giorno a caso
    @Test fun spostataFuoriEsceDalleFoto() {
        assertEquals(false, Index.staysInPhotos("Camera/2025/03 2025/v.MOV", "Altro/v.MOV"))
        assertEquals(false, Index.staysInPhotos("active/Camera/x/v.MOV", "active/Altro/v.MOV"))
        assertEquals(true, Index.staysInPhotos("Camera/2025/v.MOV", "Camera/2024/v.MOV"))
        assertEquals(true, Index.staysInPhotos("Camera/2025/v.MOV", "Camera/2025/v.MOV"))
        // cloud senza Camera: tutto resta fra le foto
        assertEquals(true, Index.staysInPhotos("Foto/v.JPG", "Viaggi/v.JPG"))
    }

    // dopo lo spostamento, 27 video neri nella cartella nuova: l'anteprima segue il file
    @Test fun lAnteprimaSegueIlFile() {
        val from = CloudThumbs.fileFor(ctx, "Camera/2026/03 2026/v.MOV"); from.parentFile!!.mkdirs(); from.writeText("jpg")
        CloudThumbs.follow(ctx, "Camera/2026/03 2026/v.MOV", "Altro/2025-26/v.MOV")
        assertEquals("jpg", CloudThumbs.fileFor(ctx, "Altro/2025-26/v.MOV").readText())
        assertEquals(false, from.isFile)
    }
}
