package com.the151universe.storage

import org.json.JSONArray
import org.json.JSONObject

/**
 * #cl12 la catena dei gesti da disfare, la stessa sul PC (Ctrl+Z) e sul telefono (il bottone Undo) —:
 * «deletes should be instantaneous with an always available option to undo… even after closing and reopening the app».
 *
 * Ogni gesto (A tieni · S stella · D cestino · M sposta · rinomina · date) entra in cima come [Voce]: cosa disfare scritto
 * a DATI (mai una funzione), così la catena si salva su disco ([file], JSON atomico col PID: [scriviAtomico]) e si
 * ricarica all'avvio: chiusa e riaperta l'app, Undo disfa ancora, dal più nuovo al più vecchio. Chi disfa davvero è
 * della piattaforma ([disfaUltimo] riceve l'esecutore): qui solo l'ordine, il salvataggio e le regole:
 *  - una voce si disfa UNA volta ([prendi] la toglie in modo atomico: l'Undo a schermo e Ctrl+Z non la disfano due volte);
 *  - non riuscita per un motivo che passa (rete) torna in cima ([Esito.Errore]): il prossimo Undo riprova;
 *  - non più disfabile (il file non c'è più: [Esito.Sparito]) si salta con la frase onesta e si passa a quella prima.
 *
 * #rd13 Redo («add a redo button next to undo… Both should be instantaneous»): chi disfa dice anche come
 * RIFARE ([Esito.Fatto.inverso], di nuovo dati con lo stesso esecutore): la voce va nella pila [rifare], salvata nello
 * stesso file, così Redo vale anche dopo chiuso e riaperto. Rifatta, il suo inverso torna in cima alla catena (Undo la
 * disfa di nuovo). Un gesto nuovo svuota [rifare] (come ogni Redo); un Undo che non sa dire come rifarsi la svuota anche.
 */
class CatenaGesti(private val file: java.io.File?, private val tetto: Int = TETTO) {
    /** Un gesto: [posto] = dove vale («cloud» o «pc»/«telefono»), [path] la voce da rimettere a schermo, [dati] come disfarlo. */
    class Voce(val id: Long, val tipo: String, val nome: String, val path: String, val posto: String,
               val visore: Boolean, val mucchio: Int, val dati: JSONObject) {
        fun json(): JSONObject = JSONObject().put("id", id).put("tipo", tipo).put("nome", nome).put("path", path).put("posto", posto)
            .put("visore", visore).put("mucchio", mucchio).put("dati", dati)
        companion object {
            fun da(o: JSONObject) = Voce(o.getLong("id"), o.getString("tipo"), o.optString("nome"), o.optString("path"), o.optString("posto"),
                o.optBoolean("visore"), o.optInt("mucchio"), o.optJSONObject("dati") ?: JSONObject())
        }
    }

    /** Com'è andata: la frase da mostrare. */
    sealed class Esito(val testo: String) {
        /** [inverso] = come tornare indietro da qui (dopo un Undo: il Redo; dopo un Redo: l'Undo); null = non si sa. */
        class Fatto(testo: String, val inverso: Inverso? = null) : Esito(testo)
        /** Non si può più: il file non c'è più (cancellato per sempre, spostato altrove…). La voce esce dalla catena. */
        class Sparito(testo: String) : Esito(testo)
        /** Non riuscito adesso (rete, permesso): la voce resta in cima, Undo di nuovo riprova. */
        class Errore(testo: String) : Esito(testo)
    }

    /** #rd13 il contrario di un gesto appena disfatto (o rifatto): [tipo] e [dati] per lo stesso esecutore della catena. */
    class Inverso(val tipo: String, val dati: JSONObject, val path: String? = null)

    private val voci = ArrayList<Voce>()
    /** #rd13 i gesti disfatti, da rifare: l'ultimo disfatto in cima. */
    private val rifare = ArrayList<Voce>()
    private var ultimoId = 0L
    /** Chiamata dopo ogni cambio (il telefono accende o spegne il bottone Undo). */
    @Volatile var cambiata: () -> Unit = {}

    init { carica() }

    private fun carica() {
        val f = file ?: return
        val testo = try { if (f.isFile) f.readText() else return } catch (_: Exception) { return }
        try {
            val a = JSONObject(testo).optJSONArray("voci") ?: JSONArray()
            for (i in 0 until a.length()) try { voci += Voce.da(a.getJSONObject(i)) } catch (_: Exception) {}
            voci.sortBy { it.id }
            val r = JSONObject(testo).optJSONArray("rifare") ?: JSONArray()
            for (i in 0 until r.length()) try { rifare += Voce.da(r.getJSONObject(i)) } catch (_: Exception) {}
            rifare.sortBy { it.id }
            ultimoId = maxOf(voci.lastOrNull()?.id ?: 0L, rifare.lastOrNull()?.id ?: 0L)
        } catch (x: Exception) { Diario.w("CatenaGesti", "catena illeggibile, si riparte vuota: $x") }
    }

    private fun salva() {
        val f = file ?: return
        try { scriviAtomico(f, JSONObject().put("v", 1).put("voci", JSONArray().also { a -> voci.forEach { a.put(it.json()) } })
            .put("rifare", JSONArray().also { a -> rifare.forEach { a.put(it.json()) } }).toString()) }
        catch (x: Exception) { Diario.w("CatenaGesti", "catena non salvata: $x") }
    }

    private fun avvisa() { try { cambiata() } catch (_: Exception) {} }

    /** Un gesto nuovo, in cima. */
    fun aggiungi(tipo: String, nome: String, path: String, posto: String, dati: JSONObject, visore: Boolean = false, mucchio: Int = 0): Voce {
        val v: Voce
        synchronized(this) {
            ultimoId = maxOf(System.currentTimeMillis(), ultimoId + 1)
            v = Voce(ultimoId, tipo, nome, path, posto, visore, mucchio, dati)
            voci += v
            while (voci.size > tetto) voci.removeAt(0)
            rifare.clear() // #rd13 un gesto nuovo: ciò che era disfatto non si rifà più
            salva()
        }
        avvisa()
        return v
    }

    /** #rd13 [inv] come voce nuova in cima a [dove] (la catena o la pila da rifare), con i dati di [da]. Sotto lock. */
    private fun inCima(dove: ArrayList<Voce>, da: Voce, inv: Inverso) {
        ultimoId = maxOf(System.currentTimeMillis(), ultimoId + 1)
        dove += Voce(ultimoId, inv.tipo, da.nome, inv.path ?: da.path, da.posto, da.visore, da.mucchio, inv.dati)
        while (dove.size > tetto) dove.removeAt(0)
    }

    fun vuota(): Boolean = synchronized(this) { voci.isEmpty() }
    fun quante(): Int = synchronized(this) { voci.size }
    fun ultima(): Voce? = synchronized(this) { voci.lastOrNull() }
    fun tutte(): List<Voce> = synchronized(this) { voci.toList() }
    /** #rd13 c'è qualcosa da rifare (il bottone Redo acceso). */
    fun daRifare(): Boolean = synchronized(this) { rifare.isNotEmpty() }
    fun quanteDaRifare(): Int = synchronized(this) { rifare.size }
    fun ultimaDaRifare(): Voce? = synchronized(this) { rifare.lastOrNull() }

    /** Toglie [v] se c'è ancora (catena o pila da rifare): true = tocca a chi l'ha chiesta (una volta sola, anche fra Undo e Ctrl+Z). */
    fun prendi(v: Voce): Boolean {
        val ok = synchronized(this) { (voci.removeAll { it.id == v.id } or rifare.removeAll { it.id == v.id }).also { if (it) salva() } }
        if (ok) avvisa()
        return ok
    }

    /** Rimette [v] al suo posto (un Undo, o un Redo, non riuscito per ora). */
    fun rimetti(v: Voce, daRifare: Boolean = false) {
        val l = if (daRifare) rifare else voci
        synchronized(this) { if (l.none { it.id == v.id }) { l += v; l.sortBy { it.id }; while (l.size > tetto) l.removeAt(0); salva() } }
        avvisa()
    }

    /** Svuota (le prove; «Disconnect»). */
    fun svuota() { synchronized(this) { voci.clear(); rifare.clear(); salva() }; avvisa() }

    /**
     * Disfa [v] con [esegui] (fuori dal filo dello schermo): presa una volta sola; un errore la rimette in cima. null = già
     * disfatta da un altro gesto. riuscita, il suo inverso va nella pila da rifare.
     */
    fun disfa(v: Voce, esegui: (Voce) -> Esito): Esito? = gira(v, esegui, rifacendo = false)

    /** #rd13 Rifà [v] (una voce di [ultimaDaRifare]): come [disfa], all'incontrario. */
    fun rifai(v: Voce, esegui: (Voce) -> Esito): Esito? = gira(v, esegui, rifacendo = true)

    private fun gira(v: Voce, esegui: (Voce) -> Esito, rifacendo: Boolean): Esito? {
        if (!prendi(v)) return null
        val e = try { esegui(v) } catch (x: Exception) { Esito.Errore((if (rifacendo) "Couldn't redo it · " else "Couldn't undo it · ") + (x.message ?: x.javaClass.simpleName)) }
        when (e) {
            is Esito.Errore -> rimetti(v, rifacendo)
            is Esito.Fatto -> {
                synchronized(this) {
                    val inv = e.inverso
                    if (inv != null) inCima(if (rifacendo) voci else rifare, v, inv)
                    else if (!rifacendo) rifare.clear() // non si sa rifarlo: i Redo dietro di lui non avrebbero più senso
                    salva()
                }
                avvisa()
            }
            is Esito.Sparito -> {}
        }
        return e
    }

    /**
     * L'ultimo gesto ancora disfabile: quelle che non si possono più disfare ([Esito.Sparito]) si saltano, e la frase lo
     * dice ([Disfatto.saltate]). null = niente da disfare.
     */
    fun disfaUltimo(esegui: (Voce) -> Esito): Disfatto? = ultimoDi(esegui, rifacendo = false)

    /** #rd13 L'ultimo gesto disfatto, rifatto (Redo); le non più rifacibili si saltano come in [disfaUltimo]. null = niente da rifare. */
    fun rifaiUltimo(esegui: (Voce) -> Esito): Disfatto? = ultimoDi(esegui, rifacendo = true)

    private fun ultimoDi(esegui: (Voce) -> Esito, rifacendo: Boolean): Disfatto? {
        val saltate = ArrayList<String>()
        while (true) {
            val v = (if (rifacendo) ultimaDaRifare() else ultima())
                ?: return if (saltate.isEmpty()) null else Disfatto(null, Esito.Sparito(frase(saltate, null, rifacendo)), saltate)
            val e = gira(v, esegui, rifacendo) ?: continue
            if (e is Esito.Sparito) { saltate += e.testo; continue }
            return Disfatto(v, if (saltate.isEmpty()) e else when (e) {
                is Esito.Fatto -> Esito.Fatto(frase(saltate, e.testo, rifacendo), e.inverso); else -> Esito.Errore(frase(saltate, e.testo, rifacendo)) }, saltate)
        }
    }

    /** L'esito di [disfaUltimo]: [voce] = quella disfatta davvero (null = solo saltate). */
    class Disfatto(val voce: Voce?, val esito: Esito, val saltate: List<String>)

    private fun frase(saltate: List<String>, poi: String?, rifacendo: Boolean = false): String {
        val s = if (saltate.size == 1) saltate[0] else "${saltate.size} older steps can't be ${if (rifacendo) "redone" else "undone"} any more"
        return if (poi == null) s else "$poi · skipped: $s"
    }

    companion object {
        const val TETTO = 200
        const val GIUDIZIO = "giudizio"
        const val CESTINO = "cestino"
        const val SPOSTA = "sposta"
        const val RINOMINA = "rinomina"
        const val DATE = "date"
        /** #rd13 solo come Redo: il cestino disfatto rifatto (di nuovo nel cestino); le date rimesse, sistemate di nuovo. */
        const val RICESTINA = "ricestina"
        const val RIDATE = "ridate"

        // ---------------------------------------------------------------- dati comuni (PC e telefono)

        fun voceJson(e: CloudEntry): JSONObject = JSONObject().put("ref", e.ref).put("name", e.name).put("isDir", e.isDir)
            .put("size", e.size).put("mtime", e.mtime).put("path", e.path)
        fun voceDa(o: JSONObject): CloudEntry = CloudEntry(o.getString("ref"), o.optString("name"), o.optBoolean("isDir"),
            o.optLong("size", -1), o.optLong("mtime"), null, o.optString("path"))

        fun cestinoJson(t: TrashItem): JSONObject = JSONObject().put("id", t.id).put("name", t.name).put("origRel", t.origRel)
            .put("isDir", t.isDir).put("size", t.size).put("deletedAt", t.deletedAt).put("loc", t.loc)
        fun cestinoDa(o: JSONObject) = TrashItem(o.getString("id"), o.optString("name"), o.optString("origRel"), o.optBoolean("isDir"),
            o.optLong("size"), o.optLong("deletedAt"), o.optString("loc"))

        fun <T> lista(a: JSONArray?, f: (JSONObject) -> T): List<T> = if (a == null) emptyList() else (0 until a.length()).map { f(a.getJSONObject(it)) }

        /** #rd13 ✓ e stelle: «rifai» dice se la voce è un Redo (frase giusta: «Redone», non «back as it was»). */
        fun giudizioInverso(v: Voce, segni: JSONArray): JSONObject = JSONObject().put("segni", segni).put("rifai", !v.dati.optBoolean("rifai"))
        fun fraseGiudizio(v: Voce, n: Int): String = if (v.dati.optBoolean("rifai")) (if (n == 1) "Redone: «${v.nome}»" else "Redone: $n items")
            else if (n == 1) "«${v.nome}» is back as it was" else "$n back as they were"

        /** «“a.jpg”» o «3 items»: come si chiama un gesto su [n] voci. */
        fun nomeDi(nomi: List<String>): String = if (nomi.size == 1) "«${nomi[0]}»" else "${nomi.size} items"

        /**
         * Il cestino del cloud disfatto (PC e telefono, lo stesso): ogni voce torna dov'era ([FolderTrash.restore]) e
         * riappare ovunque ([CloudState.revived]). Tutte già sparite dal cestino (svuotato, 30 giorni) = [Esito.Sparito].
         */
        fun rimettiDalCestino(ctx: Context?, drive: CloudDrive, items: List<TrashItem>): Esito {
            if (items.isEmpty()) return Esito.Sparito("Nothing left to put back")
            val t = Trashes.forDrive(drive)
            var ok = 0; var spariti = 0; var errore: Exception? = null
            val tornate = JSONArray() // #rd13 dove sono adesso: il Redo le rimette nel cestino
            for (x in items) try {
                val back = t.restore(x)
                if (ctx != null) CloudState.revived(ctx, listOf(x.origRel, back))
                // il posto vero: la cartella di prima ([TrashItem.origRel] è il percorso intero) col nome dato dal ripristino
                val su = x.origRel.trim('/').substringBeforeLast('/', "")
                val full = (if (su.isEmpty()) "" else "$su/") + back.substringAfterLast('/')
                tornate.put(voceJson(CloudEntry(WebDav.encPath(full).let { if (x.isDir) it else it.trimEnd('/') }, full.substringAfterLast('/'), x.isDir, x.size, 0, null, full)))
                ok++
            } catch (e: CloudException) { if (!e.retry) spariti++ else errore = e } catch (e: Exception) { errore = e }
            val nome = nomeDi(items.map { it.name })
            val inv = if (ok > 0) Inverso(RICESTINA, JSONObject().put("voci", tornate)) else null
            return when {
                ok == items.size -> Esito.Fatto(if (items.size == 1) "Back where it was" else "${items.size} back where they were", inv)
                ok == 0 && spariti == items.size -> Esito.Sparito("$nome isn't in the trash any more")
                ok == 0 && errore != null -> Esito.Errore("Couldn't restore $nome · " + (errore.message ?: ""))
                else -> Esito.Fatto("$ok of ${items.size} back where they were" + if (spariti > 0) " · $spariti not in the trash any more" else "", inv)
            }
        }

        /**
         * #rd13 il Redo di un cestino disfatto (PC e telefono, lo stesso): ogni voce di nuovo nel cestino del cloud, via da
         * ogni vista ([CloudState.deleted]); l'inverso è un [CESTINO] con le voci nuove del cestino (Undo le rimette).
         * [dopo] = ciò che la piattaforma fa in più sulle andate (copie scaricate, conti delle cartelle).
         */
        fun ributtaNelCestino(ctx: Context?, drive: CloudDrive, voci: List<CloudEntry>, dopo: (List<CloudEntry>) -> Unit = {}): Esito {
            if (voci.isEmpty()) return Esito.Sparito("Nothing left to put in the trash")
            val t = Trashes.forDrive(drive)
            val ora = System.currentTimeMillis()
            val nuove = ArrayList<TrashItem>(); val andate = ArrayList<CloudEntry>(); var spariti = 0; var errore: Exception? = null
            for (e in voci) try {
                if ((try { drive.info(e.ref) } catch (_: Exception) { e }) == null) { spariti++; continue }
                val entry = t.deleteOne(e)
                nuove += TrashItem(entry.substringAfterLast('/'), e.name, e.path.trim('/'), e.isDir, e.size.coerceAtLeast(0), ora, "$entry/${e.name}"); andate += e
            } catch (x: Exception) { errore = x }
            if (andate.isNotEmpty()) { if (ctx != null) CloudState.deleted(ctx, andate.map { it.path }); dopo(andate) }
            val nome = nomeDi(voci.map { it.name })
            val inv = if (nuove.isEmpty()) null else Inverso(CESTINO, JSONObject().put("voci", JSONArray().also { a -> nuove.forEach { a.put(cestinoJson(it)) } }))
            return when {
                andate.size == voci.size -> Esito.Fatto(if (voci.size == 1) "$nome is in the trash again" else "${voci.size} in the trash again", inv)
                andate.isEmpty() && spariti == voci.size -> Esito.Sparito("$nome isn't there any more")
                andate.isEmpty() -> Esito.Errore("Couldn't put $nome in the trash · " + (errore?.message ?: ""))
                else -> Esito.Fatto("${andate.size} of ${voci.size} in the trash again", inv)
            }
        }

        /** #rd13 l'Undo delle date (PC e telefono): rimesse com'erano, e come rifarle ([RIDATE]: la data scelta di ognuna). */
        fun rimettiDate(drive: CloudDrive, reg: RegistroDate, voci: List<CloudEntry>, nome: String): Esito {
            val rifai = ArrayList<Pair<CloudEntry, JSONObject>>()
            val (n, msg) = CorreggiData.annullaCloudTutte(drive, reg, voci, rifai)
            if (n == 0) return Esito.Sparito("the dates of «$nome» were already put back")
            val a = JSONArray()
            for ((e, r) in rifai) if (!r.isNull("dopo")) a.put(voceJson(e).put("dopo", r.getLong("dopo")).put("qui", r.optBoolean("qui")))
            return Esito.Fatto(msg, if (a.length() == 0) null else Inverso(RIDATE, JSONObject().put("voci", a)))
        }

        /** #rd13 il Redo delle date: ognuna di nuovo la sua data scelta; l'inverso è il solito [DATE] (Undo la rimette). */
        fun rifaiDate(drive: CloudDrive, reg: RegistroDate, dati: JSONObject, nome: String): Esito {
            val voci = lista(dati.optJSONArray("voci")) { voceDa(it) to it }
            var n = 0; var ultima = ""
            for (qui in listOf(false, true)) {
                val gruppo = voci.filter { it.second.optBoolean("qui") == qui }.map { (e, o) -> Triple(e, o.getLong("dopo"), reg.data(CorreggiData.chiaveCloud(e.path))) }
                if (gruppo.isEmpty()) continue
                val (k, msg) = CorreggiData.cloudTutte(drive, reg, gruppo, qui = qui)
                n += k; ultima = msg
            }
            if (n == 0) return Esito.Errore(ultima.ifEmpty { "Couldn't fix the dates of «$nome» again" })
            return Esito.Fatto(ultima, Inverso(DATE, JSONObject().put("voci", JSONArray().also { a -> voci.forEach { a.put(voceJson(it.first)) } })))
        }
    }
}
