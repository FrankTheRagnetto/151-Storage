package com.the151universe.storage

import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * il giornale del giorno (gesti per giorno LOCALE, solo del cloud, mai in giù) e il file dei giorni di scatto
 * (rifatto dalle fonti: una data sistemata sposta la foto fra due giorni, giudicata = tenuta o stella, niente riscrittura
 * se uguale). Dati anonimi fatti qui, cloud finto in memoria.
 */
class GiornaleTest {
    private fun ms(y: Int, mo: Int, d: Int, h: Int = 12, mi: Int = 0) = LocalDateTime.of(y, mo, d, h, mi).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    private fun casa(): File = Files.createTempDirectory("giornale").toFile()

    @AfterTest fun via() { Giornale.attivo = null; RegistroDate.attivo = null; Giornale.dimenticaGiorni() }

    private class CloudFinto : CloudDrive {
        val file = HashMap<String, ByteArray>()
        var scritture = 0
        override val label = "finto"; override val rootRef = "/"
        override fun list(dirRef: String, dirPath: String) = emptyList<CloudEntry>()
        override fun resolveDir(relPath: String, create: Boolean): String? = if (create) relPath else null
        override fun upload(dirRef: String, name: String, size: Long, open: () -> InputStream, progress: (Long) -> Unit, cancelled: () -> Boolean, mtime: Long) = UploadResult.Cancelled
        override fun open(entry: CloudEntry, start: Long, end: Long): InputStream = ByteArrayInputStream(ByteArray(0))
        override fun streamUri(entry: CloudEntry): Pair<String, Map<String, String>>? = null
        override fun check(): String? = null
        override fun rename(e: CloudEntry, newName: String) = ""
        override fun transfer(e: CloudEntry, destDir: String, copy: Boolean) = ""
        override fun readSmall(relPath: String) = file[relPath]
        override fun putSmall(relPath: String, bytes: ByteArray) { file[relPath] = bytes; scritture++ }
        override fun moveTo(e: CloudEntry, destDir: String, name: String) {}
        override fun deletePath(relPath: String, isDir: Boolean) {}
    }

    @Test fun gestiPerGiornoLocale() {
        val g = Giornale(casa(), "pc"); Giornale.attivo = g
        val v = Visti(casa()); val s = Stelle(casa())
        // 23:30 dell'8 e 07:30 del 9, ora di qui: due giorni diversi
        v.metti(listOf("cloud:F/a.jpg", "cloud:F/b.jpg", "file:/home/x/c.jpg"), true, now = ms(2026, 12, 8, 23, 30))
        v.metti(listOf("cloud:F/a.jpg", "cloud:F/d.jpg"), true, now = ms(2026, 12, 9, 7, 30))
        s.metti(listOf("cloud:F/a.jpg", "pc:/home/x/c.jpg"), true, now = ms(2026, 12, 9, 7, 31))
        s.metti(listOf("cloud:F/a.jpg"), true, now = ms(2026, 12, 9, 7, 32))     // già accesa: non conta di nuovo
        s.metti(listOf("cloud:F/z.jpg"), true, now = ms(2026, 12, 9, 7, 33), conta = false) // portata dentro, non un gesto
        assertTrue(g.dev.startsWith("pc-"))
        assertEquals(2L, g.di("2026-12-08")["kept"], "solo le due del cloud, il file del PC no")
        assertEquals(1L, g.di("2026-12-09")["kept"], "a.jpg era già tenuta: solo d.jpg")
        assertEquals(1L, g.di("2026-12-09")["starred"])
        assertEquals(0L, g.di("2026-12-08")["starred"])
    }

    /** ancora sveglio dopo mezzanotte = la sera prima; dalle 06:00 il giorno nuovo. */
    @Test fun dopoMezzanotteEALaSeraPrima() {
        val g = Giornale(casa(), "pc"); Giornale.attivo = g
        val v = Visti(casa())
        v.metti(listOf("cloud:F/a.jpg"), true, now = ms(2026, 12, 8, 23, 30))
        v.metti(listOf("cloud:F/b.jpg"), true, now = ms(2026, 12, 9, 1, 30))
        v.metti(listOf("cloud:F/c.jpg"), true, now = ms(2026, 12, 9, 5, 59))
        v.metti(listOf("cloud:F/d.jpg"), true, now = ms(2026, 12, 9, 6, 0))
        assertEquals(3L, g.di("2026-12-08")["kept"], "23:30, 01:30 e 05:59: la sera dell'8")
        assertEquals(1L, g.di("2026-12-09")["kept"], "06:00: il 9")
        assertEquals("2025-12-31", Giornale.giornoSveglio(ms(2026, 1, 1, 1, 0)))
    }

    @Test fun cestinoConLaMisura() {
        val g = Giornale(casa(), "phone"); Giornale.attivo = g
        val t = FolderTrash(CloudFinto(), ".151-storage-trash", "", shared = false)
        t.delete(listOf(CloudEntry("F/a.jpg", "a.jpg", false, 100, 0, null, "F/a.jpg"), CloudEntry("F/b.mp4", "b.mp4", false, 250, 0, null, "F/b.mp4")))
        val oggi = g.di(Giornale.giornoSveglio(System.currentTimeMillis()))
        assertEquals(2L, oggi["deleted"]); assertEquals(350L, oggi["bytes"])
        assertTrue(g.dev.startsWith("phone-"))
    }

    @Test fun rinominaNellaStessaCartellaNonESpostamento() {
        val ctx = CasaDati(casa())
        val g = Giornale(casa(), "pc"); Giornale.attivo = g
        try {
            CloudState.moved(ctx, "Camera/01 2021/a.jpg", "Camera/01 2021/20210105_a.jpg")
            val oggi = { g.di(Giornale.giornoSveglio(System.currentTimeMillis()))["moved"] }
            assertEquals(0L, oggi(), "rinominata lì dentro")
            CloudState.moved(ctx, "Camera/01 2021/20210105_a.jpg", "Camera/02 2021/20210105_a.jpg")
            assertEquals(1L, oggi())
            CloudState.moved(ctx, "Camera/03 2021", "Camera/2021/03 2021")   // una cartella intera: 1
            assertEquals(2L, oggi())
        } finally { CloudState.forget(ctx) }
    }

    @Test fun ilGiornaleNonScendeMai() {
        val cloud = CloudFinto()
        val d = casa()
        val g = Giornale(d, "pc"); Giornale.attivo = g
        val v = Visti(casa())
        val giorno = ms(2026, 12, 8)
        v.metti(listOf("cloud:a.jpg", "cloud:b.jpg"), true, now = giorno)
        v.metti(listOf("cloud:a.jpg"), false, now = giorno + 1)        // tolta: il gesto di prima resta
        assertEquals(2L, g.di("2026-12-08")["kept"])
        // lassù c'è di più (la cartella dei dati rifatta con lo stesso apparecchio): vince il più grande, voce per voce
        cloud.file[Giornale.remoto(g.dev)] = """{"v":1,"dev":"${g.dev}","days":{"2026-12-08":{"kept":5,"starred":0,"deleted":1,"bytes":9,"moved":0}}}""".toByteArray()
        assertTrue(g.sali(cloud))
        val su = JSONObject(String(cloud.file[Giornale.remoto(g.dev)]!!))
        assertEquals(g.dev, su.getString("dev")); assertEquals(1, su.getInt("v"))
        val giornoSu = su.getJSONObject("days").getJSONObject("2026-12-08")
        assertEquals(5, giornoSu.getInt("kept")); assertEquals(1, giornoSu.getInt("deleted")); assertEquals(9, giornoSu.getInt("bytes"))
        assertFalse(g.sali(cloud), "niente di nuovo: non si riscrive")
        // riaperto: la copia di qui ricorda tutto, anche lo stesso apparecchio
        val g2 = Giornale(d, "pc")
        assertEquals(g.dev, g2.dev); assertEquals(5L, g2.di("2026-12-08")["kept"])
    }

    @Test fun giorniDerivatiDalleFonti() {
        val ctx = CasaDati(casa())
        val cloud = CloudFinto()
        Index.forget(ctx)
        val dir = CloudList.dir(ctx).apply { mkdirs() }
        fun voce(p: String, d: String) = """{"path":"$p","kind":"image","capturedDate":"$d","year":"${d.take(4)}"}"""
        File(dir, "media-index.json").writeText("""{"version":1,"buckets":{"01-05":[${voce("Camera/2021/01 2021/a.jpg", "2021-01-05")},${voce("Camera/2021/01 2021/b.jpg", "2021-01-05")}],""" +
            """"01-06":[${voce("Camera/2021/01 2021/c.jpg", "2021-01-06")}]}}""")
        File(dir, "meta.json").writeText("""{"cloud":"finto","base":"","builtAt":${System.currentTimeMillis()},"scanAt":1}""")
        Index.load(ctx, cloud, force = true)
        val reg = RegistroDate(casa()); RegistroDate.attivo = reg
        val v = Visti(casa()); val s = Stelle(casa())
        v.metti(listOf("cloud:Camera/2021/01 2021/a.jpg"), true)
        s.metti(listOf("cloud:Camera/2021/01 2021/c.jpg"), true)
        val giudicata = { k: String -> v.ha(k) || s.ha(k) }
        val prima = Giornale.giorni(Index.giorniScatto(), giudicata)
        assertEquals(3, prima.media); assertEquals(2, prima.giudicate, "tenuta O stella")
        assertEquals(listOf(2, 1), prima.shot["2021-01-05"]!!.toList())
        assertEquals(listOf(1, 1), prima.shot["2021-01-06"]!!.toList(), "c ha solo la stella: giudicata, giorno tutto giudicato")
        // b sistemata a mano al 6: lascia il 5 e va nel 6, tutti e due i conti cambiano
        reg.metti("cloud:Camera/2021/01 2021/b.jpg", ms(2021, 1, 6), null)
        val dopo = Giornale.giorni(Index.giorniScatto(), giudicata)
        assertEquals(listOf(1, 1), dopo.shot["2021-01-05"]!!.toList())
        assertEquals(listOf(2, 1), dopo.shot["2021-01-06"]!!.toList())
        assertEquals(3, dopo.media)
        Index.forget(ctx)
    }

    /** il totale scritto = il numero delle cartelle (Tipi.isMedia): RAW, MTS e foto senza data contano, solo Camera/, niente nascoste, spostate seguite, cancellate fuori. */
    @Test fun totaleUgualeAlleCartelle() {
        val ctx = CasaDati(casa())
        val cloud = CloudFinto()
        Index.forget(ctx)
        val dir = CloudList.dir(ctx).apply { mkdirs() }
        File(dir, "media-index.json").writeText("""{"version":1,"buckets":{"01-05":[{"path":"Camera/2021/a.jpg","kind":"image","capturedDate":"2021-01-05","year":"2021"}]}}""")
        File(dir, "meta.json").writeText("""{"cloud":"finto","base":"","builtAt":${System.currentTimeMillis()},"scanAt":1}""")
        Index.load(ctx, cloud, force = true)
        RegistroDate.attivo = RegistroDate(casa())
        fun f(n: String) = ListFile.Kid(n, false, 10, 1)
        val kids = mapOf(
            "" to listOf(ListFile.Kid("Camera", true, 0, 1), ListFile.Kid("Documents", true, 0, 1)),
            "Camera" to listOf(ListFile.Kid("2021", true, 0, 1)),
            "Camera/2021" to listOf(f("a.jpg"), f("b.ARW"), f("c.cr2"), f("d.MTS"), f("e.jpg"), f("note.txt"), f(".x.jpg"), f("via.jpg")),
            "Camera/.thumbs" to listOf(f("t.jpg")),
            "Documents" to listOf(f("scan.jpg")))
        CloudState.deleted(ctx, listOf("Camera/2021/via.jpg"))
        val g = Giornale.giorni(Index.giorniScatto() + Index.mediaVivi(kids)) { it == "cloud:Camera/2021/b.ARW" }
        assertEquals(5, g.media, "a + ARW + CR2 + MTS + e senza data; non txt, nascoste, fuori da Camera, cancellate")
        assertEquals(1, g.giudicate)
        assertEquals(listOf(1, 0), g.shot["2021-01-05"]!!.toList(), "a una volta sola, nel suo giorno")
        CloudState.forget(ctx); Index.forget(ctx)
    }

    @Test fun lostessoContenutoNonSiRiscrive() {
        val cloud = CloudFinto()
        val g = Giornale.giorni(listOf("cloud:a.jpg" to "2021-01-05", "cloud:b.jpg" to "2021-01-05", "cloud:c.jpg" to ""), { it == "cloud:a.jpg" })
        assertEquals(3, g.media); assertEquals(1, g.shot.size, "senza giorno: solo nel totale")
        assertTrue(Giornale.pubblicaGiorni(cloud, "pc", g, now = 1000))
        val su = JSONObject(String(cloud.file[Giornale.GIORNI]!!))
        assertEquals(1000L, su.getLong("at")); assertEquals("pc", su.getString("by"))
        assertEquals(2, su.getJSONObject("shot").getJSONArray("2021-01-05").getInt(0))
        assertFalse(Giornale.pubblicaGiorni(cloud, "pc", g, now = 2000), "uguale: niente")
        Giornale.dimenticaGiorni()   // un'altra accensione: legge lassù, uguale a parte «at»
        val rifatto = Giornale.giorni(listOf("cloud:b.jpg" to "2021-01-05", "cloud:a.jpg" to "2021-01-05", "cloud:c.jpg" to ""), { it == "cloud:a.jpg" })
        assertFalse(Giornale.pubblicaGiorni(cloud, "pc", rifatto, now = 3000))
        assertEquals(1, cloud.scritture)
        assertEquals(1000L, JSONObject(String(cloud.file[Giornale.GIORNI]!!)).getLong("at"))
        // cambia un conto: si riscrive
        assertTrue(Giornale.pubblicaGiorni(cloud, "pc", Giornale.giorni(listOf("cloud:a.jpg" to "2021-01-05"), { true }), now = 4000))
        assertEquals(2, cloud.scritture)
    }
}
