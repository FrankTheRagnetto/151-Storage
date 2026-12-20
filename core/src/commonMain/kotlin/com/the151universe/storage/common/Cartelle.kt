package com.the151universe.storage

/**
 * il Move unico di telefono e PC, al posto di «Move to Club». Nel dialogo della cartella si cerca
 * scrivendo (i risultati arrivano mentre si scrive, da un elenco di tutte le cartelle fatto all'apertura) e tenendo
 * premuto si scelgono più cartelle: il file si copia in ognuna e l'originale va nell'ultima, come un Move normale.
 */
object Cartelle {
    /**
     * Le mosse per [dest] (cartella → è una copia?): una copia in ognuna tranne l'ultima, dove va l'originale; con
     * [copia] una copia in tutte. Prima le copie: finché si copia, l'originale è ancora al suo posto. Doppioni via.
     */
    fun piano(dest: List<String>, copia: Boolean): List<Pair<String, Boolean>> {
        val d = dest.distinct()
        return d.mapIndexed { i, x -> x to (copia || i < d.lastIndex) }
    }

    /**
     * Le cartelle di [tutte] (percorsi, «/» fra le parti) il cui NOME contiene tutte le parole di [q], maiuscole o no:
     * prima i nomi uguali, poi quelli che cominciano così, poi i percorsi più corti.
     */
    fun filtra(tutte: Collection<String>, q: String, max: Int = 200): List<String> {
        val qq = q.trim().lowercase()
        val parole = qq.split(' ').filter { it.isNotBlank() }
        if (parole.isEmpty()) return emptyList()
        val hit = ArrayList<Pair<Int, String>>()
        for (p in tutte) {
            val n = p.trimEnd('/').substringAfterLast('/').lowercase()
            if (n.isEmpty() || !parole.all { n.contains(it) }) continue
            hit += (if (n == qq) 0 else if (n.startsWith(parole[0])) 1 else 2) to p
        }
        return hit.sortedWith(compareBy<Pair<Int, String>> { it.first }.thenBy { it.second.length }.thenBy { it.second.lowercase() })
            .map { it.second }.distinct().take(max)
    }

    /**
     * Tutte le cartelle del cloud, dalla radice: dalla lista di tutto il cloud se c'è (zero rete, subito), poi si
     * guardano davvero le cartelle intorno a [vicino] (fino a [intorno] cartelle: una fatta da poco non è ancora nella
     * lista, telefono di prova 02/12); senza lista si cammina tutto il cloud a pezzi. [pezzo] riceve ogni volta tutto ciò che si è
     * trovato finora; ci si ferma a [basta] o [max].
     */
    fun delCloud(ctx: Context, drive: CloudDrive, basta: () -> Boolean, vicino: String = "", intorno: Int = 300, max: Int = 5000, pezzo: (List<String>) -> Unit) {
        val lista = try { if (Index.available) Index.cartelle(ctx, drive) else null } catch (_: Exception) { null }
        val out = LinkedHashSet<String>(lista ?: emptyList())
        if (lista != null) pezzo(out.toList())
        val da = if (lista != null) vicino.trim('/') else ""
        val ref0 = if (da.isEmpty()) drive.rootRef else (try { drive.resolveDir(da, create = false) } catch (_: Exception) { null } ?: return)
        val todo = ArrayDeque(listOf(ref0 to da))
        val tetto = if (lista != null) intorno else max
        var guardate = 0; var ultimo = 0L
        while (todo.isNotEmpty() && guardate < tetto && out.size < max + (lista?.size ?: 0) && !basta()) {
            val (r, p) = todo.removeFirst(); guardate++
            val kids = try { drive.list(r, p) } catch (_: Exception) { continue }
            for (k in kids) if (k.isDir && !k.name.startsWith(".")) { todo.addLast(k.ref to k.path); out += k.path.trim('/') }
            val ora = System.currentTimeMillis()
            if (ora - ultimo > 250) { ultimo = ora; pezzo(out.toList()) }
        }
        pezzo(out.toList())
    }
}
