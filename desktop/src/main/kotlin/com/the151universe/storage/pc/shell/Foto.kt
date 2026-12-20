package com.the151universe.storage.pc

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Density
import org.jetbrains.skia.EncodedImageFormat
import java.io.File

/**
 * La finestra disegnata in memoria e salvata in PNG: per guardare l'aspetto senza aprire niente sullo schermo dell'utente.
 * Aspetta che elenco e anteprime arrivino (fino a ~40 s), poi scatta.
 */
object Foto {
    fun scatta(out: File, c: Collegamento?, cartella: String, w: Int = 1920, h: Int = 1230, scala: Float = 1.5f) {
        val scene = ImageComposeScene(w, h, Density(1f)) { Vestito(scala) { App(c, cartella) } }
        var t = 0L
        repeat(200) { Thread.sleep(200); t += 200_000_000L; scene.render(t) }
        out.writeBytes(scene.render(t).encodeToData(EncodedImageFormat.PNG)!!.bytes)
        scene.close()
    }
}
