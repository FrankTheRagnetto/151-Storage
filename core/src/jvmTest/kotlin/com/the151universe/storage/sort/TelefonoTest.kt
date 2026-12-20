package com.the151universe.storage.sort

import java.io.File
import java.nio.file.Files
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** «Pull from the phone» portato dal Sorter: un telefono finto fatto di cartelle (nessun file dell'utente). */
class TelefonoTest {
    private val casa = File(System.getProperty("casa.prove") ?: System.getProperty("java.io.tmpdir")).also { it.mkdirs() }

    /** Il telefono finto: «mtp:/Finto/Interna/…» = la cartella [radice]. [rompi] = nomi la cui copia fallisce o arriva vuota. */
    private class Finto(val radice: File, val rompi: Map<String, String> = emptyMap()) : Mtp {
        val copiati = mutableListOf<String>()
        private fun f(url: String) = File(radice, url.removePrefix("mtp:/Finto/Interna").trimStart('/'))
        override fun trova() = "mtp:/Finto/Interna" to "Finto"
        override fun ls(url: String) = f(url).list()?.filter { !it.startsWith(".") }?.sorted() ?: emptyList()
        override fun copia(url: String, dest: File): Boolean {
            val s = f(url); copiati += s.name
            when (rompi[s.name]) {
                "fallisce" -> { dest.writeText("mezzo"); return false }
                "vuoto" -> { dest.writeBytes(ByteArray(0)); return true }
            }
            s.copyTo(dest, overwrite = true); dest.setLastModified(s.lastModified()); return true
        }
    }

    private fun scrivi(base: File, rel: String, testo: String = "x", mtime: Long? = null) =
        File(base, rel).apply { parentFile.mkdirs(); writeText(testo); mtime?.let { setLastModified(it) } }

    private fun telefono(): File {
        val t = Files.createTempDirectory(casa.toPath(), "telefono").toFile()
        val ieri = System.currentTimeMillis() - 86_400_000L
        scrivi(t, "DCIM/Camera/IMG_1.jpg", "uno", ieri)
        scrivi(t, "Pictures/IMG_1.jpg", "due", ieri)                     // stesso nome altrove → « (2)»
        scrivi(t, "DCIM/Camera/20200105_101500.mp4", "video")             // data nel nome, file di oggi → da datare
        scrivi(t, "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Stickers/s.webp")  // figurina: saltata
        scrivi(t, "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Images/IMG-W.jpg", "wa", ieri)
        scrivi(t, "Recordings/voce.m4a"); scrivi(t, "Documents/carta.pdf"); scrivi(t, "Download/app.apk")
        scrivi(t, "Music/canzone.mp3")                                    // Music non si guarda
        scrivi(t, "DCIM/Camera/rotta.jpg"); scrivi(t, "DCIM/Camera/vuota.jpg")
        return t
    }

    @Test fun scaricoComeIlSorter() {
        val tel = telefono()
        val base = Files.createTempDirectory(casa.toPath(), "desktop").toFile()
        val dests = Telefono.cartelle(base, LocalDate.of(2026, 8, 24))
        assertEquals("Phone Camera Extraction 24 August 2026", dests.getValue(Telefono.FOTO).name)
        val m = Finto(tel, mapOf("rotta.jpg" to "fallisce", "vuota.jpg" to "vuoto"))
        val s = Scarico(m, dests).also { it.lavora() }
        val foto = dests.getValue(Telefono.FOTO)
        assertEquals("", s.errore)
        assertEquals(setOf("IMG_1.jpg", "IMG_1 (2).jpg", "20200105_101500.mp4", "IMG-W.jpg"), foto.list()!!.toSet(), "niente .part, niente figurine")
        assertEquals("uno", File(foto, "IMG_1.jpg").readText()); assertEquals("due", File(foto, "IMG_1 (2).jpg").readText())
        assertEquals(listOf("voce.m4a"), dests.getValue(Telefono.VOCE).list()!!.toList())
        assertEquals(listOf("carta.pdf"), dests.getValue(Telefono.CARTE).list()!!.toList(), "l'apk non è un documento")
        assertFalse("canzone.mp3" in m.copiati, "Music non si guarda")
        assertEquals(setOf("rotta.jpg", "vuota.jpg"), s.falliti.toSet(), "chi non arriva si dice")
        assertEquals(6, s.presi)
        assertEquals(listOf("20200105_101500.mp4"), s.daDatare.map { it.first.name }, "le date si chiedono, non si cambiano")
        assertTrue(File(foto, "20200105_101500.mp4").lastModified() > System.currentTimeMillis() - 3_600_000, "data non toccata da sola")
        // il telefono è intatto
        assertTrue(File(tel, "DCIM/Camera/IMG_1.jpg").exists() && File(tel, "DCIM/Camera/rotta.jpg").exists())

        // di nuovo (cavo staccato a metà): il già arrivato si salta, i falliti si riprovano
        val m2 = Finto(tel)
        val s2 = Scarico(m2, dests).also { it.lavora() }
        assertEquals(2, s2.presi); assertEquals(6, s2.saltati); assertEquals(emptyList(), s2.falliti)
        assertEquals(setOf("rotta.jpg", "vuota.jpg"), m2.copiati.toSet())
    }

    @Test fun dateSoloColSiEGiornalePrima() {
        val tel = telefono()
        val base = Files.createTempDirectory(casa.toPath(), "desktop").toFile()
        val s = Scarico(Finto(tel), Telefono.cartelle(base)).also { it.lavora() }
        val (f, cartella) = s.daDatare.single()
        assertTrue(Telefono.sistemaData(f, cartella))
        assertEquals(LocalDate.of(2020, 1, 5), Date.giorno(f.lastModified()))
        val riga = Giornale(cartella).righe().single()
        assertEquals("telefono", riga.getString("gesto")); assertFalse(riga.has("giro"))

        // giornale che non si scrive → niente toccato
        val g = Files.createTempDirectory(casa.toPath(), "chiusa").toFile()
        val v = scrivi(g, "20190302_080000.mp4", "v")
        val prima = v.lastModified()
        File(g, Smista.GIORNALE).mkdirs(); File(g, Smista.GIORNALE + "/dentro").writeText("x")   // al posto del giornale una cartella piena: non si scrive
        assertFalse(Telefono.sistemaData(v, g)); assertEquals(prima, v.lastModified())
    }

    @Test fun telefonoNonVisto() {
        val nessuno = object : Mtp {
            override fun trova(): Pair<String, String>? = null
            override fun ls(url: String) = emptyList<String>()
            override fun copia(url: String, dest: File) = false
        }
        val base = Files.createTempDirectory(casa.toPath(), "desktop").toFile()
        val s = Scarico(nessuno, Telefono.cartelle(base)).also { it.lavora() }
        assertTrue(s.errore.startsWith("I cannot see the phone")); assertEquals(0, base.list()!!.size, "nessuna cartella vuota")
    }
}
