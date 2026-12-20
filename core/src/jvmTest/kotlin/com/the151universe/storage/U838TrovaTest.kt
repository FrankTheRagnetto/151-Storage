package com.the151universe.storage

import kotlin.test.Test
import kotlin.test.assertEquals

/** #u838 — le regole di [SeguiGiudizi.trova]: un posto nuovo solo quando è uno solo; mai indovinare. */
class U838TrovaTest {
    private val cartelle = setOf("F", "F/02 2021", "F/03 2021 - Neve", "F/Uno", "F/Due", ".trash", ".trash/x1")

    @Test fun unPostoSoloSiSegueDueNo() {
        val file = mapOf(
            "F/02 2021/b.jpg" to 10L,                // stesso nome, uno solo
            "F/02 2021/20210107_a.jpg" to 20L,        // data messa davanti
            "F/Uno/e.jpg" to 30L, "F/Due/e.jpg" to 30L, // due candidati
            "F/03 2021 - Neve/c.jpg" to 40L,
            ".trash/x1/d.jpg" to 50L,
            "F/10 2021/20211006_090441_IMG_4329.MOV" to 300L, // un ALTRO video col numero ricominciato
        )
        val es = SeguiGiudizi.trova(
            listOf("F/01 2021/b.jpg", "F/01 2021/a.jpg", "F/01 2021/e.jpg", "F/Vecchia/c.jpg", "F/Vecchia", "F/01 2021/d.jpg",
                "F/02 2021/b.jpg", "Backups/x.jpg", "G/sparita.jpg", "F/12 2024/IMG_4329.MOV", "F/12 2024/z.jpg"),
            file, cartelle + "F/10 2021", prima = mapOf("F/01 2021/a.jpg" to 20L, "F/01 2021/b.jpg" to 10L, "F/Vecchia/c.jpg" to 40L, "F/01 2021/e.jpg" to 30L, "F/12 2024/IMG_4329.MOV" to 9L), cestinati = setOf("F/12 2024/z.jpg"))
        assertEquals(listOf(
            "F/01 2021/a.jpg" to "F/02 2021/20210107_a.jpg",
            "F/01 2021/b.jpg" to "F/02 2021/b.jpg",
            "F/Vecchia/c.jpg" to "F/03 2021 - Neve/c.jpg",
            "F/Vecchia" to "F/03 2021 - Neve",
        ), es.seguiti)
        assertEquals(listOf("F/01 2021/e.jpg", "F/12 2024/IMG_4329.MOV"), es.persi, "due posti, o un altro file col numero ricominciato: resta, detto")
        assertEquals(listOf("F/01 2021/d.jpg", "F/12 2024/z.jpg"), es.nelCestino, "nel cestino per nome o per percorso d'origine")
        // «G» e «Backups» non sono cartelle in cima elencate (i backup restano fuori dalla lista): non sono «spariti»
    }

    @Test fun laDimensioneDiPrimaSceglie() {
        val file = mapOf("F/Uno/e.jpg" to 30L, "F/Due/e.jpg" to 31L)
        val es = SeguiGiudizi.trova(listOf("F/01 2021/e.jpg"), file, cartelle, prima = mapOf("F/01 2021/e.jpg" to 31L))
        assertEquals(listOf("F/01 2021/e.jpg" to "F/Due/e.jpg"), es.seguiti)
        val altra = SeguiGiudizi.trova(listOf("F/01 2021/e.jpg"), mapOf("F/Uno/e.jpg" to 30L), cartelle, prima = mapOf("F/01 2021/e.jpg" to 99L))
        assertEquals(emptyList(), altra.seguiti, "stesso nome, altra dimensione: un'altra foto")
        val ignota = SeguiGiudizi.trova(listOf("F/01 2021/e.jpg"), mapOf("F/Uno/e.jpg" to 30L), cartelle)
        assertEquals(emptyList(), ignota.seguiti, "dimensione ignota: il nome da solo non basta (cancellata fuori dal cestino ≠ rinominata)")
        assertEquals(listOf("F/01 2021/e.jpg"), ignota.persi)
    }
}
