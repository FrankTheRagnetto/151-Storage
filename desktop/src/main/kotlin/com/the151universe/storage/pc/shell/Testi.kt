package com.the151universe.storage.pc

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.input.key.*
import com.the151universe.storage.CloudEntry

// Le scritte corte dei posti del PC: date, misure, numeri, conti (dal Pannello, #cc13 tappa 3: solo spostato).

/** «7 Jun 2026»: la regola delle date in core ([com.the151universe.storage.Scritte.giorno], #cl12), la stessa del telefono. */
fun giorno(t: Long) = if (t > 0) com.the151universe.storage.Scritte.giorno(t) else ""

/** #sg06 (audit §12) la misura di un file: la regola sta in core ([com.the151universe.storage.Scritte.misura], #cl12), la stessa del telefono. */
fun misura(n: Long): String = com.the151universe.storage.Scritte.misura(n)

/** Un numero con le migliaia separate, come «23,036» nelle impostazioni (audit §12). */
fun numero(n: Int): String = com.the151universe.storage.Scritte.numero(n)

/** «12 folders», «33 files», «2 folders · 5 files»: come la riga in alto del telefono. */
fun conta(tutte: List<CloudEntry>): String {
    val v = tutte.filter { !it.ref.startsWith("v:") && !it.ref.startsWith("h:") } // Favourites, Trash e i titoli dei gruppi non sono da contare
    val d = v.count { it.isDir }; val f = v.size - d
    fun p(n: Int, s: String) = "${numero(n)} $s" + if (n == 1) "" else "s"
    return listOfNotNull(if (d > 0) p(d, "folder") else null, if (f > 0 || d == 0) p(f, "file") else null).joinToString(" · ")
}
