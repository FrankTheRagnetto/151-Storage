package com.the151universe.storage.pc

import com.the151universe.storage.CloudDrive
import com.the151universe.storage.CloudEntry
import com.the151universe.storage.TrashItem

/** I posti che non sono cartelle vere (sul telefono in cima alla radice, `CloudPane.decorateRoot`; sul PC nella colonna a sinistra). */
object Speciali {
    const val FAVS = "v:favs"
    /** «Whole library» anche sul PC, come la prima icona della fila del telefono. */
    const val ALL = "v:all"
    const val TRASH = "v:trash"
    const val RANDOM = "v:random"
    const val RANDOMDAY = "v:randomday"
    const val TODAY = "v:today"
    const val DUPS = "v:dups"
    const val SIMILAR = "v:similar"
    /** La ricerca in tutto il cloud; la parola cercata sta nel percorso della briciola. */
    const val CERCA = "v:search"
    /** Le funzioni della lista di tutto il cloud, coi nomi del telefono (`v_random`, `v_random_day`, `v_today`, `v_dups`). */
    val FUNZIONI = listOf(ALL to "WHOLE LIBRARY", RANDOM to "RANDOM", RANDOMDAY to "RANDOM DAY", TODAY to "ON THIS DAY", DUPS to "DUPLICATES", SIMILAR to "SIMILAR")
    // ogni posto la sua icona; le stesse del telefono (app/Fila.kt) — il dado è
    // Random day, il calendario semplice On this day (prima sul PC il calendario era Random day)
    fun icona(ref: String) = when (ref) { ALL -> "ic_libreria"; RANDOM -> "ic_shuffle"; DUPS -> "ic_copy"; SIMILAR -> "ic_compare"; TODAY -> "ic_today"; RANDOMDAY -> "ic_dice"; FAVS -> "ic_star"; else -> "ic_delete" }
    fun nome(ref: String) = FUNZIONI.firstOrNull { it.first == ref }?.second ?: when (ref) { FAVS -> "FAVOURITES"; TRASH -> "TRASH"; else -> "" }

    /** Un titolo di gruppo dentro una vista (anno di «Oggi», gruppo di doppioni): [nota] a destra. */
    fun titolo(n: Int, testo: String, nota: String) = CloudEntry("h:$n:$testo", testo, false, -1, 0, nota, "")
    fun eTitolo(e: CloudEntry) = e.ref.startsWith("h:")

    /** «05-31» → «31 MAY», come il telefono (`dayLabel`). */
    fun giorno(key: String): String {
        val p = key.split('-'); if (p.size != 2) return ""
        return "${p[1].toInt()} ${com.the151universe.storage.Scritte.MESI[p[0].toInt() - 1]}".uppercase(java.util.Locale.UK)
    }
    /** Il giorno prima o dopo, in un anno bisestile (il 29 febbraio c'è), come `shiftDay` del telefono. */
    fun sposta(key: String, by: Int): String {
        val p = key.split('-'); if (p.size != 2) return key
        val c = java.util.Calendar.getInstance().apply { clear(); set(2024, p[0].toInt() - 1, p[1].toInt()); add(java.util.Calendar.DAY_OF_MONTH, by) }
        return com.the151universe.storage.Index.mmdd(c)
    }
    /** «1,234 items» (voce 28: il numero col separatore, come ogni contatore). */
    private fun quante(n: Int, uno: String, tanti: String) = com.the151universe.storage.Scritte.numero(n) + " " + if (n == 1) uno else tanti
    /** «2024-12» → «December 2024», come il telefono; senza data «No date». */
    fun mese(m: String): String = try { java.time.YearMonth.parse(m).let { com.the151universe.storage.Scritte.meseAnno(it.monthValue, it.year) } } catch (_: Exception) { "No date" }

    /** Le voci di una funzione, come `CloudPane.loadVirtual` del telefono (con i titoli dei gruppi). */
    fun funzione(drive: CloudDrive, ref: String, giorno: String, vecchie: Boolean = false): List<CloudEntry> {
        val Index = com.the151universe.storage.Index
        return when (ref) {
            // #cl12 Whole library come il telefono (CloudPane.loadVirtual «v:all»): un titolo per mese, «1,234 items»,
            // dalla più nuova o dalla più vecchia ([Index.libreria], la stessa fila)
            ALL -> Index.libreria(vecchie).groupBy { it.date.take(7) }.entries.flatMapIndexed { i, (mese, l) ->
                listOf(titolo(20_000 + i, mese(mese), quante(l.size, "item", "items"))) + l.map { Lista.voce(drive, it.path) } }
            // RANDOM non passa più di qui: è il mucchio fisso di CloudPane ([MazzoRandom], Index.mucchio)
            TODAY, RANDOMDAY -> Index.onThisDay(giorno).flatMapIndexed { i, (y, l) -> listOf(titolo(i, y, quante(l.size, "item", "items"))) + l.map { Lista.voce(drive, it.path) } }
            DUPS -> Index.duplicates().take(200).flatMapIndexed { i, g ->
                listOf(titolo(i, "Same file · " + quante(g.copie, "copy", "copies"), misura(g.size) + " each")) + g.files.map { Lista.voce(drive, it) }
            }
            // Similar a parte (prima in fondo a Duplicates, dopo 200 gruppi di copie)
            SIMILAR -> Index.similar().take(300).flatMapIndexed { i, g ->
                // il titolo conta per tipo (foto, video) e il giorno è «7 Jun 2026» come sul telefono, mai «2026-06-07»
                listOf(titolo(10_000 + i, g.titolo, com.the151universe.storage.Scritte.giorno(g.day))) + g.files.map { (p, _) -> Lista.voce(drive, p) }
            }
            else -> emptyList()
        }
    }

    fun voceCestino(t: TrashItem) = CloudEntry("t:" + t.id, t.name, t.isDir, t.size, t.deletedAt, null, t.origRel)
}
