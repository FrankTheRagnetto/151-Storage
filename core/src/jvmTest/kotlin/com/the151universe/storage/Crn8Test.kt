package com.the151universe.storage

import java.io.ByteArrayInputStream
import java.io.InputStream
import java.nio.file.Files
import java.util.Calendar
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull

/**
 * Duplicates mostrava le copertine delle cartelle (lette dai lettori in ogni cartella) come doppioni.
 * scelte TUTTE le copie di un gruppo, vanno via tutte (prima una restava in silenzio, «that
 * shouldn't be how it works»). Cloud finto in memoria, nomi inventati qui.
 */
class Crn8Test {
    private fun t() = Calendar.getInstance().apply { clear(); set(2021, 2, 4, 12, 0) }.timeInMillis
    private fun f(path: String, size: Long) = CloudEntry(path, path.substringAfterLast('/'), false, size, t(), null, path)
    private fun d(path: String) = CloudEntry("$path/", path.substringAfterLast('/'), true, -1, 0, null, path)

    private val voci = listOf(
        d("Libri"), d("Libri/Serie"), d("Libri/Serie/Cap 1"), d("Libri/Serie/Cap 9"),
        f("Libri/Serie/cover.jpg", 300), f("Libri/Serie/Cap 1/cover.jpg", 300), f("Libri/Serie/Cap 9/Cover.JPG", 300),
        f("Libri/Serie/Cap 1/001.jpg", 400), f("Libri/Serie/folder.png", 400),
        d("Foto"), d("Foto/a"), d("Foto/b"), f("Foto/a/mare.jpg", 100), f("Foto/b/mare.jpg", 100), f("Foto/b/mare copia.jpg", 100),
    )

    private inner class CloudFinto : CloudDrive {
        val piccoli = HashMap<String, ByteArray>()
        override val label = "finto"; override val rootRef = "/"
        override fun list(dirRef: String, dirPath: String) = voci.filter { it.path.substringBeforeLast('/', "") == dirPath.trim('/') }
        override fun listAll(relRoot: String) = TreeListing(voci.filter { relRoot.isEmpty() || it.path.startsWith("$relRoot/") }, true)
        override fun md5(relPaths: List<String>): Map<String, String> = relPaths.associate { p ->
            val n = p.trim('/')
            n to when { n.startsWith("Foto/") -> "mare"; n.endsWith("001.jpg") || n.endsWith("folder.png") -> "pagina"; n.startsWith("Libri/") -> "copertina"; else -> "u-$n" }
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

    private fun sorgente(rel: String): String {
        var d: java.io.File? = java.io.File(System.getProperty("user.dir")).absoluteFile
        while (d != null && !java.io.File(d, "settings.gradle.kts").isFile) d = d.parentFile
        return java.io.File(assertNotNull(d, "radice del progetto"), rel).readText()
    }

    @Test fun copertineFuoriETutteLeCopieScelteVanno() {
        val casa = CasaDati(Files.createTempDirectory("crn8").toFile())
        try {
            val drive = CloudFinto()
            val scan = assertNotNull(CloudList.scan(drive) { false })
            CloudList.publish(casa, drive, scan, emptyMap())
            CloudList.duplicates(casa, drive, scan) { false }
            Index.load(casa, drive, force = true)
            // C1: le copertine delle cartelle non sono doppioni; la pagina uguale a una copertina resta sola → niente gruppo
            assertEquals(listOf(listOf("Foto/a/mare.jpg", "Foto/b/mare copia.jpg", "Foto/b/mare.jpg")),
                Index.duplicates().map { it.files.sorted() }, "solo il mare: copertine e pagina-copertina fuori")
            // C2 tutte e tre le copie si possono scegliere, e il gesto
            // che butta (PC cestinaOra, telefono deleteSelected) non tiene indietro niente di ciò che è scelto in Duplicates
            assertEquals(3, Index.duplicates().single().copie, "tre copie da scegliere, nessuna usata da un lettore")
            for ((file, funzione) in listOf("desktop/src/main/kotlin/com/the151universe/storage/pc/cloud/CloudPane.kt" to "fun cestinaOra(",
                "app/src/main/java/com/the151universe/storage/cloud/CloudCestino.kt" to "internal fun CloudPane.deleteSelected(")) {
                val corpo = sorgente(file).substringAfter(funzione).substringBefore("\n    }\n")
                    .lines().filterNot { it.trimStart().startsWith("//") }.joinToString("\n")
                for (spia in listOf("DUPS", "v:dups", "Index.", "only copy", "kept"))
                    assertFalse(spia in corpo, "$file: in $funzione «$spia» — scelte tutte le copie, vanno via tutte")
            }
        } finally { casa.filesDir.deleteRecursively(); Index.fuoriAdesso(emptySet()) }
    }
}
