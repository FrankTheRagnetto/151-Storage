package com.the151universe.storage

import java.io.InputStream

/**
 * Lettura di UN file del cloud per il lettore video, misurata sul telefono di prova il 30/11: il lettore di Android legge
 * un GoPro in DUE punti alterni (immagine e il resto, a decine di MB di distanza) e a ogni salto chiede un pezzo nuovo;
 * aprire un canale SFTP costa ~0,3 s e ogni pezzo era 2-11 MB → 3-5 MB/s, sotto i 7,5 del video.
 *
 * Qui ogni punto ha la sua «corsia»: un canale che resta aperto e legge avanti a blocchi da [BLOCCO] in una memoria
 * comune (al massimo [MAX_BLOCCHI]). Un pezzo chiesto si serve dalla memoria; se manca, lo porta la corsia che ci sta
 * già arrivando (entro [VICINO], quanto si legge nel tempo di aprire) o una corsia nuova lì. Corsie al massimo [MAX_CORSIE] (WebDAV/SFTP: 10 collegamenti per
 * account), ferme da [RIPOSO_MS] si chiudono. `apri` è l'unico accesso al cloud: le prove usano un file finto.
 */
class Corsie(
    private val size: Long,
    private val apri: (start: Long) -> InputStream,
    private val BLOCCO: Int = 1 shl 20,
    private val MAX_BLOCCHI: Int = 48,
    private val AVANTI: Int = 8,
    private val VICINO: Long = 2L shl 20,          // ~0,3 s di lettura: oltre, conviene aprire
    private val MAX_CORSIE: Int = 3,
    private val RIPOSO_MS: Long = 20_000,
) {
    private val lock = Object()
    private val blocchi = LinkedHashMap<Long, ByteArray>(64, 0.75f, true)   // in ordine d'uso: il primo è il più vecchio
    private val corsie = ArrayList<Corsia>()
    @Volatile private var chiuso = false
    /** Quante volte si è aperto il cloud: le prove contano le corsie. */
    @Volatile var aperture = 0; private set

    private val ultimo = (size - 1) / BLOCCO

    private inner class Corsia(@Volatile var prossimo: Long) : Thread("151-corsia") {
        @Volatile var voluto = prossimo           // il blocco più avanti che qualcuno aspetta da questa corsia
        @Volatile var toccata = System.currentTimeMillis()
        @Volatile var finita = false
        init { isDaemon = true }

        override fun run() {
            var src: InputStream? = null
            try {
                src = apri(prossimo * BLOCCO); synchronized(lock) { aperture++ }
                while (!chiuso && !finita && prossimo <= ultimo) {
                    synchronized(lock) {
                        while (!chiuso && !finita && prossimo > voluto + AVANTI) {
                            if (System.currentTimeMillis() - toccata > RIPOSO_MS) { finita = true; break }
                            lock.wait(1000)
                        }
                    }
                    if (chiuso || finita) break
                    val n = if (prossimo == ultimo) (size - prossimo * BLOCCO).toInt() else BLOCCO
                    val b = ByteArray(n); var letti = 0
                    while (letti < n) { val r = src.read(b, letti, n - letti); if (r < 0) break; letti += r }
                    if (letti < n) break   // il cloud ha chiuso prima: chi aspetta apre un'altra corsia
                    synchronized(lock) {
                        blocchi[prossimo] = b
                        while (blocchi.size > MAX_BLOCCHI) blocchi.remove(blocchi.keys.first())
                        prossimo++
                        lock.notifyAll()
                    }
                }
            } catch (e: Exception) {
                if (!chiuso) Diario.w("151Video", "corsia da ${prossimo * BLOCCO}: ${e.message}")
            } finally {
                try { src?.close() } catch (_: Exception) {}
                synchronized(lock) { finita = true; corsie.remove(this); lock.notifyAll() }
            }
        }
    }

    /** Il blocco [i], aspettando la corsia che lo porta; null = il cloud non lo dà. */
    fun blocco(i: Long): ByteArray? {
        var tentativi = 0
        synchronized(lock) {
            while (!chiuso) {
                blocchi[i]?.let { b -> corsie.firstOrNull { it.prossimo in (i + 1)..(i + AVANTI + 1) }?.let { it.voluto = maxOf(it.voluto, i); it.toccata = System.currentTimeMillis() }; lock.notifyAll(); return b }
                // una corsia che ci sta arrivando: prima di i e abbastanza vicina
                var c = corsie.firstOrNull { !it.finita && it.prossimo <= i && i * BLOCCO - it.prossimo * BLOCCO <= VICINO }
                if (c == null) {
                    if (++tentativi > 3) return null
                    if (corsie.size >= MAX_CORSIE) corsie.minByOrNull { it.toccata }?.let { it.finita = true; corsie.remove(it) }
                    c = Corsia(i).also { corsie.add(it); it.start() }
                }
                c.voluto = maxOf(c.voluto, i); c.toccata = System.currentTimeMillis()
                lock.notifyAll()
                lock.wait(500)
            }
        }
        return null
    }

    /** Scrive [start, end] in [out]; false = interrotto dal cloud. */
    fun copia(start: Long, end: Long, out: java.io.OutputStream): Boolean {
        var p = start
        while (p <= end) {
            val i = p / BLOCCO
            val b = blocco(i) ?: return false
            val da = (p - i * BLOCCO).toInt()
            val n = minOf(b.size - da.toLong(), end - p + 1).toInt()
            out.write(b, da, n); p += n
        }
        return true
    }

    fun chiudi() { synchronized(lock) { chiuso = true; corsie.forEach { it.finita = true }; blocchi.clear(); lock.notifyAll() } }
}
