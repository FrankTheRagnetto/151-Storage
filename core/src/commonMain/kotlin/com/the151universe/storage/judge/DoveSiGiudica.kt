package com.the151universe.storage

/**
 * UNA regola per ogni vista, PC e telefono: giudicare (✓, «to judge», «judged»), le date da confermare, FIX DATES, la
 * data come titolo, il «?» e la striscia «Tap to fix the date» esistono solo DENTRO le cartelle di questa lista (a ogni
 * profondità). Altrove: il nome del file, nessun pannello.
 *
 * La prima regola indovinava («una cartella di primo livello con almeno un ✓, ★ o data sistemata») e sbagliava: una data
 * che segue una foto spostata da Camera a Projects accendeva tutto Projects. Adesso la lista è scritta, nel cloud
 * (`.151-storage-sort.json`, come [FuoriDoppioni]): telefono e PC la stessa. Il cloud è generico (nessun nome nel
 * codice): la prima volta che un apparecchio non la trova la scrive dalle cartelle di primo livello dove c'è già un ✓
 * ([cimeDi]); poi la sceglie chi usa l'app (tieni premuta una cartella › «Judge photos here» / «Stop judging here»;
 * sul PC clic destro).
 */
object DoveSiGiudica {
    const val REMOTE = ".151-storage-sort.json"
    private val lista = CartelleNelCloud(REMOTE, "sort-here.json", "sort", "151-sort")

    /** Le cartelle dove si giudica su questo apparecchio adesso; null = non ancora lette dal disco. */
    @Volatile private var attive: Set<String>? = null
    /** Sale a ogni cambio della lista (letta dal cloud o scelta qui): le viste si ridisegnano. */
    @Volatile var versione = 0L; private set
    /** Chiamato a ogni cambio (il PC ci attacca il suo giro di ridisegno). */
    @Volatile var cambiato: (() -> Unit)? = null

    /** Le cartelle di primo livello con almeno una chiave «cloud:percorso» di un file in [chiavi] (il seme). */
    fun cimeDi(chiavi: Sequence<String>): Set<String> = chiavi.filter { it.startsWith(Chiavi.CLOUD) && !it.endsWith("/") } // «cloud:X/» = una cartella, non un giudizio
        .map { it.removePrefix(Chiavi.CLOUD).trim('/').substringBefore('/') }.filter { it.isNotEmpty() && !it.startsWith(".") }.toHashSet()

    /** [path] (relativo al cloud) sta dentro una delle [cartelle]? La radice no: lì ognuna dice la sua. */
    fun si(path: String, cartelle: Set<String>): Boolean = path.trim('/').isNotEmpty() && CartelleNelCloud.dentro(path, cartelle)

    /** Le cartelle dove si giudica (dal disco la prima volta, poi in memoria): nessuna rete. */
    fun cartelle(ctx: Context): Set<String> = attive ?: lista.ricordate(ctx).also { attive = it }

    /** [path] (relativo al cloud) sta dove si giudica? */
    fun qui(ctx: Context, path: String): Boolean = si(path, cartelle(ctx))

    private fun usa(s: Set<String>) { if (s != attive) { attive = s; versione++; try { cambiato?.invoke() } catch (_: Exception) {} } }

    /**
     * Rilegge la lista dal cloud (all'apertura del cloud, dietro); assente = scritta dal seme [visti] (le chiavi dei ✓).
     * Cloud muto = quella ricordata. Mai sul thread dello schermo.
     */
    fun leggi(ctx: Context, drive: CloudDrive, visti: () -> Sequence<String>): Set<String> =
        lista.leggi(ctx, drive) { cimeDi(visti()) }.also { usa(it) }

    /** Accende ([on]) o spegne il giudizio nelle cartelle [percorsi], per tutti gli apparecchi. Eccezione = niente cambiato. */
    fun metti(ctx: Context, drive: CloudDrive, percorsi: List<String>, on: Boolean): Set<String> =
        lista.metti(ctx, drive, percorsi, on).also { usa(it) }

    /** Una cartella spostata o rinominata dall'app: la lista la segue. Fuori dal thread dello schermo. */
    fun tocca(ctx: Context, from: String): Boolean = lista.tocca(ctx, from)
    fun spostato(ctx: Context, drive: CloudDrive, from: String, to: String) { lista.spostato(ctx, drive, from, to)?.let { usa(it) } }

    /** Solo per le prove: dimentica ciò che sa (la prossima [cartelle] rilegge il disco). */
    fun dimentica() { attive = null; versione++ }
}
