package com.the151universe.storage

import android.content.Context
import java.io.File

/**
 * Le copie del vecchio «Sort this folder» del Cloud (tolto il 06/12 con tutto il Sorter, #sm06): stanno ancora
 * DENTRO l'app (`noBackupFilesDir/cloud-sort/<cloud>/<percorso>`) finché l'utente decide cosa farne; la legge della data
 * le riconosce come file del cloud ([LeggeData.copieDelCloud], impostata in [App]).
 */
object SortCloud {
    fun radice(ctx: Context) = File(ctx.noBackupFilesDir, "cloud-sort")
}

/**
 * cosa
 * c'è ancora nelle copie, detto nel registro dell'app (logcat «151Storage»), SOLO lettura. Una volta per avvio, dietro.
 */
object VecchieCopie {
    fun racconta(ctx: Context) {
        val r = SortCloud.radice(ctx)
        if (!r.isDirectory) return
        r.walkTopDown().maxDepth(8).filter { it.isDirectory && File(it, com.the151universe.storage.sort.Nube.MANIFEST).isFile }.forEach { m ->
            val riga = try {
                val man = com.the151universe.storage.sort.Nube.leggi(m) ?: return@forEach
                val p = com.the151universe.storage.sort.Nube.piano(m, man)
                val dirs = m.walkTopDown().filter { it.isDirectory && it != m && !it.name.startsWith(".") }.map { it.relativeTo(m).path }.toList()
                "radice=${man.optString("radice")} spostati=${p.sposta.size} date=${p.date.size} cestino=${p.butta.size} nuovi=${p.nuovi.size} " +
                    "cartelleNuove=${p.nuoveCartelle} sottocartelle=${dirs.take(30)}"
            } catch (e: Exception) { "errore ${e.message}" }
            android.util.Log.i("151Storage", "vecchia copia del Sorter ${m.relativeTo(r).path}: $riga")
        }
    }
}
