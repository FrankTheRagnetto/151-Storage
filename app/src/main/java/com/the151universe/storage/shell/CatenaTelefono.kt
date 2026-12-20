package com.the151universe.storage

import android.content.Context
import com.the151universe.storage.CatenaGesti.Esito
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * #cl12 il bottone Undo del telefono («an always available option to undo… even after closing and reopening
 * the app»): la STESSA catena del PC ([CatenaGesti], in `files/gesti.json`), coi gesti del telefono — A tieni, S stella,
 * D/Delete nel cestino del cloud, sposta e rinomina (cloud e telefono), le date. Il bottone sta nella barra in alto
 * (Media, Phone, Cloud e il visore) finché c'è qualcosa da disfare, e disfa l'ultimo gesto.
 * #rd13 Redo, alla sua destra: ogni gesto disfatto dice qui come rifarlo ([Esito.Fatto] col suo inverso); lo stesso
 * [esegui] lo rifà, perché il Redo è scritto come l'Undo dell'Undo.
 */
object CatenaTelefono {
    @Volatile private var c: CatenaGesti? = null
    /** Chi mostra il bottone si accende e si spegne con la catena. */
    val ascolta = java.util.concurrent.CopyOnWriteArrayList<() -> Unit>()

    fun catena(ctx: Context): CatenaGesti = c ?: synchronized(this) {
        c ?: CatenaGesti(File(ctx.applicationContext.filesDir, "gesti.json")).also { k -> k.cambiata = { ascolta.forEach { try { it() } catch (_: Exception) {} } }; c = k }
    }

    const val CLOUD = "cloud"
    const val TELEFONO = "telefono"

    // ---------------------------------------------------------------- i gesti → dati

    /** A, S o «Keep» tolto: com'erano ✓ ([Giudice.chiave]) e stella ([Favorites]) PRIMA. [voci] = (nome, chiave ✓, chiave stella). */
    fun giudizio(ctx: Context, voci: List<Triple<String, String?, String?>>, path: String, visore: Boolean = true): CatenaGesti.Voce? {
        if (voci.isEmpty()) return null
        val a = JSONArray()
        for ((_, k, f) in voci) a.put(JSONObject().put("k", k ?: "").put("f", f ?: "")
            .put("visto", Giudice.visto(k)).put("stella", f != null && Favorites.has(ctx, f)))
        return catena(ctx).aggiungi(CatenaGesti.GIUDIZIO, if (voci.size == 1) voci[0].first else "${voci.size} items", path,
            if (voci.all { it.second?.startsWith(Chiavi.CLOUD) != false }) CLOUD else TELEFONO, JSONObject().put("segni", a), visore)
    }

    fun cestino(ctx: Context, prima: CloudEntry, voci: List<TrashItem>, visore: Boolean) =
        catena(ctx).aggiungi(CatenaGesti.CESTINO, if (voci.size == 1) voci[0].name else "${voci.size} items", prima.path, CLOUD,
            JSONObject().put("voci", JSONArray().also { a -> voci.forEach { a.put(CatenaGesti.cestinoJson(it)) } }), visore)

    /** Spostate nel cloud: (voce di prima, ref nuovo). */
    fun spostaCloud(ctx: Context, a: List<Pair<CloudEntry, String>>, visore: Boolean) =
        catena(ctx).aggiungi(CatenaGesti.SPOSTA, if (a.size == 1) a[0].first.name else "${a.size} items", a[0].first.path, CLOUD,
            JSONObject().put("voci", JSONArray().also { j -> a.forEach { (e, n) -> j.put(CatenaGesti.voceJson(e).put("nuovo", n)) } }), visore)

    /** Spostati sul telefono: (percorso di prima, percorso nuovo). */
    fun spostaTelefono(ctx: Context, a: List<Pair<String, String>>, visore: Boolean) =
        catena(ctx).aggiungi(CatenaGesti.SPOSTA, if (a.size == 1) File(a[0].first).name else "${a.size} items", a[0].first, TELEFONO,
            JSONObject().put("voci", JSONArray().also { j -> a.forEach { (da, n) -> j.put(JSONObject().put("da", da).put("nuovo", n)) } }), visore)

    fun rinominaCloud(ctx: Context, prima: CloudEntry, nuova: CloudEntry, visore: Boolean) =
        catena(ctx).aggiungi(CatenaGesti.RINOMINA, prima.name, nuova.path, CLOUD,
            JSONObject().put("nuova", CatenaGesti.voceJson(nuova)).put("vecchioNome", prima.name).put("vecchioPath", prima.path), visore)

    fun rinominaTelefono(ctx: Context, prima: String, nuovo: String, visore: Boolean) =
        catena(ctx).aggiungi(CatenaGesti.RINOMINA, File(prima).name, nuovo, TELEFONO,
            JSONObject().put("nuovo", nuovo).put("vecchioNome", File(prima).name), visore)

    fun date(ctx: Context, file: List<CloudEntry>) = catena(ctx).aggiungi(CatenaGesti.DATE, if (file.size == 1) file[0].name else "${file.size} dates",
        file.firstOrNull()?.path ?: "", CLOUD, JSONObject().put("voci", JSONArray().also { a -> file.forEach { a.put(CatenaGesti.voceJson(it)) } }))

    // ---------------------------------------------------------------- i dati → il gesto disfatto (fuori dal filo dello schermo)

    fun esegui(ctx: Context, v: CatenaGesti.Voce): Esito {
        val tel = v.posto == TELEFONO
        val drive = if (tel && v.tipo != CatenaGesti.GIUDIZIO) null else Clouds.drive(ctx)
        if (!tel && drive == null && v.tipo != CatenaGesti.GIUDIZIO) return Esito.Errore("No cloud connected: Undo and Redo work again once the cloud is back")
        return when (v.tipo) {
            CatenaGesti.GIUDIZIO -> {
                val segni = CatenaGesti.lista(v.dati.optJSONArray("segni")) { it }
                val adesso = JSONArray() // #rd13 com'erano prima di rimetterli: il Redo li rimette così
                for (o in segni) {
                    val k = o.optString("k").ifEmpty { null }; val f = o.optString("f").ifEmpty { null }
                    adesso.put(JSONObject().put("k", k ?: "").put("f", f ?: "").put("visto", Giudice.visto(k)).put("stella", f != null && Favorites.has(ctx, f)))
                    if (f != null && Favorites.has(ctx, f) != o.optBoolean("stella")) Favorites.toggle(ctx, listOf(f))
                    if (k != null && Giudice.visto(k) != o.optBoolean("visto")) Giudice.tieni(ctx, k, o.optBoolean("visto"))
                }
                Esito.Fatto(CatenaGesti.fraseGiudizio(v, segni.size), CatenaGesti.Inverso(CatenaGesti.GIUDIZIO, CatenaGesti.giudizioInverso(v, adesso)))
            }
            CatenaGesti.CESTINO -> CatenaGesti.rimettiDalCestino(ctx, drive!!, CatenaGesti.lista(v.dati.optJSONArray("voci"), CatenaGesti::cestinoDa))
            CatenaGesti.RICESTINA -> CatenaGesti.ributtaNelCestino(ctx, drive!!, CatenaGesti.lista(v.dati.optJSONArray("voci"), CatenaGesti::voceDa)) { andate ->
                Offline.dimenticaCopie(ctx, andate.map { it.path })
                andate.forEach { Giudice.memo.dimentica(it.path.trim('/').substringBeforeLast('/', "")) }
            }
            CatenaGesti.SPOSTA -> if (tel) riportaTelefono(ctx, v) else riportaCloud(ctx, v, drive!!)
            CatenaGesti.RINOMINA -> if (tel) {
                val f = File(v.dati.optString("nuovo"))
                if (!f.exists()) Esito.Sparito("«${f.name}» isn't there any more")
                else try {
                    val r = PhoneOps.rename(ctx, f, v.dati.optString("vecchioNome"))
                    Favorites.rename(ctx, Favorites.phone(f.absolutePath), Favorites.phone(r.absolutePath)); Gallery.refresh(ctx)
                    Esito.Fatto("«${r.name}» has its name back",
                        CatenaGesti.Inverso(CatenaGesti.RINOMINA, JSONObject().put("nuovo", r.absolutePath).put("vecchioNome", f.name), r.absolutePath))
                } catch (x: Exception) { Esito.Errore(Parole.vista(x)) }
            } else {
                val nuova = CatenaGesti.voceDa(v.dati.getJSONObject("nuova")); val vecchio = v.dati.optString("vecchioNome"); val vp = v.dati.optString("vecchioPath")
                if ((try { drive!!.info(nuova.ref) } catch (_: Exception) { nuova }) == null) Esito.Sparito("«${nuova.name}» isn't there any more")
                else try {
                    val r = drive!!.rename(nuova, vecchio)
                    Favorites.rename(ctx, Favorites.cloud(nuova.path), Favorites.cloud(vp)); CloudState.moved(ctx, nuova.path, vp)
                    val ora = nuova.copy(ref = r, name = vecchio, path = vp.trim('/'))
                    Esito.Fatto("«$vecchio» has its name back", CatenaGesti.Inverso(CatenaGesti.RINOMINA,
                        JSONObject().put("nuova", CatenaGesti.voceJson(ora)).put("vecchioNome", nuova.name).put("vecchioPath", nuova.path), ora.path))
                } catch (x: Exception) { Esito.Errore(Parole.vista(x)) }
            }
            CatenaGesti.DATE -> {
                val reg = RegistroDate.attivo ?: return Esito.Errore("The dates aren't ready yet")
                CatenaGesti.rimettiDate(drive!!, reg, CatenaGesti.lista(v.dati.optJSONArray("voci"), CatenaGesti::voceDa), v.nome)
            }
            CatenaGesti.RIDATE -> CatenaGesti.rifaiDate(drive!!, RegistroDate.attivo ?: return Esito.Errore("The dates aren't ready yet"), v.dati, v.nome)
            else -> Esito.Sparito("an unknown step («${v.tipo}»)")
        }
    }

    private fun riportaCloud(ctx: Context, v: CatenaGesti.Voce, drive: CloudDrive): Esito {
        val a = CatenaGesti.lista(v.dati.optJSONArray("voci")) { CatenaGesti.voceDa(it) to it.getString("nuovo") }
        var ok = 0; var spariti = 0; var msg: String? = null
        val inv = JSONArray() // #rd13 dove sono adesso e dove erano state messe: il Redo le rimanda là
        for ((e, nuovo) in a) try {
            val p = android.net.Uri.decode(nuovo).trim('/')
            val ora = e.copy(ref = nuovo, name = p.substringAfterLast('/'), path = p)
            if ((try { drive.info(nuovo) } catch (_: Exception) { ora }) == null) { spariti++; continue }
            val r = drive.transfer(ora, e.path.trim('/').substringBeforeLast('/', ""), false)
            val torna = android.net.Uri.decode(r).trim('/')
            Favorites.rename(ctx, Favorites.cloud(p), Favorites.cloud(torna)); CloudState.moved(ctx, p, torna)
            if (!e.isDir) CloudThumbs.follow(ctx, p, torna)
            inv.put(CatenaGesti.voceJson(ora).put("nuovo", r))
            ok++
        } catch (x: Exception) { msg = Parole.vista(x) }
        val i = if (ok > 0) CatenaGesti.Inverso(CatenaGesti.SPOSTA, JSONObject().put("voci", inv)) else null
        if (ok == 0 && spariti == a.size) return Esito.Sparito("«${v.nome}» isn't where it was moved any more")
        msg?.let { return if (ok == 0) Esito.Errore("Couldn't move it back · $it") else Esito.Fatto("${a.size - ok} not moved back · $it", i) }
        return Esito.Fatto(if (a.size == 1) "«${a[0].first.name}» back where it was" else "$ok back where they were", i)
    }

    private fun riportaTelefono(ctx: Context, v: CatenaGesti.Voce): Esito {
        val a = CatenaGesti.lista(v.dati.optJSONArray("voci")) { it.getString("da") to it.getString("nuovo") }
        var ok = 0; var spariti = 0; var msg: String? = null
        val inv = JSONArray() // #rd13 il Redo: da dove sono tornati, di nuovo là
        for ((da, nuovo) in a) try {
            val f = File(nuovo)
            if (!f.exists()) { spariti++; continue }
            val r = PhoneOps.transfer(ctx, f, File(da).parentFile ?: continue, false)
            Favorites.rename(ctx, Favorites.phone(f.absolutePath), Favorites.phone(r.absolutePath)); ok++
            inv.put(JSONObject().put("da", nuovo).put("nuovo", r.absolutePath))
        } catch (x: Exception) { msg = Parole.vista(x) }
        if (ok > 0) Gallery.refresh(ctx)
        val i = if (ok > 0) CatenaGesti.Inverso(CatenaGesti.SPOSTA, JSONObject().put("voci", inv)) else null
        if (ok == 0 && spariti == a.size) return Esito.Sparito("«${v.nome}» isn't where it was moved any more")
        msg?.let { return if (ok == 0) Esito.Errore("Couldn't move it back · $it") else Esito.Fatto("${a.size - ok} not moved back · $it", i) }
        return Esito.Fatto(if (a.size == 1) "«${v.nome}» back where it was" else "$ok back where they were", i)
    }

    /** Il bottone Undo: l'ultimo gesto, fuori dal filo dello schermo; [fatto] col risultato (null = niente da disfare). */
    fun disfaUltimo(ctx: Context, exec: java.util.concurrent.ExecutorService, fatto: (CatenaGesti.Disfatto?) -> Unit) {
        val app = ctx.applicationContext
        exec.lavora { val d = try { catena(app).disfaUltimo { esegui(app, it) } } catch (_: Exception) { null }; android.os.Handler(android.os.Looper.getMainLooper()).post { fatto(d) } }
    }

    /** #rd13 il bottone Redo: l'ultimo gesto disfatto, rifatto; [fatto] col risultato (null = niente da rifare). */
    fun rifaiUltimo(ctx: Context, exec: java.util.concurrent.ExecutorService, fatto: (CatenaGesti.Disfatto?) -> Unit) {
        val app = ctx.applicationContext
        exec.lavora { val d = try { catena(app).rifaiUltimo { esegui(app, it) } } catch (_: Exception) { null }; android.os.Handler(android.os.Looper.getMainLooper()).post { fatto(d) } }
    }

    /** L'Undo di 8 s di un gesto preciso (la stessa voce della catena: una volta sola). */
    fun disfa(ctx: Context, v: CatenaGesti.Voce, exec: java.util.concurrent.ExecutorService, fatto: (Esito?) -> Unit) {
        val app = ctx.applicationContext
        exec.lavora { val e = try { catena(app).disfa(v) { esegui(app, it) } } catch (_: Exception) { null }; android.os.Handler(android.os.Looper.getMainLooper()).post { fatto(e) } }
    }
}
