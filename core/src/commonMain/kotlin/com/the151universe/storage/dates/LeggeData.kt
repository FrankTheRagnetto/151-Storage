package com.the151universe.storage

import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * #so05 — LA legge della data, una sola per ogni vista (Media, Info, On this day, Random, elenco del Cloud, Sorter) e per
 * ogni apparecchio. Decisa dall'utente il 05/12: «If the metadata speaks the truth, that is all we care about».
 *
 *   scelta a mano (il registro, [RegistroDate]) > dentro il file (EXIF, video) > nome > periodo della cartella > orologio del file
 *
 * Prima c'erano tre elettori diversi (ShotDate «vince il giorno più vecchio», CloudList «dentro > nome > cartella > orologio»,
 * Sorter «il più vecchio fra tutto, mtime e ctime compresi»): la stessa foto aveva tre date (Council 117, §2). L'orologio del
 * file (mtime) è l'ULTIMO testimone, mai un candidato fra gli altri: sul 2021 dell'utente mente per il 79% dei file.
 * Ogni testimone fuori da [1995, domani] è spazzatura e non vota. Niente fusi: l'ora del posto, mai UTC.
 */
object LeggeData {
    enum class Fonte(val parole: String) {
        UTENTE("set by hand"), DENTRO("read inside the file"), NOME("taken from the file name"), CARTELLA("taken from the folder's month"), OROLOGIO("taken from the file's clock");
    }

    /** La data eletta: [oraVera] false = solo il giorno (un nome senza ora, il mese di una cartella). */
    class Eletta(val ms: Long, val fonte: Fonte, val oraVera: Boolean,
                 /** l'utente ha detto che sta bene nella sua cartella anche fuori dal mese ([RegistroDate.qui]). */
                 val qui: Boolean = false)

    private val zona get() = ZoneId.systemDefault()
    /** Le 12:00:00.000 in punto dell'ora del posto: il segno di un giorno scritto senza ora. */
    fun mezzogiorno(ms: Long): Boolean = java.time.Instant.ofEpochMilli(ms).atZone(zona).toLocalTime() == java.time.LocalTime.NOON
    private val MINIMA = LocalDate.of(1995, 1, 1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
    fun buona(ms: Long?): Boolean = ms != null && ms >= MINIMA && ms <= System.currentTimeMillis() + 86_400_000L

    /** Il cuore della legge: il primo testimone buono, in quest'ordine. null = nessuno. */
    fun elegge(utente: Long?, dentro: Long?, nome: Pair<Long, Boolean>?, cartella: Pair<Long, Long>?, orologio: Long, qui: Boolean = false,
               /** la data dentro è solo un giorno (la lista del cloud tiene «AAAA-MM-GG»): niente ora inventata. */
               dentroSoloGiorno: Boolean = false): Eletta? {
        // un giorno scelto senza ora si scrive a mezzogiorno ([leggiTesto],
        // «One date for all»): mezzogiorno spaccato dal registro = solo il giorno, non un'ora vera
        if (buona(utente)) return Eletta(utente!!, Fonte.UTENTE, !mezzogiorno(utente), qui)
        if (buona(dentro)) {
            // un giorno letto dentro senza ora prende l'ora del nome se
            // il nome dice lo STESSO giorno (20241209_190908248_iOS: il giorno dentro, l'ora nel nome); prima tutte a
            // mezzogiorno in mezzo alle sorelle con l'ora vera
            if (dentroSoloGiorno && nome != null && nome.second && buona(nome.first) && giorno(nome.first) == giorno(dentro!!))
                return Eletta(nome.first, Fonte.DENTRO, true)
            return Eletta(dentro!!, Fonte.DENTRO, !dentroSoloGiorno)
        }
        if (nome != null && buona(nome.first)) return Eletta(nome.first, Fonte.NOME, nome.second)
        if (cartella != null) {
            // l'orologio dentro il periodo della cartella è il miglior momento che c'è; se no il giorno 1 a mezzogiorno
            return if (orologio >= cartella.first && orologio < cartella.second) Eletta(orologio, Fonte.CARTELLA, true)
            else Eletta(cartella.first + 12 * 3_600_000L, Fonte.CARTELLA, false)
        }
        if (buona(orologio)) return Eletta(orologio, Fonte.OROLOGIO, true)
        return null
    }

    /** Un file sul disco (telefono, PC, copia del Sorter). [utente] = la data del registro, [altroDentro] = quella di MediaStore. */
    fun di(f: File, utente: Long? = RegistroDate.attivo?.data(chiaveDi(f)), altroDentro: Long = 0): Eletta? =
        elegge(utente, dentro(f) ?: altroDentro.takeIf { it > 0 }, nome(f.name), cartella(f.parentFile?.path ?: ""), f.lastModified(),
            RegistroDate.attivo?.qui(chiaveDi(f)) == true)

    /**
     * La chiave del registro per un file sul disco: «cloud:…» se è la copia di un file del cloud (il Sorter del PC la mette lì,
     * vedi [copieDelCloud]), se no «file:/percorso/intero» (resta sull'apparecchio).
     */
    fun chiaveDi(f: File): String {
        val p = f.absolutePath
        for ((dir, base) in copieDelCloud) if (p.startsWith(dir.trimEnd('/') + "/")) return Chiavi.CLOUD + (base.trim('/').let { if (it.isEmpty()) "" else "$it/" }) + p.removePrefix(dir.trimEnd('/') + "/")
        return Chiavi.file(p)
    }

    /** Cartelle sull'apparecchio che sono copie del cloud (cartella locale → percorso nel cloud): le mette l'app all'avvio. */
    @Volatile var copieDelCloud: List<Pair<String, String>> = emptyList()

    // ---------------------------------------------------------------- i testimoni

    private val FOTO = setOf("jpg", "jpeg", "heic", "heif", "png", "webp", "tif", "tiff", "dng", "cr2", "cr3", "nef", "arw", "raf", "orf", "rw2", "avif")
    private val VIDEO = setOf("mp4", "mov", "m4v", "3gp", "mkv", "avi", "mts", "m2ts", "lrv", "webm")

    /** La data scritta DENTRO il file: EXIF per le foto; per i video quella col fuso dell'iPhone, poi `mvhd`, poi ffprobe/Android. */
    fun dentro(f: File): Long? {
        val ext = f.name.substringAfterLast('.', "").lowercase()
        return when (ext) {
            in FOTO -> exif(f)
            in VIDEO -> qtLocale(f) ?: mvhd(f) ?: videoUtc(f)
            else -> null
        }?.takeIf { buona(it) }
    }

    fun exif(f: File): Long? = try {
        // DateTimeOriginal, DateTimeDigitized, DateTime: il primo che c'è (l'ultimo è spesso il giorno della modifica)
        dateExif(f).firstNotNullOfOrNull { v -> v?.trim()?.takeIf { it.length >= 19 && !it.startsWith("0000") }?.let { exifMs(it) } }
    } catch (_: Throwable) { null }

    fun exifMs(v: String): Long? = try {
        LocalDateTime.parse(v.take(19), java.time.format.DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss")).atZone(zona).toInstant().toEpochMilli()
    } catch (_: Exception) { null }

    // ---- #cc13 (b12) i lettori UNICI della data dentro un video: la lista del cloud (CloudList, testo) e la legge (ms)
    //      prendono i campi da qui (UnLettoreDataTest: stessi file → stesso testo e stessi ms di prima)

    private val QT = Regex("""(20\d{2})-(\d{2})-(\d{2})T(\d{2}):(\d{2}):(\d{2})[+-]\d{2}:?\d{2}""")
    /** La data col fuso che iPhone e altri scrivono dentro il video (`com.apple.quicktime.creationdate`, «2024-05-31T18:58:29-0400»):
     *  i sei campi scritti (anno, mese, giorno, ore, minuti, secondi), l'ora dell'orologio di dove si girava. null = non c'è. */
    fun qtCampi(testo: String): List<String>? = QT.find(testo)?.groupValues?.drop(1)

    /** L'inizio (1 MB) e la coda (4 MB) di un file (la scatola «moov» sta in uno dei due): il primo pezzo che [leggi] capisce. */
    fun <T> inizioOCoda(f: File, leggi: (String) -> T?): T? = java.io.RandomAccessFile(f, "r").use { r ->
        val n = r.length()
        fun part(from: Long, size: Int): String { val b = ByteArray(minOf(size.toLong(), n - from).toInt().coerceAtLeast(0)); r.seek(from); r.readFully(b); return String(b, Charsets.ISO_8859_1) }
        leggi(part(0, 1 shl 20)) ?: if (n > (1 shl 20)) leggi(part(maxOf(1L shl 20, n - (4 shl 20)), 4 shl 20)) else null
    }

    /** «20261007T001010.000Z» (Android e ffprobe la danno in UTC) → ms; null = non si capisce. */
    fun utcVideo(raw: String): Long? = try {
        if (raw.length < 15) null
        else java.text.SimpleDateFormat("yyyyMMdd'T'HHmmss", java.util.Locale.ROOT).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }.parse(raw.take(15))?.time?.takeIf { it > 0 }
    } catch (_: Exception) { null }

    /** «2024-05-31T18:58:29-0400» dell'iPhone: l'ora dell'orologio di dove si girava, presa come ora di qui. */
    private fun qtLocale(f: File): Long? = try {
        inizioOCoda(f) { qtCampi(it) }?.map { it.toInt() }?.let { g -> LocalDateTime.of(g[0], g[1], g[2], g[3], g[4], g[5]).atZone(zona).toInstant().toEpochMilli() }
    } catch (_: Exception) { null }

    private fun mvhd(f: File): Long? = try {
        java.io.RandomAccessFile(f, "r").use { r ->
            Mp4.mvhd(r.length()) { pos, len -> r.seek(pos); ByteArray(len).also { r.readFully(it) } }?.creazione
                ?.takeIf { it > 0 }?.let { s -> (s - 2082844800L).takeIf { it in 1..4102444799L }?.let { it * 1000 } }
        }
    } catch (_: Exception) { null }

    private fun videoUtc(f: File): Long? = try { dataVideoDentro(f)?.let { utcVideo(it) } } catch (_: Throwable) { null }

    private val NOME = Regex("(?<!\\d)(19[89]\\d|20[0-4]\\d)[-_.]?(\\d{2})[-_.]?(\\d{2})(?:[-_.T ]{0,2}(\\d{2})[-_.:]?(\\d{2})[-_.:]?(\\d{2}))?(?!\\d)")
    private val IOS = Regex("^(20\\d{2})(\\d{2})(\\d{2})_(\\d{2})(\\d{2})(\\d{2})\\d*_iOS\\.", RegexOption.IGNORE_CASE)

    /** La data nel nome: «…_iOS» è in ora inglese (UTC), le altre in ora di qui. (ms, c'è l'ora) */
    fun nome(n: String): Pair<Long, Boolean>? {
        IOS.find(n)?.let { m ->
            val g = m.groupValues.drop(1).map { it.toInt() }
            try { return LocalDateTime.of(g[0], g[1], g[2], g[3], g[4], g[5]).toInstant(ZoneOffset.UTC).toEpochMilli() to true } catch (_: Exception) {}
        }
        for (m in NOME.findAll(n)) {
            val g = m.groupValues
            val haOra = g[4].isNotEmpty()
            val t = try { LocalDateTime.of(g[1].toInt(), g[2].toInt(), g[3].toInt(), if (haOra) g[4].toInt() else 0, if (haOra) g[5].toInt() else 0, if (haOra) g[6].toInt() else 0)
                .atZone(zona).toInstant().toEpochMilli() } catch (_: Exception) {
                // «20210105_9999»: un'ora impossibile, ma il giorno è buono
                try { LocalDate.of(g[1].toInt(), g[2].toInt(), g[3].toInt()).atStartOfDay(zona).toInstant().toEpochMilli().let { return@nome if (buona(it)) it to false else null } } catch (_: Exception) { continue }
            }
            if (buona(t)) return t to haOra
        }
        return null
    }

    private val MESI = Scritte.MESI.map { it.lowercase() }
    // «01 2021», «07 2021 - Rossiglione» (la forma delle cartelle dell'utente), «2021-07», «2021-07-25», «July 2021»
    private val MESE_ANNO = Regex("""^(0[1-9]|1[0-2]) ((?:19|20)\d{2})(?:\b|$)""")
    private val ANNO_MESE_GIORNO = Regex("""^((?:19|20)\d{2})-(0[1-9]|1[0-2])(?:-(0[1-9]|[12]\d|3[01]))?(?:\b|$)""")
    private val NOME_MESE = Regex("""^([A-Za-z]+) ((?:19|20)\d{2})(?:\b|$)""")

    /** Il periodo che il nome della cartella dice, [inizio, fine). Solo la cartella che contiene il file: niente risalite. */
    fun cartella(dir: String): Pair<Long, Long>? {
        val n = dir.trimEnd('/').substringAfterLast('/').trim()
        fun mese(y: Int, m: Int): Pair<Long, Long> = LocalDate.of(y, m, 1).let { it.atStartOfDay(zona).toInstant().toEpochMilli() to it.plusMonths(1).atStartOfDay(zona).toInstant().toEpochMilli() }
        return try {
            MESE_ANNO.find(n)?.let { mese(it.groupValues[2].toInt(), it.groupValues[1].toInt()) }
                ?: ANNO_MESE_GIORNO.find(n)?.let { g ->
                    if (g.groupValues[3].isEmpty()) mese(g.groupValues[1].toInt(), g.groupValues[2].toInt())
                    else LocalDate.of(g.groupValues[1].toInt(), g.groupValues[2].toInt(), g.groupValues[3].toInt()).let { it.atStartOfDay(zona).toInstant().toEpochMilli() to it.plusDays(1).atStartOfDay(zona).toInstant().toEpochMilli() }
                }
                ?: NOME_MESE.find(n)?.let { g -> MESI.indexOf(g.groupValues[1].lowercase()).takeIf { it >= 0 }?.let { mese(g.groupValues[2].toInt(), it + 1) } }
        } catch (_: Exception) { null }?.takeIf { buona(it.first) }
    }

    // ---------------------------------------------------------------- come si scrive

    fun giorno(ms: Long): String = java.time.Instant.ofEpochMilli(ms).atZone(zona).toLocalDate().toString()
    /** «AAAA-MM-GGTHH:MM:SS», il giorno E l'ora di scatto dell'ora del posto: come si scrive una data letta dentro. */
    fun momentoTesto(ms: Long): String = java.time.Instant.ofEpochMilli(ms).atZone(zona).toLocalDateTime().withNano(0)
        .format(java.time.format.DateTimeFormatter.ISO_LOCAL_DATE_TIME).let { if (it.length == 16) "$it:00" else it }
    /**
     * una data letta dentro, come la tiene la lista («AAAA-MM-GG» = solo il giorno, mezzogiorno; «AAAA-MM-GGTHH:MM:SS»
     * = anche l'ora). (ms, c'è l'ora); null = non si capisce.
     */
    fun dentroDaTesto(d: String): Pair<Long, Boolean>? = try {
        if (d.length > 10) LocalDateTime.parse(d.take(19)).atZone(zona).toInstant().toEpochMilli() to true
        else LocalDate.parse(d).atTime(12, 0).atZone(zona).toInstant().toEpochMilli() to false
    } catch (_: Exception) { try { LocalDate.parse(d.take(10)).atTime(12, 0).atZone(zona).toInstant().toEpochMilli() to false } catch (_: Exception) { null } }
    /** «2021-01-05 14:03» per il campo da correggere a mano. */
    fun testo(ms: Long): String = java.time.Instant.ofEpochMilli(ms).atZone(zona).let { "%04d-%02d-%02d %02d:%02d".format(java.util.Locale.ROOT, it.year, it.monthValue, it.dayOfMonth, it.hour, it.minute) }
    /** Quello che si scrive a mano: «2021-01-05», «2021-01-05 14:03», «5/1/2021 14:03». null = non si capisce o fuori [1995, domani]. */
    fun leggiTesto(s: String): Long? {
        val t = s.trim()
        val a = Regex("""^((?:19|20)\d{2})[-/.](\d{1,2})[-/.](\d{1,2})(?:[ T]+(\d{1,2})[:.](\d{2})(?:[:.](\d{2}))?)?$""").find(t)?.groupValues?.let { listOf(it[1], it[2], it[3], it[4], it[5], it[6]) }
            ?: Regex("""^(\d{1,2})[-/.](\d{1,2})[-/.]((?:19|20)\d{2})(?:[ T]+(\d{1,2})[:.](\d{2})(?:[:.](\d{2}))?)?$""").find(t)?.groupValues?.let { listOf(it[3], it[2], it[1], it[4], it[5], it[6]) }
            ?: return null
        return try {
            LocalDateTime.of(a[0].toInt(), a[1].toInt(), a[2].toInt(), a[3].ifEmpty { "12" }.toInt(), a[4].ifEmpty { "0" }.toInt(), a[5].ifEmpty { "0" }.toInt())
                .atZone(zona).toInstant().toEpochMilli().takeIf { buona(it) }
        } catch (_: Exception) { null }
    }
}
