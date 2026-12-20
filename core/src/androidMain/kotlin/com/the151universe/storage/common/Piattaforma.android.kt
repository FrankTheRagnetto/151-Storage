package com.the151universe.storage

// Sul telefono: Android come prima dello spostamento nel pezzo comune, nessun cambio di comportamento.
actual fun uriEncode(s: String): String = android.net.Uri.encode(s)
actual fun uriDecode(s: String): String = android.net.Uri.decode(s)
actual fun uriPath(s: String): String? = android.net.Uri.parse(s).path
actual fun uriEncodedPath(s: String): String? = android.net.Uri.parse(s).encodedPath

actual fun tipoDaEstensione(ext: String): String? = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)

actual object Diario {
    actual fun w(tag: String, msg: String) { android.util.Log.w(tag, msg) }
    actual fun i(tag: String, msg: String) { android.util.Log.i(tag, msg) }
}

actual typealias Context = android.content.Context

actual fun processoId(): Long = android.os.Process.myPid().toLong()

actual fun cartellaDati(ctx: Context): java.io.File = ctx.filesDir

actual fun dataVideoDentro(f: java.io.File): String? {
    val r = android.media.MediaMetadataRetriever()
    try { r.setDataSource(f.path); return r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DATE) } finally { r.release() }
}

actual fun dateExif(f: java.io.File): List<String?> = dateExif(android.media.ExifInterface(f.path))

/** #cc13 (b11) i tre tag della legge da un ExifInterface già aperto (anche dai primi byte di una foto del cloud): UNA lista. */
fun dateExif(ex: android.media.ExifInterface): List<String?> =
    listOf(ex.getAttribute(android.media.ExifInterface.TAG_DATETIME_ORIGINAL), ex.getAttribute(android.media.ExifInterface.TAG_DATETIME_DIGITIZED),
        ex.getAttribute(android.media.ExifInterface.TAG_DATETIME))

/** i grigi a piena misura (l'anteprima è di 512 px); la riduzione e le impronte sono in comune ([impronteDi]). */
actual fun grigiDi(f: java.io.File): Grigi? {
    val b = android.graphics.BitmapFactory.decodeFile(f.path) ?: return null
    try {
        val w = b.width; val h = b.height
        val px = IntArray(w * h); b.getPixels(px, 0, w, 0, 0, w, h)
        for (i in px.indices) { val c = px[i]; px[i] = (c shr 16 and 0xff) * 299 + (c shr 8 and 0xff) * 587 + (c and 0xff) * 114 }
        return Grigi(w, h, px)
    } finally { b.recycle() }
}

actual fun listaVecchia(old: java.io.File, out: java.io.File) {
    android.util.JsonReader(old.bufferedReader()).use { r -> out.bufferedWriter().use { w ->
        r.beginObject()
        while (r.hasNext()) {
            if (r.nextName() != "entries") { r.skipValue(); continue }
            r.beginObject()
            while (r.hasNext()) {
                val d = r.nextName()
                r.beginArray()
                while (r.hasNext()) {
                    var name = ""; var isDir = false; var size = -1L; var mtime = 0L
                    r.beginObject()
                    while (r.hasNext()) when (r.nextName()) {
                        "name" -> name = r.nextString(); "type" -> isDir = r.nextString() == "directory"
                        "size" -> size = r.nextLong(); "mtime" -> mtime = r.nextLong(); else -> r.skipValue()
                    }
                    r.endObject()
                    if (name.isNotEmpty()) ListFile.row(w, d, name, isDir, size, mtime)
                }
                r.endArray()
            }
            r.endObject()
        }
        r.endObject()
    } }
}

actual fun proveVisibili(): Boolean = try {
    (Class.forName("android.os.SystemProperties").getMethod("get", String::class.java).invoke(null, "debug.storage151.prove") as? String) == "1"
} catch (_: Exception) { false }
