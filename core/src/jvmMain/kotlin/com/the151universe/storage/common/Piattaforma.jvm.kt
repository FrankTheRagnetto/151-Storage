package com.the151universe.storage

import java.io.ByteArrayOutputStream

private const val LIBERI = "-_.!~*'()"
private const val HEX = "0123456789ABCDEF"

actual fun uriEncode(s: String): String {
    val out = StringBuilder()
    for (b in s.toByteArray(Charsets.UTF_8)) {
        val c = b.toInt() and 0xff
        val ch = c.toChar()
        if (c < 0x80 && (ch in 'a'..'z' || ch in 'A'..'Z' || ch in '0'..'9' || ch in LIBERI)) out.append(ch)
        else out.append('%').append(HEX[c shr 4]).append(HEX[c and 15])
    }
    return out.toString()
}

actual fun uriDecode(s: String): String {
    if ('%' !in s) return s
    val out = ByteArrayOutputStream()
    var i = 0
    while (i < s.length) {
        val ch = s[i]
        if (ch == '%' && i + 2 < s.length) {
            val h = s.substring(i + 1, i + 3).toIntOrNull(16)
            if (h != null) { out.write(h); i += 3; continue }
        }
        out.write(ch.toString().toByteArray(Charsets.UTF_8))
        i++
    }
    return out.toString(Charsets.UTF_8)
}

private fun pathPart(s: String): String {
    val scheme = s.indexOf("://")
    val start = if (scheme < 0) 0 else s.indexOf('/', scheme + 3).let { if (it < 0) s.length else it }
    val end = s.indexOfAny(charArrayOf('?', '#'), start).let { if (it < 0) s.length else it }
    return s.substring(start, end)
}

actual fun uriPath(s: String): String? = pathPart(s).ifEmpty { null }?.let { uriDecode(it) }
actual fun uriEncodedPath(s: String): String? = pathPart(s).ifEmpty { null }

private val TIPI = mapOf(
    // i RAW delle macchine fotografiche sono foto (un .CR2 si apriva in Krita): vips li legge (dcrawload)
    "cr2" to "image/x-canon-cr2", "cr3" to "image/x-canon-cr3", "nef" to "image/x-nikon-nef", "arw" to "image/x-sony-arw",
    "dng" to "image/x-adobe-dng", "raf" to "image/x-fuji-raf", "orf" to "image/x-olympus-orf", "rw2" to "image/x-panasonic-rw2",
    "jpg" to "image/jpeg", "jpeg" to "image/jpeg", "png" to "image/png", "gif" to "image/gif", "webp" to "image/webp",
    "bmp" to "image/bmp", "svg" to "image/svg+xml", "tif" to "image/tiff", "tiff" to "image/tiff", "dng" to "image/x-adobe-dng",
    "mp4" to "video/mp4", "m4v" to "video/mp4", "mov" to "video/quicktime", "3gp" to "video/3gpp", "webm" to "video/webm",
    "avi" to "video/avi", "ts" to "video/mp2ts", "mp3" to "audio/mpeg",
    // 01/12 («ogni tipo si vede dentro»): questi finivano in «can't be shown here»; vips e mpv li leggono già
    "avif" to "image/avif", "mts" to "video/mp2t", "m2ts" to "video/mp2t", "mkv" to "video/x-matroska", "wmv" to "video/x-ms-wmv",
    "flv" to "video/x-flv", "mpg" to "video/mpeg", "mpeg" to "video/mpeg", "vob" to "video/mpeg", "ogv" to "video/ogg", "m4a" to "audio/mp4", "ogg" to "audio/ogg",
    "wav" to "audio/x-wav", "flac" to "audio/flac", "pdf" to "application/pdf", "txt" to "text/plain", "md" to "text/markdown",
    "html" to "text/html", "htm" to "text/html", "csv" to "text/csv", "json" to "application/json", "zip" to "application/zip",
    "doc" to "application/msword", "docx" to "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
    "xls" to "application/vnd.ms-excel", "xlsx" to "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
    "ppt" to "application/vnd.ms-powerpoint", "pptx" to "application/vnd.openxmlformats-officedocument.presentationml.presentation",
    "apk" to "application/vnd.android.package-archive",
)

actual fun tipoDaEstensione(ext: String): String? = TIPI[ext]

actual object Diario {
    actual fun w(tag: String, msg: String) { System.err.println("$tag: $msg") }
    actual fun i(tag: String, msg: String) { System.err.println("$tag: $msg") }
}

/** Sul PC il «Context» è solo la casa dell'app: la cartella dei dati. */
actual abstract class Context { abstract val filesDir: java.io.File }

/** La casa dell'app sul PC (o una cartella a caso nelle prove). */
class CasaDati(override val filesDir: java.io.File) : Context()

actual fun processoId(): Long = ProcessHandle.current().pid()

actual fun cartellaDati(ctx: Context): java.io.File = ctx.filesDir.apply { mkdirs() }

/** Come `MediaMetadataRetriever.METADATA_KEY_DATE`: «creation_time» del video (ffprobe) scritto «20261007T001010.000Z». */
actual fun dataVideoDentro(f: java.io.File): String? {
    val p = ProcessBuilder("ffprobe", "-v", "error", "-show_entries", "format_tags=creation_time", "-of", "default=nw=1:nk=1", f.path)
        .redirectErrorStream(true).start()
    val out = p.inputStream.bufferedReader().readText().trim()
    if (!p.waitFor(30, java.util.concurrent.TimeUnit.SECONDS)) { p.destroyForcibly(); throw java.io.IOException("ffprobe: timeout") }
    if (p.exitValue() != 0) throw java.io.IOException("ffprobe: ${out.take(200)}")
    val m = Regex("""^(\d{4})-(\d{2})-(\d{2})[T ](\d{2}):(\d{2}):(\d{2})""").find(out) ?: return null
    val g = m.groupValues
    return "${g[1]}${g[2]}${g[3]}T${g[4]}${g[5]}${g[6]}.000Z"
}

actual fun dateExif(f: java.io.File): List<String?> {
    val md = com.drew.imaging.ImageMetadataReader.readMetadata(f)
    val sub = md.getDirectoriesOfType(com.drew.metadata.exif.ExifSubIFDDirectory::class.java)
    fun tag(t: Int) = sub.firstNotNullOfOrNull { it.getString(t) }
    val ifd0 = md.getFirstDirectoryOfType(com.drew.metadata.exif.ExifIFD0Directory::class.java)
    return listOf(tag(com.drew.metadata.exif.ExifSubIFDDirectory.TAG_DATETIME_ORIGINAL), tag(com.drew.metadata.exif.ExifSubIFDDirectory.TAG_DATETIME_DIGITIZED),
        ifd0?.getString(com.drew.metadata.exif.ExifIFD0Directory.TAG_DATETIME))
}

/** i grigi a piena misura; la riduzione e le impronte sono in comune ([impronteDi]). */
actual fun grigiDi(f: java.io.File): Grigi? = javax.imageio.ImageIO.read(f)?.let { src ->
    val w = src.width; val h = src.height
    val px = src.getRGB(0, 0, w, h, null, 0, w)
    Grigi(w, h, IntArray(px.size) { i -> val c = px[i]; (c shr 16 and 0xff) * 299 + (c shr 8 and 0xff) * 587 + (c and 0xff) * 114 })
}

actual fun listaVecchia(old: java.io.File, out: java.io.File) { throw UnsupportedOperationException("old list format: phone only") }

actual fun proveVisibili(): Boolean = false
