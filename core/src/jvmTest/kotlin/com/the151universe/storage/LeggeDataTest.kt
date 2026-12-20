package com.the151universe.storage

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * una legge sola della data (scelta a mano > dentro > nome > cartella > orologio), il registro che sale nel cloud e
 * segue le rinomine, la data scritta dentro la foto senza toccare un pixel, On this day che vede subito una data sistemata.
 */
class LeggeDataTest {
    private fun ms(y: Int, mo: Int, d: Int, h: Int = 12, mi: Int = 0, s: Int = 0) = LocalDateTime.of(y, mo, d, h, mi, s).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    private fun casa(): File = Files.createTempDirectory("legge").toFile()
    private val adesso = System.currentTimeMillis()

    @AfterTest fun via() { RegistroDate.attivo = null }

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

    // ------------------------------------------------------------ la legge

    @Test fun ordineDellaLegge() {
        val cartella = LeggeData.cartella("Camera/2021/01 2021")!!
        val nome = LeggeData.nome("20210105_101010.jpg")
        assertEquals(LeggeData.Fonte.UTENTE, LeggeData.elegge(ms(2021, 1, 9), ms(2016, 1, 1), nome, cartella, adesso)!!.fonte)
        assertEquals(LeggeData.Fonte.DENTRO, LeggeData.elegge(null, ms(2021, 1, 3), nome, cartella, adesso)!!.fonte)
        assertEquals(LeggeData.Fonte.NOME, LeggeData.elegge(null, null, nome, cartella, adesso)!!.fonte)
        val c = LeggeData.elegge(null, null, null, cartella, ms(2023, 6, 6))!!
        assertEquals(LeggeData.Fonte.CARTELLA, c.fonte); assertEquals("2021-01-01", LeggeData.giorno(c.ms)); assertFalse(c.oraVera)
        assertEquals(ms(2021, 1, 20), LeggeData.elegge(null, null, null, cartella, ms(2021, 1, 20))!!.ms, "l'orologio dentro il mese della cartella è il momento migliore")
        assertEquals(LeggeData.Fonte.OROLOGIO, LeggeData.elegge(null, null, null, null, ms(2023, 6, 6))!!.fonte)
    }

    @Test fun lOrologioNonVinceMaiSuDentro() {
        // il caso vero del 2021 (Council 117): mtime 2023-06-06 di un travaso, EXIF 2021-05-01
        val e = LeggeData.elegge(null, ms(2021, 5, 1, 15, 30), LeggeData.nome("IMG_5166.JPG"), LeggeData.cartella("Camera/2021/05 2021"), ms(2023, 6, 6))!!
        assertEquals("2021-05-01", LeggeData.giorno(e.ms))
    }

    @Test fun spazzaturaNonVota() {
        assertEquals(LeggeData.Fonte.NOME, LeggeData.elegge(null, ms(1980, 1, 1), LeggeData.nome("IMG_20210105_101010.jpg"), null, adesso)!!.fonte)
        assertEquals(LeggeData.Fonte.DENTRO, LeggeData.elegge(adesso + 10L * 86_400_000L, ms(2021, 1, 3), null, null, adesso)!!.fonte)
    }

    @Test fun cartelleDellUtente() {
        assertEquals("2021-07-01", LeggeData.giorno(LeggeData.cartella("Camera/2021/07 2021 - Rossiglione")!!.first))
        assertEquals("2024-05-31", LeggeData.giorno(LeggeData.cartella("x/2024-05-31")!!.first))
        assertEquals("2022-08-01", LeggeData.giorno(LeggeData.cartella("x/August 2022")!!.first))
        assertNull(LeggeData.cartella("Camera/2021"))
        assertNull(LeggeData.cartella("Club/2023-24"))
    }

    @Test fun nomiETesto() {
        assertEquals("2024-05-31", LeggeData.giorno(LeggeData.nome("IMG-20240531-WA0003.jpg")!!.first))
        assertFalse(LeggeData.nome("IMG-20240531-WA0003.jpg")!!.second)
        assertEquals(ms(2021, 1, 5, 14, 3), LeggeData.leggiTesto("2021-01-05 14:03"))
        assertEquals(ms(2021, 1, 5, 14, 3), LeggeData.leggiTesto("5/1/2021 14:03"))
        assertEquals(ms(2021, 1, 5), LeggeData.leggiTesto("2021-01-05"))
        assertNull(LeggeData.leggiTesto("2021-13-05")); assertNull(LeggeData.leggiTesto("ieri"))
        assertEquals("2021-01-05 14:03", LeggeData.testo(ms(2021, 1, 5, 14, 3)))
    }

    // ------------------------------------------------------------ il registro

    @Test fun registroSaleSubitoEVaSullAltroApparecchio() {
        val cloud = CloudFinto()
        val pc = RegistroDate(casa()); val tel = RegistroDate(casa())
        val e = CloudEntry("/Camera/2021/01 2021/IMG_1.JPG", "IMG_1.JPG", false, 10, ms(2023, 6, 6), null, "Camera/2021/01 2021/IMG_1.JPG")
        val r = CorreggiData.cloud(cloud, pc, e, ms(2021, 1, 9, 18), ms(2023, 6, 6))
        assertTrue(r.ok); assertTrue(r.nelCloud, "sale subito: niente FINISHED")
        assertEquals(ms(2021, 1, 9, 18), cloud.orologi[e.ref], "anche l'orologio del file lassù")
        assertTrue(tel.allinea(cloud))
        assertEquals(ms(2021, 1, 9, 18), tel.data("cloud:Camera/2021/01 2021/IMG_1.JPG"))
        // l'undo da un altro apparecchio rimette l'orologio di PRIMA lassù (non la data che si mostrava)
        val u = CorreggiData.annullaCloud(cloud, tel, e, null)
        assertTrue(u.ok); assertEquals(ms(2023, 6, 6), cloud.orologi[e.ref]); assertNull(tel.data("cloud:Camera/2021/01 2021/IMG_1.JPG"))
        assertTrue(pc.allinea(cloud)); assertNull(pc.data("cloud:Camera/2021/01 2021/IMG_1.JPG"), "tolta anche sul PC")
        CorreggiData.cloud(cloud, tel, e, ms(2021, 1, 9, 18), null)
        // il telefono la vede con la legge: vince la mano dell'utente anche su una data dentro sbagliata
        RegistroDate.attivo = tel
        val el = CloudList.eletta(CasaDati(casa()), e)!!
        assertEquals(LeggeData.Fonte.UTENTE, el.fonte); assertEquals("2021-01-09", LeggeData.giorno(el.ms))
    }

    @Test fun risistemataNelloStessoMillisecondoNonSparisce() {
        // sistemata, tolta e risistemata con lo stesso orologio: la «tolta» già lassù non deve vincere il pari
        val cloud = CloudFinto(); val reg = RegistroDate(casa()); val k = "cloud:F/x.jpg"
        reg.metti(k, ms(2021, 1, 9), null, now = 1000); reg.allinea(cloud)
        reg.metti(k, null, ms(2021, 1, 9), now = 1000); reg.allinea(cloud)
        reg.metti(k, ms(2021, 1, 9), null, now = 1000); reg.allinea(cloud)
        assertEquals(ms(2021, 1, 9), reg.data(k))
        reg.sposta(k, "cloud:G/x.jpg", now = 1000); reg.allinea(cloud)
        assertEquals(ms(2021, 1, 9), reg.data("cloud:G/x.jpg")); assertNull(reg.data(k))
        val altro = RegistroDate(casa()); altro.allinea(cloud)
        assertEquals(ms(2021, 1, 9), altro.data("cloud:G/x.jpg"), "uguale sull'altro apparecchio")
    }

    @Test fun registroSegueRinomineEAnnulla() {
        val cloud = CloudFinto()
        val a = RegistroDate(casa()); val b = RegistroDate(casa())
        a.metti("cloud:F/x.jpg", ms(2021, 1, 9), null); a.allinea(cloud); b.allinea(cloud)
        b.sposta("cloud:F/x.jpg", "cloud:F/y.jpg"); b.allinea(cloud); a.allinea(cloud)
        assertNull(a.data("cloud:F/x.jpg")); assertEquals(ms(2021, 1, 9), a.data("cloud:F/y.jpg"))
        a.spostaCartella("cloud:F", "cloud:G"); a.allinea(cloud); b.allinea(cloud)
        assertEquals(ms(2021, 1, 9), b.data("cloud:G/y.jpg")); assertNull(b.data("cloud:F/y.jpg"))
        // annulla: torna la legge (nessuna data scelta prima)
        val c = RegistroDate(casa()); c.metti("cloud:z.jpg", ms(2021, 2, 2), ms(2023, 6, 6))
        assertNotNull(c.annulla("cloud:z.jpg")); assertNull(c.data("cloud:z.jpg"))
        assertNull(c.annulla("cloud:z.jpg"), "un annulla non si annulla da solo")
        // riaperto dal disco: c'è ancora
        val d = casa(); RegistroDate(d).metti("file:/a.jpg", ms(2021, 3, 3), null)
        assertEquals(ms(2021, 3, 3), RegistroDate(d).data("file:/a.jpg"))
    }

    @Test fun unoSpostamentoQualunqueSiPortaDietroLaData() {
        val ctx = CasaDati(casa()); CloudState.forget(ctx)
        val reg = RegistroDate(casa()); RegistroDate.attivo = reg
        reg.metti("cloud:Camera/2021/01 2021/a.jpg", ms(2021, 1, 9), null)
        reg.metti("cloud:Camera/2021/01 2021/sub/b.jpg", ms(2021, 1, 10), null)
        CloudState.moved(ctx, "/Camera/2021/01 2021/a.jpg", "/Camera/2021/02 2021/a.jpg")
        assertEquals(ms(2021, 1, 9), reg.data("cloud:Camera/2021/02 2021/a.jpg")); assertNull(reg.data("cloud:Camera/2021/01 2021/a.jpg"))
        CloudState.moved(ctx, "Camera/2021/01 2021", "Camera/2021/01 2021 - Neve")
        assertEquals(ms(2021, 1, 10), reg.data("cloud:Camera/2021/01 2021 - Neve/sub/b.jpg"))
    }

    @Test fun leChiaviDelSoloApparecchioNonSalgono() {
        val cloud = CloudFinto(); val a = RegistroDate(casa())
        a.metti("file:/home/x.jpg", ms(2021, 1, 1), null); a.metti("cloud:F/x.jpg", ms(2021, 1, 2), null); a.allinea(cloud)
        val lassu = String(cloud.file[RegistroDate.REMOTE]!!)
        assertTrue("cloud:F/x.jpg" in lassu); assertFalse("file:" in lassu)
    }

    // ------------------------------------------------------------ dentro la foto, senza toccare un pixel

    /** Una vera JPEG con EXIF: DateTime in IFD0, DateTimeOriginal e DateTimeDigitized nell'Exif IFD. */
    private fun jpegConExif(f: File, data: String) {
        val img = java.awt.image.BufferedImage(64, 48, java.awt.image.BufferedImage.TYPE_INT_RGB)
        for (y in 0 until 48) for (x in 0 until 64) img.setRGB(x, y, (x * 4 shl 16) or (y * 5 shl 8) or ((x + y) and 255))
        val jpg = ByteArrayOutputStream().also { javax.imageio.ImageIO.write(img, "jpg", it) }.toByteArray()
        val t = ByteArrayOutputStream()
        fun u16(v: Int) { t.write(v and 255); t.write(v shr 8 and 255) }
        fun u32(v: Int) { u16(v and 0xffff); u16(v ushr 16) }
        val d = (data + "\u0000").toByteArray(Charsets.US_ASCII) // 20 byte
        // TIFF: 8 di testa; IFD0 a 8 (2 voci: 2+24+4=30) → 38; Exif IFD a 38 (2 voci: 30) → 68; valori a 68, 88, 108
        t.write("II".toByteArray()); u16(42); u32(8)
        u16(2); u16(0x0132); u16(2); u32(20); u32(68); u16(0x8769); u16(4); u32(1); u32(38); u32(0)
        u16(2); u16(0x9003); u16(2); u32(20); u32(88); u16(0x9004); u16(2); u32(20); u32(108); u32(0)
        t.write(d); t.write(d); t.write(d)
        val tiff = t.toByteArray()
        val app1 = ByteArrayOutputStream().apply { write(0xFF); write(0xE1); val len = 2 + 6 + tiff.size; write(len shr 8); write(len and 255); write("Exif\u0000\u0000".toByteArray(Charsets.ISO_8859_1)); write(tiff) }.toByteArray()
        f.writeBytes(jpg.copyOfRange(0, 2) + app1 + jpg.copyOfRange(2, jpg.size))
    }

    private fun pixel(f: File) = javax.imageio.ImageIO.read(f).let { i -> IntArray(i.width * i.height) { i.getRGB(it % i.width, it / i.width) } }

    @Test fun dataDentroLaFotoSenzaToccareUnPixel() {
        val d = casa(); val f = File(d, "IMG_1.jpg"); jpegConExif(f, "2016:01:01 00:00:05")
        assertEquals(ms(2016, 1, 1, 0, 0, 5), LeggeData.exif(f))
        val prima = f.readBytes(); val pixPrima = pixel(f)
        assertTrue(ExifData.riscrivi(f, ms(2021, 1, 9, 18, 30, 15)))
        val dopo = f.readBytes()
        assertEquals(prima.size, dopo.size)
        val diversi = prima.indices.count { prima[it] != dopo[it] }
        assertTrue(diversi in 1..57, "cambiano solo i 3×19 caratteri della data ($diversi)")
        assertTrue(pixPrima.contentEquals(pixel(f)), "pixel identici")
        assertEquals(ms(2021, 1, 9, 18, 30, 15), LeggeData.exif(f))
        assertEquals(listOf("2021:01:09 18:30:15", "2021:01:09 18:30:15", "2021:01:09 18:30:15"), dateExif(f))
        assertTrue(d.listFiles()!!.none { it.name.contains("151date") || it.name.endsWith(".tmp") }, "niente provvisori rimasti")
    }

    @Test fun senzaIlPostoDellaDataNonSiScriveMaVaNelRegistro() {
        val d = casa(); val f = File(d, "foto.jpg")
        javax.imageio.ImageIO.write(java.awt.image.BufferedImage(8, 8, java.awt.image.BufferedImage.TYPE_INT_RGB), "jpg", f)
        val prima = f.readBytes()
        assertFalse(ExifData.riscrivi(f, ms(2021, 1, 9)))
        assertTrue(prima.contentEquals(f.readBytes()))
        val reg = RegistroDate(casa()); RegistroDate.attivo = reg
        val r = CorreggiData.locale(f, ms(2021, 1, 9, 10), f.lastModified(), reg)
        assertTrue(r.ok); assertFalse(r.dentro)
        assertEquals(ms(2021, 1, 9, 10), f.lastModified())
        assertEquals(LeggeData.Fonte.UTENTE, LeggeData.di(f)!!.fonte)
        assertEquals("2021-01-09", LeggeData.giorno(ShotDate.of(f.path, f.name, "image/jpeg", 0, f.lastModified())))
    }

    @Test fun localeDentroEAnnullaRimetteLaDataDiPrima() {
        val d = casa(); val f = File(d, "IMG_2.jpg"); jpegConExif(f, "2016:01:01 00:00:05")
        val reg = RegistroDate(casa()); RegistroDate.attivo = reg
        val r = CorreggiData.locale(f, ms(2021, 1, 9, 18), ms(2016, 1, 1, 0, 0, 5), reg)
        assertTrue(r.dentro); assertEquals(ms(2021, 1, 9, 18), LeggeData.exif(f))
        val orologio = 1_600_000_000_000L
        CorreggiData.annullaLocale(f, null, reg); f.setLastModified(orologio)
        CorreggiData.locale(f, ms(2021, 1, 9, 18), null, reg)
        assertTrue(CorreggiData.annullaLocale(f, null, reg).ok)
        assertEquals(ms(2016, 1, 1, 0, 0, 5), LeggeData.exif(f), "dentro torna com'era")
        assertEquals(orologio, f.lastModified(), "e l'orologio del file pure")
        assertNull(reg.data(LeggeData.chiaveDi(f)))
    }

    @Test fun laCopiaDiUnFileDelCloudNonSiTocca() {
        val d = casa(); val sub = File(d, "Camera/2021/01 2021").apply { mkdirs() }
        val f = File(sub, "IMG_3.jpg"); jpegConExif(f, "2016:01:01 00:00:05")
        LeggeData.copieDelCloud = listOf(d.path to "")
        try {
            assertEquals("cloud:Camera/2021/01 2021/IMG_3.jpg", LeggeData.chiaveDi(f))
            val reg = RegistroDate(casa()); RegistroDate.attivo = reg
            val prima = f.readBytes()
            val r = CorreggiData.locale(f, ms(2021, 1, 9, 18), null, reg)
            assertTrue(r.ok); assertFalse(r.dentro)
            assertTrue(prima.contentEquals(f.readBytes()), "mai un byte: la copia deve restare uguale a quella lassù")
            assertEquals(ms(2021, 1, 9, 18), reg.data("cloud:Camera/2021/01 2021/IMG_3.jpg"))
        } finally { LeggeData.copieDelCloud = emptyList() }
    }

    // ------------------------------------------------------------ On this day vede subito una data sistemata

    @Test fun onThisDaySegueIlRegistro() {
        val ctx = CasaDati(casa())
        val cloud = CloudFinto()
        Index.forget(ctx)
        val dir = CloudList.dir(ctx).apply { mkdirs() }
        File(dir, "media-index.json").writeText("""{"version":1,"buckets":{"06-06":[{"path":"Camera/2021/01 2021/IMG_1.JPG","name":"IMG_1.JPG","kind":"image","capturedDate":"2023-06-06","year":"2023"}]}}""")
        File(dir, "meta.json").writeText("""{"cloud":"finto","base":"","builtAt":${System.currentTimeMillis()},"scanAt":1}""")
        Index.load(ctx, cloud, force = true)
        assertTrue(Index.available)
        assertEquals(1, Index.onThisDay("06-06").sumOf { it.second.size })
        val reg = RegistroDate(casa()); RegistroDate.attivo = reg
        reg.metti("cloud:Camera/2021/01 2021/IMG_1.JPG", ms(2021, 1, 9), null)
        assertEquals(0, Index.onThisDay("06-06").sumOf { it.second.size })
        assertEquals(listOf("2021"), Index.onThisDay("01-09").map { it.first })
    }
}
