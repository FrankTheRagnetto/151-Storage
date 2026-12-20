package com.the151universe.storage

import org.json.JSONObject
import java.io.File

/**
 * #so05 — Le date sistemate a mano dall'utente, quando non si possono scrivere DENTRO il file (un file del cloud: mai sopra un
 * file del cloud; un video; una foto senza il posto della data). Come le stelle ([Stelle]): sull'apparecchio (`dates.json`,
 * atomico) E nel cloud (`.151-storage-dates.json` alla radice, nascosto) per le chiavi «cloud:…»; voce per voce vince la più
 * recente, anche quando è un «tolta». Le chiavi «file:…» (un file del solo PC o del solo telefono) restano dove stanno.
 * Ogni cambio scrive PRIMA una riga nel giornale (`dates-journal.jsonl`): il gesto si annulla, anche dopo aver chiuso l'app.
 * Segue rinomine e spostamenti ([sposta], [riscrivi]), come le stelle. È il primo testimone della [LeggeData].
 */
class RegistroDate(private val dir: File) {
    companion object {
        const val FILE = "dates.json"
        const val REMOTE = ".151-storage-dates.json"
        const val GIORNALE = "dates-journal.jsonl"
        /** Il registro dell'app accesa (lo mette l'avvio del PC e del telefono); null nelle prove che non lo vogliono. */
        @Volatile var attivo: RegistroDate? = null
        /** Chi mostra le date (On this day, l'elenco) sa che qualcosa è cambiato e rilegge. */
        @Volatile var cambiato: () -> Unit = {}
    }

    /** [ms] null = tolta (torna a valere la legge); [at] = quando è stata decisa; [orologio] = l'orologio del file prima
     *  della prima correzione (viaggia con la voce: l'undo da un altro apparecchio lo rimette uguale). */
    class Voce(val ms: Long?, val at: Long, val orologio: Long? = null,
               /** #dt06 «It belongs here»: l'utente ha detto che la foto sta bene nella sua cartella anche se la data è di un altro
                *  mese (un viaggio a cavallo di due mesi). Vale per QUELLA cartella: spostata o rinominata, si spegne. */
               val qui: Boolean = false)

    private val lock = Any()
    @Volatile private var voci: LinkedHashMap<String, Voce>? = null
    /** L'ultimo invio al cloud è riuscito? (null = mai provato) */
    @Volatile var inviato: Boolean? = null; private set
    /** Sale a ogni cambio: chi tiene una vista calcolata sa quando rifarla. */
    @Volatile var versione = 0L; private set

    private fun file() = File(dir, FILE)

    private fun load(): LinkedHashMap<String, Voce> {
        voci?.let { return it }
        synchronized(lock) {
            voci?.let { return it }
            val m = LinkedHashMap<String, Voce>()
            try { leggi(JSONObject(file().readText()), m) } catch (_: Exception) {}
            voci = m
            return m
        }
    }

    private fun leggi(o: JSONObject, into: MutableMap<String, Voce>) {
        val s = o.optJSONObject("dates") ?: return
        for (k in s.keys()) s.getJSONObject(k).let { v -> into[k] = Voce(if (v.has("ms") && !v.isNull("ms")) v.getLong("ms") else null, v.optLong("at"), v.optLong("orologio", 0L).takeIf { it > 0 }, v.optBoolean("qui")) }
    }

    private fun json(soloCloud: Boolean): JSONObject {
        val s = JSONObject()
        for ((k, v) in load()) if (!soloCloud || k.startsWith(Chiavi.CLOUD)) s.put(k, JSONObject().put("ms", v.ms ?: JSONObject.NULL).put("at", v.at).also { o -> v.orologio?.let { o.put("orologio", it) }; if (v.qui) o.put("qui", true) })
        return JSONObject().put("v", 1).put("dates", s)
    }

    private fun salva() { scriviAtomico(file(), json(false).toString()); versione++ }

    /** La data scelta a mano per [k], o null (vale la legge). */
    fun data(k: String): Long? = load()[k]?.ms

    /** l'utente ha detto «sta bene qui» per [k] (data di un altro mese, cartella giusta). */
    fun qui(k: String): Boolean = load()[k]?.let { it.ms != null && it.qui } == true

    /** Tutte le date scelte, chiave → ms. */
    fun tutte(): Map<String, Long> = load().mapNotNull { (k, v) -> v.ms?.let { k to it } }.toMap()

    /**
     * Mette (o toglie, [ms] null) la data di [k]. Il giornale PRIMA: se non si scrive, non si cambia niente (false).
     * [prima] = la data che le viste mostravano prima del gesto (per l'undo e per il giornale).
     */
    fun metti(k: String, ms: Long?, prima: Long?, now: Long = System.currentTimeMillis(), extra: Map<String, Any>? = null, qui: Boolean = false): Boolean = synchronized(lock) {
        val m = load()
        val vecchia = m[k]?.ms
        val riga = JSONObject().put("k", k).put("prima", vecchia ?: JSONObject.NULL).put("mostrata", prima ?: JSONObject.NULL)
            .put("dopo", ms ?: JSONObject.NULL).put("quando", now)
        if (qui) riga.put("qui", true)
        if (m[k]?.qui == true) riga.put("quiPrima", true)
        extra?.forEach { (a, b) -> riga.put(a, b) }
        try { dir.mkdirs(); File(dir, GIORNALE).appendText(riga.toString() + "\n") } catch (_: Exception) { return false }
        // l'orologio originale resta quello di prima della PRIMA correzione; tolta la data, non serve più
        val orologio = if (ms == null) null else m[k]?.orologio ?: (extra?.get("orologioPrima") as? Long)
        val at = dopoDi(m, k, now)
        m.remove(k); m[k] = Voce(ms, at, orologio, qui && ms != null)
        salva()
        true
    }.also { if (it) cambiato() }

    /**
     * il momento di un gesto nuovo su [k] è sempre DOPO il suo ultimo. Sistemata, annullata e risistemata nello stesso
     * millisecondo avevano lo stesso «at»: all'allinea vinceva la «tolta» di lassù e la data spariva (prove rosse a giri alterni).
     */
    private fun dopoDi(m: Map<String, Voce>, k: String, now: Long): Long = maxOf(now, (m[k]?.at ?: Long.MIN_VALUE) + 1)

    /** L'ultimo gesto di [k] nel giornale (escluso un annulla), o null. */
    fun ultimo(k: String): JSONObject? = try {
        File(dir, GIORNALE).readLines().asReversed().firstNotNullOfOrNull { l -> runCatching { JSONObject(l) }.getOrNull()?.takeIf { it.optString("k") == k && !it.optBoolean("annulla") } }
    } catch (_: Exception) { null }

    /** la correzione ancora attiva da annullare: ogni riga «annulla» spegne la correzione più recente non ancora
     *  spenta (prima si riprendeva sempre l'ULTIMA correzione: il secondo undo di una catena X→Y→Z non tornava a X,
     *  cadeva nel ramo «altro apparecchio» e toglieva la data del tutto). */
    private fun daAnnullare(k: String): JSONObject? = try {
        var salta = 0
        File(dir, GIORNALE).readLines().asReversed().firstNotNullOfOrNull { l ->
            val o = runCatching { JSONObject(l) }.getOrNull()?.takeIf { it.optString("k") == k } ?: return@firstNotNullOfOrNull null
            when { o.optBoolean("annulla") -> { salta++; null }; salta > 0 -> { salta--; null }; else -> o }
        }
    } catch (_: Exception) { null }

    /** L'ultimo gesto di [k] annullato: torna la data scelta di prima (o la legge). La riga annullata, o null se niente. */
    fun annulla(k: String): JSONObject? {
        val ora = data(k)
        val r = daAnnullare(k)
        if (r != null && ora == (if (r.isNull("dopo")) null else r.getLong("dopo")))
            return r.takeIf { metti(k, if (r.isNull("prima")) null else r.getLong("prima"), ora, extra = mapOf("annulla" to true), qui = r.optBoolean("quiPrima")) }
        // fatta su un altro apparecchio (o cambiata là dopo): si torna alla legge, con l'orologio che il file aveva
        if (ora == null) return null
        val orologio = load()[k]?.orologio
        val riga = JSONObject().put("k", k).put("prima", JSONObject.NULL).put("dopo", ora).put("mostrata", JSONObject.NULL)
        orologio?.let { riga.put("orologioPrima", it) }
        return riga.takeIf { metti(k, null, ora, extra = mapOf("annulla" to true)) }
    }

    /** Spostata o rinominata: la data va dietro (la vecchia si spegne, così si spegne anche sugli altri apparecchi). */
    fun sposta(da: String, a: String, now: Long = System.currentTimeMillis()) {
        synchronized(lock) {
            val m = load()
            val vv = m[da]?.takeIf { it.ms != null } ?: return
            val ta = dopoDi(m, a, now)
            m[da] = Voce(null, dopoDi(m, da, now)); m.remove(a); m[a] = Voce(vv.ms, ta, vv.orologio)
            salva()
        }
        cambiato()
    }

    /** Una cartella spostata o rinominata: ogni chiave che stava sotto [da] va sotto [a]. */
    fun spostaCartella(da: String, a: String, now: Long = System.currentTimeMillis()) {
        val pre = da.trimEnd('/') + "/"
        val dentro = synchronized(lock) { load().filter { it.key.startsWith(pre) && it.value.ms != null }.keys.toList() }
        if (dentro.isEmpty()) return
        synchronized(lock) {
            val m = load()
            for (k in dentro) { val v = m[k]!!; m[k] = Voce(null, dopoDi(m, k, now)); val nk = a.trimEnd('/') + "/" + k.removePrefix(pre); val tn = dopoDi(m, nk, now); m.remove(nk); m[nk] = Voce(v.ms, tn, v.orologio) }
            salva()
        }
        cambiato()
    }

    /** Allinea col cloud (fuori dal filo dello schermo): voce per voce vince la più recente. true = qualcosa è cambiato qui. */
    fun allinea(drive: CloudDrive): Boolean {
        // lassù vuoto = si riscrive da qui; lassù pieno ma rotto = non si tocca
        val remote = (try { GiudiziCloud.leggi(drive, REMOTE) } catch (_: Exception) { return false } ?: return false).json
        val qui: Boolean
        synchronized(lock) {
            val m = load()
            var cambiQui = false
            var lassu = remote == null && m.keys.any { it.startsWith(Chiavi.CLOUD) }
            if (remote != null) {
                val r = LinkedHashMap<String, Voce>(); leggi(remote, r)
                for ((k, v) in r) {
                    if (!k.startsWith(Chiavi.CLOUD)) continue
                    val mia = m[k]
                    // stesso momento ma scelte diverse: vince «tolta», uguale su tutti (niente rimbalzo)
                    val vince = mia == null || v.at > mia.at || (v.at == mia.at && v.ms != mia.ms && v.ms == null)
                    if (vince) { if (mia == null || mia.ms != v.ms || mia.at != v.at) { m.remove(k); m[k] = v; cambiQui = true } }
                    else if (v.ms != mia!!.ms || v.at != mia.at) lassu = true
                }
                if (m.keys.any { it.startsWith(Chiavi.CLOUD) && it !in r }) lassu = true
            }
            if (cambiQui) salva()
            if (lassu) inviato = try { GiudiziCloud.scrivi(drive, REMOTE, json(true), "dates", remote) { it.startsWith(Chiavi.CLOUD) } } catch (e: Exception) { Diario.w("151Storage", "date: cloud non scritto: ${e.message}"); false }
            else if (remote != null) inviato = true
            qui = cambiQui
        }
        if (qui) cambiato()
        return qui
    }
}
