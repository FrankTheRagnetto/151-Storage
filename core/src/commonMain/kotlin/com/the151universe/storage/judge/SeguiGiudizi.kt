package com.the151universe.storage

/**
 * * un file rinominato o spostato FUORI dall'app (dal PC con un altro programma, da una sessione, dalla Machine) non passa
 * da [CloudState.moved]: stella, tenuto (A), data sistemata e segno della cartella restavano sul percorso vecchio e
 * sparivano da Favourites e dal giudizio. Qui, a ogni lista COMPLETA del cloud (telefono: giro delle anteprime; PC:
 * [prepara]; sessioni: `--segui`), ogni giudizio acceso su un file che non c'è più trova il suo posto nuovo:
 *  1. lo stesso nome E la stessa dimensione (lista di prima di questo apparecchio, date dentro condivise) — un solo candidato;
 *  2. se no, un nome che finisce con «_<nome>» (la data messa davanti dalla passata delle date), stessa dimensione — uno solo.
 * Dimensione ignota = non si segue: ciò che è stato rinominato dopo l'ultima lista completa la ha sempre; senza, il nome
 * da solo sceglie un'altra foto (i numeri delle fotocamere ricominciano: IMG_4329 del 2024 ≠ 2021).
 * Nessuno o più d'uno: resta dov'è (mai indovinare). Un file che sta nel cestino non si segue: ripristinato, torna al
 * suo posto con tutti i suoi giudizi. Una cartella che non c'è più e i cui file seguiti sono andati TUTTI in un'altra
 * porta là anche la sua stella e ciò che l'app tiene per cartella ([Ospite.spostato]: fuori da Duplicates). «Sorted»
 * (cartella verde) nasce dai tenuti dei suoi file: segue con loro.
 */
object SeguiGiudizi {
    class Esito(
        /** percorso vecchio → nuovo (file, poi cartelle) */
        val seguiti: List<Pair<String, String>>,
        /** giudizi su file che non ci sono, senza un posto nuovo sicuro */
        val persi: List<String>,
        /** giudizi su file che stanno nel cestino (si ritrovano ripristinandoli) */
        val nelCestino: List<String>,
    )

    private fun nome(p: String) = p.substringAfterLast('/')
    private fun padre(p: String) = p.substringBeforeLast('/', "")
    private fun cestino(p: String) = p.startsWith(".trash/") || p.contains("/.151-storage-trash/") || p.startsWith(".151-storage-trash/")
    private fun nascosto(p: String) = p.split('/').any { it.startsWith(".") }

    /**
     * [giudicati]: i percorsi (senza «cloud:», senza «/» in cima) che hanno un giudizio acceso; [file] e [cartelle]: ciò
     * che c'è adesso nel cloud (lista completa); [prima]: la dimensione al posto vecchio, quando la lista di prima la sa.
     * Solo ciò che sta sotto una cartella in cima davvero elencata conta (i backup, fuori dalla lista, non sono «spariti»).
     * [cestinati]: i percorsi d'origine di ciò che sta nel cestino del cloud (la lista non lo elenca).
     */
    fun trova(giudicati: Collection<String>, file: Map<String, Long>, cartelle: Set<String>, prima: Map<String, Long> = emptyMap(),
              cestinati: Set<String> = emptySet()): Esito {
        val perNome = HashMap<String, MutableList<String>>()
        val nomiNelCestino = HashSet<String>()
        for (p in file.keys) {
            if (cestino(p)) { nomiNelCestino += nome(p); continue }
            if (nascosto(p)) continue
            perNome.getOrPut(nome(p)) { ArrayList(1) } += p
        }
        val cime = HashSet<String>(); for (p in file.keys) cime += p.substringBefore('/'); cime += cartelle.map { it.substringBefore('/') }
        val seguiti = ArrayList<Pair<String, String>>(); val persi = ArrayList<String>(); val nelCestino = ArrayList<String>()
        val orfaneCartelle = ArrayList<String>()
        for (g in giudicati.map { it.trim('/') }.distinct().sorted()) {
            if (g.isEmpty() || g in file || g in cartelle || nascosto(g) || '/' !in g || g.substringBefore('/') !in cime) continue
            val n = nome(g)
            if (g in cestinati || cestinati.any { g.startsWith("$it/") } || n in nomiNelCestino) { nelCestino += g; continue }
            if ('.' !in n) { orfaneCartelle += g; continue } // una cartella (senza estensione): si decide dai suoi file
            // dimensione ignota = non si segue: un file cancellato fuori dal cestino passava il giudizio a un'ALTRA foto con
            // lo stesso nome (SortModeVeloceUiTest, 14/12); e IMG_4329.MOV del 2024 non è 20211006_…_IMG_4329.MOV (cloud 14/12)
            val size = prima[g]
            if (size == null) { persi += g; continue }
            fun buoni(l: List<String>) = l.filter { file[it] == size }
            var c = buoni(perNome[n].orEmpty())
            if (c.isEmpty()) c = buoni(perNome.entries.filter { it.key.endsWith("_$n") }.flatMap { it.value })
            if (c.size == 1) seguiti += g to c[0] else persi += g
        }
        // le cartelle sparite: dove sono andati i loro file seguiti (tutti nello stesso posto, alla stessa profondità)
        val dove = HashMap<String, MutableSet<String>>()
        for ((a, b) in seguiti) {
            var da = padre(a); var verso = padre(b)
            while (da.isNotEmpty() && verso.isNotEmpty() && da !in cartelle) {
                dove.getOrPut(da) { HashSet() } += verso
                if (nome(da) != nome(verso)) break // sopra al punto rinominato tutto combacia: niente da seguire più su
                da = padre(da); verso = padre(verso)
            }
        }
        for (g in orfaneCartelle) {
            val v = dove[g]
            if (v != null && v.size == 1 && v.first() in cartelle) seguiti += g to v.first() else persi += g
        }
        return Esito(seguiti, persi, nelCestino)
    }

    /** I percorsi con un giudizio acceso in questo apparecchio: stelle, tenuti, date sistemate. */
    fun giudicati(): Set<String> {
        val out = HashSet<String>()
        fun da(chiavi: Collection<String>) { for (k in chiavi) if (k.startsWith(Chiavi.CLOUD)) out += k.removePrefix(Chiavi.CLOUD).trim('/') }
        Stelle.attive?.let { da(it.tutte()) }
        Visti.attivo?.let { da(it.tutte()) }
        RegistroDate.attivo?.let { da(it.tutte().keys) }
        return out
    }

    /** Porta i giudizi al posto nuovo (come [CloudState.moved] per i soli giudizi: niente giornale dei gesti, niente
     *  «spostato» nelle liste, che la lista nuova sa già). Salgono al cloud col prossimo allinea. */
    fun applica(ctx: Context, seguiti: List<Pair<String, String>>, now: Long = System.currentTimeMillis()) {
        for ((da, a) in seguiti) {
            val f = Chiavi.CLOUD + da; val t = Chiavi.CLOUD + a
            Stelle.attive?.sposta(f, t, now)
            Visti.attivo?.sposta(f, t, now)
            RegistroDate.attivo?.sposta(f, t, now)
            Ospite.spostato(ctx, da, a) // ciò che l'app tiene per percorso (una cartella fuori da Duplicates)
        }
        if (seguiti.isNotEmpty()) Diario.i("151Storage", "giudizi seguiti al posto nuovo: ${seguiti.size} (${seguiti.take(3).joinToString { "${it.first} → ${it.second}" }})")
    }

    /** Le dimensioni che il cloud sa già per percorso (`.151-storage-inside.tsv`, le date dentro condivise da ogni
     *  apparecchio, anche per percorsi vecchi): solo lettura. */
    fun dimensioniLassu(drive: CloudDrive): Map<String, Long> {
        val b = drive.readSmall(".151-storage-inside.tsv") ?: return emptyMap()
        val out = HashMap<String, Long>(64_000)
        for (l in String(b, Charsets.UTF_8).lineSequence()) { val p = l.split('\t'); if (p.size == 3) p[1].toLongOrNull()?.let { out[p[0]] = it } }
        return out
    }

    /** I percorsi d'origine (dalla radice del cloud) di ciò che sta nel cestino, da qualunque apparecchio. */
    fun cestinati(drive: CloudDrive): Set<String> = Trashes.forDrive(drive).dopo(0L).keys.mapTo(HashSet()) { it.trim('/') }

    /** Il giro intero su una lista completa: [prima] = la lista di prima di questo apparecchio (dimensioni). */
    fun segui(ctx: Context, drive: CloudDrive, scan: CloudList.Scan, prima: Map<String, Long> = emptyMap()): Esito? {
        if (!scan.complete) return null
        // il cestino del cloud: un file tolto (da qui o da un altro apparecchio) non si segue verso una sua copia.
        // Cestino non letto = niente si segue (mai indovinare)
        val cestinati = try { cestinati(drive) } catch (x: Exception) { Diario.w("151Storage", "giudizi: cestino non letto, niente seguito: ${x.message}"); return null }
        val file = HashMap<String, Long>(scan.entries.size * 2); val cartelle = HashSet<String>()
        for (e in scan.entries) { val p = e.path.trim('/'); if (e.isDir) cartelle += p else file[p] = e.size }
        val es = trova(giudicati(), file, cartelle, prima, cestinati)
        applica(ctx, es.seguiti)
        // subito su: gli altri apparecchi li vedono al posto nuovo al loro prossimo allinea (voce per voce vince il più recente)
        if (es.seguiti.isNotEmpty()) for (a in listOf<(CloudDrive) -> Unit>({ Stelle.attive?.allinea(it) }, { Visti.attivo?.allinea(it) }, { RegistroDate.attivo?.allinea(it) }))
            try { a(drive) } catch (x: Exception) { Diario.w("151Storage", "giudizi seguiti, cloud non scritto: ${x.message}") }
        return es
    }
}
