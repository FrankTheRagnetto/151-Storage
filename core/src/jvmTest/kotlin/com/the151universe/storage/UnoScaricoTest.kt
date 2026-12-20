package com.the151universe.storage

import com.the151universe.storage.sort.CloudFinto
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * #cc13 (b2) UNO scarico dal cloud: [Scarica.file]. Prima tre copie (Scarica, `Cloud.fetch` del visore, la copia «Sul
 * telefono» di Offline) e una rinomina fallita faceva cose diverse in ognuna. Struttura: un `.part` fatto fuori da
 * Scarica.kt fa ROSSO (eccezioni in [PERMESSI]). Comportamento: le tre varianti di chi chiama, su un cloud finto.
 */
class UnoScaricoTest {
    private class Permesso(val file: String, val pezzo: String, val perche: String)

    private val PERMESSI = listOf(
        Permesso("FileOps.kt", "val part = File(dest.parentFile, dest.name + \".part\")", "copia un file del TELEFONO (Copy/Move), non scarica"),
        Permesso("Dentro.kt", "val part = File(dir, out.name + \".part\")", "un allegato o una voce d'archivio già sul PC, messi in cache"),
        Permesso("Collegate.kt", "File(tmp.parentFile, tmp.name + \".part\").delete()", "pulisce il .part di Scarica se il lavoro si ferma"),
    )
    private val PART = Regex("""\+\s*"\.part"\s*\)""")

    private fun radice(): File {
        var d: File? = File(System.getProperty("user.dir")).absoluteFile
        while (d != null && !File(d, "settings.gradle.kts").isFile) d = d.parentFile
        return d ?: error("radice del progetto non trovata")
    }

    internal fun colpe(file: String, righe: List<String>): List<String> {
        if (file == "Scarica.kt") return emptyList()
        return righe.mapIndexedNotNull { n, r ->
            val t = r.trimStart(); if (t.startsWith("*") || t.startsWith("//") || t.startsWith("/*")) return@mapIndexedNotNull null
            if (PART.containsMatchIn(r) && PERMESSI.none { it.file == file && r.contains(it.pezzo) }) "$file:${n + 1}: ${t.take(160)}" else null
        }
    }

    @Test fun unoScaricoSolo() {
        val r = radice()
        val sorgenti = listOf("app/src/main", "core/src", "desktop/src/main").map { File(r, it) }
            .flatMap { d -> d.walkTopDown().filter { it.isFile && it.name.endsWith(".kt") && !it.path.contains("/jvmTest/") }.toList() }
        val tutte = sorgenti.flatMap { colpe(it.name, it.readLines()) }
        if (tutte.isNotEmpty()) fail("scarichi fatti a mano fuori da Scarica.kt (usa Scarica.file):\n" + tutte.joinToString("\n"))
        val testo = sorgenti.associate { it.name to it.readText() }
        val morti = PERMESSI.filter { p -> testo[p.file]?.contains(p.pezzo) != true }
        assertTrue(morti.isEmpty(), "permessi senza più la riga: " + morti.joinToString { it.file })
        // le copie di prima, una per una
        assertEquals(1, colpe("Cloud.kt", listOf("""        val part = File(f.parentFile, f.name + ".part")""")).size)
        assertEquals(1, colpe("Offline.kt", listOf("""        val part = File(f.parentFile, f.name + ".part")""")).size)
    }

    private val T = 1_700_000_000_000L
    private fun banco(): Pair<File, CloudFinto> {
        val b = File(System.getProperty("casa.prove") ?: "build/casa-prove", "scarico-" + System.nanoTime())
        val su = File(b, "su").apply { mkdirs() }
        File(su, "a.jpg").apply { writeText("aaaa"); setLastModified(T) }
        return File(b, "giu") to CloudFinto(su)
    }

    @Test fun leTreVariantiDiChiChiama() {
        val (giu, d) = banco()
        val conData = d.info("/a.jpg")!!
        val senzaData = conData.copy(mtime = 0)
        // PC e liste: senza data nella voce la si chiede al cloud
        val pct = ArrayList<Int>()
        assertNull(Scarica.inFile(d, senzaData, File(giu, "1.jpg")) { pct += it })
        assertEquals(T, File(giu, "1.jpg").lastModified()); assertEquals(100, pct.last())
        // visore: mai chiesta (resta l'orologio di adesso)
        Scarica.file(d, senzaData, File(giu, "2.jpg"), chiediData = false)
        assertTrue(File(giu, "2.jpg").lastModified() > T + 86_400_000L)
        // «Sul telefono»: data dopo la rinomina, e sopra un file che c'era
        File(giu, "3.jpg").writeText("vecchio")
        Scarica.file(d, conData, File(giu, "3.jpg"), chiediData = false, dataDopo = true, riprova = true)
        assertEquals("aaaa", File(giu, "3.jpg").readText()); assertEquals(T, File(giu, "3.jpg").lastModified())
        assertFalse(giu.list()!!.any { it.endsWith(".part") })
    }

    @Test fun aMetaNonPrendeIlNome() {
        val (giu, d) = banco(); d.tronca += "a.jpg"
        val e = d.info("/a.jpg")!!
        assertEquals("arrived incomplete", Scarica.inFile(d, e, File(giu, "a.jpg")))
        assertTrue(runCatching { Scarica.file(d, e, File(giu, "b.jpg")) }.exceptionOrNull() is Scarica.Guaio)
        // rinomina impossibile (al posto del file una cartella piena): «can't be written», anche riprovando
        File(giu, "c.jpg").apply { mkdirs(); File(this, "x").writeText("x") }; d.tronca.clear()
        assertEquals("can't be written", Scarica.inFile(d, e, File(giu, "c.jpg")))
        assertTrue(runCatching { Scarica.file(d, e, File(giu, "c.jpg"), riprova = true) }.exceptionOrNull() is Scarica.Guaio)
        assertFalse(File(giu, "a.jpg").exists()); assertFalse(File(giu, "b.jpg").exists())
        assertFalse(giu.list()!!.any { it.endsWith(".part") }, "un .part non resta mai: " + giu.list()!!.toList())
    }
}
