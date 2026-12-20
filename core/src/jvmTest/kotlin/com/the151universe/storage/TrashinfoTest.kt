package com.the151universe.storage

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * #cc13 (b9) UN lettore dei biglietti `.trashinfo` ([Trashinfo]). Comportamento su biglietti fatti al momento; struttura:
 * `Path=` o «.trashinfo» scritti fuori da Trashinfo.kt fanno ROSSO (era tre volte: PC Cestino, PC Disco, gio trash).
 */
class TrashinfoTest {
    private fun cestino(): File = File(System.getProperty("casa.prove") ?: "build/casa-prove", "cestino-" + System.nanoTime()).apply { File(this, "info").mkdirs(); File(this, "files").mkdirs() }

    @Test fun leggeComeLoStandard() {
        val d = cestino()
        File(d, "info/a b.jpg.trashinfo").writeText("[Trash Info]\nPath=/home/x/a%20b+c.jpg\nDeletionDate=2026-12-01T10:20:30\n")
        File(d, "info/rel.trashinfo").writeText("[Trash Info]\r\nPath=foto/rel.jpg \r\nDeletionDate=2026-12-02T01:02:03\r\n")
        File(d, "info/rotto.trashinfo").writeText("[Trash Info]\nPath=/x/%zz\n")
        File(d, "info/senza.trashinfo").writeText("[Trash Info]\nDeletionDate=2026-12-02T01:02:03\n")
        val v = Trashinfo.biglietti(d).associateBy { it.name }.mapValues { Trashinfo.leggi(it.value) }
        assertEquals("/home/x/a b+c.jpg", v["a b.jpg.trashinfo"]!!.path, "%20 è spazio, + resta +")
        assertEquals("a b.jpg", v["a b.jpg.trashinfo"]!!.nome); assertEquals("2026-12-01T10:20:30", v["a b.jpg.trashinfo"]!!.quando)
        assertEquals("foto/rel.jpg", v["rel.trashinfo"]!!.path, "relativo e tagliato (righe CRLF)"); assertEquals("2026-12-02T01:02:03", v["rel.trashinfo"]!!.quando)
        assertEquals("/x/%zz", v["rotto.trashinfo"]!!.path, "codifica rotta: com'è, non ferma gli altri")
        assertNull(v["senza.trashinfo"])
        assertEquals(File(d, "files/a b.jpg"), Trashinfo.dentro(d, v["a b.jpg.trashinfo"]!!))
        assertTrue(Trashinfo.via(d, "a b.jpg")); assertEquals(3, Trashinfo.biglietti(d).size)
    }

    @Test fun unLettoreSolo() {
        var x: File? = File(System.getProperty("user.dir")).absoluteFile
        while (x != null && !File(x, "settings.gradle.kts").isFile) x = x.parentFile
        val r = x ?: error("radice")
        val copia = Regex(""""Path="|\.trashinfo"|"DeletionDate="""")
        val fuori = listOf("app/src/main", "core/src", "desktop/src/main").map { File(r, it) }
            .flatMap { d -> d.walkTopDown().filter { it.isFile && it.name.endsWith(".kt") && it.name != "Trashinfo.kt" && !it.path.contains("/jvmTest/") }.toList() }
            .flatMap { f -> f.readLines().filter { l -> !l.trimStart().startsWith("*") && !l.trimStart().startsWith("//") && copia.containsMatchIn(l) }.map { f.name + ": " + it.trim() } }
        assertTrue(fuori.isEmpty(), "biglietti del cestino letti fuori da Trashinfo:\n" + fuori.joinToString("\n"))
    }
}
