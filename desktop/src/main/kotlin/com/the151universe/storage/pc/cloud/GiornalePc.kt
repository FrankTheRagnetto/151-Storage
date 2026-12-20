package com.the151universe.storage.pc

import com.the151universe.storage.CloudDrive
import com.the151universe.storage.CloudEntry
import com.the151universe.storage.CloudList
import com.the151universe.storage.CorreggiData
import com.the151universe.storage.CloudState
import com.the151universe.storage.Giornale
import com.the151universe.storage.Giudizio
import com.the151universe.storage.Index
import com.the151universe.storage.LeggeData

/**
 * #8uqu sul PC: il file dei giorni di scatto (`.151-storage-days.json`) lo scrive il PC, rifatto dalle fonti quando la
 * lista è pronta e poi, dopo un gesto (giudicata, data sistemata, cestinata, spostata, anche dal telefono), entro ~25 s,
 * sempre fuori dal filo dello schermo. Con lo stesso giro sale il giornale di questo PC ([Giornale.sali]).
 */
object GiornalePc {
    private const val OGNI_MS = 25_000L
    @Volatile private var firma = Long.MIN_VALUE
    @Volatile private var dove: CloudDrive? = null
    @Volatile private var acceso = false

    /** Cosa cambia il file dei giorni: visti, stelle, date (registro e lista), spostati e cestinati. */
    private fun firmaOra(): Long = Giudice.versione() * 31 + CloudState.version * 1_000_003L + Index.firmaGiorni() * 7_919L

    /**
     * Il conto di adesso (null se la lista non c'è). lo stesso numero della barra di Camera, perché sono le
     * stesse voci ([Giudice.memo], albero vivo) con la stessa regola ([Giudizio.contata]) e lo stesso «giudicata»; il
     * giorno di ognuna è la legge della data ([CloudList.eletta]). Prima veniva dalla lista per giorno (22 000: senza
     * RAW né MTS, né ciò che è arrivato dopo la lista) contro i 22 484 della barra. Senza Camera (un cloud qualunque) o
     * albero troppo grande: la lista, con tutte le foto e i video che conosce ([Index.mediaVivi]).
     */
    fun conto(drive: CloudDrive? = dove): Giornale.Giorni? {
        if (!Index.available) return null
        val g = { k: String -> Giudice.visti.ha(k) || Casa.stelle.ha(k) }
        drive?.let { alberoCamera(it) }?.let { voci ->
            val contate = voci.filter(Giudizio::contata)
            val giudicate = contate.filter(Giudice::giudicata).mapTo(HashSet()) { CorreggiData.chiaveCloud(it.path) }
            return Giornale.giorni(contate.map { e ->
                CorreggiData.chiaveCloud(e.path) to (CloudList.eletta(Lista.casa, e)?.let { LeggeData.giorno(it.ms) } ?: "") }) { it in giudicate }
        }
        val tutte = CloudList.kids(Lista.casa)?.let { Index.mediaVivi(it) } ?: emptyList()
        return Giornale.giorni(Index.giorniScatto() + tutte, g)
    }

    /** L'albero intero di Camera come lo legge la barra (stessa memoria, nessuna seconda lettura), o null. */
    private fun alberoCamera(drive: CloudDrive): List<CloudEntry>? {
        val p = Index.prefix + "Camera"
        val ref = try { drive.resolveDir(p, false) } catch (_: Exception) { null } ?: return null
        Giudice.usa(drive)
        var intero = true
        val voci = Giudice.memo.albero(p, { Giudizio.leggiAlbero(drive, ref, p, Giudice.TETTO_CARTELLE, Giudice.TETTO_BYTE)?.filter { !it.name.startsWith(".") } },
            { intero = false; drive.list(ref, p).filter { !it.name.startsWith(".") } })
        // l'elenco diretto (albero troppo grande) di Camera ha solo cartelle: niente foto = si conta dalla lista
        return voci.takeIf { intero && it.any(Giudizio::contata) }
    }

    /** Un giro: sale il giornale; se qualcosa è cambiato rifà i giorni e li scrive (solo se diversi da lassù). */
    fun giro(drive: CloudDrive, forza: Boolean = false): Giornale.Giorni? {
        try { Giornale.attivo?.sali(drive) } catch (_: Exception) {}
        val f = firmaOra()
        if (!forza && f == firma) return null
        val g = conto(drive) ?: return null
        Giornale.pubblicaGiorni(drive, "pc", g)
        firma = f
        return g
    }

    /** Dalla finestra: [drive] è il cloud aperto; un filo solo, per tutta l'accensione, ogni [OGNI_MS]. */
    @Synchronized fun usa(drive: CloudDrive) {
        dove = drive
        if (acceso) return
        acceso = true
        Thread {
            while (true) {
                try { Thread.sleep(OGNI_MS) } catch (_: InterruptedException) { break }
                dove?.let { d -> try { giro(d) } catch (x: Exception) { System.err.println("giornale: ${x.message}") } }
            }
        }.apply { isDaemon = true; name = "151-giornale"; priority = Thread.MIN_PRIORITY }.start()
    }
}
