package com.the151universe.storage.pc

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.input.key.*
import com.the151universe.storage.CloudEntry

// Ciò che il Pannello ricorda finché l'app è aperta: mucchi di Random, conti per lista, ultime liste (tappa 3: solo spostato).

/**
 * I conti fatti su tutta una lista (10 000 voci in Media: album, stelle, quante), ricordati per QUELLA lista (la stessa
 * istanza, non una uguale: confrontarle costerebbe come rifarli). Il Media scaldato dietro ([Riscaldo]) li lascia pronti
 * per il Media vero, che parte dalla stessa lista ([UltimeListe]): al clic niente giri sulle 10 000 voci.
 */
/**
 * #rd07 il mucchio di Random («un mucchio fisso di ~20; dalla 20 alla 21 arrivano 20 nuove»): i percorsi
 * pescati vivono qui per tutta l'app (come [UltimeListe]): tornare su Random ritrova lo stesso mucchio.
 * i mucchi già visti restano in
 * fila ([mucchi], `pescata` di CloudPane = quale si guarda): ← dalla prima torna all'ultima del mucchio prima, → oltre
 * l'ultima va al mucchio dopo già visto e solo in fondo ne pesca uno nuovo. Una lista del cloud rifatta dietro NON
 * ripesca più (prima il mucchio cambiava sotto le mani a metà giudizio): le spostate si seguono, le eliminate escono.
 */
object MazzoRandom {
    const val QUANTE = com.the151universe.storage.Index.QUANTE_RANDOM
    @Volatile var drive = ""
    /** Ogni mucchio pescato, in ordine (percorsi relativi): pochi KB anche per l'intera libreria. */
    val mucchi: MutableList<List<String>> = java.util.Collections.synchronizedList(ArrayList())
    /** Quale mucchio è a schermo (-1 = nessuno ancora). */
    @Volatile var mostrato = -1
    /** Appena cambiato mucchio: al giro dopo il visore va alla prima, o all'ultima se [allaFine] (si tornava indietro). */
    @Volatile var fresco = false
    @Volatile var allaFine = false

    fun cambiaCloud(label: String) { if (drive != label) { drive = label; mucchi.clear(); mostrato = -1 } }
    /** Il mucchio prima di [da] con ancora qualcosa da vedere ([resta]); -1 = non ce n'è. */
    fun prima(da: Int, resta: (String) -> Boolean): Int {
        for (j in minOf(da, mucchi.size) - 1 downTo 0) if (mucchi[j].any(resta)) return j
        return -1
    }
    /** Il mucchio dopo [da] con ancora qualcosa da vedere; finiti quelli già pescati = uno nuovo ([mucchi].size). */
    fun dopo(da: Int, resta: (String) -> Boolean): Int {
        for (j in (da + 1).coerceAtLeast(0) until mucchi.size) if (mucchi[j].any(resta)) return j
        return mucchi.size
    }
}

object PerLista {
    private class Voce(val lista: Any, val chiave: String, val valore: Any?)
    private val ultime = ArrayDeque<Voce>()
    @Suppress("UNCHECKED_CAST")
    fun <R> di(lista: Any, chiave: String, f: () -> R): R {
        synchronized(ultime) { ultime.firstOrNull { it.lista === lista && it.chiave == chiave }?.let { return it.valore as R } }
        val v = f()
        synchronized(ultime) { ultime.addFirst(Voce(lista, chiave, v)); while (ultime.size > 16) ultime.removeLast() }
        return v
    }
}

/** Le ultime liste viste per posto e cartella, finché l'app è aperta: una linguetta riaperta le mostra subito. */
object UltimeListe {
    val voci = java.util.concurrent.ConcurrentHashMap<String, List<CloudEntry>>()
    val tutto = java.util.concurrent.ConcurrentHashMap<String, List<Pair<CloudEntry, Long>>>()
}
