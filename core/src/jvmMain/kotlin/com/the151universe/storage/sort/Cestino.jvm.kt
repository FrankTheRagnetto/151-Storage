package com.the151universe.storage.sort

import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit

/**
 * `gio trash`, poi si cerca il `.trashinfo` più recente che dice di venire da [f] (`trash_with_ticket` del Sorter):
 * il cestino di casa e quelli in cima al disco (`.Trash/<uid>`, `.Trash-<uid>`).
 */
actual fun nelCestinoDelSistema(f: File): Biglietto? {
    val t0 = System.currentTimeMillis()
    val p = try { ProcessBuilder("gio", "trash", "--", f.path).redirectErrorStream(true).start() }
        catch (_: Exception) { throw SortException("'gio' not found: cannot trash safely.") }
    val out = p.inputStream.bufferedReader().readText()
    if (!p.waitFor(30, TimeUnit.SECONDS)) { p.destroyForcibly(); throw SortException("'gio trash' did not answer.") }
    if (p.exitValue() != 0 || f.exists()) {
        var err = out.trim().ifEmpty { "gio trash failed" }
        if ("internal mount" in err || "not supported" in err)
            err += "\n\nThis disk has no trash (e.g. /tmp or a read-only stick). Choose Safe, or move the folder onto a normal disk."
        throw SortException(err)
    }
    return biglietto(f, t0)
}

private fun uid(): String = try { Files.getAttribute(File(System.getProperty("user.home")).toPath(), "unix:uid").toString() } catch (_: Exception) { "1000" }

private fun cima(f: File): File {
    val store = try { Files.getFileStore(f.parentFile.toPath()) } catch (_: Exception) { return File("/") }
    var p = f.parentFile.canonicalFile
    while (p.parentFile != null && (try { Files.getFileStore(p.parentFile.toPath()) == store } catch (_: Exception) { false })) p = p.parentFile
    return p
}

internal fun biglietto(orig: File, dopo: Long): Biglietto? {
    val casa = com.the151universe.storage.Trashinfo.casa()
    val top = cima(orig); val u = uid()
    val posti = listOf(casa to File("/"), File(top, ".Trash/$u") to top, File(top, ".Trash-$u") to top).filter { File(it.first, "info").isDirectory }
    var meglio: Pair<Long, Biglietto>? = null
    for ((d, radice) in posti) for (ti in com.the151universe.storage.Trashinfo.biglietti(d)) {
        val m = ti.lastModified(); if (m < dopo - 5000) continue
        val v = com.the151universe.storage.Trashinfo.leggi(ti) ?: continue
        val raw = v.path
        val venuto = if (raw.startsWith("/")) File(raw) else File(radice, raw)
        if (venuto.absoluteFile != orig.absoluteFile) continue
        val file = com.the151universe.storage.Trashinfo.dentro(d, v)
        if (!file.exists()) continue
        if (meglio == null || m > meglio.first) meglio = m to Biglietto(false, file.path, orig.path, ti.path)
    }
    return meglio?.second
}
