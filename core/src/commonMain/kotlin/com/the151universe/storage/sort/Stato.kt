package com.the151universe.storage.sort

import org.json.JSONObject
import java.io.File

/**
 * Lo stato di una cartella madre in `.smistatore.json` (VERSIONE 4 del Sorter Python, `FolderState`): di tutto il file
 * serve ancora solo `date_scelte` (chiave del file → secondi), letta e mai scritta: il formato resta del Sorter.
 */
object Stato {
    fun dateScelte(madre: File): Map<String, Double> {
        val d = try { JSONObject(File(madre, Smista.STATO).readText()) } catch (_: Exception) { return emptyMap() }
        val out = LinkedHashMap<String, Double>()
        d.optJSONObject("date_scelte")?.let { ds -> for (k in ds.chiavi()) ds.optDouble(k).takeIf { !it.isNaN() }?.let { out[k] = it } }
        return out
    }
}

/** Le chiavi di un oggetto JSON: l'org.json di Android non ha `keySet`. */
internal fun JSONObject.chiavi(): List<String> = keys().asSequence().toList()
