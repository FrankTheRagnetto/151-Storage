package com.the151universe.storage

/**
 * Dove arriva ciò che si carica, uguale da telefono e PC. Se il cloud ha già le cartelle dell'utente (`Camera/`,
 * `Documents/To Sort`) si seguono quelle; un cloud qualunque riceve cartelle semplici.
 */
object Destinazioni {
    /** Il mese come lo vuole l'utente sul suo cloud: «Camera/2026/10 2026» (1B). */
    const val MEDIA = "Camera/{YYYY}/{MM} {YYYY}"
    const val DOCS = "Documents/To Sort"
    const val GENERIC_MEDIA = "Photos and videos/{YYYY}/{MM}"
    const val GENERIC_DOCS = "Documents"

    /** (cartella delle foto, cartella dei documenti) per questo cloud. Legge il cloud: fuori dal filo dello schermo. */
    fun per(drive: CloudDrive): Pair<String, String> {
        fun c(p: String) = try { drive.resolveDir(p, create = false) != null } catch (_: Exception) { false }
        return (if (c("Camera")) MEDIA else GENERIC_MEDIA) to (if (c(DOCS)) DOCS else GENERIC_DOCS)
    }
}
