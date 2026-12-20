package com.the151universe.storage.pc

import com.the151universe.storage.Chiavi
import com.the151universe.storage.CatenaGesti
import com.the151universe.storage.CatenaGesti.Esito
import com.the151universe.storage.CloudDrive
import com.the151universe.storage.CloudEntry
import com.the151universe.storage.TrashItem
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * #cl12 Ctrl+Z universale e PERSISTENTE del PC («even after closing and reopening the app»): UNA catena per
 * tutta l'app (Cloud, This PC, Media, Docs), scritta in `$XDG_CONFIG_HOME/151-storage/gesti.json` ([CatenaGesti]) e
 * riletta all'avvio. Qui i gesti diventano dati e i dati tornano gesti ([esegui]); prima ogni posto aveva la sua catena di
 * funzioni in memoria, persa chiudendo l'app (e cambiando posto).
 * #rd13 Ctrl+Shift+Z / Ctrl+Y rifanno: ogni gesto disfatto dice qui come rifarlo ([Esito.Fatto] col suo inverso), lo
 * stesso [esegui] lo rifà. Il cestino del COMPUTER non lo sa ancora dire: dopo il suo Undo non c'è Redo.
 */
object CatenaPc {
    val file: File get() = File(Casa.config, "gesti.json")
    @Volatile var catena: CatenaGesti = CatenaGesti(file)
        private set
    /** Rilegge dal disco (le prove: «chiusa e riaperta»). */
    fun ricarica() { catena = CatenaGesti(file) }

    const val CLOUD = "cloud"
    const val PC = "pc"

    // ---------------------------------------------------------------- i gesti → dati

    /** A o S: com'erano stella e ✓ di ogni voce PRIMA del gesto. */
    fun giudizio(prima: List<Triple<CloudEntry, Boolean, Boolean>>, pc: Boolean, visore: Boolean, mucchio: Int): CatenaGesti.Voce {
        val a = JSONArray()
        for ((e, stella, visto) in prima) a.put(CatenaGesti.voceJson(e).put("stella", stella).put("visto", visto).put("k", stellaDi(e, pc)))
        return catena.aggiungi(CatenaGesti.GIUDIZIO, prima[0].first.name.takeIf { prima.size == 1 } ?: "${prima.size} items", prima[0].first.path,
            if (pc) PC else CLOUD, JSONObject().put("segni", a), visore, mucchio)
    }

    fun cestinoCloud(prima: CloudEntry, voci: List<TrashItem>, copie: List<String>, visore: Boolean, mucchio: Int) =
        catena.aggiungi(CatenaGesti.CESTINO, if (voci.size == 1) voci[0].name else "${voci.size} items", prima.path, CLOUD,
            JSONObject().put("voci", JSONArray().also { a -> voci.forEach { a.put(CatenaGesti.cestinoJson(it)) } }).put("copie", JSONArray(copie)), visore, mucchio)

    fun cestinoPc(prima: CloudEntry, andate: List<String>, visore: Boolean, mucchio: Int) =
        catena.aggiungi(CatenaGesti.CESTINO, if (andate.size == 1) File(andate[0]).name else "${andate.size} items", prima.path, PC,
            JSONObject().put("andate", JSONArray(andate)), visore, mucchio)

    fun sposta(a: List<Pair<CloudEntry, String>>, pc: Boolean, visore: Boolean, mucchio: Int) =
        catena.aggiungi(CatenaGesti.SPOSTA, if (a.size == 1) a[0].first.name else "${a.size} items", a[0].first.path, if (pc) PC else CLOUD,
            JSONObject().put("voci", JSONArray().also { j -> a.forEach { (e, n) -> j.put(CatenaGesti.voceJson(e).put("nuovo", n)) } }), visore, mucchio)

    fun rinomina(prima: CloudEntry, nuova: CloudEntry, pc: Boolean, visore: Boolean, mucchio: Int) =
        catena.aggiungi(CatenaGesti.RINOMINA, prima.name, nuova.path, if (pc) PC else CLOUD,
            JSONObject().put("nuova", CatenaGesti.voceJson(nuova)).put("vecchioNome", prima.name).put("vecchioPath", prima.path), visore, mucchio)

    fun date(file: List<CloudEntry>) =
        catena.aggiungi(CatenaGesti.DATE, if (file.size == 1) file[0].name else "${file.size} dates", file[0].path, CLOUD,
            JSONObject().put("voci", JSONArray().also { a -> file.forEach { a.put(CatenaGesti.voceJson(it)) } }))

    // ---------------------------------------------------------------- i dati → il gesto disfatto (fuori dal filo dello schermo)

    fun stellaDi(e: CloudEntry, pc: Boolean) = if (pc) Chiavi.pc(e.path, e.isDir) else Chiavi.cloud(e.path, e.isDir)
    private fun stelle(pc: Boolean) = if (pc) Casa.stellePc else Casa.stelle

    /** Una voce cambiata di posto o di nome: chi la mostrava (Random, Oggi, stelle, ✓, date) la segue. */
    fun segui(e: CloudEntry, nuovo: String, pc: Boolean) {
        if (!pc) com.the151universe.storage.CloudState.moved(Lista.casa, e.path, nuovo) // porta data, visto, dentro e stelle, anche di tutta una cartella
        val s = stelle(pc)
        val da = stellaDi(e, pc); if (s.ha(da)) s.sposta(da, stellaDi(e.copy(path = nuovo), pc))
        // la data sistemata a mano, il ✓ e le stelle dentro una cartella del PC vanno dietro al file
        if (pc) {
            if (e.isDir) {
                Casa.date.spostaCartella(Chiavi.file(e.ref), Chiavi.file(nuovo)); Giudice.visti.spostaCartella(Chiavi.file(e.ref), Chiavi.file(nuovo))
                s.spostaCartella(Chiavi.pc(e.ref), Chiavi.pc(nuovo))
            } else { Casa.date.sposta(Chiavi.file(e.ref), Chiavi.file(nuovo)); Giudice.visti.sposta(Chiavi.file(e.ref), Chiavi.file(nuovo)) }
        }
    }

    /**
     * Disfa [v]: [cloud] = il cloud di chi chiede (il pannello del Cloud lo ha già, gli altri posti quello acceso),
     * [disco] = le cartelle del PC.
     */
    fun esegui(v: CatenaGesti.Voce, cloud: CloudDrive?, disco: DiscoPc?): Esito {
        val pc = v.posto == PC
        val drive: CloudDrive = (if (pc) disco ?: DiscoPc(File(System.getProperty("user.home"))) else cloud ?: Nube.accendi())
            ?: return Esito.Errore("No cloud connected: Ctrl+Z and Ctrl+Y work again once the cloud is back")
        return when (v.tipo) {
            CatenaGesti.GIUDIZIO -> giudizio(v, pc, drive)
            CatenaGesti.CESTINO -> if (pc) cestinoPc(v) else cestinoCloud(v, drive)
            CatenaGesti.RICESTINA -> CatenaGesti.ributtaNelCestino(Lista.casa, drive, CatenaGesti.lista(v.dati.optJSONArray("voci"), CatenaGesti::voceDa)) { andate ->
                andate.forEach { Giudice.memo.dimentica(it.path.trim('/').substringBeforeLast('/', "")) } }
            CatenaGesti.SPOSTA -> riporta(v, pc, drive)
            CatenaGesti.RINOMINA -> rinominaIndietro(v, pc, drive)
            CatenaGesti.DATE -> CatenaGesti.rimettiDate(drive, Casa.date, CatenaGesti.lista(v.dati.optJSONArray("voci"), CatenaGesti::voceDa), v.nome)
            CatenaGesti.RIDATE -> CatenaGesti.rifaiDate(drive, Casa.date, v.dati, v.nome)
            else -> Esito.Sparito("an unknown step («${v.tipo}»)")
        }
    }

    private fun giudizio(v: CatenaGesti.Voce, pc: Boolean, drive: CloudDrive): Esito {
        val segni = CatenaGesti.lista(v.dati.optJSONArray("segni")) { it }
        val dove = if (pc) null else drive
        val adesso = JSONArray() // #rd13 com'erano prima di rimetterli: il Redo li rimette così
        for (o in segni) {
            val e = CatenaGesti.voceDa(o); val k = o.optString("k").ifEmpty { stellaDi(e, pc) }; val s = stelle(pc)
            val stella = o.optBoolean("stella"); val visto = o.optBoolean("visto")
            adesso.put(CatenaGesti.voceJson(e).put("stella", s.ha(k)).put("visto", Giudice.visto(e)).put("k", k))
            if (s.ha(k) != stella) s.metti(listOf(k), stella, conta = false)
            if (!visto) Giudice.togli(e, dove) else if (!Giudice.visto(e)) Giudice.tieni(e, dove) else if (dove != null) Giudice.spingi(dove)
        }
        return Esito.Fatto(CatenaGesti.fraseGiudizio(v, segni.size), CatenaGesti.Inverso(CatenaGesti.GIUDIZIO, CatenaGesti.giudizioInverso(v, adesso)))
    }

    private fun cestinoCloud(v: CatenaGesti.Voce, drive: CloudDrive): Esito {
        val voci = CatenaGesti.lista(v.dati.optJSONArray("voci"), CatenaGesti::cestinoDa)
        val esito = CatenaGesti.rimettiDalCestino(Lista.casa, drive, voci)
        voci.forEach { Giudice.memo.dimentica(it.origRel.substringBeforeLast('/', "")) } // i conti si rifanno anche sull'Undo
        val copie = v.dati.optJSONArray("copie")?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList()
        // la copia scesa con «Keep on this PC» torna anche lei dal cestino del computer
        val qui = if (copie.isEmpty() || esito is Esito.Sparito) "" else CestinoPc.rimetti(copie).let { r -> if (r == "Back where it was") "" else " · the copy on this PC: $r" }
        return when (esito) { is Esito.Fatto -> Esito.Fatto(esito.testo + qui, esito.inverso); else -> esito }
    }

    private fun cestinoPc(v: CatenaGesti.Voce): Esito {
        val andate = v.dati.optJSONArray("andate")?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList()
        val ancora = CestinoPc.nomi(andate).keys.toList()
        if (ancora.isEmpty()) return Esito.Sparito("«${v.nome}» isn't in the computer's trash any more")
        val r = CestinoPc.rimetti(ancora)
        return if (r == "Back where it was") Esito.Fatto(r) else Esito.Errore(r)
    }

    /** le voci spostate tornano nella cartella di prima, coi loro segni. */
    private fun riporta(v: CatenaGesti.Voce, pc: Boolean, drive: CloudDrive): Esito {
        val a = CatenaGesti.lista(v.dati.optJSONArray("voci")) { CatenaGesti.voceDa(it) to it.getString("nuovo") }
        var ok = 0; var spariti = 0; var msg: String? = null
        val inv = JSONArray() // #rd13 dove sono adesso e dove erano state messe: il Redo le rimanda là
        for ((e, nuovo) in a) try {
            val p = if (pc) nuovo else com.the151universe.storage.uriDecode(nuovo).trim('/')
            val ora = e.copy(ref = nuovo, name = p.substringAfterLast('/'), path = p)
            val ce = if (pc) File(nuovo).exists() else try { drive.info(nuovo) != null } catch (_: Exception) { true }
            if (!ce) { spariti++; continue }
            val su = if (pc) File(e.ref).parent else e.path.trim('/').substringBeforeLast('/', "")
            val r = drive.transfer(ora, su, false)
            segui(ora, if (pc) r else com.the151universe.storage.uriDecode(r).trim('/'), pc); ok++
            inv.put(CatenaGesti.voceJson(ora).put("nuovo", r))
        } catch (x: Exception) { msg = Sbagli.perche(x, pc) }
        if (!pc) try { Casa.stelle.allinea(drive); Casa.date.allinea(drive) } catch (_: Exception) {}
        // i conti delle cartelle toccate (da e verso) non sono più quelli: si rileggono
        if (!pc) a.forEach { (e, nuovo) -> Giudice.memo.dimentica(e.path.trim('/').substringBeforeLast('/', ""))
            Giudice.memo.dimentica(com.the151universe.storage.uriDecode(nuovo).trim('/').substringBeforeLast('/', "")) }
        val i = if (ok > 0) CatenaGesti.Inverso(CatenaGesti.SPOSTA, JSONObject().put("voci", inv)) else null
        if (ok == 0 && spariti == a.size) return Esito.Sparito("«${v.nome}» isn't where it was moved any more")
        msg?.let { return if (ok == 0) Esito.Errore("Couldn't move it back · $it") else Esito.Fatto("${a.size - ok} not moved back · $it", i) }
        return Esito.Fatto(if (a.size == 1) "«${a[0].first.name}» back where it was" else "$ok back where they were", i)
    }

    private fun rinominaIndietro(v: CatenaGesti.Voce, pc: Boolean, drive: CloudDrive): Esito {
        val nuova = CatenaGesti.voceDa(v.dati.getJSONObject("nuova"))
        val vecchio = v.dati.optString("vecchioNome"); val vecchioPath = v.dati.optString("vecchioPath")
        val ce = if (pc) File(nuova.ref).exists() else try { drive.info(nuova.ref) != null } catch (_: Exception) { true }
        if (!ce) return Esito.Sparito("«${nuova.name}» isn't there any more")
        return try {
            val r2 = drive.rename(nuova, vecchio)
            val np = if (pc) r2 else vecchioPath.trim('/')
            segui(nuova, np, pc)
            if (!pc) { Casa.stelle.allinea(drive); Casa.date.allinea(drive); Giudice.memo.dimentica(vecchioPath.trim('/').substringBeforeLast('/', "")) }
            val ora = nuova.copy(ref = r2, name = vecchio, path = np)
            Esito.Fatto("«$vecchio» has its name back", CatenaGesti.Inverso(CatenaGesti.RINOMINA,
                JSONObject().put("nuova", CatenaGesti.voceJson(ora)).put("vecchioNome", nuova.name).put("vecchioPath", nuova.path), ora.path))
        } catch (x: Exception) { Esito.Errore(Sbagli.riga("Couldn't rename it back", x, pc)) }
    }
}
