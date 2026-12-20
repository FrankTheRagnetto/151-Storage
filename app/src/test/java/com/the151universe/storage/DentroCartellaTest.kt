package com.the151universe.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** le risorse accanto a un documento (DocServer.relative) non escono mai dalla sua cartella. */
class DentroCartellaTest {
    @Test fun risaliteRifiutateFileDentroServito() {
        val tmp = Files.createTempDirectory("sg06").toFile()
        try {
            val doc = File(tmp, "box/docs").apply { mkdirs() }
            File(doc, "img").mkdirs()
            val dentro = File(doc, "img/a.png").apply { writeText("x") }
            File(tmp, "box/segreto.txt").writeText("s")
            File(tmp, "docs-gemella").mkdirs(); File(tmp, "docs-gemella/x.txt").writeText("g")

            assertEquals(dentro.canonicalFile, dentroCartella(doc, listOf("img", "a.png")))
            assertEquals(dentro.canonicalFile, dentroCartella(doc, listOf("img", "..", "img", "a.png"))) // resta dentro: va bene
            assertNull(dentroCartella(doc, listOf("..", "..")))
            assertNull(dentroCartella(doc, listOf("..", "segreto.txt")))
            assertNull(dentroCartella(doc, listOf("..", "..", "..", "..", "..", "etc", "passwd")))
            assertNull(dentroCartella(File(tmp, "docs"), listOf("..", "docs-gemella", "x.txt"))) // prefisso simile, cartella diversa
            // un collegamento simbolico che porta fuori
            try {
                Files.createSymbolicLink(File(doc, "via").toPath(), File(tmp, "box").toPath())
                assertNull(dentroCartella(doc, listOf("via", "segreto.txt")))
            } catch (_: UnsupportedOperationException) {}
        } finally { tmp.deleteRecursively() }
    }
}
