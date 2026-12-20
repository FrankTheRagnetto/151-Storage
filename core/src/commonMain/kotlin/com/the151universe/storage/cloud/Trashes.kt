package com.the151universe.storage

import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * Il cestino del cloud, fatto dall'app da sola: una cartella sua nel cloud, `.151-storage-trash/`:
 *    `.151-storage-trash/<id>/<nome>` + `.151-storage-trash/<id>/meta.json` {id, origRel, name, type, size, deletedAt ISO},
 *    id = millisecondi in base 36 + «-» + 6 caratteri a caso, ripristino accanto con «-restored-<ms>» se il posto è preso.
 * Svuotamento da solo 30 giorni dopo `deletedAt`: a ogni apertura del Cestino e una volta al giorno all'apertura
 * dell'app. Una voce senza scheda non si tocca mai (non si sa quando è stata buttata).
 */
/** [loc] = dove sta adesso nel cloud (dentro il cestino), per l'anteprima e il ripristino. */
class TrashItem(val id: String, val name: String, val origRel: String, val isDir: Boolean, val size: Long, val deletedAt: Long, val loc: String = "")

interface CloudTrash {
    fun delete(items: List<CloudEntry>)
    fun list(): List<TrashItem>
    fun restore(item: TrashItem): String
    fun purge(item: TrashItem)
    val machine: Boolean
}

object Trashes {
    const val OWN_DIR = ".151-storage-trash"
    private const val DAYS = 30L

    /** La radice del cloud contiene `active/` (account principale della Storage cloud) o è già `active/` (sotto-account)? */
    fun activePrefix(drive: CloudDrive): String =
        if (try { drive.resolveDir("active", create = false) != null } catch (_: Exception) { false }) "active/" else ""

    /** C'è il cestino che usava un altro programma (o gli indici notturni di un altro apparecchio)? Allora si usa quello. */
    private fun hasMachineTrash(drive: CloudDrive, prefix: String) =
        // si guarda il CLOUD, non la lista in memoria: dalla 0.9.8 la lista la fa il telefono su qualunque cloud), e «c'è una lista» non vuol più dire «è il cloud di un altro programma» (run-trash A, 09/10)
        listOf(prefix + ".trash", prefix + ".151-index").any { d -> try { drive.resolveDir(d, create = false) != null } catch (_: Exception) { false } }

    /** le schede del cestino già lette da [FolderTrash.dopo], per cloud e cartella: voce → (origRel, quando). */
    internal val schede = java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.ConcurrentHashMap<String, Pair<String, Long>>>()

    /** Il cestino di questo cloud. Fuori dal thread principale. */
    fun forDrive(drive: CloudDrive): FolderTrash {
        val p = activePrefix(drive)
        return if (hasMachineTrash(drive, p)) FolderTrash(drive, p + ".trash", p, shared = true) else FolderTrash(drive, OWN_DIR, "", shared = false)
    }

    fun iso(t: Long): String = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(java.util.Date(t))
    fun parseIso(s: String): Long = try {
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }.parse(s.take(19))?.time ?: 0
    } catch (_: Exception) { 0 }

    fun expired(t: Long) = t > 0 && System.currentTimeMillis() - t > DAYS * 86_400_000L

    /** Il momento scritto nel nome di una voce ([newId]: millisecondi in base 36 + «-…»); 0 = il nome non lo dice. */
    fun idTime(id: String, now: Long = System.currentTimeMillis()): Long {
        val t = id.substringBefore('-').takeIf { it.isNotEmpty() && it.length < id.length }?.toLongOrNull(36) ?: return 0
        return if (t in 1_500_000_000_000L..now + 86_400_000L) t else 0
    }

    /**
     * Va aperta (letta la sua scheda) per sapere se è scaduta? Sì se il nome non dice quando, o se dice più di 29 giorni.
     * Con migliaia di voci nel cestino e poche scadute, il giro leggeva tutte le schede a ogni apertura (e, chiuso
     * prima di finire da Android, ricominciava la volta dopo: processore e rete in sottofondo).
     */
    fun daAprire(id: String, now: Long = System.currentTimeMillis()): Boolean {
        val t = idTime(id, now)
        return t == 0L || now - t > (DAYS - 1) * 86_400_000L
    }

    /** Come un altro programma: millisecondi in base 36 + «-» + 6 caratteri a caso. */
    fun newId(): String = System.currentTimeMillis().toString(36) + "-" + (1..6).map { "0123456789abcdefghijklmnopqrstuvwxyz".random() }.joinToString("")
}

/** Un cestino in una cartella del cloud: [dir] dalla radice, [prefix] da togliere per `origRel` («active/»). */
class FolderTrash(private val drive: CloudDrive, private val dir: String, private val prefix: String, val shared: Boolean) : CloudTrash {
    override val machine get() = shared

    override fun delete(items: List<CloudEntry>) { for (e in items) deleteOne(e) }

    /** La cartella del cestino dalla radice del cloud (`.trash`, `active/.trash`, `.151-storage-trash`). */
    val dirPath: String get() = dir

    /** Un elemento nel cestino; torna dove sta la sua voce (`<cestino>/<id>`), per riprenderlo (il Sorter del cloud). */
    fun deleteOne(e: CloudEntry): String {
        run {
            val full = e.path.trim('/')
            if (prefix.isNotEmpty() && !full.startsWith(prefix)) throw CloudException("This is outside the folder with the trash", retry = false)
            val id = Trashes.newId()
            val entry = "$dir/$id"
            drive.resolveDir(entry, create = true)
            // come un altro programma: prima il file nel cestino, poi la scheda; se la scheda non si scrive il file torna al suo posto
            drive.moveTo(e, entry, e.name)
            val meta = JSONObject().put("id", id).put("origRel", full.removePrefix(prefix)).put("name", e.name)
                .put("type", if (e.isDir) "directory" else "file").put("size", if (e.isDir) 0 else e.size.coerceAtLeast(0))
                .put("deletedAt", Trashes.iso(System.currentTimeMillis()))
            try { drive.putSmall("$entry/meta.json", meta.toString().toByteArray()) } catch (x: Exception) {
                try { drive.putSmall("$entry/meta.json", meta.toString().toByteArray()) } catch (_: Exception) {
                    val moved = CloudEntry(WebDav.encPath("$entry/${e.name}").let { if (e.isDir) it else it.trimEnd('/') }, e.name, e.isDir, e.size, 0, null, "$entry/${e.name}")
                    try { drive.moveTo(moved, full.substringBeforeLast('/', ""), e.name); drive.deletePath(entry, isDir = true) } catch (_: Exception) {}
                    throw x
                }
            }
            // nel giornale del giorno, con la sua misura (una cartella conta 1)
            Giornale.cestinata(if (e.isDir) 0 else e.size)
            return entry
        }
    }

    override fun list(): List<TrashItem> {
        val out = ArrayList<TrashItem>()
        // tutte le schede in UNA richiesta dove il cloud lo sa fare ([CloudDrive.readDentro]), se no l'elenco e poi
        // le schede in poche richieste ([CloudDrive.readMany]); prima una per voce: 3503 voci = il cestino non si apriva
        val schede = drive.readDentro(dir, "meta.json") ?: run {
            val root = drive.resolveDir(dir, create = false) ?: return emptyList()
            drive.readMany(drive.list(root, dir).filter { it.isDir }.map { "$dir/${it.name}/meta.json" })
        }
        for ((k, bytes) in schede) {
            val id = k.removePrefix("$dir/").removeSuffix("/meta.json").takeIf { k.startsWith("$dir/") && it.isNotEmpty() && "/" !in it } ?: continue
            val m = try { JSONObject(String(bytes, Charsets.UTF_8)) } catch (_: Exception) { null } ?: continue
            // l'id è il nome VERO della cartella nel cestino, non quello scritto nella scheda: una scheda rovinata
            // («», «..») farebbe cancellare per sempre il posto sbagliato
            out += TrashItem(id, m.optString("name"), prefix + m.optString("origRel"), m.optString("type") == "directory",
                // la scheda senza «deletedAt» (o illeggibile): l'ora scritta nel nome della voce ([Trashes.idTime]);
                // nessuna delle due = 0 («—» a schermo), mai la data del file spacciata per quella del cestino
                m.optLong("size"), Trashes.parseIso(m.optString("deletedAt")).takeIf { it > 0 } ?: Trashes.idTime(id), "$dir/$id/${m.optString("name")}")
        }
        val (old, keep) = out.partition { Trashes.expired(it.deletedAt) }
        old.forEach { try { purge(it) } catch (_: Exception) {} }
        return keep.sortedByDescending { it.deletedAt }
    }

    /**
     * i percorsi pieni (dalla radice del cloud) di ciò che è entrato nel cestino dopo [t], da qualunque apparecchio,
     * con quando. L'ora è nel nome della voce ([Trashes.idTime]): un elenco, poi le schede delle sole voci nuove.
     */
    fun dopo(t: Long): Map<String, Long> {
        val root = drive.resolveDir(dir, create = false) ?: return emptyMap()
        val nuove = drive.list(root, dir).filter { it.isDir && Trashes.idTime(it.name).let { x -> x == 0L || x > t } }
        if (nuove.isEmpty()) return emptyMap()
        // una scheda nel cestino non cambia mai: letta una volta, ricordata (il PC chiede ogni minuto)
        val memo = Trashes.schede.getOrPut(drive.label + "|" + dir) { java.util.concurrent.ConcurrentHashMap() }
        val daLeggere = nuove.filter { !memo.containsKey(it.name) }
        if (daLeggere.isNotEmpty()) for ((k, bytes) in drive.readMany(daLeggere.map { "$dir/${it.name}/meta.json" })) {
            val m = try { JSONObject(String(bytes, Charsets.UTF_8)) } catch (_: Exception) { continue }
            val id = k.removePrefix("$dir/").substringBefore('/')
            // l'ora del nome è al millesimo, quella della scheda al secondo
            val quando = Trashes.idTime(id).takeIf { it > 0 } ?: Trashes.parseIso(m.optString("deletedAt"))
            memo[id] = m.optString("origRel").trim('/') to quando
        }
        val out = HashMap<String, Long>()
        for (e in nuove) memo[e.name]?.let { (rel, quando) -> if (quando > t && rel.isNotEmpty()) out[prefix + rel] = quando }
        return out
    }

    override fun restore(item: TrashItem): String {
        val src = CloudEntry(WebDav.encPath("$dir/${item.id}/${item.name}").let { if (item.isDir) it else it.trimEnd('/') },
            item.name, item.isDir, item.size, 0, null, "$dir/${item.id}/${item.name}")
        if (drive.info(src.ref) == null) throw CloudException("The file isn't in the trash any more", retry = false)
        val parent = item.origRel.trim('/').substringBeforeLast('/', "")
        val there = try { drive.resolveDir(parent, create = true)?.let { r -> drive.list(r, parent).map { it.name }.toSet() } } catch (_: Exception) { null } ?: emptySet()
        // se al suo posto c'è già qualcosa, accanto con «-restored-<ms>»
        val name = if (item.name !in there) item.name else {
            val dot = item.name.lastIndexOf('.').takeIf { it > 0 && !item.isDir } ?: item.name.length
            item.name.substring(0, dot) + "-restored-" + System.currentTimeMillis() + item.name.substring(dot)
        }
        drive.moveTo(src, parent, name)
        drive.deletePath("$dir/${item.id}", isDir = true)
        return if (parent.isEmpty()) name else "$parent/$name"
    }

    override fun purge(item: TrashItem) = drive.deletePath("$dir/${item.id}", isDir = true)

    /** Il giro di pulizia: legge la scheda solo delle voci che possono essere scadute ([Trashes.daAprire]). Quante tolte. */
    fun sweep(): Int {
        val root = drive.resolveDir(dir, create = false) ?: return 0
        var tolte = 0
        for (d in drive.list(root, dir).filter { it.isDir && Trashes.daAprire(it.name) }) {
            val m = try { drive.readSmall("$dir/${d.name}/meta.json")?.let { JSONObject(String(it)) } } catch (_: Exception) { null } ?: continue
            val quando = Trashes.parseIso(m.optString("deletedAt"))
            if (!Trashes.expired(quando)) continue
            try { purge(TrashItem(d.name, m.optString("name"), m.optString("origRel"), m.optString("type") == "directory",
                m.optLong("size"), quando, "$dir/${d.name}/${m.optString("name")}")); tolte++ } catch (_: Exception) {}
        }
        return tolte
    }
}
