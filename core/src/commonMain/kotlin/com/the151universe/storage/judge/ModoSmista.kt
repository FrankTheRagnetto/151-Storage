package com.the151universe.storage

/**
 * #sm06 «Sort mode» («whatever I am viewing, random day, random pictures, a folder or whatever, I can view in
 * sort mode, where confirmed ones vanish»). Acceso, ogni vista (Random, Random day, On this day, Duplicates, una cartella,
 * Media, This PC, Phone) mostra solo le foto e i video ancora da giudicare: A (✓) e S (★) li fanno sparire subito, D li
 * manda nel cestino come sempre. Le cartelle restano. Uno per apparecchio: lo ricorda l'app (PC e telefono).
 */
object ModoSmista {
    @Volatile var acceso = false

    private val CONTO_PURO = Regex("""^[\d.,  ]+ items?$""")
    /** dopo un filtro (Sort mode, una cancellazione) i titoli «h:» con un conto puro («144 items») dicono quante
     *  ne restano SOTTO; le note che non sono un conto («3.2 MB each», un giorno) restano come sono. */
    fun ricontaTitoli(v: List<CloudEntry>, numero: (Int) -> String = { it.toString() }): List<CloudEntry> {
        if (v.none { it.ref.startsWith("h:") && it.mime?.matches(CONTO_PURO) == true }) return v
        return v.mapIndexedNotNull { i, e ->
            if (!e.ref.startsWith("h:") || e.mime?.matches(CONTO_PURO) != true) e
            else { var n = 0; var j = i + 1; while (j < v.size && !v[j].ref.startsWith("h:")) { n++; j++ }
                if (n == 0) null else e.copy(mime = numero(n) + if (n == 1) " item" else " items") } // 0 sotto = il titolo sparisce
        }
    }

    /**
     * Le voci da mostrare: tutte, o (acceso) senza le [giudicata]; i titoli dei gruppi ([titolo]: mesi, giorni, doppioni)
     * restano solo se hanno ancora qualcosa sotto.
     */
    fun <T> filtra(voci: List<T>, giudicata: (T) -> Boolean, titolo: (T) -> Boolean = { false }, acceso: Boolean = this.acceso): List<T> {
        if (!acceso) return voci
        val v = voci.filter { titolo(it) || !giudicata(it) }
        val out = ArrayList<T>(v.size)
        for ((i, x) in v.withIndex()) {
            if (titolo(x) && (i + 1 >= v.size || titolo(v[i + 1]))) continue
            out.add(x)
        }
        return out
    }
}
