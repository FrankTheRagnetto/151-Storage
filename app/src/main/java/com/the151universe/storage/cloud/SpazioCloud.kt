package com.the151universe.storage

import android.content.Context
import android.os.Handler
import android.os.Looper
import java.util.concurrent.Executors

/**
 * #88nd sul telefono: lo spazio delle cartelle del Cloud e del cloud intera ([Spazio]), misurato lassù su un filo suo
 * (mai sul filo dello schermo, mai in fila dietro ai conti dei giudizi); pronto → [fatto] sul filo dello schermo.
 */
object SpazioCloud {
    val memo = Spazio.Memo()
    private val main = Handler(Looper.getMainLooper())
    private val filo = Executors.newSingleThreadExecutor { r ->
        Thread({ android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND); r.run() }, "151-spazio").apply { isDaemon = true }
    }

    private fun usa(ctx: Context): CloudDrive? = Clouds.drive(ctx)?.also { memo.usa(ctx.applicationContext.filesDir, it.label) }

    /** Quando lo schermo ha aperto la radice del Cloud (uptime ms) e aspetta ancora i numeri veri; 0 = nessuno aspetta. */
    @Volatile private var attesa = 0L

    /** Rilegge [dir] se serve (alla radice anche lo spazio intero); una misura nuova → [fatto]. [aperta] (uptime ms) =
     *  quando lo schermo ha aperto la radice: il diario («151Spazio») dice dopo quanto i numeri veri sono disegnati, anche
     *  se la misura era già partita all'apertura dell'app, o «già veri» se c'erano. */
    fun chiedi(ctx: Context, dir: String, aperta: Long = 0L, fatto: () -> Unit) {
        val d = usa(ctx) ?: return
        val p = dir.trim('/')
        val serve = memo.serve(p) || (p.isEmpty() && memo.uso()?.second != true)
        if (aperta > 0) {
            if (!serve) android.util.Log.i("151Spazio", "«» già vera all'apertura: 0 ms")
            else if (attesa == 0L) attesa = aperta // la prima apertura che aspetta: un ricarico non accorcia il conto
        }
        if (!serve) return
        try {
            filo.execute {
                val t0 = android.os.SystemClock.uptimeMillis()
                if (memo.misura(d, p)) {
                    val ms = android.os.SystemClock.uptimeMillis() - t0
                    main.post {
                        fatto()
                        val a0 = attesa
                        val da = if (p.isEmpty() && a0 > 0) { attesa = 0L; ", disegnata ${android.os.SystemClock.uptimeMillis() - a0} ms dopo l'apertura" } else ""
                        android.util.Log.i("151Spazio", "«$p» misurata in $ms ms$da")
                    }
                }
            }
        } catch (_: Exception) {}
    }

    private fun di(ctx: Context, e: CloudEntry): Pair<Spazio.Peso, Boolean>? {
        usa(ctx) ?: return null
        val p = e.path.trim('/')
        return memo.peso(p.substringBeforeLast('/', ""), p.substringAfterLast('/'))
    }

    /** «7 folders · 177.6 GiB» della cartella [e], o null se non è ancora misurata. */
    fun riga(ctx: Context, e: CloudEntry): String? = di(ctx, e)?.let { (p, f) -> Spazio.riga(p, f) }
    /** Solo lo spazio («177.6 GiB»). */
    fun peso(ctx: Context, e: CloudEntry): String? = di(ctx, e)?.let { (p, f) -> Spazio.peso(p, f) }
    /** I byte (per l'ordine Largest), o null. */
    fun byte(ctx: Context, e: CloudEntry): Long? = di(ctx, e)?.first?.byte
    /** «3.72 of 4.80 TiB used», o null se il cloud non lo sa dire (o non è ancora arrivato). */
    fun uso(ctx: Context): String? { usa(ctx) ?: return null; return memo.uso()?.let { (u, f) -> Spazio.rigaUso(u, f) } }
}
