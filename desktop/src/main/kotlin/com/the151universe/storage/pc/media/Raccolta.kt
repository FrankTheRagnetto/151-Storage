package com.the151universe.storage.pc

import com.the151universe.storage.Cat
import com.the151universe.storage.CloudEntry
import com.the151universe.storage.ShotDate
import com.the151universe.storage.Tipi
import com.the151universe.storage.mimePerNome
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Media e Docs sul PC («A»: solo ciò che è salvato sul computer), come Media e Docs del telefono: tutte le
 * foto e i video (o i documenti) delle cartelle dell'utente, in un posto solo. Le cartelle: quelle del sistema per
 * l'utente (Desktop, Documenti, Download, Musica, Immagini, Video, e «Screenshots» dentro Immagini) più quelle che
 * l'utente aggiunge; mai la casa intera (programmi, copie, kit di sviluppo). Si cerca con `fd` (veloce, salta i nascosti),
 * se no camminando le cartelle.
 */
object Sorgenti {
    private val file get() = File(Casa.config, "sorgenti.json")
    private val casa = File(System.getProperty("user.home"))

    /** Le cartelle dell'utente secondo il sistema (`xdg-user-dir`), quelle che esistono e non sono la casa intera. */
    fun predefinite(): List<File> {
        val nomi = listOf("DESKTOP", "DOCUMENTS", "DOWNLOAD", "MUSIC", "PICTURES", "VIDEOS")
        val dirs = nomi.mapNotNull { n ->
            try {
                // la casa di Java (le prove la spostano nella casa finta: mai le cartelle vere dell'utente)
                val p = ProcessBuilder("xdg-user-dir", n).redirectErrorStream(true).apply { environment()["HOME"] = casa.path }.start()
                val out = p.inputStream.bufferedReader().readText().trim(); p.waitFor(5, TimeUnit.SECONDS); File(out)
            } catch (_: Exception) { null }
        }.toMutableList()
        // le schermate le salva il sistema in «Immagini/Screenshots»: se Immagini è la casa, è «~/Screenshots»
        val immagini = dirs.getOrNull(4) ?: casa
        dirs += File(immagini, "Screenshots")
        return dirs.filter { it.isDirectory && it.canonicalPath != casa.canonicalPath }.distinctBy { it.canonicalPath }
    }

    fun tutte(): List<File> = (predefinite() + aggiunte()).filter { it.isDirectory }.distinctBy { it.canonicalPath }
    fun aggiunte(): List<File> = try { JSONObject(file.readText()).getJSONArray("added").let { a -> (0 until a.length()).map { File(a.getString(it)) } } } catch (_: Exception) { emptyList() }
    fun aggiungi(d: File) = salva(aggiunte() + d)
    fun togli(d: File) = salva(aggiunte().filter { it.canonicalPath != d.canonicalPath })
    private fun salva(l: List<File>) = Casa.scriviAtomico(file, JSONObject().put("added", JSONArray(l.map { it.path }.distinct())).toString())

    /** Gli album nascosti (cartelle), come «nascondi album» del telefono. */
    fun nascosti(kind: String): Set<String> = try { JSONObject(File(Casa.config, "nascosti.json").readText()).optJSONArray(kind)?.let { a -> (0 until a.length()).map { a.getString(it) }.toSet() } ?: emptySet() } catch (_: Exception) { emptySet() }
    fun nascondi(kind: String, album: String, si: Boolean) {
        val o = try { JSONObject(File(Casa.config, "nascosti.json").readText()) } catch (_: Exception) { JSONObject() }
        val s = nascosti(kind).toMutableSet(); if (si) s += album else s -= album
        o.put(kind, JSONArray(s.sorted())); Casa.scriviAtomico(File(Casa.config, "nascosti.json"), o.toString())
    }

    /**
     * L'ordine degli album trascinati («album riordinabili sul PC, come il telefono»: TabDrag.kt): chiavi degli
     * album, dal primo. Solo di questo PC, a parte da quello del telefono (`ordine.json`, una lista per Media e una per Docs).
     */
    private val fileOrdine get() = File(Casa.config, "ordine.json")
    fun ordine(kind: String): List<String> = try { JSONObject(fileOrdine.readText()).optJSONArray(kind)?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList() } catch (_: Exception) { emptyList() }

    /** Salva [mostrati] (l'ordine a schermo) senza perdere gli album che ora non si vedono (nascosti o vuoti): dopo, nell'ordine di prima. */
    fun salvaOrdine(kind: String, mostrati: List<String>) {
        val o = try { JSONObject(fileOrdine.readText()) } catch (_: Exception) { JSONObject() }
        val tutti = (mostrati + ordine(kind).filter { it !in mostrati }).distinct().take(300)
        Casa.scriviAtomico(fileOrdine, o.put(kind, JSONArray(tutti)).toString())
    }

    /** [album] nell'ordine salvato; quelli mai spostati (album nuovi) dopo, nell'ordine di sempre (come `TabDrag.arrange`). */
    fun <T> inOrdine(album: List<T>, ordine: List<String>, chiave: (T) -> String): List<T> {
        if (ordine.isEmpty()) return album
        val posto = ordine.withIndex().associate { it.value to it.index }
        return album.withIndex().sortedBy { (i, a) -> posto[chiave(a)] ?: (ordine.size + i) }.map { it.value }
    }
}

/** Una raccolta (Media o Docs): i file, gli album (cartelle o categorie), le voci da mostrare coi titoli dei mesi. */
class Raccolta(val kind: String) {
    val media get() = kind == "media"
    // Docs = ogni tipo con una linguetta, l'audio compreso (come il telefono: la linguetta Audio e «All» = tutti)
    private fun buono(f: File) = if (media) Tipi.isMedia(f.name) else Tipi.catOf(Tipi.extOf(f.name)) != null

    /** Tutti i file delle cartelle: (file, momento per i mesi). Lento quanto le cartelle: fuori dal filo dello schermo. */
    fun leggi(): List<Pair<CloudEntry, Long>> {
        val out = ArrayList<File>()
        for (d in Sorgenti.tutte()) out += trova(d)
        // le cartelle del cloud tenute su questo PC («Keep on this PC»): un album ciascuna, come «Keep on phone» in Media.
        // Sono dell'app (casa dati): si camminano senza `fd`, che salterebbe ciò che un .gitignore sopra di loro esclude
        val tenute = SulPc.cartelle().also { l -> radiciTenute = l.map { it.path } }
        for (d in tenute) out += d.walkTopDown().onEnter { !it.name.startsWith(".") || it == d }
            .filter { it.isFile && !it.name.startsWith(".") && !it.name.endsWith(".part") }
        // in ordine di percorso: `fd` li dà in un ordine diverso a ogni giro (cerca in parallelo), e una lista rifatta
        // uguale ma rimescolata rifaceva tutto lo schermo a ogni rilettura (30-60 ms, #f89k) e spostava le foto con la
        // stessa data. Uguale = lo schermo non si muove.
        return out.distinctBy { it.path }.sortedBy { it.path }.filter { buono(it) }.map { f ->
            val e = CloudEntry(f.path, f.name, false, f.length(), f.lastModified(), null, f.path)
            // il mese: per foto e video la data di scatto (la regola del telefono), per i documenti la data del file
            e to if (media) momenti.getOrPut("${e.path}|${e.size}|${e.mtime}") { com.the151universe.storage.Livelli.momento(ShotDate.of(f.path, f.name, mimePerNome(f.name), 0, e.mtime), e.mtime) } else e.mtime
        }
    }

    private fun trova(d: File): List<File> = try {
        val p = ProcessBuilder("fd", "--one-file-system", "-t", "f", "--absolute-path", ".", d.path).redirectErrorStream(false).start()
        val l = p.inputStream.bufferedReader().readLines()
        if (!p.waitFor(60, TimeUnit.SECONDS)) { p.destroyForcibly(); throw java.io.IOException("fd") }
        if (p.exitValue() != 0) throw java.io.IOException("fd")
        l.map { File(it) }
    } catch (_: Exception) {
        d.walkTopDown().onEnter { !it.name.startsWith(".") || it == d }.filter { it.isFile && !it.name.startsWith(".") }.toList()
    }

    /** Le cartelle tenute su questo PC lette all'ultimo [leggi]: tutto ciò che sta sotto una di loro è il suo album. */
    @Volatile private var radiciTenute: List<String> = emptyList()

    /**
     * L'album di un file: per Media la cartella dove sta (una cartella tenuta da «Keep on this PC» intera, sottocartelle
     * comprese, come l'album «Keep on phone» del telefono), per Docs la sua categoria (come le linguette del telefono).
     */
    fun albumDi(e: CloudEntry): String = if (media) radiciTenute.firstOrNull { e.path.startsWith("$it/") } ?: File(e.path).parentFile.path
        else Tipi.catOfName(e.name).name

    fun nomeAlbum(a: String): String = if (media) File(a).name else Cat.valueOf(a).label

    /** Le voci da mostrare: dell'album scelto ("" = tutti, senza i nascosti), in ordine, coi titoli dei mesi. */
    fun voci(tutto: List<Pair<CloudEntry, Long>>, album: String, ordine: Ordine, preferita: (CloudEntry) -> Boolean = { false }): List<CloudEntry> {
        val nasc = Sorgenti.nascosti(kind)
        // «Recents» dei Docs del telefono: gli ultimi aperti, il più recente prima, senza mesi
        if (album == RECENTI) { val per = tutto.associateBy { it.first.ref }; return Recenti.tutti().mapNotNull { per[it]?.first } }
        // «★»: l'album Favourites del telefono, le foto con la stella
        val scelti = tutto.filter { (e, _) -> val a = albumDi(e); if (album == PREFERITI) preferita(e) else if (album.isEmpty()) a !in nasc else a == album }
        if (ordine == Ordine.Largest || ordine == Ordine.AZ || ordine == Ordine.Type) return scelti.map { it.first }.let { l -> when (ordine) {
            Ordine.AZ -> l.sortedBy { it.name.lowercase() }
            Ordine.Type -> l.sortedWith(compareBy<CloudEntry> { it.name.substringAfterLast('.', "").lowercase() }.thenBy { it.name.lowercase() })
            else -> l.sortedByDescending { it.size } } }
        val ord = if (ordine == Ordine.Oldest) scelti.sortedBy { it.second } else scelti.sortedByDescending { it.second }
        val out = ArrayList<CloudEntry>()
        var mese = ""; var n = 0
        val conta = ord.groupingBy { meseDi(it.second) }.eachCount()
        for ((e, t) in ord) {
            val m = meseDi(t)
            // «144 items» come On this day (prima il numero nudo)
            if (m != mese) { mese = m; out += Speciali.titolo(n++, m, (conta[m] ?: 0).let { c -> numero(c) + if (c == 1) " item" else " items" }) }
            out += e
        }
        return out
    }

    /** Gli album con quanti file, i più pieni prima (i nascosti a parte). */
    fun album(tutto: List<Pair<CloudEntry, Long>>): List<Pair<String, Int>> =
        tutto.groupingBy { albumDi(it.first) }.eachCount().toList().sortedByDescending { it.second }

    companion object {
        /**
         * La data di scatto di un file uguale (stesso percorso, peso e data) non cambia: letta dentro il file la prima
         * volta, poi ricordata finché l'app è aperta. Prima 10 000 letture a ogni rilettura di Media; e i file senza data
         * buona (data nel futuro) prendevano «adesso» ogni volta, così la lista riletta non era mai uguale e lo schermo si
         * rifaceva tutto.
         */
        private val momenti = java.util.concurrent.ConcurrentHashMap<String, Long>()
        /** il momento già letto DENTRO un file del PC (Media): la riga mostra quello con cui la lista ordina. */
        fun momentoNoto(ref: String, size: Long, mtime: Long): Long? = momenti["$ref|$size|$mtime"]
        const val PREFERITI = "★"
        const val RECENTI = "⟲"
        private val MESI = com.the151universe.storage.Scritte.MESI
        fun meseDi(t: Long): String = Calendar.getInstance().apply { timeInMillis = t }.let { "${MESI[it.get(Calendar.MONTH)]} ${it.get(Calendar.YEAR)}".uppercase(Locale.UK) }
    }
}

/** I documenti aperti di recente, come la linguetta Recents dei Docs del telefono: percorsi, il più recente prima (max 50). */
object Recenti {
    private val file get() = File(Casa.config, "recenti.json")
    fun tutti(): List<String> = try { org.json.JSONObject(file.readText()).getJSONArray("p").let { a -> (0 until a.length()).map { a.getString(it) } } } catch (_: Exception) { emptyList() }
    private fun scrivi(l: List<String>) = try { Casa.scriviAtomico(file, org.json.JSONObject().put("p", org.json.JSONArray(l.take(50))).toString()) } catch (_: Exception) {}
    fun aperto(p: String) = scrivi(listOf(p) + tutti().filter { it != p })
    fun togli(p: Collection<String>) = scrivi(tutti().filter { it !in p })
    fun svuota() = scrivi(emptyList())
}
