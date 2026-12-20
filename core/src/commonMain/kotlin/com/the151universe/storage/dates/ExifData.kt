package com.the151universe.storage

import java.io.File

/**
 * #so05 — La data scritta DENTRO una foto, cambiata senza toccare un solo pixel («the fix writes the metadata when
 * it's safe»). Si cambiano SOLO i 19 caratteri «AAAA:MM:GG hh:mm:ss» che la foto ha già (DateTimeOriginal, DateTimeDigitized,
 * DateTime): stessa lunghezza, stesso posto, nessun blocco riscritto, nessuna ricompressione. JPEG (APP1 «Exif») e HEIC
 * (il blocco «Exif\0\0» col TIFF dentro). Se la foto non ha già il posto di DateTimeOriginal: non si scrive niente (false) e
 * la data va nel [RegistroDate].
 * Sicuro: provvisorio nascosto accanto, riletto (la data nuova si legge, la misura è uguale, cambiati solo quei byte), poi
 * rinomina sopra. Mai per un file del cloud: lì si scrive il registro ([CorreggiData]).
 */
object ExifData {
    private val ESTENSIONI = setOf("jpg", "jpeg", "heic", "heif")
    fun puo(nome: String) = nome.substringAfterLast('.', "").lowercase() in ESTENSIONI

    /** I posti (inizio nel file) dei valori data già presenti; vuoto = nessuno. DateTimeOriginal per primo se c'è. */
    fun posti(b: ByteArray): List<Pair<Int, Int>> {
        val tiff = inizioTiff(b) ?: return emptyList()
        val le = b[tiff] == 'I'.code.toByte()
        fun u16(p: Int): Int = if (p + 1 >= b.size) -1 else if (le) (b[p].toInt() and 255) or ((b[p + 1].toInt() and 255) shl 8) else ((b[p].toInt() and 255) shl 8) or (b[p + 1].toInt() and 255)
        fun u32(p: Int): Long = if (p + 3 >= b.size) -1 else if (le) (u16(p).toLong() or (u16(p + 2).toLong() shl 16)) else ((u16(p).toLong() shl 16) or u16(p + 2).toLong())
        val out = ArrayList<Pair<Int, Int>>() // (tag, posizione assoluta del valore)
        fun ifd(off: Long, cerca: Set<Int>): Long? {
            val p = tiff + off.toInt()
            if (off <= 0 || p + 2 > b.size) return null
            val n = u16(p); if (n <= 0 || n > 1000) return null
            var exif: Long? = null
            for (i in 0 until n) {
                val e = p + 2 + i * 12
                if (e + 12 > b.size) break
                val tag = u16(e); val tipo = u16(e + 2); val quanti = u32(e + 4)
                if (tag == 0x8769) exif = u32(e + 8)
                if (tag in cerca && tipo == 2 && quanti in 20..32) {
                    val v = tiff + u32(e + 8).toInt()
                    if (v > 0 && v + 19 <= b.size && b[v + 4] == ':'.code.toByte() && b[v + 7] == ':'.code.toByte()) out.add(tag to v)
                }
            }
            return exif
        }
        val exifOff = ifd(u32(tiff + 4), setOf(0x0132))
        if (exifOff != null) ifd(exifOff, setOf(0x9003, 0x9004))
        return out.sortedBy { if (it.first == 0x9003) 0 else if (it.first == 0x9004) 1 else 2 }
    }

    /** Dove comincia il TIFF dell'EXIF: nel JPEG il segmento APP1 «Exif\0\0»; altrimenti (HEIC) il primo «Exif\0\0» + II*\0/MM\0*. */
    private fun inizioTiff(b: ByteArray): Int? {
        fun tiffQui(p: Int) = p + 4 <= b.size && ((b[p] == 'I'.code.toByte() && b[p + 1] == 'I'.code.toByte() && b[p + 2] == 42.toByte() && b[p + 3] == 0.toByte()) ||
            (b[p] == 'M'.code.toByte() && b[p + 1] == 'M'.code.toByte() && b[p + 2] == 0.toByte() && b[p + 3] == 42.toByte()))
        fun exifQui(p: Int) = p + 6 <= b.size && b[p] == 'E'.code.toByte() && b[p + 1] == 'x'.code.toByte() && b[p + 2] == 'i'.code.toByte() && b[p + 3] == 'f'.code.toByte() && b[p + 4] == 0.toByte() && b[p + 5] == 0.toByte()
        if (b.size > 4 && b[0] == 0xFF.toByte() && b[1] == 0xD8.toByte()) {
            var p = 2
            while (p + 4 <= b.size && b[p] == 0xFF.toByte()) {
                val mk = b[p + 1].toInt() and 255
                if (mk == 0xDA || mk == 0xD9) return null // inizia l'immagine: niente EXIF prima
                val len = ((b[p + 2].toInt() and 255) shl 8) or (b[p + 3].toInt() and 255)
                if (mk == 0xE1 && exifQui(p + 4) && tiffQui(p + 10)) return p + 10
                p += 2 + len
            }
            return null
        }
        var i = 0
        while (i + 10 <= b.size) { if (exifQui(i) && tiffQui(i + 6)) return i + 6; i++ }
        return null
    }

    /** Scrive [ms] (ora di qui) in ogni data già presente. true = scritta e riletta; false = non toccata. */
    fun riscrivi(f: File, ms: Long): Boolean {
        if (!puo(f.name) || !f.isFile || f.length() > 400L shl 20) return false
        val b = f.readBytes()
        val posti = posti(b)
        if (posti.none { it.first == 0x9003 }) return false
        val testo = java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneId.systemDefault())
            .let { "%04d:%02d:%02d %02d:%02d:%02d".format(java.util.Locale.ROOT, it.year, it.monthValue, it.dayOfMonth, it.hour, it.minute, it.second) }
            .toByteArray(Charsets.US_ASCII)
        val nuovi = b.copyOf()
        for ((_, v) in posti) System.arraycopy(testo, 0, nuovi, v, 19)
        // prova che è cambiata solo la data: ogni byte diverso sta dentro un posto della data
        for (i in b.indices) if (b[i] != nuovi[i] && posti.none { i >= it.second && i < it.second + 19 }) return false
        // il provvisorio nascosto accanto alla foto (cartelle dell'utente: nessuno lo vede), riletto PRIMA di prendere il nome
        return try {
            scriviAtomico(f, nascosto = true) { tmp ->
                java.io.FileOutputStream(tmp).use { it.write(nuovi); it.fd.sync() }
                val letta = dateExif(tmp).firstOrNull()?.let { LeggeData.exifMs(it) }
                if (tmp.length() != f.length() || letta == null || Math.abs(letta - ms) >= 1000) throw java.io.IOException("riletta diversa")
            }
            true
        } catch (_: Throwable) { false }
    }
}
