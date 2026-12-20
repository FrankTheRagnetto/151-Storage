package com.the151universe.storage

import android.content.Context
import android.util.Log

// Il giro del cestino del cloud sul telefono; le regole stanno in core/Trashes.kt, comuni col PC.
/** Una volta al giorno, all'apertura dell'app: via le voci del cestino più vecchie di 30 giorni. */
fun Trashes.sweepIfDue(ctx: Context) {
    val app = ctx.applicationContext
    val p = app.getSharedPreferences("trash", Context.MODE_PRIVATE)
    if (System.currentTimeMillis() - p.getLong("swept", 0) < 20 * 3_600_000L) return
    val drive = Clouds.drive(app) ?: return
    Thread({
        try { Trashes.forDrive(drive).sweep(); p.edit().putLong("swept", System.currentTimeMillis()).apply() }
        catch (e: Exception) { Log.w("151Storage", "cestino non svuotato: ${e.message}") }
    }, "151-trash-sweep").start()
}
