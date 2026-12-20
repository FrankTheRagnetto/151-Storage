package com.the151universe.storage

import android.os.Handler
import android.os.Looper
import androidx.recyclerview.widget.RecyclerView

/**
 * Le righe delle liste non si rifanno cambiando posto («ANYTHING that is not instantaneous… is an
 * issue»). Misura sul telefono di prova (Perfetto): Phone/Media/Cloud/Docs rifacevano 8-10 righe da XML a ogni ritorno (RV
 * CreateView ~3 ms l'una, fotogrammi di 25-45 ms) perché `notifyDataSetChanged` senza id stabili butta tutte le righe e
 * la piscina ne tiene solo 5 per tipo. Con gli id stabili le righe restano agganciate alla loro voce e si rivestono.
 */
object Liste {
    /** Un id da 64 bit per una chiave di testo (FNV-1a): un doppione costerebbe solo un rivestimento, mai un errore. */
    fun id(chiave: String): Long {
        var h = -0x340d631b7bdddcdbL
        for (c in chiave) { h = h xor c.code.toLong(); h *= 0x100000001b3L }
        return h
    }

    /** Piscina larga per ogni tipo di riga: una schermata intera di celle (anche 5 per riga) torna senza rifarsi. */
    fun prepara(rv: RecyclerView) {
        for (t in 0..8) rv.recycledViewPool.setMaxRecycledViews(t, 64)
    }

    /**
     * Le righe della prima schermata fatte prima che servano, nei momenti liberi del filo dello schermo (una alla
     * volta, ~2,5 ms l'una sul telefono di prova): la prima apertura di Docs o Cloud dopo l'avvio le rifaceva tutte insieme in un
     * fotogramma solo (41-55 ms, Perfetto 30/11). [quanti]: tipo di riga → quante.
     */
    fun scalda(rv: RecyclerView, vararg quanti: Pair<Int, Int>) {
        val coda = ArrayDeque<Int>()
        for ((t, n) in quanti) repeat(n) { coda.addLast(t) }
        val h = Handler(Looper.getMainLooper())
        Looper.myQueue().addIdleHandler {
            val a = rv.adapter
            val t = coda.removeFirstOrNull()
            if (a == null || t == null) return@addIdleHandler false
            val tetto = quanti.first { it.first == t }.second
            if (rv.recycledViewPool.getRecycledViewCount(t) < tetto)
                try { rv.recycledViewPool.putRecycledView(a.createViewHolder(rv, t)) } catch (_: Exception) {}
            if (coda.isNotEmpty()) h.post {} // la coda si risveglia: un altro momento libero, un'altra riga
            coda.isNotEmpty()
        }
    }
}
