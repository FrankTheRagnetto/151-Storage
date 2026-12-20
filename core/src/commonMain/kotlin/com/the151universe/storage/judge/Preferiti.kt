package com.the151universe.storage

import java.util.concurrent.ConcurrentHashMap

/**
 * #cl12 — Favourites del cloud: UNA lista e UN numero per PC e telefono. Prima tre fonti diverse: la colonna del PC
 * contava tutte le stelle (32, anche quelle di file spariti), la sua vista solo quelle che il cloud ha ancora (23), la
 * radice del telefono le stelle vive secondo [CloudState] più i preferiti di un altro programma senza togliere i doppi (31).
 *
 * Ora: le stelle «cloud:…» dove stanno adesso ([CloudState.current]) più i preferiti di un altro programma ([Index.machineFavorites]),
 * una volta sola per percorso, meno quelle che il cloud ha detto di non avere più ([mancanti], imparate da [voci]).
 * [conta] è il numero di [voci] senza chiedere niente al cloud: la colonna e la radice dicono quello che la vista mostra.
 */
object Preferiti {
    /** Per cloud ([CloudDrive.label]): i percorsi pieni che il cloud ha detto di non avere (stella di un file sparito altrove). */
    private val mancanti = ConcurrentHashMap<String, MutableSet<String>>()
    private fun mancantiDi(cloud: String) = mancanti.getOrPut(cloud) { ConcurrentHashMap.newKeySet() }

    /**
     * #cl12 lotto F (telefono di prova a freddo: radice «31 items» per 1-3 s, poi 22) — le sparite vivevano solo in memoria: a ogni
     * avvio le 9 stelle di file spariti tornavano nel numero finché la domanda al cloud non ripartiva. Ora stanno anche su
     * disco ([file], JSON atomico col PID, per cloud) e si rileggono all'avvio ([carica]): il primo numero dipinto è già
     * quello della vista. La verifica in sottofondo resta: un file tornato rientra ([chiedi] lo toglie, e si riscrive).
     */
    @Volatile private var file: java.io.File? = null

    /** All'avvio (telefono: `files/index/`, PC: la sua config): legge le sparite già imparate. Stesso file = niente. */
    fun carica(f: java.io.File) {
        synchronized(this) {
            if (f == file) return
            file = f
            mancanti.clear()
            try {
                val o = org.json.JSONObject(f.readText())
                for (cloud in o.keys()) { val a = o.getJSONArray(cloud); val s = mancantiDi(cloud); for (i in 0 until a.length()) s += a.getString(i) }
            } catch (_: Exception) {} // assente o rotto: si reimpara dal cloud, come prima
        }
    }

    private fun salva() {
        val f = file ?: return
        synchronized(this) {
            try {
                val o = org.json.JSONObject()
                for ((cloud, s) in mancanti) if (s.isNotEmpty()) o.put(cloud, org.json.JSONArray(s.sorted()))
                scriviAtomico(f, o.toString())
            } catch (e: Exception) { Diario.w("151Storage", "preferiti spariti non scritti: $e") }
        }
    }

    /** Solo per le prove: come un processo nuovo (memoria vuota, nessun file); il file su disco resta. */
    internal fun nuovoProcesso() = synchronized(this) { file = null; mancanti.clear(); verificati.clear(); ancora.clear() }

    /** I preferiti: percorso pieno → è una cartella. Nell'ordine delle stelle, poi quelli di un altro programma. */
    fun percorsi(cloud: String, stelle: Collection<String>, machine: List<String> = Index.machineFavorites().map { Index.prefix + it.trim('/') }): Map<String, Boolean> =
        tutti(stelle, machine, mancantiDi(cloud))

    private fun tutti(stelle: Collection<String>, machine: List<String>, via: Set<String>): Map<String, Boolean> {
        val out = LinkedHashMap<String, Boolean>()
        for (k in stelle) {
            if (!k.startsWith(Chiavi.CLOUD)) continue
            val r = k.removePrefix(Chiavi.CLOUD)
            val p = CloudState.current(r.trimEnd('/')) ?: continue
            if (p.isEmpty() || p in via) continue
            out.putIfAbsent(p, r.endsWith("/"))
        }
        for (m in machine) { val p = m.trim('/'); if (p.isNotEmpty() && p !in via) out.putIfAbsent(p, false) }
        return out
    }

    /** Quante sono, senza chiedere al cloud: il numero che la vista mostra (dopo la prima [voci] di questo cloud). */
    fun conta(cloud: String, stelle: Collection<String>, machine: List<String> = Index.machineFavorites().map { Index.prefix + it.trim('/') }): Int =
        percorsi(cloud, stelle, machine).size

    /**
     * Le voci della vista Favourites, con peso e data veri dal cloud. Una che il cloud non ha più non si mostra (si aprirebbe
     * solo «Can't show this photo») e da qui in poi non si conta. Lenta (una domanda per voce): fuori dal filo dello schermo.
     */
    fun voci(drive: CloudDrive, stelle: Collection<String>, machine: List<String> = Index.machineFavorites().map { Index.prefix + it.trim('/') }): List<CloudEntry> =
        // tutte, anche quelle già date per sparite: una ripristinata o ricaricata torna (e torna nel numero)
        tutti(stelle, machine, emptySet()).mapNotNull { (p, dir) -> chiedi(drive, p, dir).second }

    /**
     * Una voce chiesta al cloud: (risposta vera?, la voce da mostrare). Vera = il cloud ha detto sì o no, e da qui in poi il
     * numero lo sa ([verificati]); un errore (rete, sessione) non insegna niente: la voce si mostra e si richiederà.
     */
    private fun chiedi(drive: CloudDrive, p: String, dir: Boolean): Pair<Boolean, CloudEntry?> {
        val via = mancantiDi(drive.label)
        val ref = WebDav.encPath(p).let { if (dir) it.trimEnd('/') + "/" else it.trimEnd('/') }
        val info = try { drive.info(ref) } catch (_: Exception) { return false to CloudEntry(ref, p.substringAfterLast('/'), dir, -1, 0, null, p) }
        val vera = info != null || drive.knowsInfo
        if (vera) verificatiDi(drive.label) += p
        return vera to when {
            info != null -> { if (via.remove(p)) salva(); info }
            !drive.knowsInfo -> CloudEntry(ref, p.substringAfterLast('/'), dir, -1, 0, null, p)
            else -> { if (via.add(p)) salva(); null }
        }
    }

    /** Per cloud: i percorsi a cui il cloud ha già risposto in questo processo (sì o no). */
    private val verificati = ConcurrentHashMap<String, MutableSet<String>>()
    private fun verificatiDi(cloud: String) = verificati.getOrPut(cloud) { ConcurrentHashMap.newKeySet() }
    private val inCorso: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** C'è un preferito che il cloud non ha ancora confermato (una stella nuova, quelli di un altro programma arrivati con la lista). */
    fun daVerificare(cloud: String, stelle: Collection<String>, machine: List<String> = Index.machineFavorites().map { Index.prefix + it.trim('/') }): Boolean =
        verificatiDi(cloud).let { v -> tutti(stelle, machine, emptySet()).keys.any { it !in v } }

    /**
     * Chiede al cloud SOLO i preferiti a cui non ha ancora risposto, così il numero della colonna e della radice è quello
     * della vista già prima di aprirla. true = il numero è cambiato (la radice si ridipinge).
     *
     * #cl12 lotto D (telefono di prova 12/12: la radice «31 items», dentro 22, tornando 22): prima era UNA volta per cloud e per
     * processo, e il telefono la consumava all'apertura del Cloud quando la lista di un altro programma (e i suoi preferiti) non
     * era ancora arrivata: verificate solo le stelle, uguali, «fatto»; poi i preferiti di un altro programma entravano nel numero
     * senza che nessuno li chiedesse più, fino alla vista. Anche una domanda finita in errore contava come risposta.
     */
    fun verificaNuove(drive: CloudDrive, stelle: Collection<String>, machine: List<String> = Index.machineFavorites().map { Index.prefix + it.trim('/') }): Boolean {
        // #cl12 lotto E (telefono di prova: radice 31, vista 22): una domanda arrivata mentre un'altra girava era BUTTATA (return false).
        // Sul telefono l'apertura del Cloud verifica le stelle (lista di un altro programma non ancora letta); la lista arriva
        // durante, la radice chiede i preferiti di un altro programma… e la richiesta si perdeva: nessuno li chiedeva più. Ora
        // ogni richiesta lascia le sue liste in [ancora] e chi gira le fa anche quelle prima di uscire: nessuna si perde.
        val cloud = drive.label
        ancora[cloud] = stelle to machine
        var cambiato = false
        while (ancora.containsKey(cloud) && inCorso.add(cloud)) {
            try {
                val (s, m) = ancora.remove(cloud) ?: continue
                val fatti = verificatiDi(cloud)
                val todo = tutti(s, m, emptySet()).filterKeys { it !in fatti }
                if (todo.isEmpty()) continue
                val prima = conta(cloud, s, m)
                for ((p, dir) in todo) chiedi(drive, p, dir)
                if (conta(cloud, s, m) != prima) cambiato = true
            } finally { inCorso.remove(cloud) }
        }
        return cambiato
    }

    /** Per cloud: le liste (stelle, Machine) dell'ultima richiesta non ancora fatta ([verificaNuove]). */
    private val ancora = ConcurrentHashMap<String, Pair<Collection<String>, List<String>>>()

    /** Il file è tornato (ripristinato, ricaricato): si conta di nuovo. */
    fun dimentica(cloud: String) { val c = mancanti.remove(cloud); verificati.remove(cloud); if (!c.isNullOrEmpty()) salva() }
}
