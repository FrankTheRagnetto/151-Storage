package com.the151universe.storage

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Le cartelle che restano fuori da Duplicates e Similar («it's normal for club to have duplicates…
 * the duplicates function in storage should ignore» quella cartella). Le sceglie chi usa l'app (tieni premuta una
 * cartella del Cloud › «Hide from Duplicates»; sul PC clic destro): nessuna cartella scritta nel codice.
 * Stanno nel cloud, come i segni (`.151-storage-skip.json` alla radice, nascosto): telefono e PC vedono le stesse;
 * una copia nella lista di ogni apparecchio vale quando il cloud non risponde. Percorsi dalla radice del cloud.
 * Valgono due volte: quando si cercano i doppioni (niente impronte inutili) e quando si mostrano (subito, anche con
 * la lista fatta prima del gesto o dall'altro apparecchio).
 */
object FuoriDoppioni {
    const val REMOTE = ".151-storage-skip.json"
    private val lista = CartelleNelCloud(REMOTE, "skip-dups.json", "duplicates", "151-skip")

    /** Il percorso [p] (dalla radice del cloud) sta in una delle cartelle [fuori]? */
    fun dentro(p: String, fuori: Set<String>): Boolean = CartelleNelCloud.dentro(p, fuori)

    /** Le cartelle fuori secondo l'ultima lettura (sul disco dell'apparecchio): nessuna rete. */
    fun ricordate(ctx: Context): Set<String> = lista.ricordate(ctx)

    /** Rilegge dal cloud e ricorda; cloud muto = quelle ricordate. Mai sul thread dello schermo. */
    fun leggi(ctx: Context, drive: CloudDrive): Set<String> = lista.leggi(ctx, drive)

    /** Mette ([fuori] true) o toglie le cartelle [percorsi] ([CartelleNelCloud.metti]). */
    fun metti(ctx: Context, drive: CloudDrive, percorsi: List<String>, fuori: Boolean): Set<String> = lista.metti(ctx, drive, percorsi, fuori)

    /** La regola tocca [from]? Solo il disco: chi la chiama a ogni spostamento non va in rete per niente. */
    fun tocca(ctx: Context, from: String): Boolean = lista.tocca(ctx, from)

    /** Una cartella spostata o rinominata dall'app: la regola la segue (come i segni). Fuori dal thread dello schermo. */
    fun spostato(ctx: Context, drive: CloudDrive, from: String, to: String) { lista.spostato(ctx, drive, from, to)?.let { Index.fuoriAdesso(it) } }
}

/**
 * Una lista di cartelle scelte da chi usa l'app, tenuta nel cloud (un JSON nascosto alla radice: telefono e PC vedono le
 * stesse) con una copia sul disco di ogni apparecchio per quando il cloud non risponde. Percorsi dalla radice del cloud;
 * una cartella vale per tutto ciò che ha dentro, a ogni profondità. Usata da [FuoriDoppioni] e [DoveSiGiudica].
 */
class CartelleNelCloud(val remote: String, private val nomeLocale: String, private val chiave: String, private val tag: String) {
    companion object {
        /** Il percorso [p] sta in una delle [cartelle] (o è una di loro)? */
        fun dentro(p: String, cartelle: Set<String>): Boolean {
            if (cartelle.isEmpty()) return false
            val t = p.trim('/')
            return cartelle.any { t == it || t.startsWith("$it/") }
        }
    }

    fun parse(b: ByteArray): Set<String> = JSONObject(String(b)).optJSONArray(chiave)
        ?.let { a -> (0 until a.length()).map { a.getString(it).trim('/') }.filter { it.isNotEmpty() }.toSet() } ?: emptySet()

    fun forma(s: Set<String>) = JSONObject().put("version", 1).put(chiave, JSONArray(s.sorted()))

    private fun locale(ctx: Context) = File(CloudList.dir(ctx), nomeLocale)

    /** Le cartelle secondo l'ultima lettura (sul disco dell'apparecchio); null = mai lette qui. Nessuna rete. */
    fun ricordateONull(ctx: Context): Set<String>? = try { locale(ctx).takeIf { it.isFile }?.let { parse(it.readBytes()) } } catch (_: Exception) { null }
    fun ricordate(ctx: Context): Set<String> = ricordateONull(ctx) ?: emptySet()

    /**
     * Rilegge dal cloud e ricorda; cloud muto o file rotto = quelle ricordate. [seme]: se lassù il file non c'è (o è
     * vuoto), lo si scrive con queste cartelle (una volta sola: poi decide chi usa l'app). Mai sul thread dello schermo.
     */
    fun leggi(ctx: Context, drive: CloudDrive, seme: (() -> Set<String>)? = null): Set<String> {
        val b = try { drive.readSmall(remote) } catch (x: Exception) { Diario.w(tag, "non letto: ${x.message}"); return ricordate(ctx) }
        val s = if (b == null || String(b).isBlank()) {
            if (seme == null) emptySet() else {
                val nuovo = seme().map { it.trim('/') }.filter { it.isNotEmpty() }.toSet()
                try { drive.putSmall(remote, forma(nuovo).toString().toByteArray()) } catch (x: Exception) { Diario.w(tag, "seme non scritto: ${x.message}"); return ricordate(ctx) }
                nuovo
            }
        } else try { parse(b) } catch (_: Exception) { Diario.w(tag, "$remote illeggibile: non lo tocco"); return ricordate(ctx) }
        ricorda(ctx, s)
        return s
    }

    private fun ricorda(ctx: Context, s: Set<String>) {
        try { scriviAtomico(locale(ctx), forma(s).toString()) } catch (x: Exception) { Diario.w(tag, "non ricordate: ${x.message}") }
    }

    /**
     * Mette ([dentro] true) o toglie le cartelle [percorsi]: rilegge il file del cloud (un altro apparecchio può averlo
     * cambiato), lo riscrive, lo ricorda. Torna l'insieme nuovo; il cloud non risponde = eccezione, niente cambiato.
     */
    fun metti(ctx: Context, drive: CloudDrive, percorsi: List<String>, dentro: Boolean): Set<String> {
        val ora = drive.readSmall(remote)?.takeIf { String(it).isNotBlank() }?.let { parse(it) } ?: ricordate(ctx)
        val p = percorsi.map { it.trim('/') }.filter { it.isNotEmpty() }
        val nuovo = if (dentro) ora + p else ora.filterNot { o -> p.any { o == it } }.toSet()
        drive.putSmall(remote, forma(nuovo).toString().toByteArray())
        ricorda(ctx, nuovo)
        return nuovo
    }

    /** La regola tocca [from]? Solo il disco. */
    fun tocca(ctx: Context, from: String): Boolean { val f = from.trim('/'); return ricordate(ctx).any { it == f || it.startsWith("$f/") } }

    /** Una cartella spostata o rinominata dall'app: la lista la segue. Torna l'insieme nuovo se è cambiato. */
    fun spostato(ctx: Context, drive: CloudDrive, from: String, to: String): Set<String>? {
        val f = from.trim('/'); val t = to.trim('/')
        if (!tocca(ctx, f)) return null
        return try {
            val lassu = drive.readSmall(remote)?.let { parse(it) } ?: return null
            val nuovo = lassu.map { if (it == f) t else if (it.startsWith("$f/")) t + it.removePrefix(f) else it }.toSet()
            if (nuovo != lassu) { drive.putSmall(remote, forma(nuovo).toString().toByteArray()); ricorda(ctx, nuovo); nuovo } else null
        } catch (x: Exception) { Diario.w(tag, "spostata, non seguita: ${x.message}"); null }
    }
}
