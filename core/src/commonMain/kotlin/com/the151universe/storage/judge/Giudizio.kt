package com.the151universe.storage

import java.util.concurrent.ConcurrentHashMap

/**
 * #so05 passo 2 — il flusso del giudice («A = keep · S = star · D = trash. That's all there is to it. That's my
 * part.»), la parte che PC e telefono hanno in comune: cosa vuol dire «giudicata», i colori delle cartelle e la loro barra.
 *
 * Una foto è giudicata quando l'utente l'ha tenuta (A, [Visti]) o stellata (S, [Stelle]); D la manda nel cestino, quindi non c'è
 * più da contare. Una cartella (decisione sigillata):
 *  - **verde** = l'utente ha giudicato tutto quello che c'è dentro;
 *  - **blu** = ogni data è vera (scelta a mano, letta dentro il file o nel nome: mai solo la cartella o l'orologio) E dentro
 *    c'è solo ciò che le appartiene (se il nome della cartella dice un periodo, ogni data cade lì);
 *  - **oro** = tutte e due: la cartella da dimenticare.
 * Contano solo foto e video ([Tipi.isMedia]): un PDF in un mese non lo rende né verde né blu.
 */
object Giudizio {
    /** L'albero più grande che si legge per un colore: ~4 MB di `ls -lR` = ~40 000 file. */
    const val TETTO_ALBERO = 4 shl 20
    enum class Colore { NESSUNO, VERDE, BLU, ORO }

    /** [peso] = i byte di tutti i file dell'albero, [prima]/[ultima] = la data mostrata delle sue foto al 10% e al
     *  90% (una foto fuori posto non conta; 0 = non si sa): così Newest/Oldest/Largest riordinano anche le cartelle ([Livelli.perCartelle]). */
    class Avanzamento(val media: Int, val giudicate: Int, val dateGiuste: Int, val peso: Long = 0, val prima: Long = 0, val ultima: Long = 0) {
        val verde get() = media > 0 && giudicate >= media
        val blu get() = media > 0 && dateGiuste >= media
        val colore get() = when { verde && blu -> Colore.ORO; verde -> Colore.VERDE; blu -> Colore.BLU; else -> Colore.NESSUNO }
        /** 0..1, quanto è giudicato (la barra). */
        val quota get() = if (media == 0) 0f else giudicate.toFloat() / media
        /** «12/40 judged · dates 38/40» sotto il nome della cartella (corta: la tessera è larga 250 dp).
         *  tutte giuste = «dates ✓», così il numero non viene mai mangiato dal taglio (mockup 07/12). */
        fun testo() = "${Scritte.numero(giudicate)}/${Scritte.numero(media)} judged · dates " +
            (if (dateGiuste >= media && media > 0) "✓" else "${Scritte.numero(dateGiuste)}/${Scritte.numero(media)}")
        /** #cl12 quante restano da giudicare: la stessa sottrazione per la tessera e per il contatore in testa ([DateCartella.daGiudicare]). */
        val daGiudicare get() = media - giudicate
        fun uguale(o: Avanzamento) = media == o.media && giudicate == o.giudicate && dateGiuste == o.dateGiuste &&
            peso == o.peso && prima == o.prima && ultima == o.ultima
    }

    private val CERTE = setOf(LeggeData.Fonte.UTENTE, LeggeData.Fonte.DENTRO, LeggeData.Fonte.NOME)

    /** La data eletta è vera (testimone vero) e cade nel periodo che il nome della cartella dice, se ne dice uno. */
    fun dataGiusta(el: LeggeData.Eletta?, periodo: Pair<Long, Long>?): Boolean =
        el != null && el.fonte in CERTE && (periodo == null || el.qui || (el.ms >= periodo.first && el.ms < periodo.second))

    /** «date?»: la sola volta che la macchina ha bisogno dell'utente su una foto (data presa dalla cartella o dall'orologio, o
     *  fuori dal periodo della sua cartella). */
    fun dataDubbia(el: LeggeData.Eletta?, cartella: String): Boolean = !dataGiusta(el, LeggeData.cartella(cartella))

    /**
     * la fila del visore con
     * le uguali e le simili subito dopo la prima che si incontra, una per volta e a tutto schermo. Quelle che la vista non
     * ha (Random, un'altra cartella) entrano come ospiti da [ospite]; null = non c'è più, si salta. L'ordine della vista
     * per il resto non cambia.
     */
    fun <T> inFila(voci: List<T>, chiave: (T) -> String, vicini: (T) -> List<String>, ospite: (String) -> T?): List<T> {
        val perChiave = voci.associateBy(chiave)
        // le Live Photo della vista (foto + video con lo stesso nome nella stessa cartella): insieme, prima le foto
        val vive = FotoVive.coppie(perChiave.keys).values.flatMap { g -> val o = g.sortedBy { if (FotoVive.eFoto(it)) 0 else 1 }; o.map { it to o } }.toMap()
        val messe = HashSet<String>(voci.size * 2)
        val out = ArrayList<T>(voci.size)
        /** [k] con la sua Live Photo intera (una coppia sta sempre unita, anche quando entra come simile). */
        fun metti(k: String, x: T?): List<T> {
            val gruppo = vive[k] ?: return if (x != null && messe.add(k)) listOf(x) else emptyList()
            return gruppo.mapNotNull { g -> perChiave[g]?.takeIf { messe.add(g) } }
        }
        for (x0 in voci) {
            if (chiave(x0) in messe) continue
            val messi = metti(chiave(x0), x0)
            out.addAll(messi)
            for (x in messi) for (p in vicini(x)) if (p !in messe) out.addAll(metti(p, perChiave[p] ?: if (vive[p] == null) ospite(p) else null))
        }
        return out
    }

    /**
     * #cl12 la data in testa al visore, PC e telefono: una data vera com'è («16 Oct 2010, 04:40» se l'ora è vera); una
     * data che è un'ipotesi ([dataDubbia]: cartella, orologio, fuori dal periodo) col «?» e senza l'ora («16 Oct 2010?»),
     * mai detta come certa (prima il telefono diceva «16 Oct 2010, 04:40» sopra il suo «Date is a guess»).
     */
    fun dataDetta(el: LeggeData.Eletta, cartella: String, oraVera: Boolean = false): String =
        if (dataDubbia(el, cartella)) Scritte.giorno(el.ms) + "?" else if (oraVera) Scritte.giornoOra(el.ms) else Scritte.giorno(el.ms)

    /** il perché di «date?» a parole, senza il gesto (lo aggiunge la
     *  vista: tasto sul PC, tocco sul telefono). null = la data è vera, niente da dire. */
    fun perche(el: LeggeData.Eletta?, cartella: String): String? {
        val periodo = LeggeData.cartella(cartella)
        if (dataGiusta(el, periodo)) return null
        val giorno = el?.let { java.time.Instant.ofEpochMilli(it.ms).atZone(java.time.ZoneId.systemDefault()).toLocalDate() }
        // una cartella-giorno («2025-01-25»)
        // dice un giorno solo, e va detto quel giorno, non il mese
        val mese = nomePeriodo(periodo)
        return when {
            el == null -> "Date unknown: nothing tells when this was shot"
            el.fonte == LeggeData.Fonte.CARTELLA -> "Date is a guess: nothing inside the photo or in its name says when it was shot, so it takes the folder's month"
            el.fonte == LeggeData.Fonte.OROLOGIO -> "Date is a guess: only the file's clock says $giorno, and that clock changes when a file is copied"
            else -> "Date doesn't match the folder: the photo says $giorno, the folder says $mese"
        }
    }

    /**
     * cosa manca alla cartella, a parole, e cosa fare. Due gruppi diversi, due gesti diversi:
     *  - [senza]: niente dentro il file né nel nome dice quando è stato fatto (la data viene dalla cartella o dall'orologio):
     *    qui serve l'utente, e «Fix dates» le conferma tutte in un colpo (o mette una data sola per tutte);
     *  - [fuori]: il file dice un altro mese della cartella: la data è vera, è il posto che non torna (si apre e si sistema
     *    una alla volta, o si sposta).
     */
    class DateCartella<T>(val media: Int, val daGiudicare: Int, val senza: List<Pair<T, LeggeData.Eletta?>>, val fuori: List<Pair<T, LeggeData.Eletta>>, val mese: String?,
                          /** contata sull'albero intero, quante da confermare in ogni sottocartella (la più piena prima). */
                          val dove: List<Pair<String, Int>> = emptyList(),
                          /** quante da giudicare in ogni sottocartella; [base] = la cartella stessa («loose in this folder»). */
                          val daGiudicareDove: List<Pair<String, Int>> = emptyList(), val base: String = "",
                          /** la cartella di ogni voce e quante foto e video ha ogni cartella (per i gruppi di [domande]). */
                          val cartellaDi: (T) -> String = { base }, val mediaDove: Map<String, Int> = emptyMap()) {
        private fun nome(d: String) = if (d == base) "loose in this folder" else d.substringAfterLast('/')
        val daConfermare get() = senza.size + fuori.size

        /**
         * le foto che dicono un altro mese, raccolte per cartella e per mese detto, la più
         * grossa prima. Ogni gruppo è UNA domanda all'utente con un gesto per risposta ([Domanda]).
         */
        fun domande(): List<Domanda<T>> = fuori.groupBy { (x, el) -> val d = cartellaDi(x).trim('/').ifEmpty { base }
                // una cartella-giorno («2025-01-26»): la domanda è per giorno, non per mese
                Triple(d, meseDi(el.ms), if (unGiorno(LeggeData.cartella(d))) giornoDi(el.ms) else null) }
            .map { (k, v) -> Domanda(k.first, nomePeriodo(LeggeData.cartella(k.first)), k.second, v, v.size >= (mediaDove[k.first] ?: Int.MAX_VALUE), k.third) }
            .sortedWith(compareByDescending<Domanda<T>> { it.voci.size }.thenBy { it.cartella })
        /** Il contatore in testa alla cartella: «16 to judge · 6 dates to confirm», «All judged · all dates sure». */
        fun contatore(): String = listOf(
            if (daGiudicare == 0) "All judged" else "${Scritte.numero(daGiudicare)} to judge",
            when (daConfermare) { 0 -> "all dates sure"; 1 -> "1 date to confirm"; else -> "${Scritte.numero(daConfermare)} dates to confirm" },
        ).joinToString(" · ")
        /** Il perché a parole, null = niente da confermare. */
        fun parole(conDove: Boolean = true): String? {
            // dove sono quelle da
            // giudicare, anche le foto sciolte accanto alle sottocartelle. #zqj2 («I really don't like the little
            // descriptive lines which say what I have to judge»): il telefono passa [conDove] = false, resta solo il perché delle date
            val giud = if (!conDove || daGiudicareDove.isEmpty()) null
                else "To judge: " + daGiudicareDove.take(4).joinToString(", ") { (d, n) -> "${nome(d)} (${Scritte.numero(n)})" } + (if (daGiudicareDove.size > 4) " and ${Scritte.numero(daGiudicareDove.size - 4)} more folders" else "")
            if (daConfermare == 0) return giud?.let { "$it." }
            // #sm06 («213 pictures, so many to confirm… I don't even know why that's there and what it's doing»):
            // detto come a una persona: cosa manca, perché, e cosa fa il bottone
            val r = ArrayList<String>()
            if (senza.isNotEmpty()) r += (if (senza.size == 1) "1 photo has" else "${Scritte.numero(senza.size)} photos have") + " no date written inside or in the name, so the app " +
                (if (mese != null) "guesses $mese from the folder" else "guesses from the file's clock, which changes when a file is copied") +
                ". FIX DATES makes the guess official (or sets the day you type)"
            if (fuori.isNotEmpty()) r += (if (fuori.size == 1) "1 photo says" else "${Scritte.numero(fuori.size)} photos say") + " it was taken in another month" +
                (if (mese != null) " than $mese" else "") + ": FIX DATES asks you about them, folder by folder, one tap per answer"
            if (dove.size > 1 || (dove.size == 1 && mese == null)) r += "Dates to confirm: " + dove.take(4).joinToString(", ") { (d, n) -> "${nome(d)} (${Scritte.numero(n)})" } +
                (if (dove.size > 4) " and ${Scritte.numero(dove.size - 4)} more folders" else "")
            giud?.let { r += it }
            return r.joinToString(". ") + "."
        }
    }

    /**
     * #dt06 una domanda all'utente: in [cartella] (che dice [meseCartella]) [voci] dicono [mese]. [tutta] = ogni foto e video
     * della cartella dice quel mese (forse è il nome della cartella a sbagliare). Le risposte, un gesto ognuna:
     *  - «It belongs here»: date giuste, la foto sta bene qui (un viaggio a cavallo di due mesi) → [CorreggiData.qui];
     *  - «The camera was wrong»: vale il mese della cartella, stesso giorno e ora → [spostaNelMese];
     *  - «Move to <mese>»: la foto va nel suo mese (lo sposta l'app, come Move).
     */
    class Domanda<T>(val cartella: String, val meseCartella: String?, val mese: java.time.YearMonth, val voci: List<Pair<T, LeggeData.Eletta>>, val tutta: Boolean,
                     /** la cartella dice un giorno solo: la domanda è per quel giorno */ val giorno: java.time.LocalDate? = null) {
        val nomeMese: String get() = giorno?.let { "${it.dayOfMonth} " } .orEmpty() + Scritte.meseAnno(mese.monthValue, mese.year)
        /** «05 2023 - Cipro: 205 photos say June 2023 (the folder says May 2023)». */
        fun testo(): String = cartella.substringAfterLast('/') + ": " + (if (voci.size == 1) "1 photo says " else "${Scritte.numero(voci.size)} photos say ") + nomeMese +
            (if (meseCartella != null) " (the folder says $meseCartella)" else "") + (if (tutta) " — every photo in it" else "")
    }

    fun meseDi(ms: Long): java.time.YearMonth = java.time.YearMonth.from(java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneId.systemDefault()))

    fun giornoDi(ms: Long): java.time.LocalDate = java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
    fun unGiorno(periodo: Pair<Long, Long>?): Boolean = periodo != null && periodo.second - periodo.first <= 25 * 3_600_000L
    /** Il periodo della cartella a parole: «May 2023», o «26 January 2025» per una cartella-giorno. */
    fun nomePeriodo(periodo: Pair<Long, Long>?): String? = if (unGiorno(periodo)) giornoDi(periodo!!.first).let { "${it.dayOfMonth} " + nomeMese(periodo) } else nomeMese(periodo)

    /** #dt06 «The camera was wrong»: lo stesso giorno e la stessa ora, nel mese di [periodo] (il 31 in un mese corto = l'ultimo);
     *  una cartella-giorno: quel giorno, alla stessa ora. */
    fun spostaNelMese(ms: Long, periodo: Pair<Long, Long>): Long {
        val z = java.time.ZoneId.systemDefault()
        val t = java.time.Instant.ofEpochMilli(ms).atZone(z)
        if (unGiorno(periodo)) giornoDi(periodo.first).let { g -> return t.withYear(g.year).withDayOfYear(g.dayOfYear).toInstant().toEpochMilli() }
        val m = java.time.YearMonth.from(java.time.Instant.ofEpochMilli(periodo.first).atZone(z))
        return t.withDayOfMonth(1).withYear(m.year).withMonth(m.monthValue).withDayOfMonth(minOf(t.dayOfMonth, m.lengthOfMonth())).toInstant().toEpochMilli()
    }

    fun nomeMese(periodo: Pair<Long, Long>?): String? = periodo?.let { java.time.Instant.ofEpochMilli(it.first).atZone(java.time.ZoneId.systemDefault()).toLocalDate() }
        ?.let { Scritte.meseAnno(it.monthValue, it.year) }

    /** [voci]: i file della cartella [cartella] (le cartelle e i non media si saltano qui). */
    fun <T> dateDi(cartella: String, voci: List<T>, nome: (T) -> String, giudicata: (T) -> Boolean, eletta: (T) -> LeggeData.Eletta?,
                   /** la cartella di ogni file quando [voci] è l'albero intero (ognuno col periodo della SUA cartella). */
                   cartellaDi: ((T) -> String)? = null): DateCartella<T> {
        val base = cartella.trim('/')
        val periodi = HashMap<String, Pair<Long, Long>?>()
        val senza = ArrayList<Pair<T, LeggeData.Eletta?>>(); val fuori = ArrayList<Pair<T, LeggeData.Eletta>>()
        val dove = LinkedHashMap<String, Int>(); val gd = LinkedHashMap<String, Int>(); val cartelle = HashSet<String>(); val md = HashMap<String, Int>()
        var n = 0; var g = 0
        for (x in voci) {
            val nm = nome(x)
            val dir = cartellaDi?.invoke(x)?.trim('/')?.ifEmpty { base } ?: base
            if (!contata(nm, dir)) continue
            n++; cartelle += dir; md[dir] = (md[dir] ?: 0) + 1
            if (!giudicata(x)) { g++; gd[dir] = (gd[dir] ?: 0) + 1 }
            val el = try { eletta(x) } catch (_: Exception) { null }
            if (dataGiusta(el, periodi.getOrPut(dir) { LeggeData.cartella(dir) })) continue
            if (el != null && el.fonte in CERTE) fuori += x to el else senza += x to el
            dove[dir] = (dove[dir] ?: 0) + 1
        }
        val soloQui = dove.keys.all { it == base }
        // le parole «dove» solo se le foto stanno in più di una cartella (la cartella stessa e le sue sottocartelle)
        val albero = cartellaDi != null && cartelle.any { it != base }
        return DateCartella(n, g, senza, fuori, if (soloQui) nomeMese(LeggeData.cartella(base)) else null,
            if (soloQui) emptyList() else dove.entries.sortedByDescending { it.value }.map { it.key to it.value },
            if (albero) gd.entries.sortedByDescending { it.value }.map { it.key to it.value } else emptyList(), base,
            { x -> cartellaDi?.invoke(x)?.trim('/')?.ifEmpty { base } ?: base }, md)
    }

    /** le voci che le barre delle cartelle contano (foto e video, niente nascoste): una regola sola per la barra e
     *  per il file dei giorni ([Giornale]), così il totale che legge un altro programma è il numero che l'utente vede. */
    fun contata(e: CloudEntry): Boolean = !e.isDir && contata(e.name, e.path.trim('/').substringBeforeLast('/', ""))

    /** #cl12 LA regola di chi si conta, per nome e cartella: la usano la tessera ([di]) e il contatore in testa ([dateDi]),
     *  così «874/21,180 judged» e «20,306 to judge» sono la stessa sottrazione sulle stesse voci. */
    fun contata(nome: String, cartella: String): Boolean = !nome.startsWith(".") && Tipi.isMedia(nome) && cartella.split('/').none { it.startsWith('.') }

    /** L'avanzamento della cartella [cartella] (percorso), dalle sue voci dirette. */
    fun di(cartella: String, voci: List<CloudEntry>, giudicata: (CloudEntry) -> Boolean, eletta: (CloudEntry) -> LeggeData.Eletta?): Avanzamento {
        // #fd06 («if I get everything to be golden in 2021 then the 2021 big folder should be golden as
        // well»): [voci] può essere l'albero intero ([leggiAlbero]); ogni file si misura col periodo della SUA cartella
        val periodi = HashMap<String, Pair<Long, Long>?>()
        val base = cartella.trim('/')
        var n = 0; var g = 0; var d = 0
        var peso = 0L; val date = ArrayList<Long>()
        for (e in voci) {
            if (!e.isDir && e.size > 0) peso += e.size
            if (!contata(e)) continue
            val dir = e.path.trim('/').substringBeforeLast('/', "").ifEmpty { base }
            n++
            if (giudicata(e)) g++
            val el = try { eletta(e) } catch (_: Exception) { null }
            if (dataGiusta(el, periodi.getOrPut(dir) { LeggeData.cartella(dir) })) d++
            val ms = el?.ms ?: e.mtime
            if (ms != 0L) date += ms
        }
        // le date della cartella
        // senza il 10% più strano da ogni parte, così una foto fuori posto non sposta tutta la cartella
        date.sort()
        fun quantile(q: Double) = if (date.isEmpty()) 0L else date[((date.size - 1) * q).toInt()]
        // #zqj2 (banco 14/12, 2000's: le foto di «2001»…«2006» dicevano tutte 29/08/2021, l'orologio del caricamento, e
        // Newest metteva 2001 sopra 2016): una cartella che dice il suo periodo nel nome si ordina per quello
        Livelli.periodoNome(base)?.let { (da, a) -> return Avanzamento(n, g, d, peso, da, a - 1) }
        return Avanzamento(n, g, d, peso, quantile(0.1), quantile(0.9))
    }

    /**
     * tutto quello che c'è sotto [path] (sottocartelle comprese), per i colori delle cartelle grandi: una cartella
     * fatta solo di cartelle d'oro è d'oro. Un colpo solo dove il cloud lo sa fare ([CloudDrive.listAll]), se no cartella
     * per cartella fino a [tetto] cartelle; oltre, o a metà, null (meglio nessun colore che un oro falso).
     */
    fun leggiAlbero(drive: CloudDrive, ref: String, path: String, tetto: Int = 400, maxBytes: Int = TETTO_ALBERO): List<CloudEntry>? {
        val p = path.trim('/')
        // il telefono di prova moriva (OutOfMemoryError) sulle righe della radice: `ls -lR` di Camera ~25 MB, due insieme.
        // Oltre [maxBytes] nessun colore (una cartella così grande non si chiude in un giorno), e mai la radice intera
        if (p.isEmpty()) return null
        try { drive.listAll(p, maxBytes) } catch (_: TroppoGrande) { return null } catch (_: Exception) { null }
            ?.let { return if (it.complete) it.entries else null }
        val out = ArrayList<CloudEntry>(); val coda = ArrayDeque<Pair<String, String>>(); coda.addLast(ref to p)
        var lette = 0
        while (coda.isNotEmpty()) {
            if (++lette > tetto) return null
            val (r, q) = coda.removeFirst()
            for (e in drive.list(r, q)) {
                if (e.name.startsWith(".")) continue
                out += e
                if (e.isDir) coda.addLast(e.ref to e.path.trim('/'))
            }
        }
        return out
    }

    /**
     * Le barre delle cartelle: la lettura di ogni cartella tenuta [ttl] ms (una riga che passa sullo schermo non rilegge
     * il cloud ogni volta), il conto rifatto solo quando cambia la versione (visti, stelle, date) o la lettura.
     */
    class Memo(private val ttl: Long = 120_000L) {
        companion object { const val GRANDE_MS = 6 * 3_600_000L }
        /** Una lettura: quando, le voci, e se è l'albero intero (allora vale anche per ogni cartella sotto). */
        private class Lettura(val t: Long, val voci: List<CloudEntry>, val albero: Boolean)
        private val liste = ConcurrentHashMap<String, Lettura>()
        private val conti = ConcurrentHashMap<String, Triple<Long, Long, Avanzamento>>()
        private fun k(p: String) = p.trim('/')
        private fun fresca(l: Lettura?) = l != null && System.currentTimeMillis() - l.t < ttl
        /** La cartella appena letta da chi la mostra: niente seconda lettura. */
        fun letta(path: String, voci: List<CloudEntry>) {
            // una cartella con sottocartelle si conta sull'albero intero ([leggiAlbero]): l'elenco diretto della
            // vista qui non basta. Senza sottocartelle l'elenco È l'albero intero.
            if (voci.any { it.isDir }) return
            liste[k(path)] = Lettura(System.currentTimeMillis(), voci, true)
        }

        /**
         * una cartella sta già
         * dentro l'albero letto per la cartella sopra (la riga che l'utente ha appena toccato). Da lì le sue voci, senza
         * rileggere il cloud: aprendo una cartella i colori delle sottocartelle ci sono subito.
         */
        private fun daSopra(p: String): Lettura? {
            var su = p
            while (su.isNotEmpty()) {
                su = su.substringBeforeLast('/', "")
                val l = liste[su]?.takeIf { it.albero && fresca(it) } ?: continue
                val pre = "$p/"
                return Lettura(l.t, l.voci.filter { it.path.trim('/').startsWith(pre) }, true).also { liste[p] = it }
            }
            return null
        }
        private fun lettura(path: String): Lettura? { val p = k(path); return liste[p]?.takeIf { fresca(it) } ?: daSopra(p) }

        /** Le voci dell'albero sotto [path]: dalla memoria (sua o della cartella sopra), se no [albero] (null = troppo
         *  grande) e allora [diretta] (solo la cartella, che non vale per quelle sotto). Fuori dal filo dello schermo. */
        fun albero(path: String, albero: () -> List<CloudEntry>?, diretta: () -> List<CloudEntry>): List<CloudEntry> {
            lettura(path)?.let { return it.voci }
            // sul telefono di prova la prova dell'albero di una cartella enorme (Backups, Projects) teneva occupate le due corsie
            // ~22 s a ogni giro, e le cartelle appena aperte aspettavano dietro. Troppo grande una volta: per [GRANDE_MS] solo l'elenco diretto.
            val p = k(path)
            val a = if (grandi[p]?.let { System.currentTimeMillis() - it < GRANDE_MS } == true) null
                else albero().also { if (it == null) { grandi[p] = System.currentTimeMillis(); salvaPresto() } else grandi.remove(p) }
            val l = Lettura(System.currentTimeMillis(), a ?: diretta(), a != null)
            liste[p] = l
            return l.voci
        }
        fun pronta(path: String): Boolean = lettura(path) != null
        /**
         * Il conto già fatto per questa [versione] e questa lettura, o null. solo se la lettura è ancora fresca
         * ([ttl]): prima una lettura scaduta valeva per sempre finché la versione non cambiava, e la tessera di una cartella
         * restava al conto di ore prima (874/21,180) mentre la testata, che rilegge, diceva già 20,305 to judge.
         * Scaduta: si mostra [ultimo] e il conto si rifà su una lettura nuova.
         */
        fun conto(path: String, versione: Long): Avanzamento? {
            val l = liste[k(path)]?.takeIf { fresca(it) } ?: return null
            return conti[k(path)]?.takeIf { it.first == versione && it.second == l.t }?.third
        }
        fun conta(path: String, versione: Long, calcola: (List<CloudEntry>) -> Avanzamento): Avanzamento? {
            val l = lettura(path) ?: liste[k(path)] ?: return null
            conti[k(path)]?.takeIf { it.first == versione && it.second == l.t }?.let { return it.third }
            return calcola(l.voci).also { conti[k(path)] = Triple(versione, l.t, it); if (salvati[k(path)]?.uguale(it) != true) { salvati[k(path)] = it; salvaPresto() } }
        }
        /** l'ultimo conto fatto, anche se vecchio o di un'apertura di prima dell'app ([usa]), da mostrare
         *  subito mentre quello nuovo si rifà dietro. */
        fun ultimo(path: String): Avanzamento? = conti[k(path)]?.third ?: salvati[k(path)]
        /** Qualcosa è cambiato in [path]: si rilegge lei, chi le sta sopra (il suo albero la contiene) e chi le sta sotto.
         *  L'ultimo conto resta da mostrare finché arriva il nuovo (niente cartella che si spegne). */
        fun dimentica(path: String) {
            val p = k(path)
            liste.keys.removeAll { it == p || p.startsWith("$it/") || it.startsWith("$p/") || (it.isEmpty() && p.isNotEmpty()) }
        }

        // gli ultimi conti restano anche chiudendo l'app: alla prossima apertura i colori ci sono subito.
        private val salvati = ConcurrentHashMap<String, Avanzamento>()
        /** Le cartelle il cui albero era troppo grande, e quando (righe «!» del file). */
        private val grandi = ConcurrentHashMap<String, Long>()
        @Volatile private var file: java.io.File? = null
        private val inViaggio = java.util.concurrent.atomic.AtomicBoolean(false)
        /** Dove tenere i conti, uno per cloud ([cloud] = il suo nome): cambiare cloud non mostra i colori dell'altro. */
        @Synchronized fun usa(cartella: java.io.File, cloud: String) {
            val f = java.io.File(cartella, "stati-" + Integer.toHexString(cloud.hashCode()) + ".tsv")
            if (f == file) return
            liste.clear(); conti.clear(); salvati.clear(); grandi.clear(); file = f
            try {
                if (f.isFile) f.forEachLine { r ->
                    val c = r.split('\t')
                    if (c.size == 3 && c[0] == "!") grandi[c[1]] = c[2].toLong()
                    // 7 colonne (peso, prima, ultima); le 4 di prima restano buone, senza quei tre
                    else if (c.size == 4 || c.size == 7) salvati[c[0]] = Avanzamento(c[1].toInt(), c[2].toInt(), c[3].toInt(),
                        c.getOrNull(4)?.toLongOrNull() ?: 0, c.getOrNull(5)?.toLongOrNull() ?: 0, c.getOrNull(6)?.toLongOrNull() ?: 0)
                }
            } catch (_: Exception) {}
        }
        private fun salvaPresto() {
            if (file == null || !inViaggio.compareAndSet(false, true)) return
            Thread { try { Thread.sleep(3000) } catch (_: Exception) {}; inViaggio.set(false); salva() }.apply { isDaemon = true; name = "stati-giu" }.start()
        }
        /** Scritto atomico ([scriviAtomico]). */
        @Synchronized fun salva() {
            val f = file ?: return
            try {
                f.parentFile?.mkdirs()
                scriviAtomico(f, salvati.entries.filter { '\t' !in it.key && '\n' !in it.key }
                    .joinToString("") { (p, a) -> "$p\t${a.media}\t${a.giudicate}\t${a.dateGiuste}\t${a.peso}\t${a.prima}\t${a.ultima}\n" } +
                    grandi.entries.filter { '\t' !in it.key && '\n' !in it.key }.joinToString("") { (p, t) -> "!\t$p\t$t\n" })
            } catch (_: Exception) {}
        }
    }
}
