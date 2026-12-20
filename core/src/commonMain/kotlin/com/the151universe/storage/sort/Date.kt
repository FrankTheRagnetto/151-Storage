package com.the151universe.storage.sort

import com.the151universe.storage.dateExif
import com.the151universe.storage.scriviAtomico
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.concurrent.ConcurrentHashMap

/**
 * Le date del vecchio Sorter rimaste vive: la data di scatto della legge ([scatto], `shot_time`), da dove viene
 * ([fonte], `sorgente_data`: EXIF, la scatola `mvhd` dei video, il nome) e le scritte del Fix dates del PC ([quando]). Tutto in ms.
 */
object Date {
    val MESI = com.the151universe.storage.Scritte.MESI
    private val zona get() = ZoneId.systemDefault()
    private fun ora() = System.currentTimeMillis()
    fun giorno(ms: Long): LocalDate = Instant.ofEpochMilli(ms).atZone(zona).toLocalDate()

    fun exif(f: File): Long? = try {
        dateExif(f).filterNotNull().mapNotNull { g ->
            try { LocalDateTime.parse(g.trim().take(19), java.time.format.DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss")).atZone(zona).toInstant().toEpochMilli() } catch (_: Exception) { null }
        }.minOrNull()
    } catch (_: Exception) { null }

    /** (creazione in secondi dal 1904, durata in s) dalla scatola `moov/mvhd`; null = non c'è. Il cammino è [Mp4.mvhd]. */
    fun mvhd(f: File): Pair<Long, Double?>? = try {
        RandomAccessFile(f, "r").use { r ->
            com.the151universe.storage.Mp4.mvhd(r.length()) { pos, len -> r.seek(pos); ByteArray(len).also { r.readFully(it) } }
                ?.let { it.creazione to it.durataMs?.let { ms -> ms / 1000.0 } }
        }
    } catch (_: Exception) { null }

    fun video(f: File): Long? {
        val s = mvhd(f)?.first ?: return null
        if (s == 0L) return null
        val ts = s - 2082844800L
        return if (ts in 1..4102444799L) ts * 1000 else null
    }

    private val NOME = Regex("(?<!\\d)(19[89]\\d|20[0-4]\\d)[-_.]?(\\d{2})[-_.]?(\\d{2})(?:[-_.T ]{0,2}(\\d{2})[-_.]?(\\d{2})[-_.]?(\\d{2}))?(?!\\d)")
    private val IOS = Regex("^(20\\d{2})(\\d{2})(\\d{2})_(\\d{2})(\\d{2})(\\d{2})\\d*_iOS\\.", RegexOption.IGNORE_CASE)

    /** La data nel nome: «…_iOS» in ora inglese (UTC), le altre in ora di qui. (ms, c'è l'ora) */
    fun nome(n: String): Pair<Long, Boolean>? {
        IOS.find(n)?.let { m ->
            val g = m.groupValues.drop(1).map { it.toInt() }
            try { val t = LocalDateTime.of(g[0], g[1], g[2], g[3], g[4], g[5]).toInstant(ZoneOffset.UTC).toEpochMilli(); if (t <= ora() + 86_400_000L) return t to true } catch (_: Exception) {}
        }
        for (m in NOME.findAll(n)) {
            val g = m.groupValues
            val haOra = g[4].isNotEmpty()
            val t = try { LocalDateTime.of(g[1].toInt(), g[2].toInt(), g[3].toInt(), if (haOra) g[4].toInt() else 0, if (haOra) g[5].toInt() else 0, if (haOra) g[6].toInt() else 0)
                .atZone(zona).toInstant().toEpochMilli() } catch (_: Exception) { continue }
            if (t <= ora() + 86_400_000L) return t to haOra
        }
        return null
    }

    private val memo = ConcurrentHashMap<String, com.the151universe.storage.LeggeData.Eletta>()
    fun dimentica(f: File) { memo.keys.removeIf { it.startsWith(f.path + "|") } }

    /** La data del file secondo la [com.the151universe.storage.LeggeData] (la stessa di ogni vista, mai più «la più
     *  vecchia vince» con l'orologio fra i candidati), in memoria per percorso, peso, data del file e registro. */
    fun eletta(f: File): com.the151universe.storage.LeggeData.Eletta? {
        if (!f.exists()) return null
        val reg = com.the151universe.storage.RegistroDate.attivo
        val k = "${f.path}|${f.length()}|${f.lastModified()}|${reg?.versione ?: -1}|${System.identityHashCode(reg)}"
        memo[k]?.let { return it }
        val e = com.the151universe.storage.LeggeData.di(f) ?: return null
        memo[k] = e; return e
    }

    /** La data di scatto (`shot_time`): la legge; senza nessun testimone, l'orologio del file. */
    fun scatto(f: File): Long = if (!f.exists()) 0 else eletta(f)?.ms ?: f.lastModified()

    /** Da dove viene [ms] per questo file (`sorgente_data`). */
    fun fonte(f: File, ms: Long): String {
        val ext = Smista.ext(f.name)
        if (ext in Smista.FOTO) exif(f)?.let { if (Math.abs(it - ms) < 2000) return "EXIF" }
        if (ext in setOf("mp4", "mov", "m4v", "3gp")) video(f)?.let { if (Math.abs(it - ms) < 2000) return "video" }
        nome(f.name)?.let { if (Math.abs(it.first - ms) < 2000) return "name" }
        return "file"
    }

    /** «1 July 2022 at 19:44» coi mesi inglesi scritti a mano (mai il locale del sistema). */
    fun quando(ms: Long): String = Instant.ofEpochMilli(ms).atZone(zona).let { "${it.dayOfMonth} ${MESI[it.monthValue - 1]} ${it.year} at %02d:%02d".format(it.hour, it.minute) }
    fun giornoTesto(ms: Long): String = Instant.ofEpochMilli(ms).atZone(zona).let { "${it.dayOfMonth} ${MESI[it.monthValue - 1]} ${it.year}" }
}

/**
 * `.smistatore-date.json`: il giornale delle date, in APPEND, scritto PRIMA di toccare un file. Le righe sono quelle
 * del Sorter Python (secondi con la virgola): un giornale iniziato là si annulla qui, e al contrario.
 */
class Giornale(val madre: File) {
    val file get() = File(madre, Smista.GIORNALE)

    fun righe(): List<JSONObject> = try {
        JSONObject(file.readText()).optJSONArray("voci")?.let { v -> (0 until v.length()).mapNotNull { v.optJSONObject(it) } } ?: emptyList()
    } catch (_: Exception) { emptyList() }

    /** False = non scritto: allora non si tocca niente. */
    fun aggiungi(nuove: List<JSONObject>): Boolean {
        if (nuove.isEmpty()) return true
        return try { scriviAtomico(file, JSONObject().put("versione", 1).put("voci", JSONArray(righe() + nuove)).toString(2)); true } catch (_: Exception) { false }
    }

    companion object {
        fun riga(f: File, primaMs: Long, dopoMs: Long, sorgente: String, gesto: String, giro: String): JSONObject = JSONObject()
            .put("file", f.name).put("percorso", f.path).put("prima", primaMs / 1000.0).put("dopo", dopoMs / 1000.0)
            .put("sorgente", sorgente).put("gesto", gesto).put("quando", System.currentTimeMillis() / 1000.0).put("giro", giro)
    }
}
