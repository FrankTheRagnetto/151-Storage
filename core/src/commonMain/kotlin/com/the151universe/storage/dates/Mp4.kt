package com.the151universe.storage

/**
 * La scatola `moov/mvhd` di un MP4/MOV (data di creazione e durata), leggendo SOLO le intestazioni delle scatole:
 * pochi byte per salto, che il file sia sul telefono, sul PC o sul cloud ([at] = posizione, lunghezza → byte).
 * Un posto solo per il telefono (durate del Cloud, `VideoLength`) e per il Sorter (`Date.mvhd`).
 *
 * *  - le Canon (MVI_….MP4) mettono dentro `moov` una scatola `uuid` di 64 KB (l'anteprima) PRIMA di `mvhd`: cercare
 *    «mvhd» nei primi 8 KB di `moov` non la trovava → qui si scende scatola per scatola;
 *  - alcuni .MOV dell'iPhone sono `wide`+`mdat` a pezzi: 494 salti prima di `moov`, oltre i 40 di prima → [SALTI].
 */
object Mp4 {
    /** Creazione in secondi dal 1904 (0 = non scritta) e durata in millisecondi (null = 0 o non scritta). */
    class Mvhd(val creazione: Long, val durataMs: Long?)

    /** Abbastanza per i .MOV a pezzi (494 misurati), non infinito: un file rotto non tiene il filo per sempre. */
    const val SALTI = 4000
    /** Dopo tanti salti senza `moov` si guarda prima la coda ([coda]): sul cloud ogni salto è una richiesta (~0,5 s). */
    const val PRIMA_DELLA_CODA = 48
    const val CODA = 256 * 1024

    fun mvhd(size: Long, at: (Long, Int) -> ByteArray): Mvhd? {
        var pos = 0L; var fine = size; var salti = 0
        var codaProvata = false
        for (livello in listOf("moov", "mvhd")) {
            var trovato = false
            while (pos + 8 <= fine) {
                if (++salti > SALTI) return null
                if (livello == "moov" && salti > PRIMA_DELLA_CODA && !codaProvata) {
                    codaProvata = true
                    coda(size, at)?.let { pos = it; salti = SALTI / 2 }   // trovata: il prossimo salto è su `moov`
                }
                val h = at(pos, minOf(16L, fine - pos).toInt())
                if (h.size < 8) return null
                var sz = u32(h, 0)
                var testa = 8
                if (sz == 1L) { if (h.size < 16) return null; sz = s64(h, 8); testa = 16 }
                else if (sz == 0L) sz = fine - pos   // fino alla fine del contenitore
                if (sz < testa) return null
                if (String(h, 4, 4, Charsets.ISO_8859_1) == livello) { fine = minOf(fine, pos + sz); pos += testa; trovato = true; break }
                pos += sz
            }
            if (!trovato) return null
        }
        val b = at(pos, minOf(fine - pos, 32L).toInt())
        if (b.isEmpty()) return null
        val largo = b[0].toInt() == 1
        if (b.size < if (largo) 32 else 20) return null
        val creazione = if (largo) s64(b, 4) else u32(b, 4)
        val scala = if (largo) u32(b, 20) else u32(b, 12)
        val conto = if (largo) s64(b, 24) else u32(b, 16)
        return Mvhd(creazione, if (scala > 0 && conto > 0) conto * 1000 / scala else null)
    }

    /** `moov` come ULTIMA scatola del file (il .MOV dell'iPhone a pezzi): nelle ultime [CODA] byte la parola «moov»
     *  la cui misura arriva esattamente alla fine. Ritorna dove comincia, o null (allora si cammina come sempre). */
    private fun coda(size: Long, at: (Long, Int) -> ByteArray): Long? {
        val da = maxOf(0L, size - CODA)
        val b = at(da, (size - da).toInt())
        var i = String(b, Charsets.ISO_8859_1).lastIndexOf("moov")
        while (i >= 4) {
            val inizio = da + i - 4
            if (inizio + u32(b, i - 4) == size) return inizio
            i = String(b, Charsets.ISO_8859_1).lastIndexOf("moov", i - 1)
        }
        return null
    }

    private fun u32(b: ByteArray, i: Int): Long =
        ((b[i].toLong() and 0xff) shl 24) or ((b[i + 1].toLong() and 0xff) shl 16) or ((b[i + 2].toLong() and 0xff) shl 8) or (b[i + 3].toLong() and 0xff)
    private fun s64(b: ByteArray, i: Int): Long = (u32(b, i) shl 32) or u32(b, i + 4)
}
