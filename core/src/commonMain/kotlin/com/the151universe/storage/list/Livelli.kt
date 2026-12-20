package com.the151universe.storage

/**
 * l'ordine si sceglie per LIVELLO, non per posto. Una cartella di cartelle (Camera, gli anni) sta
 * sempre A–Z; una cartella di foto parte dalla più vecchia; una scelta fatta su un livello non passa all'altro (prima A–Z
 * scelto per gli anni finiva sulle foto e i doppioni non stavano più vicini). Le sottocartelle, ovunque, per nome.
 */
object Livelli {
    /** [chiave] = cosa si aggiunge al nome del posto per ricordarne l'ordine ("" = il ricordo di prima, gli altri file). */
    enum class Livello(val chiave: String) { CARTELLE("/folders"), FOTO("/photos"), ALTRO("") }

    /** Gli ordini, coi numeri che il telefono ricorda (`Order`) e nell'ordine dell'enum del PC (`Ordine`). */
    const val NEWEST = 0; const val OLDEST = 1; const val NAME = 2; const val SIZE = 3; const val TYPE = 4

    /**
     * #cc13 (b5) gli ordini che un livello offre, UNA regola per PC e telefono: una cartella di sole cartelle solo A–Z
     * (gli anni in fila), una di foto come Media senza A–Z né tipo («alphabetically makes no sense for
     * pictures»), il resto tutti.
     */
    fun scelte(l: Livello): List<Int> = when (l) {
        Livello.CARTELLE -> listOf(NAME)
        Livello.FOTO -> listOf(NEWEST, OLDEST, SIZE)
        Livello.ALTRO -> listOf(NEWEST, OLDEST, NAME, SIZE, TYPE)
    }

    /**
     * * sul telefono una cartella di sole cartelle si ordina anche lei — A–Z resta la base (gli anni in fila), poi
     * Newest/Oldest (la foto più nuova / più vecchia dentro) e Largest (il peso dell'albero). Il PC tiene [scelte] (sweep).
     */
    val SCELTE_CARTELLE_TELEFONO = listOf(NAME, NEWEST, OLDEST, SIZE)

    /**
     * #zqj2 il comparatore delle CARTELLE per [ordine]: Newest per [ultima] (la foto più nuova dentro), Oldest per [prima],
     * Largest per [peso]; A–Z e Type per nome. Una cartella di cui non si sa ancora (0) va in fondo, per nome; prima del 1970 vale.
     */
    fun <T> perCartelle(ordine: Int, nome: (T) -> String, prima: (T) -> Long, ultima: (T) -> Long, peso: (T) -> Long): Comparator<T> {
        val perNome = perNome(nome) // #tq8m A–Z naturale
        // 0 = non si sa; le date prima del 1970 sono negative e valgono (telefono di prova 15/12: «1900's» in fondo a Oldest)
        fun sconosciute(v: (T) -> Long) = compareBy<T> { if (v(it) != 0L) 0 else 1 }
        return when (ordine) {
            NEWEST -> sconosciute(ultima).thenByDescending(ultima).then(perNome)
            OLDEST -> sconosciute(prima).thenBy(prima).then(perNome)
            SIZE -> sconosciute(peso).thenByDescending(peso).then(perNome)
            else -> perNome
        }
    }

    private val ANNO = Regex("""^((?:19|20)\d{2})(?:\b.*)?$""")
    private val DECENNIO = Regex("""^((?:19|20)\d)0'?s$""")
    /**
     * #zqj2 il periodo che il nome di una cartella dice, SOLO per ordinarla fra le sorelle: quello della legge
     * ([LeggeData.cartella]: «07 2025 - …», «2021-07») e in più l'anno («2001», «2019 - Mare») e il decennio («1900's»,
     * «2000's»), che la legge delle date non usa (troppo larghi per dire vera una data). [inizio, fine).
     */
    fun periodoNome(path: String): Pair<Long, Long>? {
        LeggeData.cartella(path)?.let { return it }
        val n = path.trimEnd('/').substringAfterLast('/').trim()
        val z = java.time.ZoneId.systemDefault()
        fun anni(da: Int, quanti: Int) = java.time.LocalDate.of(da, 1, 1).let { it.atStartOfDay(z).toInstant().toEpochMilli() to it.plusYears(quanti.toLong()).atStartOfDay(z).toInstant().toEpochMilli() }
        return DECENNIO.find(n)?.let { anni(it.groupValues[1].toInt() * 10, 10) } ?: ANNO.find(n)?.let { anni(it.groupValues[1].toInt(), 1) }
    }

    /** Il primo ordine di un livello mai scelto: foto dalla più vecchia (mai A–Z: #sj8z), il resto A–Z. */
    fun base(l: Livello): Int = if (l == Livello.FOTO) OLDEST else NAME

    /**
     * l'A–Z NATURALE,
     * UNA regola per PC e telefono. Senza distinguere maiuscole; un gruppo di cifre vale come numero (2 prima di 10,
     * «007» = «7» poi il più corto); «1. X» prima di «1.1. X» (lo spazio viene prima della cifra). A pari merito il
     * confronto semplice, così l'ordine è sempre lo stesso.
     */
    fun naturale(a: String, b: String): Int {
        var i = 0; var j = 0
        while (i < a.length && j < b.length) {
            val ca = a[i]; val cb = b[j]
            if (ca.isDigit() && cb.isDigit()) {
                var ie = i; while (ie < a.length && a[ie].isDigit()) ie++
                var je = j; while (je < b.length && b[je].isDigit()) je++
                var ia = i; while (ia < ie - 1 && a[ia] == '0') ia++
                var jb = j; while (jb < je - 1 && b[jb] == '0') jb++
                val la = ie - ia; val lb = je - jb
                if (la != lb) return la - lb
                for (k in 0 until la) { val d = a[ia + k] - b[jb + k]; if (d != 0) return d }
                val zeri = (ie - i) - (je - j)
                if (zeri != 0) return zeri
                i = ie; j = je
            } else {
                val d = ca.lowercaseChar() - cb.lowercaseChar()
                if (d != 0) return d
                i++; j++
            }
        }
        val resto = (a.length - i) - (b.length - j)
        return if (resto != 0) resto else String.CASE_INSENSITIVE_ORDER.compare(a, b).takeIf { it != 0 } ?: a.compareTo(b)
    }

    /** #tq8m il comparatore A–Z naturale per [nome]. */
    fun <T> perNome(nome: (T) -> String): Comparator<T> = Comparator { x, y -> naturale(nome(x), nome(y)) }

    /**
     * nel Cloud A–Z c'è in OGNI cartella, anche in quelle di foto (le copertine numerate «N. Nome» si
     * leggono in ordine); Media resta senza ([scelte]).
     */
    fun scelteCloud(l: Livello): List<Int> = if (l == Livello.FOTO) listOf(NEWEST, OLDEST, NAME, SIZE) else scelte(l)

    // al più 3 cifre e niente cifra dopo il segno: le date («2021-07-01…», «20210701_…», «01-07-2021») non sono numeri d'ordine
    private val NUMERATO = Regex("""^\d{1,3}(?:\.\d{1,3})*[.)_\- ](?!\d)""")
    /** #tq8m nomi numerati a mano («1. Suono Etereo», «03 - Intro», «2) x»): l'ordine sta nei nomi. Almeno 2 e 3 su 4. */
    fun numerati(nomi: List<String>): Boolean = nomi.size >= 2 && nomi.count { NUMERATO.containsMatchIn(it) } * 4 >= nomi.size * 3

    /** #tq8m il primo ordine di una cartella del Cloud mai scelta: A–Z se i suoi nomi (cartelle e file) sono numerati, se no [base]. */
    fun baseCloud(l: Livello, nomi: List<String>): Int = if (numerati(nomi)) NAME else base(l)

    /**
     * #cc13 (b5) il comparatore UNICO dei file per [ordine] (prima quattro copie: Cloud e cartelle del telefono, Docs, PC).
     * Newest/Oldest per [data] (la legge, già calcolata da chi chiama), Largest per [peso], Type per [tipo]; a pari merito
     * [perNome]. [aZ] = l'ordine A–Z, se chi chiama lo vuole diverso dal pari merito (Docs: a pari nome il più nuovo prima).
     */
    fun <T> confronto(ordine: Int, perNome: Comparator<T>, data: (T) -> Long, peso: (T) -> Long, tipo: (T) -> String,
                      aZ: Comparator<T> = perNome): Comparator<T> = when (ordine) {
        NEWEST -> compareByDescending(data).then(perNome)
        OLDEST -> compareBy(data).then(perNome)
        SIZE -> compareByDescending(peso).then(perNome)
        TYPE -> compareBy(tipo).then(perNome)
        else -> aZ
    }

    /** Solo cartelle → CARTELLE; foto e video almeno quanti gli altri file → FOTO; il resto (documenti, vuota) → ALTRO. */
    fun di(cartelle: Int, media: Int, altri: Int): Livello = when {
        media + altri == 0 -> if (cartelle > 0) Livello.CARTELLE else Livello.ALTRO
        media >= altri -> Livello.FOTO
        else -> Livello.ALTRO
    }

    fun <T> di(voci: List<T>, cartella: (T) -> Boolean, media: (T) -> Boolean): Livello {
        var c = 0; var m = 0; var a = 0
        for (v in voci) when { cartella(v) -> c++; media(v) -> m++; else -> a++ }
        return di(c, m, a)
    }

    /** come sopra, senza i file che la vista non mostra ([Nascosti.fuoriVista], le .AAE): 1 foto + 2 AAE è foto. */
    fun <T> di(voci: List<T>, cartella: (T) -> Boolean, media: (T) -> Boolean, nome: (T) -> String): Livello =
        di(voci.filter { cartella(it) || !Nascosti.fuoriVista(nome(it)) }, cartella, media)

    /**
     * il momento con cui ORDINARE una data. La data letta
     * dentro un file del cloud è solo il giorno (mezzogiorno finto), un nome senza ora è mezzanotte; quelle prese
     * dall'orologio hanno l'ora vera. Nello stesso giorno le prime si ammucchiavano a mezzogiorno e le altre restavano alla
     * loro ora: la stessa raffica spezzata. Un giorno SENZA ora (12:00:00.000 o 00:00:00.000 esatti) prende l'ora
     * dell'orologio del file se l'orologio cade in quel giorno; se no resta. Il giorno non cambia mai: la data mostrata è
     * la stessa ([LeggeData]).
     */
    fun momento(data: Long, orologio: Long): Long {
        if (data % 1000L != 0L || orologio <= 0) return data
        val z = java.time.ZoneId.systemDefault()
        val d = java.time.Instant.ofEpochMilli(data).atZone(z)
        val senzaOra = d.second == 0 && d.minute == 0 && (d.hour == 12 || d.hour == 0)
        if (!senzaOra) return data
        val o = java.time.Instant.ofEpochMilli(orologio).atZone(z)
        return if (o.toLocalDate() == d.toLocalDate()) orologio else data
    }

    /**
     * Le sottocartelle sempre per nome, poi i file nell'ordine scelto [file]. le [Nascosti.fuoriVista] (.AAE) non
     * si mostrano; il video di una Live Photo sta subito dopo la sua foto ([FotoVive.accanto]). [chiave] = ciò che dice la
     * cartella (il percorso) quando la lista mescola cartelle; una cartella sola basta il nome.
     */
    fun <T> ordina(voci: List<T>, cartella: (T) -> Boolean, nome: (T) -> String, file: Comparator<T>, chiave: (T) -> String = nome,
                   cartelle: Comparator<T> = perNome(nome)): List<T> {
        val (dir, resto) = voci.partition(cartella)
        // [cartelle] = l'ordine delle sottocartelle ([perCartelle]); chi non lo dà (il PC) le tiene per nome
        return dir.sortedWith(cartelle) +
            FotoVive.accanto(resto.filter { !Nascosti.fuoriVista(nome(it)) }.sortedWith(file), chiave)
    }

    /**
     * #cl12 (Phone › Download in «3 per row»: una foto da sola, poi un JSON a tutta riga, poi tre foto) la griglia mista:
     * fra due voci [fisse] (cartelle, titoli dei gruppi, righe speciali) prima tutte le [cella] (foto e video, in griglia
     * piena), poi gli altri file a riga intera; dentro ognuno l'ordine scelto non cambia. Come il PC (miniature, poi i file).
     */
    /**
     * #cl12 (telefono di prova 0.11.0, Phone alla radice: «View: 3 per row» c'era e non cambiava niente) la griglia si accende solo in
     * una cartella VERA: non alla radice di una memoria (Internal, SD: cartelle e righe speciali, i file sciolti in fondo)
     * né in una ricerca. Prima il telefono diceva «radice» con `dir == null`, la pagina dei Posti che non c'è più: la radice
     * ora è `dir == home`, mai null, e il controllo non scattava. UNA regola per la griglia e per il suo bottone.
     */
    fun grigliaQui(radice: Boolean, ricerca: Boolean): Boolean = !radice && !ricerca

    /** Il bottone della vista (come il Cloud, #ph09): dove la griglia c'è E ha foto o video da mostrare in celle. */
    fun <T> vistaUtile(voci: List<T>, radice: Boolean, ricerca: Boolean, cestino: Boolean, cella: (T) -> Boolean): Boolean =
        grigliaQui(radice, ricerca) && !cestino && voci.any(cella)

    fun <T> inGriglia(voci: List<T>, fissa: (T) -> Boolean, cella: (T) -> Boolean): List<T> {
        val out = ArrayList<T>(voci.size)
        val tratto = ArrayList<T>()
        fun chiudi() { tratto.filterTo(out, cella); tratto.filterNotTo(out, cella); tratto.clear() }
        for (x in voci) if (fissa(x)) { chiudi(); out += x } else tratto += x
        chiudi()
        return out
    }
}

/**
 * una foto (HEIC,
 * HEIF, JPG, JPEG) e un video (MOV, MP4) con lo stesso nome nella stessa cartella sono una Live Photo. Restano due file
 * (niente fusione): il video sta subito dopo la sua foto in ogni ordine e nel visore, come una look-alike, detto «LIVE».
 */
object FotoVive {
    private val FOTO = setOf("heic", "heif", "jpg", "jpeg")
    private val VIDEO = setOf("mov", "mp4")
    private fun ext(k: String) = k.substringAfterLast('/').substringAfterLast('.', "").lowercase(java.util.Locale.ROOT)
    /** Percorso (o nome) senza estensione, minuscolo: la stessa Live Photo. null = né foto né video della coppia. */
    fun base(k: String): String? = ext(k).takeIf { it in FOTO || it in VIDEO }?.let { k.trim('/').substringBeforeLast('.').lowercase(java.util.Locale.ROOT) }
    fun eFoto(k: String) = ext(k) in FOTO
    fun eVideo(k: String) = ext(k) in VIDEO

    /** Le coppie fra [chiavi]: base → le chiavi (almeno una foto E un video). */
    fun coppie(chiavi: Collection<String>): Map<String, List<String>> {
        val per = HashMap<String, MutableList<String>>()
        for (k in chiavi) base(k)?.let { per.getOrPut(it) { ArrayList(2) }.add(k) }
        return per.filterValues { l -> l.any(::eFoto) && l.any(::eVideo) }
    }

    /** [chiave] è il video di una Live Photo fra [tutte] (le chiavi della stessa vista). */
    fun video(chiave: String, tutte: Set<String>): Boolean {
        if (!eVideo(chiave)) return false
        val b = base(chiave) ?: return false
        return tutte.any { it != chiave && eFoto(it) && base(it) == b }
    }

    /** [ordinate] col gruppo di ogni Live Photo intero dove sta la sua prima FOTO (il video prende il posto della foto,
     *  qualunque sia la sua data): prima le foto, poi i video. */
    fun <T> accanto(ordinate: List<T>, chiave: (T) -> String): List<T> {
        if (ordinate.size < 2) return ordinate
        val gruppi = HashMap<String, MutableList<T>>()
        for (x in ordinate) base(chiave(x))?.let { gruppi.getOrPut(it) { ArrayList(2) }.add(x) }
        gruppi.values.removeAll { l -> !(l.any { eFoto(chiave(it)) } && l.any { eVideo(chiave(it)) }) }
        if (gruppi.isEmpty()) return ordinate
        val out = ArrayList<T>(ordinate.size)
        val messi = HashSet<String>()
        for (x in ordinate) {
            val b = base(chiave(x))
            val g = b?.let { gruppi[it] }
            if (g == null) { out.add(x); continue }
            if (!eFoto(chiave(x)) || !messi.add(b)) continue
            out.addAll(g.filter { eFoto(chiave(it)) }); out.addAll(g.filter { !eFoto(chiave(it)) })
        }
        return out
    }

    /** Nel visore: la voce [i] di [chiavi] è la k-esima di n della sua Live Photo (nell'ordine della fila); null = sola. */
    fun posto(chiavi: List<String>, i: Int): Pair<Int, Int>? {
        val b = chiavi.getOrNull(i)?.let(::base) ?: return null
        val pos = chiavi.indices.filter { base(chiavi[it]) == b }
        if (pos.size < 2 || pos.none { eFoto(chiavi[it]) } || pos.none { eVideo(chiavi[it]) }) return null
        return (pos.indexOf(i) + 1) to pos.size
    }
}
