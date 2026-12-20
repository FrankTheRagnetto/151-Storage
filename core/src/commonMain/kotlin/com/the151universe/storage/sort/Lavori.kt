package com.the151universe.storage.sort

import org.json.JSONArray
import java.io.File

/**
 * I lavori iniziati (`lavori.json` del Sorter Python, nella sua cartella dati): qui si leggono e basta, per portare le
 * loro date scelte nel registro comune ([raccogliDate]). Il più recente in cima.
 */
class Lavori(val file: File) {
    data class Voce(val cartella: String, val evento: String, val quando: Double)

    fun tutti(): List<Voce> = try {
        val a = JSONArray(file.readText())
        (0 until a.length()).mapNotNull { a.optJSONObject(it) }.filter { it.optString("cartella").isNotEmpty() }
            .map { Voce(it.getString("cartella"), it.optString("evento", ""), it.optDouble("quando", 0.0).takeIf { q -> !q.isNaN() } ?: 0.0) }
            .sortedByDescending { it.quando }
    } catch (_: Exception) { emptyList() }

    /**
     * le date scelte dei lavori a metà passano nel registro comune PRIMA che qualcuno li pulisca (togliere un lavoro
     * le buttava). Solo dove il registro non ha già una data. Quante ne sono passate.
     */
    fun raccogliDate(reg: com.the151universe.storage.RegistroDate): Int {
        var n = 0
        for (v in tutti()) {
            val m = File(v.cartella); if (!File(m, Smista.STATO).isFile) continue
            for ((k, s) in Stato.dateScelte(m)) {
                val ck = com.the151universe.storage.LeggeData.chiaveDi(File(m, k))
                if (reg.data(ck) == null && reg.metti(ck, (s * 1000).toLong(), null, extra = mapOf("da" to "date_scelte"))) n++
            }
        }
        return n
    }
}
