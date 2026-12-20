package com.the151universe.storage

import org.json.JSONObject
import java.io.File

/**
 * #so05 passo 2 — «visto dall'utente»: le foto e i video che l'utente ha giudicato col tasto A (tengo). Come le date sistemate a mano
 * ([RegistroDate]) e le stelle ([Stelle]): sull'apparecchio (`seen.json`, atomico) E nel cloud (`.151-storage-seen.json` alla
 * radice, nascosto) per le chiavi «cloud:…»; voce per voce vince la più recente, anche quando è un «tolta». Le chiavi
 * «file:…» (un file del solo PC o del solo telefono) restano dove stanno. Segue rinomine e spostamenti ([sposta],
 * [spostaCartella]: li chiama [CloudState.moved] per il cloud, l'app per i file di qui). D non si registra: il file va nel
 * cestino per 30 giorni ([Trashes]).
 */
class Visti(private val dir: File) {
    companion object {
        const val FILE = "seen.json"
        const val REMOTE = ".151-storage-seen.json"
        /** Il registro dell'app accesa (lo mette l'avvio del PC e del telefono); null nelle prove che non lo vogliono. */
        @Volatile var attivo: Visti? = null
        /** Chi mostra i segni (righe, cartelle, visore) sa che qualcosa è cambiato e ridisegna. */
        @Volatile var cambiato: () -> Unit = {}
    }

    private val lock = Any()
    /** chiave → (acceso, quando) */
    @Volatile private var voci: LinkedHashMap<String, Pair<Boolean, Long>>? = null
    /** Sale a ogni cambio: chi tiene un conto calcolato (la barra di una cartella) sa quando rifarlo. */
    @Volatile var versione = 0L; private set

    private fun file() = File(dir, FILE)

    private fun load(): LinkedHashMap<String, Pair<Boolean, Long>> {
        voci?.let { return it }
        synchronized(lock) {
            voci?.let { return it }
            val m = LinkedHashMap<String, Pair<Boolean, Long>>()
            try { leggi(JSONObject(file().readText()), m) } catch (_: Exception) {}
            voci = m
            return m
        }
    }

    private fun leggi(o: JSONObject, into: MutableMap<String, Pair<Boolean, Long>>) {
        val s = o.optJSONObject("seen") ?: return
        for (k in s.keys()) s.getJSONObject(k).let { v -> into[k] = v.optBoolean("on") to v.optLong("at") }
    }

    private fun json(soloCloud: Boolean): JSONObject {
        val s = JSONObject()
        for ((k, v) in load()) if (!soloCloud || k.startsWith(Chiavi.CLOUD)) s.put(k, JSONObject().put("on", v.first).put("at", v.second))
        return JSONObject().put("v", 1).put("seen", s)
    }

    private fun salva() { dir.mkdirs(); scriviAtomico(file(), json(false).toString()); versione++ }

    fun ha(k: String): Boolean = load()[k]?.first == true

    /** Le chiavi accese. */
    fun tutte(): Set<String> = synchronized(lock) { load().filter { it.value.first }.keys.toHashSet() }

    /** Accende o spegne [keys] adesso. */
    fun metti(keys: Collection<String>, on: Boolean, now: Long = System.currentTimeMillis()) {
        var c = false
        synchronized(lock) {
            val m = load()
            // le chiavi del cloud accese adesso (prima spente) vanno nel giornale del giorno
            if (on) Giornale.tenute(Giornale.nuoveAccese(keys) { m[it]?.first == true }, now)
            for (k in keys) { if (m[k]?.first == on) continue; m.remove(k); m[k] = on to now; c = true }
            if (c) salva()
        }
        if (c) cambiato()
    }

    /** Spostato o rinominato: il segno va dietro (il vecchio si spegne, così si spegne anche sugli altri apparecchi). */
    fun sposta(da: String, a: String, now: Long = System.currentTimeMillis()) {
        synchronized(lock) {
            val m = load()
            if (m[da]?.first != true) return
            m[da] = false to now; m.remove(a); m[a] = true to now
            salva()
        }
        cambiato()
    }

    /** Una cartella spostata o rinominata: ogni chiave che stava sotto [da] va sotto [a]. */
    fun spostaCartella(da: String, a: String, now: Long = System.currentTimeMillis()) {
        val pre = da.trimEnd('/') + "/"
        var c = false
        synchronized(lock) {
            val m = load()
            for (k in m.filter { it.key.startsWith(pre) && it.value.first }.keys.toList()) {
                val nk = a.trimEnd('/') + "/" + k.removePrefix(pre)
                m[k] = false to now; m.remove(nk); m[nk] = true to now; c = true
            }
            if (c) salva()
        }
        if (c) cambiato()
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
                val r = LinkedHashMap<String, Pair<Boolean, Long>>(); leggi(remote, r)
                for ((k, v) in r) {
                    if (!k.startsWith(Chiavi.CLOUD)) continue
                    val mia = m[k]
                    // stesso momento ma scelte diverse: vince «tolta», uguale su tutti (niente rimbalzo)
                    val vince = mia == null || v.second > mia.second || (v.second == mia.second && v.first != mia.first && !v.first)
                    if (vince) { if (mia != v) { m.remove(k); m[k] = v; cambiQui = true } }
                    else if (v != mia) lassu = true
                }
                if (m.keys.any { it.startsWith(Chiavi.CLOUD) && it !in r }) lassu = true
            }
            if (cambiQui) salva()
            if (lassu) try { GiudiziCloud.scrivi(drive, REMOTE, json(true), "seen", remote) { it.startsWith(Chiavi.CLOUD) } } catch (e: Exception) { Diario.w("151Storage", "visti: cloud non scritto: ${e.message}") }
            qui = cambiQui
        }
        // col giro dei visti sale anche il giornale del giorno di questo apparecchio (solo se è cambiato)
        try { Giornale.attivo?.sali(drive) } catch (_: Exception) {}
        if (qui) cambiato()
        return qui
    }
}
