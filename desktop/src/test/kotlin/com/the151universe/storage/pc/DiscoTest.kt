package com.the151universe.storage.pc

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** «This PC»: le cartelle del PC come un cloud, in una casa finta fatta qui (mai i file dell'utente). */
class DiscoTest {
    @Test fun cercaInTuttoIlPc() {
        val casa = Files.createTempDirectory("cerca").toFile()
        try {
            java.io.File(casa, "Viaggi/Roma").mkdirs(); java.io.File(casa, "Viaggi/Roma/roma1.jpg").writeText("x")
            java.io.File(casa, ".nascosta").mkdirs(); java.io.File(casa, ".nascosta/roma2.jpg").writeText("x")
            java.io.File(casa, "note-ROMA.txt").writeText("x")
            val d = DiscoPc(casa)
            assertEquals(listOf("Roma", "note-ROMA.txt", "roma1.jpg"), d.cerca("roma").map { it.name }.sorted(), "maiuscole uguali, niente cartelle nascoste")
            assertEquals(emptyList(), d.cerca("  "))
            assertEquals("Photo JPG", tipoDi("a.jpg")); assertEquals("Video MP4", tipoDi("b.MP4")); assertEquals("PDF", tipoDi("c.pdf"))
        } finally { casa.deleteRecursively() }
    }

    @Test fun sfogliaRinominaSpostaLeggeUnPezzo() {
        val casa = Files.createTempDirectory("disco").toFile()
        try {
            java.io.File(casa, "Foto").mkdirs(); java.io.File(casa, "b.txt").writeText("0123456789")
            val d = DiscoPc(casa)
            assertEquals(listOf("Foto", "b.txt"), d.list(d.rootRef, "").map { it.name }, "cartelle prima")
            val b = d.list(d.rootRef, "").last()
            assertEquals("2345", d.open(b, 2, 5).readBytes().toString(Charsets.UTF_8))
            val nuovo = d.rename(b, "c.txt")
            assertTrue(nuovo.endsWith("/c.txt")); assertNull(d.info(b.ref))
            val c = d.info(nuovo)!!
            java.io.File(casa, "Foto/c.txt").writeText("x")
            val dest = d.transfer(c, java.io.File(casa, "Foto").path, copy = false)
            assertEquals("c (1).txt", java.io.File(dest).name, "mai sopra un file che c'è")
            val foto = d.info(java.io.File(casa, "Foto").path)!!
            assertTrue(runCatching { d.transfer(foto, java.io.File(casa, "Foto/dentro").path, copy = false) }.isFailure, "una cartella non va dentro se stessa")
        } finally { casa.deleteRecursively() }
    }
}
