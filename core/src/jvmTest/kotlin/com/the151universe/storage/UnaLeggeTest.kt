package com.the151universe.storage

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * #ph09 — UNA legge della data per ogni vista: nessuna vista ordina o mostra un file con il suo orologio
 * (mtime) quando la [LeggeData] dice altro. Controllo STRUTTURALE sui sorgenti di app/, core/commonMain e desktop/:
 *  1. un ordinamento (sortedBy, compareBy, thenBy, sortWith…) o una data scritta (Dates.*, date, giorno, conOra)
 *     che prende lastModified / lastModifiedTime / .mtime (o una variabile appena presa da lì) fuori da una chiamata
 *     della legge (LeggeData, ShotDate, dataOrdine, DateVive, eletta, dataLegge);
 *  2. un MediaItem costruito con `time` (la data che Media, il visore e l'ordine usano) = l'orologio del file.
 * Una variabile presa con la legge per i file e l'orologio solo per le cartelle (`if (e.isDir) e.mtime else dataOrdine(…)`)
 * non è una presa dall'orologio. Le eccezioni stanno in [PERMESSI], ognuna col suo perché in una riga.
 */
class UnaLeggeTest {
    /** (file, pezzo della riga) → perché l'orologio lì è giusto. */
    private val PERMESSI = listOf(
        Permesso("FileOps.kt", "\"Modified: \"", "la riga «Modified:» delle Info dice proprio l'orologio del file"),
        Permesso("CloudSelezione.kt", "\"Modified: \"", "la riga «Modified:» delle Info dice proprio l'orologio del file"),
        Permesso("Dialoghi.kt", "riga(\"Modified\"", "la riga «Modified» delle Info del PC dice proprio l'orologio del file"),
        Permesso("FoldersPane.kt", "val label = itemsLabel(look?.visible ?: 0)", "solo cartelle: una cartella non ha data di scatto, la legge usa il suo orologio (dataOrdine)"),
        Permesso("FoldersPane.kt", "private fun countLabel(", "solo cartelle (Preferiti): una cartella non ha data di scatto"),
        Permesso("FoldersPane.kt", "if (a.isDirectory) dirs += Row(", "solo cartelle: una cartella non ha data di scatto"),
        Permesso("Visore.kt", "?: giorno(e.mtime)) to", "PC: l'orologio solo quando la legge non elegge nessuno (orologio fuori da [1995, domani])"),
        // nel cestino CloudEntry.mtime È deletedAt per costruzione (Speciali.voceCestino), non l'orologio del file
        Permesso("Griglia.kt", "fun dataCestino(", "PC cestino: e.mtime è il giorno in cui è stato cancellato (Speciali.voceCestino), la data giusta da mostrare lì"),
    )

    class Permesso(val file: String, val pezzo: String, val perche: String)
    class Colpa(val file: String, val riga: Int, val testo: String) { override fun toString() = "$file:$riga: ${testo.trim().take(180)}" }

    private val OROLOGIO = Regex("""lastModified\(\)|lastModifiedTime|\.mtime\b""")
    private val VISTA = Regex("""\b(sortedBy|sortedByDescending|sortBy|sortByDescending|compareBy|compareByDescending|thenBy|thenByDescending|sortedWith|sortWith|maxBy|minBy|maxByOrNull|minByOrNull)\b|\bDates\.\w+\(|\bdate\(|\bgiorno\(|\bconOra\(""")
    private val LEGGE = Regex("""\b(LeggeData\.\w+|ShotDate\.of|ShotDate\.diLista|diLista|dataOrdine|DateVive\.\w+|eletta|dataLegge)\(""")
    private val PRESA = Regex("""\bva[lr]\s+(\w+)\s*=\s*(.*)""")

    private fun radice(): File {
        var d: File? = File(System.getProperty("user.dir")).absoluteFile
        while (d != null && !File(d, "settings.gradle.kts").isFile) d = d.parentFile
        return d ?: error("radice del progetto non trovata")
    }

    private fun sorgenti(): List<File> = listOf("app/src/main", "core/src/commonMain", "desktop/src/main").map { File(radice(), it) }
        .flatMap { d -> d.walkTopDown().filter { it.isFile && it.name.endsWith(".kt") }.toList() }

    /** Toglie i commenti e il contenuto delle stringhe semplici (restano le virgolette): «cloud://» non è un commento. */
    internal fun pulisci(riga: String): String {
        val t = riga.trimStart()
        if (t.startsWith("*") || t.startsWith("/*")) return ""
        val o = StringBuilder(); var s = false; var i = 0
        while (i < riga.length) {
            val c = riga[i]
            if (s) {
                if (c == '\\') { i += 2; continue }
                if (c == '"') { s = false; o.append(c) }
                else if (c == '$' && i + 1 < riga.length && riga[i + 1] == '{') { // «${…}»: il codice dentro la stringa si guarda
                    var p = 0; var j = i + 1
                    while (j < riga.length) { if (riga[j] == '{') p++ else if (riga[j] == '}') { p--; if (p == 0) break }; j++ }
                    o.append(' ').append(riga, i + 2, minOf(j, riga.length)).append(' '); i = j + 1; continue
                }
                i++; continue
            }
            if (c == '"') { s = true; o.append(c); i++; continue }
            if (c == '/' && i + 1 < riga.length && riga[i + 1] == '/') break
            o.append(c); i++
        }
        return o.toString()
    }

    /** Toglie le chiamate della legge con i loro argomenti: l'orologio DENTRO la legge è l'ultimo testimone, giusto. */
    internal fun senzaLegge(s: String): String {
        var r = s
        while (true) {
            val m = LEGGE.find(r) ?: return r
            var p = 0; var j = m.range.last
            while (j < r.length) { if (r[j] == '(') p++ else if (r[j] == ')') { p--; if (p == 0) break }; j++ }
            r = r.substring(0, m.range.first) + "LEGGE" + if (j < r.length) r.substring(j + 1) else ""
        }
    }

    /** Il gruppo `(…)` o `{…}` che segue [da] (saltando `<Tipo>` e gli spazi); fino a fine riga se non si chiude. */
    internal fun gruppo(s: String, da: Int): String {
        var i = if (da > 0 && s[da - 1] == '(') da - 1 else da
        if (i < s.length && s[i] == '<') { while (i < s.length && s[i] != '>') i++; i++ }
        while (i < s.length && s[i] == ' ') i++
        if (i >= s.length || (s[i] != '(' && s[i] != '{')) return ""
        var p = 0; var j = i
        while (j < s.length) { val c = s[j]; if (c == '(' || c == '{') p++ else if (c == ')' || c == '}') { p--; if (p == 0) return s.substring(i, j + 1) }; j++ }
        return s.substring(i)
    }

    /** Regola 1: ordinamenti e date scritte con l'orologio. */
    internal fun colpeVista(nome: String, righe: List<String>): List<Colpa> {
        val out = ArrayList<Colpa>()
        val prese = HashMap<String, Int>() // variabile presa dall'orologio → riga
        righe.forEachIndexed { i, grezza ->
            val s = pulisci(grezza)
            PRESA.find(s)?.let { m -> if (OROLOGIO.containsMatchIn(m.groupValues[2]) && !LEGGE.containsMatchIn(m.groupValues[2])) prese[m.groupValues[1]] = i else prese.remove(m.groupValues[1]) }
            val vive = prese.filter { (_, j) -> j != i && i - j <= 30 }.keys.map { Regex("""\b${Regex.escape(it)}\b""") }
            // solo quello che la vista riceve: gli argomenti della data scritta, la lambda dell'ordinamento
            val prese2 = VISTA.findAll(s).map { senzaLegge(gruppo(s, it.range.last + 1)) }
            if (prese2.any { g -> OROLOGIO.containsMatchIn(g) || vive.any { it.containsMatchIn(g) } }) out += Colpa(nome, i + 1, grezza)
        }
        return out
    }

    /** Regola 2: `MediaItem(…)` col sesto argomento (`time`) = l'orologio del file. */
    internal fun colpeMediaItem(nome: String, righe: List<String>): List<Colpa> {
        val out = ArrayList<Colpa>()
        val testo = righe.map { pulisci(it) }
        val tutto = testo.joinToString("\n")
        for (m in Regex("""(?<![\w.])MediaItem\(""").findAll(tutto)) {
            if (tutto.substring(maxOf(0, m.range.first - 6), m.range.first).contains("class")) continue
            var p = 0; var j = m.range.last; val args = ArrayList<String>(); var da = j + 1
            while (j < tutto.length) {
                val c = tutto[j]
                if (c == '(' || c == '{' || c == '[') p++
                else if (c == ')' || c == '}' || c == ']') { p--; if (p == 0) { args += tutto.substring(da, j); break } }
                else if (c == ',' && p == 1) { args += tutto.substring(da, j); da = j + 1 }
                j++
            }
            if (args.size < 6 || args.any { it.contains("=") && !it.contains("==") }) continue // un'altra firma
            if (OROLOGIO.containsMatchIn(senzaLegge(args[5]))) {
                val riga = tutto.substring(0, m.range.first).count { it == '\n' }
                out += Colpa(nome, riga + 1, righe[riga])
            }
        }
        return out
    }

    private fun permessa(c: Colpa) = PERMESSI.any { c.file.endsWith("/" + it.file) && c.testo.contains(it.pezzo) }

    @Test fun nessunaVistaOrdinaOMostraLOrologioDelFile() {
        val r = radice()
        val colpe = sorgenti().flatMap { f ->
            val righe = f.readLines(); val nome = f.relativeTo(r).invariantSeparatorsPath
            colpeVista(nome, righe) + colpeMediaItem(nome, righe)
        }.filterNot { permessa(it) }
        if (colpe.isNotEmpty()) fail("Viste che ordinano o mostrano l'orologio del file invece della LeggeData (${colpe.size}):\n" + colpe.joinToString("\n"))
    }

    /** Ogni permesso serve ancora: uno che non combacia più con niente è un buco aperto per sbaglio. */
    @Test fun ogniPermessoServe() {
        val r = radice()
        val tutte = sorgenti().flatMap { f ->
            val righe = f.readLines(); val nome = f.relativeTo(r).invariantSeparatorsPath
            colpeVista(nome, righe) + colpeMediaItem(nome, righe)
        }
        val morti = PERMESSI.filter { p -> tutte.none { c -> c.file.endsWith("/" + p.file) && c.testo.contains(p.pezzo) } }
        assertTrue(morti.isEmpty(), "permessi che non servono più: " + morti.joinToString { it.file + " «" + it.pezzo + "»" })
        assertTrue(PERMESSI.all { it.perche.isNotBlank() })
    }

    /** Il controllo stesso vede quello che deve vedere (dati inventati). */
    @Test fun ilControlloVede() {
        assertEquals(1, colpeVista("a.kt", listOf("x.sortedBy { it.mtime }")).size)
        assertEquals(1, colpeVista("a.kt", listOf("val t = f.lastModified()", "label = Dates.short(t)")).size)
        assertEquals(0, colpeVista("a.kt", listOf("val t = f.lastModified()", "label = Dates.short(ShotDate.diLista(p, n, 0, t))")).size)
        assertEquals(0, colpeVista("a.kt", listOf("x.sortedBy { CloudList.dataOrdine(ctx, it) }")).size)
        assertEquals(0, colpeVista("a.kt", listOf("// x.sortedBy { it.mtime }")).size)
        assertEquals(0, colpeVista("a.kt", listOf("val t = f.lastModified()", "Row(date(d), mtime = t)")).size)
        assertEquals(1, colpeVista("a.kt", listOf("compareByDescending<Row> { it.mtime }.then(byName)")).size)
        assertEquals(1, colpeVista("a.kt", listOf("Text(\"${'$'}{n} · ${'$'}{Dates.short(e.mtime)}\")")).size)
        assertEquals(0, colpeVista("a.kt", listOf("val m = if (e.isDir) e.mtime else CloudList.dataOrdine(ctx, e)", "x = Dates.short(m)")).size)
        assertEquals(1, colpeMediaItem("a.kt", listOf("MediaItem(1, u, null, n, s,", "  e.mtime, 0, e.mtime, m, false, a, 0, e)")).size)
        assertEquals(0, colpeMediaItem("a.kt", listOf("MediaItem(1, Uri.parse(\"cloud://\" + p), null, n, s, dataLegge(p, n, f.lastModified()), 0, f.lastModified(), m, false, a, 0)")).size)
    }
}
