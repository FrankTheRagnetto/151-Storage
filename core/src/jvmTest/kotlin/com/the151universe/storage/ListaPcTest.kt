package com.the151universe.storage

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.util.Calendar
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * la lista e l'indice del telefono ([CloudList], [Index]) girano anche sul PC. Un cloud finto in memoria,
 * dati anonimi fatti qui: Oggi negli anni, Random, Un giorno a caso e i doppioni come sul telefono;
 * quello fuori da Camera resta fuori. Più le date dentro i file lette sul PC (EXIF, video).
 */
class ListaPcTest {
    private fun t(y: Int, m: Int, d: Int) = Calendar.getInstance().apply { clear(); set(y, m - 1, d, 12, 0) }.timeInMillis
    private fun f(path: String, size: Long, mtime: Long = t(2020, 1, 1)) = CloudEntry(path, path.substringAfterLast('/'), false, size, mtime, null, path)
    private fun d(path: String) = CloudEntry("$path/", path.substringAfterLast('/'), true, -1, 0, null, path)

    private val voci = listOf(
        d("Camera"), d("Camera/2024"), d("Camera/2024/copia"), d("Camera/2023"), d("Camera/2023/2023-05-31"), d("Camera/2022"),
        f("Camera/2024/IMG_20240531_120000.jpg", 100), f("Camera/2024/copia/IMG_20240531_120000.jpg", 100),
        f("Camera/2023/2023-05-31/clip.mp4", 200), f("Camera/2022/GX010001.MP4", 300, t(2022, 11, 29)),
        d("Club"), d("Club/2024-25"), f("Club/2024-25/IMG_20250531_100000.jpg", 400),
        d("Documents"), f("Documents/a.pdf", 100), f("Camera/.nascosta.jpg", 100),
    )

    private inner class CloudFinto : CloudDrive {
        override val label = "finto"; override val rootRef = "/"
        override fun list(dirRef: String, dirPath: String) = voci.filter { it.path.substringBeforeLast('/', "") == dirPath.trim('/') }
        override fun listAll(relRoot: String) = TreeListing(voci.filter { relRoot.isEmpty() || it.path.startsWith("$relRoot/") }, true)
        override fun md5(relPaths: List<String>) = relPaths.associate { it.trim('/') to (if (it.endsWith("IMG_20240531_120000.jpg")) "aaa" else "u-$it") }
        override fun resolveDir(relPath: String, create: Boolean): String? = null
        override fun upload(dirRef: String, name: String, size: Long, open: () -> InputStream, progress: (Long) -> Unit, cancelled: () -> Boolean, mtime: Long) = UploadResult.Cancelled
        override fun open(entry: CloudEntry, start: Long, end: Long): InputStream = ByteArrayInputStream(ByteArray(0))
        override fun streamUri(entry: CloudEntry): Pair<String, Map<String, String>>? = null
        override fun check(): String? = null
        override fun rename(e: CloudEntry, newName: String) = ""
        override fun transfer(e: CloudEntry, destDir: String, copy: Boolean) = ""
        override fun readSmall(relPath: String): ByteArray? = null
        override fun putSmall(relPath: String, bytes: ByteArray) {}
        override fun moveTo(e: CloudEntry, destDir: String, name: String) {}
        override fun deletePath(relPath: String, isDir: Boolean) {}
    }

    @Test fun listaEIndiceSulPc() {
        val casa = CasaDati(Files.createTempDirectory("lista-pc").toFile())
        try {
            val drive = CloudFinto()
            val scan = assertNotNull(CloudList.scan(drive) { false })
            val built = CloudList.publish(casa, drive, scan, emptyMap())
            assertEquals(4, built.media, "le 4 foto e video di Camera, non Club né il nascosto")
            assertEquals(1, CloudList.duplicates(casa, drive, scan) { false })
            Index.load(casa, drive, force = true)
            assertEquals("phone", Index.source)
            val oggi = Index.onThisDay("05-31")
            assertEquals(listOf("2023", "2024"), oggi.map { it.first })
            assertEquals(2, oggi.last().second.size)
            assertEquals("Camera/2022/GX010001.MP4", Index.onThisDay("11-29").single().second.single().path, "la data del file, ultima regola")
            assertEquals(4, Index.random(16).size)
            assertTrue(Index.randomDay() in setOf("05-31", "11-29"))
            assertEquals(listOf(2), Index.duplicates().map { it.files.size })
            // spostato fuori da Camera (anche dal telefono): via da Oggi, subito, senza rifare la lista
            CloudState.moved(casa, "Camera/2022/GX010001.MP4", "Club/2022-23/GX010001.MP4")
            assertTrue(Index.onThisDay("11-29").isEmpty(), "spostato fuori da Camera: non è più fra le foto")
        } finally { casa.filesDir.deleteRecursively() }
    }

    @Test fun dataDentroIlVideo() {
        val dir = Files.createTempDirectory("video-pc").toFile()
        try {
            val v = File(dir, "v.mp4")
            val p = ProcessBuilder("ffmpeg", "-nostdin", "-loglevel", "error", "-f", "lavfi", "-i", "color=c=black:s=64x64:d=1",
                "-metadata", "creation_time=2024-10-31T23:30:00Z", v.path).redirectErrorStream(true).start()
            assertEquals(0, p.waitFor())
            assertEquals("20241031T233000.000Z", dataVideoDentro(v))
            // come sul telefono: dall'ora UTC al giorno (e, #sj8z, all'ora) dell'orologio di qui
            val atteso = LeggeData.momentoTesto(java.time.Instant.parse("2024-10-31T23:30:00Z").toEpochMilli())
            assertEquals(atteso, CloudList.fileDate(v))
        } finally { dir.deleteRecursively() }
    }

    @Test fun dataDentroLaFoto() {
        val dir = Files.createTempDirectory("foto-pc").toFile()
        try {
            val img = java.awt.image.BufferedImage(16, 16, java.awt.image.BufferedImage.TYPE_INT_RGB)
            val jpg = ByteArrayOutputStream().also { javax.imageio.ImageIO.write(img, "jpg", it) }.toByteArray()
            // un APP1 Exif minimo: IFD0 → ExifIFD → DateTimeOriginal
            val tiff = ByteArrayOutputStream().apply {
                fun u16(x: Int) { write(x shr 8); write(x and 255) }
                fun u32(x: Int) { u16(x ushr 16); u16(x and 0xffff) }
                write("MM".toByteArray()); u16(42); u32(8)
                u16(1); u16(0x8769); u16(4); u32(1); u32(26); u32(0)
                u16(1); u16(0x9003); u16(2); u32(20); u32(44); u32(0)
                write("2024:05:31 22:58:29".toByteArray()); write(0)
            }.toByteArray()
            val app1 = "Exif".toByteArray() + byteArrayOf(0, 0) + tiff
            val len = app1.size + 2
            val out = byteArrayOf(jpg[0], jpg[1], 0xFF.toByte(), 0xE1.toByte(), (len shr 8).toByte(), (len and 255).toByte()) + app1 + jpg.copyOfRange(2, jpg.size)
            val f = File(dir, "a.jpg").apply { writeBytes(out) }
            assertEquals("2024:05:31 22:58:29", dateExif(f)[0])
            assertEquals("2024-05-31T22:58:29", CloudList.fileDate(f), "#sj8z: col giorno anche l'ora")
            assertNotNull(CloudList.dhash(f))
        } finally { dir.deleteRecursively() }
    }
}
