package com.the151universe.storage.pc

import com.the151universe.storage.Chiavi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.the151universe.storage.CloudDrive
import com.the151universe.storage.CloudEntry
import com.the151universe.storage.Giudizio
import com.the151universe.storage.Visti
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

/**
 * #so05 passo 2 — il giudice sul PC («A = keep · S = star · D = trash»). Il registro «visto» ([Visti], uno per
 * tutta l'app, nel cloud come le stelle), chi è giudicata, e la barra con il colore delle cartelle del cloud ([Giudizio]).
 * [giro] sale a ogni cambio, anche arrivato dal telefono: righe, miniature e visore si ridisegnano.
 */
object Giudice {
    var giro by mutableStateOf(0)
    // la lista di dove si giudica cambiata (letta dal cloud o scelta qui) ridisegna come un segno nuovo
    init { com.the151universe.storage.DoveSiGiudica.cambiato = { try { giro++ } catch (_: Exception) {} } }
    val visti: Visti by lazy {
        Visti(Casa.dati).also { Visti.attivo = it; Visti.cambiato = { try { giro++ } catch (_: Exception) {} } }
    }

    /** La chiave di [e]: un file del PC resta sul PC, uno del cloud vale ovunque (come la data, `DateVive.mostrata`). */
    // un file del PC ha il percorso intero («/home/…»), uno del cloud quello relativo alla radice («Camera/…», ref «/Camera/…»)
    private fun delPc(e: CloudEntry) = e.path.startsWith("/")
    fun chiave(e: CloudEntry) = if (delPc(e)) Chiavi.file(e.path) else Chiavi.cloud(e.path)
    // le cartelle qui senza «/» (CatenaPc la mette): nessuna cartella passa di qui (il Sort mode filtra solo foto e video), #cc13 b7
    private fun stellaDi(e: CloudEntry) = if (delPc(e)) Chiavi.pc(e.path) else Chiavi.cloud(e.path)
    private fun stelle(e: CloudEntry) = if (delPc(e)) Casa.stellePc else Casa.stelle

    fun visto(e: CloudEntry): Boolean { @Suppress("UNUSED_VARIABLE") val g = giro; return visti.ha(chiave(e)) }
    fun giudicata(e: CloudEntry): Boolean = visto(e) || stelle(e).ha(stellaDi(e))
    /** giudicata per percorso del cloud (per pescare il mucchio di Random senza costruire le voci). */
    fun giudicataCloud(full: String): Boolean { val k = Chiavi.cloud(full); return visti.ha(k) || Casa.stelle.ha(k) }

    /** A (o S): tenuta. Sale nel cloud poco dopo, una volta sola per una raffica di tasti. */
    fun tieni(e: CloudEntry, drive: CloudDrive?) { visti.metti(listOf(chiave(e)), true); if (!delPc(e)) spingi(drive) }

    /** #so08 Ctrl+Z di una A: la ✓ si spegne (anche nel cloud, come si era accesa). */
    fun togli(e: CloudEntry, drive: CloudDrive?) { visti.metti(listOf(chiave(e)), false); if (!delPc(e)) spingi(drive) }

    private val inViaggio = AtomicBoolean(false)
    /** Il cloud dell'ultimo gesto: il viaggio già in attesa porta su anche i gesti arrivati intanto, sul cloud giusto. */
    @Volatile private var dove: CloudDrive? = null
    fun spingi(drive: CloudDrive?) {
        dove = drive ?: return
        if (!inViaggio.compareAndSet(false, true)) return
        Thread {
            try { Thread.sleep(2500) } catch (_: Exception) {}
            inViaggio.set(false)
            dove?.let { d -> try { visti.allinea(d); Casa.stelle.allinea(d) } catch (_: Exception) {} }
        }.apply { isDaemon = true; name = "giudice-su" }.start()
    }

    /** Le cartelle già contate e le loro voci (lette al più ogni 2 minuti); mai più di 2 letture del cloud insieme. */
    val memo = Giudizio.Memo()
    /** il PC ha memoria, l'albero si legge fino a 32 MB (il telefono 4). */
    const val TETTO_CARTELLE = 4000
    const val TETTO_BYTE = 32 shl 20
    private val corsie = Semaphore(2)
    fun versione(): Long = visti.versione + Casa.stelle.versione * 7 + Casa.date.versione * 13

    /** #88nd la cartella o il file del cloud [path] sta dove si giudica ([com.the151universe.storage.DoveSiGiudica]): solo lì
     *  date e «judged». Legge [giro]: la lista cambiata (anche dal telefono) ridisegna. */
    fun siGiudica(path: String): Boolean {
        @Suppress("UNUSED_VARIABLE") val g = giro
        return com.the151universe.storage.DoveSiGiudica.qui(Lista.casa, path)
    }

    /** #88nd una voce: un file del PC («/home/…») resta com'era; del cloud, solo dove si giudica. */
    fun siGiudica(e: CloudEntry): Boolean = e.path.startsWith("/") || siGiudica(e.path)

    /** La barra di una cartella del cloud: null finché non è contata, o se non ha foto né video. */
    @Composable
    fun avanzamento(drive: CloudDrive, e: CloudEntry): Giudizio.Avanzamento? {
        val g = giro + DateVive.giro   // letti qui: un cambio (anche dal telefono) ridisegna e riconta
        val v = versione()
        // subito l'ultimo conto saputo (niente cartelle che si spengono e si riaccendono a ogni apertura)
        val a by produceState(subito(drive, e), e.path, v, g) { value = withContext(Dispatchers.IO) { conta(drive, e, v) } ?: value }
        return a?.takeIf { it.media > 0 }
    }

    /** gli ultimi conti di questo cloud, anche di un'apertura di prima, in `~/.cache/151-storage`. */
    fun usa(drive: CloudDrive) = memo.usa(java.io.File(System.getenv("XDG_CACHE_HOME")?.takeIf { it.isNotBlank() } ?: (System.getProperty("user.home") + "/.cache"), "151-storage"), drive.label)

    /** Lo stato da mostrare appena la cartella compare: il conto di adesso, o l'ultimo saputo. */
    fun subito(drive: CloudDrive, e: CloudEntry): Giudizio.Avanzamento? { usa(drive); return memo.conto(e.path, versione()) ?: memo.ultimo(e.path) }

    /** Il conto di [e] per la versione [v] (lettura del cloud solo se serve; mai più di 2 insieme). Fuori dal filo dello schermo. */
    suspend fun conta(drive: CloudDrive, e: CloudEntry, v: Long = versione()): Giudizio.Avanzamento? = try {
        usa(drive)
        // una cartella con sottocartelle tutte d'oro è d'oro: si conta l'albero intero
        if (!memo.pronta(e.path)) corsie.withPermit { memo.albero(e.path, { Giudizio.leggiAlbero(drive, e.ref, e.path, TETTO_CARTELLE, TETTO_BYTE)?.filter { !it.name.startsWith(".") } },
            { drive.list(e.ref, e.path).filter { !it.name.startsWith(".") } }) }
        memo.conta(e.path, v) { l -> Giudizio.di(e.path, l, ::giudicata) { x -> com.the151universe.storage.CloudList.eletta(Lista.casa, x) } }
    } catch (_: Exception) { null }

    fun colore(a: Giudizio.Avanzamento?): Color? = when (a?.colore) {
        Giudizio.Colore.ORO -> Tinte.oro; Giudizio.Colore.VERDE -> Tinte.giudicata; Giudizio.Colore.BLU -> Tinte.dateVere; else -> null
    }
}

/** Chi disegna le cartelle sa da che cloud contarle (null = PC, Media, cestino: niente barra). */
val LocalCloudDelleBarre = staticCompositionLocalOf<CloudDrive?> { null }

/** La barra sottile sotto il nome di una cartella: quanto è giudicato, nel colore della cartella quando ce l'ha. */
@Composable
fun BarraGiudizio(a: Giudizio.Avanzamento, modifier: Modifier = Modifier) {
    val c = Giudice.colore(a) ?: Tinte.seamStrong
    Box(modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)).background(Tinte.seam)) {
        Box(Modifier.fillMaxWidth(a.quota.coerceIn(0f, 1f)).fillMaxHeight().background(if (a.giudicate == 0) Color.Transparent else c))
    }
}

/**
 * #sm06 il «Sort mode» del PC ([com.the151universe.storage.ModoSmista]): uno per tutte le viste, ricordato fra
 * un'apertura e l'altra (`sort-mode` nella config). Acceso: le giudicate (✓ ★) non si vedono, A e S le fanno sparire.
 */
object ModoPc {
    private val file get() = java.io.File(Casa.config, "sort-mode")
    var acceso by mutableStateOf(try { file.isFile } catch (_: Exception) { false }.also { com.the151universe.storage.ModoSmista.acceso = it })
        private set
    fun cambia(on: Boolean) {
        acceso = on; com.the151universe.storage.ModoSmista.acceso = on
        try { if (on) { Casa.config.mkdirs(); file.writeText("on\n") } else file.delete() } catch (_: Exception) {}
    }
}
