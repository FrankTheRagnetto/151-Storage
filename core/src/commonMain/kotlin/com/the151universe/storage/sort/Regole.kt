package com.the151universe.storage.sort

import java.io.File

/**
 * Le regole del 151 Sorter (`~/Projects/the151-sorter/sorter.py`) riscritte una volta sola per il PC e il telefono
 * (tappa 2). Restano i nomi dei suoi file di servizio (si leggono, il formato è suo), le famiglie dei file e i
 * nomi liberi «foto (1).jpg» dello scarico dal telefono.
 */
object Smista {
    const val STATO = ".smistatore.json"
    const val GIORNALE = ".smistatore-date.json"
    const val NOME_TRASH = "_trash"

    val FOTO = setOf("jpg", "jpeg", "jpe", "jfif", "png", "gif", "bmp", "webp", "tif", "tiff", "heic", "heif", "avif", "jxl",
        "dng", "cr2", "cr3", "nef", "arw", "orf", "raf", "rw2", "pef", "srw")
    val VIDEO = setOf("mp4", "mov", "m4v", "avi", "mkv", "webm", "3gp", "mts", "m2ts", "wmv", "mpg", "mpeg", "flv", "ogv")
    val AUDIO = setOf("m4a", "mp3", "amr", "ogg", "opus", "wav", "3ga", "aac", "flac")
    val DOC = setOf("pdf", "doc", "docx", "odt", "rtf", "txt", "xls", "xlsx", "ods", "csv", "ppt", "pptx", "odp", "epub")

    /** L'estensione minuscola senza punto, come `Path.suffix`: «.bashrc» e «a.» non ne hanno. */
    fun ext(nome: String) = gamboCoda(nome).second.drop(1).lowercase()

    fun famiglia(nome: String): Famiglia = when (ext(nome)) {
        in FOTO -> Famiglia.FOTO
        in VIDEO -> Famiglia.VIDEO
        in AUDIO -> Famiglia.AUDIO
        in DOC -> Famiglia.DOC
        else -> Famiglia.ALTRO
    }

    /** Un posto libero per [nome] in [dir]: «foto (1).jpg» come il PC (`nome_libero`). */
    fun nomeLibero(dir: File, nome: String): File {
        val d = File(dir, nome)
        if (!d.exists()) return d
        val (gambo, coda) = gamboCoda(nome)
        var i = 1
        while (true) { val c = File(dir, "$gambo ($i)$coda"); if (!c.exists()) return c; i++ }
    }

    /** «foto.tar.gz» → («foto.tar», «.gz»), come `Path.stem/suffix`. */
    fun gamboCoda(nome: String): Pair<String, String> {
        val i = nome.lastIndexOf('.')
        return if (i <= 0 || i == nome.length - 1) nome to "" else nome.substring(0, i) to nome.substring(i)
    }
}

enum class Famiglia { FOTO, VIDEO, AUDIO, DOC, ALTRO }

class SortException(msg: String) : Exception(msg)
