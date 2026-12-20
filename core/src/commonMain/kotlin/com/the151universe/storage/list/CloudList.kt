package com.the151universe.storage

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.Calendar
import java.util.concurrent.ConcurrentHashMap

/**
 * La lista del cloud fatta DAL TELEFONO («Storage fa tutto dal solo telefono»): quello che un altro apparecchio scriveva
 * ogni notte (fino al 09/10) in `active/.151-index/` (media-index, list-cache, duplicates) lo rifà l'app quando si apre, e lo tiene
 * SOLO sul telefono in `files/index-phone/` (nel cloud non si scrive niente). Stessi file, stessa forma, stesse regole
 * di un altro programma (`the-151-machine/plugins/files/server.js`), così [Index] li legge con lo stesso codice:
 *  - cosa c'è: una richiesta sola al cloud (`ls -lR`, [CloudDrive.listAll]); un cloud qualunque cartella per cartella;
 *  - le date di «Oggi negli anni»: quella DENTRO il file (EXIF, video) letta mentre si fa l'anteprima ([note]), poi
 *    nome, cartella AAAA-MM-GG, data del file — l'ordine di server.js (warm, «dates»); solo `Camera/` se c'è;
 *  - i doppioni: stessa dimensione, poi l'impronta md5 calcolata dal cloud (zero download, come rclone su un altro apparecchio); un
 *    cloud senza md5 confronta inizio e fine del file («quasi sicuri»);
 *  - i preferiti di un altro programma passano UNA volta nelle stelle dell'app, ritrovando quelli spostati per nome.
 * Dal Pi si prende UNA volta: le date di scatto che aveva già letto e i preferiti di un altro programma; poi niente più Pi.
 */
object CloudList {
    private const val TAG = "151Storage"
    private val IMAGE = Regex("""^(jpe?g|png|gif|webp|avif|bmp|heic|heif)$""", RegexOption.IGNORE_CASE)
    // .lrv = l'anteprima a bassa risoluzione della GoPro, un MP4 (66 nel cloud, aperti come documenti)
    private val VIDEO = Regex("""^(mp4|mov|mkv|webm|avi|m4v|lrv)$""", RegexOption.IGNORE_CASE)

    fun dir(ctx: Context) = File(cartellaDati(ctx), "index-phone")
    fun forget(ctx: Context) { salvaPresto?.cancel(false); datesDirty = false; dir(ctx).deleteRecursively(); dates.clear(); datesLoaded = false; daMandare = false; synchronized(lcLock) { lcMap = null; lcKey = "" } }

    // ------------------------------------------------------------ la lista di tutto il cloud, una copia sola ([ListFile])

    private val lcLock = Any()
    @Volatile private var lcMap: Map<String, List<ListFile.Kid>>? = null
    @Volatile private var lcKey = ""
    fun listFile(ctx: Context) = File(dir(ctx), "list-cache.tsv")

    /**
     * Cartella (relativa alla base) → figli, letta una riga alla volta e tenuta UNA volta per ricerca, cartelle istantanee e
     * anteprime spostate. Riletta solo se il file cambia. La lista JSON di prima (fino alla 0.10.28) si trasforma una
     * volta, a pezzi ([migrate]). null = nessuna lista.
     */
    fun kids(ctx: Context): Map<String, List<ListFile.Kid>>? = synchronized(lcLock) {
        val f = listFile(ctx)
        if (!f.isFile && !migrate(ctx)) return@synchronized null
        val key = "${f.lastModified()}|${f.length()}"
        lcMap?.let { if (lcKey == key) return@synchronized it }
        lcMap = null // la vecchia non resta in memoria insieme alla nuova
        try { f.bufferedReader().use { ListFile.read(it) }.also { lcMap = it; lcKey = key } }
        catch (x: Throwable) { Diario.w(TAG, "lista non letta: ${x.message}"); null }
    }

    /** [kids] solo se è già in memoria e il file non è cambiato; null = da leggere (senza aspettare chi la sta leggendo). */
    fun kidsInMemoria(ctx: Context): Map<String, List<ListFile.Kid>>? =
        lcMap?.takeIf { lcKey == listFile(ctx).let { f -> "${f.lastModified()}|${f.length()}" } }

    /** `list-cache.json` (0.10.28 e prima) → `list-cache.tsv`, a flusso: mai tutto in memoria. */
    private fun migrate(ctx: Context): Boolean {
        val old = File(dir(ctx), "list-cache.json")
        if (!old.isFile) return false
        return try {
            scriviAtomico(listFile(ctx)) { listaVecchia(old, it) }
            old.delete(); true
        } catch (x: Throwable) { Diario.w(TAG, "lista di prima non trasformata: ${x.message}"); false }
    }

    /** da questa misura in su anche i file che non sono foto né video entrano nei doppioni (sotto: niente da liberare). */
    const val MIN_ALTRI = 64L * 1024

    /** server.js `thumbKindFor`: "image", "video" o null. */
    fun kindOf(name: String): String? {
        val ext = name.substringAfterLast('.', "")
        return when { IMAGE.matches(ext) -> "image"; VIDEO.matches(ext) -> "video"; else -> null }
    }
    // anche i .AAE (le modifiche di iPhone accanto alla foto): non sono foto, non si contano né si cercano
    private fun hidden(name: String) = name.isEmpty() || Nascosti.fuoriVista(name)

    // ------------------------------------------------------------ cosa c'è nel cloud

    /** Tutto il cloud dell'app sotto [base]: «active» se la radice ce l'ha (il cloud, come un altro apparecchio), altrimenti tutto. */
    /** [at] = quando è COMINCIATA la lettura: una modifica fatta dopo questa ora la lista non la sa ([CloudState.prune]). */
    class Scan(val base: String, val entries: List<CloudEntry>, val complete: Boolean, val at: Long = System.currentTimeMillis())

    /**
     * Le cartelle dei backup in cima al cloud: copie da ripristinare, non foto da guardare. Restano fuori da anteprime,
     * doppioni, Random, Oggi e ricerca (si sfogliano a mano come ogni cartella). Prima stavano fuori da sole, perché la
     * lista partiva da `active/`; dal 18/10 il cloud non ha più `active/` e `Backups/` sta accanto alle cartelle
     * d'uso: 39.344 foto e video in più da anteprima e 31.546 «doppioni» invece di 5.886 (contati sul cloud, 18/10).
     */
    private val BACKUP_DIRS = setOf("backups", "backup")

    fun scan(drive: CloudDrive, stop: () -> Boolean): Scan? {
        val at = System.currentTimeMillis()
        val top = drive.list(drive.rootRef, "")
        val active = top.firstOrNull { it.isDir && it.name == "active" }
        val base = if (active != null) "active" else ""
        val skip = if (active != null) emptySet() else top.filter { it.isDir && it.name.lowercase() in BACKUP_DIRS }.map { it.path.trim('/') }.toSet()
        try {
            if (skip.isEmpty()) drive.listAll(base)?.let { return Scan(base, it.entries, it.complete, at) }
            else {
                // una richiesta per cartella in cima, i backup no (sulil cloud 23 MB di lista → 6 MB, misurato 18/10)
                val out = ArrayList<CloudEntry>(100_000)
                var complete = true
                out += top.filter { it.path.trim('/') !in skip }
                for (d in top) {
                    if (!d.isDir || d.path.trim('/') in skip) continue
                    if (stop()) { complete = false; break }
                    val t = drive.listAll(d.path.trim('/')) ?: throw java.io.IOException("no tree")
                    out += t.entries
                    if (!t.complete) complete = false
                }
                return Scan(base, out, complete, at)
            }
        } catch (e: Exception) { Diario.w(TAG, "lista in un colpo non riuscita, si va cartella per cartella: ${e.message}") }
        val out = ArrayList<CloudEntry>(8192)
        var complete = true
        val todo = ArrayDeque<Pair<String, String>>().apply { add((active?.ref ?: drive.rootRef) to base) }
        var errors = 0
        while (todo.isNotEmpty()) {
            if (stop() || errors >= 30) { complete = false; break }
            val (ref, path) = todo.removeFirst()
            val list = try { drive.list(ref, path).also { errors = 0 } } catch (e: Exception) { complete = false; errors++; continue }
            for (e in list) { if (e.isDir && e.path.trim('/') in skip) continue; out += e; if (e.isDir) todo.add(e.ref to e.path) }
        }
        return Scan(base, out, complete, at)
    }

    /**
     * Un file SPOSTATO si tiene la sua anteprima, la data di scatto già letta e l'impronta visiva (dopo il
     * trasloco del cloud il telefono rifaceva da capo le anteprime di 45.456 foto e video). Le anteprime hanno il nome
     * dal percorso: qui, prima di farne di nuove, un file sparito dal suo posto vecchio che ricompare altrove con lo
     * stesso nome e la stessa dimensione (e la stessa data del file, quando si sa) si porta dietro la sua. I posti vecchi:
     * la lista di prima (`list-cache.tsv`) e le date già lette (`dates.tsv`). Zero rete. Solo a lista COMPLETA: con
     * una lista a metà un file non elencato sembrerebbe sparito. Ritorna quante anteprime sono state portate.
     */
    fun carryMoved(ctx: Context, drive: CloudDrive, scan: Scan): Int {
        if (!scan.complete) return 0
        loadDates(ctx)
        val names = NomiAnteprime.dir(ctx).list()?.toHashSet() ?: return 0
        if (names.isEmpty()) return 0
        val now = HashSet<String>(scan.entries.size * 2)
        for (e in scan.entries) if (!e.isDir) now += e.path.trim('/')
        class Old(val path: String, val size: Long, val mtime: Long)
        val old = HashMap<String, Old>()
        try {
            val m = meta(ctx, drive)
            val pre = m?.optString("base")?.let { if (it.isEmpty()) "" else "$it/" } ?: ""
            val lc = if (m != null) kids(ctx) else null
            if (lc != null) for ((d, a) in lc) for (k in a) {
                if (k.isDir) continue
                val p = pre + (if (d.isEmpty()) "" else "$d/") + k.name
                old[p] = Old(p, k.size, k.mtime)
            }
        } catch (x: Exception) { Diario.w(TAG, "lista di prima non letta: ${x.message}") }
        for ((k, v) in dates) if (k !in old) v.substringBefore('|').toLongOrNull()?.let { old[k] = Old(k, it, -1) }
        val byKey = HashMap<String, MutableList<Old>>()
        for (o in old.values) {
            if (o.size < 0 || o.path in now || kindOf(o.path) == null) continue
            val f = NomiAnteprime.fileFor(ctx, o.path)
            if (f.name !in names && NomiAnteprime.noneFor(f).name !in names) continue
            byKey.getOrPut(o.path.substringAfterLast('/') + "|" + o.size) { ArrayList() } += o
        }
        if (byKey.isEmpty()) return 0
        val wants = ArrayList<Pair<CloudEntry, Old>>()
        for (e in scan.entries) {
            if (e.isDir || kindOf(e.name) == null) continue
            val f = NomiAnteprime.fileFor(ctx, e.path)
            if (f.name in names || NomiAnteprime.noneFor(f).name in names) continue
            val l = byKey[e.name + "|" + e.size] ?: continue
            val o = l.firstOrNull { it.mtime > 0 && it.mtime == e.mtime } ?: l.firstOrNull { it.mtime <= 0 } ?: continue
            wants += e to o
        }
        // più copie dello stesso file: ognuna la sua anteprima (copiata), l'ultima prende l'originale (spostato)
        val left = wants.groupingBy { it.second.path }.eachCount().toMutableMap()
        val renamed = HashMap<String, String>() // nome dell'anteprima vecchia → nuovo (per le impronte visive)
        var n = 0
        for ((e, o) in wants) {
            val last = (left[o.path] ?: 1) <= 1
            left[o.path] = (left[o.path] ?: 1) - 1
            val from = NomiAnteprime.fileFor(ctx, o.path); val to = NomiAnteprime.fileFor(ctx, e.path)
            for ((a, b) in listOf(from to to, NomiAnteprime.noneFor(from) to NomiAnteprime.noneFor(to))) {
                if (!a.isFile) continue
                if (last && a.renameTo(b)) continue
                try {
                    scriviAtomico(b) { t -> a.copyTo(t, overwrite = true); t.setLastModified(a.lastModified()) }
                    if (last) a.delete()
                } catch (x: Exception) { Diario.w(TAG, "anteprima non portata: ${x.message}") }
            }
            if (to.isFile) renamed[from.name] = to.name
            val np = e.path.trim('/')
            dates[o.path]?.let { d -> if (dates[np] == null) dates[np] = d; if (last) dates.remove(o.path); datesDirty = true; daMandare = true }
            n++
        }
        saveDates(ctx)
        if (renamed.isNotEmpty()) Ospite.anteprimeRinominate(ctx, renamed) // la durata dei video segue l'anteprima
        // le impronte visive (Quasi uguali) sono per nome dell'anteprima: seguono il nome nuovo
        try {
            val hf = File(dir(ctx), "dhash.tsv")
            if (renamed.isNotEmpty() && hf.isFile) {
                val out = StringBuilder()
                hf.forEachLine { l -> val i = l.indexOf('\t'); if (i > 0) { val k = l.substring(0, i); out.append(renamed[k] ?: k).append(l.substring(i)).append('\n') } }
                scriviAtomico(hf, out.toString())
            }
        } catch (x: Exception) { Diario.w(TAG, "impronte non portate: ${x.message}") }
        Diario.i(TAG, "file spostati: $n anteprime portate al posto nuovo")
        return n
    }

    /** percorso → dimensione dei file nella lista di PRIMA di questo apparecchio (vuota se non c'è): chi segue un
     *  file sparito ([SeguiGiudizi]) vuole lo stesso nome E la stessa dimensione. Da chiamare prima di [publish]. */
    fun dimensioniDiPrima(ctx: Context, drive: CloudDrive): Map<String, Long> = try {
        val m = meta(ctx, drive)
        val pre = m?.optString("base")?.let { if (it.isEmpty()) "" else "$it/" } ?: ""
        val out = HashMap<String, Long>()
        loadDates(ctx) // le date dentro (di ogni apparecchio) sanno la dimensione anche di percorsi che la lista non ha più
        for ((k, v) in dates) if (k !in out) v.substringBefore('|').toLongOrNull()?.let { out[k] = it }
        if (m != null) kids(ctx)?.let { lc -> for ((d, a) in lc) for (k in a) if (!k.isDir) out[pre + (if (d.isEmpty()) "" else "$d/") + k.name] = k.size }
        out
    } catch (x: Exception) { Diario.w(TAG, "lista di prima non letta: ${x.message}"); emptyMap() }

    /** I file da fare in anteprima, nell'ordine di sempre: una cartella, i suoi file, poi le sottocartelle dal nome più alto
     *  («2026» prima di «2025»), in profondità. */
    fun order(scan: Scan): List<CloudEntry> {
        val kids = HashMap<String, MutableList<CloudEntry>>()
        for (e in scan.entries) kids.getOrPut(e.path.substringBeforeLast('/', "")) { ArrayList() } += e
        val out = ArrayList<CloudEntry>(scan.entries.size)
        val todo = ArrayDeque<String>().apply { add(scan.base) }
        val seen = HashSet<String>()
        while (todo.isNotEmpty()) {
            val d = todo.removeFirst()
            if (!seen.add(d)) continue
            val list = kids[d] ?: continue
            list.filter { it.isDir }.sortedBy { it.name.lowercase() }.forEach { todo.addFirst(it.path) }
            list.filter { !it.isDir }.sortedBy { it.name.lowercase() }.forEach { out += it }
        }
        return out
    }

    // ------------------------------------------------------------ le date dentro i file

    /** percorso → "byte|AAAA-MM-GG" ("" dopo la barra = guardato, nessuna data dentro). Si scrive in `dates.tsv`. */
    private val dates = ConcurrentHashMap<String, String>()
    @Volatile private var datesLoaded = false
    @Volatile private var datesDirty = false

    private fun loadDates(ctx: Context) {
        if (datesLoaded) return
        synchronized(dates) {
            if (datesLoaded) return
            try { File(dir(ctx), "dates.tsv").takeIf { it.isFile }?.forEachLine { l -> l.split('\t').takeIf { it.size == 3 }?.let { dates[it[0]] = it[1] + "|" + it[2] } } }
            catch (e: Exception) { Diario.w(TAG, "date non lette" + ": " + e) }
            if (File(dir(ctx), DA_MANDARE).isFile) daMandare = true
            datesLoaded = true
        }
    }

    /**
     * `dates.tsv` (~140 000 righe, 11 MB) si scrive A FLUSSO,
     * riga per riga. Prima si costruiva tutto in una String: ~90 MB di memoria a ogni salvataggio, e [spostaDentro] salvava
     * a OGNI file spostato — 41 foto spostate insieme sul telefono di prova = 3,8 GB allocati, heap a 221 MB su 256.
     */
    fun saveDates(ctx: Context) {
        if (!datesDirty) return
        datesDirty = false
        if (daMandare) try { File(dir(ctx), DA_MANDARE).takeIf { !it.exists() }?.writeText("") } catch (_: Exception) {}
        try {
            scriviAtomico(File(dir(ctx), "dates.tsv")) { t -> t.bufferedWriter().use { w ->
                // forEach a due argomenti: nessun oggetto per riga (l'iteratore delle voci ne fa uno per riga)
                dates.forEach(java.util.function.BiConsumer { k, v ->
                    val bar = v.indexOf('|')
                    w.write(k); w.write('\t'.code)
                    if (bar < 0) w.write(v) else { w.write(v, 0, bar); w.write('\t'.code); w.write(v, bar + 1, v.length - bar - 1) }
                    w.write('\n'.code)
                })
            } }
        } catch (e: Exception) { datesDirty = true; throw e }
    }

    /** un salvataggio solo per una raffica di gesti (spostare 41 foto = 41 [spostaDentro]): [PRESTO_MS] dopo l'ultimo. */
    private const val PRESTO_MS = 1_500L
    private val salvatore = java.util.concurrent.Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "151-date-salva").apply { isDaemon = true } }
    @Volatile private var salvaPresto: java.util.concurrent.ScheduledFuture<*>? = null
    fun saveDatesPresto(ctx: Context) = synchronized(salvatore) {
        salvaPresto?.cancel(false)
        salvaPresto = salvatore.schedule({ try { saveDates(ctx) } catch (e: Exception) { Diario.w(TAG, "date dentro non salvate: $e") } },
            PRESTO_MS, java.util.concurrent.TimeUnit.MILLISECONDS)
    }

    /** Come [embedded] senza [Context]: solo se le date sono già state lette (null altrimenti). */
    private fun embeddedGiaLetta(path: String, size: Long): String? {
        if (!datesLoaded) return null
        val v = dates[path.trim('/')] ?: return null
        val s = v.substringBefore('|').toLongOrNull()
        return if (s == size || s == -1L) v.substringAfter('|') else null
    }

    /** La data che c'è DENTRO il file, o null se non si sa ancora; "" = guardato, nessuna. */
    fun embedded(ctx: Context, path: String, size: Long): String? {
        loadDates(ctx)
        return embeddedGiaLetta(path, size)
    }

    // ------------------------------------------------------------ #dt06 le date dentro, le stesse su ogni apparecchio

    /**
     * una data letta DENTRO un file da un apparecchio (o dalla passata della flotta) vale per tutti. Vive nel
     * cloud in `.151-storage-inside.tsv` (radice, nascosto), righe `percorso\tbyte\tAAAA-MM-GG` ("" = guardato, dentro
     * niente). Si aggiunge e basta: qui si prende ciò che manca (o una data dove qui si sapeva solo «niente», stessa
     * dimensione); lassù si manda ciò che lassù manca. Un fatto letto nel file, non una scelta: il registro dell'utente
     * ([RegistroDate]) resta per le scelte sue.
     */
    const val REMOTE_DENTRO = ".151-storage-inside.tsv"

    private fun meglio(mia: String?, altra: String): Boolean {
        if (mia == null) return true
        if (mia.substringBefore('|') != altra.substringBefore('|')) return false
        val m = mia.substringAfter('|'); val a = altra.substringAfter('|')
        // lo stesso giorno con anche l'ora vale di più (prima la lista teneva solo il giorno: tutte a mezzogiorno)
        return (m.isEmpty() && a.isNotEmpty()) || conPiuOra(m, a)
    }
    /** [a] è [m] (solo il giorno) con anche l'ora. */
    private fun conPiuOra(m: String, a: String) = m.length == 10 && a.length > 10 && a.startsWith(m)

    // all'apertura il telefono scaricava e spezzava TUTTA la lista (9,7 MB il 07/12) a ogni avvio: 98→290 MB.
    // Ora, se lassù è uguale all'ultima volta (byte e data, [CloudDrive.info]) e qui non c'è niente di nuovo, si salta.
    /** Qui c'è una data letta dentro un file che lassù forse manca (si tiene anche chiudendo l'app: file [DA_MANDARE]). */
    @Volatile private var daMandare = false
    private const val DA_MANDARE = "inside-pending"
    private const val TIMBRO = "inside-stamp.txt"
    private fun impronta(drive: CloudDrive): String =
        drive.info(WebDav.encPath(REMOTE_DENTRO).trimEnd('/'))?.let { "${it.size}|${it.mtime}" } ?: "-"

    /** Allinea col cloud (fuori dal filo dello schermo). Ritorna quante date sono arrivate qui; -1 = cloud non letto. */
    fun allineaDentro(ctx: Context, drive: CloudDrive): Int {
        loadDates(ctx)
        val timbro = File(dir(ctx), TIMBRO)
        val prima = if (!drive.knowsInfo) null else try { impronta(drive) } catch (e: Exception) { Diario.w(TAG, "date dentro: cloud non letto: ${e.message}"); return -1 }
        if (prima != null && !daMandare && try { timbro.readText() == prima } catch (_: Exception) { false }) return 0
        val remote = try { drive.readSmall(REMOTE_DENTRO) } catch (e: Exception) { Diario.w(TAG, "date dentro: cloud non letto: ${e.message}"); return -1 }
        val lassu = HashMap<String, String>(32_000)
        // riga per riga dai byte, senza la String intera né l'elenco delle righe
        remote?.let { b ->
            var a = 0
            for (i in 0..b.size) if (i == b.size || b[i] == '\n'.code.toByte()) {
                if (i > a) { val p = String(b, a, i - a, Charsets.UTF_8).split('\t'); if (p.size == 3 && p[0].isNotEmpty() && p[1].toLongOrNull() != null) lassu[p[0]] = p[1] + "|" + p[2] }
                a = i + 1
            }
        }
        var prese = 0
        for ((k, v) in lassu) if (meglio(dates[k], v)) { dates[k] = v; prese++ }
        if (prese > 0) { datesDirty = true; try { saveDates(ctx) } catch (e: Exception) { Diario.w(TAG, "date dentro non salvate: $e") } }
        daMandare = false; File(dir(ctx), DA_MANDARE).delete()
        var manda = false
        for ((k, v) in dates) if (meglio(lassu[k], v)) { lassu[k] = v; manda = true }
        var dopo = prima
        if (manda) try {
            val out = java.io.ByteArrayOutputStream(remote?.size?.plus(64 * 1024) ?: (1 shl 16))
            val w = out.writer(Charsets.UTF_8)
            for ((k, v) in lassu) { w.write(k); w.write('\t'.code); w.write(v.replaceFirst('|', '\t')); w.write('\n'.code) }
            w.flush()
            drive.putSmall(REMOTE_DENTRO, out.toByteArray())
            dopo = if (drive.knowsInfo) try { impronta(drive) } catch (_: Exception) { null } else null
        } catch (e: Exception) {
            Diario.w(TAG, "date dentro: cloud non scritto: ${e.message}")
            daMandare = true; try { File(dir(ctx), DA_MANDARE).writeText("") } catch (_: Exception) {}
            dopo = null
        }
        try { if (dopo != null) scriviAtomico(timbro, dopo) else timbro.delete() } catch (_: Exception) {}
        return prese
    }

    @Volatile private var ultimoDentro = 0L
    /** [allineaDentro] al più ogni [ogni] ms in questo processo (all'apertura, poi ogni mezz'ora); fra un'apertura e
     *  l'altra la lista si riscarica solo se lassù è cambiata. */
    fun allineaDentroSeServe(ctx: Context, drive: CloudDrive, ogni: Long = 1_800_000L): Int {
        val ora = System.currentTimeMillis()
        if (ora - ultimoDentro < ogni) return 0
        ultimoDentro = ora
        return allineaDentro(ctx, drive)
    }

    /** un file (o una cartella) spostato o rinominato: la data letta dentro va dietro, i byte sono gli stessi. */
    fun spostaDentro(ctx: Context, da: String, a: String) {
        loadDates(ctx)
        val f = da.trim('/'); val t = a.trim('/')
        if (f.isEmpty() || f == t) return
        var c = false
        dates.remove(f)?.let { dates[t] = it; c = true }
        val pre = "$f/"
        for (k in dates.keys.filter { it.startsWith(pre) }) dates.remove(k)?.let { dates["$t/" + k.removePrefix(pre)] = it; c = true }
        if (c) { datesDirty = true; daMandare = true; saveDatesPresto(ctx) } // uno per raffica, non uno per file
    }

    /** la data letta dentro [path] (byte [size]) da chi l'ha letta fuori dall'anteprima (la passata della flotta). */
    fun notaDentro(ctx: Context, path: String, size: Long, date: String) {
        loadDates(ctx)
        val v = "$size|$date"
        if (meglio(dates[path.trim('/')], v) || (date.isNotEmpty() && dates[path.trim('/')]?.substringBefore('|') != size.toString())) { dates[path.trim('/')] = v; datesDirty = true; daMandare = true }
    }

    /** Mentre si fa l'anteprima il file è già in mano: si prende la data di scatto, senza un byte in più di rete. */
    fun note(ctx: Context, e: CloudEntry, date: String?) {
        if (date == null) return
        loadDates(ctx)
        // «dentro non c'è» non cancella una data già nota per lo stesso file: un altro apparecchio (exiftool) legge più posti di Android
        if (date.isEmpty() && embedded(ctx, e.path, e.size)?.isNotEmpty() == true) return
        // una copertina vecchia (solo il giorno nel suo commento) non toglie l'ora già saputa
        embedded(ctx, e.path, e.size)?.let { if (conPiuOra(date, it)) return }
        dates[e.path.trim('/')] = "${e.size}|$date"
        datesDirty = true; daMandare = true
    }

    /** server.js `EXIF_DATE_TAGS` per le foto: DateTimeOriginal, poi CreateDate (= DateTimeDigitized), in quest'ordine
     *  ([dateExif], anche dai primi byte di una foto del cloud). "" = nessuna. */
    // col giorno anche l'ora («AAAA-MM-GGTHH:MM:SS»), se il tag la dice: nello stesso giorno l'ordine vero
    fun exifDateDi(tags: List<String?>): String = tags.firstNotNullOfOrNull { it?.let { v -> ymdOra(v) } } ?: ""

    /**
     * Il video la scrive in UTC, «20261007T001010.000Z»: si porta all'ora del telefono (un video girato
     * all'1:30 del 1° novembre in Italia è del 1° novembre, non del 31 ottobre). Come [ShotDate] per le cartelle.
     * Senza ora (solo il giorno): il giorno così com'è.
     */
    fun videoDate(raw: String?, qt: String? = null): String {
        // il giorno scritto dall'iPhone COL SUO FUSO («2024-05-31T18:58:29-0400»): è il giorno dove si è girato
        // (due video del 31/05/2024 negli Stati Uniti finivano al 1° giugno con l'ora italiana)
        if (qt != null) return qt
        if (raw == null) return ""
        try {
            LeggeData.utcVideo(raw)?.let { return mtimeDate(it)?.let { _ -> LeggeData.momentoTesto(it) } ?: "" }
        } catch (_: Exception) {}
        return Regex("""^(\d{4})(\d{2})(\d{2})""").find(raw)?.let { valid(it.groupValues[1].toInt(), it.groupValues[2].toInt(), it.groupValues[3].toInt()) } ?: ""
    }

    /** La data dell'iPhone ([LeggeData.qtCampi]) come la tiene la lista: «2024-05-31T18:58:29» (anche l'ora
     *  dell'orologio di dove si girava, come l'EXIF delle foto), il giorno solo se l'ora non c'è. null = non c'è. */
    fun qtDate(bytes: ByteArray, len: Int = bytes.size): String? = qtTesto(String(bytes, 0, len, Charsets.ISO_8859_1))
    private fun qtTesto(s: String): String? =
        LeggeData.qtCampi(s)?.let { g -> valid(g[0].toInt(), g[1].toInt(), g[2].toInt())?.let { d -> conOra(d, g[3], g[4], g[5]) } }
    /** [qtDate] da un file sul telefono: l'inizio e la fine ([LeggeData.inizioOCoda]). */
    fun qtDateOf(f: File): String? = try { LeggeData.inizioOCoda(f) { qtTesto(it) } } catch (_: Exception) { null }

    /** Da un file già sul telefono (copia «Sul telefono», provvisorio dell'anteprima). stessi testimoni della
     *  [LeggeData]: anche il terzo tag EXIF (DateTime) e i video che [kindOf] non conosce (3gp, mts, m2ts). */
    fun fileDate(f: File): String? = try {
        val ext = f.name.substringAfterLast('.', "").lowercase()
        if (kindOf(f.name) == "video" || ext == "3gp" || ext == "mts" || ext == "m2ts") {
            videoDate(dataVideoDentro(f), qtDateOf(f))
        } else exifDateDi(dateExif(f))
    } catch (_: Exception) { null }

    // server.js `parseExifDateStr`, `_validateYMD`, `parseDateFromMtime` (nome e cartella: [LeggeData], #so05)
    /** [ymd] con l'ora del tag («2024:12:19 18:10:19» → «2024-12-19T18:10:19»); senza ora (o «00:00:00» di chi
     *  non la sa) solo il giorno. */
    fun ymdOra(v: String): String? = ymd(v)?.let { d ->
        Regex("""^\s*\d{4}[:\-]\d{2}[:\-]\d{2}[ T](\d{2}):(\d{2}):(\d{2})""").find(v)?.let { m -> conOra(d, m.groupValues[1], m.groupValues[2], m.groupValues[3]) } ?: d
    }
    private fun conOra(d: String, h: String, mi: String, s: String): String {
        val a = h.toIntOrNull() ?: return d; val b = mi.toIntOrNull() ?: return d; val c = s.toIntOrNull() ?: return d
        return if (a > 23 || b > 59 || c > 59 || (a == 0 && b == 0 && c == 0)) d else "${d}T$h:$mi:$s"
    }
    fun ymd(v: String): String? = Regex("""^\s*(\d{4})[:\-](\d{2})[:\-](\d{2})""").find(v)
        ?.let { valid(it.groupValues[1].toInt(), it.groupValues[2].toInt(), it.groupValues[3].toInt()) }
    private fun valid(y: Int, m: Int, d: Int): String? =
        // dal 1995 come LeggeData.buona (prima y<2000 buttava le date vere 1995-1999 solo sul cloud)
        if (y < 1995 || y > 2099 || m < 1 || m > 12 || d < 1 || d > 31) null else String.format(java.util.Locale.ROOT, "%04d-%02d-%02d", y, m, d)
    fun mtimeDate(t: Long): String? = if (t <= 0) null else Calendar.getInstance().run {
        timeInMillis = t; valid(get(Calendar.YEAR), get(Calendar.MONTH) + 1, get(Calendar.DAY_OF_MONTH))
    }

    /**
     * Il giorno di scatto di un file del cloud e da dove viene ("utente", "exif", "name", "path", "mtime"): la [LeggeData], una
     * sola per ogni vista. [rel] = percorso dentro la base (non serve più: la cartella si legge dal percorso).
     */
    @Suppress("UNUSED_PARAMETER")
    fun shotDay(ctx: Context, e: CloudEntry, rel: String, utente: Boolean = true): Pair<String, String>? = eletta(ctx, e, utente)?.let { el ->
        LeggeData.giorno(el.ms) to when (el.fonte) {
            LeggeData.Fonte.UTENTE -> "utente"; LeggeData.Fonte.DENTRO -> "exif"; LeggeData.Fonte.NOME -> "name"
            LeggeData.Fonte.CARTELLA -> "path"; LeggeData.Fonte.OROLOGIO -> "mtime"
        }
    }

    /** La [LeggeData] per un file del cloud, con quello che si sa senza scaricarlo: il registro, la data letta dentro
     *  mentre si faceva l'anteprima (solo il giorno: mezzogiorno), il nome, la cartella, l'orologio del file.
     *  [conUtente] false = senza il registro ([publish] non cuoce la data a mano nei giorni — la mette [Index.conDate]
     *  dal registro vivo, così un undo la toglie subito invece di restare nel file fino alla lista nuova). */
    fun eletta(ctx: Context?, e: CloudEntry, conUtente: Boolean = true): LeggeData.Eletta? {
        val utente = if (conUtente) RegistroDate.attivo?.data(CorreggiData.chiaveCloud(e.path)) else null
        // senza [ctx] (un MediaItem fatto da chi non ne ha uno) la data dentro c'è solo se le date sono già lette
        // la data dentro può avere anche l'ora («AAAA-MM-GGTHH:MM:SS»): allora è un momento vero, non un giorno
        val dentro = (if (ctx != null) embedded(ctx, e.path, e.size) else embeddedGiaLetta(e.path, e.size))?.takeIf { it.isNotEmpty() }?.let { LeggeData.dentroDaTesto(it) }
        return LeggeData.elegge(utente, dentro?.first, LeggeData.nome(e.name), LeggeData.cartella(e.path.trim('/').substringBeforeLast('/', "")), e.mtime,
            utente != null && RegistroDate.attivo?.qui(CorreggiData.chiaveCloud(e.path)) == true, dentroSoloGiorno = dentro?.second != true)
    }

    /**
     * la data con cui Newest/Oldest ordinano = la stessa che si mostra (la [LeggeData]), mai il solo orologio del
     * file (in «12 2024» le foto del 9/12 esportate da OneDrive il 14/12 finivano fra quelle del 14). Zero download:
     * registro, data già letta dentro, nome, cartella; l'orologio resta l'ultimo testimone. Cartelle: l'orologio
     * (stanno comunque per nome, [Livelli.ordina]).
     */
    // un giorno senza ora prende l'ora dell'orologio se cade quel giorno ([Livelli.momento]): le foto scattate
    // insieme restano insieme (prima le date «dentro» stavano tutte a mezzogiorno e le altre all'ora vera: i «buchi»)
    fun dataOrdine(ctx: Context?, e: CloudEntry): Long = if (e.isDir) e.mtime else (eletta(ctx, e)?.ms?.let { Livelli.momento(it, e.mtime) } ?: e.mtime)

    // ------------------------------------------------------------ i file della lista

    class Built(val media: Int, val dirs: Int, val files: Int)

    /**
     * Scrive media-index.json e list-cache.tsv in `files/index-phone/` (atomici). [seed] = le date «dentro il file»
     * che un altro apparecchio ha già letto (percorso relativo → data), finché c'è: zero letture per le foto vecchie.
     */
    fun publish(ctx: Context, drive: CloudDrive, scan: Scan, seed: Map<String, String>): Built {
        loadDates(ctx)
        val pre = if (scan.base.isEmpty()) "" else scan.base + "/"
        fun rel(p: String) = p.trim('/').removePrefix(pre)
        val inside = scan.entries.filter { e -> val r = rel(e.path); r.isNotEmpty() && r.split('/').none { hidden(it) } }
        // Oggi negli anni: solo Camera/ se il cloud ce l'ha (server.js, «scelta dell'utente»), altrimenti tutto
        val footage = inside.any { it.isDir && rel(it.path) == "Camera" }
        val buckets = HashMap<String, JSONArray>(400)
        var media = 0
        var imported = 0
        for (e in inside) {
            if (e.isDir) continue
            val kind = kindOf(e.name) ?: continue
            val r = rel(e.path)
            if (footage && !r.startsWith("Camera/")) continue
            // le date che un altro apparecchio aveva già letto DENTRO il file passano una volta nelle date del telefono
            if (seed.isNotEmpty() && embedded(ctx, e.path, e.size) == null) seed[r]?.let { note(ctx, e, it); imported++ }
            // senza il registro — la data a mano la mette (e la toglie, con l'undo) Index.conDate dal registro vivo
            val (d, src) = shotDay(ctx, e, r, utente = false) ?: continue
            // anche il momento (la legge con l'ora): Whole library e On this day in fila vera nello stesso giorno
            val t = eletta(ctx, e, conUtente = false)?.ms?.let { Livelli.momento(it, e.mtime) } ?: 0L
            buckets.getOrPut(d.substring(5)) { JSONArray() }.put(JSONObject().put("path", r).put("name", e.name).put("kind", kind)
                .put("capturedDate", d).put("year", d.substring(0, 4)).put("source", src).put("t", t))
            media++
        }
        val b = JSONObject(); for ((k, v) in buckets) b.put(k, v)
        val now = System.currentTimeMillis()
        scriviAtomico(File(dir(ctx), "media-index.json"), JSONObject().put("version", 1).put("builtAt", now).put("by", "phone").put("buckets", b).toString())
        // la ricerca in tutto il cloud (server.js list-cache): una riga per voce, scritta a flusso ([ListFile]); prima un
        // albero JSON di tutto il cloud in memoria e poi un testo da 16 MB (memoria finita, #txf3)
        scriviAtomico(listFile(ctx)) { tmp -> tmp.bufferedWriter().use { w -> for (e in inside) { val r = rel(e.path)
            ListFile.row(w, r.substringBeforeLast('/', ""), e.name, e.isDir, e.size, e.mtime) } } }
        File(dir(ctx), "list-cache.json").delete()
        val built = Built(media, inside.count { it.isDir }, inside.count { !it.isDir })
        writeMeta(ctx, drive) { it.put("builtAt", now).put("scanAt", scan.at).put("base", scan.base)
            .also { m -> if (seed.isNotEmpty()) m.put("datesImported", imported) }.put("media", built.media).put("dirs", built.dirs).put("files", built.files) }
        saveDates(ctx)
        return built
    }

    // ------------------------------------------------------------ doppioni

    /**
     * server.js `runDuplicatesScan`: i file (non nascosti; #m9ac non solo foto e video) uguali byte per byte, stessa dimensione e stessa
     * impronta. L'impronta si chiede solo per i file che hanno una dimensione in comune con un altro, e si ricorda
     * (`md5.tsv`, percorso+dimensione+data): il giorno dopo si chiedono solo i nuovi.
     */
    /**
     * la forma della lista dei doppioni. Sale quando la ricerca impara qualcosa che una lista vecchia non sa (2 =
     * le parti dei lettori, #m9ac): una lista più vecchia si rifà al primo giro, senza aspettare le 6 ore né un cloud
     * cambiato — sul telefono la lista di prima di #m9ac mostrava una pagina di manga da sola accanto alla sua copertina.
     */
    const val FORMATO_DOPPIONI = 2
    /** La lista dei doppioni di questo cloud c'è ma è di una forma vecchia ([FORMATO_DOPPIONI]). */
    fun doppioniVecchi(ctx: Context, drive: CloudDrive): Boolean =
        meta(ctx, drive)?.let { it.has("dupsAt") && it.optInt("dupFormat", 1) < FORMATO_DOPPIONI } ?: false

    fun duplicates(ctx: Context, drive: CloudDrive, scan: Scan, stop: () -> Boolean): Int {
        val pre = if (scan.base.isEmpty()) "" else scan.base + "/"
        // le cartelle scelte da chi usa l'app («Hide from Duplicates») non si guardano nemmeno
        val fuori = FuoriDoppioni.leggi(ctx, drive)
        // tutti i file, non solo foto e video (lo stesso audiolibro, libro o brano in due posti); sotto [MIN_ALTRI] solo foto e video
        val media = scan.entries.filter { e -> !e.isDir && e.size > 0 && (kindOf(e.name) != null || e.size >= MIN_ALTRI) && e.path.trim('/').removePrefix(pre).split('/').none { hidden(it) }
            && !FuoriDoppioni.dentro(e.path, fuori) }
        val cand = media.groupBy { it.size }.values.filter { it.size > 1 }.flatten()
        val f = File(dir(ctx), "md5.tsv")
        val known = HashMap<String, String>()
        try { if (f.isFile) f.forEachLine { l -> l.split('\t').takeIf { it.size == 2 }?.let { known[it[0]] = it[1] } } } catch (_: Exception) {}
        fun key(e: CloudEntry) = e.path.trim('/') + "|" + e.size + "|" + e.mtime
        // un file spostato ha già la sua impronta sotto il percorso vecchio: stesso nome, dimensione e data
        val byId = HashMap<String, String>()
        for ((k, v) in known) { val p = k.split('|'); if (p.size == 3) byId[p[0].substringAfterLast('/') + "|" + p[1] + "|" + p[2]] = v }
        for (e in cand) if (key(e) !in known) byId[e.name + "|" + e.size + "|" + e.mtime]?.let { known[key(e)] = it }
        val todo = cand.filter { key(it) !in known }
        var exact = true
        if (todo.isNotEmpty() || known.size > cand.size) {
            val got = if (todo.isEmpty()) emptyMap() else try { drive.md5(todo.map { it.path }) } catch (e: Exception) { Diario.w(TAG, "md5 dal server: ${e.message}"); null }
            if (got != null) for (e in todo) got[e.path.trim('/')]?.let { known[key(e)] = it }
            else {
                exact = false // un cloud senza impronta del server: inizio e fine del file (64 KB + 64 KB)
                for (e in todo) {
                    if (stop()) break
                    try { known[key(e)] = "p:" + partial(drive, e) } catch (x: Exception) { Diario.w(TAG, "doppione ${e.name}: ${x.message}") }
                }
            }
            // si tengono solo le impronte dei candidati di oggi: i file spariti non gonfiano il file
            val now = cand.map { key(it) }.toSet()
            scriviAtomico(f, buildString { for ((k, v) in known) if (k in now) { append(k).append('\t').append(v).append('\n') } })
        }
        val uguali = cand.mapNotNull { e -> known[key(e)]?.let { (it + ":" + e.size) to e } }.groupBy({ it.first }, { it.second })
            .filterValues { it.size > 1 }
        // le copertine e le pagine che un lettore usa dove stanno (PartiApp) — si scrivono, Index non le mostra da togliere
        val cartelle = HashMap<String, MutableList<CloudEntry>>()
        if (uguali.isNotEmpty()) for (e in scan.entries) if (!e.isDir && !hidden(e.name)) cartelle.getOrPut(e.path.trim('/').substringBeforeLast('/', "")) { ArrayList() }.add(e)
        val parti = PartiApp.parti(uguali.values.toList(), cartelle)
        val groups = uguali.map { (k, l) ->
                val files = ordineDoppioni(ctx, l)
                val size = l[0].size
                JSONObject().put("hash", k.substringBeforeLast(':')).put("size", size).put("wasted", size * (l.size - 1))
                    .put("files", JSONArray().apply { files.forEach { put(JSONObject().put("path", it.path.trim('/').removePrefix(pre)).put("name", it.name).put("mtime", it.mtime)
                        .also { o -> parti[it.path.trim('/')]?.let { pa -> o.put("part", pa) } }) } })
            }.sortedByDescending { it.getLong("wasted") }
        val iso = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", java.util.Locale.ROOT).format(java.util.Date())
        scriviAtomico(File(dir(ctx), "duplicates.json"), JSONObject().put("version", 1).put("builtAt", iso).put("scope", "").put("exact", exact).put("parts", true)
            .put("totalWasted", groups.sumOf { it.getLong("wasted") }).put("groups", JSONArray(groups)).toString())
        writeMeta(ctx, drive) { it.put("dupsAt", System.currentTimeMillis()).put("dupsScanAt", scan.at).put("dupGroups", groups.size).put("dupExact", exact).put("dupFormat", FORMATO_DOPPIONI) }
        return groups.size
    }

    /** l'ordine dei file dentro un gruppo di doppioni = la [LeggeData] ([dataOrdine]), poi il percorso; prima l'orologio
     *  del file, e la copia scattata per prima ma caricata dopo finiva in fondo. Una data per voce, calcolata una volta. */
    fun ordineDoppioni(ctx: Context?, l: List<CloudEntry>): List<CloudEntry> {
        val d = l.associateWith { dataOrdine(ctx, it) }
        return l.sortedWith(compareBy<CloudEntry> { d.getValue(it) }.thenBy { it.path })
    }

    // ------------------------------------------------------------ foto quasi uguali (dal 151 Sorter)

    /** #rd07 stesso giorno, su 128 bit (misura 07/12 sui 21.266 della libreria vera: campioni a 13-25 tutti simili veri,
     *  le coppie sbagliate compaiono da 26-27 — tramonti diversi, buio). */
    const val SOGLIA_GIORNO = 24
    /** #rd07 giorni diversi: solo quasi identiche (fino a 7 la banda le garantisce tutte). */
    const val SOGLIA_SEMPRE = 7
    /** Una banda con troppe impronte uguali (migliaia di foto piatte): si salta, le prende il giro del giorno. */
    const val TETTO_BANDA = 500

    /**
     * Le foto e i video QUASI uguali (raffiche, la stessa scena scattata due volte): DUE impronte visive di 64 bit
     * ([impronte128]: dHash orizzontale 9×8 E verticale 8×9) fatte dalle ANTEPRIME già sul telefono — zero rete.
     * *  - lo stesso giorno (una raffica sta in un giorno) vicine entro [SOGLIA_GIORNO] bit su 128;
     *  - fra giorni DIVERSI (una copia ritoccata, la stessa scena rivista) solo le quasi identiche, entro
     *    [SOGLIA_SEMPRE]: le trova la banda (le 128 bit in 8 pezzi da 16: entro 7 bit un pezzo intero è per forza
     *    uguale), così 26.000 foto non diventano 338 milioni di confronti.
     * Gruppo: dentro, la migliore per prima (il file più grande, come il Sorter); il giorno del gruppo è il più vecchio.
     * Impronte ricordate in `dhash.tsv` (righe vecchie a un'impronta sola: si ricalcolano una volta).
     * I gruppi fatti SOLO di copie identiche stanno già nei doppioni esatti e qui non si ripetono.
     *
     * [anteprima] = dove sta l'anteprima già fatta di un file (percorso pieno, la sua voce nel giro): il telefono le
     * chiama per percorso ([NomiAnteprime]), il PC per percorso+misura+data (`Anteprime.chiave`). Prima il PC non
     * la chiamava mai e «Similar» c'era solo sul telefono.
     */
    fun similar(ctx: Context, drive: CloudDrive, scan: Scan,
                anteprima: (String, CloudEntry?) -> File = { p, _ -> NomiAnteprime.fileFor(ctx, p) },
                rifai: () -> Unit = {}, stop: () -> Boolean): Int {
        val pre = if (scan.base.isEmpty()) "" else scan.base + "/"
        val media = try { JSONObject(File(dir(ctx), "media-index.json").readText()).getJSONObject("buckets") } catch (_: Exception) { return 0 }
        val fuori = FuoriDoppioni.ricordate(ctx) // letta dal cloud da [duplicates], che viene prima
        val sizeOf = HashMap<String, Long>(scan.entries.size)
        val voce = HashMap<String, CloudEntry>(scan.entries.size)
        for (e in scan.entries) if (!e.isDir) { sizeOf[e.path.trim('/')] = e.size; voce[e.path.trim('/')] = e }
        val cacheF = File(dir(ctx), "dhash.tsv")
        val cache = HashMap<String, String>()
        try { if (cacheF.isFile) cacheF.forEachLine { l -> l.split('\t').takeIf { it.size == 3 }?.let { cache[it[0]] = it[1] + "|" + it[2] } } } catch (_: Exception) {}
        val fresh = HashMap<String, String>()
        class V(val full: String, val day: String, val h0: Long, val h1: Long)
        val tutte = ArrayList<V>()
        var senzaAnteprima = 0
        for (k in media.keys()) {
            val a = media.getJSONArray(k)
            for (i in 0 until a.length()) {
                if (stop()) return -1
                val o = a.getJSONObject(i)
                val full = pre + o.getString("path").trim('/')
                if (FuoriDoppioni.dentro(full, fuori)) continue
                val t = anteprima(full, voce[full])
                if (!t.isFile) { senzaAnteprima++; continue }
                val tag = t.lastModified().toString()
                // «hexH.hexV.forma»; una riga di un'altra forma (un'impronta sola, o le impronte di prima di #cl12, fatte in
                // modo diverso dal PC e dal telefono) non vale: si ricalcola
                val due = cache[t.name]?.takeIf { it.substringBefore('|') == tag }?.substringAfter('|')?.split('.')
                    ?.takeIf { it.size == 3 && it[2] == FORMATO_SIMILI.toString() }?.let { p -> p[0].toULongOrNull(16)?.let { a0 -> p[1].toULongOrNull(16)?.let { a1 -> longArrayOf(a0.toLong(), a1.toLong()) } } }
                    ?: impronte128(t) ?: continue
                fresh[t.name] = tag + "|" + java.lang.Long.toHexString(due[0]) + "." + java.lang.Long.toHexString(due[1]) + "." + FORMATO_SIMILI
                tutte += V(full, o.getString("capturedDate"), due[0], due[1])
            }
        }
        if (fresh != cache) scriviAtomico(cacheF, buildString { for ((k, v) in fresh) append(k).append('\t').append(v.replaceFirst('|', '\t')).append('\n') })
        if (senzaAnteprima > 0) Diario.i(TAG, "simili: $senzaAnteprima senza anteprima (non confrontabili)")
        // i doppioni esatti: chi sta nello stesso gruppo esatto
        val exact = HashMap<String, Int>()
        try {
            val g = JSONObject(File(dir(ctx), "duplicates.json").readText()).getJSONArray("groups")
            for (i in 0 until g.length()) { val f = g.getJSONObject(i).getJSONArray("files"); for (j in 0 until f.length()) exact[pre + f.getJSONObject(j).getString("path").trim('/')] = i }
        } catch (_: Exception) {}
        // stesse foto, stesse impronte, stesse copie esatte e
        // stesse soglie del giro di prima = gli stessi gruppi: si tengono, niente ricerca né [rifai] (l'avviso a schermo)
        // un gruppo esatto si riconosce dal suo primo percorso (l'ordine dei gruppi in duplicates.json può cambiare)
        val primaDi = HashMap<Int, String>()
        for ((p, g) in exact) primaDi[g] = primaDi[g]?.let { if (p < it) p else it } ?: p
        var chiave = 1469598103934665603L
        fun mescola(x: Long) { chiave = (chiave xor x) * 1099511628211L }
        mescola(SOGLIA_GIORNO.toLong()); mescola(SOGLIA_SEMPRE.toLong()); mescola(TETTO_BANDA.toLong())
        mescola(REGOLA_GIORNO) // la regola del giorno del gruppo è cambiata: i gruppi di prima si rifanno una volta
        for (v in tutte.sortedBy { it.full }) { mescola(v.full.hashCode().toLong()); mescola(v.day.hashCode().toLong()); mescola(v.h0); mescola(v.h1); mescola(exact[v.full]?.let { primaDi[it] }?.hashCode()?.toLong() ?: -1L); mescola(sizeOf[v.full] ?: -1L) }
        val firma = java.lang.Long.toHexString(chiave)
        val prima = meta(ctx, drive)
        if (prima != null && prima.optInt("simV") == FORMATO_SIMILI && prima.optString("simKey") == firma && File(dir(ctx), "similar.json").isFile) {
            writeMeta(ctx, drive) { it.put("simScanAt", scan.at) }
            return prima.optInt("simGroups")
        }
        rifai()
        val parent = IntArray(tutte.size) { it }
        fun root(x: Int): Int { var r = x; while (parent[r] != r) r = parent[r]; var y = x; while (parent[y] != r) { val n = parent[y]; parent[y] = r; y = n }; return r }
        fun dist(a: V, b: V) = java.lang.Long.bitCount(a.h0 xor b.h0) + java.lang.Long.bitCount(a.h1 xor b.h1)
        // lo stesso giorno: una raffica, la stessa scena
        tutte.indices.groupBy { tutte[it].day }.values.forEach { l ->
            for (i in l.indices) for (j in i + 1 until l.size)
                if (dist(tutte[l[i]], tutte[l[j]]) <= SOGLIA_GIORNO) parent[root(l[i])] = root(l[j])
        }
        // giorni diversi: solo le quasi identiche, per banda (8 pezzi da 16 bit).
        // Un'immagine quasi uniforme (nera, cielo vuoto: gradienti a zero) somiglia a OGNI altra uniforme → fuori da
        // questo giro (misura 07/12: nere di giorni diversi appaiate); lo stesso giorno restano (una raffica nera si pulisce insieme)
        fun piatta(v: V) = java.lang.Long.bitCount(v.h0).let { it <= 3 || it >= 61 } || java.lang.Long.bitCount(v.h1).let { it <= 3 || it >= 61 }
        val bande = HashMap<Long, MutableList<Int>>()
        for (idx in tutte.indices) { val v = tutte[idx]; if (piatta(v)) continue; for (b in 0 until 8) {
            val pezzo = (if (b < 4) v.h0 ushr (b * 16) else v.h1 ushr ((b - 4) * 16)) and 0xffffL
            bande.getOrPut((b.toLong() shl 16) or pezzo) { ArrayList() } += idx
        } }
        for (l in bande.values) {
            if (l.size < 2 || l.size > TETTO_BANDA) continue
            for (i in l.indices) for (j in i + 1 until l.size) {
                if (root(l[i]) == root(l[j])) continue
                if (dist(tutte[l[i]], tutte[l[j]]) <= SOGLIA_SEMPRE) parent[root(l[i])] = root(l[j])
            }
        }
        val groups = ArrayList<JSONObject>()
        tutte.indices.groupBy { root(it) }.values.filter { it.size > 1 }.forEach { idx ->
            val paths = idx.map { tutte[it].full }
            if (paths.mapNotNull { exact[it] }.let { e -> e.size == paths.size && e.toSet().size == 1 }) return@forEach // tutte copie identiche
            val files = paths.sortedWith(compareByDescending<String> { sizeOf[it] ?: 0 }.thenBy { it })
            groups += JSONObject().put("day", giornoDelGruppo(idx.map { tutte[it].day })).put("files", JSONArray().apply { files.forEach { put(JSONObject().put("path", it.removePrefix(pre)).put("size", sizeOf[it] ?: -1)) } })
        }
        groups.sortByDescending { it.getString("day") }
        scriviAtomico(File(dir(ctx), "similar.json"), JSONObject().put("version", 2).put("builtAt", System.currentTimeMillis()).put("bits", SOGLIA_GIORNO).put("groups", JSONArray(groups)).toString())
        // simV = la forma delle impronte ([FORMATO_SIMILI]): una lista con la forma vecchia si rifà una volta
        writeMeta(ctx, drive) { it.put("simScanAt", scan.at).put("simGroups", groups.size).put("simV", FORMATO_SIMILI).put("simKey", firma) } // per [Index.hasSimilar], senza leggere la lista
        return groups.size
    }

    /**
     * La forma delle impronte di Similar: 2 = due assi; 3 = #cl12, la riduzione uguale su PC e telefono
     * ([impronteDi]). Sale quando le impronte cambiano: le righe di `dhash.tsv` e la lista di un'altra forma si rifanno,
     * una volta, al primo giro (telefono: anche a cloud fermo, [similiVecchi]).
     */
    const val FORMATO_SIMILI = 3
    /** La lista di Similar di questo cloud c'è ma è di una forma vecchia ([FORMATO_SIMILI]). */
    fun similiVecchi(ctx: Context, drive: CloudDrive): Boolean =
        meta(ctx, drive)?.let { it.has("simGroups") && it.optInt("simV", 1) < FORMATO_SIMILI } ?: false

    /** La versione della regola di [giornoDelGruppo] (entra nella firma dei simili: cambiarla rifà i gruppi una volta). */
    private const val REGOLA_GIORNO = 2L

    /**
     * #cl12 il giorno di un gruppo di simili = il giorno più rappresentato fra i suoi membri; a pari merito il più
     * nuovo. Prima era il più vecchio ([minOf]): un gruppo a cavallo di più giorni si intitolava con un giorno
     * diverso da quello delle foto che mostrava (una copia ritoccata di anni prima bastava a spostarlo).
     */
    fun giornoDelGruppo(giorni: List<String>): String =
        giorni.groupingBy { it }.eachCount().entries.maxWithOrNull(compareBy<Map.Entry<String, Int>> { it.value }.thenBy { it.key })?.key ?: ""

    /** dHash di un'anteprima: letta piccola, ridotta a 9×8, ogni punto confrontato col vicino a destra ([impronta9x8]). */
    fun dhash(f: File): Long? = impronta9x8(f)

    private fun partial(drive: CloudDrive, e: CloudEntry): String {
        val md = MessageDigest.getInstance("SHA-1")
        val n = 64 * 1024L
        drive.open(e, 0, minOf(e.size, n) - 1).use { md.update(it.readBytes()) }
        if (e.size > n) drive.open(e, maxOf(n, e.size - n), e.size - 1).use { md.update(it.readBytes()) }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    // ------------------------------------------------------------ i preferiti di un altro programma → stelle dell'app

    /**
     * Una volta sola: i preferiti di un altro programma diventano stelle dell'app. Quelli spostati si ritrovano
     * per NOME, solo se il nome è unico nel cloud; gli altri restano elencati in `meta.json` («missing»).
     */
    fun importMachineFavorites(ctx: Context, drive: CloudDrive, scan: Scan, machine: List<String>, none: Boolean = false) {
        // [none] = il cloud ha detto che non ci sono preferiti di un altro programma da prendere: fatto (0), non si richiede più
        if (meta(ctx, drive)?.has("favsImported") == true || (machine.isEmpty() && !none)) return
        val pre = if (scan.base.isEmpty()) "" else scan.base + "/"
        val files = scan.entries.filter { !it.isDir }
        val byPath = files.associateBy { it.path.trim('/') }
        val byName = files.groupBy { it.name }
        val moved = JSONArray(); val missing = JSONArray(); var kept = 0
        for (p in machine) {
            val full = pre + p.trim('/')
            val hit = byPath[full]?.path ?: byName[full.substringAfterLast('/')]?.singleOrNull()?.path?.also {
                moved.put(JSONObject().put("from", full).put("to", it))
            }
            if (hit == null) { missing.put(full); continue }
            Ospite.stella(ctx, Chiavi.cloud(hit)); kept++
        }
        writeMeta(ctx, drive) { it.put("favsImported", System.currentTimeMillis()).put("favsKept", kept).put("favsMoved", moved).put("favsMissing", missing) }
    }

    // ------------------------------------------------------------ stato e confronto col Pi

    private fun metaFile(ctx: Context) = File(dir(ctx), "meta.json")
    private fun who(drive: CloudDrive) = drive.label

    /** La scheda della lista per QUESTO cloud (un altro cloud collegato = lista da rifare). */
    fun meta(ctx: Context, drive: CloudDrive): JSONObject? = try {
        JSONObject(metaFile(ctx).readText()).takeIf { it.optString("cloud") == who(drive) }
    } catch (_: Exception) { null }

    @Synchronized private fun writeMeta(ctx: Context, drive: CloudDrive, edit: (JSONObject) -> Unit) {
        val m = meta(ctx, drive) ?: JSONObject().put("cloud", who(drive))
        edit(m)
        scriviAtomico(metaFile(ctx), m.toString())
    }

    /** La lista del telefono è pronta per questo cloud? Allora [Index] legge lei e non quella di un altro apparecchio. */
    fun ready(ctx: Context, drive: CloudDrive): Boolean = meta(ctx, drive)?.has("builtAt") == true && File(dir(ctx), "media-index.json").isFile

    /** Le date «dentro il file» che un altro apparecchio ha già letto (source = exif), per non rileggere 16.000 foto. */
    fun seedFrom(pi: String?): Map<String, String> {
        if (pi == null) return emptyMap()
        return try {
            val out = HashMap<String, String>(32_000); val b = JSONObject(pi).getJSONObject("buckets")
            for (k in b.keys()) { val a = b.getJSONArray(k); for (i in 0 until a.length()) a.getJSONObject(i).let { o ->
                if (o.optString("source") == "exif") out[o.getString("path").trim('/')] = o.getString("capturedDate") } }
            out
        } catch (_: Exception) { emptyMap() }
    }
}
