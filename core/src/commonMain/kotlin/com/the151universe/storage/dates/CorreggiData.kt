package com.the151universe.storage

import java.io.File

/**
 * #so05 — Il gesto «Fix date» di ogni vista, una strada sola per PC e telefono (decisione di, Council 117 §0.1):
 *  - un file del CLOUD: la data va nel [RegistroDate] e sale SUBITO nel cloud (niente FINISHED), più l'orologio del file
 *    lassù (`setMtime`, dove il cloud lo sa fare) così anche l'elenco delle cartelle e gli strumenti fuori dall'app la vedono.
 *    Mai un byte del file del cloud (regola della scheda: mai sopra un file del cloud).
 *  - un file sull'APPARECCHIO: dentro la foto se si può senza toccare un pixel ([ExifData]); sempre il registro (è il
 *    testimone che vince e il giornale per annullare) e l'orologio del file.
 * Ogni gesto si annulla ([annullaCloud], [annullaLocale]).
 */
object CorreggiData {
    class Esito(val ok: Boolean, val messaggio: String, val dentro: Boolean = false, val nelCloud: Boolean = false)

    fun chiaveCloud(path: String) = Chiavi.cloud(path)

    fun cloud(drive: CloudDrive, reg: RegistroDate, e: CloudEntry, ms: Long, prima: Long?): Esito {
        if (!LeggeData.buona(ms)) return Esito(false, "That date can't be right (before 1995 or in the future).")
        // l'orologio di prima nel giornale: l'undo lo rimette uguale (non la data che si mostrava)
        val extra = if (e.mtime > 0) mapOf<String, Any>("orologioPrima" to e.mtime) else null
        if (!reg.metti(chiaveCloud(e.path), ms, prima, extra = extra)) return Esito(false, "The date list on this device could not be written: nothing changed.")
        return dopoCloud(drive, reg, e, ms, "Date fixed")
    }

    fun annullaCloud(drive: CloudDrive, reg: RegistroDate, e: CloudEntry, mostrata: Long?): Esito {
        val r = reg.annulla(chiaveCloud(e.path)) ?: return Esito(false, "Nothing to undo here.")
        // l'orologio lassù torna com'era prima del gesto (o la data scelta prima, se ce n'era una)
        val torna = reg.data(chiaveCloud(e.path)) ?: r.optLong("orologioPrima", 0L).takeIf { it > 0 } ?: if (r.isNull("mostrata")) mostrata else r.getLong("mostrata")
        return dopoCloud(drive, reg, e, torna, "Date put back")
    }

    /**
     * «Fix dates» di una cartella intera. Ogni file la sua data
     * ([ms] di quel file) nel registro, poi UN solo viaggio del registro nel cloud e l'orologio lassù di ognuno. Prima il
     * giornale di tutti (il registro), poi il cloud: un file che manca a metà non lascia gli altri senza undo.
     * Ritorna quante sono andate e la frase da mostrare.
     */
    fun cloudTutte(drive: CloudDrive, reg: RegistroDate, voci: List<Triple<CloudEntry, Long, Long?>>,
                   /** #dt06 «It belongs here»: la data resta la loro, e stanno bene nella cartella dove sono. */
                   qui: Boolean = false, chi: String? = null): Pair<Int, String> {
        val messe = voci.filter { (e, ms, prima) ->
            val extra = HashMap<String, Any>(); if (e.mtime > 0) extra["orologioPrima"] = e.mtime; chi?.let { extra["chi"] = it }
            LeggeData.buona(ms) && reg.metti(chiaveCloud(e.path), ms, prima, extra = extra, qui = qui)
        }
        if (messe.isEmpty()) return 0 to "Nothing changed: the date list on this device could not be written."
        try { reg.allinea(drive) } catch (_: Exception) {}
        for ((e, ms, _) in messe) try { drive.setMtime(e.ref, ms) } catch (_: Exception) {}
        CambiCloud.tocca()
        val n = messe.size
        val chi = if (n == 1) "1 date" else "$n dates"
        return n to (if (reg.inviato == true) "$chi fixed — on every device now" else "$chi fixed here — they go to the cloud as soon as it's reachable")
    }

    /** L'undo di [cloudTutte]: ogni file torna com'era (registro e orologio lassù), un viaggio solo del registro. */
    fun annullaCloudTutte(drive: CloudDrive, reg: RegistroDate, voci: List<CloudEntry>,
                          /** #rd13 la riga del giornale di ognuna (con «dopo», la data che aveva): per il Redo. */
                          rifai: MutableList<Pair<CloudEntry, org.json.JSONObject>>? = null): Pair<Int, String> {
        val tornate = voci.mapNotNull { e ->
            val r = reg.annulla(chiaveCloud(e.path)) ?: return@mapNotNull null
            rifai?.add(e to r)
            e to (reg.data(chiaveCloud(e.path)) ?: r.optLong("orologioPrima", 0L).takeIf { it > 0 } ?: if (r.isNull("mostrata")) null else r.getLong("mostrata"))
        }
        if (tornate.isEmpty()) return 0 to "Nothing to undo here."
        try { reg.allinea(drive) } catch (_: Exception) {}
        for ((e, t) in tornate) if (t != null) try { drive.setMtime(e.ref, t) } catch (_: Exception) {}
        CambiCloud.tocca()
        return tornate.size to (if (tornate.size == 1) "1 date put back" else "${tornate.size} dates put back")
    }

    private fun dopoCloud(drive: CloudDrive, reg: RegistroDate, e: CloudEntry, orologio: Long?, fatto: String): Esito {
        try { reg.allinea(drive) } catch (_: Exception) {}
        val su = reg.inviato == true
        val ora = orologio != null && try { drive.setMtime(e.ref, orologio) } catch (_: Exception) { false }
        CambiCloud.tocca()
        return Esito(true, when {
            su -> "$fatto — on every device now"
            else -> "$fatto here — it goes to the cloud as soon as it's reachable"
        } + if (!ora && su) " (this cloud keeps its own file date)" else "", nelCloud = su)
    }

    /** Un file sull'apparecchio (o la copia sul PC di un file del cloud, chiave «cloud:…»: la manda su chi la possiede). */
    fun locale(f: File, ms: Long, prima: Long?, reg: RegistroDate): Esito {
        if (!LeggeData.buona(ms)) return Esito(false, "That date can't be right (before 1995 or in the future).")
        if (!f.isFile) return Esito(false, "The file is not there any more.")
        val k = LeggeData.chiaveDi(f)
        val dentroPrima = if (ExifData.puo(f.name)) LeggeData.exif(f) else null
        // il giornale prima di tutto (anche la data che c'era dentro, per rimetterla con l'undo)
        val extra = HashMap<String, Any>().apply { put("orologioPrima", f.lastModified()); dentroPrima?.let { put("dentroPrima", it) } }
        if (!reg.metti(k, ms, prima, extra = extra)) return Esito(false, "The date list on this device could not be written: nothing changed.")
        // la copia di un file del cloud resta identica a quella lassù: dentro non si scrive (la manderebbe su sopra l'originale)
        val dentro = !k.startsWith(Chiavi.CLOUD) && ExifData.riscrivi(f, ms)
        f.setLastModified(ms)
        return Esito(true, if (dentro) "Date fixed — written inside the photo" else "Date fixed", dentro = dentro)
    }

    fun annullaLocale(f: File, mostrata: Long?, reg: RegistroDate): Esito {
        val k = LeggeData.chiaveDi(f)
        val r = reg.annulla(k) ?: return Esito(false, "Nothing to undo here.")
        if (r.has("dentroPrima") && !k.startsWith(Chiavi.CLOUD)) ExifData.riscrivi(f, r.getLong("dentroPrima"))
        val torna = reg.data(k) ?: r.optLong("orologioPrima", 0L).takeIf { it > 0 } ?: if (r.isNull("mostrata")) mostrata else r.getLong("mostrata")
        torna?.let { f.setLastModified(it) }
        return Esito(true, "Date put back")
    }
}
