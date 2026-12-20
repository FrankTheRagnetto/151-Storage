package com.the151universe.storage

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * #cc13 (b7) le chiavi di date, ✓, stelle e Preferiti si fanno SOLO in [Chiavi]. Il formato scritto qui sotto è quello
 * dei file dell'utente e del cloud: cambiarlo = date e stelle perse. Un prefisso scritto a mano fuori da Chiavi.kt fa ROSSO
 * (eccezioni in [PERMESSI]: URI e posti della riga di comando del PC, che non sono chiavi).
 */
class ChiaviTest {
    @Test fun ilFormatoNonCambia() {
        assertEquals("cloud:Camera/2021/a.jpg", Chiavi.cloud("/Camera/2021/a.jpg"))
        assertEquals("cloud:Camera/2021/", Chiavi.cloud("Camera/2021/", cartella = true))
        assertEquals("cloud:", Chiavi.cloud("/"))
        assertEquals("file:/home/x/a.jpg", Chiavi.file("/home/x/a.jpg"))
        assertEquals("pc:/home/x/", Chiavi.pc("/home/x", cartella = true))
        assertEquals("pc:/home/x/a.jpg", Chiavi.pc("/home/x/a.jpg"))
        assertEquals("phone:/storage/emulated/0/DCIM", Chiavi.telefono("/storage/emulated/0/DCIM"))
        assertEquals(listOf("cloud:", "file:", "pc:", "phone:"), listOf(Chiavi.CLOUD, Chiavi.FILE, Chiavi.PC, Chiavi.TELEFONO))
    }

    private class Permesso(val file: String, val pezzo: String, val perche: String)
    private val PERMESSI = listOf(
        Permesso("Main.kt", "listOf(\"pc:\", \"media:\", \"docs:\", \"cloud:\")", "i posti della riga di comando del PC, non chiavi"),
        Permesso("Main.kt", "cartella.startsWith(\"pc:\")", "posto della riga di comando"),
        Permesso("Main.kt", "cartella.removePrefix(\"cloud:\")", "posto della riga di comando"),
        Permesso("Main.kt", "cartella.removePrefix(\"pc:\")", "posto della riga di comando"),
        Permesso("Dentro.kt", "u.startsWith(\"file:\", true)", "un URI file:// da un'altra app"),
        Permesso("Dialoghi.kt", "replace(\"file:/\", \"file:///\")", "URI per gli appunti del sistema"),
        Permesso("PassataDate.kt", "println(\"file: ", "una scritta della riga di comando"),
    )
    private val CHIAVE = Regex(""""(cloud|file|pc|phone):(?!//)""")

    @Test fun nessunaChiaveAMano() {
        var d: File? = File(System.getProperty("user.dir")).absoluteFile
        while (d != null && !File(d, "settings.gradle.kts").isFile) d = d.parentFile
        val r = d ?: error("radice")
        val sorgenti = listOf("app/src/main", "core/src", "desktop/src/main").map { File(r, it) }
            .flatMap { x -> x.walkTopDown().filter { it.isFile && it.name.endsWith(".kt") && !it.path.contains("/jvmTest/") && it.name != "Chiavi.kt" }.toList() }
        val colpe = sorgenti.flatMap { f -> f.readLines().mapIndexedNotNull { n, l ->
            val t = l.trimStart()
            if (t.startsWith("*") || t.startsWith("//") || !CHIAVE.containsMatchIn(l)) null
            else if (PERMESSI.any { it.file == f.name && l.contains(it.pezzo) }) null else "${f.name}:${n + 1}: ${t.take(160)}"
        } }
        assertTrue(colpe.isEmpty(), "chiavi scritte a mano (usa Chiavi):\n" + colpe.joinToString("\n"))
        val testo = sorgenti.groupBy { it.name }.mapValues { (_, l) -> l.joinToString("\n") { it.readText() } }
        val morti = PERMESSI.filter { p -> testo[p.file]?.contains(p.pezzo) != true }
        assertTrue(morti.isEmpty(), "permessi senza più la riga: " + morti.joinToString { it.file + " " + it.pezzo })
    }
}
