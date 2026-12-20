package com.the151universe.storage

import java.io.ByteArrayInputStream
import java.io.InputStream
import java.nio.file.Files
import java.util.Calendar
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * dopo #crn8 Duplicates mostrava ancora copertine di audiolibri con un nome loro e pagine di fumetti;
 * e lo stesso audiolibro in due cartelle non c'era (solo foto e video). Cloud finto in memoria, nomi inventati qui.
 */
class M9acTest {
    private fun t() = Calendar.getInstance().apply { clear(); set(2021, 2, 4, 12, 0) }.timeInMillis
    private val impronta = HashMap<String, String>()
    private val voci = ArrayList<CloudEntry>()
    private fun d(path: String) { voci += CloudEntry("$path/", path.substringAfterLast('/'), true, -1, 0, null, path) }
    private fun f(path: String, size: Long, contenuto: String = "u-$path") {
        voci += CloudEntry(path, path.substringAfterLast('/'), false, size, t(), null, path); impronta[path] = contenuto
    }

    init {
        val mb = 1024L * 1024
        // due audiolibri: stessa copertina (nome suo, non «cover») e lo STESSO audio in due cartelle
        d("Libri"); d("Libri/Viaggio"); d("Libri/Viaggio - Parte due")
        f("Libri/Viaggio/Viaggio.jpg", 300_000, "cop"); f("Libri/Viaggio/Viaggio.m4b", 50 * mb, "audio")
        f("Libri/Viaggio - Parte due/Viaggio.jpg", 300_000, "cop"); f("Libri/Viaggio/Viaggio (1).jpg", 300_000, "cop"); f("Libri/Viaggio - Parte due/Viaggio.m4b", 50 * mb, "audio")
        // due fumetti con una pagina uguale (i crediti): pagine, non doppioni
        d("Fumetti"); for (s in listOf("Uno", "Due")) { d("Fumetti/$s"); d("Fumetti/$s/Cap 1")
            for (i in 1..6) f("Fumetti/$s/Cap 1/00$i.jpg", 20_000L + i + (if (s == "Due") 100 else 0)) }
        voci.removeAll { it.path == "Fumetti/Due/Cap 1/006.jpg" }; f("Fumetti/Due/Cap 1/006.jpg", 20_006, "crediti")
        // la copertina della serie è la prima pagina del primo capitolo (come Chainsaw Man sul telefono)
        f("Fumetti/Uno/cover.jpg", 20_001, "u-Fumetti/Uno/Cap 1/001.jpg")
        impronta["Fumetti/Uno/Cap 1/006.jpg"] = "crediti"
        // un capitolo copiato TUTTO in un'altra cartella: quello sì, da togliere
        d("Fumetti/Tre"); d("Fumetti/Tre/Cap 1"); d("Fumetti/Tre copia"); d("Fumetti/Tre copia/Cap 1")
        for (i in 1..5) { f("Fumetti/Tre/Cap 1/00$i.jpg", 30_000L + i, "tre$i"); f("Fumetti/Tre copia/Cap 1/00$i.jpg", 30_000L + i, "tre$i") }
        // la locandina di un film, e una sua copia fra le foto
        d("Film"); d("Film/Lupo"); f("Film/Lupo/Lupo.mp4", 900 * mb); f("Film/Lupo/Lupo.jpg", 200_000, "locandina")
        d("Foto"); d("Foto/a"); f("Foto/a/locandina.jpg", 200_000, "locandina")
        // una cartella di foto con un vocale: le foto restano foto (troppe per essere copertine)
        d("Foto/gita"); for (i in 1..6) f("Foto/gita/IMG_$i.jpg", 40_000L + i); f("Foto/gita/vocale.m4a", 2 * mb)
        impronta["Foto/gita/IMG_1.jpg"] = "mare"; f("Foto/a/IMG_1.jpg", 40_001, "mare")
        // un modello di documenti (PDF + logo) e il logo nella cartella del marchio: due copie come le altre, nessuna «copertina»
        d("Lavoro"); d("Lavoro/Modello"); d("Lavoro/Marchio"); f("Lavoro/Modello/Volantino.pdf", 2 * mb); f("Lavoro/Modello/logo.png", 250_000, "logo")
        f("Lavoro/Marchio/logo.png", 250_000, "logo")
        // file piccoli uguali che non sono foto: niente da liberare
        f("Foto/a/nota.txt", 500, "nota"); f("Foto/gita/nota.txt", 500, "nota")
    }

    private inner class CloudFinto : CloudDrive {
        val piccoli = HashMap<String, ByteArray>()
        override val label = "finto"; override val rootRef = "/"
        override fun list(dirRef: String, dirPath: String) = voci.filter { it.path.substringBeforeLast('/', "") == dirPath.trim('/') }
        override fun listAll(relRoot: String) = TreeListing(voci.filter { relRoot.isEmpty() || it.path.startsWith("$relRoot/") }, true)
        override fun md5(relPaths: List<String>): Map<String, String> = relPaths.associate { p -> p.trim('/') to impronta.getValue(p.trim('/')) }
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

    @Test fun copertinePagineEAudiolibri() {
        val casa = CasaDati(Files.createTempDirectory("m9ac").toFile())
        try {
            val drive = CloudFinto()
            val scan = assertNotNull(CloudList.scan(drive) { false })
            CloudList.publish(casa, drive, scan, emptyMap())
            CloudList.duplicates(casa, drive, scan) { false }
            Index.load(casa, drive, force = true)
            val gruppi = Index.duplicates().associate { it.files.sorted() to it.app.sorted() }
            val tre = (1..5).map { listOf("Fumetti/Tre copia/Cap 1/00$it.jpg", "Fumetti/Tre/Cap 1/00$it.jpg") to emptyList<String>() }
            assertEquals(mapOf<List<String>, List<String>>(
                // M1: lo stesso audiolibro in due cartelle c'è (prima solo foto e video); le sue copertine no
                listOf("Libri/Viaggio - Parte due/Viaggio.m4b", "Libri/Viaggio/Viaggio.m4b") to emptyList(),
                // M6 M3 una sola copia da togliere accanto a quella usata da un lettore
                // («Viaggio (1).jpg», la copia della locandina fra le foto) = un gruppo da una foto: non c'è
                // M7: un PDF non fa di un'immagine una copertina
                listOf("Lavoro/Marchio/logo.png", "Lavoro/Modello/logo.png") to emptyList(),
                // M4: foto in una cartella con un vocale: foto come le altre
                listOf("Foto/a/IMG_1.jpg", "Foto/gita/IMG_1.jpg") to emptyList(),
            ) + tre, gruppi, "M2: pagina dei crediti in due fumetti fuori; capitolo copiato tutto dentro; .txt piccoli fuori")
            assertEquals(50L * 1024 * 1024, Index.duplicates().first { it.files.any { f -> f.endsWith(".m4b") } }.wasted, "si libera un audiolibro")
            // ogni gruppo mostra almeno due copie, e il titolo conta quelle che si vedono
            assertTrue(Index.duplicates().all { it.files.size >= 2 && it.copie == it.files.size }, "nessun gruppo da una foto")
            assertEquals(CloudList.FORMATO_DOPPIONI, CloudList.meta(casa, drive)!!.optInt("dupFormat"), "la lista dice la sua forma")
            assertFalse(CloudList.doppioniVecchi(casa, drive))
        } finally { casa.filesDir.deleteRecursively(); Index.fuoriAdesso(emptySet()) }
    }

    /**
     * #9n69 — telefono 0.10.97: la lista fatta PRIMA di #m9ac (senza «parts») sa solo i nomi di copertina; la pagina 001.jpg
     * uguale a cover.jpg compariva da sola, «the copy an app uses stays». Ora: non compare, e la lista si sa vecchia
     * (il telefono la rifà al primo giro, [Freni.sweepDue]).
     */
    @Test fun listaDiPrimaNienteGruppiDaUnaFoto() {
        val casa = CasaDati(Files.createTempDirectory("9n69").toFile())
        try {
            val drive = CloudFinto()
            val scan = assertNotNull(CloudList.scan(drive) { false })
            CloudList.publish(casa, drive, scan, emptyMap())
            CloudList.duplicates(casa, drive, scan) { false }
            val dir = CloudList.dir(casa)
            java.io.File(dir, "duplicates.json").writeText("""{"version":1,"builtAt":"2026-12-09T10:00:00","groups":[
                {"size":20001,"files":[{"path":"Fumetti/Uno/Cap 1/001.jpg"},{"path":"Fumetti/Uno/cover.jpg"}]},
                {"size":20001,"files":[{"path":"Foto/a/IMG_1.jpg"},{"path":"Foto/gita/IMG_1.jpg"}]}]}""")
            val meta = java.io.File(dir, "meta.json"); meta.writeText(org.json.JSONObject(meta.readText()).apply { remove("dupFormat") }.toString())
            Index.load(casa, drive, force = true)
            assertEquals(listOf(listOf("Foto/a/IMG_1.jpg", "Foto/gita/IMG_1.jpg")), Index.duplicates().map { it.files.sorted() }, "la pagina da sola non c'è")
            assertTrue(CloudList.doppioniVecchi(casa, drive), "lista di forma vecchia")
        } finally { casa.filesDir.deleteRecursively(); Index.fuoriAdesso(emptySet()) }
    }
}
