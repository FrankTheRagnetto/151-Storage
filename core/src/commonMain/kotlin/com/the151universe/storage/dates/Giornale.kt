package com.the151universe.storage

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.Instant
import java.time.ZoneId

/**
 * #8uqu — il giornale del giorno («la pagina del giorno: giornale del riordino»). Due file nella radice del
 * cloud, accanto a `.151-storage-seen.json`, letti dalla pagina Today di un altro programma (il contratto non si cambia):
 *
 *  1. cosa ha fatto l'utente ogni giorno, UN file per apparecchio (mai due che scrivono lo stesso file):
 *     `.151-storage-journal-<dev>.json` = {"v":1,"dev":"pc-…","days":{"2026-12-08":{"kept","starred","deleted","bytes","moved"}}}.
 *     Giorno = data LOCALE del gesto. kept = chiavi accese adesso in [Visti] (A), starred = accese in [Stelle] (S),
 *     deleted/bytes = cose mandate nel cestino del cloud ([FolderTrash]) con la loro misura, moved = spostate in
 *     un'altra cartella ([CloudState.moved]; una rinomina nella stessa cartella non è uno spostamento, una cartella
 *     spostata conta 1). Solo le cose del cloud. È un giornale di gesti: non scende mai.
 *     La copia qui (`journal.json` nella cartella dei dati, atomico a ogni gesto) sale nel cloud quando si allineano
 *     visti o stelle ([sali]: solo se è cambiata).
 *  2. lo stato delle foto per GIORNO DI SCATTO, `.151-storage-days.json` = {"v":1,"at","by","total":{"media","judged"},
 *     "shot":{"2021-01-05":[media, giudicate]}}: rifatto ogni volta dalle fonti ([Index.giorniScatto]: la lista con le
 *     date sistemate a mano, dove stanno i file adesso; visti; stelle), mai a pezzi. Lo scrive il PC ([giorni] +
 *     [pubblicaGiorni]), e solo se il contenuto è cambiato («at» a parte).
 *
 * [attivo] nullo (le prove che non lo vogliono) = nessun conto.
 */
class Giornale(private val dir: File, tipo: String) {
    companion object {
        const val FILE = "journal.json"
        const val ID = "journal-id"
        const val GIORNI = ".151-storage-days.json"
        fun remoto(dev: String) = ".151-storage-journal-$dev.json"
        /** Il giornale dell'app accesa (lo mette l'avvio del PC e del telefono); null nelle prove che non lo vogliono. */
        @Volatile var attivo: Giornale? = null

        /** Le cinque voci di un giorno, nell'ordine del contratto. */
        val CAMPI = listOf("kept", "starred", "deleted", "bytes", "moved")
        private const val KEPT = 0; private const val STARRED = 1; private const val DELETED = 2; private const val BYTES = 3; private const val MOVED = 4

        /** Il giorno LOCALE di un momento («2026-12-08»). */
        fun giorno(ms: Long): String = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate().toString()

        /** il giorno che l'utente sta vivendo, sveglia→sonno. Un gesto prima delle 06:00
         *  (ancora sveglio dopo mezzanotte) va alla sera prima: lo stesso taglio della pagina del giorno di un altro programma. */
        const val TAGLIO_H = 6
        fun giornoSveglio(ms: Long, zona: ZoneId = ZoneId.systemDefault()): String {
            val t = Instant.ofEpochMilli(ms).atZone(zona)
            return (if (t.hour < TAGLIO_H) t.toLocalDate().minusDays(1) else t.toLocalDate()).toString()
        }

        private fun cloud(k: String) = k.startsWith(Chiavi.CLOUD)
        private val GIORNO = Regex("""\d{4}-\d{2}-\d{2}""")

        // ---- i ganci dei gesti (Visti, Stelle, cestino, CloudState): niente se non c'è un giornale acceso

        fun tenute(n: Int, now: Long = System.currentTimeMillis()) { if (n > 0) attivo?.conta(KEPT, n.toLong(), now) }
        fun stellate(n: Int, now: Long = System.currentTimeMillis()) { if (n > 0) attivo?.conta(STARRED, n.toLong(), now) }
        fun cestinata(bytes: Long, now: Long = System.currentTimeMillis()) { attivo?.conta(DELETED, 1, now, bytes.coerceAtLeast(0)) }
        /** [da] → [a] (percorsi dalla radice del cloud): conta solo se cambia la cartella, non per una rinomina lì dentro. */
        fun spostata(da: String, a: String, now: Long = System.currentTimeMillis()) {
            val f = da.trim('/'); val t = a.trim('/')
            if (f == t || f.substringBeforeLast('/', "") == t.substringBeforeLast('/', "")) return
            attivo?.conta(MOVED, 1, now)
        }
        /** Quante di [keys] sono del cloud e prima erano spente ([prima]: acceso adesso?). */
        fun nuoveAccese(keys: Collection<String>, prima: (String) -> Boolean): Int = keys.toSet().count { cloud(it) && !prima(it) }

        // ---- i giorni di scatto

        /** giudicata = tenuta (A) o con la stella (S), come [Giudizio]. Una voce senza giorno leggibile conta solo nel totale. */
        fun giorni(voci: Iterable<Pair<String, String>>, giudicata: (String) -> Boolean): Giorni {
            val m = java.util.TreeMap<String, IntArray>()
            var media = 0; var giudicate = 0
            val viste = HashSet<String>()
            for ((k, d) in voci) {
                if (!viste.add(k)) continue
                val g = giudicata(k)
                media++; if (g) giudicate++
                if (!GIORNO.matches(d)) continue
                val a = m.getOrPut(d) { IntArray(2) }
                a[0]++; if (g) a[1]++
            }
            return Giorni(media, giudicate, m)
        }

        /** L'ultima firma scritta (o trovata) lassù: lo stesso conto non rilegge né riscrive il cloud. */
        @Volatile private var ultimaFirma: String? = null

        /** Scrive [g] nel cloud se lassù c'è altro (l'ora «at» non conta). true = scritto. */
        fun pubblicaGiorni(drive: CloudDrive, by: String, g: Giorni, now: Long = System.currentTimeMillis()): Boolean {
            val f = drive.label + "|" + g.firma(by)
            if (f == ultimaFirma) return false
            val lassu = try { drive.readSmall(GIORNI)?.let { JSONObject(String(it)) } } catch (_: Exception) { null }
            if (lassu != null && Giorni.da(lassu)?.firma(lassu.optString("by")) == g.firma(by)) { ultimaFirma = f; return false }
            drive.putSmall(GIORNI, g.json(by, now).toString().toByteArray())
            ultimaFirma = f
            return true
        }

        /** Per le prove: dimentica l'ultima scrittura. */
        fun dimenticaGiorni() { ultimaFirma = null }
    }

    /** Il contenuto del file dei giorni, senza «at» e «by»: [voci] = (chiave «cloud:…», giorno di scatto). */
    class Giorni(val media: Int, val giudicate: Int, val shot: java.util.SortedMap<String, IntArray>) {
        /** Il testo di confronto: due conti uguali danno lo stesso testo, qualunque sia l'ordine in cui sono arrivati. */
        fun firma(by: String): String = StringBuilder().apply {
            append(by).append('|').append(media).append('|').append(giudicate)
            for ((d, a) in shot) append('|').append(d).append(':').append(a[0]).append(',').append(a[1])
        }.toString()

        fun json(by: String, at: Long): JSONObject {
            val s = JSONObject()
            for ((d, a) in shot) s.put(d, JSONArray().put(a[0]).put(a[1]))
            return JSONObject().put("v", 1).put("at", at).put("by", by)
                .put("total", JSONObject().put("media", media).put("judged", giudicate)).put("shot", s)
        }

        companion object {
            fun da(o: JSONObject): Giorni? = try {
                val t = o.getJSONObject("total"); val s = o.getJSONObject("shot")
                val m = java.util.TreeMap<String, IntArray>()
                for (d in s.keys()) s.getJSONArray(d).let { a -> m[d] = intArrayOf(a.getInt(0), a.getInt(1)) }
                Giorni(t.getInt("media"), t.getInt("judged"), m)
            } catch (_: Exception) { null }
        }
    }

    private val lock = Any()
    /** giorno → le cinque voci */
    private var giorni: java.util.TreeMap<String, LongArray>? = null
    @Volatile var versione = 0L; private set
    @Volatile private var salita = -1L
    @Volatile private var unito = false

    /** L'apparecchio: «pc-…» o «phone-…», fatto una volta e tenuto nella cartella dei dati. */
    val dev: String by lazy {
        val f = File(dir, ID)
        val c = try { f.readText().trim() } catch (_: Exception) { "" }
        if (c.matches(Regex("""[a-z]+-[a-z0-9]{4,}"""))) c else {
            val n = "$tipo-" + (1..8).map { "abcdefghijklmnopqrstuvwxyz0123456789".random() }.joinToString("")
            dir.mkdirs(); scriviAtomico(f, n); n
        }
    }

    private fun file() = File(dir, FILE)

    private fun load(): java.util.TreeMap<String, LongArray> {
        giorni?.let { return it }
        val m = java.util.TreeMap<String, LongArray>()
        try { leggi(JSONObject(file().readText()), m) } catch (_: Exception) {}
        giorni = m
        return m
    }

    private fun leggi(o: JSONObject, into: MutableMap<String, LongArray>) {
        val d = o.optJSONObject("days") ?: return
        for (k in d.keys()) { val g = d.optJSONObject(k) ?: continue; into[k] = LongArray(CAMPI.size) { i -> g.optLong(CAMPI[i]) } }
    }

    private fun json(): JSONObject {
        val d = JSONObject()
        for ((k, a) in load()) d.put(k, JSONObject().apply { for (i in CAMPI.indices) put(CAMPI[i], a[i]) })
        return JSONObject().put("v", 1).put("dev", dev).put("days", d)
    }

    private fun salva() { dir.mkdirs(); scriviAtomico(file(), json().toString()); versione++ }

    /** Un gesto: [n] in più nella voce [campo] del giorno di [now] (e [bytes] se è il cestino). Solo in su. */
    fun conta(campo: Int, n: Long, now: Long = System.currentTimeMillis(), bytes: Long = 0) {
        if (n <= 0 && bytes <= 0) return
        synchronized(lock) {
            val a = load().getOrPut(giornoSveglio(now)) { LongArray(CAMPI.size) }
            a[campo] += n.coerceAtLeast(0)
            if (bytes > 0) a[BYTES] += bytes
            salva()
        }
    }

    /** Il giorno [d] («2026-12-08»): kept, starred, deleted, bytes, moved (zeri se niente). */
    fun di(d: String): Map<String, Long> = synchronized(lock) { load()[d] }.let { a -> CAMPI.indices.associate { CAMPI[it] to (a?.get(it) ?: 0L) } }

    /**
     * Sale il proprio file nel cloud se è cambiato dall'ultima volta. La prima volta di ogni accensione legge quello lassù
     * e tiene il più grande voce per voce (una cartella dei dati rifatta non fa scendere il giornale). true = scritto.
     */
    fun sali(drive: CloudDrive): Boolean {
        if (!unito) {
            val lassu = try { drive.readSmall(remoto(dev))?.let { JSONObject(String(it)) } } catch (_: Exception) { return false }
            synchronized(lock) {
                if (lassu != null) {
                    val r = HashMap<String, LongArray>(); leggi(lassu, r)
                    val m = load(); var c = false
                    for ((d, a) in r) { val q = m.getOrPut(d) { c = true; LongArray(CAMPI.size) }; for (i in a.indices) if (a[i] > q[i]) { q[i] = a[i]; c = true } }
                    if (c) salva()
                    if (!c && json().toString() == lassu.toString()) salita = versione
                }
                unito = true
            }
        }
        val (v, testo) = synchronized(lock) { if (versione == salita) return false; versione to json().toString() }
        return try { drive.putSmall(remoto(dev), testo.toByteArray()); salita = v; true }
        catch (e: Exception) { Diario.w("151Storage", "giornale: cloud non scritto: ${e.message}"); false }
    }
}
