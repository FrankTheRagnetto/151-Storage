package com.the151universe.storage

import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.util.Calendar
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * una cartella dove le copie sono normali esce da Duplicates e Similar, per scelta di chi usa
 * l'app, su ogni apparecchio; e Similar ha il suo bottone, calcolato anche dal PC con le sue anteprime.
 * Cloud finto in memoria, nomi inventati qui.
 */
class FuoriDoppioniTest {
    private fun t(y: Int, m: Int, d: Int) = Calendar.getInstance().apply { clear(); set(y, m - 1, d, 12, 0) }.timeInMillis
    private fun f(path: String, size: Long) = CloudEntry(path, path.substringAfterLast('/'), false, size, t(2021, 3, 4), null, path)
    private fun d(path: String) = CloudEntry("$path/", path.substringAfterLast('/'), true, -1, 0, null, path)

    private val voci = listOf(
        d("Camera"), d("Camera/2021"), d("Camera/2021/b"),
        f("Camera/2021/IMG_20210304_100000.jpg", 100), f("Camera/2021/b/IMG_20210304_100000.jpg", 100), // copia vera
        f("Camera/2021/IMG_20210304_100500.jpg", 220), f("Camera/2021/IMG_20210304_100501.jpg", 230),  // raffica
        d("Corsi"), d("Corsi/Gruppo A"), f("Corsi/Gruppo A/foto.jpg", 500), d("Corsi/Gruppo B"), f("Corsi/Gruppo B/foto.jpg", 500),
    )

    private inner class CloudFinto : CloudDrive {
        val piccoli = HashMap<String, ByteArray>()
        val impronteChieste = ArrayList<String>()
        override val label = "finto"; override val rootRef = "/"
        override fun list(dirRef: String, dirPath: String) = voci.filter { it.path.substringBeforeLast('/', "") == dirPath.trim('/') }
        override fun listAll(relRoot: String) = TreeListing(voci.filter { relRoot.isEmpty() || it.path.startsWith("$relRoot/") }, true)
        override fun md5(relPaths: List<String>): Map<String, String> {
            impronteChieste += relPaths
            return relPaths.associate { it.trim('/') to (if (it.endsWith("100000.jpg")) "aaa" else if (it.endsWith("foto.jpg")) "ccc" else "u-$it") }
        }
        override fun resolveDir(relPath: String, create: Boolean): String? = null
        override fun upload(dirRef: String, name: String, size: Long, open: () -> InputStream, progress: (Long) -> Unit, cancelled: () -> Boolean, mtime: Long) = UploadResult.Cancelled
        override fun open(entry: CloudEntry, start: Long, end: Long): InputStream = ByteArrayInputStream(ByteArray(0))
        override fun streamUri(entry: CloudEntry): Pair<String, Map<String, String>>? = null
        override fun check(): String? = null
        override fun rename(e: CloudEntry, newName: String) = ""
        override fun transfer(e: CloudEntry, destDir: String, copy: Boolean) = ""
        override fun readSmall(relPath: String): ByteArray? = piccoli[relPath]
        override fun putSmall(relPath: String, bytes: ByteArray) { piccoli[relPath] = bytes }
        override fun moveTo(e: CloudEntry, destDir: String, name: String) {}
        override fun deletePath(relPath: String, isDir: Boolean) {}
    }

    /** Un'anteprima: sfumatura orizzontale, [spinta] la cambia appena (raffica = quasi uguale). */
    private fun anteprima(f: File, spinta: Int) {
        val img = java.awt.image.BufferedImage(90, 80, java.awt.image.BufferedImage.TYPE_INT_RGB)
        for (x in 0 until 90) for (y in 0 until 80) { val v = (x * 255 / 90 + spinta).coerceIn(0, 255); img.setRGB(x, y, (v shl 16) or (v shl 8) or v) }
        f.parentFile.mkdirs(); javax.imageio.ImageIO.write(img, "jpg", f)
    }

    @Test fun cartellaFuoriDaDuplicatesSubitoEPerSempre() {
        val casa = CasaDati(Files.createTempDirectory("fuori-dup").toFile())
        try {
            val drive = CloudFinto()
            val scan = assertNotNull(CloudList.scan(drive) { false })
            CloudList.publish(casa, drive, scan, emptyMap())
            assertEquals(2, CloudList.duplicates(casa, drive, scan) { false }, "Camera e Corsi")
            Index.load(casa, drive, force = true)
            assertEquals(2, Index.duplicates().size)
            // il gesto: subito fuori, senza rifare la lista
            Index.fuoriAdesso(FuoriDoppioni.metti(casa, drive, listOf("Corsi"), true))
            assertEquals(listOf(listOf("Camera/2021/IMG_20210304_100000.jpg", "Camera/2021/b/IMG_20210304_100000.jpg")),
                Index.duplicates().map { it.files.sorted() }, "Corsi via da Duplicates appena scelto")
            assertTrue(Index.hasDups())
            // il giro dopo non chiede nemmeno le impronte di Corsi
            drive.impronteChieste.clear(); File(CloudList.dir(casa), "md5.tsv").delete()
            assertEquals(1, CloudList.duplicates(casa, drive, scan) { false })
            assertTrue(drive.impronteChieste.none { it.startsWith("Corsi") }, "impronte chieste: ${drive.impronteChieste}")
            // l'altro apparecchio (casa nuova, stesso cloud) legge la stessa scelta
            val altra = CasaDati(Files.createTempDirectory("fuori-dup-2").toFile())
            try { assertEquals(setOf("Corsi"), FuoriDoppioni.leggi(altra, drive)) } finally { altra.filesDir.deleteRecursively() }
            // spostata dall'app: la scelta la segue
            FuoriDoppioni.spostato(casa, drive, "Corsi", "Scuola/Corsi")
            assertEquals(setOf("Scuola/Corsi"), FuoriDoppioni.leggi(casa, drive))
            assertTrue(FuoriDoppioni.dentro("Scuola/Corsi/Gruppo A/foto.jpg", Index.fuori))
            assertFalse(FuoriDoppioni.dentro("Scuola/Corsini/x.jpg", Index.fuori), "solo la cartella, non i nomi che cominciano uguale")
            // e torna dentro
            Index.fuoriAdesso(FuoriDoppioni.metti(casa, drive, listOf("Scuola/Corsi"), false))
            assertEquals(emptySet(), Index.fuori)
        } finally { casa.filesDir.deleteRecursively(); Index.fuoriAdesso(emptySet()) }
    }

    @Test fun similarColSuoBottoneEAncheDalPc() {
        val casa = CasaDati(Files.createTempDirectory("simili").toFile())
        val anteprime = Files.createTempDirectory("anteprime-pc").toFile()
        try {
            val drive = CloudFinto()
            val scan = assertNotNull(CloudList.scan(drive) { false })
            CloudList.publish(casa, drive, scan, emptyMap())
            CloudList.duplicates(casa, drive, scan) { false }
            // le anteprime come le chiama il PC: per voce (percorso+misura), non per percorso solo come il telefono
            fun chiave(e: CloudEntry) = File(anteprime, "${e.path.hashCode()}-${e.size}.jpg")
            anteprima(chiave(voci.first { it.path.endsWith("100500.jpg") }), 0)
            anteprima(chiave(voci.first { it.path.endsWith("100501.jpg") }), 3)
            val n = CloudList.similar(casa, drive, scan, anteprima = { _, e -> if (e == null) File(anteprime, "-") else chiave(e) }) { false }
            assertEquals(1, n, "la raffica trovata con le anteprime del PC")
            Index.load(casa, drive, force = true)
            assertTrue(Index.hasSimilar())
            assertEquals("Camera/2021/IMG_20210304_100501.jpg", Index.similar().single().files.first().first, "la più grande per prima")
            // Duplicates non conta più i simili: senza copie vere, niente bottone Duplicates
            Index.fuoriAdesso(setOf("Camera/2021/b", "Corsi"))
            assertFalse(Index.hasDups(leggi = true), "solo simili: Duplicates non si mostra (prima sì, con Similar in fondo)")
            assertTrue(Index.hasSimilar())
        } finally { casa.filesDir.deleteRecursively(); anteprime.deleteRecursively(); Index.fuoriAdesso(emptySet()) }
    }
}
