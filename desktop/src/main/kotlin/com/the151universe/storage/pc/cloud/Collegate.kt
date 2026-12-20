package com.the151universe.storage.pc

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.the151universe.storage.CloudDrive
import com.the151universe.storage.CloudEntry
import com.the151universe.storage.CloudException
import com.the151universe.storage.CloudTrash
import com.the151universe.storage.LinkPlan
import com.the151universe.storage.LinkPlan.Act
import com.the151universe.storage.LinkPlan.Base
import com.the151universe.storage.LinkPlan.Meta
import com.the151universe.storage.Scarica
import com.the151universe.storage.SftpDrive
import com.the151universe.storage.Trashes
import com.the151universe.storage.UploadResult
import com.the151universe.storage.WebDav
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Cartelle collegate sul PC («A», come Links.kt del telefono): una cartella del computer ⇄ una del cloud,
 * uguali nei due sensi, mentre l'app è aperta (all'apertura, con «Sync now», ogni [OGNI_MS]); ad app chiusa niente.
 *
 * Cosa decide: [LinkPlan] (il pezzo comune, lo stesso del telefono). Qui si esegue con le stesse leggi:
 * - la prima volta si unisce soltanto, mai una cancellazione; cambiati da tutte e due le parti = si tengono tutti e due;
 * - una cancellazione va nel cestino, mai per sempre: sul PC il cestino del computer (`gio trash`, come il foglio
 *   «Upload»), nel cloud il cestino dell'app ([Trashes]); anche il file che viene sostituito ci va prima;
 * - più di [LinkPlan.MAX_DELETE] cancellazioni in un giro, o un lato vuoto quando prima non lo era: si fermano e decide
 *   l'utente (Settings › Linked folders);
 * - nel cloud mai sopra un file ([CloudDrive.upload]: provvisorio nascosto, misura, rinomina); sul PC un file arriva
 *   nascosto (`.nome.151dl.part`, [Scarica]), si controllano esito E misura, poi prende il nome;
 * - prima di sostituire o cancellare si ricontrolla che il file non sia cambiato nel frattempo: se sì, si salta.
 * File e cartelle nascosti restano fuori, da tutte e due le parti. La memoria (com'erano l'ultima volta uguali) sta in
 * `collegate/<id>.json` della casa dati del PC; l'elenco in `collegate.json` della config. Solo di questo PC.
 */
data class Collegata(val id: String, val locale: String, val remota: String, val creata: Long)

class StatoCollegata(val ultimoOk: Long, val tentativo: Long, val messaggio: String?, val tenute: Int, val conflitti: Int)

object Collegate {
    const val OGNI_MS = 5 * 60_000L
    private val lock = Any()
    private val giro = Any()

    /** Cresce a ogni giro finito o cambio dell'elenco: le impostazioni si ridisegnano. */
    var versione by mutableStateOf(0)
        private set
    /** L'id del collegamento che sta girando adesso (null = niente). */
    var inCorso by mutableStateOf<String?>(null)
        private set

    /** Nel cestino del computer; true = andato. Le prove lo lasciano vero (la casa delle prove ha il suo cestino). */
    @Volatile var cestinoPc: (File) -> Boolean = { f ->
        try { ProcessBuilder("gio", "trash", "--", f.path).redirectErrorStream(true).start().waitFor() == 0 && !f.exists() } catch (_: Exception) { false }
    }

    private val fileElenco get() = File(Casa.config, "collegate.json")
    private fun fileStato(id: String) = File(Casa.dati, "collegate/$id.json")
    private fun oggi() = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date())

    // ------------------------------------------------------------------ elenco

    fun tutte(): List<Collegata> = synchronized(lock) {
        try {
            val a = JSONArray(fileElenco.readText())
            (0 until a.length()).map { a.getJSONObject(it) }.map { Collegata(it.getString("id"), it.getString("local"), it.getString("remote"), it.optLong("created")) }
        } catch (_: Exception) { emptyList() }
    }

    private fun salvaTutte(l: List<Collegata>) = synchronized(lock) {
        Casa.scriviAtomico(fileElenco, JSONArray(l.map { JSONObject().put("id", it.id).put("local", it.locale).put("remote", it.remota).put("created", it.creata) }).toString(2))
    }

    /** Perché una cartella del PC non si può collegare (null = si può). */
    fun nonSi(locale: File, remota: String): String? {
        val c = try { locale.canonicalFile } catch (_: Exception) { return "This folder can't be read" }
        val casa = File(System.getProperty("user.home")).canonicalFile
        return when {
            !c.isDirectory -> "This folder isn't there"
            c.path == "/" || c == casa -> "Pick a folder, not the whole computer or home"
            remota.trim('/').isEmpty() -> "Pick a cloud folder, not the whole cloud"
            tutte().any { val o = File(it.locale).canonicalFile; o == c || c.path.startsWith(o.path + "/") || o.path.startsWith(c.path + "/") } ->
                "This folder (or one inside or around it) is already linked"
            else -> null
        }
    }

    fun aggiungi(locale: File, remota: String): Collegata {
        nonSi(locale, remota)?.let { throw IOException(it) }
        val l = Collegata(Trashes.newId(), locale.canonicalPath, remota.trim('/'), System.currentTimeMillis())
        salvaTutte(tutte() + l); versione++
        return l
    }

    /** Scollega: i file restano dove sono, da tutte e due le parti. Si dimentica solo il collegamento. */
    fun togli(id: String) {
        salvaTutte(tutte().filter { it.id != id }); fileStato(id).delete(); versione++
    }

    // ------------------------------------------------------------------ memoria di ogni collegamento

    private class Stato(var base: HashMap<String, Base>?, var ultimoOk: Long, var tentativo: Long, var messaggio: String?, var tenute: Int, var conflitti: Int)

    private fun carica(id: String): Stato {
        val f = fileStato(id)
        val j = try { JSONObject(f.readText()) } catch (_: Exception) { return Stato(null, 0, 0, null, 0, 0) }
        val base = j.optJSONObject("base")?.let { b ->
            HashMap<String, Base>(b.length() * 2).apply {
                for (k in b.keys()) { val a = b.getJSONArray(k); put(k, Base(Meta(a.getLong(0), a.getLong(1)), Meta(a.getLong(2), a.getLong(3)))) }
            }
        }
        return Stato(base, j.optLong("lastOk"), j.optLong("lastTry"), j.optString("message").ifEmpty { null }, j.optInt("held"), j.optInt("conflicts"))
    }

    private fun salva(id: String, s: Stato) = synchronized(s) {
        val j = JSONObject().put("lastOk", s.ultimoOk).put("lastTry", s.tentativo).put("message", s.messaggio ?: "").put("held", s.tenute).put("conflicts", s.conflitti)
        s.base?.let { b -> j.put("base", JSONObject().apply { synchronized(b) { for ((k, v) in b) put(k, JSONArray().put(v.local.size).put(v.local.mtime).put(v.remote.size).put(v.remote.mtime)) } }) }
        Casa.scriviAtomico(fileStato(id), j.toString())
    }

    fun stato(id: String): StatoCollegata = carica(id).let { StatoCollegata(it.ultimoOk, it.tentativo, it.messaggio, it.tenute, it.conflitti) }

    // ------------------------------------------------------------------ i due elenchi

    private fun nascosto(n: String) = n.startsWith('.')

    fun elencoLocale(root: File): Map<String, Meta> {
        val out = HashMap<String, Meta>()
        root.walkTopDown().onEnter { it == root || !nascosto(it.name) }.forEach { f ->
            if (f.isFile && !nascosto(f.name)) out[f.relativeTo(root).invariantSeparatorsPath] = Meta(f.length(), f.lastModified())
        }
        return out
    }

    /** Il cloud: percorso relativo alla cartella collegata → voce. Lancia se l'elenco non è completo (mai decidere su metà). */
    fun elencoCloud(drive: CloudDrive, rel: String): Map<String, CloudEntry> {
        val out = HashMap<String, CloudEntry>()
        val prefix = "$rel/"
        val tree = try { drive.listAll(rel) } catch (_: IOException) { null }
        if (tree != null) {
            if (!tree.complete) throw IOException("The cloud didn't list everything: trying again later")
            for (e in tree.entries) if (!e.isDir && e.path.trim('/').startsWith(prefix) && e.path.trim('/').removePrefix(prefix).split('/').none { nascosto(it) })
                out[e.path.trim('/').removePrefix(prefix)] = e
            return out
        }
        fun cammina(p: String) {
            val ref = drive.resolveDir(p, create = false) ?: return
            for (e in drive.list(ref, p)) {
                if (nascosto(e.name)) continue
                if (e.isDir) cammina(e.path.trim('/')) else out[e.path.trim('/').removePrefix(prefix)] = e
            }
        }
        cammina(rel)
        return out
    }

    private fun meta(e: CloudEntry) = Meta(e.size, e.mtime)

    // ------------------------------------------------------------------ anteprima della prima volta

    class Anteprima(val soloPc: List<String>, val soloCloud: List<String>, val diversi: List<String>, val uguali: Int)

    /** Cosa farebbe il primo giro: niente si scrive. Fuori dal filo dello schermo. */
    fun anteprima(drive: CloudDrive, locale: File, remota: String): Anteprima {
        val r = remota.trim('/')
        val l = elencoLocale(locale)
        val c = if (drive.resolveDir(r, create = false) == null) emptyMap() else elencoCloud(drive, r).mapValues { meta(it.value) }
        val passi = LinkPlan.plan(l, c, null)
        val per = passi.groupBy({ it.act }, { it.path })
        val check = per[Act.SAME_CHECK].orEmpty()
        val somme = if (check.isEmpty()) emptyMap() else (try { drive.md5(check.map { "$r/$it" }) } catch (_: Exception) { null } ?: emptyMap())
        val davvero = check.filter { p -> somme["$r/$p"]?.let { it != md5(File(locale, p)) } ?: true }
        return Anteprima(per[Act.UPLOAD].orEmpty(), per[Act.DOWNLOAD].orEmpty(), per[Act.KEEP_BOTH].orEmpty() + davvero,
            per[Act.ADOPT].orEmpty().size + (check.size - davvero.size))
    }

    internal fun md5(f: File): String {
        val d = MessageDigest.getInstance("MD5")
        f.inputStream().use { i -> val b = ByteArray(64 * 1024); while (true) { val n = i.read(b); if (n < 0) break; d.update(b, 0, n) } }
        return d.digest().joinToString("") { "%02x".format(it) }
    }

    // ------------------------------------------------------------------ il giro

    /** Cosa fare delle cancellazioni ferme: chiedere ancora (fermarle), farle, o riportare i file. */
    enum class Tenute { CHIEDI, CANCELLA, RIPORTA }

    /** Tutti i collegamenti, uno alla volta (mai due giri insieme). Nessun collegamento = nessuna rete. */
    fun giroTutti(apri: () -> CloudDrive?) {
        val l = tutte(); if (l.isEmpty()) return
        synchronized(giro) {
            val drive = apri() ?: return
            try { for (c in l) giro(drive, c) } finally { (drive as? SftpDrive)?.shutdown() }
        }
    }

    /** [insieme] = file che viaggiano insieme in un giro (i banchi lo cambiano per confrontare). */
    fun giroUna(apri: () -> CloudDrive?, id: String, tenute: Tenute = Tenute.CHIEDI, insieme: Int = Carica.INSIEME) {
        val c = tutte().firstOrNull { it.id == id } ?: return
        synchronized(giro) {
            val drive = apri() ?: return
            try { giro(drive, c, tenute, insieme) } finally { (drive as? SftpDrive)?.shutdown() }
        }
    }

    /** I passi che muovono dati (su, giù, confronti) vanno [insieme] alla volta; gli altri prima, in fila. */
    private val viaggia = setOf(Act.UPLOAD, Act.DOWNLOAD, Act.SAME_CHECK, Act.KEEP_BOTH)

    private fun giro(drive: CloudDrive, link: Collegata, tenute: Tenute = Tenute.CHIEDI, insieme: Int = Carica.INSIEME) {
        val s = carica(link.id)
        s.tentativo = System.currentTimeMillis()
        inCorso = link.id
        try {
            val root = File(link.locale)
            if (!root.isDirectory) throw IOException("The PC folder isn't there any more")
            val prima = s.base == null
            if (drive.resolveDir(link.remota, create = prima) == null) throw IOException("The cloud folder isn't there any more")
            val base = s.base ?: HashMap()
            var conflitti = 0
            for (passo in 1..2) { // il secondo passo porta dall'altra parte le copie dei conflitti appena nate
                val locale = elencoLocale(root)
                val cloud = elencoCloud(drive, link.remota)
                if (base.isNotEmpty() && (locale.isEmpty() || cloud.isEmpty()))
                    throw IOException(if (locale.isEmpty()) "The PC folder looks empty: nothing deleted, check it" else "The cloud folder looks empty: nothing deleted, check it")
                // la prima volta (nessuna memoria) si unisce soltanto: LinkPlan con base null non cancella mai
                var passi = LinkPlan.plan(locale, cloud.mapValues { meta(it.value) }, if (prima && passo == 1) null else base)
                val canc = LinkPlan.deletions(passi)
                if (passo == 1) s.tenute = 0
                if (canc > LinkPlan.MAX_DELETE) when (tenute) {
                    Tenute.CHIEDI -> { s.tenute = canc; passi = passi.filter { it.act != Act.DEL_LOCAL && it.act != Act.DEL_REMOTE } }
                    Tenute.RIPORTA -> passi = passi.map { when (it.act) { Act.DEL_LOCAL -> it.copy(act = Act.UPLOAD); Act.DEL_REMOTE -> it.copy(act = Act.DOWNLOAD); else -> it } }
                    Tenute.CANCELLA -> {}
                }
                if (passi.isEmpty()) break
                val ex = Esegui(link, drive, root, locale, cloud, base)
                s.base = base // da qui il collegamento ha una memoria: le prossime volte si sa chi è cambiato
                val fatti = java.util.concurrent.atomic.AtomicInteger()
                fun passo(st: LinkPlan.Step) {
                    try { ex.fai(st) } catch (e: IOException) { throw e } catch (e: Exception) { System.err.println("collegata ${st.act} ${st.path}: ${e.message}") }
                    if (fatti.incrementAndGet() % 50 == 0) salva(link.id, s)
                }
                try {
                    // prima in fila cancellazioni e memoria (una cartella potata non sparisce sotto un file che arriva),
                    // poi i file che viaggiano insieme: prima uno alla volta, 20 s per 246 MB
                    val (dati, resto) = passi.partition { it.act in viaggia }
                    resto.forEach(::passo)
                    inParallelo(dati, insieme, ::passo)
                } finally { conflitti += ex.conflitti.get(); salva(link.id, s) }
            }
            s.base = base
            s.ultimoOk = System.currentTimeMillis()
            s.messaggio = null
            s.conflitti += conflitti
            salva(link.id, s)
        } catch (e: Exception) {
            // all'utente parole sue, non «java.net.ConnectException: …»
            val rete = generateSequence(e as Throwable) { it.cause }.firstOrNull { it is java.net.ConnectException || it is java.net.UnknownHostException || it is java.net.SocketTimeoutException }
            s.messaggio = if (rete != null) WebDav.netMessage(rete as Exception) else e.message?.takeIf { it.isNotBlank() } ?: "Couldn't sync"
            System.err.println("collegata ${link.locale}: ${s.messaggio}")
            salva(link.id, s)
        } finally { inCorso = null; versione++ }
    }

    /** [fai] su ogni voce, [n] fili insieme; il primo IOException (rete, disco) ferma gli altri e risale. */
    internal fun <T> inParallelo(voci: List<T>, n: Int, fai: (T) -> Unit) {
        if (n <= 1 || voci.size <= 1) { voci.forEach(fai); return }
        val coda = java.util.concurrent.ConcurrentLinkedQueue(voci)
        val errore = java.util.concurrent.atomic.AtomicReference<Throwable?>()
        val fili = (1..minOf(n, voci.size)).map { i ->
            Thread({
                while (errore.get() == null) { val v = coda.poll() ?: break; try { fai(v) } catch (t: Throwable) { errore.compareAndSet(null, t) } }
            }, "collegata-$i").apply { isDaemon = true; start() }
        }
        fili.forEach { it.join() }
        errore.get()?.let { throw it }
    }

    /** Esegue i passi di un giro, aggiornando [base] file per file. */
    private class Esegui(val link: Collegata, val drive: CloudDrive, val root: File,
                         val locale: Map<String, Meta>, val cloud: Map<String, CloudEntry>, val base: HashMap<String, Base>) {
        val conflitti = java.util.concurrent.atomic.AtomicInteger()
        val oggi = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date())
        val cestino: CloudTrash by lazy { Trashes.forDrive(drive) }

        // i passi che viaggiano girano su più fili: la memoria si tocca solo sotto chiave (la stessa di [salva])
        fun metti(p: String, b: Base) = synchronized(base) { base[p] = b }
        fun togli(p: String) = synchronized(base) { base.remove(p) }
        /** Cartelle del cloud già risolte in questo giro: prima ogni file chiedeva tutto il percorso, pezzo per pezzo. */
        private val cartelle = java.util.concurrent.ConcurrentHashMap<String, String>()

        fun lf(p: String) = File(root, p)
        fun rp(p: String) = "${link.remota}/$p"
        fun ref(rel: String) = WebDav.encPath(rel).trimEnd('/')
        fun ora(f: File) = Meta(f.length(), f.lastModified())
        /** Il file del PC è ancora com'era nell'elenco? (un programma può salvarlo proprio adesso) */
        fun localeUguale(p: String): Boolean { val f = lf(p); val m = locale[p]; return if (m == null) !f.exists() else f.isFile && ora(f) == m }
        fun cloudUguale(p: String): Boolean {
            val era = cloud[p]; val ora = try { drive.info(era?.ref ?: ref(rp(p))) } catch (_: CloudException) { null }
            return if (era == null) ora == null else ora != null && ora.size == era.size && kotlin.math.abs(ora.mtime - era.mtime) < 2_000
        }

        fun fai(st: LinkPlan.Step) {
            val p = st.path
            when (st.act) {
                Act.ADOPT -> metti(p, Base(locale.getValue(p), meta(cloud.getValue(p))))
                Act.FORGET -> togli(p)
                Act.UPLOAD -> carica(p)
                Act.DOWNLOAD -> scarica(p)
                Act.DEL_LOCAL -> if (localeUguale(p)) {
                    if (!cestinoPc(lf(p))) throw IOException("Couldn't move ${lf(p).name} to the computer's trash: nothing deleted")
                    pota(lf(p).parentFile); togli(p)
                }
                Act.DEL_REMOTE -> if (cloudUguale(p)) { cestino.delete(listOf(cloud.getValue(p))); togli(p) }
                Act.SAME_CHECK -> {
                    val somma = try { drive.md5(listOf(rp(p))) } catch (_: Exception) { null }?.get(rp(p)) ?: md5Cloud(cloud.getValue(p))
                    if (somma == md5(lf(p))) metti(p, Base(locale.getValue(p), meta(cloud.getValue(p)))) else tieniEntrambi(p)
                }
                Act.KEEP_BOTH -> tieniEntrambi(p)
            }
        }

        fun md5Cloud(e: CloudEntry): String {
            val d = MessageDigest.getInstance("MD5")
            drive.open(e).use { i -> val b = ByteArray(64 * 1024); while (true) { val n = i.read(b); if (n < 0) break; d.update(b, 0, n) } }
            return d.digest().joinToString("") { "%02x".format(it) }
        }

        /** Cambiato da tutte e due le parti: il più nuovo tiene il nome, l'altro diventa «(conflict …)» accanto. */
        fun tieniEntrambi(p: String) {
            val l = locale.getValue(p); val r = cloud.getValue(p)
            if (!localeUguale(p) || !cloudUguale(p)) return
            conflitti.incrementAndGet()
            if (l.mtime >= r.mtime) {
                drive.rename(r, LinkPlan.conflictName(p, "cloud", oggi).substringAfterLast('/')) // resta lassù col nome nuovo; il passo dopo la porta qui
                carica(p, sostituisce = false)
            } else {
                val dest = lf(LinkPlan.conflictName(p, "pc", oggi))
                if (dest.exists() || !lf(p).renameTo(dest)) throw IOException("Couldn't keep both versions of $p")
                scarica(p, sostituisce = false)
            }
        }

        fun carica(p: String, sostituisce: Boolean = true) {
            val f = lf(p)
            if (!localeUguale(p)) return
            val e = cloud[p]
            // cambiata solo la data, non il contenuto: si confronta e, se è uguale, si aggiorna solo la memoria
            if (sostituisce && e != null && e.size == f.length()) {
                val somma = try { drive.md5(listOf(rp(p))) } catch (_: Exception) { null }?.get(rp(p)) ?: md5Cloud(e)
                if (somma == md5(f)) { metti(p, Base(ora(f), meta(e))); return }
            }
            // il vecchio del cloud va nel cestino dell'app prima: il nuovo arriva al suo posto, mai sopra
            if (sostituisce && e != null) { if (!cloudUguale(p)) return; cestino.delete(listOf(e)) }
            val dir = rp(p).substringBeforeLast('/')
            val dref = cartelle[dir] ?: (drive.resolveDir(dir, create = true) ?: throw IOException("Cloud folder $dir not found")).also { cartelle[dir] = it }
            val m = ora(f)
            when (val r = drive.upload(dref, f.name, m.size, { f.inputStream() }, {}, { false }, m.mtime)) {
                is UploadResult.Done -> if (r.finalName != f.name) { System.err.println("collegata: $p arrivato come ${r.finalName}"); return }
                is UploadResult.Skipped -> {}
                is UploadResult.Failed -> throw IOException(r.message)
                UploadResult.Cancelled -> return
            }
            val su = drive.info(ref(rp(p))) ?: return
            metti(p, Base(m, meta(su)))
        }

        fun scarica(p: String, sostituisce: Boolean = true) {
            val e = cloud.getValue(p)
            val dest = lf(p)
            if (sostituisce && !localeUguale(p)) return
            dest.parentFile?.mkdirs()
            // nascosto finché non è intero (la regola del pezzo comune: `.part`, esito e misura, poi il nome)
            val tmp = File(dest.parentFile, ".${dest.name}.151dl")
            try {
                Scarica.inFile(drive, e, tmp)?.let { throw IOException("$p: $it") }
                if (e.size >= 0 && tmp.length() != e.size) throw IOException("$p arrived incomplete")
                if (sostituisce && !localeUguale(p)) return // cambiato mentre scaricavo: il giro dopo lo vede come conflitto
                if (dest.exists() && !cestinoPc(dest)) throw IOException("Couldn't move the old ${dest.name} to the computer's trash")
                if (dest.exists() || !tmp.renameTo(dest)) throw IOException("Couldn't write $p")
                if (e.mtime > 0 && kotlin.math.abs(dest.lastModified() - e.mtime) >= 2_000) dest.setLastModified(e.mtime)
            } finally { tmp.delete(); File(tmp.parentFile, tmp.name + ".part").delete() }
            metti(p, Base(ora(dest), meta(e)))
        }

        /** Le cartelle rimaste vuote dopo una cancellazione se ne vanno, fino alla cartella collegata (esclusa). */
        fun pota(d: File?) {
            var c = d
            while (c != null && c != root && c.absolutePath.startsWith(root.absolutePath + "/") && (c.list()?.isEmpty() == true)) { c.delete(); c = c.parentFile }
        }
    }
}
