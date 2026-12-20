package com.the151universe.storage

import java.util.Calendar
import java.util.Locale

/**
 * Quando è stata scattata una foto o girato un video (il mese d'arrivo di un caricamento, la data di Media e Info sul
 * disco): dal 05/12 è la [LeggeData], la stessa di ogni altra vista. Qui restano i mesi inglesi e [fill].
 */
object ShotDate {
    /** I mesi delle cartelle sul cloud sono in inglese, scritti a mano (Sorter `MESI_EN`), mai la lingua del telefono: [Scritte.MESI]. */
    private val MONTHS_EN = Scritte.MESI

    /**
     * la [LeggeData], una per tutti (prima qui «vince il giorno più vecchio», diversa dal Cloud e dal Sorter).
     * [mediaStoreTaken] vale come «dentro il file» quando il file non si legge.
     */
    @Suppress("UNUSED_PARAMETER")
    fun of(path: String?, name: String, mime: String?, mediaStoreTaken: Long, mtime: Long): Long {
        val f = path?.let { java.io.File(it) }
        val utente = f?.let { RegistroDate.attivo?.data(LeggeData.chiaveDi(it)) }
        val dentro = f?.takeIf { it.isFile }?.let { LeggeData.dentro(it) } ?: mediaStoreTaken.takeIf { it > 0 }
        return LeggeData.elegge(utente, dentro, LeggeData.nome(name), path?.let { LeggeData.cartella(it.substringBeforeLast('/', "")) }, mtime)?.ms
            ?: System.currentTimeMillis()
    }

    /**
     * la legge SENZA aprire il file, per le liste lunghe (Media legge migliaia di voci: l'EXIF ce l'ha già
     * dato MediaStore come [taken]): registro > taken > nome > cartella > orologio. Prima Media ordinava e
     * raggruppava con taken ?: mtime e la stessa foto stava in un mese in griglia e in un altro nel visore.
     */
    fun diLista(path: String?, name: String, taken: Long, mtime: Long): Long {
        val k = path?.let { LeggeData.chiaveDi(java.io.File(it)) }
        val utente = k?.let { RegistroDate.attivo?.data(it) }
        return LeggeData.elegge(utente, taken.takeIf { it > 0 }, LeggeData.nome(name),
            path?.let { LeggeData.cartella(it.substringBeforeLast('/', "")) }, mtime,
            k?.let { RegistroDate.attivo?.qui(it) } == true)?.ms ?: (if (taken > 0) taken else mtime)
    }

    /** "Photos/{YYYY}/{MM} {YYYY}" → "Photos/2026/10 2026" ({Month} = "October"). */
    fun fill(template: String, t: Long): String {
        val cal = Calendar.getInstance().apply { timeInMillis = t }
        val y = cal.get(Calendar.YEAR)
        val m = cal.get(Calendar.MONTH)
        return template.replace("{YYYY}", y.toString())
            .replace("{MM}", String.format(Locale.ROOT, "%02d", m + 1))
            .replace("{Month}", MONTHS_EN[m])
    }
}
