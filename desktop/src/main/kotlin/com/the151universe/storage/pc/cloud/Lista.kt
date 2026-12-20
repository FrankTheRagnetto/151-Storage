package com.the151universe.storage.pc

import com.the151universe.storage.Chiavi
import com.the151universe.storage.CasaDati
import com.the151universe.storage.CloudDrive
import com.the151universe.storage.CloudEntry
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.the151universe.storage.CloudList
import com.the151universe.storage.Index
import com.the151universe.storage.OspiteLista
import com.the151universe.storage.Context
import com.the151universe.storage.Stelle

/**
 * La lista di tutto il cloud fatta DAL PC, con le stesse regole del telefono ([CloudList], [Index] nel pezzo comune,
 * #sd29): una richiesta al cloud, poi le foto per giorno (Oggi negli anni, Random, Un giorno a caso) e i doppioni
 * (impronta md5 calcolata dal cloud, zero download). Nella casa del PC, come `files/index-phone/` del telefono; nel cloud
 * niente. Si rifà se ha più di 6 ore, come sul telefono. Le date DENTRO i file il PC le sa solo per i file che ha aperto:
 * per gli altri valgono nome, cartella e data del file.
 */
object Lista {
    const val VECCHIA = 6 * 3_600_000L
    val casa: Context by lazy { CasaDati(Casa.dati) }

    /** Cosa chiede la lista all'app sul PC: le stelle sono quelle della finestra ([Casa.stelle]). */
    object OspitePc : OspiteLista {
        override fun stella(ctx: Context, key: String) { Casa.stelle.metti(listOf(key), true, conta = false) }
        /** una cartella tolta da Duplicates resta fuori anche col nome nuovo (come sul telefono). */
        override fun spostato(ctx: Context, from: String, to: String) {
            if (com.the151universe.storage.FuoriDoppioni.tocca(ctx, from)) Thread({
                try { Casa.cloud()?.apri()?.let { com.the151universe.storage.FuoriDoppioni.spostato(ctx, it, from, to) } } catch (x: Exception) { System.err.println("fuori doppioni: ${x.message}") }
            }, "151-skip-move").apply { isDaemon = true }.start()
            // e una cartella dove si giudica resta tale col nome nuovo
            if (com.the151universe.storage.DoveSiGiudica.tocca(ctx, from)) Thread({
                try { Casa.cloud()?.apri()?.let { com.the151universe.storage.DoveSiGiudica.spostato(ctx, it, from, to) } } catch (x: Exception) { System.err.println("dove si giudica: ${x.message}") }
            }, "151-sort-move").apply { isDaemon = true }.start()
        }
    }

    /** L'ultimo giro del cloud, per i doppioni che vengono dopo ([doppioni]). */
    @Volatile private var ultimo: CloudList.Scan? = null

    /**
     * Pronta e fresca: si legge e basta. Se no si rifà (11 s sulil cloud, 268.803 file, misurato 29/11), dicendo a
     * [passo] a che punto è. I doppioni NO: l'impronta md5 la calcola il cloud leggendo i file, la prima volta minuti; li fa
     * [doppioni] dopo, così Random e Oggi ci sono subito.
     */
    fun prepara(drive: CloudDrive, forza: Boolean = false, passo: (String) -> Unit = {}): Boolean {
        val m = CloudList.meta(casa, drive)
        // senza «Similar» fatto da questo PC la lista si rifà una volta (prima il PC non lo calcolava mai)
        // e si rifà una volta anche se Similar è della forma vecchia (un'impronta sola, meta senza simV=2)
        val fresca = m != null && CloudList.ready(casa, drive) && System.currentTimeMillis() - m.optLong("scanAt") < VECCHIA &&
            java.io.File(CloudList.dir(casa), "similar.json").isFile && !CloudList.similiVecchi(casa, drive) && m.has("simGroups") && !CloudList.doppioniVecchi(casa, drive)
        if (fresca && !forza) { Index.load(casa, drive); return Index.available }
        if (CloudList.ready(casa, drive)) Index.load(casa, drive) // intanto quella di prima
        passo("Reading the whole cloud…")
        val scan = CloudList.scan(drive) { false } ?: return Index.available
        // rinominati o spostati fuori dall'app: stella, tenuto e data li seguono (prima della lista nuova)
        try { Casa.stelle; Giudice.visti; Casa.date; com.the151universe.storage.SeguiGiudizi.segui(casa, drive, scan, CloudList.dimensioniDiPrima(casa, drive)) }
        catch (x: Exception) { System.err.println("giudizi seguiti: ${x.message}") }
        passo("Sorting ${scan.entries.size} items by day…")
        CloudList.publish(casa, drive, scan, emptyMap())
        Index.load(casa, drive, force = true)
        ultimo = scan
        return Index.available
    }

    /** I doppioni del giro appena fatto da [prepara] (niente se la lista era già fresca: tiene quelli di prima). */
    fun doppioni(drive: CloudDrive, passo: (String) -> Unit = {}): Int? {
        val scan = ultimo ?: return null
        ultimo = null
        passo("Looking for duplicates…")
        val n = try { CloudList.duplicates(casa, drive, scan) { false }.also { Index.load(casa, drive, force = true) } }
        catch (x: Exception) { System.err.println("doppioni: ${x.message}"); return null }
        // le quasi uguali dalle anteprime già sul disco del PC (fatte qui o scese dal telefono): zero rete
        // la ricerca (e il suo avviso) solo se qualcosa è cambiato dall'ultima volta; se no restano i gruppi di prima
        var rifatti = false
        try { CloudList.similar(casa, drive, scan, anteprima = { _, e -> anteprimaDi(e) }, rifai = { rifatti = true; passo("Looking for similar photos…") }) { false }
            if (rifatti) Index.load(casa, drive, force = true) }
        catch (x: Exception) { System.err.println("simili: ${x.message}") }
        return n
    }

    /** L'anteprima di questo PC per una voce del giro ([Anteprime.chiave]): file che può non esserci. */
    fun anteprimaDi(e: CloudEntry?): java.io.File =
        if (e == null) java.io.File(Anteprime.cartella, "-") else java.io.File(Anteprime.cartella, Anteprime.chiave(e) + ".jpg")

    /** «Hide from Duplicates» / «Show in Duplicates»: nel cloud, come sul telefono; qui subito. Torna l'avviso. */
    fun fuoriDoppioni(drive: CloudDrive, percorsi: List<String>, fuori: Boolean): String = try {
        Index.fuoriAdesso(com.the151universe.storage.FuoriDoppioni.metti(casa, drive, percorsi, fuori))
        if (fuori) "Hidden from Duplicates and Similar, on every device" else "Back in Duplicates and Similar"
    } catch (x: Exception) { Sbagli.riga("Not saved", x) }

    /** #88nd «Judge photos here» / «Stop judging here»: la lista di [com.the151universe.storage.DoveSiGiudica], nel cloud. */
    fun giudicaQui(drive: CloudDrive, percorsi: List<String>, on: Boolean): String = try {
        com.the151universe.storage.DoveSiGiudica.metti(casa, drive, percorsi, on)
        if (on) "Judging and dates on here, on every device" else "No judging or dates here anymore, on every device"
    } catch (x: Exception) { Sbagli.riga("Not saved", x) }

    fun voce(drive: CloudDrive, rel: String): CloudEntry = Index.entry(casa, drive, rel)
}

/** Le stelle della finestra: una sola copia in memoria per tutta l'app (la lista ci aggiunge quelle di un altro programma). */
val Casa.stelle: Stelle get() = StelleUniche.s
private object StelleUniche { val s = Stelle(Casa.dati).also { Stelle.attive = it }; val pc = Stelle(java.io.File(Casa.dati, "pc")) }
/**
 * le date sistemate a mano (una copia sola per tutta l'app, e quella che legge la [com.the151universe.storage.LeggeData]).
 * [DateVive.giro] sale a ogni cambio, anche arrivato dal telefono: le righe e il visore si ridisegnano.
 */
val Casa.date: com.the151universe.storage.RegistroDate get() = DateVive.r
object DateVive {
    var giro by androidx.compose.runtime.mutableStateOf(0)
    val r: com.the151universe.storage.RegistroDate by lazy {
        com.the151universe.storage.RegistroDate(Casa.dati).also {
            com.the151universe.storage.RegistroDate.attivo = it
            com.the151universe.storage.RegistroDate.cambiato = { try { giro++ } catch (_: Exception) {} }
        }
    }
    /** la data che una riga mostra = la LeggeData, senza aprire il file (registro > dentro già letta > nome >
     *  cartella > orologio). Prima era registro ?: orologio: la stessa foto diceva 14/12 in riga e 9/12 nel visore e
     *  (da #so09) nell'ordine. */
    fun mostrata(e: CloudEntry): Long {
        @Suppress("UNUSED_VARIABLE") val g = giro
        if (e.isDir) return e.mtime
        // un file del cloud ha il percorso relativo (il suo ref comincia ANCH'ESSO con «/», SftpDrive/WebDav.encPath):
        // prima il ref decideva e ogni foto del cloud passava per «file del PC» — la data letta dentro mai guardata, sul PC
        // la riga e Oldest andavano col solo orologio (l'ora del caricamento)
        if (!e.path.startsWith("/")) return com.the151universe.storage.CloudList.dataOrdine(Lista.casa, e)
        // file del PC: le chiavi del registro di prima, poi nome/cartella/orologio — sempre senza leggere dentro il file
        val utente = r.data(Chiavi.cloud(e.path)) ?: r.data(Chiavi.file(e.ref))
        // Media l'ha già letto dentro (e ordina con quello): la riga dice lo stesso giorno della sua posizione
        if (utente == null) Raccolta.momentoNoto(e.ref, e.size, e.mtime)?.let { return it }
        return com.the151universe.storage.LeggeData.elegge(utente, null, com.the151universe.storage.LeggeData.nome(e.name),
            com.the151universe.storage.LeggeData.cartella(e.path.trim('/').substringBeforeLast('/', "")), e.mtime)?.ms ?: e.mtime
    }
}
/** Le stelle sulle cose del PC: restano sul PC (come quelle del telefono restano sul telefono). */
val Casa.stellePc: Stelle get() = StelleUniche.pc

/** «About the cloud list» del telefono: com'è la lista del cloud fatta da questo PC. */
object InfoLista {
    fun testo(c: Collegamento): String {
        val m = try { com.the151universe.storage.CloudList.meta(Lista.casa, c.apri()) } catch (_: Exception) { null }
        if (m == null || !m.has("builtAt")) return "This PC hasn't made its list yet: it does it when the Cloud tab opens."
        return buildString {
            append("Made by this PC ").append(conOra(m.optLong("builtAt"))).append(".\n")
            append(Index.righeLista(m.optLong("media"), m.optLong("files"), m.optLong("dirs"))) // il numero di Whole library
            if (m.has("dupsAt")) append("\n").append(Index.gruppiDoppioni(m.optInt("dupGroups")).let { numero(it) + if (it == 1) " group" else " groups" }).append(" of duplicates")
                .append(if (m.optBoolean("dupExact")) " (checked by the cloud, exact)." else " (start and end compared).")
        }
    }
}
