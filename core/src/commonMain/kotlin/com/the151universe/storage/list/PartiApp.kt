package com.the151universe.storage

/**
 * i file che un lettore usa come PARTE di
 * qualcos'altro — la copertina di un audiolibro, di un film, di una serie o di un capitolo; la pagina di un fumetto — non
 * sono doppioni da togliere, anche se una copia uguale sta in un'altra cartella: tolta una, quel libro resta senza
 * copertina o quel capitolo senza una pagina. Si riconoscono dal posto, mai da cartelle con un nome dato per scontato
 * (l'app è di chiunque): un'immagine dal nome di copertina; un'immagine sola o quasi accanto a un audio, un libro o un
 * film (un lettore prende la prima immagine della cartella, qualunque nome abbia); una pagina numerata in una fila di pagine.
 */
object PartiApp {
    const val COPERTINA = "cover"
    const val PAGINA = "page"

    private val nomeCopertina = Regex("^(cover|folder|poster|thumb|thumbnail|front|albumart|fanart)\\.(jpe?g|png|webp|gif)$", RegexOption.IGNORE_CASE)
    private val pagina = Regex("^\\d{1,5}\\.(jpe?g|png|webp|gif)$", RegexOption.IGNORE_CASE)
    // il PDF no: sta in ogni cartella di documenti (un modello con il suo logo non è un libro con la copertina)
    private val audioOLibro = Regex("^(mp3|m4a|m4b|opus|ogg|flac|wav|aac|wma|epub|mobi|azw|azw3|cbz|cbr|djvu)$", RegexOption.IGNORE_CASE)
    /** Un video così grande è un film o una puntata: l'immagine accanto è la sua locandina (un video del telefono no). */
    const val FILM = 300L * 1024 * 1024
    /** Più immagini di così accanto a un audio o un film = una cartella di foto, non una copertina. */
    const val TETTO_IMMAGINI = 4
    /** Da quante pagine numerate in fila una cartella è un capitolo. */
    const val FILA_PAGINE = 5

    fun nomeCopertina(nome: String) = nomeCopertina.matches(nome)
    /** per le liste di prima di una pagina numerata non si propone da togliere. */
    fun nomePagina(nome: String) = pagina.matches(nome)

    /** [cartella] = i file (non le cartelle) dove sta [f], lui compreso. null = un file come gli altri. */
    fun parte(f: CloudEntry, cartella: List<CloudEntry>): String? {
        if (CloudList.kindOf(f.name) != "image") return null
        if (nomeCopertina(f.name)) return COPERTINA
        val immagini = cartella.count { CloudList.kindOf(it.name) == "image" }
        // una pagina: numerata, in una fila di pagine o in una cartella dove ogni immagine è una pagina o la copertina
        if (pagina.matches(f.name) && cartella.count { pagina.matches(it.name) }.let { n ->
                n >= FILA_PAGINE || n + cartella.count { nomeCopertina(it.name) } == immagini }) return PAGINA
        val contenuto = cartella.any { audioOLibro.matches(it.name.substringAfterLast('.', "")) || (CloudList.kindOf(it.name) == "video" && it.size >= FILM) }
        return if (contenuto && immagini <= TETTO_IMMAGINI) COPERTINA else null
    }

    /**
     * Le parti dei [gruppi] di copie (percorsi pieni come nella lista): percorso → [COPERTINA] / [PAGINA]. Un capitolo
     * copiato TUTTO altrove non è fatto di pagine da tenere: le sue copie restano da togliere.
     */
    fun parti(gruppi: List<List<CloudEntry>>, cartelle: Map<String, List<CloudEntry>>): Map<String, String> {
        fun dir(e: CloudEntry) = e.path.trim('/').substringBeforeLast('/', "")
        val out = HashMap<String, String>()
        for (g in gruppi) for (e in g) parte(e, cartelle[dir(e)] ?: listOf(e))?.let { out[e.path.trim('/')] = it }
        if (out.isEmpty()) return out
        // due copie uguali nella STESSA cartella: al lettore ne basta una (quella col nome di copertina, se no il nome più
        // corto); l'altra è da togliere — «Libro.jpg» e «Libro (1).jpg»
        for (g in gruppi) for ((_, l) in g.filter { out.containsKey(it.path.trim('/')) }.groupBy { dir(it) }) if (l.size > 1)
            l.sortedWith(compareBy<CloudEntry>({ if (nomeCopertina(it.name)) 0 else 1 }, { it.name.length }, { it.name })).drop(1)
                .forEach { out.remove(it.path.trim('/')) }
        // cartella → altra cartella → quanti dei suoi file hanno una copia lì
        val incroci = HashMap<String, HashMap<String, Int>>()
        for (g in gruppi) {
            val dirs = g.map { dir(it) }
            for ((i, d) in dirs.withIndex()) for (o in dirs.toSet()) if (o != d) {
                val m = incroci.getOrPut(d) { HashMap() }
                if (dirs.subList(0, i).none { it == d }) m[o] = (m[o] ?: 0) + 1
            }
        }
        // un capitolo vero ha una fila di pagine: una pagina sola uguale alla copertina della serie non fa un capitolo copiato
        val copiate = incroci.filter { (d, m) -> val n = cartelle[d]?.size ?: 0; n >= FILA_PAGINE && m.values.any { it >= n } }.keys
        // solo le pagine: una copertina resta di chi la usa anche se la cartella è copiata tutta (tolto l'audio di una copia,
        // la sua copertina rimasta sola diventa da togliere al giro dopo); prima si toglieva quella della copia tenuta
        if (copiate.isNotEmpty()) out.entries.removeAll { it.value == PAGINA && it.key.substringBeforeLast('/', "") in copiate }
        return out
    }
}
