package com.the151universe.storage

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/** dentro un gruppo di doppioni i file stanno nell'ordine della LeggeData, non dell'orologio del file. */
class DoppioniLeggeTest {
    @Test fun ilGruppoSegueLaLegge() {
        val ctx = CasaDati(Files.createTempDirectory("ph09dup").toFile())
        val vecchio = RegistroDate.attivo
        try {
            RegistroDate.attivo = null
            // stessa foto due volte: la copia «a» scattata nel 2019 (nome) ma caricata DOPO (orologio più giovane),
            // la copia «b» senza data nel nome e con l'orologio del 2023
            val a = CloudEntry("/ph09/a", "20190704_101500.jpg", false, 10, 1_700_000_000_000L, null, "ph09/x/20190704_101500.jpg")
            val b = CloudEntry("/ph09/b", "copia.jpg", false, 10, 1_690_000_000_000L, null, "ph09/y/copia.jpg")
            assertEquals(listOf("ph09/x/20190704_101500.jpg", "ph09/y/copia.jpg"), CloudList.ordineDoppioni(ctx, listOf(b, a)).map { it.path })
        } finally { RegistroDate.attivo = vecchio }
    }
}
