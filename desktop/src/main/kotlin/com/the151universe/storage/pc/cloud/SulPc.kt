package com.the151universe.storage.pc

import com.the151universe.storage.CloudDrive
import com.the151universe.storage.Scarica
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * «Keep on this PC» (parità con «Keep on phone» del telefono, Offline.kt): una cartella del cloud scende in un posto
 * dell'app, `$XDG_DATA_HOME/151-storage/offline/<percorso lassù>` (come `files/offline/` del telefono), e in Media diventa un
 * album. Un secondo «Keep on this PC» aggiorna: scende solo ciò che manca o è cambiato di misura; uguale (stesso nome, stessa
 * misura) = saltato. Ogni file con la regola di casa (core [Scarica]: `.part`, misura, data del cloud, poi il nome). Sul
 * cloud non si scrive niente; qui si cancella solo con «Remove download» ([togli]) o col cestino del file nel cloud
 * ([buttaCopie], #fd06). L'elenco delle cartelle tenute sta in `tenute.json` della config.
 */
object SulPc {
    val radice: File get() = File(Casa.dati, "offline")
    private val fileElenco get() = File(Casa.config, "tenute.json")

    fun locale(path: String) = File(radice, path.trim('/'))

    fun tenute(): List<String> = try {
        JSONObject(fileElenco.readText()).getJSONArray("paths").let { a -> (0 until a.length()).map { a.getString(it) } }
    } catch (_: Exception) { emptyList() }

    fun tenuta(path: String) = path.trim('/') in tenute()

    private fun segna(path: String) {
        val p = path.trim('/'); val l = tenute()
        if (p !in l) Casa.scriviAtomico(fileElenco, JSONObject().put("paths", JSONArray(l + p)).toString())
    }

    /** Le cartelle da mostrare in Media e Docs: una tenuta dentro un'altra tenuta sta già in quella più grande. */
    fun cartelle(): List<File> {
        val l = tenute()
        return l.filter { r -> l.none { q -> q != r && r.startsWith("$q/") } }.map { locale(it) }.filter { it.isDirectory }
    }

    /** la cartella tenuta che contiene [path] (lei stessa o una sopra), o null: [path] non è sul PC. */
    fun coperta(path: String): String? {
        val p = path.trim('/')
        return tenute().filter { q -> p == q || p.startsWith("$q/") }.maxByOrNull { it.length }
    }

    /**
     * #fd06 «Remove download»: la copia di [path] su questo PC va via (lei e ciò che c'è dentro), e l'elenco
     * dimentica lei e le tenute dentro di lei. Nel cloud niente cambia. Una cartella scesa con una più grande ([coperta]
     * più corta) torna al prossimo «Keep on this PC» di quella.
     */
    fun togli(path: String): String {
        val p = path.trim('/')
        if (p.isEmpty()) return "Nothing to remove"
        val l = tenute()
        val resta = l.filter { q -> q != p && !q.startsWith("$p/") }
        if (resta.size != l.size) Casa.scriviAtomico(fileElenco, JSONObject().put("paths", JSONArray(resta)).toString())
        val f = locale(p)
        if (f.exists() && !f.deleteRecursively()) return "Not all of it could be removed from this PC"
        return "Download removed from this PC · the cloud keeps everything"
    }

    /** la copia su questo PC del file del cloud [path], se la sua cartella è tenuta e la copia c'è. */
    fun copia(path: String): File? = coperta(path)?.let { locale(path) }?.takeIf { it.isFile }

    /**
     * le copie sul PC dei file [paths]
     * nel cestino del computer (si riprendono con [CestinoPc.rimetti]). Ritorna i percorsi locali buttati davvero.
     */
    fun buttaCopie(paths: List<String>): List<String> = paths.mapNotNull { copia(it) }.filter { f ->
        try { ProcessBuilder("gio", "trash", "--", f.path).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start().waitFor() == 0 && !f.exists() } catch (_: Exception) { false }
    }.map { it.path }

    class Esito(val scesi: Int, val saltati: Int, val errore: String?) {
        fun riga() = errore?.let { "$scesi downloaded, but not all: $it" }
            ?: listOfNotNull("$scesi downloaded".takeIf { scesi > 0 }, "$saltati already here".takeIf { saltati > 0 })
                .joinToString(" · ").ifEmpty { "nothing in it" }.let { "Kept on this PC: $it" }
    }

    /**
     * Porta giù la cartella [path] del cloud (o la aggiorna). [avanti] = (byte arrivati, byte da scaricare); [stop] ferma fra
     * un file e l'altro (ciò che è arrivato resta). Fuori dal filo dello schermo.
     */
    fun tieni(drive: CloudDrive, path: String, avanti: (Long, Long) -> Unit = { _, _ -> }, stop: () -> Boolean = { false }, insieme: Int = Carica.INSIEME): Esito {
        val rel = path.trim('/')
        val lassu = Collegate.elencoCloud(drive, rel)
        val base = locale(rel)
        segna(rel)
        base.mkdirs()
        // doppione = saltato: stesso nome e stessa misura
        val (gia, da) = lassu.entries.partition { (p, e) -> File(base, p).let { it.isFile && (e.size < 0 || it.length() == e.size) } }
        val tot = da.sumOf { it.value.size.coerceAtLeast(0) }
        var p = base; while (!p.exists() && p.parentFile != null) p = p.parentFile
        if (p.usableSpace < tot + 512L * 1024 * 1024) return Esito(0, gia.size, "not enough room on this PC: it needs ${com.the151universe.storage.Scritte.misura(tot)} plus a little")
        val fatti = AtomicLong(); val inCorso = ConcurrentHashMap<String, Long>()
        val ok = AtomicInteger(); var errore: String? = null
        avanti(0, tot)
        Collegate.inParallelo(da, insieme) { (p, e) ->
            if (stop()) { errore = "stopped; what already arrived stays"; return@inParallelo }
            val r = Scarica.inFile(drive, e, File(base, p)) { pct ->
                inCorso[p] = e.size.coerceAtLeast(0) * pct / 100
                avanti(fatti.get() + inCorso.values.sum(), tot)
            }
            inCorso.remove(p)
            if (r == null) { ok.incrementAndGet(); fatti.addAndGet(e.size.coerceAtLeast(0)) } else errore = "${e.name}: $r"
            avanti(fatti.get() + inCorso.values.sum(), tot)
        }
        return Esito(ok.get(), gia.size, errore)
    }
}
