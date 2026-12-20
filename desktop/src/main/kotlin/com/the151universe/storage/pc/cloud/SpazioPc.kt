package com.the151universe.storage.pc

import androidx.compose.runtime.*
import com.the151universe.storage.CloudDrive
import com.the151universe.storage.CloudEntry
import com.the151universe.storage.Spazio
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/**
 * #88nd sul PC: lo spazio delle cartelle del Cloud e del cloud intera ([Spazio]), misurato lassù una cartella per volta
 * fuori dal filo dello schermo; [giro] sale a ogni misura nuova e le righe si ridisegnano. Le misure in `~/.cache/151-storage`.
 */
object SpazioPc {
    val memo = Spazio.Memo()
    var giro by mutableStateOf(0)
    private val una = Semaphore(1)

    private fun usa(drive: CloudDrive) = memo.usa(java.io.File(System.getenv("XDG_CACHE_HOME")?.takeIf { it.isNotBlank() }
        ?: (System.getProperty("user.home") + "/.cache"), "151-storage"), drive.label)

    /** Rilegge [dir] se serve (alla radice anche lo spazio intero). */
    suspend fun chiedi(drive: CloudDrive, dir: String) {
        usa(drive)
        val p = dir.trim('/')
        if (!memo.serve(p) && (p.isNotEmpty() || memo.uso()?.second == true)) return
        val nuova = withContext(Dispatchers.IO) { una.withPermit { memo.misura(drive, p) } }
        if (nuova) giro++
    }

    private fun di(drive: CloudDrive, e: CloudEntry): Pair<Spazio.Peso, Boolean>? {
        usa(drive)
        val p = e.path.trim('/')
        return memo.peso(p.substringBeforeLast('/', ""), p.substringAfterLast('/'))
    }

    /** La cartella della riga [e] (per [chiedi]). */
    fun sopra(e: CloudEntry) = e.path.trim('/').substringBeforeLast('/', "")

    /** «7 folders · 177.6 GiB», o null se non ancora misurata. Legge [giro]: una misura nuova ridisegna. */
    fun riga(drive: CloudDrive, e: CloudEntry): String? { @Suppress("UNUSED_VARIABLE") val g = giro; return di(drive, e)?.let { (p, f) -> Spazio.riga(p, f) } }
    /** Solo lo spazio («177.6 GiB»). */
    fun peso(drive: CloudDrive, e: CloudEntry): String? { @Suppress("UNUSED_VARIABLE") val g = giro; return di(drive, e)?.let { (p, f) -> Spazio.peso(p, f) } }
    /** «3.72 of 4.80 TiB used», o null. */
    fun uso(drive: CloudDrive): String? { usa(drive); return memo.uso()?.let { (u, f) -> Spazio.rigaUso(u, f) } }
}

/** #88nd chiede la misura della cartella che contiene [e] (una volta per cartella e per misura). */
@Composable
fun ChiediSpazio(drive: CloudDrive, e: CloudEntry) {
    val dir = SpazioPc.sopra(e)
    LaunchedEffect(drive, dir, SpazioPc.giro) { try { SpazioPc.chiedi(drive, dir) } catch (_: Exception) {} }
}
