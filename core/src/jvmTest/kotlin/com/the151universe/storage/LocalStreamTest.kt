package com.the151universe.storage

import java.io.ByteArrayInputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * #rd02 — il piccolo server dei video: le corsie partono già a [LocalStream.uriFor] (testa e coda insieme, mentre il
 * lettore si avvia) e DUE file vivono insieme (prima ogni richiesta chiudeva le corsie di tutti gli altri: quattro
 * ffmpeg d'anteprima si strappavano i canali a vicenda).
 */
class LocalStreamTest {
    /** Un cloud finto che conta ogni apertura (da dove, per quale file). */
    private class Finto : CloudDrive {
        val dati = Random(151).nextBytes(10 * 1024 * 1024 + 321)
        val aperture = CopyOnWriteArrayList<Pair<String, Long>>()
        override val label = "finto"; override val rootRef = "/"
        fun voce(nome: String) = CloudEntry(nome, nome, false, dati.size.toLong(), 1000, null, nome)
        override fun open(entry: CloudEntry, start: Long, end: Long): InputStream {
            aperture += entry.name to start
            Thread.sleep(30)   // l'apertura del canale costa, come sul cloud vero
            return ByteArrayInputStream(dati, start.toInt(), dati.size - start.toInt())
        }
        override fun list(dirRef: String, dirPath: String) = emptyList<CloudEntry>()
        override fun resolveDir(relPath: String, create: Boolean): String? = null
        override fun upload(dirRef: String, name: String, size: Long, open: () -> InputStream, progress: (Long) -> Unit, cancelled: () -> Boolean, mtime: Long): UploadResult = UploadResult.Cancelled
        override fun streamUri(entry: CloudEntry): Pair<String, Map<String, String>>? = null
        override fun check(): String? = null
        override fun rename(e: CloudEntry, newName: String) = throw CloudException("no")
        override fun transfer(e: CloudEntry, destDir: String, copy: Boolean) = throw CloudException("no")
        override fun readSmall(relPath: String): ByteArray? = null
        override fun putSmall(relPath: String, bytes: ByteArray) {}
        override fun moveTo(e: CloudEntry, destDir: String, name: String) {}
        override fun deletePath(relPath: String, isDir: Boolean) {}
    }

    private fun aspetta(fino: () -> Boolean) { val t = System.currentTimeMillis() + 8000; while (!fino() && System.currentTimeMillis() < t) Thread.sleep(25) }

    private fun leggi(uri: String, da: Long, a: Long): ByteArray {
        val c = URL(uri).openConnection() as HttpURLConnection
        c.setRequestProperty("Range", "bytes=$da-$a")
        return c.inputStream.use { it.readBytes() }.also { c.disconnect() }
    }

    @Test fun leCorsiePartonoPrimaDelLettore_testaECoda() {
        val d = Finto()
        d.voce("a.mp4").let { e ->
            val uri = LocalStream.uriFor(d, e)
            // uriFor da solo NON apre niente: di lì passano anche ffprobe e ffmpeg, e scaldare tutto
            // apriva canali a raffica (WebDAV/SFTP ne dà 10: video su «Starting…», 03/12)
            Thread.sleep(600)
            assertEquals(0, d.aperture.size, "uriFor da solo ha aperto il cloud")
            // il visore scalda: testa (0) e coda (l'ultimo blocco da 1 MB) partono senza richieste http
            LocalStream.scaldaUri(uri)
            aspetta { d.aperture.count { it.first == "a.mp4" } >= 2 }
            val starts = d.aperture.filter { it.first == "a.mp4" }.map { it.second }
            assertTrue(0L in starts, "la testa non è partita da sola: $starts")
            assertTrue(starts.any { it >= (d.dati.size - (1 shl 20)).toLong() }, "la coda (moov) non è partita da sola: $starts")
        }
    }

    @Test fun dueFileVivonoInsieme() {
        val d = Finto()
        val ua = LocalStream.uriFor(d, d.voce("a.mp4"))
        aspetta { d.aperture.any { it.first == "a.mp4" && it.second == 0L } }
        assertEquals(d.dati.copyOfRange(0, 1001).toList(), leggi(ua, 0, 1000).toList())
        val apertureA = d.aperture.count { it.first == "a.mp4" }
        // arriva un secondo file (un'anteprima): il primo NON deve perdere le sue corsie
        val ub = LocalStream.uriFor(d, d.voce("b.mp4"))
        aspetta { d.aperture.any { it.first == "b.mp4" && it.second == 0L } }
        leggi(ub, 0, 1000)
        // il primo risponde ancora dalla sua memoria: nessuna apertura nuova
        assertEquals(d.dati.copyOfRange(2000, 3001).toList(), leggi(ua, 2000, 3000).toList())
        assertEquals(apertureA, d.aperture.count { it.first == "a.mp4" }, "il primo file ha dovuto riaprire il cloud: le sue corsie erano state chiuse")
    }

    /** visore chiuso = memoria del video liberata subito; prima restava finché altri due file non la spingevano via. */
    @Test fun rilasciaLiberaLaMemoriaDelVideo() {
        val d = Finto()
        val u = LocalStream.uriFor(d, d.voce("c.mp4"))
        assertEquals(d.dati.copyOfRange(0, 1001).toList(), leggi(u, 0, 1000).toList())
        val prima = LocalStream.conMemoria()
        assertTrue(prima >= 1, "dopo una lettura il file deve avere le sue corsie")
        LocalStream.rilascia(u)
        assertEquals(prima - 1, LocalStream.conMemoria(), "rilasciato, il video tiene ancora la sua memoria")
        val c = URL(u).openConnection() as HttpURLConnection
        assertEquals(404, c.responseCode, "un video rilasciato non deve più rispondere (né rifarsi la memoria)")
        c.disconnect()
    }

    /** un ottavo della memoria Java, fra 16 e 48 blocchi da 1 MB: telefono 256 MB → 32 (prima sempre 48). */
    @Test fun tettoDeiBlocchiDallaMemoria() {
        assertEquals(32, LocalStream.blocchiPerFile(256L shl 20))
        assertEquals(16, LocalStream.blocchiPerFile(64L shl 20))
        assertEquals(48, LocalStream.blocchiPerFile(4L shl 30))
    }
}
