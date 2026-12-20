package com.the151universe.storage.pc

import com.the151universe.storage.AnteprimeComuni
import com.the151universe.storage.WebDav
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * Il travaso: le anteprime condivise lassù scendono sul disco del PC da sole, senza che una cella le chieda.
 * Cloud finto ([NubeFinta]) nella casa delle prove; la cache del PC è quella finta dei test (XDG_CACHE_HOME).
 */
class TravasoTest {

    private fun jpg(): ByteArray {
        val s = org.jetbrains.skia.Surface.makeRasterN32Premul(6, 6)
        s.canvas.clear(0xFF3366AA.toInt())
        return s.makeImageSnapshot().encodeToData(org.jetbrains.skia.EncodedImageFormat.JPEG, 85)!!.bytes
    }

    @Test fun condivisaScendeDaSola() {
        val dir = Files.createTempDirectory("nube-travaso").toFile()
        try {
            val nube = NubeFinta(dir)
            val bytes = jpg()
            File(dir, "a/f.jpg").apply { parentFile.mkdirs(); writeBytes(bytes) }
            val e = nube.info(WebDav.encPath("a/f.jpg").trimEnd('/'))!!
            // l'anteprima che «un telefono» ha già caricato lassù, con la data di scatto nel commento
            val nome = AnteprimeComuni.nome(e)
            File(dir, AnteprimeComuni.percorso(nome)).apply { parentFile.mkdirs(); writeBytes(AnteprimeComuni.conNote(bytes, "2020-05-05", null)) }
            AnteprimeComuni.dimentica()
            val f = File(Anteprime.cartella, Anteprime.chiave(e) + ".jpg")
            f.delete()
            Anteprime.portaCondivise(nube, listOf(e))
            val fine = System.currentTimeMillis() + 10_000
            while (!f.isFile && System.currentTimeMillis() < fine) Thread.sleep(50)
            assertTrue("l'anteprima condivisa non è scesa nella cache del PC", f.isFile)
            // è proprio quella lassù (stessi byte, col commento)
            assertEquals(File(dir, AnteprimeComuni.percorso(nome)).length(), f.length())
        } finally { dir.deleteRecursively() }
    }

    @Test fun senzaCondivisaNonScaricaIlFile() {
        val dir = Files.createTempDirectory("nube-travaso2").toFile()
        try {
            val nube = NubeFinta(dir)
            File(dir, "b/g.jpg").apply { parentFile.mkdirs(); writeBytes(jpg()) }
            val e = nube.info(WebDav.encPath("b/g.jpg").trimEnd('/'))!!
            AnteprimeComuni.dimentica()
            val f = File(Anteprime.cartella, Anteprime.chiave(e) + ".jpg")
            f.delete()
            Anteprime.portaCondivise(nube, listOf(e))
            Thread.sleep(1500)
            // lassù non c'è: il travaso NON la fabbrica (resta al giro delle celle, che ha la priorità giusta)
            assertTrue("il travaso ha fabbricato un'anteprima che non era lassù", !f.isFile)
        } finally { dir.deleteRecursively() }
    }
}
