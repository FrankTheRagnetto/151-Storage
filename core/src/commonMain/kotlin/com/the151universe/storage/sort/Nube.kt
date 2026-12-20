package com.the151universe.storage.sort

import com.the151universe.storage.CloudDrive
import com.the151universe.storage.CloudEntry
import com.the151universe.storage.CloudException
import com.the151universe.storage.FolderTrash
import com.the151universe.storage.Scarica
import com.the151universe.storage.Trashes
import com.the151universe.storage.UploadResult
import com.the151universe.storage.WebDav
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

/** (dispositivo, inode) di un file: lo stesso file resta lo stesso anche spostato o rinominato. null = non si legge. */
expect fun identitaFile(f: File): Pair<Long, Long>?

/**
 * Una cartella del cloud nel Sorter, sopra un [CloudDrive] qualunque (telefono): le regole di `Nuvola.kt` del PC
 * (riscrittura di `box.py`, «Strada C») senza rclone, con la stessa fotografia `.smistatore-box.json`.
 *  - Scende in una copia dell'app ([scarica]): ogni file `.part` → dimensione controllata → rinomina ([Scarica]).
 *  - Si smista la copia col Sorter di sempre ([Lavoro]).
 *  - [sottofondo]: spostamenti, cestino e ripresi dal cestino salgono dopo [ATTESA_MS] fermi.
 *  - [rientra] (cartella finita, dopo l'elenco e il sì): anche date e copie, poi il segno «Sorted».
 * Ogni gesto prima guarda che il file lassù sia ancora quello della fotografia (dimensione e data): se no «To look at»,
 * mai sovrascritto, mai cancellato. Ciò che si butta va nel cestino del cloud dell'app ([Trashes], forma di un altro programma).
 * Il PC usa ancora `Nuvola.kt` (rclone); questo è lo stesso piano, scritto per il cloud dell'app.
 */
object Nube {
    const val MANIFEST = ".smistatore-box.json"
    const val ATTESA_MS = 15_000L
    /** Il cloud tiene le date al secondo. */
    private const val TOLL = 1.0
    /** Spazio da lasciare libero oltre alla cartella. */
    const val MARGINE = 512L * 1024 * 1024

    class Fb(val size: Long, val mtime: Double, val voce: CloudEntry? = null)
    class Elenco(val files: MutableMap<String, Fb>, val dirs: Set<String>) { val byte: Long get() = files.values.sumOf { it.size } }

    fun full(rad: String, r: String) = listOf(rad.trim('/'), r.trim('/')).filter { it.isNotEmpty() }.joinToString("/")
    private fun padre(p: String) = p.substringBeforeLast('/', "")
    private fun nomeDi(r: String) = r.substringAfterLast('/')
    fun voceDi(path: String, isDir: Boolean, size: Long = -1, mtimeMs: Long = 0) =
        CloudEntry(WebDav.encPath(path).let { if (isDir) it else it.trimEnd('/') }, nomeDi(path), isDir, size, mtimeMs, null, path)

    // ------------------------------------------------------------------ il cloud

    /** Tutto quello che c'è sotto [rad] (file e cartelle, i nascosti no); null = la cartella non c'è. Un colpo solo se il cloud lo sa fare. */
    fun elenco(drive: CloudDrive, rad: String, stop: () -> Boolean = { false }): Elenco? {
        val r = rad.trim('/')
        val pre = if (r.isEmpty()) "" else "$r/"
        val t = try { drive.listAll(r) } catch (_: Exception) { null }
        if (t != null && t.complete && (t.entries.isNotEmpty() || drive.resolveDir(r, false) != null)) {
            val files = LinkedHashMap<String, Fb>(); val dirs = HashSet<String>()
            for (e in t.entries) {
                val p = e.path.trim('/'); if (!p.startsWith(pre) || p == r) continue
                val rel = p.removePrefix(pre)
                if (rel.split('/').any { it.startsWith('.') }) continue
                if (e.isDir) dirs += rel else files[rel] = Fb(e.size, e.mtime / 1000.0, e)
            }
            return Elenco(files, dirs)
        }
        val ref0 = drive.resolveDir(r, false) ?: return null
        val files = LinkedHashMap<String, Fb>(); val dirs = HashSet<String>()
        val coda = ArrayDeque(listOf(ref0 to ""))
        while (coda.isNotEmpty()) {
            if (stop()) throw CloudException("Stopped.", retry = false)
            val (ref, sub) = coda.removeFirst()
            for (e in drive.list(ref, full(r, sub))) {
                if (e.name.startsWith('.')) continue
                val rel = if (sub.isEmpty()) e.name else "$sub/${e.name}"
                if (e.isDir) { dirs += rel; coda.add(e.ref to rel) } else files[rel] = Fb(e.size, e.mtime / 1000.0, e)
            }
        }
        return Elenco(files, dirs)
    }

    /** Il file lassù adesso: null = non c'è; size -1 = è una cartella. */
    fun esiste(drive: CloudDrive, path: String): Fb? {
        val e = drive.info(voceDi(path, false).ref) ?: return null
        return if (e.isDir) Fb(-1, 0.0, e) else Fb(e.size, e.mtime / 1000.0, e)
    }

    // ------------------------------------------------------------------ la fotografia

    fun leggi(m: File): JSONObject? = try {
        JSONObject(File(m, MANIFEST).readText()).takeIf { it.optInt("v") == 1 && it.has("file") }
    } catch (_: Exception) { null }

    fun scrivi(f: File, o: JSONObject): Boolean = try { com.the151universe.storage.scriviAtomico(f, o.toString(1)); true } catch (_: Exception) { false }

    class St(val dev: Long, val ino: Long, val size: Long, val mtime: Double) { val chiave get() = dev to ino }
    fun st(f: File): St? {
        if (!f.isFile) return null
        val id = identitaFile(f) ?: return null
        return St(id.first, id.second, f.length(), f.lastModified() / 1000.0)
    }

    /** (vivi, cartelle, nel cestino interno `_trash`): i nascosti mai, i collegamenti mai. */
    fun locali(m: File): Triple<Map<String, St>, Set<String>, Map<String, St>> {
        val vivi = LinkedHashMap<String, St>(); val cest = LinkedHashMap<String, St>(); val dirs = HashSet<String>()
        fun link(f: File) = java.nio.file.Files.isSymbolicLink(f.toPath())
        fun giu(d: File, rel: String) {
            val nelTrash = rel == Smista.NOME_TRASH || rel.startsWith(Smista.NOME_TRASH + "/")
            if (rel.isNotEmpty() && !nelTrash) dirs.add(rel)
            val l = d.listFiles() ?: return
            for (f in l.filter { !it.name.startsWith(".") && !link(it) && it.isFile }) {
                val s = st(f) ?: continue; val r = if (rel.isEmpty()) f.name else "$rel/${f.name}"
                (if (nelTrash) cest else vivi)[r] = s
            }
            for (s in l.filter { !it.name.startsWith(".") && !link(it) && it.isDirectory }.sortedBy { it.name }) giu(s, if (rel.isEmpty()) s.name else "$rel/${s.name}")
        }
        giu(m, "")
        return Triple(vivi, dirs, cest)
    }

    private fun voce(s: St, box: Double) = JSONObject().put("ino", s.ino).put("dev", s.dev).put("size", s.size).put("mt_loc", s.mtime).put("mt_box", box)

    /** La fotografia: ogni file locale uguale (dimensione) a quello lassù, con le due date. Stesse chiavi del PC. */
    fun fotografa(m: File, cloud: String, rad: String, box: Map<String, Fb>, daGuardare: JSONArray? = null, vecchia: JSONObject? = null): JSONObject? {
        val (vivi, dirs, _) = locali(m)
        val file = JSONObject(); val prima = vecchia?.optJSONObject("file") ?: JSONObject()
        for ((r, s) in vivi) {
            val b = box[r] ?: continue; if (b.size != s.size) continue
            val v = voce(s, b.mtime)
            if (Math.abs(b.mtime - s.mtime) > TOLL && prima.has(r)) v.put("mt_loc", prima.getJSONObject(r).getDouble("mt_loc"))
            file.put(r, v)
        }
        val cartelle = JSONObject(); for (d in dirs) identitaFile(File(m, d))?.let { cartelle.put(d, it.second) }
        val o = JSONObject().put("v", 1).put("remote", cloud).put("radice", rad.trim('/')).put("nome", m.name).put("quando", System.currentTimeMillis() / 1000.0)
            .put("file", file).put("cartelle", cartelle).put("da_guardare", daGuardare ?: JSONArray())
            .put("rientri", vecchia?.optJSONArray("rientri") ?: JSONArray()).put("cestinati", vecchia?.optJSONArray("cestinati") ?: JSONArray())
            .put("sottofondo", vecchia?.optJSONObject("sottofondo") ?: JSONObject())
        return if (scrivi(File(m, MANIFEST), o)) o else null
    }

    // ------------------------------------------------------------------ giù

    /** C'è già, intero (dimensione e data del cloud)? */
    fun presente(dest: File, r: String, f: Fb): Boolean {
        val x = File(dest, r)
        return x.isFile && x.length() == f.size && Math.abs(x.lastModified() / 1000.0 - f.mtime) <= TOLL
    }

    /** Quanto manca da scaricare (ciò che è già arrivato intero non si riprende). */
    fun mancano(dest: File, box: Elenco): Long = box.files.entries.filter { (r, f) -> !presente(dest, r, f) }.sumOf { it.value.size }

    /** Lo spazio libero dove andrà la copia (la prima cartella che c'è risalendo). */
    fun libero(dest: File): Long { var p: File? = dest; while (p != null && !p.exists()) p = p.parentFile; return p?.usableSpace ?: 0 }

    /** Il cloud letto con un freno: Stop interrompe anche a metà di un file grande (che allora non prende il nome). */
    private class Fermabile(val d: CloudDrive, val stop: () -> Boolean) : CloudDrive by d {
        override fun open(entry: CloudEntry, start: Long, end: Long): InputStream = object : FilterInputStream(d.open(entry, start, end)) {
            override fun read(): Int { if (stop()) throw IOException("stopped"); return super.read() }
            override fun read(b: ByteArray, off: Int, len: Int): Int { if (stop()) throw IOException("stopped"); return super.read(b, off, len) }
        }
    }

    /**
     * Scende in [dest]; "" = pronta (anche se c'era già). Si ferma e riprende: ciò che è arrivato intero resta.
     * [fili] download insieme (WebDAV/SFTP: max 10 collegamenti per account; qui sono canali di UN collegamento).
     */
    fun scarica(drive: CloudDrive, rad: String, dest: File, cloud: String, gia: Elenco? = null, avanti: (Long, Long) -> Unit = { _, _ -> },
                stop: () -> Boolean = { false }, fili: Int = 3): String {
        if (leggi(dest) != null) return ""
        if (File(dest, Smista.STATO).exists()) return "There is already a sorting job in that copy, but not a finished download."
        if (!drive.knowsInfo) return "This cloud can't check its files one by one, so it can't be sorted from here."
        val box = gia ?: (try { elenco(drive, rad, stop) } catch (e: Exception) { return e.message ?: "The cloud can't be reached." })
            ?: return "That folder is not in the cloud any more."
        val tot = box.byte
        val resta = mancano(dest, box)
        if (libero(dest) < resta + MARGINE) return "Not enough room here: it needs ${com.the151universe.storage.Scritte.misura(resta)} more, plus a little."
        dest.mkdirs()
        val arrivati = AtomicLong(tot - resta)
        val inCorso = ConcurrentHashMap<String, Long>()
        val errori = ConcurrentLinkedQueue<String>()
        val freno = Fermabile(drive, stop)
        val pool = Executors.newFixedThreadPool(maxOf(1, fili))
        try {
            val lavori = box.files.entries.filter { (r, f) -> !presente(dest, r, f) }.map { (r, f) ->
                pool.submit {
                    if (stop() || errori.size >= 5) return@submit
                    val e = f.voce ?: voceDi(full(rad, r), false, f.size, (f.mtime * 1000).toLong())
                    val err = Scarica.inFile(freno, e, File(dest, r)) { pct -> inCorso[r] = f.size * pct / 100 }
                    inCorso.remove(r)
                    if (err == null) arrivati.addAndGet(f.size) else if (!stop()) errori.add("$r: $err")
                }
            }
            while (lavori.any { !it.isDone }) { avanti(arrivati.get() + inCorso.values.sum(), tot); Thread.sleep(250) }
        } finally { pool.shutdownNow() }
        if (stop()) return "Stopped. What already arrived stays; open it again to go on."
        if (errori.isNotEmpty()) return "${errori.size} file(s) did not come down (e.g. ${errori.first()}). Open it again to go on."
        val manca = box.files.filter { (r, f) -> !presente(dest, r, f) }.keys
        if (manca.isNotEmpty()) return "${manca.size} file(s) did not arrive whole (e.g. ${manca.first()}). Open it again to go on."
        avanti(tot, tot)
        // ciò che è qui ma non più lassù (un giro di prima, poi tolto dal cloud): non sale mai da solo, resta da guardare
        val (vivi, _, _) = locali(dest)
        val fuori = JSONArray()
        for ((r, s) in vivi) if (r !in box.files) {
            if (r.endsWith(".part")) File(dest, r).delete()
            else fuori.put(gu(r, s.dev, s.ino, "it left the cloud while the folder was coming down: kept only here"))
        }
        return if (fotografa(dest, cloud, rad, box.files, fuori) == null) "The copy is here, but its snapshot could not be written." else ""
    }

    // ------------------------------------------------------------------ il piano: cosa è cambiato qui

    class Piano(val radice: String, val sposta: MutableList<JSONObject>, val date: List<JSONObject>, val butta: List<JSONObject>,
                val nuovi: List<String>, val guarda: MutableList<JSONObject>, val ripristina: List<JSONObject>,
                val nuoveCartelle: List<String>, val nelTrash: Int) {
        val vuoto get() = sposta.isEmpty() && date.isEmpty() && butta.isEmpty() && nuovi.isEmpty() && ripristina.isEmpty() && nuoveCartelle.isEmpty()
    }

    private fun r3(x: Double) = Math.round(x * 1000) / 1000.0
    private fun gu(rel: String, dev: Long, ino: Long, perche: String) = JSONObject().put("rel", rel).put("dev", dev).put("ino", ino).put("perche", perche)

    /** File del lavoro portati in cartelle FUORI dalla copia (sul PC; il telefono le fa sempre dentro). */
    private fun fuoriMadre(m: File): Set<Pair<Long, Long>> {
        val out = HashSet<Pair<Long, Long>>()
        val st = try { JSONObject(File(m, Smista.STATO).readText()) } catch (_: Exception) { return out }
        val c = st.optJSONArray("cartelle") ?: return out
        for (i in 0 until c.length()) {
            val p = c.optJSONObject(i)?.optString("percorso", "") ?: ""
            if (p.isEmpty()) continue
            val d = File(p)
            if (d.canonicalPath.startsWith(m.canonicalPath + "/")) continue
            d.walkTopDown().filter { it.isFile }.forEach { f -> st(f)?.let { out.add(it.chiave) } }
        }
        return out
    }

    fun piano(m: File, man: JSONObject): Piano {
        val (vivi, dirs, nelTrash) = locali(m)
        val perIno = vivi.entries.associate { it.value.chiave to it.key }
        val dg = man.optJSONArray("da_guardare") ?: JSONArray()
        val sospesi = (0 until dg.length()).map { dg.getJSONObject(it) }.map { it.optLong("dev") to it.optLong("ino") }.toSet()
        val fuori = fuoriMadre(m)
        val presi = HashSet<String>()
        val sposta = ArrayList<JSONObject>(); val date = ArrayList<JSONObject>(); val butta = ArrayList<JSONObject>(); val guarda = ArrayList<JSONObject>()
        val mancanti = ArrayList<Pair<String, JSONObject>>()
        val mf = man.getJSONObject("file")
        for (r in mf.keys()) {
            val s = mf.getJSONObject(r); val k = s.getLong("dev") to s.getLong("ino")
            if (k in sospesi) continue
            val lr = perIno[k]; if (lr == null) { mancanti.add(r to s); continue }
            presi.add(lr); val st = vivi[lr]!!
            if (st.size != s.getLong("size")) { guarda.add(gu(lr, k.first, k.second, "its content changed here")); continue }
            if (lr != r) sposta.add(JSONObject().put("da", r).put("a", lr).put("s", s))
            if (Math.abs(st.mtime - s.getDouble("mt_loc")) > 0.001) date.add(JSONObject().put("rel", lr).put("mtime", st.mtime).put("s", s))
        }
        // un file non ritrovato per inode (copiato altrove e poi rimesso): stesso nome, dimensione e data, e uno solo
        val liberi = HashMap<Triple<String, Long, Double>, MutableList<String>>()
        for ((r, st) in vivi) if (r !in presi && st.chiave !in sospesi) liberi.getOrPut(Triple(nomeDi(r), st.size, r3(st.mtime))) { ArrayList() }.add(r)
        for ((r, s) in mancanti) {
            val cand = liberi[Triple(nomeDi(r), s.getLong("size"), r3(s.getDouble("mt_loc")))] ?: mutableListOf()
            if (cand.size == 1) { val lr = cand.removeAt(0); presi.add(lr); if (lr != r) sposta.add(JSONObject().put("da", r).put("a", lr).put("s", s)) }
            else if ((s.getLong("dev") to s.getLong("ino")) in fuori) guarda.add(gu(r, s.getLong("dev"), s.getLong("ino"), "moved to a folder outside the copy: left in the cloud as it is"))
            else butta.add(JSONObject().put("rel", r).put("s", s))
        }
        val nuovi = vivi.filter { (r, st) -> r !in presi && st.chiave !in sospesi }.keys.toMutableList()
        val rip = ArrayList<JSONObject>()
        val cest = man.optJSONArray("cestinati") ?: JSONArray()
        val cl = (0 until cest.length()).map { cest.getJSONObject(it) }
        val perInoC = cl.associateBy { it.optLong("dev") to it.optLong("ino") }
        val perNomeC = cl.groupBy { Triple(nomeDi(it.getString("rel")), it.getLong("size"), r3(it.getDouble("mt_loc"))) }
        val usati = HashSet<String>()
        for (r in nuovi.toList()) {
            val st = vivi[r]!!
            val c = perInoC[st.chiave] ?: perNomeC[Triple(nomeDi(r), st.size, r3(st.mtime))]?.singleOrNull()
            if (c == null || c.getString("id") in usati || st.size != c.getLong("size")) continue
            usati.add(c.getString("id")); nuovi.remove(r); rip.add(JSONObject().put("rel", r).put("c", c))
        }
        val mc = man.optJSONObject("cartelle") ?: JSONObject()
        val nuoveC = dirs.filter { !mc.has(it) }.sorted()
        return Piano(man.getString("radice"), sposta, date, butta, nuovi.sorted(), guarda, rip, nuoveC, nelTrash.size)
    }

    /** L'elenco di cosa succede lassù a «Finished», per gruppi (titolo, righe). */
    fun elencoPiano(p: Piano, quanti: Int = 400): List<Pair<String, List<String>>> {
        fun t(r: List<String>) = if (r.size <= quanti) r else r.take(quanti) + "…and ${r.size - quanti} more"
        return listOfNotNull(
            ("Moved or renamed (${p.sposta.size})" to t(p.sposta.sortedBy { it.getString("a") }.map { "${it.getString("da")}  →  ${it.getString("a")}" })).takeIf { p.sposta.isNotEmpty() },
            ("Copied — new in the cloud (${p.nuovi.size})" to t(p.nuovi)).takeIf { p.nuovi.isNotEmpty() },
            ("To the cloud's trash (${p.butta.size})" to t(p.butta.map { it.getString("rel") }.sorted())).takeIf { p.butta.isNotEmpty() },
            ("Back from the cloud's trash (${p.ripristina.size})" to t(p.ripristina.map { it.getString("rel") }.sorted())).takeIf { p.ripristina.isNotEmpty() },
            ("New date (${p.date.size})" to t(p.date.map { it.getString("rel") }.sorted())).takeIf { p.date.isNotEmpty() },
            ("New folder (${p.nuoveCartelle.size})" to t(p.nuoveCartelle)).takeIf { p.nuoveCartelle.isNotEmpty() },
            ("Stays only here (${p.guarda.size})" to t(p.guarda.map { "${it.getString("rel")} — ${it.getString("perche")}" })).takeIf { p.guarda.isNotEmpty() },
        )
    }

    // ------------------------------------------------------------------ su

    private fun uguale(b: Fb?, s: JSONObject) = b != null && b.size == s.getLong("size") && Math.abs(b.mtime - s.getDouble("mt_box")) <= TOLL

    class Fatto { var spostati = 0; var date = 0; var cestino = 0; var nuovi = 0; var ripristinati = 0; var cartelle = 0
        fun json() = JSONObject().put("spostati", spostati).put("date", date).put("cestino", cestino).put("nuovi", nuovi).put("ripristinati", ripristinati).put("cartelle", cartelle) }
    class Resa { var errore = ""; val guarda = ArrayList<JSONObject>(); var segni = ""; val fatti = Fatto()
        fun json() = JSONObject().put("errore", errore).put("guarda", JSONArray(guarda)).put("segni", segni).put("fatti", fatti.json()) }

    /** Un giro sul cloud: ogni gesto guarda prima che il file lassù sia quello della fotografia (dalla lista E di nuovo, subito prima). */
    private class Giro(val drive: CloudDrive, val m: File, val man: JSONObject, val files: MutableMap<String, Fb>, val rad: String, val resa: Resa,
                       val sottofondo: Boolean, val stop: () -> Boolean, val dici: (String) -> Unit) {
        val occupati = HashSet(files.keys)
        var rotto = ""
        private var trash: FolderTrash? = null
        fun full(r: String) = Nube.full(rad, r)
        val mf: JSONObject get() = man.getJSONObject("file")
        fun salva(): Boolean { if (scrivi(File(m, MANIFEST), man)) return true; rotto = "The snapshot here could not be written."; return false }
        fun conta(k: String) {
            when (k) { "spostati" -> resa.fatti.spostati++; "cestino" -> resa.fatti.cestino++; "ripristinati" -> resa.fatti.ripristinati++ }
            if (sottofondo) { val s = man.optJSONObject("sottofondo") ?: JSONObject().also { man.put("sottofondo", it) }; s.put(k, s.optInt(k) + 1) }
        }
        fun guarda(rel: String, s: JSONObject, perche: String) {
            val x = gu(rel, s.optLong("dev"), s.optLong("ino"), perche); resa.guarda.add(x)
            (man.optJSONArray("da_guardare") ?: JSONArray().also { man.put("da_guardare", it) }).put(x); salva()
        }
        fun trash() = trash ?: Trashes.forDrive(drive).also { trash = it }
        fun cest() = man.optJSONArray("cestinati") ?: JSONArray().also { man.put("cestinati", it) }
        fun fermo() = rotto.isNotEmpty() || stop()
        /** La rete che cade ferma il giro (si riprova); un «no» del cloud riguarda solo quel file. */
        fun guaio(e: Exception, rel: String, s: JSONObject, perche: String) {
            if (e is CloudException && !e.retry) guarda(rel, s, "$perche: ${e.message}")
            else rotto = (if (e is IOException) WebDav.netMessage(e) else e.message) ?: "The cloud can't be reached."
        }

        fun butta(lista: List<JSONObject>) {
            for ((i, b) in lista.withIndex()) {
                if (fermo()) return
                dici("To the cloud's trash ${i + 1}/${lista.size}")
                val s = b.getJSONObject("s"); val rel = b.getString("rel")
                if (files[rel] == null) { mf.remove(rel); salva(); continue }
                try {
                    val cur = esiste(drive, full(rel))
                    if (cur == null) { files.remove(rel); mf.remove(rel); salva(); continue }
                    if (!uguale(cur, s)) { guarda(rel, s, "deleted here, but changed in the cloud meanwhile: kept in the cloud"); continue }
                    val voce = trash().deleteOne(cur.voce ?: voceDi(full(rel), false, cur.size))
                    occupati.remove(rel); files.remove(rel); mf.remove(rel)
                    cest().put(JSONObject(s.toString()).put("rel", rel).put("id", nomeDi(voce)).put("voce", voce).put("nome", nomeDi(rel)))
                    conta("cestino"); if (!salva()) return
                } catch (e: Exception) { guaio(e, rel, s, "could not go to the cloud's trash") }
            }
        }

        /** le date nuove salgono SUBITO (prima solo col FINISHED): solo l'orologio del file lassù, mai un byte. */
        fun date(lista: List<JSONObject>) {
            for (d in lista) {
                if (fermo()) return
                val s = d.getJSONObject("s")
                val rel = mf.keys().asSequence().firstOrNull { mf.optJSONObject(it) === s } ?: continue
                try {
                    val cur = esiste(drive, full(rel))
                    if (!uguale(cur, s)) { guarda(rel, s, "changed in the cloud meanwhile: its new date was not set"); continue }
                    val mt = d.getDouble("mtime")
                    if (!drive.setMtime(cur!!.voce?.ref ?: voceDi(full(rel), false, cur.size).ref, (mt * 1000).toLong())) { guarda(rel, s, "this cloud can't set dates: its new date stays here"); continue }
                    val dopo = esiste(drive, full(rel)) ?: continue
                    s.put("mt_loc", mt).put("mt_box", dopo.mtime); files[rel] = dopo; resa.fatti.date++; conta("date"); if (!salva()) return
                } catch (e: Exception) { guaio(e, rel, s, "its new date could not be set") }
            }
        }

        fun sposta(lista: List<JSONObject>) {
            val restano = lista.toMutableList()
            for (mv in lista) {
                val da = mv.getString("da"); val a = mv.getString("a"); val s = mv.getJSONObject("s")
                val cur = files[da]; val arr = files[a]
                if (cur == null && uguale(arr, s)) { restano.remove(mv); mf.put(a, mf.remove(da) ?: s); salva(); continue }   // già fatto
                if (!uguale(cur, s)) { guarda(a, s, "moved here, but moved, deleted or changed in the cloud meanwhile: left there as it is"); restano.remove(mv) }
            }
            while (restano.isNotEmpty()) {
                var qualcosa = false
                for (mv in restano.toList()) {
                    if (fermo()) return
                    val da = mv.getString("da"); val a = mv.getString("a"); val s = mv.getJSONObject("s")
                    if (a in occupati) continue
                    dici("Moving $a")
                    restano.remove(mv); qualcosa = true
                    try {
                        val cur = esiste(drive, full(da))
                        if (!uguale(cur, s)) { guarda(a, s, "moved here, but changed in the cloud meanwhile: left there as it is"); continue }
                        if (esiste(drive, full(a)) != null) { guarda(a, s, "its new name is taken in the cloud: left where it was"); continue }
                        drive.moveTo(cur!!.voce ?: voceDi(full(da), false, cur.size), padre(full(a)), nomeDi(a))
                        val dopo = esiste(drive, full(a))
                        if (dopo != null && dopo.size == s.getLong("size") && esiste(drive, full(da)) == null) {
                            occupati.remove(da); occupati.add(a); files[a] = files.remove(da) ?: dopo; mf.put(a, mf.remove(da) ?: s)
                            conta("spostati"); if (!salva()) return
                        } else guarda(a, s, "could not be moved in the cloud")
                    } catch (e: Exception) { guaio(e, a, s, "could not be moved in the cloud") }
                }
                if (!qualcosa) { for (mv in restano) guarda(mv.getString("a"), mv.getJSONObject("s"), "its name is taken in the cloud: left where it was"); break }
            }
        }

        fun ripristina(lista: List<JSONObject>) {
            for ((i, x) in lista.withIndex()) {
                if (fermo()) return
                dici("Back from the cloud's trash ${i + 1}/${lista.size}")
                val c = x.getJSONObject("c"); val rel = x.getString("rel")
                val st = st(File(m, rel)) ?: continue
                val sj = JSONObject().put("dev", st.dev).put("ino", st.ino)
                fun togli() { val n = JSONArray(); val v = cest(); for (j in 0 until v.length()) v.getJSONObject(j).let { if (it.getString("id") != c.getString("id")) n.put(it) }; man.put("cestinati", n) }
                try {
                    val dentro = esiste(drive, "${c.getString("voce")}/${c.getString("nome")}")
                    if (dentro == null || dentro.size != c.getLong("size")) { togli(); salva(); continue }
                    if (rel in occupati || esiste(drive, full(rel)) != null) { guarda(rel, sj, "put back here, but its place in the cloud is taken: it stays in the cloud's trash"); continue }
                    drive.moveTo(dentro.voce ?: voceDi("${c.getString("voce")}/${c.getString("nome")}", false, dentro.size), padre(full(rel)), nomeDi(rel))
                    val dopo = esiste(drive, full(rel))
                    if (dopo == null || dopo.size != c.getLong("size")) { guarda(rel, sj, "could not be taken back from the cloud's trash"); continue }
                    try { drive.deletePath(c.getString("voce"), isDir = true) } catch (_: Exception) {}   // la scheda vuota rimasta nel cestino
                    occupati.add(rel); files[rel] = dopo; togli()
                    mf.put(rel, voce(st, dopo.mtime)); conta("ripristinati"); if (!salva()) return
                } catch (e: Exception) { guaio(e, rel, sj, "could not be taken back from the cloud's trash") }
            }
        }
    }

    private fun giornale(m: File, voce: JSONObject): File? {
        val f = File(m, ".smistatore-box-giornale-${System.currentTimeMillis()}.json")
        return if (scrivi(f, voce)) f else null
    }

    /**
     * Il giro in sottofondo: spostamenti, cestino, ripresi dal cestino e date, e solo i gesti ancora uguali dopo [attesaMs]
     * fermi (un Undo veloce non arriva mai al cloud). Rete giù = errore, si riprova al giro dopo.
     */
    fun sottofondo(m: File, drive: CloudDrive, stop: () -> Boolean = { false }, dici: (String) -> Unit = {}, attesaMs: Long = ATTESA_MS): Resa {
        val resa = Resa()
        try {
            var man = leggi(m) ?: return resa.also { it.errore = "This folder did not come from the cloud." }
            val p1 = piano(m, man)
            if (p1.sposta.isEmpty() && p1.butta.isEmpty() && p1.ripristina.isEmpty() && p1.date.isEmpty()) return resa
            val fine = System.currentTimeMillis() + attesaMs
            while (System.currentTimeMillis() < fine) { if (stop()) return resa; Thread.sleep(minOf(200, maxOf(0, fine - System.currentTimeMillis()))) }
            man = leggi(m) ?: return resa.also { it.errore = "The snapshot can't be read." }
            val p = piano(m, man)
            val s1 = p1.sposta.map { it.getString("da") to it.getString("a") }.toSet(); val b1 = p1.butta.map { it.getString("rel") }.toSet()
            val r1 = p1.ripristina.map { it.getString("rel") to it.getJSONObject("c").getString("id") }.toSet()
            val sposta = p.sposta.filter { (it.getString("da") to it.getString("a")) in s1 }
            val butta = p.butta.filter { it.getString("rel") in b1 }
            val rip = p.ripristina.filter { (it.getString("rel") to it.getJSONObject("c").getString("id")) in r1 }
            val d1 = p1.date.map { it.getString("rel") to it.getDouble("mtime") }.toSet()
            val date = p.date.filter { (it.getString("rel") to it.getDouble("mtime")) in d1 }
            if (sposta.isEmpty() && butta.isEmpty() && rip.isEmpty() && date.isEmpty()) return resa
            val box = elenco(drive, p.radice, stop) ?: return resa.also { it.errore = "The folder is not in the cloud any more." }
            val gf = giornale(m, JSONObject().put("quando", System.currentTimeMillis() / 1000.0).put("sottofondo", true)
                .put("sposta", JSONArray(sposta)).put("butta", JSONArray(butta)).put("ripristina", JSONArray(rip)).put("stato", "inizio"))
                ?: return resa.also { it.errore = "The journal could not be written here, so the cloud was not touched." }
            val g = Giro(drive, m, man, box.files, p.radice, resa, true, stop, dici)
            g.butta(butta); g.sposta(sposta); g.ripristina(rip); g.date(date)
            if (g.rotto.isNotEmpty()) resa.errore = g.rotto
            scrivi(gf, JSONObject().put("quando", System.currentTimeMillis() / 1000.0).put("sottofondo", true).put("esito", resa.json()).put("stato", "fine"))
            return resa
        } catch (e: IOException) { resa.errore = WebDav.netMessage(e); return resa }
        catch (e: Exception) { resa.errore = e.message ?: "The cloud can't be reached."; return resa }
    }

    /**
     * Cartella finita (dopo l'elenco e il sì): cestino, spostamenti, ripresi, date, nuovi, cartelle, poi [segna] la radice
     * («Sorted»; torna "" o il motivo) e una fotografia nuova. Il cloud non si tocca se il giornale non si scrive.
     */
    fun rientra(m: File, drive: CloudDrive, segna: (String) -> String, dici: (String) -> Unit = {}, stop: () -> Boolean = { false }): Resa {
        val resa = Resa()
        try {
            val man = leggi(m) ?: return resa.also { it.errore = "This folder did not come from the cloud." }
            val p = piano(m, man)
            resa.guarda.addAll(p.guarda)
            dici("Looking at the cloud…")
            val rad = p.radice
            val (files, rdirs) = elenco(drive, rad, stop)?.let { it.files to it.dirs } ?: return resa.also { it.errore = "«$rad» is not in the cloud any more: nothing was sent." }
            val gf = giornale(m, JSONObject().put("quando", System.currentTimeMillis() / 1000.0).put("stato", "inizio"))
                ?: return resa.also { it.errore = "The journal could not be written here, so the cloud was not touched." }
            val g = Giro(drive, m, man, files, rad, resa, false, stop, dici)
            g.butta(p.butta); g.sposta(p.sposta); g.ripristina(p.ripristina)
            val sospesi = { resa.guarda.map { it.optLong("dev") to it.optLong("ino") }.toSet() }
            for ((i, d) in p.date.withIndex()) {
                if (g.fermo()) break
                val s = d.getJSONObject("s"); if ((s.getLong("dev") to s.getLong("ino")) in sospesi()) continue
                dici("Dates ${i + 1}/${p.date.size}")
                val rel = d.getString("rel")
                try {
                    val cur = esiste(drive, g.full(rel))
                    if (!uguale(cur, s)) { g.guarda(rel, s, "changed in the cloud meanwhile: its new date was not set"); continue }
                    if (drive.setMtime(cur!!.voce?.ref ?: voceDi(g.full(rel), false).ref, (d.getDouble("mtime") * 1000).toLong())) resa.fatti.date++
                    else g.guarda(rel, s, "this cloud can't set dates: its new date stays here")
                } catch (e: Exception) { g.guaio(e, rel, s, "its new date could not be set") }
            }
            for ((i, rel) in p.nuovi.withIndex()) {
                if (g.fermo()) break
                dici("New files ${i + 1}/${p.nuovi.size}")
                val f = File(m, rel); val st = st(f) ?: continue
                val sj = JSONObject().put("dev", st.dev).put("ino", st.ino)
                try {
                    if (rel in g.occupati || esiste(drive, g.full(rel)) != null) { g.guarda(rel, sj, "new here, but that name is taken in the cloud: not sent"); continue }
                    val dir = drive.resolveDir(padre(g.full(rel)), create = true) ?: throw CloudException("Destination folder not found", retry = false)
                    when (val r = drive.upload(dir, nomeDi(rel), f.length(), { f.inputStream() }, {}, stop, f.lastModified())) {
                        is UploadResult.Done -> { g.occupati.add(rel); resa.fatti.nuovi++; if (r.finalName != nomeDi(rel)) g.guarda(rel, sj, "sent as «${r.finalName}»: that name appeared in the cloud meanwhile") }
                        is UploadResult.Skipped -> g.guarda(rel, sj, "new here, but that name is taken in the cloud: not sent")
                        is UploadResult.Failed -> if (r.retry) g.rotto = r.message else g.guarda(rel, sj, "not sent: ${r.message}")
                        UploadResult.Cancelled -> break
                    }
                } catch (e: Exception) { g.guaio(e, rel, sj, "not sent") }
            }
            if (!g.fermo()) for (d in p.nuoveCartelle) if (d !in rdirs) try { drive.resolveDir(g.full(d), create = true); resa.fatti.cartelle++ } catch (e: Exception) { g.rotto = e.message ?: "folder"; break }
            if (g.rotto.isNotEmpty() || stop()) {
                resa.errore = g.rotto.ifEmpty { "Stopped." }
                scrivi(gf, JSONObject().put("quando", System.currentTimeMillis() / 1000.0).put("esito", resa.json()).put("stato", "interrotto"))
                return resa
            }
            resa.segni = try { segna(rad) } catch (e: Exception) { e.message ?: "the mark could not be set" }
            dici("Checking the cloud…")
            val dopo = elenco(drive, rad) ?: return resa.also { it.errore = "The cloud folder can't be read back." }
            val vecchi = man.optJSONArray("da_guardare") ?: JSONArray()
            val visti = (0 until vecchi.length()).map { vecchi.getJSONObject(it).let { x -> x.optLong("dev") to x.optLong("ino") } }.toMutableSet()
            val tutti = JSONArray(); for (j in 0 until vecchi.length()) tutti.put(vecchi.get(j))
            for (x in resa.guarda) if (visti.add(x.optLong("dev") to x.optLong("ino"))) tutti.put(x)
            val nuova = JSONObject(man.toString())
            nuova.put("rientri", (man.optJSONArray("rientri") ?: JSONArray()).put(resa.fatti.json().put("quando", System.currentTimeMillis() / 1000.0)))
            if (fotografa(m, man.optString("remote"), rad, dopo.files, tutti, nuova) == null) resa.errore = "Sent, but the new snapshot could not be written here."
            scrivi(gf, JSONObject().put("quando", System.currentTimeMillis() / 1000.0).put("esito", resa.json()).put("stato", "fine"))
            return resa
        } catch (e: IOException) { resa.errore = WebDav.netMessage(e); return resa }
        catch (e: Exception) { resa.errore = e.message ?: "The cloud can't be reached."; return resa }
    }

    /** I file «To look at» di questa copia (anche quelli di giri prima). */
    fun daGuardare(m: File): List<JSONObject> = leggi(m)?.optJSONArray("da_guardare")?.let { a -> (0 until a.length()).map { a.getJSONObject(it) } } ?: emptyList()

    /** La copia qui si può togliere? null = sì (il cloud ha tutto); se no il motivo, in parole. */
    fun restaQui(m: File, resa: Resa?): String? {
        if (resa != null && resa.errore.isNotEmpty()) return "the cloud did not take everything."
        val man = leggi(m) ?: return "its snapshot can't be read."
        val g = (daGuardare(m).map { it.optLong("dev") to it.optLong("ino") } + (resa?.guarda ?: emptyList()).map { it.optLong("dev") to it.optLong("ino") }).toSet().size
        if (g > 0) return "$g file(s) to look at are only here."
        if (!piano(m, man).vuoto) return "some changes have not reached the cloud yet."
        return null
    }
}
