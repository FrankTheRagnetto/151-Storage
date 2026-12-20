package com.the151universe.storage

import java.io.InputStream
import java.io.OutputStream
import java.net.Socket
import java.util.concurrent.LinkedBlockingQueue

/**
 * una linea lenta FINTA per le prove sul
 * telefono vero, sotto il collegamento al cloud ([SftpDrive]). Spenta di base: si accende solo a mano sul telefono di prova con
 * `adb shell setprop debug.storage151.linea <giù kbit/s>,<su kbit/s>,<ritardo ms>` (es. `8000,2000,80` ≈ 4G) e si
 * riapre l'app; `setprop debug.storage151.linea ""` la spegne. Ogni pezzo che parte arriva [Linea.ritardoMs] dopo
 * (le richieste in fila restano in fila, come sulla linea vera) e i byte passano al più alla velocità detta.
 */
object LineaLenta {
    data class Linea(val giuKbit: Int, val suKbit: Int, val ritardoMs: Int) {
        override fun toString() = "giù ${giuKbit} kbit/s, su ${suKbit} kbit/s, +${ritardoMs} ms"
    }

    @Volatile var attiva: Linea? = null

    /** «8000,2000,80» → la linea; vuoto o storto → null (spenta). */
    fun leggi(s: String?): Linea? {
        val p = s?.trim()?.split(',')?.map { it.trim().toIntOrNull() } ?: return null
        if (p.size != 3 || p.any { it == null || it < 0 }) return null
        return Linea(p[0]!!, p[1]!!, p[2]!!).takeIf { it.giuKbit > 0 && it.suKbit > 0 }
    }

    fun fabbrica(l: Linea) = object : com.jcraft.jsch.SocketFactory {
        override fun createSocket(host: String, port: Int): Socket = Socket(host, port).apply { tcpNoDelay = true }
        override fun getInputStream(socket: Socket): InputStream = Freno(socket.getInputStream(), l.giuKbit)
        override fun getOutputStream(socket: Socket): OutputStream = Ritardo(socket.getOutputStream(), l.suKbit, l.ritardoMs.toLong())
    }

    /** I byte in arrivo al più a [kbit] kbit/s (secchio: si aspetta quanto manca al passo giusto). */
    private class Freno(private val giu: InputStream, kbit: Int) : InputStream() {
        private val bytePerMs = kbit * 1000.0 / 8 / 1000
        private var da = 0L; private var passati = 0L
        private fun aspetta(n: Int) {
            val ora = System.nanoTime() / 1_000_000
            if (da == 0L || ora - da > 1000) { da = ora; passati = 0 } // dopo un silenzio si riparte (niente credito accumulato)
            passati += n
            val quando = da + (passati / bytePerMs).toLong()
            if (quando > ora) Thread.sleep(quando - ora)
        }
        override fun read(): Int = giu.read().also { if (it >= 0) aspetta(1) }
        override fun read(b: ByteArray, off: Int, len: Int): Int =
            giu.read(b, off, minOf(len, 16 * 1024)).also { if (it > 0) aspetta(it) }
        override fun available() = giu.available()
        override fun close() = giu.close()
    }

    /** I byte in uscita partono [ritardoMs] dopo, al più a [kbit] kbit/s, nell'ordine in cui sono stati scritti. */
    private class Ritardo(private val su: OutputStream, kbit: Int, private val ritardoMs: Long) : OutputStream() {
        private val bytePerMs = kbit * 1000.0 / 8 / 1000
        private class Pezzo(val quando: Long, val b: ByteArray)
        private val fila = LinkedBlockingQueue<Pezzo>()
        @Volatile private var chiuso = false
        @Volatile private var guasto: java.io.IOException? = null
        private val filo = Thread({
            try {
                while (!chiuso || fila.isNotEmpty()) {
                    val p = fila.poll(200, java.util.concurrent.TimeUnit.MILLISECONDS) ?: continue
                    val attesa = p.quando - System.nanoTime() / 1_000_000
                    if (attesa > 0) Thread.sleep(attesa)
                    su.write(p.b); su.flush()
                    val tempo = (p.b.size / bytePerMs).toLong()
                    if (tempo > 0) Thread.sleep(tempo)
                }
            } catch (e: java.io.IOException) { guasto = e } catch (_: InterruptedException) {}
        }, "linea-lenta").apply { isDaemon = true; start() }
        override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)
        override fun write(b: ByteArray, off: Int, len: Int) {
            guasto?.let { throw it }
            fila.put(Pezzo(System.nanoTime() / 1_000_000 + ritardoMs, b.copyOfRange(off, off + len)))
        }
        override fun flush() { guasto?.let { throw it } }
        override fun close() { chiuso = true; filo.interrupt(); su.close() }
    }
}
