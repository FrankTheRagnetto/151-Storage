package com.the151universe.storage

import kotlin.test.Test
import kotlin.test.assertEquals

class ModoSmistaTest {
    private val voci = listOf("#2021", "a", "b", "#2022", "c", "#2023", "d", "cartella/")
    private val giudicate = setOf("a", "c")
    private fun f(acceso: Boolean) = ModoSmista.filtra(voci, { it in giudicate }, { it.startsWith("#") }, acceso)

    @Test fun spentoMostraTutto() = assertEquals(voci, f(false))

    @Test fun accesoNascondeGiudicateETitoliVuoti() =
        // «c» giudicata: il 2022 resta senza niente sotto e se ne va; le cartelle (mai giudicate) restano
        assertEquals(listOf("#2021", "b", "#2023", "d", "cartella/"), f(true))

    @Test fun tutteGiudicateNienteTitoli() =
        assertEquals(emptyList(), ModoSmista.filtra(listOf("#x", "a", "#y", "c"), { it in giudicate }, { it.startsWith("#") }, true))
}
