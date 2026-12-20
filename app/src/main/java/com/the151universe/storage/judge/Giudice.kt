package com.the151universe.storage

import android.content.Context
import android.os.Handler
import android.os.Looper
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.LinkedBlockingDeque
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * #so05 passo 2 sul telefono — il giudice («A = keep · S = star · D = trash. That's all there is to it.»).
 * La parte comune col PC sta in [Visti] e [Giudizio]; qui solo ciò che serve al telefono: la chiave di una voce, il ✓
 * acceso e mandato su in sottofondo, e i conti delle cartelle del Cloud (colore + barra) fatti fuori dallo schermo.
 */
object Giudice {
    /** Le letture delle cartelle per le barre, e i loro conti. La cartella aperta ci entra gratis ([letta]). */
    val memo = Giudizio.Memo()
    private val main = Handler(Looper.getMainLooper())
    /** Il ✓ sale nel cloud su un filo suo, come le stelle (Favorites.spingi): mai sul filo dello schermo. */
    private val su = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "151-visti").apply { isDaemon = true } }
    /**
     * Al massimo DUE letture del cloud insieme (WebDAV/SFTP: 10 collegamenti per account, e il resto dell'app ne usa), l'ultima
     * chiesta per prima: le righe appena comparse sullo schermo passano davanti a quelle già scorse via.
     */
    private val letture = ThreadPoolExecutor(2, 2, 30, TimeUnit.SECONDS,
        object : LinkedBlockingDeque<Runnable>() { override fun offer(e: Runnable) = offerFirst(e) }) { r ->
        Thread({ android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND); r.run() }, "151-giudizio").apply { isDaemon = true }
    }.apply { allowCoreThreadTimeOut(true) }
    /** i conti di cartelle già lette (dall'albero di quella sopra): niente rete, un filo solo, mai in fila dietro a [letture]. */
    private val veloci = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "151-giudizio-veloce").apply { isDaemon = true } }
    private val inCorso: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** La chiave del ✓ (e della stella del cloud): «cloud:percorso» per il cloud, «file:/percorso» per un file del telefono. */
    fun chiave(m: MediaItem): String? = m.cloud?.let { Favorites.cloud(it.path) } ?: m.path?.let { LeggeData.chiaveDi(File(it)) }
    fun chiaveFile(path: String): String = LeggeData.chiaveDi(File(path))

    fun visto(k: String?): Boolean = k != null && Visti.attivo?.ha(k) == true

    /** Accende (o spegne) il ✓; quelli del cloud salgono subito, in sottofondo. */
    fun tieni(ctx: Context, k: String, on: Boolean = true) {
        Visti.attivo?.metti(listOf(k), on) ?: return
        if (k.startsWith(Chiavi.CLOUD)) spingi(ctx)
    }

    fun spingi(ctx: Context) {
        val app = ctx.applicationContext
        su.execute { try { Clouds.drive(app)?.let { Visti.attivo?.allinea(it) } } catch (_: Exception) {} }
    }

    /** Un file del telefono rinominato o spostato: il ✓ lo segue (le chiavi «phone:» delle stelle → «file:» dei visti). */
    fun spostato(oldKey: String, newKey: String) {
        if (!oldKey.startsWith(Chiavi.TELEFONO) || !newKey.startsWith(Chiavi.TELEFONO)) return
        Visti.attivo?.sposta(chiaveFile(oldKey.removePrefix(Chiavi.TELEFONO)), chiaveFile(newKey.removePrefix(Chiavi.TELEFONO)))
    }

    /** Quando rifare i conti: visti, stelle o date cambiate. */
    fun versione(ctx: Context): Long =
        (Visti.attivo?.versione ?: 0L) + Favorites.stelle(ctx).versione * 7 + (RegistroDate.attivo?.versione ?: 0L) * 13

    /** #88nd la cartella o il file del cloud [path] sta dove si giudica ([DoveSiGiudica]): solo lì date e «judged». */
    fun siGiudica(ctx: Context, path: String): Boolean = DoveSiGiudica.qui(ctx, path)

    /** #88nd una foto o un video del visore: del cloud fuori da dove si giudica = niente data per titolo, niente Keep né Fix date. */
    fun siGiudica(ctx: Context, m: MediaItem): Boolean = m.cloud?.let { siGiudica(ctx, it.path) } ?: true

    /** una foto o un video del visore, di Media o di Phone giudicato (✓ o ★): in Sort mode non si vede. */
    fun giudicata(ctx: Context, m: MediaItem): Boolean {
        val k = chiave(m) ?: return false
        if (Visti.attivo?.ha(k) == true) return true
        return Favorites.has(ctx, m.cloud?.let { Favorites.cloud(it.path) } ?: Favorites.phone(m.path ?: return false))
    }

    /** #sm06 il «Sort mode» del telefono ([ModoSmista]): uno per tutte le viste, ricordato fra un'apertura e l'altra. */
    const val PREF_SORT_MODE = "sortMode"
    fun leggiModo(ctx: Context) { ModoSmista.acceso = ctx.getSharedPreferences("settings", 0).getBoolean(PREF_SORT_MODE, false) }
    fun cambiaModo(ctx: Context, on: Boolean) { ModoSmista.acceso = on; ctx.getSharedPreferences("settings", 0).edit().putBoolean(PREF_SORT_MODE, on).apply() }

    /** Giudicata = tenuta (A) o stellata (S). */
    fun giudicata(ctx: Context, e: CloudEntry): Boolean {
        val k = Favorites.cloud(e.path)
        return Visti.attivo?.ha(k) == true || Favorites.stelle(ctx).ha(k)
    }

    /** Il colore della cartella (res/values: judged_*), o null se non ha un colore suo. */
    fun colore(c: Giudizio.Colore): Int? = when (c) {
        Giudizio.Colore.VERDE -> R.color.judged_green
        Giudizio.Colore.BLU -> R.color.judged_blue
        Giudizio.Colore.ORO -> R.color.judged_gold
        Giudizio.Colore.NESSUNO -> null
    }

    /** La cartella aperta dal Cloud: la sua lettura vale anche per la barra (niente seconda lettura). */
    fun letta(path: String, voci: List<CloudEntry>) = memo.letta(path, voci)

    /**
     * L'avanzamento della cartella [dir] se è già pronto per i segni di adesso; se no null, e il conto si fa in sottofondo
     * ([letture]): pronto → [fatto] sul filo dello schermo. [ancora] = la riga mostra ancora questa cartella (una riga già
     * scorsa via non costa una lettura).
     */
    fun cartella(ctx: Context, drive: CloudDrive, dir: CloudEntry, ancora: () -> Boolean, fatto: (Giudizio.Avanzamento) -> Unit): Giudizio.Avanzamento? {
        val app = ctx.applicationContext
        val p = dir.path.trim('/')
        val v = versione(app)
        // gli ultimi conti di questo cloud, anche di un'apertura di prima (il telefono chiude l'app spesso)
        memo.usa(app.filesDir, drive.label)
        memo.conto(p, v)?.let { return it }
        val job = "$p@$v"
        // intanto l'ultimo conto saputo, così la cartella non si spegne e riaccende a ogni apertura
        if (!inCorso.add(job)) return memo.ultimo(p)
        val t0 = android.os.SystemClock.uptimeMillis(); val prima = memo.ultimo(p) != null
        try {
            // una cartella già dentro l'albero letto sopra non fa la fila dietro alle letture del cloud
            (if (memo.pronta(p)) veloci else letture).execute {
                try {
                    if (!ancora()) return@execute
                    memo.albero(p, { Giudizio.leggiAlbero(drive, dir.ref, p) }) { drive.list(dir.ref, p) }
                    val av = memo.conta(p, v) { l -> Giudizio.di(p, l, { giudicata(app, it) }, { CloudList.eletta(app, it) }) }
                    // la misura (logcat -s 151Stati): già lì all'apertura? quanto per il conto nuovo?
                    android.util.Log.d("151Stati", "$p · già lì ${if (prima) "sì" else "no"} · nuovo in ${android.os.SystemClock.uptimeMillis() - t0} ms")
                    if (av != null) main.post { fatto(av) }
                } catch (e: Exception) {
                    Diario.w("151Storage", "giudizio di $p: ${e.message}")
                } finally { inCorso.remove(job) }
            }
        } catch (_: Exception) { inCorso.remove(job) }
        return memo.ultimo(p)
    }
}
