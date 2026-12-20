package com.the151universe.storage

/**
 * #ph09 la fila delle funzioni del Cloud («little square icon buttons… fit in one single line», Trash compreso;
 * e la nuova «tutta la libreria»). Quali, in che ordine, con che icona e che nome: una sola tabella, provata in FilaTest.
 */
object Fila {
    /** Le voci della fila: il cestino sempre; le viste della lista del cloud solo se la lista c'è. */
    fun icone(lista: Boolean, doppioni: Boolean, simili: Boolean): List<String> = buildList {
        if (lista) { add("v:all"); add("v:random"); add("v:randomday"); add("v:today") }
        if (lista && doppioni) add("v:dups")
        if (lista && simili) add("v:similar")
        add("v:trash")
    }

    fun icona(ref: String): Int = when (ref) {
        "v:all" -> R.drawable.ic_libreria
        "v:random" -> R.drawable.ic_shuffle
        "v:randomday" -> R.drawable.ic_dice
        "v:today" -> R.drawable.ic_today
        "v:dups" -> R.drawable.ic_copy
        "v:similar" -> R.drawable.ic_compare
        else -> R.drawable.ic_delete
    }

    fun nome(ref: String): Int = when (ref) {
        "v:all" -> R.string.v_all
        "v:random" -> R.string.v_random
        "v:randomday" -> R.string.v_random_day
        "v:today" -> R.string.v_today
        "v:dups" -> R.string.v_dups
        "v:similar" -> R.string.v_similar
        else -> R.string.cloud_trash
    }
}
