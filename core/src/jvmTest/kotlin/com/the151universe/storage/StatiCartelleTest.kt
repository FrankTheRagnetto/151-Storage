package com.the151universe.storage

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** gli stati delle cartelle ci sono subito. */
class StatiCartelleTest {
    private fun f(p: String) = CloudEntry("/$p", p.substringAfterLast('/'), false, 1, 0, null, p)
    private fun d(p: String) = CloudEntry("/$p", p.substringAfterLast('/'), true, -1, 0, null, p)
    private val albero = listOf(d("F/2021/01 2021"), f("F/2021/01 2021/a.jpg"), f("F/2021/01 2021/b.jpg"), d("F/2021/03 2021"), f("F/2021/03 2021/c.jpg"))
    private val conta = { l: List<CloudEntry> -> Giudizio.Avanzamento(l.count { !it.isDir }, 0, 0) }

    @Test fun apertaUnaCartellaLeSottocartelleNonRileggonoIlCloud() {
        val m = Giudizio.Memo()
        var letture = 0
        m.albero("F/2021", { letture++; albero }) { error("diretta") }
        // aprendo 2021: le sue cartelle stanno nell'albero già letto per la riga di 2021
        assertTrue(m.pronta("F/2021/01 2021")); assertTrue(m.pronta("F/2021/03 2021"))
        assertEquals(2, m.conta("F/2021/01 2021", 1, conta)?.media)
        assertEquals(1, m.albero("F/2021/03 2021", { letture++; null }) { error("diretta") }.count { !it.isDir })
        assertEquals(1, letture)
        assertFalse(m.pronta("F/2022"))
    }

    @Test fun lElencoDirettoNonValePerQuelleSotto() {
        // albero troppo grande: si conta l'elenco diretto, che non dice niente delle sottocartelle
        val m = Giudizio.Memo()
        m.albero("F", { null }) { listOf(d("F/2021")) }
        assertFalse(m.pronta("F/2021"))
    }

    @Test fun unCambioRileggeChiStaSopraESotto() {
        val m = Giudizio.Memo()
        m.albero("F/2021", { albero }) { error("diretta") }
        m.conta("F/2021/01 2021", 1, conta)
        m.dimentica("F/2021/01 2021")
        assertFalse(m.pronta("F/2021/01 2021"), "non torna dall'albero vecchio di 2021")
        assertFalse(m.pronta("F/2021"))
        assertEquals(2, m.ultimo("F/2021/01 2021")?.media, "intanto resta l'ultimo conto: niente cartella che si spegne")
    }

    @Test fun gliUltimiContiRestanoChiudendoLApp() {
        val dir = Files.createTempDirectory("stati").toFile()
        try {
            val m = Giudizio.Memo(); m.usa(dir, "cloud A")
            m.albero("F/2021", { albero }) { error("diretta") }
            m.conta("F/2021", 1, conta); m.salva()
            val dopo = Giudizio.Memo(); dopo.usa(dir, "cloud A")
            assertEquals(3, assertNotNull(dopo.ultimo("F/2021")).media)
            val altro = Giudizio.Memo(); altro.usa(dir, "cloud B")
            assertEquals(null, altro.ultimo("F/2021"), "un altro cloud non mostra i colori del primo")
        } finally { dir.deleteRecursively() }
    }
}

class StatiCartelleGrandiTest {
    @Test fun unAlberoTroppoGrandeNonSiRiprovaAOgniGiro() {
        val dir = Files.createTempDirectory("stati").toFile()
        try {
            var prove = 0
            val m = Giudizio.Memo(ttl = 0); m.usa(dir, "c")
            repeat(3) { m.albero("Backups", { prove++; null }) { emptyList() } }
            assertEquals(1, prove, "la seconda e la terza volta solo l'elenco diretto")
            m.salva()
            val dopo = Giudizio.Memo(ttl = 0); dopo.usa(dir, "c")
            dopo.albero("Backups", { prove++; null }) { emptyList() }
            assertEquals(1, prove, "anche dopo aver riaperto l'app")
        } finally { dir.deleteRecursively() }
    }
}
