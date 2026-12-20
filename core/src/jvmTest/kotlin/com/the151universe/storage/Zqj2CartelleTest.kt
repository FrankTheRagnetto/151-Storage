package com.the151universe.storage

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** le cartelle si riordinano davvero. */
class Zqj2CartelleTest {
    private data class C(val nome: String, val prima: Long, val ultima: Long, val peso: Long)
    private val v = listOf(C("2001", 100, 900, 5), C("2002", 50, 300, 50), C("2003", 0, 0, 0), C("2005", 200, 2000, 20))
    private fun ord(o: Int) = Livelli.ordina(v, { true }, { it.nome }, compareBy { it.nome },
        cartelle = Livelli.perCartelle(o, { it.nome }, { it.prima }, { it.ultima }, { it.peso })).map { it.nome }

    @Test fun ogniOrdineMuoveLeCartelle() {
        assertEquals(listOf("2001", "2002", "2003", "2005"), ord(Livelli.NAME))
        assertEquals(listOf("2005", "2001", "2002", "2003"), ord(Livelli.NEWEST), "la foto più nuova dentro; non contata in fondo")
        assertEquals(listOf("2002", "2001", "2005", "2003"), ord(Livelli.OLDEST))
        assertEquals(listOf("2002", "2005", "2001", "2003"), ord(Livelli.SIZE))
        assertEquals(4, setOf(ord(Livelli.NAME), ord(Livelli.NEWEST), ord(Livelli.OLDEST), ord(Livelli.SIZE)).size)
    }

    @Test fun ilTelefonoOffreGliOrdiniAncheAlleCartelleDiCartelle() {
        assertEquals(listOf(Livelli.NAME, Livelli.NEWEST, Livelli.OLDEST, Livelli.SIZE), Livelli.SCELTE_CARTELLE_TELEFONO)
        assertEquals(Livelli.NAME, Livelli.base(Livelli.Livello.CARTELLE), "A–Z resta la base (#so08)")
    }

    @Test fun ilContoSaPesoEDate() {
        fun e(p: String, s: Long, t: Long) = CloudEntry(p, p.substringAfterLast('/'), false, s, t, null, p)
        val a = Giudizio.di("Viaggio", listOf(e("Viaggio/a.jpg", 10, 1000), e("Viaggio/b.jpg", 30, 5000), e("Viaggio/c.txt", 7, 9)),
            { false }, { null })
        assertEquals(47, a.peso); assertEquals(1000, a.prima); assertEquals(1000, a.ultima, "2 foto: il 90% cade sulla prima")
    }

    /** Banco 14/12: in «2001» ogni foto diceva 29/08/2021 (l'orologio): la cartella si ordina per il suo nome. */
    @Test fun unaCartellaColPeriodoNelNomeSiOrdinaPerQuello() {
        val t2021 = java.time.LocalDate.of(2021, 8, 29).atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        val a = Giudizio.di("Camera/2000's/2001", listOf(CloudEntry("r", "2001_026.jpg", false, 1, t2021, null, "Camera/2000's/2001/2001_026.jpg")), { false }, { null })
        val y = { ms: Long -> java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneId.systemDefault()).year }
        assertEquals(2001, y(a.prima)); assertEquals(2001, y(a.ultima))
    }

    /** telefono di prova 15/12: «1900's» (date negative, prima del 1970) finiva in fondo a Oldest come se non si sapesse. */
    @Test fun primaDel1970Vale() {
        data class C(val n: String, val p: Long)
        val v = listOf(C("2018", Livelli.periodoNome("2018")!!.first), C("1900's", Livelli.periodoNome("1900's")!!.first), C("nuova", 0))
        val o = v.sortedWith(Livelli.perCartelle(Livelli.OLDEST, { it.n }, { it.p }, { it.p }, { 0 })).map { it.n }
        assertEquals(listOf("1900's", "2018", "nuova"), o)
    }

    @Test fun periodiDeiNomi() {
        val y = { ms: Long -> java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneId.systemDefault()).year }
        assertEquals(1900 to 1910, Livelli.periodoNome("Camera/1900's")!!.let { y(it.first) to y(it.second) })
        assertEquals(2000 to 2010, Livelli.periodoNome("Camera/2000's")!!.let { y(it.first) to y(it.second) })
        assertEquals(2019 to 2020, Livelli.periodoNome("Camera/2019")!!.let { y(it.first) to y(it.second) })
        assertEquals(2025, y(Livelli.periodoNome("x/07 2025 - Club European Capitals")!!.first))
        assertEquals(null, Livelli.periodoNome("Camera/Grandpa Pictures"))
    }

    /** telefono di prova 14/12: una foto del 2026 tenuta in «2018» la metteva prima del 2025 in Newest. */
    @Test fun unaFotoFuoriPostoNonSpostaLaCartella() {
        fun e(i: Int, t: Long) = CloudEntry("x/$i.jpg", "$i.jpg", false, 1, t, null, "x/$i.jpg")
        val anno2018 = (1..20).map { e(it, 2018L * 1000 + it) } + e(99, 2026L * 1000)
        val a = Giudizio.di("x", anno2018, { false }, { null })
        assertTrue(a.ultima < 2019L * 1000, "ultima = ${a.ultima}")
    }

    @Test fun ilConfoSalvatoTieneIlPeso() {
        val d = kotlin.io.path.createTempDirectory("zqj2").toFile()
        try {
            val m = Giudizio.Memo(); m.usa(d, "prova")
            m.conta("x", 1) { Giudizio.Avanzamento(0, 0, 0) } // niente lettura: non conta
            val f = java.io.File(d, "stati-" + Integer.toHexString("prova".hashCode()) + ".tsv")
            f.writeText("vecchia\t3\t1\t2\nnuova\t3\t1\t2\t99\t10\t20\n")
            val n = Giudizio.Memo(); n.usa(d, "prova")
            assertEquals(3, n.ultimo("vecchia")?.media, "le righe di prima (4 colonne) restano buone")
            assertEquals(99, n.ultimo("nuova")?.peso); assertEquals(20, n.ultimo("nuova")?.ultima)
        } finally { d.deleteRecursively() }
    }

    @Test fun nienteToJudgeSulTelefono() {
        val src = java.io.File("../app/src/main/java/com/the151universe/storage/cloud/CloudStriscia.kt").readText()
        assertTrue("r.parole(conDove = false)" in src, "il telefono mostra ancora «To judge: …»")
        assertFalse(Regex("""r\.parole\(\)""").containsMatchIn(src))
    }
}
