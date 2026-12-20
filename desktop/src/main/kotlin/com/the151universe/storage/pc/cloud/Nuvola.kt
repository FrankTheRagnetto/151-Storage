package com.the151universe.storage.pc

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

/**
 * Una cartella del cloud nel Sorter (tappa 2): `box.py` del Sorter Python riscritto passo per passo, con la sua
 * stessa strada (rclone) e i suoi stessi file — la copia in `the151-sorter/box/<remote>/…`, la fotografia
 * `.smistatore-box.json`, i giornali in `box-giornali/` — così un lavoro del cloud iniziato là continua qui.
 * Strada C: spostamenti e cestino salgono mentre si smista, dopo 15 s fermi; copie, date e nomi a
 * cartella finita, dopo l'elenco e il sì. Ogni gesto prima guarda che il file lassù sia ancora quello: se no
 * «To look at», mai sovrascritto, mai cancellato. Il cestino del cloud ha la forma di un altro programma.
 * il Sorter non c'è più; questo resta solo per i lavori del cloud rimasti a metà sul PC (cosa farne: l'utente).
 */
object Nuvola {
    const val MANIFEST = ".smistatore-box.json"
    private const val NOME_TRASH = "_trash"
    private val ESCLUDI = listOf("--exclude", ".*", "--exclude", ".*/**")
    private const val TOLL = 1.0
    private const val TRASH_PROPRIO = ".151-storage-trash"
    const val ATTESA_MS = 15_000L

    class Errore(msg: String) : Exception(msg)
    class Esito(val codice: Int, val out: ByteArray, val err: String)

    private fun dati() = File(System.getenv("XDG_DATA_HOME")?.takeIf { it.isNotBlank() } ?: (System.getProperty("user.home") + "/.local/share"), "the151-sorter")
    fun cartellaLocale(remote: String, rel: String) = File(dati(), "box/" + (remote.trimEnd(':', '/').replace('/', '_').trim('_').ifEmpty { "cloud" }) + "/" + rel.trim('/'))
    private fun giornali() = File(dati(), "box-giornali")

    fun unisci(remote: String, rel: String): String { val r = rel.trim('/'); return if (remote.endsWith(":")) remote + r else remote.trimEnd('/') + (if (r.isNotEmpty()) "/$r" else "") }

    @Volatile var ferma: () -> Boolean = { false }

    fun rc(args: List<String>, timeoutS: Long = 120, stdin: ByteArray? = null, fermabile: Boolean = false): Esito {
        val p = try { ProcessBuilder(listOf("rclone") + args).start() } catch (_: Exception) { throw Errore("rclone is not installed on this PC: the cloud can't be reached.") }
        if (stdin != null) p.outputStream.use { it.write(stdin) } else p.outputStream.close()
        var out = ByteArray(0); var err = ""
        val t1 = Thread { out = p.inputStream.readBytes() }.apply { start() }
        val t2 = Thread { err = p.errorStream.bufferedReader().readText() }.apply { start() }
        val fine = System.currentTimeMillis() + timeoutS * 1000
        while (!p.waitFor(200, TimeUnit.MILLISECONDS)) {
            val sola = fermabile || args.firstOrNull() in setOf("lsjson", "lsf", "lsd")
            if ((sola && ferma()) || System.currentTimeMillis() > fine) {
                p.destroyForcibly(); p.waitFor()
                if (sola && ferma()) return Esito(-9, ByteArray(0), "stopped: the window closed")
                throw Errore("The cloud did not answer in time.")
            }
        }
        t1.join(5000); t2.join(5000)
        return Esito(p.exitValue(), out, err)
    }
    private fun errore(r: Esito) = r.err.trim().lines().lastOrNull()?.takeIf { it.isNotBlank() } ?: "rclone exit ${r.codice}"

    /** `ModTime` di rclone («2024-07-03T22:00:00.123456789Z» o con fuso) in secondi. */
    fun tempo(s: String): Double { val t = OffsetDateTime.parse(s.trim()); return t.toEpochSecond() + t.nano / 1e9 }

    fun remoti(): List<String> = rc(listOf("listremotes"), 20).let { r -> if (r.codice != 0) throw Errore(errore(r)); String(r.out).lines().map { it.trim() }.filter { it.isNotEmpty() } }

    class Fb(val size: Long, val mtime: Double)

    /** Tutto quello che c'è sotto [rel] (file e cartelle, i nascosti no); null = la cartella non c'è. */
    fun elenco(remote: String, rel: String, canali: Int = 0): Pair<MutableMap<String, Fb>, Set<String>>? {
        val r = rc(listOf("lsjson", "-R", "--no-mimetype") + (if (canali > 0) listOf("--checkers", "$canali") else emptyList()) + ESCLUDI + unisci(remote, rel), 600)
        if (r.codice == 3) return null
        if (r.codice != 0) throw Errore(errore(r))
        val files = LinkedHashMap<String, Fb>(); val dirs = HashSet<String>()
        val a = JSONArray(String(r.out).ifBlank { "[]" })
        for (i in 0 until a.length()) { val e = a.getJSONObject(i); if (e.optBoolean("IsDir")) dirs.add(e.getString("Path")) else files[e.getString("Path")] = Fb(e.getLong("Size"), tempo(e.getString("ModTime"))) }
        return files to dirs
    }

    /** null = non c'è; size -1 = è una cartella. */
    fun esiste(remote: String, path: String): Fb? {
        val r = rc(listOf("lsjson", "--stat", "--no-mimetype", unisci(remote, path)), 60)
        if (r.codice != 0) { if (r.codice == 3 || "not found" in r.err) return null; throw Errore(errore(r)) }
        val e = try { JSONObject(String(r.out)) } catch (_: Exception) { JSONObject() }
        if (e.isEmpty || e.optBoolean("IsDir")) return Fb(-1, 0.0)
        return Fb(e.getLong("Size"), tempo(e.getString("ModTime")))
    }
    private fun cartellaLassu(remote: String, p: String) = esiste(remote, p)?.size == -1L

    fun sottocartelle(remote: String, rel: String): List<String> {
        val r = rc(listOf("lsjson", "--dirs-only", "--no-mimetype", "--no-modtime", unisci(remote, rel)), 60)
        if (r.codice != 0) throw Errore(errore(r))
        val a = JSONArray(String(r.out).ifBlank { "[]" })
        return (0 until a.length()).map { a.getJSONObject(it).getString("Name") }.filter { !it.startsWith(".") }.sortedBy { it.lowercase() }
    }

    // ------------------------------------------------------------------ la fotografia

    fun leggiManifest(m: File): JSONObject? = try {
        JSONObject(File(m, MANIFEST).readText()).takeIf { it.optInt("v") == 1 && it.has("file") }
    } catch (_: Exception) { null }
    fun delCloud(m: File) = leggiManifest(m) != null

    fun scrivi(f: File, o: JSONObject): Boolean = try { com.the151universe.storage.scriviAtomico(f, o.toString(1), nascosto = true); true } catch (_: Exception) { false }

    data class St(val ino: Long, val dev: Long, val size: Long, val mtime: Double) { val chiave get() = dev to ino }
    fun st(f: File): St? = try {
        val a = Files.readAttributes(f.toPath(), "unix:ino,dev,size,lastModifiedTime", LinkOption.NOFOLLOW_LINKS)
        St((a["ino"] as Number).toLong(), (a["dev"] as Number).toLong(), (a["size"] as Number).toLong(),
            (a["lastModifiedTime"] as java.nio.file.attribute.FileTime).to(TimeUnit.NANOSECONDS) / 1e9)
    } catch (_: Exception) { null }

    /** (vivi, cartelle, nel cestino interno): stessa camminata di `_locali`. */
    fun locali(m: File): Triple<Map<String, St>, Set<String>, Map<String, St>> {
        val vivi = LinkedHashMap<String, St>(); val cest = LinkedHashMap<String, St>(); val dirs = HashSet<String>()
        fun giu(d: File, rel: String) {
            val nelTrash = rel == NOME_TRASH || rel.startsWith("$NOME_TRASH/")
            if (rel.isNotEmpty() && !nelTrash) dirs.add(rel)
            val l = d.listFiles() ?: return
            for (f in l.filter { !it.name.startsWith(".") && !Files.isDirectory(it.toPath(), LinkOption.NOFOLLOW_LINKS) }) {
                val s = st(f) ?: continue; val r = if (rel.isEmpty()) f.name else "$rel/${f.name}"
                (if (nelTrash) cest else vivi)[r] = s
            }
            for (s in l.filter { !it.name.startsWith(".") && Files.isDirectory(it.toPath(), LinkOption.NOFOLLOW_LINKS) }.sortedBy { it.name }) giu(s, if (rel.isEmpty()) s.name else "$rel/${s.name}")
        }
        giu(m, "")
        return Triple(vivi, dirs, cest)
    }

    private fun voce(s: St, box: Double) = JSONObject().put("ino", s.ino).put("dev", s.dev).put("size", s.size).put("mt_loc", s.mtime).put("mt_box", box)

    fun fotografa(m: File, remote: String, rel: String, box: Map<String, Fb>, daGuardare: JSONArray? = null, vecchia: JSONObject? = null): JSONObject? {
        val (vivi, dirs, _) = locali(m)
        val file = JSONObject(); val prima = vecchia?.optJSONObject("file") ?: JSONObject()
        for ((r, s) in vivi) {
            val b = box[r] ?: continue; if (b.size != s.size) continue
            val v = voce(s, b.mtime)
            if (Math.abs(b.mtime - s.mtime) > TOLL && prima.has(r)) v.put("mt_loc", prima.getJSONObject(r).getDouble("mt_loc"))
            file.put(r, v)
        }
        val cartelle = JSONObject(); for (d in dirs) st(File(m, d))?.let { cartelle.put(d, it.ino) }
        val o = JSONObject().put("v", 1).put("remote", remote).put("radice", rel.trim('/')).put("nome", m.name).put("quando", System.currentTimeMillis() / 1000.0)
            .put("file", file).put("cartelle", cartelle).put("da_guardare", daGuardare ?: JSONArray())
            .put("rientri", vecchia?.optJSONArray("rientri") ?: JSONArray()).put("cestinati", vecchia?.optJSONArray("cestinati") ?: JSONArray())
            .put("sottofondo", vecchia?.optJSONObject("sottofondo") ?: JSONObject())
        return if (scrivi(File(m, MANIFEST), o)) o else null
    }

    private fun peso(d: File): Long = d.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    /** Scende sul PC; "" = pronta (anche se c'era già, intera). Si ferma e riprende: ciò che è arrivato resta. */
    fun scarica(remote: String, rel: String, dest: File, avanti: (Long, Long) -> Unit = { _, _ -> }, stop: () -> Boolean = { false }): String {
        if (leggiManifest(dest) != null) return ""
        if (File(dest, ".smistatore.json").exists()) return "There is already a sorting job in that copy, but not a finished download: open it as a normal folder, or move it away first."
        val box = elenco(remote, rel) ?: return "That folder is not in the cloud any more."
        val tot = box.first.values.sumOf { it.size }
        var p = dest; while (!p.exists() && p.parentFile != null) p = p.parentFile
        if (p.usableSpace < tot + 512L * 1024 * 1024) return "Not enough room on this PC: it needs ${com.the151universe.storage.Scritte.misura(tot)} plus a little."
        dest.mkdirs()
        val proc = try { ProcessBuilder(listOf("rclone", "copy") + ESCLUDI + listOf("--transfers", "3", "--checkers", "3", "--retries", "3", unisci(remote, rel), dest.path))
            .redirectOutput(ProcessBuilder.Redirect.DISCARD).start() } catch (_: Exception) { return "rclone is not installed on this PC: the cloud can't be reached." }
        var err = ""; val t = Thread { err = proc.errorStream.bufferedReader().readText() }.apply { start() }
        while (!proc.waitFor(500, TimeUnit.MILLISECONDS)) {
            if (stop()) { proc.destroy(); if (!proc.waitFor(10, TimeUnit.SECONDS)) proc.destroyForcibly(); return "Stopped. What already arrived stays; open it again to go on." }
            avanti(peso(dest), tot)
        }
        t.join(5000)
        if (proc.exitValue() != 0) return "The download did not finish: " + (err.trim().lines().lastOrNull()?.takeIf { it.isNotBlank() } ?: "exit ${proc.exitValue()}") + ". Open it again to go on."
        val mancano = box.first.filter { (r, f) -> val s = st(File(dest, r)); s == null || s.size != f.size || Math.abs(s.mtime - f.mtime) > TOLL }.keys
        if (mancano.isNotEmpty()) return "${mancano.size} file(s) did not arrive whole (e.g. ${mancano.first()}). Open it again to go on."
        avanti(tot, tot)
        return if (fotografa(dest, remote, rel, box.first) == null) "The copy is here, but its snapshot could not be written." else ""
    }

    // ------------------------------------------------------------------ il piano: cosa è cambiato sul PC

    private fun fuoriMadre(m: File): Set<Pair<Long, Long>> {
        val out = HashSet<Pair<Long, Long>>()
        val st = try { JSONObject(File(m, ".smistatore.json").readText()) } catch (_: Exception) { return out }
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

    fun radiceAttuale(m: File, man: JSONObject): String {
        val rad = man.getString("radice")
        if (m.name == man.optString("nome")) return rad
        val padre = if ('/' in rad) rad.substringBeforeLast('/') else ""
        return (if (padre.isNotEmpty()) "$padre/" else "") + m.name
    }

    class Piano(val radicePrima: String, val radice: String, val sposta: MutableList<JSONObject>, val date: List<JSONObject>, val butta: List<JSONObject>,
                val nuovi: List<String>, val guarda: MutableList<JSONObject>, val ripristina: List<JSONObject>, val rinominate: List<Pair<String, String>>,
                val vecchieCartelle: List<String>, val nuoveCartelle: List<String>, val nelTrash: Int) {
        val vuoto get() = sposta.isEmpty() && date.isEmpty() && butta.isEmpty() && nuovi.isEmpty() && ripristina.isEmpty() && radice == radicePrima && nuoveCartelle.isEmpty() && vecchieCartelle.isEmpty()
    }

    private fun r3(x: Double) = Math.round(x * 1000) / 1000.0
    private fun nomeDi(r: String) = r.substringAfterLast('/')
    private fun gu(rel: String, dev: Long, ino: Long, perche: String) = JSONObject().put("rel", rel).put("dev", dev).put("ino", ino).put("perche", perche)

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
            if (st.size != s.getLong("size")) { guarda.add(gu(lr, k.first, k.second, "its content changed on this PC")); continue }
            if (lr != r) sposta.add(JSONObject().put("da", r).put("a", lr).put("s", s))
            if (Math.abs(st.mtime - s.getDouble("mt_loc")) > 0.001) date.add(JSONObject().put("rel", lr).put("mtime", st.mtime).put("s", s))
        }
        val liberi = HashMap<Triple<String, Long, Double>, MutableList<String>>()
        for ((r, st) in vivi) if (r !in presi && st.chiave !in sospesi) liberi.getOrPut(Triple(nomeDi(r), st.size, r3(st.mtime))) { ArrayList() }.add(r)
        for ((r, s) in mancanti) {
            val cand = liberi[Triple(nomeDi(r), s.getLong("size"), r3(s.getDouble("mt_loc")))] ?: mutableListOf()
            if (cand.size == 1) { val lr = cand.removeAt(0); presi.add(lr); if (lr != r) sposta.add(JSONObject().put("da", r).put("a", lr).put("s", s)) }
            else if ((s.getLong("dev") to s.getLong("ino")) in fuori) guarda.add(gu(r, s.getLong("dev"), s.getLong("ino"), "moved to a folder on this PC outside the copy: left in the cloud as it is"))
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
        val cartIno = dirs.mapNotNull { d -> st(File(m, d))?.let { it.ino to d } }.toMap()
        val mc = man.optJSONObject("cartelle") ?: JSONObject()
        val rinominate = mc.keys().asSequence().mapNotNull { d -> cartIno[mc.getLong(d)]?.takeIf { it != d }?.let { d to it } }.toList()
        val vecchie = mc.keys().asSequence().filter { it !in dirs }.toList()
        val nuoveC = dirs.filter { !mc.has(it) }.sorted()
        return Piano(man.getString("radice"), radiceAttuale(m, man), sposta, date, butta, nuovi.sorted(), guarda, rip, rinominate, vecchie, nuoveC, nelTrash.size)
    }

    fun riassunto(p: Piano) = listOfNotNull(
        "folder renamed".takeIf { p.radice != p.radicePrima },
        p.sposta.size.takeIf { it > 0 }?.let { "$it moved or renamed" }, p.date.size.takeIf { it > 0 }?.let { "$it new date" },
        p.butta.size.takeIf { it > 0 }?.let { "$it to the trash" }, p.ripristina.size.takeIf { it > 0 }?.let { "$it back from the trash" },
        p.nuovi.size.takeIf { it > 0 }?.let { "$it copied / new" },
    ).joinToString(", ").ifEmpty { "nothing changed" }

    fun elencoPiano(p: Piano, quanti: Int = 400): List<Pair<String, List<String>>> {
        fun t(r: List<String>) = if (r.size <= quanti) r else r.take(quanti) + "…and ${r.size - quanti} more"
        return listOfNotNull(
            ("Folder renamed" to listOf("${p.radicePrima}  →  ${p.radice}")).takeIf { p.radice != p.radicePrima },
            ("Moved or renamed (${p.sposta.size})" to t(p.sposta.sortedBy { it.getString("a") }.map { "${it.getString("da")}  →  ${it.getString("a")}" })).takeIf { p.sposta.isNotEmpty() },
            ("Copied — new in the cloud (${p.nuovi.size})" to t(p.nuovi)).takeIf { p.nuovi.isNotEmpty() },
            ("To the cloud's trash (${p.butta.size})" to t(p.butta.map { it.getString("rel") }.sorted())).takeIf { p.butta.isNotEmpty() },
            ("Back from the cloud's trash (${p.ripristina.size})" to t(p.ripristina.map { it.getString("rel") }.sorted())).takeIf { p.ripristina.isNotEmpty() },
            ("New date (${p.date.size})" to t(p.date.map { it.getString("rel") }.sorted())).takeIf { p.date.isNotEmpty() },
            ("Stays only on this PC (${p.guarda.size})" to t(p.guarda.map { "${it.getString("rel")} — ${it.getString("perche")}" })).takeIf { p.guarda.isNotEmpty() },
        )
    }

    // ------------------------------------------------------------------ il cestino e i segni del cloud

    private fun idCestino(): String {
        val cifre = "0123456789abcdefghijklmnopqrstuvwxyz"
        return java.lang.Long.toString(System.currentTimeMillis(), 36) + "-" + (1..6).map { cifre.random() }.joinToString("")
    }
    private fun iso(ms: Long) = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC).format(Instant.ofEpochMilli(ms))

    fun cestinoDelCloud(remote: String): Pair<String, String> {
        val pre = if (cartellaLassu(remote, "active")) "active/" else ""
        return if (cartellaLassu(remote, "$pre.trash") || cartellaLassu(remote, "$pre.151-index")) "$pre.trash" to pre else TRASH_PROPRIO to ""
    }

    /** (errore, voce): il file in `<cestino>/<id>/` con la sua scheda `meta.json`; scheda non scritta = il file torna dov'era. */
    fun nelCestino(remote: String, full: String, size: Long, trash: Pair<String, String>): Pair<String, String> {
        val (d, pre) = trash; val tid = idCestino(); val nome = full.substringAfterLast('/'); val voce = "$d/$tid"
        val r = rc(listOf("moveto", unisci(remote, full), unisci(remote, "$voce/$nome")))
        if (r.codice != 0) return errore(r) to ""
        val meta = JSONObject().put("id", tid).put("origRel", if (full.startsWith(pre)) full.substring(pre.length) else full).put("name", nome)
            .put("type", "file").put("size", maxOf(size, 0)).put("deletedAt", iso(System.currentTimeMillis())).toString().toByteArray()
        var ult = r
        repeat(2) { ult = rc(listOf("rcat", unisci(remote, "$voce/meta.json")), stdin = meta); if (ult.codice == 0) return "" to voce }
        rc(listOf("moveto", unisci(remote, "$voce/$nome"), unisci(remote, full))); rc(listOf("rmdir", unisci(remote, voce)))
        return "its trash card could not be written: " + errore(ult) to ""
    }

    private fun giornale(m: File, voce: JSONObject): File? {
        val d = giornali(); if (!d.isDirectory && !d.mkdirs()) return null
        val f = File(d, "${m.name}-${java.text.SimpleDateFormat("yyyyMMdd-HHmmss").format(java.util.Date())}-${ProcessHandle.current().pid()}.json")
        return if (scrivi(f, voce)) f else null
    }

    private fun uguale(b: Fb?, s: JSONObject) = b != null && b.size == s.getLong("size") && Math.abs(b.mtime - s.getDouble("mt_box")) <= TOLL

    class Fatto { var spostati = 0; var date = 0; var cestino = 0; var nuovi = 0; var ripristinati = 0; var cartella = false
        fun json() = JSONObject().put("spostati", spostati).put("date", date).put("cestino", cestino).put("nuovi", nuovi).put("ripristinati", ripristinati).put("cartella", cartella) }
    class Resa { var errore = ""; val guarda = ArrayList<JSONObject>(); var segni = ""; val fatti = Fatto()
        fun json() = JSONObject().put("errore", errore).put("guarda", JSONArray(guarda)).put("segni", segni).put("fatti", fatti.json()) }

    /** Un giro sul cloud (`_Giro`): ogni gesto guarda prima che il file lassù sia quello della fotografia. */
    private class Giro(val m: File, val man: JSONObject, val files: MutableMap<String, Fb>, val rad: String, val resa: Resa, val sottofondo: Boolean) {
        val remote: String = man.getString("remote")
        val occupati = HashSet(files.keys)
        var rotto = ""
        private var trash: Pair<String, String>? = null
        fun full(r: String) = if (rad.isNotEmpty()) "$rad/$r" else r
        val mf: JSONObject get() = man.getJSONObject("file")
        fun salva(): Boolean { if (scrivi(File(m, MANIFEST), man)) return true; rotto = "The snapshot on this PC could not be written."; return false }
        fun conta(k: String) {
            when (k) { "spostati" -> resa.fatti.spostati++; "cestino" -> resa.fatti.cestino++; "ripristinati" -> resa.fatti.ripristinati++ }
            if (sottofondo) { val s = man.optJSONObject("sottofondo") ?: JSONObject().also { man.put("sottofondo", it) }; s.put(k, s.optInt(k) + 1) }
        }
        fun guarda(rel: String, s: JSONObject, perche: String) {
            val x = gu(rel, s.optLong("dev"), s.optLong("ino"), perche); resa.guarda.add(x)
            (man.optJSONArray("da_guardare") ?: JSONArray().also { man.put("da_guardare", it) }).put(x); salva()
        }
        fun trash() = trash ?: cestinoDelCloud(remote).also { trash = it }
        fun cest() = man.optJSONArray("cestinati") ?: JSONArray().also { man.put("cestinati", it) }

        fun butta(lista: List<JSONObject>, dici: (String) -> Unit, stop: () -> Boolean) {
            for ((i, b) in lista.withIndex()) {
                if (rotto.isNotEmpty() || stop()) return
                dici("To the trash ${i + 1}/${lista.size}")
                val s = b.getJSONObject("s"); val rel = b.getString("rel")
                val cur = files[rel]
                if (cur == null) { mf.remove(rel); salva(); continue }
                if (!uguale(cur, s)) { guarda(rel, s, "deleted here, but changed in the cloud meanwhile: kept in the cloud"); continue }
                val (e, voce) = nelCestino(remote, full(rel), cur.size, trash())
                if (e.isNotEmpty()) { if (sottofondo) { rotto = e; return }; guarda(rel, s, "could not go to the trash: $e"); continue }
                occupati.remove(rel); files.remove(rel); mf.remove(rel)
                cest().put(JSONObject(s.toString()).put("rel", rel).put("id", voce.substringAfterLast('/')).put("voce", voce).put("nome", rel.substringAfterLast('/')))
                conta("cestino"); if (!salva()) return
            }
        }

        /**
         * le date nuove salgono SUBITO (prima solo col FINISHED, e intanto le altre viste e il telefono vedevano la
         * vecchia). Si tocca solo l'orologio del file lassù (rclone touch), mai un byte; il file deve essere quello della
         * fotografia, se no si guarda. Dopo gli spostamenti: il nome lassù è quello della fotografia di adesso.
         */
        fun date(lista: List<JSONObject>, dici: (String) -> Unit, stop: () -> Boolean) {
            for (d in lista) {
                if (rotto.isNotEmpty() || stop()) return
                val s = d.getJSONObject("s")
                val r = mf.keys().asSequence().firstOrNull { mf.optJSONObject(it) === s } ?: continue
                if (!uguale(files[r], s)) { guarda(r, s, "changed in the cloud meanwhile: its new date was not set"); continue }
                val mt = d.getDouble("mtime")
                dici("Date of $r")
                val t = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss").withZone(ZoneOffset.UTC).format(Instant.ofEpochMilli((mt * 1000).toLong()))
                val x = rc(listOf("touch", "--no-create", "-t", t, unisci(remote, full(r))))
                val dopo = esiste(remote, full(r))
                if (x.codice == 0 && dopo != null && dopo.size == s.getLong("size")) {
                    s.put("mt_loc", mt).put("mt_box", dopo.mtime); files[r] = dopo; resa.fatti.date++; conta("date"); if (!salva()) return
                } else if (sottofondo && x.codice != 0) { rotto = errore(x); return }
                else guarda(r, s, "its new date could not be set in the cloud" + if (x.codice != 0) ": " + errore(x) else "")
            }
        }

        fun sposta(lista: List<JSONObject>, dici: (String) -> Unit, stop: () -> Boolean) {
            val restano = lista.toMutableList()
            for (mv in lista) {
                val da = mv.getString("da"); val a = mv.getString("a"); val s = mv.getJSONObject("s")
                val cur = files[da]; val arr = files[a]
                if (cur == null && arr != null && arr.size == s.getLong("size") && Math.abs(arr.mtime - s.getDouble("mt_box")) <= TOLL) {
                    restano.remove(mv); mf.put(a, mf.remove(da) ?: s); salva(); continue
                }
                if (cur == null || !uguale(cur, s)) { guarda(a, s, "moved here, but moved, deleted or changed in the cloud meanwhile: left there as it is"); restano.remove(mv) }
            }
            while (restano.isNotEmpty()) {
                var qualcosa = false
                for (mv in restano.toList()) {
                    if (rotto.isNotEmpty() || stop()) return
                    val da = mv.getString("da"); val a = mv.getString("a"); val s = mv.getJSONObject("s")
                    if (a in occupati) continue
                    dici("Moving $a")
                    val r = rc(listOf("moveto", "--ignore-existing", unisci(remote, full(da)), unisci(remote, full(a))))
                    val dopo = esiste(remote, full(a))
                    restano.remove(mv); qualcosa = true
                    if (r.codice == 0 && dopo != null && dopo.size == s.getLong("size") && esiste(remote, full(da)) == null) {
                        occupati.remove(da); occupati.add(a); files[a] = files.remove(da) ?: dopo; mf.put(a, mf.remove(da) ?: s)
                        conta("spostati"); if (!salva()) return
                    } else if (sottofondo && r.codice != 0 && esiste(remote, full(da)) != null) { rotto = errore(r); return }
                    else guarda(a, s, "could not be moved in the cloud" + if (r.codice != 0) ": " + errore(r) else "")
                }
                if (!qualcosa) { for (mv in restano) guarda(mv.getString("a"), mv.getJSONObject("s"), "its name is taken in the cloud: left where it was"); break }
            }
        }

        fun ripristina(lista: List<JSONObject>, dici: (String) -> Unit, stop: () -> Boolean) {
            for ((i, x) in lista.withIndex()) {
                if (rotto.isNotEmpty() || stop()) return
                dici("Back from the trash ${i + 1}/${lista.size}")
                val c = x.getJSONObject("c"); val rel = x.getString("rel")
                val st = st(File(m, rel)) ?: continue
                val dentro = esiste(remote, "${c.getString("voce")}/${c.getString("nome")}")
                fun togli() { val n = JSONArray(); val v = cest(); for (j in 0 until v.length()) v.getJSONObject(j).let { if (it.getString("id") != c.getString("id")) n.put(it) }; man.put("cestinati", n) }
                if (dentro == null || dentro.size != c.getLong("size")) { togli(); salva(); continue }
                val sj = JSONObject().put("dev", st.dev).put("ino", st.ino)
                if (rel in occupati || esiste(remote, full(rel)) != null) { guarda(rel, sj, "put back here, but its place in the cloud is taken: it stays in the cloud's trash"); continue }
                val r = rc(listOf("moveto", "--ignore-existing", unisci(remote, "${c.getString("voce")}/${c.getString("nome")}"), unisci(remote, full(rel))))
                val dopo = esiste(remote, full(rel))
                if (r.codice != 0 || dopo == null || dopo.size != c.getLong("size")) {
                    if (sottofondo) { rotto = errore(r).ifEmpty { "could not take it back" }; return }
                    guarda(rel, sj, "could not be taken back from the cloud's trash: " + errore(r)); continue
                }
                rc(listOf("deletefile", unisci(remote, "${c.getString("voce")}/meta.json"))); rc(listOf("rmdir", unisci(remote, c.getString("voce"))))
                occupati.add(rel); files[rel] = dopo; togli()
                mf.put(rel, voce(st, dopo.mtime)); conta("ripristinati"); if (!salva()) return
            }
        }
    }

    /**
     * Il giro in sottofondo: solo spostamenti, cestino e ripresi dal cestino, e solo i gesti ancora uguali dopo [attesaMs]
     * fermi (un Ctrl+Z veloce non arriva mai al cloud). Giornale prima; rete giù = si riprova.
     */
    fun sottofondo(m: File, stop: () -> Boolean = { false }, dici: (String) -> Unit = {}, attesaMs: Long = ATTESA_MS, sveglia: () -> Boolean = { false }): Resa {
        val resa = Resa()
        ferma = stop
        try {
            var man = leggiManifest(m) ?: return resa.also { it.errore = "This folder did not come from the cloud." }
            val p1 = piano(m, man)
            if (p1.sposta.isEmpty() && p1.butta.isEmpty() && p1.ripristina.isEmpty() && p1.date.isEmpty()) return resa
            val fine = System.currentTimeMillis() + attesaMs
            // [sveglia]: qualcosa è cambiato lassù, prima si guarda in giù; la calma riparte al giro dopo
            while (System.currentTimeMillis() < fine) { if (stop() || sveglia()) return resa; Thread.sleep(minOf(200, maxOf(0, fine - System.currentTimeMillis()))) }
            man = leggiManifest(m) ?: return resa.also { it.errore = "The snapshot can't be read." }
            val p = piano(m, man)
            val s1 = p1.sposta.map { it.getString("da") to it.getString("a") }.toSet(); val b1 = p1.butta.map { it.getString("rel") }.toSet()
            val r1 = p1.ripristina.map { it.getString("rel") to it.getJSONObject("c").getString("id") }.toSet()
            val sposta = p.sposta.filter { (it.getString("da") to it.getString("a")) in s1 }
            val butta = p.butta.filter { it.getString("rel") in b1 }
            val rip = p.ripristina.filter { (it.getString("rel") to it.getJSONObject("c").getString("id")) in r1 }
            val d1 = p1.date.map { it.getString("rel") to it.getDouble("mtime") }.toSet()
            val date = p.date.filter { (it.getString("rel") to it.getDouble("mtime")) in d1 }
            if (sposta.isEmpty() && butta.isEmpty() && rip.isEmpty() && date.isEmpty()) return resa
            val rad = p.radicePrima
            val box = elenco(man.getString("remote"), rad) ?: return resa.also { it.errore = "The cloud can't be reached now: it will try again." }
            val gf = giornale(m, JSONObject().put("quando", System.currentTimeMillis() / 1000.0).put("remote", man.getString("remote")).put("sottofondo", true)
                .put("sposta", JSONArray(sposta)).put("butta", JSONArray(butta)).put("ripristina", JSONArray(rip)).put("date", JSONArray(date)).put("stato", "inizio"))
                ?: return resa.also { it.errore = "The journal could not be written on this PC, so the cloud was not touched." }
            val g = Giro(m, man, box.first, rad, resa, true)
            g.butta(butta, dici, stop); g.sposta(sposta, dici, stop); g.ripristina(rip, dici, stop); g.date(date, dici, stop)
            if (g.rotto.isNotEmpty()) resa.errore = g.rotto
            scrivi(gf, JSONObject().put("quando", System.currentTimeMillis() / 1000.0).put("remote", man.getString("remote")).put("sottofondo", true).put("esito", resa.json()).put("stato", "fine"))
            return resa
        } catch (e: Errore) { resa.errore = e.message ?: "cloud"; return resa }
        finally { ferma = { false } }
    }

    class Giu { var tolti = 0; var spostati = 0; var arrivati = 0; var date = 0; var errore = ""
        val niente get() = tolti + spostati + arrivati + date == 0 }

    /**
     * #x9rm, l'altra metà del filo: ciò che è cambiato LASSÙ fuori dal Sorter (cancellato, spostato o aggiunto da un'altra
     * parte di Storage, dal telefono, sul cloud) scende nella copia sul PC, così il Sorter non mostra foto che non ci
     * sono più. Si tocca solo un file che qui è ancora com'era nella fotografia e che il Sorter non ha in mano
     * (nessun gesto in attesa): sparito lassù = la copia di qui nel cestino del sistema (si riprende); spostato dentro
     * la cartella (stessa misura e data, uno solo) = spostato anche qui; nuovo lassù = scende (.part, misura, poi il nome).
     * Due canali soli per il cloud (tetto di 10 collegamenti per account).
     */
    fun giu(m: File, stop: () -> Boolean = { false }): Giu {
        val g = Giu()
        ferma = stop
        try {
            val man = leggiManifest(m) ?: return g
            val p = piano(m, man)
            if (p.radice != p.radicePrima) return g   // cartella rinominata qui: ci pensa il ritorno a cartella finita
            val remote = man.getString("remote"); val rad = p.radicePrima
            val box = elenco(remote, rad, canali = 2) ?: return g.also { it.errore = "«$rad» is not in the cloud any more." }
            if (stop()) return g
            val files = box.first
            val inGioco = HashSet<String>()
            p.sposta.forEach { inGioco.add(it.getString("da")); inGioco.add(it.getString("a")) }
            p.butta.forEach { inGioco.add(it.getString("rel")) }
            (p.guarda + p.ripristina).forEach { inGioco.add(it.getString("rel")) }
            inGioco.addAll(p.nuovi)
            val dg = man.optJSONArray("da_guardare") ?: JSONArray()
            val sospesi = (0 until dg.length()).map { dg.getJSONObject(it).let { x -> x.optLong("dev") to x.optLong("ino") } }.toSet()
            val vivi = locali(m).first
            val mf = man.getJSONObject("file")
            val liberi = files.filter { (r, _) -> !mf.has(r) && r !in inGioco && !File(m, r).exists() }.toMutableMap()
            fun salva() = scrivi(File(m, MANIFEST), man)
            for (r in mf.keys().asSequence().toList().filter { it !in files && it !in inGioco }) {
                if (stop()) return g
                val s = mf.getJSONObject(r); val st = vivi[r] ?: continue
                if (st.chiave in sospesi || st.chiave != (s.getLong("dev") to s.getLong("ino")) || st.size != s.getLong("size")
                    || Math.abs(st.mtime - s.getDouble("mt_loc")) > TOLL) continue   // toccato qui: lo decide chi smista
                val qui = File(m, r)
                val dove = liberi.filter { (_, b) -> b.size == s.getLong("size") && Math.abs(b.mtime - s.getDouble("mt_box")) <= TOLL }.keys
                val a = dove.singleOrNull { nomeDi(it) == nomeDi(r) } ?: dove.singleOrNull()
                try {
                    if (a != null && !File(m, a).exists()) {
                        File(m, a).parentFile.mkdirs()
                        Files.move(qui.toPath(), File(m, a).toPath(), java.nio.file.StandardCopyOption.ATOMIC_MOVE)
                        mf.put(a, mf.remove(r)); liberi.remove(a); g.spostati++
                    } else {
                        com.the151universe.storage.sort.nelCestinoDelSistema(qui)
                        mf.remove(r); g.tolti++
                    }
                } catch (_: Exception) { continue }
                if (!salva()) return g.also { it.errore = "The snapshot on this PC could not be written." }
            }
            // solo la DATA è cambiata lassù (Fix date da un'altra vista o dal telefono) e qui il file è com'era: scende
            for ((r, b) in files) {
                if (stop()) return g
                if (r in inGioco || !mf.has(r)) continue
                val s = mf.getJSONObject(r); val st = vivi[r] ?: continue
                if (st.chiave in sospesi || st.chiave != (s.getLong("dev") to s.getLong("ino")) || st.size != s.getLong("size") || b.size != s.getLong("size")
                    || Math.abs(st.mtime - s.getDouble("mt_loc")) > TOLL || Math.abs(b.mtime - s.getDouble("mt_box")) <= TOLL) continue
                val qui = File(m, r)
                if (!qui.setLastModified((b.mtime * 1000).toLong())) continue
                val ora = st(qui) ?: continue
                s.put("mt_loc", ora.mtime).put("mt_box", b.mtime); g.date++
                com.the151universe.storage.sort.Date.dimentica(qui)
                if (!salva()) return g.also { it.errore = "The snapshot on this PC could not be written." }
            }
            for ((r, b) in liberi) {
                if (stop()) return g
                val dest = File(m, r); if (dest.exists()) continue
                if (!dest.parentFile.isDirectory && !dest.parentFile.mkdirs()) continue
                val part = File(dest.parentFile, ".${dest.name}.${ProcessHandle.current().pid()}.part")
                val e = rc(listOf("copyto", unisci(remote, if (rad.isNotEmpty()) "$rad/$r" else r), part.path), 3600, fermabile = true)
                val sp = st(part)
                if (e.codice != 0 || sp == null || sp.size != b.size || dest.exists()) { part.delete(); continue }
                Files.move(part.toPath(), dest.toPath(), java.nio.file.StandardCopyOption.ATOMIC_MOVE)
                val sd = st(dest) ?: continue
                mf.put(r, voce(sd, b.mtime)); g.arrivati++
                if (!salva()) return g.also { it.errore = "The snapshot on this PC could not be written." }
            }
        } catch (e: Errore) { g.errore = e.message ?: "cloud" }
        catch (e: Exception) { g.errore = e.message ?: "cloud" }
        finally { ferma = { false } }
        return g
    }

    /** Il ritorno a cartella finita (`rientra`): radice, cestino, spostamenti, ripresi, date, nuovi, cartelle, segni, nuova fotografia. */
    fun rientra(m: File, finito: Boolean, dici: (String) -> Unit = {}): Resa {
        val resa = Resa()
        try {
            val man = leggiManifest(m) ?: return resa.also { it.errore = "This folder did not come from the cloud." }
            val remote = man.getString("remote")
            val p = piano(m, man)
            resa.guarda.addAll(p.guarda)
            dici("Looking at the cloud…")
            var radPrima = p.radicePrima
            var box = elenco(remote, radPrima)
            if (box == null) {
                if (p.radice != radPrima && elenco(remote, p.radice) != null) { box = elenco(remote, p.radice); radPrima = p.radice }
                else return resa.also { it.errore = "«$radPrima» is not in the cloud any more: nothing was sent." }
            }
            val (files, rdirs) = box!!
            val gf = giornale(m, JSONObject().put("quando", System.currentTimeMillis() / 1000.0).put("remote", remote).put("riassunto", riassunto(p)).put("stato", "inizio"))
                ?: return resa.also { it.errore = "The journal could not be written on this PC, so the cloud was not touched." }
            var rad = radPrima
            if (p.radice != rad) {
                dici("Renaming the folder in the cloud…")
                if (esiste(remote, p.radice) != null) return resa.also { it.errore = "«${p.radice}» already exists in the cloud: nothing was sent. Rename the folder differently." }
                val r = rc(listOf("move", "--delete-empty-src-dirs", unisci(remote, rad), unisci(remote, p.radice)), 600)
                if (r.codice == 0) rc(listOf("rmdir", unisci(remote, rad)))
                if (r.codice != 0 || elenco(remote, p.radice) == null) return resa.also { it.errore = "The folder could not be renamed in the cloud: " + errore(r) }
                resa.fatti.cartella = true; rad = p.radice; man.put("radice", rad).put("nome", m.name)
            }
            val g = Giro(m, man, files, rad, resa, false)
            val nessuno = { false }
            g.butta(p.butta, dici, nessuno); g.sposta(p.sposta, dici, nessuno); g.ripristina(p.ripristina, dici, nessuno)
            val sospesi = resa.guarda.map { it.optLong("dev") to it.optLong("ino") }.toSet()
            for ((i, d) in p.date.withIndex()) {
                val s = d.getJSONObject("s"); if ((s.getLong("dev") to s.getLong("ino")) in sospesi) continue
                dici("Dates ${i + 1}/${p.date.size}")
                val rel = d.getString("rel"); val cur = esiste(remote, g.full(rel))
                if (cur == null || cur.size != s.getLong("size")) { g.guarda(rel, s, "its new date could not be set in the cloud"); continue }
                val t = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss").withZone(ZoneOffset.UTC).format(Instant.ofEpochMilli((d.getDouble("mtime") * 1000).toLong()))
                val r = rc(listOf("touch", "--no-create", "-t", t, unisci(remote, g.full(rel))))
                if (r.codice == 0) resa.fatti.date++ else g.guarda(rel, s, "its new date could not be set: " + errore(r))
            }
            for ((i, rel) in p.nuovi.withIndex()) {
                dici("New files ${i + 1}/${p.nuovi.size}")
                val st = st(File(m, rel)) ?: continue
                if (rel in g.occupati || esiste(remote, g.full(rel)) != null) { resa.guarda.add(gu(rel, st.dev, st.ino, "new here, but that name is taken in the cloud: not sent")); continue }
                val r = rc(listOf("copyto", "--ignore-existing", File(m, rel).path, unisci(remote, g.full(rel))), 3600)
                val dopo = esiste(remote, g.full(rel))
                if (r.codice == 0 && dopo != null && dopo.size == st.size) { g.occupati.add(rel); resa.fatti.nuovi++ }
            }
            for (d in p.nuoveCartelle) if (d !in rdirs) rc(listOf("mkdir", unisci(remote, g.full(d))))
            for (d in p.vecchieCartelle.sortedByDescending { it.count { c -> c == '/' } }) rc(listOf("rmdir", unisci(remote, g.full(d))))
            // niente più segni a mano («Sorted»): il colore della cartella lo dà il lavoro (verde/blu/oro)
            dici("Checking the cloud…")
            val dopo = elenco(remote, rad) ?: return resa.also { it.errore = "The cloud folder can't be read back." }
            val vecchi = man.optJSONArray("da_guardare") ?: JSONArray()
            val visti = (0 until vecchi.length()).map { vecchi.getJSONObject(it).let { x -> x.optLong("dev") to x.optLong("ino") } }.toSet()
            val tutti = JSONArray(); for (j in 0 until vecchi.length()) tutti.put(vecchi.get(j))
            for (x in resa.guarda) if ((x.optLong("dev") to x.optLong("ino")) !in visti) tutti.put(x)
            val nuova = JSONObject(man.toString())
            nuova.put("rientri", (man.optJSONArray("rientri") ?: JSONArray()).put(resa.fatti.json().put("quando", System.currentTimeMillis() / 1000.0).put("giornale", gf.path)))
            if (fotografa(m, remote, rad, dopo.first, tutti, nuova) == null) resa.errore = "Sent, but the new snapshot could not be written on this PC."
            scrivi(gf, JSONObject().put("quando", System.currentTimeMillis() / 1000.0).put("remote", remote).put("riassunto", riassunto(p)).put("esito", resa.json()).put("stato", "fine"))
            return resa
        } catch (e: Errore) { resa.errore = e.message ?: "cloud"; return resa }
    }
}
