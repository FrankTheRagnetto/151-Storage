package com.the151universe.storage

import java.util.Locale

/**
 * Le linguette, nell'ordine in cui compaiono (v6.1, prova di): solo quelle che si capiscono a colpo
 * d'occhio. Un foglio di calcolo sta con Excel e un testo con Word anche se viene da LibreOffice o da Apple;
 * email, ebook, fumetti, disegni e il resto vanno in «Altro» (si aprono come prima, cambia solo dove stanno).
 */
enum class Cat(val label: String) {
    ALL("All"), PDF("PDF"), WORD("Word"), EXCEL("Excel"), PPT("PowerPoint"), AUDIO("Audio"), TEXT("Text"),
    ARCHIVE("Archives"), OTHER("Other");

    /**
     * #cl12 la sola regola linguetta ↔ file di Docs, PC e telefono: «All» = davvero tutti (la somma delle linguette), ogni
     * altra linguetta = i file del suo tipo. Prima l'audio stava solo nella sua linguetta e fuori da «All» (318 contro una
     * somma di 394, l'utente non poteva capire perché).
     */
    fun tiene(c: Cat): Boolean = this == ALL || c == this
}

/** I tipi dei file per nome: le stesse linguette e gli stessi bollini sul telefono e sul PC. */
object Tipi {
    private val EXT_CAT: Map<String, Cat> = buildMap {
        fun put(c: Cat, vararg e: String) = e.forEach { put(it, c) }
        put(Cat.PDF, "pdf")
        put(Cat.WORD, "doc", "docx", "docm", "dot", "dotx", "odt", "ott", "rtf", "pages")
        put(Cat.EXCEL, "xls", "xlsx", "xlsm", "xlsb", "xltx", "ods", "fods", "csv", "tsv", "numbers")
        put(Cat.PPT, "ppt", "pptx", "pptm", "pps", "ppsx", "potx", "odp", "key")
        // testo semplice, note, pagine web e codice: tutto quello che si legge come testo
        put(Cat.TEXT, "txt", "text", "md", "markdown", "log", "html", "htm", "xhtml", "mht", "mhtml", "srt", "vtt",
            "tex", "bib", "rst", "org", "adoc", "asciidoc", "nfo",
            "json", "jsonl", "ndjson", "xml", "yaml", "yml", "toml", "ini", "cfg", "conf", "properties", "env",
            "sql", "diff", "patch", "js", "mjs", "ts", "tsx", "jsx", "kt", "kts",
            "java", "gradle", "py", "sh", "bash", "c", "h", "cpp", "hpp", "cs", "go", "rs", "rb", "php", "lua", "swift",
            "dart", "css", "scss", "gd", "ps1", "bat", "dockerfile", "makefile", "cmake", "vue", "svelte")
        put(Cat.ARCHIVE, "zip", "7z", "rar", "tar", "gz", "tgz", "bz2", "xz", "zst", "apk")
        put(Cat.OTHER, "svg", "tif", "tiff", "psd", "eps", "ai", "xps", "oxps", "drawio", "dio", "excalidraw",
            "url", "webloc", "desktop", "torrent", "pem", "crt", "cer", "p7m", "p7s", "ttf", "otf", "woff", "woff2",
            "eml", "msg", "vcf", "ics", "epub", "mobi", "azw", "azw3", "fb2", "cbz", "cbr", "cb7",
            "ipynb", "geojson", "gpx", "kml", "kmz")
        put(Cat.AUDIO, "mp3", "m4a", "aac", "ogg", "oga", "opus", "flac", "wav", "amr", "mid", "midi")
    }

    /** Categoria per estensione, o null se Storage non sa aprire quel tipo. */
    fun catOf(ext: String): Cat? = EXT_CAT[ext]

    fun extOf(name: String): String = name.substringAfterLast('.', "").lowercase(Locale.ROOT)

    /** Sezione di un nome di file; un nome senza tipo noto va in «Altro». */
    fun catOfName(name: String): Cat = catOf(extOf(name)) ?: Cat.OTHER

    /** Testo del bollino: l'estensione, al massimo 4 lettere. */
    fun badgeText(name: String): String {
        val ext = extOf(name)
        return when {
            ext.isEmpty() -> "?"
            ext == "jpeg" -> "JPG"
            ext == "markdown" -> "MD"
            else -> ext.take(4).uppercase(Locale.ROOT)
        }
    }

    /**
     * che cos'è un file, a parole, UNA regola per PC e telefono (Info, Docs, il
     * lettore): «Photo JPG», «Video MP4», «Audio MP3», «Word», «Excel», «PowerPoint», «PDF», «Text MD», «Archive ZIP»,
     * se no l'estensione («SVG»), o «File». Prima tre funzioni (telefono FileOps e ViewerActivity, PC Dialoghi) e il PC
     * diceva «DOCX» dove il telefono diceva «Word».
     */
    fun tipoDetto(name: String): String {
        val ext = extOf(name).let { if (it == "jpeg") "jpg" else it }.uppercase(Locale.ROOT)
        val mime = mimePerNome(name)
        return when {
            mime.startsWith("image/") && extOf(name) !in setOf("svg") -> "Photo $ext".trim()
            mime.startsWith("video/") -> "Video $ext".trim()
            else -> when (catOfName(name)) {
                Cat.PDF -> "PDF"; Cat.WORD -> "Word"; Cat.EXCEL -> "Excel"; Cat.PPT -> "PowerPoint"
                Cat.AUDIO -> "Audio $ext".trim()
                Cat.TEXT -> "Text $ext".trim()
                Cat.ARCHIVE -> if (ext == "APK") "Android app (APK)" else "Archive $ext".trim()
                else -> if (mime.startsWith("audio/")) "Audio $ext".trim() else ext.ifEmpty { "File" }
            }
        }
    }

    /** Foto o video. [ripiegoFoto]: gli schermi del telefono, vedi [mimePerNome]. */
    fun isMedia(name: String, ripiegoFoto: Boolean = false): Boolean = mimePerNome(name, ripiegoFoto).let { it.startsWith("image/") || it.startsWith("video/") } &&
        extOf(name) !in setOf("svg", "tif", "tiff", "psd")

    /**
     * Estensione → tipo, per le foto che Android 8-11 non conosce ancora (AVIF, JPEG XL, RAW recenti). La tabella UNICA
     * (b3, prima stava in `Apri`): il manifest del telefono la dichiara (`ApriTest`), [mimePerNome] la usa da ripiego.
     */
    val FOTO_EXT: Map<String, String> = linkedMapOf(
        "jpg" to "image/jpeg", "jpeg" to "image/jpeg", "jpe" to "image/jpeg", "jfif" to "image/jpeg",
        "png" to "image/png", "gif" to "image/gif", "webp" to "image/webp",
        "heic" to "image/heic", "heif" to "image/heif", "avif" to "image/avif", "jxl" to "image/jxl",
        "bmp" to "image/bmp", "ico" to "image/x-icon",
        // RAW delle fotocamere: i tipi che usa Android (MimeTypeMap) quando li conosce
        "dng" to "image/x-adobe-dng", "cr2" to "image/x-canon-cr2", "cr3" to "image/x-canon-cr3",
        "nef" to "image/x-nikon-nef", "nrw" to "image/x-nikon-nrw", "arw" to "image/x-sony-arw",
        "srf" to "image/x-sony-srf", "sr2" to "image/x-sony-sr2", "orf" to "image/x-olympus-orf",
        "rw2" to "image/x-panasonic-rw2", "pef" to "image/x-pentax-pef", "srw" to "image/x-samsung-srw",
        "raf" to "image/x-fuji-raf",
    )
}
