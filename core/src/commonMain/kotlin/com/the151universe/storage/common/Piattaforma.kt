package com.the151universe.storage

/**
 * Le sole cose che il telefono e il PC fanno in modo diverso, per le regole comuni di 151 Storage.
 * Sul telefono sono quelle di Android, identiche a prima dello spostamento; sul PC le stesse regole scritte in Java.
 */
/** Come `android.net.Uri.encode`: lascia lettere, cifre e `-_.!~*'`, il resto in %XX (UTF-8). */
expect fun uriEncode(s: String): String

/** Come `android.net.Uri.decode`: %XX in UTF-8, il «+» resta «+». */
expect fun uriDecode(s: String): String

/** Il percorso decodificato di un indirizzo (`Uri.parse(s).path`). */
expect fun uriPath(s: String): String?

/** Il percorso ancora codificato (`Uri.parse(s).encodedPath`). */
expect fun uriEncodedPath(s: String): String?

/** Il tipo di un file dall'estensione (minuscola, senza punto); null = non lo sa. */
expect fun tipoDaEstensione(ext: String): String?

/**
 * Il tipo di un file dal nome, UNA regola per PC, telefono e schermi del telefono (b3, prima `Thumbs.mimeOf` ne
 * era una copia). [ripiegoFoto] = gli schermi del telefono (`Thumbs`): le foto che Android 8-11 non conosce ancora
 * ([Tipi.FOTO_EXT]: AVIF, JPEG XL, RAW recenti) sono foto anche lì. Il resto (core, PC) com'era: senza.
 */
fun mimePerNome(name: String, ripiegoFoto: Boolean = false): String {
    val ext = name.substringAfterLast('.', "").lowercase(java.util.Locale.ROOT)
    return tipoDaEstensione(ext)
        ?: when (ext) { "heic", "heif" -> "image/heic"; "mkv" -> "video/x-matroska"; "lrv" -> "video/mp4"
            else -> (if (ripiegoFoto) Tipi.FOTO_EXT[ext] else null) ?: "application/octet-stream" }
}

expect object Diario {
    fun w(tag: String, msg: String)
    fun i(tag: String, msg: String)
}

/** Dove l'app tiene le sue cose: sul telefono il Context di Android, sul PC la sua casa. */
expect abstract class Context

/** Il numero del processo, per i file provvisori accanto al bersaglio. */
expect fun processoId(): Long

/** Testo scritto atomico ([scriviAtomico] col provvisorio). */
fun scriviAtomico(target: java.io.File, text: String, nascosto: Boolean = false) = scriviAtomico(target, nascosto) { it.writeText(text) }

/**
 * #cc13 la scrittura atomica UNICA di telefono e PC (prima 8 copie, UnaScritturaTest le vieta): [scrivi] riempie un
 * provvisorio accanto (PID e filo nel nome: due fili non si pestano; [nascosto] = col punto davanti, per le cartelle che
 * qualcuno elenca: foto dell'utente, copia del cloud, config), poi una rinomina che sostituisce. Scrivere male = l'eccezione
 * di [scrivi]; rinomina fallita = IOException «not saved». In tutti e due i casi il provvisorio sparisce e il vecchio
 * file non si tocca. 30/11 (TelefonoTest): prima una rinomina fallita (al posto del file una cartella piena) passava
 * in silenzio, e il giornale delle date risultava «scritto» senza esserci.
 */
fun scriviAtomico(target: java.io.File, nascosto: Boolean = false, scrivi: (java.io.File) -> Unit) {
    target.parentFile?.mkdirs()
    @Suppress("DEPRECATION")
    val tmp = java.io.File(target.parentFile, (if (nascosto) "." else "") + "${target.name}.${processoId()}.${Thread.currentThread().id}.tmp")
    try { scrivi(tmp) } catch (e: Throwable) { tmp.delete(); throw e }
    try {
        java.nio.file.Files.move(tmp.toPath(), target.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE)
    } catch (e: Exception) { tmp.delete(); throw java.io.IOException("not saved: ${target.name}", e) }
}

/** La cartella dei dati dell'app: `filesDir` del telefono, `$XDG_DATA_HOME/151-storage` sul PC. */
expect fun cartellaDati(ctx: Context): java.io.File

/** La data scritta dentro un video come la dà `MediaMetadataRetriever` («20261007T001010.000Z»), o null. Errore = eccezione. */
expect fun dataVideoDentro(f: java.io.File): String?

/** DateTimeOriginal, DateTimeDigitized e DateTime di una foto, in quest'ordine (null dove mancano). Errore = eccezione. */
expect fun dateExif(f: java.io.File): List<String?>

/** I grigi di un'immagine a piena misura (luminanza 299/587/114, 0..255000), riga per riga. */
class Grigi(val w: Int, val h: Int, val lum: IntArray)

/** L'immagine [f] letta tutta in [Grigi] (il decoder della piattaforma; il resto è uguale ovunque). null = non si legge. */
expect fun grigiDi(f: java.io.File): Grigi?

/** dHash di un'immagine: 9×8 grigi, ogni punto più chiaro del vicino a destra = 1 (la prima di [impronte128]). null = non si legge. */
fun impronta9x8(f: java.io.File): Long? = impronte128(f)?.get(0)

/** le DUE impronte dHash (64 bit l'una) di un'immagine: gradiente orizzontale (9×8, come [impronta9x8]) e
 *  verticale (8×9, ogni punto più chiaro del vicino SOTTO = 1). Due assi sbagliano insieme molto più di rado di uno
 *  (misura sulla libreria dell'utente, log 07/12). null = non si legge.
 *  la riduzione è QUI, uguale per PC e telefono ([impronteDi], media d'area); prima ognuno la sua (il PC
 *  bilineare di Java2D in due passi, il telefono inSampleSize + createScaledBitmap), e la stessa anteprima dava impronte
 *  diverse: Similar 516 gruppi sul PC, 248 sul telefono, sullo stesso cloud. */
fun impronte128(f: java.io.File): LongArray? = try { grigiDi(f)?.let { impronteDi(it) } } catch (_: Exception) { null }

/** Le due impronte dai grigi: media d'area in 9×8 e 8×9 (ogni punto dell'immagine conta, niente campioni a caso). */
fun impronteDi(g: Grigi): LongArray {
    fun media(cw: Int, ch: Int): LongArray {
        val out = LongArray(cw * ch)
        for (cy in 0 until ch) {
            val y0 = cy * g.h / ch; val y1 = maxOf(y0 + 1, (cy + 1) * g.h / ch)
            for (cx in 0 until cw) {
                val x0 = cx * g.w / cw; val x1 = maxOf(x0 + 1, (cx + 1) * g.w / cw)
                var s = 0L
                for (y in y0 until minOf(y1, g.h)) { val r = y * g.w; for (x in x0 until minOf(x1, g.w)) s += g.lum[r + x] }
                out[cy * cw + cx] = s * 64 / ((minOf(y1, g.h) - y0).coerceAtLeast(1) * (minOf(x1, g.w) - x0).coerceAtLeast(1))
            }
        }
        return out
    }
    val o = media(9, 8)
    var h0 = 0L; var bit = 0
    for (y in 0 until 8) for (x in 0 until 8) { if (o[y * 9 + x] > o[y * 9 + x + 1]) h0 = h0 or (1L shl bit); bit++ }
    val v = media(8, 9)
    var h1 = 0L; bit = 0
    for (y in 0 until 8) for (x in 0 until 8) { if (v[y * 8 + x] > v[(y + 1) * 8 + x]) h1 = h1 or (1L shl bit); bit++ }
    return longArrayOf(h0, h1)
}

/** La lista JSON della 0.10.28 e prima → righe di [ListFile] in [out], a flusso. Solo il telefono l'ha mai avuta. */
expect fun listaVecchia(old: java.io.File, out: java.io.File)

/**
 * le prove vivono in
 * [Nascosti.PROVE], nascosta come ogni nome col punto. Solo il telefono di prova la vede, e solo quando il guardiano lo
 * chiede (`adb shell setprop debug.storage151.prove 1`, si spegne a ogni riavvio); il PC e il telefono mai.
 */
expect fun proveVisibili(): Boolean

object Nascosti {
    const val PROVE = ".151-prove"
    /** Un nome che l'elenco delle cartelle del cloud non mostra. */
    fun nascosto(n: String): Boolean = n.startsWith('.') && !(n == PROVE && proveVisibili())
    /**
     * un nome che NESSUNA vista mostra né conta (elenchi, livello, Random, Duplicates): i nascosti e le
     * .AAE (le modifiche di Foto di Apple, accanto alla foto). Non è [nascosto]: i drive le elencano ancora, così spostare
     * o cancellare una cartella se le porta dietro e una cartella con sole AAE non sembra vuota.
     */
    fun fuoriVista(n: String): Boolean = nascosto(n) || n.endsWith(".aae", ignoreCase = true)
}
