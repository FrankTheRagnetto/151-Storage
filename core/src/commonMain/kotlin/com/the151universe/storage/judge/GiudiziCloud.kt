package com.the151universe.storage

import org.json.JSONObject

/**
 * #s7pz — i file dei giudizi dell'utente nel cloud (stelle, visti, date): la sola porta per leggerli e scriverli.
 * L'11/12 `.151-storage-stars.json` è rimasto a 0 byte (scrittura SFTP troncata a metà) e da lì nessun apparecchio
 * l'ha più toccato: `JSONObject("")` falliva, [Stelle.allinea] usciva muto, le stelle nuove restavano su un apparecchio solo.
 * Due leggi:
 *  - lassù vuoto (0 byte o spazi) = niente da perdere: si riscrive da qui. Lassù rotto ma pieno = non si tocca (si dice).
 *  - mai un file vuoto, mai uno che perde una voce di lassù: ciò che sale contiene ogni chiave che lassù c'era.
 */
object GiudiziCloud {
    /** [json] null = lassù non c'è (o è vuoto: [vuoto]). */
    class Lassu(val json: JSONObject?, val vuoto: Boolean = false)

    /** null = lassù c'è un file pieno che non si legge: non si allinea e non si scrive. Errori di rete: eccezione. */
    fun leggi(drive: CloudDrive, path: String): Lassu? {
        val b = drive.readSmall(path) ?: return Lassu(null)
        val t = String(b)
        if (t.isBlank()) { Diario.w("151Storage", "$path è vuoto nel cloud: lo riscrivo da qui"); return Lassu(null, vuoto = true) }
        return try { Lassu(JSONObject(t)) } catch (e: Exception) {
            Diario.w("151Storage", "$path illeggibile nel cloud (${b.size} byte): non lo tocco"); null
        }
    }

    /**
     * Scrive [nuovo] in [path] solo se la sezione [sezione] non è vuota e tiene ogni chiave di [lassu] (quelle che
     * questo apparecchio allinea: [tiene]). Altrimenti non scrive e lo dice. true = scritto.
     */
    fun scrivi(drive: CloudDrive, path: String, nuovo: JSONObject, sezione: String, lassu: JSONObject?, tiene: (String) -> Boolean = { true }): Boolean {
        val qui = nuovo.optJSONObject(sezione)
        if (qui == null || qui.length() == 0) { Diario.w("151Storage", "$path: rifiuto di scrivere un file vuoto"); return false }
        val perse = lassu?.optJSONObject(sezione)?.keys()?.asSequence()?.filter { tiene(it) && !qui.has(it) }?.toList().orEmpty()
        if (perse.isNotEmpty()) { Diario.w("151Storage", "$path: rifiuto di perdere ${perse.size} voci di lassù (es. ${perse.first()})"); return false }
        drive.putSmall(path, nuovo.toString().toByteArray())
        return true
    }
}
