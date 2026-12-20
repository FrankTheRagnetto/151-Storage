package com.the151universe.storage

import androidx.recyclerview.widget.RecyclerView

// Il visore, da fuori: il rullino che chi apre gli passa in memoria ([Roll]) e le immagini che si muovono ([Animate]).

/** Il rullino da mostrare nel visore: troppi elementi per un Intent, si passano in memoria. */
object Roll {
    @Volatile var items: List<MediaItem>? = null
    /** la fila è già intera (le simili dentro, decise prima di aprire, come sul PC): il visore non ne aggiunge. */
    @Volatile var filaPronta = false
    /** aperto da Random, il mucchio ([MucchiRandom]) di queste foto; -1 = non è Random. */
    @Volatile var mucchio = -1
    /** L'ultima foto guardata nel visore aperto dall'app: tornando, il foglio la tiene in vista. */
    @Volatile var seen: MediaItem? = null
    fun takeSeen(): MediaItem? = seen.also { seen = null }

    /** Porta la riga [pos] in vista (a un terzo dall'alto) solo se ora non si vede affatto: niente salti se ne spunta anche un pezzo. */
    fun reveal(rv: RecyclerView, pos: Int) {
        val lm = rv.layoutManager as? androidx.recyclerview.widget.LinearLayoutManager ?: return
        rv.post {
            val first = lm.findFirstVisibleItemPosition()
            val last = lm.findLastVisibleItemPosition()
            if (first == RecyclerView.NO_POSITION || pos < first || pos > last) lm.scrollToPositionWithOffset(pos, rv.height / 3)
        }
    }
}

/** Le immagini che possono muoversi: GIF e WebP (dal nome o dal tipo). */
object Animate {
    fun forse(nome: String, mime: String?) = mime == "image/gif" || mime == "image/webp" ||
        nome.endsWith(".gif", true) || nome.endsWith(".webp", true)
}
