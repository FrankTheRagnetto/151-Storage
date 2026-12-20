package com.the151universe.storage

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * #cc13 (b3) UNA regola «che tipo è / è foto o video»: [mimePerNome] e [Tipi.isMedia], con la tabella [Tipi.FOTO_EXT]
 * (prima in `Apri`) come unica fonte. Gli schermi del telefono (`Thumbs.mimeOf/isMedia`) erano una copia col ripiego
 * delle foto; ora passano [ripiegoFoto] = true. La prova: per OGNI estensione conosciuta, maiuscole comprese, il tipo e
 * «è media» sono quelli di prima, sia per gli schermi del telefono sia per core e PC (le regole di prima sono qui sotto,
 * copiate com'erano, sulla stessa tabella di sistema [tipoDaEstensione]).
 */
class UnTipoTest {
    /** La tabella di `Apri.FOTO_EXT` com'era il 13/12 (b1123ef): deve restare uguale, voce per voce. */
    private val FOTO_PRIMA = linkedMapOf(
        "jpg" to "image/jpeg", "jpeg" to "image/jpeg", "jpe" to "image/jpeg", "jfif" to "image/jpeg",
        "png" to "image/png", "gif" to "image/gif", "webp" to "image/webp",
        "heic" to "image/heic", "heif" to "image/heif", "avif" to "image/avif", "jxl" to "image/jxl",
        "bmp" to "image/bmp", "ico" to "image/x-icon",
        "dng" to "image/x-adobe-dng", "cr2" to "image/x-canon-cr2", "cr3" to "image/x-canon-cr3",
        "nef" to "image/x-nikon-nef", "nrw" to "image/x-nikon-nrw", "arw" to "image/x-sony-arw",
        "srf" to "image/x-sony-srf", "sr2" to "image/x-sony-sr2", "orf" to "image/x-olympus-orf",
        "rw2" to "image/x-panasonic-rw2", "pef" to "image/x-pentax-pef", "srw" to "image/x-samsung-srw",
        "raf" to "image/x-fuji-raf",
    )

    /** `Thumbs.mimeOf` del telefono prima di #cc13 (MimeTypeMap = [tipoDaEstensione]). */
    private fun telefonoPrima(name: String): String {
        val ext = name.substringAfterLast('.', "").lowercase(java.util.Locale.ROOT)
        return tipoDaEstensione(ext)
            ?: when (ext) { "heic", "heif" -> "image/heic"; "mkv" -> "video/x-matroska"; "lrv" -> "video/mp4"; else -> FOTO_PRIMA[ext.lowercase(java.util.Locale.ROOT)] ?: "application/octet-stream" }
    }
    /** `mimePerNome` di core prima di #cc13. */
    private fun corePrima(name: String): String {
        val ext = name.substringAfterLast('.', "").lowercase(java.util.Locale.ROOT)
        return tipoDaEstensione(ext)
            ?: when (ext) { "heic", "heif" -> "image/heic"; "mkv" -> "video/x-matroska"; "lrv" -> "video/mp4"; else -> "application/octet-stream" }
    }
    private fun mediaPrima(name: String, mime: String) = (mime.startsWith("image/") || mime.startsWith("video/")) &&
        name.substringAfterLast('.', "").lowercase(java.util.Locale.ROOT) !in setOf("svg", "tif", "tiff", "psd")

    /** Ogni estensione che il progetto nomina da qualche parte, più qualche nome strano. */
    private val ESTENSIONI: List<String> by lazy {
        val r = radice()
        val parole = Regex(""""([a-z0-9]{1,9})"""")
        val dalCodice = listOf("app/src/main", "core/src/commonMain", "core/src/jvmMain", "desktop/src/main").map { File(r, it) }
            .flatMap { d -> d.walkTopDown().filter { it.isFile && it.name.endsWith(".kt") }.toList() }
            .flatMap { f -> parole.findAll(f.readText()).map { it.groupValues[1] }.toList() }.toSet()
        (dalCodice + FOTO_PRIMA.keys + listOf("lrv", "mkv", "heif", "xyz", "")).sorted()
    }

    private fun radice(): File {
        var d: File? = File(System.getProperty("user.dir")).absoluteFile
        while (d != null && !File(d, "settings.gradle.kts").isFile) d = d.parentFile
        return d ?: error("radice del progetto non trovata")
    }

    @Test fun laTabellaNonCambia() = assertEquals(FOTO_PRIMA.toList(), Tipi.FOTO_EXT.toList())

    @Test fun ogniEstensioneComePrima() {
        assertTrue(ESTENSIONI.size > 300, "estensioni enumerate: ${ESTENSIONI.size}")
        val diversi = ArrayList<String>()
        for (e in ESTENSIONI) for (n in listOf("x.$e", "X.${e.uppercase()}", "a.b.$e")) {
            if (mimePerNome(n, ripiegoFoto = true) != telefonoPrima(n)) diversi += "telefono $n: ${mimePerNome(n, true)} ≠ ${telefonoPrima(n)}"
            if (mimePerNome(n) != corePrima(n)) diversi += "core $n: ${mimePerNome(n)} ≠ ${corePrima(n)}"
            if (Tipi.isMedia(n, ripiegoFoto = true) != mediaPrima(n, telefonoPrima(n))) diversi += "telefono isMedia $n"
            if (Tipi.isMedia(n) != mediaPrima(n, corePrima(n))) diversi += "core isMedia $n"
        }
        assertTrue(diversi.isEmpty(), diversi.joinToString("\n"))
        // gli insiemi «è media», scritti: il ripiego fa la differenza solo sulle foto che il sistema non conosce
        val tel = ESTENSIONI.filter { Tipi.isMedia("x.$it", true) }.toSet(); val core = ESTENSIONI.filter { Tipi.isMedia("x.$it") }.toSet()
        assertTrue(core.all { it in tel })
        assertEquals(FOTO_PRIMA.keys.filter { tipoDaEstensione(it) == null && it !in setOf("heic", "heif") }.toSet(), tel - core)
    }

    /** Il ripiego di `Thumbs` non si riscrive fuori da Piattaforma.kt (la copia di prima stava in Media.kt). */
    @Test fun unaRegolaSola() {
        val r = radice()
        val copia = Regex(""""lrv"\s*->""")
        val fuori = listOf("app/src/main", "core/src", "desktop/src/main").map { File(r, it) }
            .flatMap { d -> d.walkTopDown().filter { it.isFile && it.name.endsWith(".kt") && it.name != "Piattaforma.kt" && !it.path.contains("/jvmTest/") }.toList() }
            .filter { f -> f.readLines().any { l -> !l.trimStart().startsWith("*") && !l.trimStart().startsWith("//") && copia.containsMatchIn(l) } }
        assertTrue(fuori.isEmpty(), "una copia della regola del tipo: " + fuori.map { it.name })
        assertFalse(File(r, "app/src/main/java/com/the151universe/storage/shell/Apri.kt").readText().contains("\"image/x-fuji-raf\""), "la tabella delle foto torna in Apri")
    }
}
