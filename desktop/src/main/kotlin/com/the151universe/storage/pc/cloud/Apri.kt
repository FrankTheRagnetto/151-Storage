package com.the151universe.storage.pc

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.input.key.*
import com.the151universe.storage.CloudDrive
import com.the151universe.storage.CloudEntry
import com.the151universe.storage.mimePerNome
import java.io.File
import kotlinx.coroutines.flow.first
import java.security.MessageDigest

// Aprire un file del cloud sul PC (dal Pannello, #cc13 tappa 3: solo spostato).

/** Aprire un file del cloud sul PC: i video in streaming col lettore, il resto scaricato in cache e aperto col programma del PC. */
object Apri {
    private val cache = File(System.getenv("XDG_CACHE_HOME")?.takeIf { it.isNotBlank() } ?: (System.getProperty("user.home") + "/.cache"), "151-storage/cloud")

    /** Torna il messaggio da mostrare (null = aperto). */
    fun file(drive: CloudDrive, e: CloudEntry): String? = try {
        if (drive is DiscoPc) {
            // un file del PC si apre dov'è: video col lettore, il resto col suo programma
            ProcessBuilder(if (mimePerNome(e.name).startsWith("video/")) listOf("mpv", "--force-window=immediate", e.ref) else listOf("xdg-open", e.ref)).start(); null
        } else if (mimePerNome(e.name).startsWith("video/") && drive.streamUri(e) != null) {
            ProcessBuilder("mpv", "--force-window=immediate", "--title=${e.name}", drive.streamUri(e)!!.first).start(); null
        } else {
            val f = scarica(drive, e)
            ProcessBuilder("xdg-open", f.path).start(); null
        }
    } catch (x: Exception) { Sbagli.riga("Couldn't open ${e.name}", x, drive is DiscoPc) }

    /** Un download si guadagna il nome: `.part`, peso controllato, poi rinomina; mai la data di oggi. */
    fun scarica(drive: CloudDrive, e: CloudEntry): File {
        val h = MessageDigest.getInstance("SHA-1").digest((e.path + e.size + e.mtime).toByteArray()).joinToString("") { "%02x".format(it) }.take(16)
        val f = File(File(cache, h), e.name)
        if (f.isFile && (e.size < 0 || f.length() == e.size)) return f
        // la stessa regola del telefono e di «Download» (core Scarica): .part, misura, data, poi il nome
        com.the151universe.storage.Scarica.inFile(drive, e, f)?.let { throw java.io.IOException(it) }
        return f
    }
}
