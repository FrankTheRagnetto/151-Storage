package com.the151universe.storage.pc

import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** L'audio del Sorter: un mpv senza finestra che carica, mette in pausa e si chiude (muto nelle prove). */
class LettoreTest {
    private fun chiedi(sock: File, prop: String): String {
        val p = ProcessBuilder("socat", "-", "UNIX-CONNECT:${sock.path}").start()
        p.outputStream.use { it.write("{\"command\":[\"get_property\",\"$prop\"]}\n".toByteArray()) }
        p.waitFor(3, TimeUnit.SECONDS); return p.inputStream.bufferedReader().readText().also { p.destroy() }
    }

    @Test fun suonaPausaChiudi() {
        val f = File(System.getenv("XDG_DATA_HOME"), "nota.m4a"); f.parentFile.mkdirs()
        ProcessBuilder("ffmpeg", "-loglevel", "error", "-y", "-f", "lavfi", "-i", "sine=frequency=300:duration=5", f.path).start().waitFor()
        val m = Mpv(null)
        m.carica(f); Thread.sleep(800)
        val sock = File(System.getProperty("java.io.tmpdir"), "151-storage-mpv-${ProcessHandle.current().pid()}-audio.sock")
        assertTrue(chiedi(sock, "path").contains("nota.m4a"), "carica il file")
        assertTrue(chiedi(sock, "pause").contains("\"data\":false"), "suona da solo")
        m.pausa(); Thread.sleep(200)
        assertTrue(chiedi(sock, "pause").contains("\"data\":true"), "Spazio = pausa")
        m.chiudi()
        assertTrue(!sock.exists(), "si chiude e pulisce")
    }

    /** I comandi non aspettano mai mpv (prima Spazio sul filo dell'interfaccia aspettava la sua accensione). */
    @Test fun comandiSenzaAttesa() {
        val m = Mpv(null)
        val t = System.nanoTime(); m.pausa(); m.salta(2); m.pausa()
        val ms = (System.nanoTime() - t) / 1_000_000
        m.chiudi()
        assertTrue(ms < 30, "tre comandi in $ms ms: chi chiama non aspetta l'accensione")
    }

    /** Un mpv solo: fermo (una foto) e poi un altro file = lo stesso processo; [Mpv.inOnda] segue il file in onda. */
    @Test fun unProcessoFraFermoERicarica() {
        val d = File(System.getenv("XDG_DATA_HOME")).apply { mkdirs() }
        val a = File(d, "a.m4a"); val b = File(d, "b.m4a")
        for ((f, hz) in listOf(a to 300, b to 500)) ProcessBuilder("ffmpeg", "-loglevel", "error", "-y", "-f", "lavfi", "-i", "sine=frequency=$hz:duration=5", f.path).start().waitFor()
        fun mpv() = ProcessHandle.current().descendants().filter { it.isAlive && it.info().command().orElse("").endsWith("mpv") }.map { it.pid() }.toList()
        fun aspetta(cosa: String, ok: () -> Boolean) { val fine = System.currentTimeMillis() + 5000; while (!ok()) { assertTrue(System.currentTimeMillis() < fine, cosa); Thread.sleep(20) } }
        val m = Mpv(null)
        m.carica(a); aspetta("a in onda") { m.inOnda == a.path }
        val pid = mpv()
        m.ferma(); aspetta("fermo = niente in onda") { m.inOnda == null }
        m.carica(b); aspetta("b in onda") { m.inOnda == b.path }
        assertEquals(pid, mpv(), "lo stesso mpv, mai uno nuovo")
        m.chiudi()
        aspetta("chiuso") { mpv().isEmpty() }
    }

    /** Dentro l'app solo uscite X: Wayland, SDL o DRM ignorerebbero --wid e aprirebbero una finestra a parte. */
    @Test fun soloUsciteX() {
        val a = Mpv(4242L).argomenti()
        assertTrue("--wid=4242" in a && "--vo=gpu-next,gpu,x11" in a, a.toString())
        assertTrue(a.none { it.startsWith("--force-window=immediate") }, a.toString())
    }
}
