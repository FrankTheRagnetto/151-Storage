package com.the151universe.storage

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * #cs13 (telefono 0.11.2: «the cloud loads slower than before on phone», Camera fermo su «Reading the cloud…»).
 * Misura telefono di prova: Camera aperto subito dopo il Cloud aspettava ~1,5 s in coda dietro i lavori di fondo dell'apertura
 * (da 0.11.0 una domanda al cloud per ogni preferito), che occupavano i due fili della cartella. Guardia: nessun lavoro
 * di fondo nei fili di `io`, che servono solo ciò che l'utente aspetta.
 */
class CodaCloudTest {
    /** Lo schermo del Cloud intero: CloudPane.kt e i suoi pezzi, CloudPane.kt per primo. */
    private val src = listOf("CloudPane.kt", "CloudCollega.kt", "CloudStriscia.kt", "CloudCestino.kt", "CloudVirtuali.kt", "CloudApri.kt", "CloudSelezione.kt", "CloudRighe.kt").joinToString("\n") { File("src/main/java/com/the151universe/storage/cloud/$it").readText() }

    /** I blocchi messi in coda su [esecutore]: dal `lavora {` alla sua graffa chiusa. */
    private fun blocchi(esecutore: String): List<String> {
        val out = ArrayList<String>()
        var i = src.indexOf("$esecutore.lavora {")
        while (i >= 0) {
            var d = 0; var j = src.indexOf('{', i)
            val start = j
            while (j < src.length) { if (src[j] == '{') d++ else if (src[j] == '}') { d--; if (d == 0) break }; j++ }
            out += src.substring(start, j + 1)
            i = src.indexOf("$esecutore.lavora {", j)
        }
        return out
    }

    private val FONDO = listOf("allinea(", "allineaDentroSeServe(", "verificaNuove(", "Index.load(", "CloudState.dalCestino(")

    @Test fun ilFondoNonOccupaIFiliDellaCartella() {
        val io = blocchi("io")
        assertTrue("nessun blocco su io trovato: la prova non legge più CloudPane", io.isNotEmpty())
        val sbagliati = io.flatMap { b -> FONDO.filter { it in b }.map { f -> f + " in " + b.take(90).replace('\n', ' ') } }
        assertTrue("lavoro di fondo nei fili della cartella (io): $sbagliati", sbagliati.isEmpty())
    }

    @Test fun ilFondoHaIFiliSuoi() {
        val fondo = blocchi("sfondo").joinToString("\n")
        for (f in listOf("allinea(", "allineaDentroSeServe(", "verificaNuove(", "Index.load(")) assertTrue("$f non sta su sfondo", f in fondo)
        assertTrue("sfondo non si chiude con il posto", "sfondo.shutdownNow()" in src)
    }

    /**
     * #cs13 giro 2 (telefono 0.11.3, registrazione: 1900's su «Reading the cloud…» ~1,6 s, poi 19 foto che
     * diventano 16). Misura telefono di prova: una cartella mai aperta leggeva prima la lista di tutto il cloud (24 MB, 2,3 s) e solo
     * dopo chiedeva alla rete (0,3-0,5 s); la lista vecchia mostrava 3 foto non più lì. Guardia: prima della rete la
     * lista solo se già in memoria; letta intera solo se la rete manca.
     */
    @Test fun laCartellaNonAspettaLaListaDiTutto() {
        val load = src.substring(src.indexOf("internal fun load()"), src.indexOf("private fun diciVuoto"))
        val rete = load.indexOf("drive.list(ref, path)")
        val prima = load.substring(0, rete)
        assertTrue("prima della rete DirCache.get legge la lista intera", "DirCache.get(" in prima && Regex("""DirCache\.get\([^)]*\)""").findAll(prima).all { "leggiLista = false" in it.value })
        assertTrue("senza rete la lista intera non è più il ripiego", Regex("""r\.isFailure[^\n]*DirCache\.get\(act, drive, path\)""").containsMatchIn(load.substring(rete)))
    }
}
