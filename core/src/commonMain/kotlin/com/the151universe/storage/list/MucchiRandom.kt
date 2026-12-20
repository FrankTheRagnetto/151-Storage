package com.the151universe.storage

/**
 * i mucchi di Random del TELEFONO, come quelli del PC (`pc/MazzoRandom`, #rd07/#ts08):
 * ogni mucchio pescato ([Index.mucchio]: 20 a caso con le loro simili) resta in fila per tutta l'app; oltre l'ultima foto
 * del mucchio il visore ne pesca 20 nuove da solo ([nuovo]), e dalla prima torna all'ultima del mucchio prima ([prima]).
 * Tornando su Random si ritrova il mucchio che si guardava ([mostrato]). Percorsi relativi alla base della lista.
 */
object MucchiRandom {
    @Volatile var drive = ""
        private set
    private val mucchi: MutableList<List<String>> = java.util.Collections.synchronizedList(ArrayList())
    /** Quale mucchio si guarda (-1 = nessuno ancora). */
    @Volatile var mostrato = -1

    fun cambiaCloud(label: String) { if (drive != label) { drive = label; mucchi.clear(); mostrato = -1 } }
    fun quanti(): Int = mucchi.size
    fun mucchio(j: Int): List<String> = mucchi.getOrNull(j) ?: emptyList()

    /** Pesca un mucchio nuovo in fondo alla fila (con [tieni]: in Sort mode solo le non giudicate). -1 = lista non pronta o niente da pescare. */
    fun nuovo(tieni: ((Index.Item) -> Boolean)? = null, pesca: () -> List<String> = { Index.mucchio(Index.QUANTE_RANDOM, tieni) }): Int {
        val p = pesca()
        if (p.isEmpty()) return -1
        synchronized(mucchi) { mucchi += p; return mucchi.size - 1 }
    }

    /** Il mucchio prima di [da] con ancora qualcosa da vedere ([resta]); -1 = non ce n'è. */
    fun prima(da: Int, resta: (String) -> Boolean): Int {
        synchronized(mucchi) { for (j in minOf(da, mucchi.size) - 1 downTo 0) if (mucchi[j].any(resta)) return j }
        return -1
    }

    /** Il mucchio dopo [da] già pescato con ancora qualcosa da vedere; -1 = va pescato uno nuovo. */
    fun dopo(da: Int, resta: (String) -> Boolean): Int {
        synchronized(mucchi) { for (j in (da + 1).coerceAtLeast(0) until mucchi.size) if (mucchi[j].any(resta)) return j }
        return -1
    }

    /** Le prove. */
    fun svuota() { mucchi.clear(); mostrato = -1; drive = "" }
}
