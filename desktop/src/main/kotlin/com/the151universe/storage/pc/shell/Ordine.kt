package com.the151universe.storage.pc

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.input.key.*
import com.the151universe.storage.CloudEntry
import com.the151universe.storage.Livelli
import java.util.Locale

// Gli ordini dei posti del PC e la fila che ne esce (dal Pannello, #cc13 tappa 3: solo spostato).

/** Gli ordini del telefono nel Cloud. Le cartelle stanno sempre prima. */
enum class Ordine(val nome: String) {
    // maiuscole come la barra che le porta (prima «Newest» dentro una barra di bottoni maiuscoli)
    Newest("NEWEST"), Oldest("OLDEST"), AZ("A–Z"), Largest("LARGEST"), Type("TYPE");
    companion object {
        /** Media come le foto, il resto tutti ([Livelli.scelte], la regola di core). */
        fun scelte(media: Boolean) = scelte(if (media) Livelli.Livello.FOTO else Livelli.Livello.ALTRO)
        /** per livello ([Livelli.scelte]; l'ordine dell'enum = i numeri di core). */
        fun scelte(l: Livelli.Livello) = Livelli.scelte(l).map { entries[it] }
        /** Il primo ordine di un livello mai scelto ([Livelli.base]). */
        fun base(l: Livelli.Livello) = entries[Livelli.base(l)]
    }
}

fun ordina(v: List<CloudEntry>, o: Ordine): List<CloudEntry> {
    // Newest/Oldest = la data MOSTRATA (DateVive.mostrata: la LeggeData, cloud e PC), calcolata UNA volta per voce;
    // prima era il solo orologio del file, che mente (in «12 2024» le foto del 9/12 caricate il 14/12 finivano fra quelle del 14)
    val data: (CloudEntry) -> Long = if (o == Ordine.Newest || o == Ordine.Oldest) {
        val m = HashMap<String, Long>(v.size * 2)
        // un giorno senza ora (la data letta dentro un file del cloud, un nome senza ora) prende l'ora dell'orologio
        // del file se cade in quel giorno: prima si ammucchiava a mezzogiorno e la raffica dell'utente si spezzava («buchi»)
        for (e in v) if (!e.isDir) m[e.ref] = Livelli.momento(DateVive.mostrata(e), e.mtime)
        ({ e -> m[e.ref] ?: e.mtime })
    } else ({ e -> e.mtime })
    val c = Livelli.confronto<CloudEntry>(o.ordinal, Livelli.perNome { it.name }, data, { it.size },
        { it.name.substringAfterLast('.', "").lowercase(Locale.ROOT) })
    // le sottocartelle sempre per nome (gli anni in fila), l'ordine scelto vale per i file
    // senza le .AAE e col video di ogni Live Photo subito dopo la sua foto (la cartella dal percorso)
    return Livelli.ordina(v, { it.isDir }, { it.name }, c, chiave = { it.path.trim('/') })
}

/** vedi [com.the151universe.storage.ModoSmista.ricontaTitoli] (coi numeri col separatore delle migliaia del PC). */
fun ricontaTitoli(v: List<CloudEntry>): List<CloudEntry> = com.the151universe.storage.ModoSmista.ricontaTitoli(v, ::numero)
