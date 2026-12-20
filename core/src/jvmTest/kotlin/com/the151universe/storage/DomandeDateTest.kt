package com.the151universe.storage

import java.io.ByteArrayInputStream
import java.io.InputStream
import java.nio.file.Files
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * le domande all'utente sulle date (le foto di un altro mese, per cartella e mese, un gesto per risposta), «It belongs
 * here» che fa la cartella blu e si spegne se la foto si sposta, e le date lette dentro uguali su ogni apparecchio.
 */
class DomandeDateTest {
    private fun ms(y: Int, m: Int, d: Int, h: Int = 12) = LocalDateTime.of(y, m, d, h, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    private fun casa() = Files.createTempDirectory("dt06").toFile()
    private fun f(p: String, size: Long = 1) = CloudEntry("/$p", p.substringAfterLast('/'), false, size, ms(2023, 6, 6), null, p)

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

    /** un cloud che sa dire byte e data di un file ([CloudDrive.info]) e conta le letture intere. */
    private class CloudConInfo : CloudDrive by CloudFinto() {
        val file = HashMap<String, ByteArray>(); var letture = 0; var orologio = 1_000L
        override val knowsInfo get() = true
        override fun info(ref: String): CloudEntry? = file[uriDecode(ref).trim('/')]?.let { CloudEntry(ref, ref, false, it.size.toLong(), orologio, null, ref) }
        override fun readSmall(relPath: String): ByteArray? { letture++; return file[relPath] }
        override fun putSmall(relPath: String, bytes: ByteArray) { file[relPath] = bytes; orologio += 1000 }
    }

    @Test fun laListaSiRiscaricaSoloSeLassuECambiata() {
        val cloud = CloudConInfo()
        cloud.file[CloudList.REMOTE_DENTRO] = "F/a.jpg\t10\t2023-05-04\nF/è b.jpg\t20\t\n".toByteArray()
        val tel = CasaDati(casa()); CloudList.forget(tel)
        assertEquals(2, CloudList.allineaDentro(tel, cloud)); assertEquals(1, cloud.letture)
        assertEquals("", CloudList.embedded(tel, "F/è b.jpg", 20))
        // riaperta (un altro processo: stessa casa, la lista ricaricata dal disco): lassù uguale, qui niente di nuovo → niente download
        CloudList.saveDates(tel)
        assertEquals(0, CloudList.allineaDentro(tel, cloud)); assertEquals(1, cloud.letture, "lassù uguale: non si riscarica")
        // qui una data nuova: si scarica, si manda, e poi di nuovo quiete
        CloudList.notaDentro(tel, "F/c.jpg", 30, "2024-01-02"); CloudList.saveDates(tel)
        assertEquals(0, CloudList.allineaDentro(tel, cloud)); assertEquals(2, cloud.letture)
        assertTrue(String(cloud.file[CloudList.REMOTE_DENTRO]!!).contains("F/c.jpg\t30\t2024-01-02"))
        assertEquals(0, CloudList.allineaDentro(tel, cloud)); assertEquals(2, cloud.letture, "dopo averla mandata, quiete")
        // un altro apparecchio cambia la lista lassù: si riscarica e la data arriva
        cloud.file[CloudList.REMOTE_DENTRO] = String(cloud.file[CloudList.REMOTE_DENTRO]!!).plus("F/d.jpg\t40\t2022-02-02\n").toByteArray(); cloud.orologio += 1000
        assertEquals(1, CloudList.allineaDentro(tel, cloud)); assertEquals(3, cloud.letture)
        assertEquals("2022-02-02", CloudList.embedded(tel, "F/d.jpg", 40))
        CloudList.forget(tel)
    }

    @AfterTest fun pulisci() { RegistroDate.attivo = null }

    @Test fun unaDomandaPerCartellaEMese() {
        // «05 2023 - Cipro»: 3 foto dicono giugno (tutte), «07 2022»: 1 di agosto e 1 di luglio (giusta)
        val date = mapOf("F/05 2023 - Cipro/a.jpg" to ms(2023, 6, 1), "F/05 2023 - Cipro/b.jpg" to ms(2023, 6, 2), "F/05 2023 - Cipro/c.jpg" to ms(2023, 6, 3),
            "F/07 2022/x.jpg" to ms(2022, 8, 1), "F/07 2022/y.jpg" to ms(2022, 7, 9))
        val voci = date.keys.map { f(it) }
        val dc = Giudizio.dateDi("F", voci, { it.name }, { true }, { e -> LeggeData.Eletta(date[e.path]!!, LeggeData.Fonte.DENTRO, true) }, { it.path.substringBeforeLast('/') })
        val q = dc.domande()
        assertEquals(2, q.size)
        assertEquals("F/05 2023 - Cipro", q[0].cartella); assertEquals(YearMonth.of(2023, 6), q[0].mese); assertTrue(q[0].tutta)
        assertEquals("05 2023 - Cipro: 3 photos say June 2023 (the folder says May 2023) — every photo in it", q[0].testo())
        assertEquals("F/07 2022", q[1].cartella); assertFalse(q[1].tutta); assertEquals(1, q[1].voci.size)
        // una cartella-giorno: la domanda dice i giorni, non «January… the folder says January»
        val g = Giudizio.dateDi("F", listOf(f("F/2025-01-26/a.jpg")), { it.name }, { true }, { LeggeData.Eletta(ms(2025, 1, 25), LeggeData.Fonte.DENTRO, true) }, { it.path.substringBeforeLast('/') }).domande()
        assertEquals("2025-01-26: 1 photo says 25 January 2025 (the folder says 26 January 2025) — every photo in it", g.single().testo())
    }

    @Test fun laMacchinaSbagliataTieneGiornoEOra() {
        val maggio = LeggeData.cartella("F/05 2023 - Cipro")!!
        assertEquals(ms(2023, 5, 3, 18), Giudizio.spostaNelMese(ms(2023, 6, 3, 18), maggio))
        // il 31 in un mese di 30 giorni = l'ultimo
        assertEquals(ms(2023, 4, 30, 9), Giudizio.spostaNelMese(ms(2023, 5, 31, 9), LeggeData.cartella("F/04 2023")!!))
        // una cartella-giorno: quel giorno, alla stessa ora
        assertEquals(ms(2025, 1, 26, 7), Giudizio.spostaNelMese(ms(2025, 1, 25, 7), LeggeData.cartella("F/2025-01-26")!!))
    }

    @Test fun staBeneQuiFaLaCartellaBluESiSpegneSpostandola() {
        val cloud = CloudFinto(); val reg = RegistroDate(casa()); RegistroDate.attivo = reg
        val ctx = CasaDati(casa()); CloudList.forget(ctx)
        val e = f("F/12 2021 - Capodanno/20220101_001500.jpg")
        val prima = CloudList.eletta(ctx, e)!!
        assertEquals(LeggeData.Fonte.NOME, prima.fonte)
        assertFalse(Giudizio.dataGiusta(prima, LeggeData.cartella("F/12 2021 - Capodanno")))
        val (n, _) = CorreggiData.cloudTutte(cloud, reg, listOf(Triple(e, prima.ms, prima.ms)), qui = true)
        assertEquals(1, n)
        val dopo = CloudList.eletta(ctx, e)!!
        assertTrue(dopo.qui); assertEquals(prima.ms, dopo.ms)
        assertTrue(Giudizio.dataGiusta(dopo, LeggeData.cartella("F/12 2021 - Capodanno")))
        // il telefono lo sa (il «qui» viaggia col registro)
        val tel = RegistroDate(casa()); tel.allinea(cloud)
        assertTrue(tel.qui("cloud:F/12 2021 - Capodanno/20220101_001500.jpg"))
        // undo: torna com'era
        CorreggiData.annullaCloudTutte(cloud, reg, listOf(e))
        assertFalse(reg.qui("cloud:F/12 2021 - Capodanno/20220101_001500.jpg"))
        // di nuovo, poi spostata in un'altra cartella: la data va dietro, il «qui» no
        CorreggiData.cloudTutte(cloud, reg, listOf(Triple(e, prima.ms, prima.ms)), qui = true)
        reg.sposta("cloud:F/12 2021 - Capodanno/20220101_001500.jpg", "cloud:F/01 2022/20220101_001500.jpg")
        assertEquals(prima.ms, reg.data("cloud:F/01 2022/20220101_001500.jpg"))
        assertFalse(reg.qui("cloud:F/01 2022/20220101_001500.jpg"))
    }

    @Test fun leDateLetteDentroValgonoPerTutti() {
        val cloud = CloudFinto()
        val pc = CasaDati(casa()); CloudList.forget(pc)
        CloudList.notaDentro(pc, "F/05 2023/a.jpg", 10, "2023-05-04")
        CloudList.notaDentro(pc, "F/05 2023/b.jpg", 20, "")
        CloudList.saveDates(pc)
        assertEquals(0, CloudList.allineaDentro(pc, cloud))
        assertTrue(String(cloud.file[CloudList.REMOTE_DENTRO]!!).contains("F/05 2023/a.jpg\t10\t2023-05-04"))
        // il telefono (un'altra casa: la lista delle date dentro è una per processo, si cambia casa con forget)
        val tel = CasaDati(casa()); CloudList.forget(tel)
        assertEquals(2, CloudList.allineaDentro(tel, cloud))
        assertEquals("2023-05-04", CloudList.embedded(tel, "F/05 2023/a.jpg", 10))
        assertEquals("", CloudList.embedded(tel, "F/05 2023/b.jpg", 20))
        assertNull(CloudList.embedded(tel, "F/05 2023/a.jpg", 11), "un file cambiato (altra dimensione) si rilegge")
        // lassù arriva una data per b (stessa dimensione): batte il «niente» di qui; una data non si perde mai per un «niente»
        cloud.file[CloudList.REMOTE_DENTRO] = "F/05 2023/a.jpg\t10\t\nF/05 2023/b.jpg\t20\t2023-05-09\n".toByteArray()
        assertEquals(1, CloudList.allineaDentro(tel, cloud))
        assertEquals("2023-05-09", CloudList.embedded(tel, "F/05 2023/b.jpg", 20))
        assertEquals("2023-05-04", CloudList.embedded(tel, "F/05 2023/a.jpg", 10))
        assertTrue(String(cloud.file[CloudList.REMOTE_DENTRO]!!).contains("F/05 2023/a.jpg\t10\t2023-05-04"), "e lassù torna la data")
        // spostata: la data dentro va dietro (anche una cartella intera)
        CloudList.spostaDentro(tel, "F/05 2023/b.jpg", "F/06 2023/b.jpg")
        assertEquals("2023-05-09", CloudList.embedded(tel, "F/06 2023/b.jpg", 20)); assertNull(CloudList.embedded(tel, "F/05 2023/b.jpg", 20))
        CloudList.spostaDentro(tel, "F/05 2023", "F/05 2023 - Cipro")
        assertEquals("2023-05-04", CloudList.embedded(tel, "F/05 2023 - Cipro/a.jpg", 10))
        CloudList.forget(tel)
    }
}
