package com.the151universe.storage

import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.util.Calendar
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.assertFalse

/**
 * il rilevamento dei simili su due assi ([impronte128], [CloudList.similar]) e il mucchio di Random
 * ([Index.mucchio], [Index.random] con `tieni`). Dati anonimi fatti qui: niente foto di nessuno.
 */
class SimiliRd07Test {
    private fun t(y: Int, m: Int, d: Int) = Calendar.getInstance().apply { clear(); set(y, m - 1, d, 12, 0) }.timeInMillis
    private fun f(path: String, size: Long, mtime: Long) = CloudEntry(path, path.substringAfterLast('/'), false, size, mtime, null, path)
    private fun d(path: String) = CloudEntry("$path/", path.substringAfterLast('/'), true, -1, 0, null, path)

    // gradiente diagonale; [patch] sposta un quadrato chiaro: una «raffica» vera (pochi bit diversi)
    private fun img(patch: Int, righe: Boolean = false): java.awt.image.BufferedImage {
        val b = java.awt.image.BufferedImage(128, 128, java.awt.image.BufferedImage.TYPE_INT_RGB)
        for (y in 0 until 128) for (x in 0 until 128) {
            val v = if (righe) (if ((y / 16) % 2 == 0) 230 else 20) else ((x + y) * 255 / 254)
            b.setRGB(x, y, (v shl 16) or (v shl 8) or v)
        }
        if (patch >= 0) { val g = b.createGraphics(); g.color = java.awt.Color.WHITE; g.fillRect(patch, 40, 24, 24); g.dispose() }
        return b
    }

    private val voci = listOf(
        d("Camera"), d("Camera/2024"), d("Camera/2023"),
        f("Camera/2024/raffica-a.jpg", 300, t(2024, 5, 31)), f("Camera/2024/raffica-b.jpg", 200, t(2024, 5, 31)),
        f("Camera/2024/diversa.jpg", 400, t(2024, 5, 31)),
        f("Camera/2024/copia-ritoccata.jpg", 500, t(2024, 6, 2)), f("Camera/2023/originale.jpg", 600, t(2023, 1, 10)),
        f("Camera/2024/senza-anteprima.jpg", 700, t(2024, 5, 31)),
    )

    private inner class CloudFinto : CloudDrive {
        override val label = "finto"; override val rootRef = "/"
        override fun list(dirRef: String, dirPath: String) = voci.filter { it.path.substringBeforeLast('/', "") == dirPath.trim('/') }
        override fun listAll(relRoot: String) = TreeListing(voci.filter { relRoot.isEmpty() || it.path.startsWith("$relRoot/") }, true)
        override fun md5(relPaths: List<String>) = relPaths.associate { it.trim('/') to "u-$it" }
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

    @Test fun similiSuDueAssiEMucchio() {
        val casa = CasaDati(Files.createTempDirectory("rd07").toFile())
        val thumbs = Files.createTempDirectory("rd07-thumbs").toFile()
        try {
            fun scrivi(nome: String, b: java.awt.image.BufferedImage) = File(thumbs, nome).also { javax.imageio.ImageIO.write(b, "jpg", it) }
            scrivi("raffica-a.jpg", img(52))          // la stessa scena…
            scrivi("raffica-b.jpg", img(60))          // …col soggetto appena spostato (stesso giorno)
            scrivi("diversa.jpg", img(-1, righe = true)) // tutta un'altra cosa, stesso giorno
            scrivi("originale.jpg", img(52))          // identica alla raffica-a…
            scrivi("copia-ritoccata.jpg", img(52))    // …e la sua copia in un ALTRO giorno
            // senza-anteprima.jpg: nessun file → si salta senza errori

            val drive = CloudFinto()
            val scan = CloudList.scan(drive) { false }!!
            CloudList.publish(casa, drive, scan, emptyMap())
            CloudList.duplicates(casa, drive, scan) { false }
            val n = CloudList.similar(casa, drive, scan, anteprima = { p, _ -> File(thumbs, p.substringAfterLast('/')) }) { false }
            Index.load(casa, drive, force = true)

            // le due impronte: la raffica è vicina, la diversa è lontana, su ENTRAMBE le soglie
            val ha = impronte128(File(thumbs, "raffica-a.jpg"))!!; val hb = impronte128(File(thumbs, "raffica-b.jpg"))!!
            val hd = impronte128(File(thumbs, "diversa.jpg"))!!
            fun dist(x: LongArray, y: LongArray) = java.lang.Long.bitCount(x[0] xor y[0]) + java.lang.Long.bitCount(x[1] xor y[1])
            assertTrue(dist(ha, hb) <= CloudList.SOGLIA_GIORNO, "raffica: d=${dist(ha, hb)}")
            assertTrue(dist(ha, hd) > CloudList.SOGLIA_GIORNO, "scene diverse: d=${dist(ha, hd)}")

            assertTrue(n >= 1, "almeno un gruppo di simili")
            val gruppi = Index.similar().map { g -> g.files.map { it.first }.toSet() }
            // raffica unita; la copia ritoccata trova l'originale ANCHE in un altro giorno; la diversa sta fuori
            val tutto = gruppi.firstOrNull { "Camera/2024/raffica-a.jpg" in it }
            assertTrue(tutto != null && "Camera/2024/raffica-b.jpg" in tutto, "la raffica sta insieme: $gruppi")
            assertTrue(gruppi.any { "Camera/2023/originale.jpg" in it && "Camera/2024/copia-ritoccata.jpg" in it }, "giorni diversi, quasi identiche: $gruppi")
            assertFalse(gruppi.any { "Camera/2024/diversa.jpg" in it }, "una scena diversa non è «simile»: $gruppi")

            // #cl12 il giorno del gruppo = il più rappresentato fra i membri (due del 31/05/2024, una del 2023, una del 02/06):
            // prima il più vecchio, «2023-01-10», sopra foto quasi tutte del 31 maggio
            val gr = Index.similar().first { g -> g.files.any { it.first == "Camera/2024/raffica-a.jpg" } }
            assertTrue(gr.files.any { it.first == "Camera/2023/originale.jpg" }, "il gruppo è a cavallo di più giorni: ${gr.files}")
            assertEquals("2024-05-31", gr.day, "giorno del gruppo: ${gr.files}")
            assertEquals("Similar · ${gr.files.size} photos", gr.titolo)

            // vicini: il gruppo intero, da qualunque membro
            assertTrue("Camera/2024/raffica-b.jpg" in Index.vicini("Camera/2024/raffica-a.jpg"))

            // #rd07 il mucchio: le pescate PIÙ tutte le loro simili, una dopo l'altra; con `tieni` le giudicate non si pescano
            val mucchio = Index.mucchio(10)
            assertTrue(mucchio.containsAll(listOf("Camera/2024/raffica-a.jpg", "Camera/2024/raffica-b.jpg")), "il gruppo entra intero: $mucchio")
            val gm = mucchio.filter { it.startsWith("Camera/2024/raffica") || it == "Camera/2023/originale.jpg" || it == "Camera/2024/copia-ritoccata.jpg" }
            val posti = gm.map { mucchio.indexOf(it) }.sorted()
            assertEquals((posti.first()..posti.first() + posti.size - 1).toList(), posti, "il gruppo sta una dopo l'altra: $mucchio")
            val fuori = Index.random(16, tieni = { it.path != "Camera/2024/diversa.jpg" })
            assertFalse(fuori.any { it.path == "Camera/2024/diversa.jpg" }, "tieni esclude dalla pesca")
            // una eliminata esce dal mucchio risolto con vivo
            CloudState.deleted(casa, listOf("Camera/2024/raffica-b.jpg"))
            assertEquals(null, Index.vivo("Camera/2024/raffica-b.jpg"))
            assertEquals("Camera/2024/raffica-a.jpg", Index.vivo("Camera/2024/raffica-a.jpg"))
        } finally { casa.filesDir.deleteRecursively(); thumbs.deleteRecursively() }
    }

    /** un giro uguale non rifà la ricerca; una foto cambiata sì. */
    @Test fun similiUnaVoltaSolaSeNienteCambia() {
        val casa = CasaDati(Files.createTempDirectory("ts08").toFile())
        val thumbs = Files.createTempDirectory("ts08-thumbs").toFile()
        try {
            fun scrivi(nome: String, b: java.awt.image.BufferedImage) = File(thumbs, nome).also { javax.imageio.ImageIO.write(b, "jpg", it) }
            scrivi("raffica-a.jpg", img(52)); scrivi("raffica-b.jpg", img(60)); scrivi("diversa.jpg", img(-1, righe = true))
            val drive = CloudFinto()
            val ante: (String, CloudEntry?) -> File = { p, _ -> File(thumbs, p.substringAfterLast('/')) }
            fun giro(): Pair<Int, Boolean> {
                val scan = CloudList.scan(drive) { false }!!
                CloudList.publish(casa, drive, scan, emptyMap())
                CloudList.duplicates(casa, drive, scan) { false }
                var rifatta = false
                val n = CloudList.similar(casa, drive, scan, anteprima = ante, rifai = { rifatta = true }) { false }
                return n to rifatta
            }
            val (n1, r1) = giro()
            assertTrue(r1 && n1 >= 1, "la prima volta si cerca: n=$n1")
            val sim = File(CloudList.dir(casa), "similar.json"); val prima = sim.readText()
            val (n2, r2) = giro()
            assertFalse(r2, "niente di cambiato: niente ricerca né avviso")
            assertEquals(n1, n2, "stessi gruppi tenuti")
            assertEquals(prima, sim.readText(), "il risultato resta quello di prima")
            // un'anteprima nuova (la foto che mancava arriva) = si cerca di nuovo
            scrivi("originale.jpg", img(52)); scrivi("copia-ritoccata.jpg", img(52))
            val (_, r3) = giro()
            assertTrue(r3, "una foto nuova da confrontare: si cerca di nuovo")
        } finally { casa.filesDir.deleteRecursively(); thumbs.deleteRecursively() }
    }
}
