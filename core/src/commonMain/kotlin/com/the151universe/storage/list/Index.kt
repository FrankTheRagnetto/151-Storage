package com.the151universe.storage

import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.util.Calendar
import java.util.zip.GZIPInputStream

/**
 * Gli indici: quelli fatti DAL TELEFONO ([CloudList], `files/index-phone/`) appena ci sono; prima, e come
 * rete di sicurezza, quelli della 151 Machine in `active/.151-index/` (un altro apparecchio li copiava ogni notte fino al 09/10; tolti
 * dalil cloud il 14/10, copia in `~/Backups/apps/151-storage-151-index-2026-10-14/`; il codice resta per chi li ha).
 * Stessa forma, stesso codice. L'app li LEGGE e basta: Today (questo giorno negli anni), Random, Random day, Doppioni, i Preferiti di un altro programma
 * e la ricerca in tutto il cloud. Se la cartella non c'è (un cloud qualunque, un altro utente) queste funzioni non
 * compaiono, senza errori. La logica è quella di `the-151-machine/plugins/files/server.js` portata in Kotlin:
 * `/_onthisday` (2396-2446), `/_random` (2460-2486), `/_random_day` (2496-2508), `/_duplicates` (2353-2388),
 * `/search` (2690-2760). I percorsi degli indici sono relativi ad `active/`.
 */
object Index {
    private const val TAG = "151Storage"
    private const val MAX_AGE = 6 * 3_600_000L

    /** [t] = #sj8z il momento con cui ordinare nello stesso giorno (la legge con l'ora, [CloudList.dataOrdine]); 0 = non si sa. */
    class Item(val path: String, val name: String, val video: Boolean, val date: String, val year: String, val t: Long = 0L)
    /** [files] = le copie da poter togliere, le sole mostrate; [app] = quelle che un lettore usa come copertina o pagina
     *: restano, non si mostrano, e con loro anche TUTTE le [files] si possono togliere. */
    class DupGroup(val size: Long, val files: List<String>, val app: List<String> = emptyList()) {
        val wasted get() = size * (files.size + app.size - 1).coerceAtMost(files.size)
        /** le copie che il gruppo mostra (quelle da poter togliere), nient'altro: il titolo conta ciò che si vede. */
        val copie get() = files.size
    }
    /** Foto quasi uguali dello stesso giorno, la migliore (la più grande) per prima ([CloudList.similar]). */
    class SimGroup(val day: String, val files: List<Pair<String, Long>>) {
        /**
         * #cl12 il titolo del gruppo dice la verità sui tipi: «Similar · 3 photos», «Similar · 2 videos»,
         * «Similar · 4 photos and videos» (prima sempre «photos», anche coi video dentro). PC e telefono, lo stesso.
         */
        val titolo: String get() {
            val video = files.count { mimePerNome(it.first).startsWith("video/") }
            val n = "%,d".format(java.util.Locale.ENGLISH, files.size)
            return "Similar · " + when {
                video == 0 -> if (files.size == 1) "1 photo" else "$n photos"
                video == files.size -> if (files.size == 1) "1 video" else "$n videos"
                else -> "$n photos and videos"
            }
        }
    }

    @Volatile var available = false
        private set
    /** "phone" = la lista fatta dal telefono, "pi" = quella di un altro apparecchio, "" = nessuna. */
    @Volatile var source = ""
        private set
    /** "" se il cloud vede direttamente active/ (sotto-account), "active/" se si è entrati con l'utente principale. */
    @Volatile var prefix = ""
        private set
    /** Le liste del PI (solo per chi le ha ancora); quelle del telefono stanno nei [FileMemo] qui sotto. */
    @Volatile private var piBuckets: Map<String, List<Item>> = emptyMap()
    @Volatile private var piDups: Pair<String, List<DupGroup>> = "" to emptyList()
    /**
     * la lista del telefono (`index-phone/`) si legge solo quando una funzione la chiede (Random, Oggi, Un giorno a
     * caso, Doppioni), UNA volta per processo, e di nuovo solo se il file è cambiato (data + misura). Prima [load] la
     * rileggeva tutta (l'indice delle foto tre volte) a ogni apertura del Cloud e a ogni passaggio del giro delle anteprime.
     */
    @Volatile private var phoneDir: File? = null
    private val mediaMemo = FileMemo { f -> parseMedia(f.readText()) }
    private val dupsMemo = FileMemo { f -> parseDups(f.readText()) }
    private val simsMemo = FileMemo { f -> parseSims(f.readText()) }
    /** C'è almeno un gruppo di doppioni o quasi uguali, secondo la scheda della lista (senza leggere le liste). */
    @Volatile private var dupHint = false
    @Volatile private var simHint = false
    /** le cartelle fuori da Duplicates e Similar ([FuoriDoppioni]), dalla radice del cloud. */
    @Volatile var fuori: Set<String> = emptySet(); private set
    /** Dopo «Hide from Duplicates» / «Show in Duplicates»: si vede subito, senza rifare le liste. */
    fun fuoriAdesso(s: Set<String>) { fuori = s }
    private val buckets: Map<String, List<Item>> get() = phoneDir?.let { mediaMemo.get(File(it, "media-index.json")) } ?: piBuckets
    /**
     * le foto per giorno CON le date sistemate a mano ([RegistroDate]) da qualunque apparecchio, anche dopo che la
     * lista è stata fatta: una data sistemata dal PC sposta subito la foto nel suo giorno di On this day sul telefono.
     * Rifatta solo quando cambiano la lista o il registro.
     */
    @Volatile private var conDateMemo: Triple<Any, Long, Map<String, List<Item>>>? = null
    private val conDate: Map<String, List<Item>> get() {
        val b = buckets
        val reg = RegistroDate.attivo ?: return b
        val v = reg.versione + System.identityHashCode(reg).toLong() * 1_000_003L
        conDateMemo?.let { if (it.first === b && it.second == v) return it.third }
        val perRel = HashMap<String, Long>()
        for ((k, ms) in reg.tutte()) {
            if (!k.startsWith(Chiavi.CLOUD)) continue
            val full = k.removePrefix(Chiavi.CLOUD)
            if (prefix.isEmpty()) perRel[full] = ms else if (full.startsWith(prefix)) perRel[full.removePrefix(prefix)] = ms
        }
        val out: Map<String, List<Item>> = if (perRel.isEmpty()) b else {
            val m = HashMap<String, MutableList<Item>>(b.size + 8)
            for ((key, l) in b) for (i in l) {
                val ms = perRel[i.path.trim('/')] ?: live(i.path)?.let { perRel[it] }
                if (ms == null) m.getOrPut(key) { ArrayList() }.add(i)
                else { val d = LeggeData.giorno(ms); m.getOrPut(d.substring(5)) { ArrayList() }.add(Item(i.path, i.name, i.video, d, d.substring(0, 4), Livelli.momento(ms, i.t))) }
            }
            m
        }
        conDateMemo = Triple(b, v, out)
        return out
    }
    private val dupsNow: Pair<String, List<DupGroup>> get() = phoneDir?.let { dupsMemo.get(File(it, "duplicates.json")) } ?: piDups
    private val sims: List<SimGroup> get() = phoneDir?.let { simsMemo.get(File(it, "similar.json")) } ?: emptyList()
    val dupsBuiltAt: String get() = dupsNow.first
    @Volatile private var favs: List<String> = emptyList()
    /** La lista di un altro apparecchio (`list-cache` in `.151-index`), solo per chi l'ha ancora; quella del telefono la tiene [CloudList.kids]. */
    @Volatile private var listCache: Map<String, List<ListFile.Kid>>? = null
    @Volatile private var loadedFor = ""
    private val lock = Any()

    /** Chi mostra le funzioni (il Cloud) si fa avvisare quando la lista passa da quella di un altro apparecchio a quella del telefono. */
    @Volatile var onChanged: (() -> Unit)? = null
    fun changed() { onChanged?.invoke() }

    fun forget(ctx: Context) {
        available = false; source = ""; piBuckets = emptyMap(); piDups = "" to emptyList(); favs = emptyList(); listCache = null; loadedFor = ""
        phoneDir = null; dupHint = false; simHint = false; fuori = emptySet(); mediaMemo.forget(); dupsMemo.forget(); simsMemo.forget(); missing.clear()
        File(cartellaDati(ctx), "index").deleteRecursively()
        CloudList.forget(ctx)
        CloudState.forget(ctx)
    }

    /**
     * Prepara gli indici. La lista del TELEFONO non si legge qui: si guarda solo la sua scheda (`meta.json`, pochi
     * byte); i file grandi li legge [FileMemo] alla prima funzione che li chiede. Quella del PI si riscarica se vecchia di
     * più di 6 ore. Da chiamare fuori dal thread principale.
     */
    fun load(ctx: Context, drive: CloudDrive, force: Boolean = false) = synchronized(lock) {
        val phone = CloudList.ready(ctx, drive)
        if (!force && loadedFor == drive.label && available && source == (if (phone) "phone" else "pi")) return@synchronized
        try {
            if (phone) {
                val meta = CloudList.meta(ctx, drive) ?: run { available = false; source = ""; loadedFor = drive.label; return@synchronized }
                val dir = CloudList.dir(ctx)
                CloudState.load(ctx)
                piBuckets = emptyMap(); listCache = null
                // i doppioni di un altro apparecchio solo finché il telefono non ha fatto i suoi (come prima)
                piDups = if (File(dir, "duplicates.json").isFile) "" to emptyList()
                    else fetch(ctx, drive, "duplicates", force)?.let { try { parseDups(it) } catch (_: Exception) { null } } ?: ("" to emptyList())
                // i preferiti di un altro programma finché non sono passati nelle stelle dell'app (una volta, CloudList)
                favs = if (meta.has("favsImported")) emptyList() else machineFavs(ctx, drive, force)
                // il cloud ha detto che i preferiti di un altro programma non ci sono → fatto per sempre (prima: 4 domande a ogni avvio)
                if (!meta.has("favsImported") && missingOnBox(drive, "favorites"))
                    CloudList.importMachineFavorites(ctx, drive, CloudList.Scan("", emptyList(), true), emptyList(), none = true)
                // i percorsi della lista del telefono partono dalla sua base («active/» sulil cloud, come un altro apparecchio)
                prefix = meta.optString("base").let { if (it.isEmpty()) "" else "$it/" }
                dupHint = meta.optInt("dupGroups", 0) > 0 || piDups.second.isNotEmpty()
                simHint = if (meta.has("simGroups")) meta.optInt("simGroups", 0) > 0 else File(dir, "similar.json").length() > 100
                fuori = FuoriDoppioni.ricordate(ctx)
                // le modifiche che la lista del telefono conosce già (fatte prima che cominciasse) non servono più nel registro
                CloudState.prune(ctx, listOf("scanAt", "dupsScanAt", "simScanAt").filter { meta.has(it) }.minOfOrNull { meta.optLong(it) } ?: 0L)
                phoneDir = dir
                available = true
                source = "phone"
                loadedFor = drive.label
                return@synchronized
            }
            val media = fetch(ctx, drive, "media-index", force)
                ?: run { available = false; source = ""; loadedFor = drive.label; return@synchronized }
            CloudState.load(ctx)
            phoneDir = null; mediaMemo.forget(); dupsMemo.forget(); simsMemo.forget()
            piBuckets = parseMedia(media)
            listCache = null
            fetch(ctx, drive, "duplicates", force)?.let { piDups = parseDups(it) }
            favs = machineFavs(ctx, drive, force)
            dupHint = piDups.second.isNotEmpty(); simHint = false
            CloudState.prune(ctx, 0L)
            available = true
            source = "pi"
            loadedFor = drive.label
        } catch (e: Exception) {
            Diario.w(TAG, "indici della Machine non letti" + ": " + e)
            available = phoneDir != null || piBuckets.isNotEmpty()
        }
    }

    private fun machineFavs(ctx: Context, drive: CloudDrive, force: Boolean): List<String> = fetch(ctx, drive, "favorites", force)?.let { j ->
        val a = JSONObject(j).optJSONArray("paths")
        if (a == null) emptyList() else (0 until a.length()).map { a.getString(it) }
    } ?: emptyList()

    /**
     * Doppioni da mostrare? Dalla scheda finché le liste non sono in memoria: mai lette sul thread principale.
     * prima diceva «doppioni O quasi uguali» e Similar stava in fondo a Duplicates, dopo 200 gruppi di copie
     * (4.795 sulil cloud il 05/12): nessuno ci arrivava più. Ora Similar ha il suo bottone ([hasSimilar]).
     */
    /** [leggi] = fuori dal thread dello schermo: si leggono le liste e vale anche [fuori] (la scheda non lo sa). */
    fun hasDups(leggi: Boolean = false): Boolean {
        val d = phoneDir ?: return duplicates().isNotEmpty()
        return if (leggi || dupsMemo.ready(File(d, "duplicates.json"))) duplicates().isNotEmpty() else dupHint
    }
    /** quanti gruppi Duplicates mostra (le informazioni dicevano anche quelli fatti solo di copertine); finché la
     *  lista non è in memoria, il numero della scheda [scheda] (mai letta sul thread dello schermo). */
    fun gruppiDoppioni(scheda: Int): Int {
        val d = phoneDir ?: return duplicates().size
        return if (dupsMemo.ready(File(d, "duplicates.json"))) duplicates().size else scheda
    }
    fun hasSimilar(leggi: Boolean = false): Boolean {
        val d = phoneDir ?: return false
        return if (leggi || simsMemo.ready(File(d, "similar.json"))) similar().isNotEmpty() else simHint
    }

    /** Il testo di un indice del PI (copia sul telefono di al più 6 ore), per i semi delle date e il confronto. */
    fun piText(ctx: Context, drive: CloudDrive, name: String): String? = synchronized(lock) {
        val keep = prefix
        try { fetch(ctx, drive, name, false) } catch (_: Exception) { null } finally { if (source == "phone") prefix = keep }
    }

    /** Un indice: dalla copia sul telefono se recente, altrimenti dal cloud (.json o .json.gz, sotto active/ o no). */
    private fun fetch(ctx: Context, drive: CloudDrive, name: String, force: Boolean): String? {
        val cache = File(File(cartellaDati(ctx), "index"), "$name.json")
        // la cartella di partenza degli indici («active/» se si entra dalla radice del cloud) si ricorda INSIEME alla copia:
        // prima si scopriva solo scaricando, e con la copia del telefono (6 ore) restava "" → ogni foto di Random,
        // Oggi, Preferiti cercata nel posto sbagliato, «Not found», «Can't show this photo» (visto sul cloud vero, 08/10)
        val preFile = File(cache.parentFile, "prefix.txt")
        if (!force && cache.isFile && preFile.isFile && System.currentTimeMillis() - cache.lastModified() < MAX_AGE) {
            prefix = preFile.readText()
            return cache.readText()
        }
        // già cercato in questo giro e non c'era → non si ribussa (4 domande al cloud per ogni apertura del Cloud)
        if (!force && !cache.isFile && missing.contains(drive.label + "|" + name)) return null
        var failed = false
        for (pre in listOf(prefix, if (prefix.isEmpty()) "active/" else "")) for (ext in listOf(".json.gz", ".json")) {
            val bytes = try { drive.readSmall("$pre.151-index/$name$ext") } catch (_: Exception) { failed = true; null } ?: continue
            prefix = pre
            val text = if (bytes.size > 2 && bytes[0] == 0x1f.toByte() && bytes[1] == 0x8b.toByte())
                GZIPInputStream(ByteArrayInputStream(bytes)).bufferedReader().readText() else String(bytes, Charsets.UTF_8)
            // #cc13 prima la rinomina non si controllava: ora una copia non salvata si dice, e il testo arriva lo stesso
            try { scriviAtomico(cache, text); scriviAtomico(File(cache.parentFile, "prefix.txt"), pre) }
            catch (x: Exception) { Diario.w("Index", "copia dell'indice non salvata: ${x.message}") }
            return text
        }
        if (cache.isFile && preFile.isFile) prefix = preFile.readText() // cloud non raggiungibile: la copia, col suo posto giusto
        if (!failed && !cache.isFile) missing.add(drive.label + "|" + name)
        return if (cache.isFile) cache.readText() else null
    }

    /**
     * Indici di un altro apparecchio che il cloud ha detto di NON avere (risposta chiara, non un errore di rete), per «cloud|nome».
     * il cloud non ha più `.151-index`; i preferiti di un altro programma non
     * c'erano, l'importazione non si segnava mai fatta e OGNI apertura del Cloud rifaceva quattro domande via SFTP.
     */
    private val missing: MutableSet<String> = java.util.Collections.synchronizedSet(HashSet())
    fun missingOnBox(drive: CloudDrive, name: String) = missing.contains(drive.label + "|" + name)

    /**
     * Dove sta adesso una voce della lista (percorso relativo, come negli indici), secondo [CloudState]: lo stesso, quello
     * nuovo se spostata o rinominata, null se eliminata. TUTTE le funzioni leggono da qui: la lista sul disco può essere di
     * prima di una modifica, quello che si mostra no.
     */
    private fun live(rel: String): String? {
        val full = CloudState.current(prefix + rel.trim('/')) ?: return null
        if (!staysInPhotos(prefix + rel.trim('/'), full)) return null
        return if (prefix.isEmpty()) full else if (full.startsWith(prefix)) full.removePrefix(prefix) else null
    }

    /** Fuori da Camera/ = fuori dalle foto ([Regole.staysInPhotos]). */
    fun staysInPhotos(was: String, now: String): Boolean = Regole.staysInPhotos(was, now)
    private fun liveItem(i: Item): Item? = live(i.path)?.let { np -> if (np == i.path.trim('/')) i else Item(np, np.substringAfterLast('/'), i.video, i.date, i.year, i.t) }

    /** L'indice delle foto letto UNA volta (prima: tre volte lo stesso testo, per la data e per i gruppi). */
    private fun parseMedia(text: String): Map<String, List<Item>> {
        val b = JSONObject(text).getJSONObject("buckets")
        val out = HashMap<String, List<Item>>(400)
        for (k in b.keys()) {
            val a = b.getJSONArray(k)
            out[k] = (0 until a.length()).map { i -> a.getJSONObject(i).let { o ->
                Item(o.getString("path"), o.optString("name", o.getString("path").substringAfterLast('/')), o.optString("kind") == "video",
                    o.optString("capturedDate"), o.optString("year"), o.optLong("t", 0L))
            } }
        }
        return out
    }

    /** (data della lista, gruppi). */
    private fun parseDups(text: String): Pair<String, List<DupGroup>> {
        val o = JSONObject(text)
        val at = o.optString("builtAt").take(10)
        val g = o.optJSONArray("groups") ?: return at to emptyList()
        return at to (0 until g.length()).map { i -> g.getJSONObject(i).let { x ->
            val f = x.getJSONArray("files")
            // «part» scritto dalla ricerca; una lista di prima (senza «parts») sa solo i nomi di copertina
            val (app, resto) = (0 until f.length()).map { f.getJSONObject(it) }
                .partition { it.has("part") || (!o.optBoolean("parts") && it.getString("path").substringAfterLast('/').let { n -> PartiApp.nomeCopertina(n) || PartiApp.nomePagina(n) }) }
            DupGroup(x.optLong("size"), resto.map { it.getString("path") }, app.map { it.getString("path") })
        } }.sortedByDescending { it.wasted }
    }

    private fun parseSims(text: String): List<SimGroup> = try {
        val g = JSONObject(text).getJSONArray("groups")
        (0 until g.length()).map { i -> g.getJSONObject(i).let { x -> val f = x.getJSONArray("files")
            SimGroup(x.optString("day"), (0 until f.length()).map { j -> f.getJSONObject(j).let { it.getString("path") to it.optLong("size", -1) } }) } }
    } catch (_: Exception) { emptyList() }

    // ------------------------------------------------------------ le funzioni (server.js portato)

    fun mmdd(cal: Calendar) = String.format(java.util.Locale.ROOT, "%02d-%02d", cal.get(Calendar.MONTH) + 1, cal.get(Calendar.DAY_OF_MONTH))

    /** Today: per anno, dal più vecchio, dentro l'anno per data (server.js:2420-2440). */
    fun onThisDay(key: String): List<Pair<String, List<Item>>> =
        (conDate[key] ?: emptyList()).mapNotNull { liveItem(it) }.groupBy { it.year }.toSortedMap().map { (y, l) -> y to l.sortedWith(compareBy<Item> { it.date }.thenBy { momento(it) }.thenBy { it.path.lowercase() }) }

    /** il momento di [i] per ordinare nel suo giorno: [Item.t] se cade quel giorno, se no l'ora del nome, se no 0. */
    fun momento(i: Item): Long = i.t.takeIf { it > 0 && LeggeData.giorno(it) == i.date }
        ?: LeggeData.nome(i.name)?.takeIf { it.second && LeggeData.giorno(it.first) == i.date }?.first ?: 0L

    /** Random: [n] a caso fra tutti (Fisher-Yates parziale, server.js:2466-2486). Con [ready]: fra al più 600 pescati a
     *  caso, prima quelli che hanno già l'anteprima sul telefono, poi gli altri (mai 26.000 controlli a ogni tocco).
     *  con [tieni] si pesca solo fra quelle che passano (in Sort mode: mai una già giudicata). */
    fun random(n: Int = 16, ready: ((String) -> Boolean)? = null, tieni: ((Item) -> Boolean)? = null): List<Item> {
        val all = ArrayList<Item>(); conDate.values.forEach { all += it }
        val quante = if (ready == null) n else 600
        val picked = ArrayList<Item>(quante)
        var i = 0
        while (i < all.size && picked.size < quante) {
            val j = i + (Math.random() * (all.size - i)).toInt(); val t = all[i]; all[i] = all[j]; all[j] = t
            val lv = liveItem(all[i]); i++
            if (lv != null && (tieni == null || tieni(lv))) picked += lv
        }
        if (ready == null) return picked
        val (yes, no) = picked.partition { ready(it.path) }
        return (yes.take(n) + no.take(n - minOf(n, yes.size))).shuffled()
    }

    /** dove sta adesso [rel] (una spostata si segue), null = eliminata. Per il mucchio di Random del PC. */
    fun vivo(rel: String): String? = live(rel)

    /**
     * #rd07 il mucchio di Random («un mucchio fisso di ~20; dalla 20 alla 21 arrivano 20 nuove»): [n] vive a
     * caso E TUTTE le loro uguali e simili, una dopo l'altra (il gruppo si decide intero: buttarne una non fa sparire le
     * altre; le ospiti da fuori mucchio restano — Director 07/12). Percorsi relativi, ordine stabile finché non si ripesca.
     */
    /** #rd07 quante a caso in un mucchio di Random, PC e telefono. */
    const val QUANTE_RANDOM = 20
    /** #cl12 la riga di Random, la stessa sul PC e sul telefono: il conto dei file è più alto perché ci sono le simili. */
    val rigaRandom: String get() = "$QUANTE_RANDOM at random with their look-alikes"

    fun mucchio(n: Int, tieni: ((Item) -> Boolean)? = null): List<String> {
        val out = LinkedHashSet<String>(n * 2)
        for (x in random(n, tieni = tieni)) {
            out += x.path.trim('/')
            for (v in vicini(prefix + x.path.trim('/'))) out += (if (prefix.isEmpty()) v else v.removePrefix(prefix)).trim('/')
        }
        return out.toList()
    }

    /**
     * #ph09 «tutta la libreria»: ogni foto e video vivo, dal più nuovo, col giorno della legge (date sistemate
     * comprese, [conDate]); dove la lista non ha la data vale il mese della cartella ([LeggeData.cartella], il giorno 1),
     * se no in fondo. Nello stesso giorno per nome, la foto prima del suo video (Live Photo insieme).
     */
    fun libreria(vecchie: Boolean = false): List<Item> {
        val out = ArrayList<Item>()
        for (l in conDate.values) for (i in l) liveItem(i)?.let { v ->
            val d = v.date.takeIf { it.length >= 10 }
                ?: LeggeData.cartella(v.path.trim('/').substringBeforeLast('/', ""))?.let { LeggeData.giorno(it.first) } ?: ""
            out += if (d == v.date) v else Item(v.path, v.name, v.video, d, d.take(4), v.t)
        }
        // nello stesso giorno il momento vero ([momento]: la legge con l'ora, se no l'ora del nome), poi il nome;
        // [vecchie] = Oldest («manca Oldest ↔ Newest»): la stessa fila al contrario; la foto prima del suo video
        val ora = HashMap<String, Long>(out.size * 2)
        for (i in out) ora[i.path] = momento(i)
        val c = compareBy<Item> { it.date }.thenBy { ora[it.path] ?: 0L }.thenBy { it.path.substringBeforeLast('.').lowercase() }
        return out.sortedWith((if (vecchie) c else c.reversed()).thenBy { if (it.video) 1 else 0 })
    }

    /** #cl12 quante foto e video mostra Whole library adesso ([libreria]: vive, dove stanno adesso), senza ordinarle. */
    fun quanteInLibreria(): Int { var n = 0; for (l in conDate.values) for (i in l) if (live(i.path) != null) n++; return n }

    /**
     * #cl12 la riga di «About the cloud list» (PC e telefono, la stessa): prima diceva «21,161 photos and videos», il conto
     * del giorno in cui la lista è stata fatta, mentre Whole library ne mostrava 21,016 (le cancellate e le spostate fuori
     * da allora non ci sono più). Ora il numero di Whole library, e la differenza dichiarata.
     */
    fun righeLista(media: Long, files: Long, dirs: Long): String {
        val n = { x: Long -> Scritte.numero(x) }
        val ora = if (available) quanteInLibreria().toLong() else -1L
        val foto = if (ora < 0) n(media) + " photos and videos when the list was made"
            else n(ora) + " photos and videos in Whole library" + (if (media > ora) " (" + n(media) + " when the list was made: " + n(media - ora) + " deleted or moved since)" else "")
        return foto + " · " + n(files) + " files in " + n(dirs) + " folders."
    }

    /** Random day: un giorno a caso fra quelli che hanno almeno una foto (uguale probabilità per giorno, server.js:2502). */
    fun randomDay(): String? = conDate.filterValues { l -> l.any { live(it.path) != null } }.keys.randomOrNull()

    /**
     * ogni foto e video vivo (dove sta adesso) col suo giorno di scatto, date sistemate a mano comprese ([conDate]):
     * (chiave «cloud:» dalla radice del cloud, «AAAA-MM-GG»). Per il file dei giorni ([Giornale.giorni]).
     */
    fun giorniScatto(): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>()
        for (l in conDate.values) for (i in l) liveItem(i)?.let { v -> out += (Chiavi.CLOUD + prefix + v.path.trim('/')) to v.date }
        return out
    }
    /**
     * OGNI foto e video vivo della lista intera ([kids], [CloudList.kids]) come li contano le cartelle
     * ([Tipi.isMedia], [Giudizio]: anche RAW e MTS, che la lista per giorno non ha), stessa portata della lista (Camera/
     * se il cloud ce l'ha), giorno "" = non si sa. Dopo [giorniScatto] in [Giornale.giorni]: il totale scritto è il
     * numero che si vede nelle cartelle (prima 22 000 contro 22 484: 400 ARW, 75 CR2, 9 MTS).
     */
    fun mediaVivi(kids: Map<String, List<ListFile.Kid>>): List<Pair<String, String>> {
        val footage = kids[""]?.any { it.isDir && it.name == "Camera" } == true
        val out = ArrayList<Pair<String, String>>()
        for ((dir, l) in kids) {
            if (footage && dir != "Camera" && !dir.startsWith("Camera/")) continue
            if (dir.isNotEmpty() && dir.split('/').any { it.startsWith('.') }) continue
            for (k in l) {
                if (k.isDir || k.name.startsWith(".") || !Tipi.isMedia(k.name)) continue
                live(if (dir.isEmpty()) k.name else "$dir/${k.name}")?.let { out += (Chiavi.CLOUD + prefix + it) to "" }
            }
        }
        return out
    }

    /** cambia quando cambia la lista (rifatta o riletta) o il registro delle date: il file dei giorni va rifatto. */
    fun firmaGiorni(): Long = System.identityHashCode(conDate).toLong()

    /** Tutte le foto e i video della lista, vivi: il travaso delle anteprime condivise sul PC li passa tutti. */
    fun tuttiMedia(): List<Item> = buckets.values.flatMap { it }.mapNotNull { liveItem(it) }

    private fun visibile(rel: String): String? = live(rel)?.takeUnless { FuoriDoppioni.dentro(prefix + it, fuori) }
    /**
     * la copertina o la pagina che un lettore usa ([PartiApp], [DupGroup.app]) non si mostra da togliere: due
     * copertine uguali in due audiolibri non sono un doppione. un gruppo è fatto di ALMENO DUE copie
     * da poter togliere, mai di una sola foto accanto a una copia invisibile («the copy an app uses stays»).
     */
    fun duplicates(): List<DupGroup> = dupsNow.second.mapNotNull { g ->
        val app = g.app.mapNotNull { live(it) }.distinct()
        g.files.mapNotNull { visibile(it) }.distinct().filterNot { it in app }
            .takeIf { it.size > 1 }?.let { DupGroup(g.size, it, app) }
    }
    fun similar(): List<SimGroup> = sims.mapNotNull { g -> g.files.mapNotNull { (p, sz) -> visibile(p)?.let { it to sz } }.distinctBy { it.first }.takeIf { it.size > 1 }?.let { SimGroup(g.day, it) } }
    fun machineFavorites(): List<String> = favs.mapNotNull { live(it) }

    /** (doppioni, simili, cartelle fuori, versione di [CloudState]) → percorso relativo → il suo gruppo. */
    @Volatile private var viciniMemo: Pair<Array<Any>, Map<String, List<String>>>? = null
    /**
     * #so05 passo 2: le copie uguali e le foto simili di [full] (percorso pieno, come `CloudEntry.path`), lei compresa, per
     * metterle una dopo l'altra mentre si giudica (prima affiancate); vuota = è sola. Un file in un gruppo di copie E in uno di simili: un gruppo solo.
     */
    fun vicini(full: String): List<String> {
        val f = full.trim('/')
        if (prefix.isNotEmpty() && !f.startsWith(prefix)) return emptyList()
        val chiave = arrayOf<Any>(dupsNow, sims, fuori, CloudState.version)
        val m = viciniMemo?.takeIf { v -> v.first.indices.all { v.first[it] === chiave[it] || (it == 3 && v.first[it] == chiave[it]) } }?.second ?: run {
            val out = HashMap<String, List<String>>()
            fun unisci(g: List<String>) { val tutti = (g + g.flatMap { out[it] ?: emptyList() }).distinct(); for (p in tutti) out[p] = tutti }
            // Duplicates guarda tutti i file; accanto nel visore e nel giudizio solo foto e video
            duplicates().forEach { g -> unisci(g.files.filter { CloudList.kindOf(it.substringAfterLast('/')) != null }) }
            similar().forEach { g -> unisci(g.files.map { it.first }) }
            viciniMemo = chiave to out
            out
        }
        return m[f.removePrefix(prefix)]?.map { prefix + it } ?: emptyList()
    }

    /** Ricerca per nome in tutto il cloud: tutte le parole nel nome; prima i nomi uguali, poi che iniziano così (server.js:2690). */
    private fun kids(ctx: Context, drive: CloudDrive): Map<String, List<ListFile.Kid>>? =
        if (source == "phone") CloudList.kids(ctx) else listCache ?: synchronized(lock) {
        listCache ?: try {
            fetch(ctx, drive, "list-cache", false)?.let { t ->
                val e = JSONObject(t).getJSONObject("entries")
                val m = HashMap<String, List<ListFile.Kid>>(e.length())
                for (dir in e.keys()) {
                    val a = e.getJSONArray(dir)
                    m[dir] = (0 until a.length()).map { a.getJSONObject(it).let { c ->
                        ListFile.Kid(c.getString("name"), c.optString("type") == "directory", c.optLong("size", -1), c.optLong("mtime", 0)) } }
                }
                m
            }
        } catch (x: Exception) { Diario.w(TAG, "list-cache" + ": " + x); null }.also { listCache = it }
    }

    /** Quanti risultati al più dà una ricerca ([search]); il conto che lo tocca si scrive «500+» ([Scritte.contoTetto]). */
    const val TETTO_RICERCA = 500

    fun search(ctx: Context, drive: CloudDrive, q: String, limit: Int = TETTO_RICERCA): List<CloudEntry>? {
        val lc = kids(ctx, drive) ?: return null
        val words = q.lowercase().split(' ').filter { it.isNotBlank() }
        if (words.isEmpty()) return emptyList()
        val hits = ArrayList<Triple<Int, String, Boolean>>()
        for ((dir, kids) in lc) {
            if (dir.split('/').any { it.startsWith('.') }) continue
            for (k in kids) {
                val name = k.name; val isDir = k.isDir
                if (name.startsWith('.')) continue
                val n = name.lowercase()
                if (!words.all { n.contains(it) }) continue
                val rank = when { n == q.lowercase() -> 0; n.startsWith(words[0]) -> 1; else -> 2 }
                hits += Triple(rank, if (dir.isEmpty()) name else "$dir/$name", isDir)
            }
        }
        return hits.sortedWith(compareBy<Triple<Int, String, Boolean>> { it.first }.thenBy { it.second.length })
            .mapNotNull { (r, p, d) -> live(p)?.let { Triple(r, it, d) } }.distinctBy { it.second }.take(limit)
            .map { (_, p, d) -> entry(ctx, drive, p, d) }
    }

    /** tutte le cartelle della lista di tutto il cloud (senza le nascoste), percorsi dalla radice; null se non c'è. */
    fun cartelle(ctx: Context, drive: CloudDrive): List<String>? {
        val lc = kids(ctx, drive) ?: return null
        val out = ArrayList<String>()
        for ((dir, ks) in lc) {
            if (dir.split('/').any { it.startsWith('.') }) continue
            // dove sta adesso (spostata, rinominata, eliminata), ma senza la regola delle foto di [live]
            for (k in ks) if (k.isDir && !k.name.startsWith('.')) CloudState.current(prefix + (if (dir.isEmpty()) k.name else "$dir/${k.name}"))?.let { out += it.trim('/') }
        }
        return out.distinct()
    }

    /**
     * La voce come la vede una cartella del Cloud: con la sua dimensione e la sua data dalla lista di tutto il cloud
     * («ogni vista speciale usa la stessa casella di una cartella»). Senza, Random, Oggi, Doppioni e la
     * ricerca avevano voci senza dimensione né data: anteprima chiesta di nuovo alla rete, segno «sul telefono»,
     * scheda del visore e tocco diversi dalla stessa foto in cartella. [path] relativo alla base, come negli indici.
     */
    fun entry(ctx: Context, drive: CloudDrive, path: String, isDir: Boolean = false): CloudEntry {
        val e = entryOf(path, isDir)
        if (isDir) return e
        val rel = path.trim('/')
        val k = kids(ctx, drive)?.get(rel.substringBeforeLast('/', ""))?.firstOrNull { it.name == rel.substringAfterLast('/') && !it.isDir } ?: return e
        return e.copy(size = k.size, mtime = k.mtime)
    }
    /** Come [entry], da un percorso pieno (dalla radice del cloud dell'app, come le stelle). */
    fun entryFull(ctx: Context, drive: CloudDrive, full: String, isDir: Boolean = false): CloudEntry? =
        full.trim('/').let { f -> if (prefix.isEmpty() || f.startsWith(prefix)) entry(ctx, drive, f.removePrefix(prefix), isDir) else null }

    /** Un percorso dell'indice (relativo ad active/) come voce sfogliabile del cloud. */
    fun entryOf(path: String, isDir: Boolean = false, size: Long = -1): CloudEntry {
        val full = prefix + path.trim('/')
        val ref = WebDav.encPath(full).let { if (isDir) it else it.trimEnd('/') }
        return CloudEntry(ref, full.substringAfterLast('/'), isDir, size, 0, null, full)
    }
}
