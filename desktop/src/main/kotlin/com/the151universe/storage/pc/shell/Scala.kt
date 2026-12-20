package com.the151universe.storage.pc

import java.util.concurrent.TimeUnit

/**
 * Quanto ingrandire la finestra. Sotto Wayland le finestre Java passano da XWayland, che non dice la scala dello schermo
 * («the text is very small»; il suo schermo è al 150%). Lo dice però `Xft.dpi` (96 = 100%), come a ogni
 * programma X11; poi le variabili classiche. Mai sotto 1, mai sopra 3.
 */
object Scala {
    fun leggi(): Float {
        System.getenv("STORAGE151_SCALE")?.toFloatOrNull()?.let { return it.coerceIn(1f, 3f) }
        xftDpi()?.let { return (it / 96f).coerceIn(1f, 3f) }
        System.getenv("GDK_SCALE")?.toFloatOrNull()?.let { return it.coerceIn(1f, 3f) }
        System.getenv("QT_SCALE_FACTOR")?.toFloatOrNull()?.let { return it.coerceIn(1f, 3f) }
        return 1f
    }

    fun daXrdb(testo: String): Float? = Regex("""(?m)^Xft\.dpi:\s*([0-9.]+)""").find(testo)?.groupValues?.get(1)?.toFloatOrNull()

    private fun xftDpi(): Float? = try {
        val p = ProcessBuilder("xrdb", "-query").redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readText()
        if (p.waitFor(3, TimeUnit.SECONDS) && p.exitValue() == 0) daXrdb(out) else null
    } catch (_: Exception) { null }
}
