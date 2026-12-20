package com.the151universe.storage

import kotlin.test.*

/**
 * Phone alla RADICE mostrava «View: 3 per row» e toccarlo non cambiava niente. La radice è
 * `dir == home` (mai null: la pagina dei Posti non c'è più), il controllo `dir != null` non scattava, e alla radice
 * del telefono ci sono foto e video sciolti (k1.mp4, verona.png…) che accendevano il bottone.
 */
class Cl12VistaTest {
    private data class V(val nome: String, val cartella: Boolean = false)
    private val cella: (V) -> Boolean = { !it.cartella && Tipi.isMedia(it.nome) }
    // com'era la radice del telefono di prova: 17 cartelle + file sciolti, fra cui foto e video
    private val radiceTelefono = listOf(V("DCIM", true), V("Download", true), V("k1.mp4"), V("verona.png"), V("ui.xml"))

    @Test fun radiceSenzaBottoneAncheConFotoSciolte() {
        assertFalse(Livelli.vistaUtile(radiceTelefono, radice = true, ricerca = false, cestino = false, cella = cella))
        assertFalse(Livelli.grigliaQui(radice = true, ricerca = false), "alla radice niente celle: il bottone e la griglia dicono la stessa cosa")
    }

    @Test fun cartellaVeraConFotoHaIlBottone() {
        assertTrue(Livelli.vistaUtile(radiceTelefono, radice = false, ricerca = false, cestino = false, cella = cella))
        assertTrue(Livelli.grigliaQui(radice = false, ricerca = false))
    }

    @Test fun senzaFotoRicercaCestinoNiente() {
        val soloCartelle = listOf(V("2024", true), V("2025", true), V("note.txt"))
        assertFalse(Livelli.vistaUtile(soloCartelle, radice = false, ricerca = false, cestino = false, cella = cella), "cartella senza foto né video")
        assertFalse(Livelli.vistaUtile(radiceTelefono, radice = false, ricerca = true, cestino = false, cella = cella), "ricerca")
        assertFalse(Livelli.grigliaQui(radice = false, ricerca = true))
        assertFalse(Livelli.vistaUtile(radiceTelefono, radice = false, ricerca = false, cestino = true, cella = cella), "cestino")
        assertFalse(Livelli.vistaUtile(emptyList<V>(), radice = false, ricerca = false, cestino = false, cella = cella), "vuota")
    }
}
