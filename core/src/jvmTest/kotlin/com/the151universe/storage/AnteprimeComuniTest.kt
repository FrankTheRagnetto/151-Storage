package com.the151universe.storage

import com.the151universe.storage.sort.CloudFinto
import java.io.File
import kotlin.test.*

/** Le anteprime condivise (punto 4) su un cloud finto fatto al momento: due «apparecchi» che si passano la stessa. */
class AnteprimeComuniTest {
    private val casa = File(System.getProperty("casa.prove") ?: "build/casa-prove", "comuni-" + System.nanoTime()).apply { mkdirs() }
    private val jpg = byteArrayOf(0xFF.toByte(), 0xD8.toByte()) + ByteArray(300) { 7 } + byteArrayOf(0xFF.toByte(), 0xD9.toByte())

    private fun foto(nome: String, data: Long = 1_700_000_000_000): CloudEntry {
        val f = File(casa, nome).apply { parentFile.mkdirs(); writeBytes(ByteArray(5000) { 3 }); setLastModified(data) }
        return CloudEntry(WebDav.encPath(nome).trimEnd('/'), f.name, false, f.length(), f.lastModified() / 1000 * 1000, null, nome)
    }

    @Test fun unoLaFaLAltroLaTrova() {
        val cloud = CloudFinto(casa)
        val e = foto("Photos/2026/IMG_1.jpg")
        AnteprimeComuni.dimentica()
        assertNull(AnteprimeComuni.prendi(cloud, e), "all'inizio lassù non c'è")
        assertTrue(AnteprimeComuni.metti(cloud, e, jpg), "chi l'ha fatta la carica")
        assertTrue(File(casa, AnteprimeComuni.percorso(AnteprimeComuni.nome(e))).isFile)
        assertFalse(AnteprimeComuni.metti(cloud, e, jpg), "mai due volte, mai sopra")
        AnteprimeComuni.dimentica()                                  // un altro apparecchio: elenco letto da capo
        assertContentEquals(jpg, AnteprimeComuni.prendi(cloud, e), "l'altro la trova e non rifà niente")
    }

    /** #tq8m una cartella intera in UNA richiesta: solo le anteprime lassù e intere; la diretta senza leggere il cassetto. */
    @Test fun tanteInUnaRichiesta() {
        val base = CloudFinto(casa)
        var richieste = 0
        val cloud = object : CloudDrive by base {
            override fun readManyInteri(relPaths: List<String>, maxOgni: Int): Map<String, ByteArray> { richieste++; return base.readMany(relPaths) }
        }
        val a = foto("Covers/1. A.png"); val b = foto("Covers/2. B.png"); val c = foto("Covers/10. C.png")
        AnteprimeComuni.dimentica()
        AnteprimeComuni.metti(base, a, jpg); AnteprimeComuni.metti(base, c, jpg)
        val mezza = jpg.copyOf(jpg.size - 2)
        File(casa, AnteprimeComuni.percorso(AnteprimeComuni.nome(c))).writeBytes(mezza)   // caricata a metà
        val prese = AnteprimeComuni.prendiTante(cloud, listOf(a, b, c))
        assertEquals(1, richieste, "una richiesta per tutta la cartella")
        assertEquals(setOf(a), prese.keys, "b non c'è, c è a metà")
        AnteprimeComuni.dimentica()
        assertContentEquals(jpg, AnteprimeComuni.prendi(base, a, diretta = true))
        assertNull(AnteprimeComuni.prendi(base, b, diretta = true))
    }

    @Test fun fileCambiatoNomeNuovo() {
        val cloud = CloudFinto(casa)
        val e = foto("Photos/x.jpg")
        AnteprimeComuni.dimentica()
        AnteprimeComuni.metti(cloud, e, jpg)
        val cambiata = e.copy(size = e.size + 10, mtime = e.mtime + 60_000)
        assertNotEquals(AnteprimeComuni.nome(e), AnteprimeComuni.nome(cambiata))
        assertNull(AnteprimeComuni.prendi(cloud, cambiata), "la foto cambiata lassù non prende l'anteprima vecchia")
    }

    @Test fun rottaOMezzaNonPassa() {
        val cloud = CloudFinto(casa)
        val e = foto("Photos/y.jpg")
        AnteprimeComuni.dimentica()
        assertFalse(AnteprimeComuni.metti(cloud, e, jpg.copyOf(150)), "una caricata a metà non sale")
        // una rotta lassù (scritta a metà da un altro): non si prende, si rifà e si ricarica
        File(casa, AnteprimeComuni.percorso(AnteprimeComuni.nome(e))).apply { parentFile.mkdirs(); writeBytes(jpg.copyOf(200)) }
        AnteprimeComuni.dimentica()
        assertNull(AnteprimeComuni.prendi(cloud, e))
        AnteprimeComuni.rotta(e)
        assertTrue(AnteprimeComuni.metti(cloud, e, jpg))
        AnteprimeComuni.dimentica()
        assertContentEquals(jpg, AnteprimeComuni.prendi(cloud, e))
    }

    @Test fun dataEDurataViaggianoDentro() {
        val con = AnteprimeComuni.conNote(jpg, "2024-05-31 18:58", 183_000)
        assertTrue(AnteprimeComuni.jpeg(con))
        assertEquals("2024-05-31 18:58" to 183_000L, AnteprimeComuni.note(con))
        assertEquals(null to null, AnteprimeComuni.note(jpg), "senza commento: niente")
        // un JPEG vero (con segmenti APP0 prima) resta leggibile e porta la nota
        val vero = java.io.ByteArrayOutputStream().also { javax.imageio.ImageIO.write(java.awt.image.BufferedImage(40, 30, 1), "jpg", it) }.toByteArray()
        val v2 = AnteprimeComuni.conNote(vero, "", 5)
        assertNotNull(javax.imageio.ImageIO.read(v2.inputStream()), "si decodifica ancora")
        assertEquals("" to 5L, AnteprimeComuni.note(v2))
    }

    @Test fun cartellaNascostaFuoriDalleListe() {
        val cloud = CloudFinto(casa)
        val e = foto("Photos/z.jpg")
        AnteprimeComuni.dimentica(); AnteprimeComuni.metti(cloud, e, jpg)
        assertTrue(cloud.list("/", "").none { it.name.startsWith(".") }, "la cartella delle anteprime non si vede nel Cloud")
    }
}
