package com.the151universe.storage.pc

import com.the151universe.storage.CloudDrive
import com.the151universe.storage.SftpDrive
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Il cloud collegato sul PC: un server SFTP con una chiave (come il telefono, `SftpDrive` del pezzo comune).
 * Il PC non tiene password: la chiave resta nel suo file, qui solo il percorso. Per chiunque: nessun cloud dell'utente
 * scritto nel codice; chi ha già rclone sceglie un suo «remote» SFTP e i campi si riempiono da soli.
 */
data class Collegamento(
    val host: String,
    val port: Int,
    val user: String,
    val keyFile: String,
    val knownHostsFile: String,
    val base: String = "",
    val label: String = "",
) {
    fun apri(): CloudDrive = SftpDrive(
        host, port, user, base.trim('/'),
        File(keyFile).readText(), File(knownHostsFile).takeIf { it.isFile }?.readText() ?: "",
        label.ifBlank { "$user@$host" },
        hostKeyAlgos = "ssh-ed25519,ecdsa-sha2-nistp521,ecdsa-sha2-nistp384,ecdsa-sha2-nistp256,rsa-sha2-512,rsa-sha2-256",
        pubkeyAlgos = "ssh-ed25519,ecdsa-sha2-nistp256,ecdsa-sha2-nistp384,ecdsa-sha2-nistp521,rsa-sha2-512,rsa-sha2-256",
    )

    fun json(): JSONObject = JSONObject().put("host", host).put("port", port).put("user", user)
        .put("keyFile", keyFile).put("knownHostsFile", knownHostsFile).put("base", base).put("label", label)

    companion object {
        fun da(j: JSONObject) = Collegamento(
            j.getString("host"), j.optInt("port", 22), j.getString("user"), j.getString("keyFile"),
            j.optString("knownHostsFile", ""), j.optString("base", ""), j.optString("label", ""),
        )
    }
}

object Casa {
    /** `$XDG_CONFIG_HOME/151-storage` (le prove la spostano in una cartella a caso PRIMA di partire). */
    val config: File = File(System.getenv("XDG_CONFIG_HOME")?.takeIf { it.isNotBlank() } ?: (System.getProperty("user.home") + "/.config"), "151-storage")
    /** `$XDG_DATA_HOME/151-storage`: anteprime, segni, copie, come `files/` del telefono. */
    val dati: File = File(System.getenv("XDG_DATA_HOME")?.takeIf { it.isNotBlank() } ?: (System.getProperty("user.home") + "/.local/share"), "151-storage")
    /** i lavori e le copie del vecchio Sorter (tolto il 06/12), lasciati sul disco com'erano: si leggono, non si scrivono. */
    val datiSorter: File = File(System.getenv("XDG_DATA_HOME")?.takeIf { it.isNotBlank() } ?: (System.getProperty("user.home") + "/.local/share"), "the151-sorter")
    /** Dove va «Download», come Download/151 Storage del telefono (`XDG_DOWNLOAD_DIR` se c'è, le prove lo spostano). */
    fun scaricati(): File = File(System.getenv("XDG_DOWNLOAD_DIR")?.takeIf { it.isNotBlank() } ?: (System.getProperty("user.home") + "/Downloads"), "151 Storage")

    private val fileCloud get() = File(config, "cloud.json")

    fun cloud(): Collegamento? = try { Collegamento.da(JSONObject(fileCloud.readText())) } catch (_: Exception) { null }

    fun salvaCloud(c: Collegamento) = scriviAtomico(fileCloud, c.json().toString(2))
    /** «Disconnect»: il PC dimentica il cloud (solo `cloud.json`; la chiave e il cloud restano). */
    fun scollega() { fileCloud.delete() }

    /** La misura della finestra all'ultima chiusura (dp), o una buona per un portatile. */
    fun finestra(): Pair<Int, Int> = try {
        JSONObject(File(config, "finestra.json").readText()).let { it.getInt("w").coerceAtLeast(820) to it.getInt("h").coerceAtLeast(560) }
    } catch (_: Exception) { 1280 to 820 }

    fun salvaFinestra(w: Int, h: Int) = try { scriviAtomico(File(config, "finestra.json"), JSONObject().put("w", w).put("h", h).toString()) } catch (_: Exception) {}

    /** Ordine e vista di ogni posto, ricordati come sul telefono (`order_<posto>`, `cols_<posto>`): «ordine», «lato», 0 = elenco. */
    fun vista(posto: String): Pair<String?, Int?> = try {
        JSONObject(File(config, "viste.json").readText()).optJSONObject(posto)?.let { it.optString("ordine").ifEmpty { null } to (if (it.has("lato")) it.getInt("lato") else null) } ?: (null to null)
    } catch (_: Exception) { null to null }

    fun salvaVista(posto: String, ordine: String, lato: Int) = try {
        val f = File(config, "viste.json")
        val o = try { JSONObject(f.readText()) } catch (_: Exception) { JSONObject() }
        scriviAtomico(f, o.put(posto, JSONObject().put("ordine", ordine).put("lato", lato)).toString())
    } catch (_: Exception) {}

    /** JSON scritto atomico, provvisorio nascosto (la regola unica: [com.the151universe.storage.scriviAtomico]). */
    fun scriviAtomico(f: File, testo: String) = com.the151universe.storage.scriviAtomico(f, testo, nascosto = true)
}

/** I «remote» SFTP di rclone, se rclone c'è: nome → campi già pronti. Mai password: solo i remote con una chiave. */
object DaRclone {
    fun remote(): Map<String, Collegamento> {
        val p = try { ProcessBuilder("rclone", "config", "dump").redirectErrorStream(false).start() } catch (_: Exception) { return emptyMap() }
        val out = p.inputStream.bufferedReader().readText()
        if (!p.waitFor(10, TimeUnit.SECONDS) || p.exitValue() != 0) return emptyMap()
        return leggi(out)
    }

    fun leggi(dump: String): Map<String, Collegamento> {
        val j = try { JSONObject(dump) } catch (_: Exception) { return emptyMap() }
        val r = LinkedHashMap<String, Collegamento>()
        for (nome in j.keys()) {
            val v = j.optJSONObject(nome) ?: continue
            if (v.optString("type") != "sftp" || v.optString("key_file").isBlank() || v.optString("host").isBlank()) continue
            r[nome] = Collegamento(
                v.getString("host"), v.optString("port", "22").toIntOrNull() ?: 22, v.optString("user", System.getProperty("user.name")),
                v.getString("key_file").replace("~", System.getProperty("user.home")),
                v.optString("known_hosts_file", "").replace("~", System.getProperty("user.home")), "", nome,
            )
        }
        return r
    }
}
