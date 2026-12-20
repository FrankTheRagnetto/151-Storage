package com.the151universe.storage

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build

/**
 * I canali delle notifiche di Storage, tutti SENZA bollino sull'icona («un numero sull'icona di
 * Obsidian e dietro nessuna notifica»). L'icona «Obsidian» sulla schermata è di Storage ([LinkLaunch]): su Samsung il
 * bollino conta le notifiche di Storage (anteprime, caricamenti) e a volte resta dopo che la notifica è sparita.
 * Un canale già creato non cambia più il bollino (Android lo decide alla nascita): per questo i nomi nuovi «…-q» e i
 * vecchi cancellati. Si chiama prima di ogni notifica: costa un controllo.
 */
object Canali {
    const val PREVIEWS = "previews-q"
    const val UPLOADS = "uploads-q"
    const val LINKS = "links-q"
    const val OFFLINE = "offline-q"

    private val OLD = mapOf(PREVIEWS to "previews", UPLOADS to "uploads", LINKS to "links", OFFLINE to "offline")

    /** All'avvio: i vecchi canali (col bollino) spariscono subito, anche un bollino rimasto appeso sull'icona. */
    fun migrate(ctx: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        OLD.values.forEach { old -> if (nm.getNotificationChannel(old) != null) try { nm.deleteNotificationChannel(old) } catch (_: Exception) {} }
    }

    fun ensure(ctx: Context, id: String, name: String, desc: String? = null) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        OLD[id]?.let { old -> if (nm.getNotificationChannel(old) != null) try { nm.deleteNotificationChannel(old) } catch (_: Exception) {} }
        if (nm.getNotificationChannel(id) != null) return
        nm.createNotificationChannel(NotificationChannel(id, name, NotificationManager.IMPORTANCE_LOW).apply {
            desc?.let { description = it }
            setSound(null, null)
            setShowBadge(false)
        })
    }
}
