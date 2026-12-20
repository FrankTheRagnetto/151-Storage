package com.the151universe.storage

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * #cc13 (b1) UNA scrittura atomica per telefono e PC: [scriviAtomico] in Piattaforma.kt. Prima c'erano 8 copie, ognuna
 * col suo modo di fallire (Index non guardava la rinomina, Uploads cancellava il vecchio e taceva). Qui fa ROSSO: un
 * provvisorio «.tmp» fatto fuori da Piattaforma.kt, una rinomina ATOMIC_MOVE fuori da lì, una funzione di scrittura
 * atomica nuova. Le eccezioni stanno in [PERMESSI], ognuna col suo perché.
 */
class UnaScritturaTest {
    private class Permesso(val file: String, val pezzo: String, val perche: String)

    private val PERMESSI = listOf(
        Permesso("ThumbService.kt", "!it.name.endsWith(\".tmp\")", "legge: la pulizia delle anteprime salta i provvisori di [scriviAtomico]"),
        Permesso("Library.kt", "File(ctx.filesDir, \"\$CACHE.tmp\").delete()", "pulizia una tantum del provvisorio a nome fisso della v4"),
        Permesso("Nuvola.kt", "Files.move(qui.toPath(), File(m, a).toPath(), java.nio.file.StandardCopyOption.ATOMIC_MOVE)", "sposta una foto della copia, non scrive"),
        Permesso("Nuvola.kt", "Files.move(part.toPath(), dest.toPath(), java.nio.file.StandardCopyOption.ATOMIC_MOVE)", "uno scarico (.part) che prende il nome, non una scrittura"),
        Permesso("Collegamento.kt", "fun scriviAtomico(f: File, testo: String) = com.the151universe.storage.scriviAtomico(f, testo, nascosto = true)", "il nome corto del PC, passa dalla regola unica"),
    )

    private val PROVVISORIO = Regex("""\.tmp\b""")
    private val ATOMICA = Regex("""\bATOMIC_MOVE\b""")
    private val FUNZIONE = Regex("""\bfun\s+(writeAtomic|scriviAtomico|saveAtomic|atomic\w*)\s*\(""", RegexOption.IGNORE_CASE)

    private fun radice(): File {
        var d: File? = File(System.getProperty("user.dir")).absoluteFile
        while (d != null && !File(d, "settings.gradle.kts").isFile) d = d.parentFile
        return d ?: error("radice del progetto non trovata")
    }

    /** Senza i commenti (le stringhe restano: è lì che sta «.tmp»). */
    internal fun codice(riga: String): String {
        val t = riga.trimStart()
        if (t.startsWith("*") || t.startsWith("/*") || t.startsWith("//")) return ""
        var s = false; var i = 0
        while (i < riga.length) {
            val c = riga[i]
            if (s) { if (c == '\\') { i += 2; continue }; if (c == '"') s = false }
            else if (c == '"') s = true
            else if (c == '/' && i + 1 < riga.length && riga[i + 1] == '/') return riga.substring(0, i)
            i++
        }
        return riga
    }

    internal fun colpe(file: String, righe: List<String>): List<String> {
        if (file == "Piattaforma.kt") return emptyList()
        return righe.mapIndexedNotNull { n, r ->
            val c = codice(r)
            val sospetta = PROVVISORIO.containsMatchIn(c) || ATOMICA.containsMatchIn(c) || FUNZIONE.containsMatchIn(c)
            if (sospetta && PERMESSI.none { it.file == file && c.contains(it.pezzo) }) "$file:${n + 1}: ${r.trim().take(160)}" else null
        }
    }

    @Test fun unaSolaScritturaAtomica() {
        val r = radice()
        val sorgenti = listOf("app/src/main", "core/src", "desktop/src/main").map { File(r, it) }
            .flatMap { d -> d.walkTopDown().filter { it.isFile && it.name.endsWith(".kt") && !it.path.contains("/jvmTest/") }.toList() }
        assertTrue(sorgenti.size > 100, "sorgenti trovati: ${sorgenti.size}")
        val tutte = sorgenti.flatMap { colpe(it.name, it.readLines()) }
        if (tutte.isNotEmpty()) fail("scritture atomiche fuori da Piattaforma.kt (usa scriviAtomico):\n" + tutte.joinToString("\n"))
        // ogni permesso serve ancora: uno morto si toglie
        val testo = sorgenti.associate { it.name to it.readText() }
        val morti = PERMESSI.filter { p -> testo[p.file]?.contains(p.pezzo) != true }
        assertTrue(morti.isEmpty(), "permessi senza più la riga (toglili): " + morti.joinToString { it.file + " «" + it.pezzo + "»" })
    }

    /** La prova vede davvero una copia: i modi di prima, uno per uno. */
    @Test fun laProvaVedeLeCopie() {
        assertEquals(1, colpe("Index.kt", listOf("""val tmp = File(cache.parentFile, "${'$'}name.${'$'}{processoId()}.tmp"); tmp.writeText(text); tmp.renameTo(cache)""")).size)
        assertEquals(1, colpe("Nuvola.kt", listOf("""tmp.writeText(t); Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.ATOMIC_MOVE)""")).size)
        assertEquals(1, colpe("Links.kt", listOf("""    private fun writeAtomic(f: File, text: String) {""")).size)
        assertEquals(0, colpe("Links.kt", listOf("""    // un vecchio .tmp nel commento""")).size)
        assertEquals(0, colpe("Piattaforma.kt", listOf("""val tmp = File(d, "x.tmp")""")).size)
    }

    /** Il comportamento: il provvisorio sparisce sempre, il vecchio file resta se qualcosa va storto. */
    @Test fun falliscePulito() {
        val d = File(System.getProperty("casa.prove") ?: "build/casa-prove", "una-scrittura-" + System.nanoTime()).apply { mkdirs() }
        val f = File(d, "a.json")
        scriviAtomico(f, "uno"); assertEquals("uno", f.readText())
        scriviAtomico(f, "due", nascosto = true); assertEquals("due", f.readText())
        assertTrue(runCatching { scriviAtomico(f) { error("scrittura rotta") } }.isFailure)
        assertEquals("due", f.readText(), "il vecchio file non si tocca")
        val cartella = File(d, "piena").apply { mkdirs(); File(this, "x").writeText("x") }   // al posto del file una cartella piena
        assertTrue(runCatching { scriviAtomico(cartella, "tre") }.exceptionOrNull() is java.io.IOException)
        assertFalse(d.listFiles()!!.any { it.name.endsWith(".tmp") }, "niente provvisori: " + d.list()!!.toList())
    }
}
