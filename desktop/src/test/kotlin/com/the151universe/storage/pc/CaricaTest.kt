package com.the151universe.storage.pc

import com.the151universe.storage.CloudDrive
import com.the151universe.storage.CloudEntry
import com.the151universe.storage.UploadResult
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Caricare dal PC: foto nel mese di scatto, documenti da smistare, cartelle intere, dentro la cartella aperta; doppioni saltati. */
class CaricaTest {
    private class Finto : CloudDrive {
        val arrivati: MutableList<String> = java.util.Collections.synchronizedList(mutableListOf())
        override val label = "finto"; override val rootRef = "/"
        override fun list(dirRef: String, dirPath: String) = emptyList<CloudEntry>()
        override fun resolveDir(relPath: String, create: Boolean): String? = if (create || relPath == "Camera" || relPath == "Documents/To Sort") relPath else null
        override fun upload(dirRef: String, name: String, size: Long, open: () -> InputStream, progress: (Long) -> Unit, cancelled: () -> Boolean, mtime: Long): UploadResult {
            val k = "$dirRef/$name"
            synchronized(arrivati) { if (k in arrivati) return UploadResult.Skipped(name) }
            open().use { it.readBytes() }; arrivati += k; return UploadResult.Done(name)
        }
        override fun open(entry: CloudEntry, start: Long, end: Long): InputStream = ByteArrayInputStream(ByteArray(0))
        override fun streamUri(entry: CloudEntry): Pair<String, Map<String, String>>? = null
        override fun check(): String? = null
        override fun rename(e: CloudEntry, newName: String) = ""
        override fun transfer(e: CloudEntry, destDir: String, copy: Boolean) = ""
        override fun readSmall(relPath: String): ByteArray? = null
        override fun putSmall(relPath: String, bytes: ByteArray) {}
        override fun moveTo(e: CloudEntry, destDir: String, name: String) {}
        override fun deletePath(relPath: String, isDir: Boolean) {}
    }

    private fun aspetta() { val t0 = System.currentTimeMillis(); Thread.sleep(50); while (Carica.inCorso() && System.currentTimeMillis() - t0 < 10_000) Thread.sleep(20) }

    @Test fun ognunoAlSuoPosto() {
        assertTrue(Casa.dati.path.contains("casa-prove"), "le prove non toccano la casa vera: ${Casa.dati}")
        val dir = Files.createTempDirectory("carica").toFile()
        try {
            val foto = java.io.File(dir, "IMG_20240531_120000.jpg").apply { writeText("x") }
            val doc = java.io.File(dir, "fattura.pdf").apply { writeText("y") }
            val cart = java.io.File(dir, "Viaggio").apply { mkdirs(); java.io.File(this, "sub").mkdirs(); java.io.File(this, "sub/a.txt").writeText("z") }
            val d = Finto()
            assertEquals(3, Carica.aggiungi(d, listOf(foto, doc, cart), null)); aspetta()
            assertEquals(setOf("Camera/2024/05 2024/IMG_20240531_120000.jpg", "Documents/To Sort/fattura.pdf", "Documents/To Sort/Viaggio/sub/a.txt"), d.arrivati.toSet())
            Carica.aggiungi(d, listOf(foto), null); aspetta()
            assertEquals(3, d.arrivati.size, "già lassù: saltato")
            assertTrue(Carica.riga!!.contains("already in the cloud"))
            Carica.aggiungi(d, listOf(doc), "Lavori/2026"); aspetta()
            assertTrue("Lavori/2026/fattura.pdf" in d.arrivati, "dentro la cartella aperta")
            // «Already in the cloud» come il telefono: segnato dopo il caricamento, non più se il file cambia
            assertTrue(Caricati.ha(foto) && Caricati.ha(doc))
            foto.writeText("cambiata, più lunga"); assertTrue(!Caricati.ha(foto))
        } finally { dir.deleteRecursively() }
    }

    @Test fun fallitiSiRiprovanoOSiTolgono() {
        val dir = Files.createTempDirectory("riprova").toFile()
        try {
            val f = java.io.File(dir, "rotto.pdf").apply { writeText("x") }
            var rompi = true
            val d = object : CloudDrive by Finto() {
                override fun upload(dirRef: String, name: String, size: Long, open: () -> InputStream, progress: (Long) -> Unit, cancelled: () -> Boolean, mtime: Long) =
                    if (rompi) UploadResult.Failed("no network", true) else UploadResult.Done(name)
            }
            Carica.aggiungi(d, listOf(f), null); aspetta()
            assertEquals(listOf("failed"), Carica.lavori().filter { it.first == "rotto.pdf" }.map { it.second })
            rompi = false; Carica.riprova(d); aspetta()
            assertTrue(Carica.lavori().none { it.first == "rotto.pdf" }, "riprovato e arrivato")
            rompi = true; Carica.aggiungi(d, listOf(f.apply { writeText("di nuovo") }), null); aspetta()
            Carica.pulisci(); assertTrue(Carica.lavori().none { it.second == "failed" })
        } finally { dir.deleteRecursively() }
    }

    @Test fun dopoIlCaricamentoNelCestinoDelPc() {
        val dir = java.io.File(System.getenv("XDG_DATA_HOME"), "dopo-" + System.nanoTime()).apply { mkdirs() }
        val f = java.io.File(dir, "IMG_20240101_100000.jpg").apply { writeText("x") }
        val g = java.io.File(dir, "tieni.pdf").apply { writeText("y") }
        val d = Finto()
        Carica.aggiungi(d, listOf(f), "Scelta/Qui", dopo = true); aspetta()
        assertTrue("Scelta/Qui/IMG_20240101_100000.jpg" in d.arrivati, "nella cartella scelta")
        assertTrue(!f.exists(), "arrivato: il file del PC va nel cestino")
        Carica.aggiungi(d, listOf(g), null); aspetta()
        assertTrue(g.exists(), "senza la spunta resta")
    }
    /** tre insieme (prima uno alla volta), ognuno una volta sola; e giù tre insieme, nomi liberi diversi. */
    @Test fun treInsiemeSuEGiu() {
        val dir = Files.createTempDirectory("insieme").toFile()
        try {
            val files = (1..6).map { java.io.File(dir, "doc$it.pdf").apply { writeText("x$it") } }
            val ora = java.util.concurrent.atomic.AtomicInteger(); var max = 0
            val base = Finto()
            fun lento() { val n = ora.incrementAndGet(); synchronized(this) { max = maxOf(max, n) }; Thread.sleep(250); ora.decrementAndGet() }
            val d = object : CloudDrive by base {
                override fun upload(dirRef: String, name: String, size: Long, open: () -> InputStream, progress: (Long) -> Unit, cancelled: () -> Boolean, mtime: Long): UploadResult {
                    lento(); return base.upload(dirRef, name, size, open, progress, cancelled, mtime)
                }
                override fun open(entry: CloudEntry, start: Long, end: Long): InputStream { lento(); return ByteArrayInputStream(entry.name.toByteArray()) }
            }
            Carica.aggiungi(d, files, "Insieme"); aspetta()
            assertEquals(6, base.arrivati.size, "ognuno una volta: ${base.arrivati}")
            assertTrue(max > 1 && max == Carica.INSIEME, "salgono ${Carica.INSIEME} insieme, visti $max")
            max = 0
            val voci = listOf("a.jpg", "a.jpg", "b.jpg", "a.jpg").map { CloudEntry("/x/$it", it, false, it.length.toLong(), 1_700_000_000_000L, null, "x/$it") }
            val giu = java.io.File(dir, "giu").apply { mkdirs() }
            val (ok, err) = com.the151universe.storage.Scarica.inCartella(d, voci, giu, Carica.INSIEME)
            assertEquals(4 to null, ok to err)
            assertEquals(setOf("a.jpg", "a (1).jpg", "a (2).jpg", "b.jpg"), giu.list()!!.toSet())
            assertTrue(max > 1 && max == Carica.INSIEME, "scendono ${Carica.INSIEME} insieme, visti $max")
        } finally { dir.deleteRecursively() }
    }
}