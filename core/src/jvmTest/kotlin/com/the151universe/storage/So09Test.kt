package com.the151universe.storage

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.assertFalse

/** #so09 — i difetti logici del giro del 09/12: ognuno di questi test era ROSSO sul codice vecchio. */
class So09Test {
    private fun casa() = Files.createTempDirectory("so09").toFile()

    /** C1: undo a catena. Prima il secondo undo ripescava l'ULTIMA correzione, cadeva nel ramo «altro
     *  apparecchio» e toglieva la data del tutto invece di tornare a X. */
    @Test fun annullaUnaCatenaDiCorrezioni() {
        val r = RegistroDate(casa())
        val x = 1_500_000_000_000L; val y = x + 86_400_000; val z = y + 86_400_000
        r.metti("cloud:a.jpg", x, null)
        r.metti("cloud:a.jpg", y, x)
        r.metti("cloud:a.jpg", z, y)
        r.annulla("cloud:a.jpg"); assertEquals(y, r.data("cloud:a.jpg"))
        r.annulla("cloud:a.jpg"); assertEquals(x, r.data("cloud:a.jpg"))
        r.annulla("cloud:a.jpg"); assertNull(r.data("cloud:a.jpg"))
    }

    /** B1: le stelle seguono file e cartelle spostati ([CloudState.moved]); prima si perdevano
     *  (rinominata «07 2021», le stelle dentro sparivano da Favourites e dal giudizio). */
    @Test fun leStelleSeguonoLoSpostamento() {
        val ctx = CasaDati(casa())
        val s = Stelle(casa())
        val prima = Stelle.attive
        try {
            Stelle.attive = s
            s.metti(listOf("cloud:so09st/f.jpg", "cloud:so09st/dir/g.jpg"), true, conta = false)
            CloudState.moved(ctx, "so09st/f.jpg", "so09dove/f.jpg")
            assertTrue(s.ha("cloud:so09dove/f.jpg")); assertFalse(s.ha("cloud:so09st/f.jpg"))
            CloudState.moved(ctx, "so09st", "so09casa")
            assertTrue(s.ha("cloud:so09casa/dir/g.jpg")); assertFalse(s.ha("cloud:so09st/dir/g.jpg"))
        } finally { Stelle.attive = prima }
    }

    /** E1: un nome riusato non diventa un'ALTRA foto. Prima, dopo «a→b» e poi «c→a», current(c) dava b. */
    @Test fun unNomeRiusatoNonEUnAltraFoto() {
        val ctx = CasaDati(casa())
        CloudState.moved(ctx, "so09nm/a.jpg", "so09nm/b.jpg")
        CloudState.moved(ctx, "so09nm/c.jpg", "so09nm/a.jpg")
        assertEquals("so09nm/a.jpg", CloudState.current("so09nm/c.jpg"))
    }

    /** C8: le date 1995-1999 valgono anche sul cloud (prima y<2000 le buttava solo lì). */
    @Test fun millenovecentonovantotto() {
        assertEquals("1998-07-21", CloudList.ymd("1998:07:21 10:00:00"))
    }

    /** C3 (il pezzo di legge): la lista per giorno si cuoce SENZA il registro — la data a mano la mette
     *  (e la toglie, con l'undo) Index.conDate dal registro vivo. */
    @Test fun laListaSiCuoceSenzaIlRegistro() {
        val ctx = CasaDati(casa())
        val vecchio = RegistroDate.attivo
        try {
            val r = RegistroDate(casa()).also { RegistroDate.attivo = it }
            val e = CloudEntry("/x", "20240109_120000.jpg", false, 1, 1_600_000_000_000L, null, "Camera/2024/01 2024/20240109_120000.jpg")
            r.metti(CorreggiData.chiaveCloud(e.path), 1_700_000_000_000L, null) // una data a mano diversa
            assertEquals("2024-01-09", CloudList.shotDay(ctx, e, "", utente = false)?.first) // cotta: la legge senza il registro
            assertEquals(LeggeData.giorno(1_700_000_000_000L), CloudList.shotDay(ctx, e, "")?.first) // viva: col registro
        } finally { RegistroDate.attivo = vecchio }
    }

    /** A3: la legge senza aprire il file per le liste di Media (registro > taken > nome > cartella > orologio). */
    @Test fun laLeggePerLeListeDiMedia() {
        val vecchio = RegistroDate.attivo
        try {
            RegistroDate.attivo = null
            val nove = java.time.LocalDateTime.parse("2024-12-09T19:09:08").atZone(java.time.ZoneId.of("UTC")).toInstant().toEpochMilli()
            // il nome vince sull'orologio (l'export OneDrive del 14/12 con lo scatto del 9/12 nel nome)
            assertEquals(LeggeData.giorno(nove), LeggeData.giorno(ShotDate.diLista("/dcim/20241209_190908248_iOS.heic", "20241209_190908248_iOS.heic", 0, 1_734_200_338_000L)))
            // il taken di MediaStore vale come «dentro» e vince sul nome
            assertEquals("2020-05-05", LeggeData.giorno(ShotDate.diLista("/dcim/20241209_190908248_iOS.heic", "20241209_190908248_iOS.heic",
                java.time.LocalDate.parse("2020-05-05").atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli(), 1_734_200_338_000L)))
        } finally { RegistroDate.attivo = vecchio }
    }

    /** F11a: i titoli coi conti puri dicono quante ne restano sotto; un titolo rimasto vuoto sparisce;
     *  una nota che non è un conto («3.2 MB each») resta com'è. */
    @Test fun iTitoliRicontano() {
        fun t(n: Int, nota: String) = CloudEntry("h:$n:x", "T$n", false, -1, 0, nota, "")
        fun f(n: String) = CloudEntry("/$n", n, false, 1, 1, null, n)
        val v = listOf(t(0, "5 items"), f("a.jpg"), f("b.jpg"), t(1, "4 items"), t(2, "3.2 MB each"), f("c.jpg"))
        val r = ModoSmista.ricontaTitoli(v)
        assertEquals(listOf("2 items"), r.filter { it.ref == "h:0:x" }.map { it.mime })
        assertTrue(r.none { it.ref == "h:1:x" })            // vuoto: sparisce
        assertEquals("3.2 MB each", r.first { it.ref == "h:2:x" }.mime) // non è un conto: resta
    }
}
