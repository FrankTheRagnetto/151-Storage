package com.the151universe.storage

import org.json.JSONObject
import java.io.File

/**
 * Le stelle sulle cose del cloud, uguali su ogni apparecchio collegato allo stesso cloud («una stella messa sul
 * PC la ritrovo sul telefono»). Come i segni ([Marks] del telefono): sull'apparecchio (`stars.json` nella sua cartella,
 * scritto atomico) E nel cloud (`.151-storage-stars.json` alla radice, nascosto); voce per voce vince la più recente,
 * anche quando è un «tolta». Le chiavi sono quelle di `Favorites.cloud`: «cloud:Camera/2024/a.jpg», cartelle con «/».
 * Le stelle sulle cose del telefono o del PC restano dove stanno: non hanno senso altrove.
 */
class Stelle(private val dir: File) {
    companion object {
        const val FILE = "stars.json"
        const val REMOTE = ".151-storage-stars.json"
        /** le stelle del CLOUD di questo apparecchio (come [Visti.attivo]): [CloudState.moved] le porta dietro a
         *  file e cartelle spostati. Le mette l'app all'avvio; le stelle pc:/phone: restano fuori. */
        @Volatile var attive: Stelle? = null
    }

    private val lock = Any()
    /** chiave → (accesa, quando); l'ordine è quello in cui sono state messe */
    private var voci: LinkedHashMap<String, Pair<Boolean, Long>>? = null

    private fun file() = File(dir, FILE)

    /** C'è già il file? (sul telefono, se no si portano dentro le stelle di prima: [importa]) */
    fun esiste() = file().isFile

    private fun load(): LinkedHashMap<String, Pair<Boolean, Long>> {
        voci?.let { return it }
        val m = LinkedHashMap<String, Pair<Boolean, Long>>()
        try { leggi(JSONObject(file().readText()), m) } catch (_: Exception) {}
        voci = m
        return m
    }

    private fun leggi(o: JSONObject, into: MutableMap<String, Pair<Boolean, Long>>) {
        val s = o.optJSONObject("stars") ?: return
        for (k in s.keys()) s.getJSONObject(k).let { v -> into[k] = v.optBoolean("on") to v.optLong("at") }
    }

    private fun json(): JSONObject {
        val s = JSONObject()
        for ((k, v) in load()) s.put(k, JSONObject().put("on", v.first).put("at", v.second))
        return JSONObject().put("v", 1).put("stars", s)
    }

    /** Sale a ogni cambio: chi tiene un conto calcolato (la barra di una cartella, #so05) sa quando rifarlo. */
    @Volatile var versione = 0L; private set

    private fun salva() { scriviAtomico(file(), json().toString()); versione++ }

    /** Le chiavi accese, nell'ordine in cui sono state messe. */
    fun tutte(): List<String> = synchronized(lock) { load().filter { it.value.first }.keys.toList() }

    fun ha(k: String): Boolean = synchronized(lock) { load()[k]?.first == true }

    /** Accende o spegne [keys] adesso. [conta] = è un gesto dell'utente (va nel giornale); false per le stelle portate dentro. */
    fun metti(keys: Collection<String>, on: Boolean, now: Long = System.currentTimeMillis(), conta: Boolean = true) = synchronized(lock) {
        val m = load()
        if (on && conta) Giornale.stellate(Giornale.nuoveAccese(keys) { m[it]?.first == true }, now)
        for (k in keys) { if (on && m[k]?.first == true) continue; m.remove(k); m[k] = on to now }
        salva()
    }

    /** Come il telefono: se ne manca una le accende tutte, se ci sono tutte le spegne. true = adesso accese. */
    fun cambia(keys: List<String>, now: Long = System.currentTimeMillis()): Boolean {
        val accendi = keys.any { !ha(it) }
        metti(keys, accendi, now)
        return accendi
    }

    /** Spostata o rinominata: la stella va dietro (la vecchia si spegne, così si spegne anche sugli altri). */
    fun sposta(da: String, a: String, now: Long = System.currentTimeMillis()) = synchronized(lock) {
        val m = load()
        if (m[da]?.first != true) return
        m[da] = false to now; m.remove(a); m[a] = true to now
        salva()
    }

    /** una cartella spostata o rinominata: ogni stella accesa sotto [da] va sotto [a] (la vecchia si spegne,
     *  così si spegne anche sugli altri apparecchi — prima si perdevano tutte: l'utente rinominava «07 2021» e le stelle
     *  dentro sparivano da Favourites e dal giudizio). */
    fun spostaCartella(da: String, a: String, now: Long = System.currentTimeMillis()) = synchronized(lock) {
        val m = load()
        val pre = da.trimEnd('/') + "/"
        val dentro = m.filter { it.key.startsWith(pre) && it.value.first }.keys.toList()
        if (dentro.isEmpty()) return
        for (k in dentro) { val nk = a.trimEnd('/') + "/" + k.removePrefix(pre); m[k] = false to now; m.remove(nk); m[nk] = true to now }
        salva()
    }

    /** Le stelle di prima (sul telefono stavano solo lì): entrano come vecchissime, così ogni scelta fatta altrove vince. */
    fun importa(keys: List<String>) = synchronized(lock) {
        val m = load()
        for (k in keys) if (k !in m) m[k] = true to 1L
        salva()
    }

    /** Allinea col cloud (fuori dal filo dello schermo): voce per voce vince la più recente. true = qualcosa è cambiato qui. */
    fun allinea(drive: CloudDrive): Boolean {
        // lassù vuoto = si riscrive da qui; lassù pieno ma rotto = non si tocca
        val remote = (try { GiudiziCloud.leggi(drive, REMOTE) } catch (_: Exception) { return false } ?: return false).json
        synchronized(lock) {
            val m = load()
            var qui = false; var lassu = remote == null && m.isNotEmpty()
            if (remote != null) {
                val r = LinkedHashMap<String, Pair<Boolean, Long>>(); leggi(remote, r)
                for ((k, v) in r) {
                    val mia = m[k]
                    // stesso momento ma scelte diverse: vince «tolta», uguale su tutti (niente rimbalzo)
                    val vince = mia == null || v.second > mia.second || (v.second == mia.second && v.first != mia.first && !v.first)
                    if (vince) { if (mia == null || mia != v) { m.remove(k); m[k] = v; qui = true } }
                    else if (v != mia) lassu = true
                }
                if (m.keys.any { it !in r }) lassu = true
            }
            if (qui) salva()
            // una riga a ogni giro: chi guarda il diario vede se le stelle viaggiano
            Diario.i("151Storage", "stelle: lassù ${remote?.optJSONObject("stars")?.length() ?: -1} voci, qui ${m.count { it.value.first }} accese su ${m.size}, cambiate qui=$qui lassù=$lassu")
            if (lassu) try { GiudiziCloud.scrivi(drive, REMOTE, json(), "stars", remote) } catch (e: Exception) { Diario.w("151Storage", "stelle: cloud non scritto: ${e.message}") }
            // col giro delle stelle sale anche il giornale del giorno di questo apparecchio (solo se è cambiato)
            try { Giornale.attivo?.sali(drive) } catch (_: Exception) {}
            return qui
        }
    }
}
