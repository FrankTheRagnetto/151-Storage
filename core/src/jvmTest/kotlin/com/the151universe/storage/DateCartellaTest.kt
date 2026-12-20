package com.the151universe.storage

import java.io.ByteArrayInputStream
import java.io.InputStream
import java.nio.file.Files
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** la cartella dice a parole quante date mancano e perché, e quante foto restano da giudicare. */
class DateCartellaTest {
    private fun ms(y: Int, m: Int, d: Int) = LocalDateTime.of(y, m, d, 12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private class CloudFinto : CloudDrive {
        val file = HashMap<String, ByteArray>(); val orologi = HashMap<String, Long>()
        override val label = "finto"; override val rootRef = "/"
        override fun list(dirRef: String, dirPath: String) = emptyList<CloudEntry>()
        override fun resolveDir(relPath: String, create: Boolean): String? = null
        override fun upload(dirRef: String, name: String, size: Long, open: () -> InputStream, progress: (Long) -> Unit, cancelled: () -> Boolean, mtime: Long) = UploadResult.Cancelled
        override fun open(entry: CloudEntry, start: Long, end: Long): InputStream = ByteArrayInputStream(ByteArray(0))
        override fun streamUri(entry: CloudEntry): Pair<String, Map<String, String>>? = null
        override fun check(): String? = null
        override fun rename(e: CloudEntry, newName: String) = ""
        override fun transfer(e: CloudEntry, destDir: String, copy: Boolean) = ""
        override fun readSmall(relPath: String) = file[relPath]
        override fun putSmall(relPath: String, bytes: ByteArray) { file[relPath] = bytes }
        override fun moveTo(e: CloudEntry, destDir: String, name: String) {}
        override fun deletePath(relPath: String, isDir: Boolean) {}
        override fun setMtime(ref: String, mtime: Long): Boolean { orologi[ref] = mtime; return true }
    }

    @Test fun fixDiCartellaEUndoInUnColpo() {
        val cloud = CloudFinto()
        val reg = RegistroDate(Files.createTempDirectory("dc").toFile())
        fun e(n: String) = CloudEntry("/F/01 2021/$n", n, false, 10, ms(2023, 1, 3), null, "F/01 2021/$n")
        val a = e("a.mp4"); val b = e("b.mp4")
        val (n, testo) = CorreggiData.cloudTutte(cloud, reg, listOf(Triple(a, ms(2021, 1, 1), ms(2021, 1, 1)), Triple(b, ms(2021, 1, 2), ms(2021, 1, 1))))
        assertEquals(2, n); assertTrue("2 dates fixed" in testo, testo)
        assertEquals(ms(2021, 1, 2), reg.data("cloud:F/01 2021/b.mp4"))
        assertEquals(ms(2021, 1, 2), cloud.orologi["/F/01 2021/b.mp4"])
        // un altro apparecchio vede le date scelte (sono salite nel cloud)
        val tel = RegistroDate(Files.createTempDirectory("dc2").toFile()); tel.allinea(cloud)
        assertEquals(ms(2021, 1, 1), tel.data("cloud:F/01 2021/a.mp4"))
        val (u, _) = CorreggiData.annullaCloudTutte(cloud, reg, listOf(a, b))
        assertEquals(2, u)
        assertNull(reg.data("cloud:F/01 2021/a.mp4"))
        assertEquals(ms(2023, 1, 3), cloud.orologi["/F/01 2021/a.mp4"], "l'orologio lassù torna com'era")
    }

    @Test fun laCartellaGrandeSegueLeSottocartelle() {
        // «2021» contiene solo due mesi: tutto giudicato e date vere → oro anche lei; ogni file col mese della SUA cartella
        fun f(p: String) = CloudEntry("/$p", p.substringAfterLast('/'), false, 1, 0, null, p)
        val albero = listOf(CloudEntry("/2021/01 2021", "01 2021", true, -1, 0, null, "2021/01 2021"),
            f("2021/01 2021/a.jpg"), f("2021/03 2021/b.jpg"), f("2021/.151-thumbs/x.jpg"))
        val date = mapOf("2021/01 2021/a.jpg" to ms(2021, 1, 9), "2021/03 2021/b.jpg" to ms(2021, 3, 2))
        val el = { e: CloudEntry -> date[e.path]?.let { LeggeData.Eletta(it, LeggeData.Fonte.DENTRO, true) } }
        val oro = Giudizio.di("2021", albero, { true }, el)
        assertEquals(2, oro.media); assertEquals(Giudizio.Colore.ORO, oro.colore)
        assertEquals(Giudizio.Colore.VERDE, Giudizio.di("2021", albero, { true }, { e -> if (e.name == "b.jpg") LeggeData.Eletta(ms(2021, 1, 2), LeggeData.Fonte.DENTRO, true) else el(e) }).colore)
        // la vista che passa l'elenco diretto (con cartelle dentro) non sostituisce l'albero
        val m = Giudizio.Memo(); m.letta("2021", albero.take(1)); assertTrue(!m.pronta("2021"))
    }

    @Test fun alberoTroppoGrandeNessunColoreENessunGiro() {
        // il telefono di prova moriva di memoria su `ls -lR` di Camera (~25 MB): oltre il tetto si rinuncia, senza leggere cartella per cartella
        var elenchi = 0
        val c = object : CloudDrive by CloudFinto() {
            override fun listAll(relRoot: String, maxBytes: Int): TreeListing? { assertEquals(Giudizio.TETTO_ALBERO, maxBytes); throw TroppoGrande() }
            override fun list(dirRef: String, dirPath: String): List<CloudEntry> { elenchi++; return emptyList() }
        }
        assertNull(Giudizio.leggiAlbero(c, "/Camera", "Camera"))
        assertEquals(0, elenchi)
        assertNull(Giudizio.leggiAlbero(c, "/", ""), "mai la radice intera")
    }

    @Test fun dueGruppiEIlContatore() {
        // nome → (fonte, ms, giudicata)
        val voci = listOf(
            Triple("a.jpg", LeggeData.Eletta(ms(2021, 1, 5), LeggeData.Fonte.DENTRO, true), true),
            Triple("b.mp4", LeggeData.Eletta(ms(2021, 1, 1), LeggeData.Fonte.CARTELLA, false), false),
            Triple("c.mp4", LeggeData.Eletta(ms(2021, 1, 1), LeggeData.Fonte.CARTELLA, false), true),
            Triple("d.jpg", LeggeData.Eletta(ms(2021, 3, 14), LeggeData.Fonte.NOME, false), false),
            Triple("note.pdf", null, false),
            Triple(".x.jpg", null, false),
        )
        val r = Giudizio.dateDi("Camera/2021/01 2021", voci, { it.first }, { it.third }, { it.second })
        assertEquals(4, r.media)
        assertEquals(2, r.daGiudicare)
        assertEquals(listOf("b.mp4", "c.mp4"), r.senza.map { it.first.first })
        assertEquals(listOf("d.jpg"), r.fuori.map { it.first.first })
        assertEquals("2 to judge · 3 dates to confirm", r.contatore())
        val p = r.parole()!!
        assertTrue("2 photos have no date written inside" in p && "guesses January 2021 from the folder" in p && "1 photo says it was taken in another month" in p && "FIX DATES" in p, p)
    }

    @Test fun cartellaSenzaMeseEPulita() {
        val el = LeggeData.Eletta(ms(2023, 1, 3), LeggeData.Fonte.OROLOGIO, true)
        val r = Giudizio.dateDi("Camera/xtra", listOf("v.mp4" to el), { it.first }, { true }, { it.second })
        assertTrue("file's clock" in r.parole()!!)
        val ok = Giudizio.dateDi("Camera/2021/01 2021", listOf("a.jpg" to LeggeData.Eletta(ms(2021, 1, 5), LeggeData.Fonte.UTENTE, true)), { it.first }, { true }, { it.second })
        assertNull(ok.parole())
        assertEquals("All judged · all dates sure", ok.contatore())
    }

    @Test fun alberoInteroDiceDove() {
        // la cartella dell'anno contata sull'albero: ogni file col periodo della SUA cartella, e le parole dicono dove
        val el = { y: Int, m: Int -> LeggeData.Eletta(ms(y, m, 2), LeggeData.Fonte.CARTELLA, false) }
        val voci = listOf(
            Triple("01 2021/a.jpg", el(2021, 1), true), Triple("01 2021/b.jpg", el(2021, 1), true),
            Triple("03 2021/c.jpg", el(2021, 3), true),
            Triple("03 2021/d.jpg", LeggeData.Eletta(ms(2021, 3, 9), LeggeData.Fonte.DENTRO, true), true),
        )
        val r = Giudizio.dateDi("Camera/2021", voci, { it.first.substringAfterLast('/') }, { it.third }, { it.second }, { "Camera/2021/" + it.first.substringBeforeLast('/') })
        assertEquals(4, r.media); assertEquals(3, r.daConfermare)
        assertEquals(listOf("Camera/2021/01 2021" to 2, "Camera/2021/03 2021" to 1), r.dove)
        val p = r.parole()!!
        assertTrue("Dates to confirm: 01 2021 (2), 03 2021 (1)" in p, p)
    }

    @Test fun leSciolteAccantoAlleSottocartelle() {
        // «0. Exam Days» = una sottocartella tutta a posto + foto sciolte: le parole dicono che mancano quelle sciolte
        val ok = LeggeData.Eletta(ms(2026, 6, 2), LeggeData.Fonte.UTENTE, true)
        val voci = listOf(Triple("06 2026 - Exam/a.jpg", ok, true), Triple("b.jpg", ok, false), Triple("c.jpg", ok, false))
        val r = Giudizio.dateDi("Club/0. Exam Days", voci, { it.first.substringAfterLast('/') }, { it.third }, { it.second },
            { "Club/0. Exam Days/" + it.first.substringBeforeLast('/', "") })
        assertEquals(2, r.daGiudicare); assertEquals(0, r.daConfermare)
        assertEquals("To judge: loose in this folder (2).", r.parole())
    }
}
