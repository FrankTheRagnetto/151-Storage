package com.the151universe.storage

import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * #cc13 (b12) le letture «dentro» il file stavano due volte in core: la data col fuso dell'iPhone (regex QT e lettura di
 * inizio+fine file: `CloudList.qtDateOf` per il testo della lista, `LeggeData.qtLocale` per i ms della legge) e l'ora UTC
 * dei video (`CloudList.videoDate` / `LeggeData.videoUtc`). Ora UN lettore in [LeggeData] e i due risultati nascono
 * dagli stessi campi. La prova: una cartella di file anonimi fatti qui (video ffmpeg, video «iPhone», file grandi con la
 * data in coda, foto con EXIF, date storte) e la FOTOGRAFIA degli output presa sul codice di prima (b1123ef + b1-b9):
 * stessi file → stesso testo e stessi ms, riga per riga. Ora di Roma fissata (i ms dipendono dal fuso).
 */
class UnLettoreDataTest {
    private fun ffmpeg(out: File, vararg meta: String) {
        val p = ProcessBuilder(listOf("ffmpeg", "-nostdin", "-loglevel", "error", "-y", "-f", "lavfi", "-i", "color=c=black:s=32x32:d=1") + meta.toList() + out.path)
            .redirectErrorStream(true).start()
        val log = p.inputStream.bufferedReader().readText()
        assertEquals(0, p.waitFor(), log)
    }

    private fun jpgConExif(f: File, tag: String) {
        val img = java.awt.image.BufferedImage(8, 8, java.awt.image.BufferedImage.TYPE_INT_RGB)
        val jpg = ByteArrayOutputStream().also { javax.imageio.ImageIO.write(img, "jpg", it) }.toByteArray()
        val tiff = ByteArrayOutputStream().apply {
            fun u16(x: Int) { write(x shr 8); write(x and 255) }
            fun u32(x: Int) { u16(x ushr 16); u16(x and 0xffff) }
            write("MM".toByteArray()); u16(42); u32(8)
            u16(1); u16(0x8769); u16(4); u32(1); u32(26); u32(0)
            u16(1); u16(0x9003); u16(2); u32(20); u32(44); u32(0)
            write(tag.padEnd(19).take(19).toByteArray()); write(0)
        }.toByteArray()
        val app1 = "Exif".toByteArray() + byteArrayOf(0, 0) + tiff
        val len = app1.size + 2
        f.writeBytes(byteArrayOf(jpg[0], jpg[1], 0xFF.toByte(), 0xE1.toByte(), (len shr 8).toByte(), (len and 255).toByte()) + app1 + jpg.copyOfRange(2, jpg.size))
    }

    /** Un file «video» grande con la data dell'iPhone in un punto scelto (inizio, coda, in mezzo dove nessuno guarda). */
    private fun grande(f: File, mb: Int, dove: Long, testo: String) {
        java.io.RandomAccessFile(f, "rw").use { r -> r.setLength(mb * 1048576L); r.seek(dove); r.write(testo.toByteArray(Charsets.ISO_8859_1)) }
    }

    private fun cartella(): File {
        val d = File(System.getProperty("casa.prove") ?: "build/casa-prove", "b12-" + System.nanoTime()).apply { mkdirs() }
        ffmpeg(File(d, "utc.mp4"), "-metadata", "creation_time=2024-10-31T23:30:00Z")
        ffmpeg(File(d, "mezzanotte.mp4"), "-metadata", "creation_time=2024-06-01T00:00:00Z")
        ffmpeg(File(d, "nessuna.mp4"))
        ffmpeg(File(d, "iphone.mov"), "-metadata", "creation_time=2024-06-01T02:58:29Z", "-metadata", "com.apple.quicktime.creationdate=2024-05-31T18:58:29-0400", "-movflags", "use_metadata_tags")
        ffmpeg(File(d, "solo.mkv"), "-metadata", "creation_time=2023-03-04T05:06:07Z")
        grande(File(d, "coda.mov"), 3, 3 * 1048576L - 40, "....2022-12-31T23:59:59+0100....")
        grande(File(d, "inizio.mp4"), 2, 100, "2021-07-04T00:00:00-0700")
        grande(File(d, "mezzo.mp4"), 9, 2 * 1048576L, "2020-01-01T10:00:00+0000")
        grande(File(d, "storta.mov"), 1, 10, "2024-02-30T10:00:00+0100")
        grande(File(d, "mese13.mp4"), 1, 10, "2024-13-01T10:00:00+0100")
        grande(File(d, "ora25.mov"), 1, 10, "2024-05-01T25:00:00+0100")
        grande(File(d, "vuoto.mts"), 0, 0, "")
        jpgConExif(File(d, "foto.jpg"), "2024:05:31 22:58:29")
        jpgConExif(File(d, "zeri.jpg"), "2024:12:19 00:00:00")
        jpgConExif(File(d, "nulla.jpg"), "0000:00:00 00:00:00")
        jpgConExif(File(d, "trattini.jpg"), "2024-12-19 18:10:19")
        jpgConExif(File(d, "febbraio.jpg"), "2023:02:30 10:00:00")
        return d
    }

    private val TESTI = listOf("x2024-05-31T18:58:29-0400y", "2024-05-31T18:58:29+05:30", "2024-05-31T00:00:00Z", "2019-01-01T01:01:01+0100",
        "1999-01-01T01:01:01+0100", "2024-02-30T10:00:00+0100", "nulla")
    private val GREZZI = listOf("20261007T001010.000Z", "20241031T233000.000Z", "20240101", "20240101T", "garbage", "19940101T000000.000Z",
        "00000000T000000.000Z", "20241301T100000.000Z", "")

    private fun fotografia(): String {
        val d = cartella()
        val righe = ArrayList<String>()
        for (f in d.listFiles()!!.sortedBy { it.name })
            righe += "file\t${f.name}\t${CloudList.fileDate(f)}\t${CloudList.qtDateOf(f)}\t${LeggeData.dentro(f)}"
        for (t in TESTI) righe += "qt\t$t\t${CloudList.qtDate(t.toByteArray(Charsets.ISO_8859_1))}"
        for (g in GREZZI) righe += "video\t$g\t${CloudList.videoDate(g)}\t${CloudList.videoDate(g, "Q")}"
        righe += "video\tnull\t${CloudList.videoDate(null)}"
        d.deleteRecursively()
        return righe.joinToString("\n")
    }

    /** Presa sul codice di PRIMA (b1123ef con b1-b9 di #cc13, che non toccano queste letture). */
    private val PRIMA = """
file	coda.mov	null	2022-12-31T23:59:59	1672527599000
file	febbraio.jpg	2023-02-30T10:00:00	null	1677574800000
file	foto.jpg	2024-05-31T22:58:29	null	1717189109000
file	inizio.mp4	null	2021-07-04	1625349600000
file	iphone.mov	2024-05-31T18:58:29	2024-05-31T18:58:29	1717174709000
file	mese13.mp4	null	null	null
file	mezzanotte.mp4	2024-06-01T02:00:00	null	1717200000000
file	mezzo.mp4	null	null	null
file	nessuna.mp4		null	null
file	nulla.jpg		null	null
file	ora25.mov	null	2024-05-01	null
file	solo.mkv	2023-03-04T06:06:07	null	1677906367000
file	storta.mov	null	2024-02-30T10:00:00	null
file	trattini.jpg	2024-12-19T18:10:19	null	null
file	utc.mp4	2024-11-01T00:30:00	null	1730417400000
file	vuoto.mts	null	null	null
file	zeri.jpg	2024-12-19	null	1734562800000
qt	x2024-05-31T18:58:29-0400y	2024-05-31T18:58:29
qt	2024-05-31T18:58:29+05:30	2024-05-31T18:58:29
qt	2024-05-31T00:00:00Z	null
qt	2019-01-01T01:01:01+0100	2019-01-01T01:01:01
qt	1999-01-01T01:01:01+0100	null
qt	2024-02-30T10:00:00+0100	2024-02-30T10:00:00
qt	nulla	null
video	20261007T001010.000Z	2026-10-07T02:10:10	Q
video	20241031T233000.000Z	2024-11-01T00:30:00	Q
video	20240101	2024-01-01	Q
video	20240101T	2024-01-01	Q
video	garbage		Q
video	19940101T000000.000Z		Q
video	00000000T000000.000Z		Q
video	20241301T100000.000Z	2025-01-01T11:00:00	Q
video			Q
video	null
""".trim()

    @Test fun stessiFileStessoTestoStessiMs() {
        val tz = java.util.TimeZone.getDefault()
        java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("Europe/Rome"))
        try {
            val ora = fotografia()
            val a = PRIMA.lines().map { it.trimEnd() }; val b = ora.lines().map { it.trimEnd() }
            val diverse = (0 until maxOf(a.size, b.size)).filter { a.getOrNull(it) != b.getOrNull(it) }.map { "prima: ${a.getOrNull(it)}\nora:   ${b.getOrNull(it)}" }
            assertTrue(diverse.isEmpty(), diverse.joinToString("\n"))
        } finally { java.util.TimeZone.setDefault(tz) }
    }

    /** Anti-sdoppio: la regex della data dell'iPhone e il formato UTC dei video stanno solo in LeggeData. */
    @Test fun unLettoreSolo() {
        var x: File? = File(System.getProperty("user.dir")).absoluteFile
        while (x != null && !File(x, "settings.gradle.kts").isFile) x = x.parentFile
        val r = x ?: error("radice")
        val copia = Regex("""\(20\\d\{2\}\)-\(\\d\{2\}\)-\(\\d\{2\}\)T|yyyyMMdd'T'HHmmss""")
        val fuori = listOf("app/src/main", "core/src", "desktop/src/main").map { File(r, it) }
            .flatMap { d -> d.walkTopDown().filter { it.isFile && it.name.endsWith(".kt") && it.name != "LeggeData.kt" && !it.path.contains("/jvmTest/") }.toList() }
            .flatMap { f -> f.readLines().filter { copia.containsMatchIn(it) }.map { f.name + ": " + it.trim().take(140) } }
        assertTrue(fuori.isEmpty(), "letture della data dentro fuori da LeggeData:\n" + fuori.joinToString("\n"))
    }

    /** #cc13 (b11) i tag EXIF della data si elencano in un posto per piattaforma ([dateExif]): mai una lista più corta altrove. */
    @Test fun unaListaDeiTagExif() {
        var x: File? = File(System.getProperty("user.dir")).absoluteFile
        while (x != null && !File(x, "settings.gradle.kts").isFile) x = x.parentFile
        val r = x ?: error("radice")
        val fuori = listOf("app/src/main", "core/src", "desktop/src/main").map { File(r, it) }
            .flatMap { d -> d.walkTopDown().filter { it.isFile && it.name.endsWith(".kt") && !it.name.startsWith("Piattaforma.") && !it.path.contains("/jvmTest/") }.toList() }
            .filter { f -> f.readText().contains("TAG_DATETIME") }.map { it.name }
        assertTrue(fuori.isEmpty(), "tag EXIF della data letti fuori da dateExif: $fuori")
    }
}
