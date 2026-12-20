package com.the151universe.storage.sort

import java.io.File
import java.time.LocalDate

/**
 * «Pull from the phone» del Sorter (blocco telefono di `sorter.py`, portato il 30/11 su ordine dell'utente: «Bring phone
 * import into Storage, then delete the old Sorter»): stesse sorgenti, stessi salti, stesse tre cartelle, stessa legge.
 *  - si guarda tutto PRIMA di copiare (la barra sa dove va); lo stesso nome in due posti → « (2)», mai sopra;
 *  - un file già arrivato si salta: staccato il cavo a metà, si rilancia e riprende;
 *  - si copia su «nome.part», poi codice d'uscita E misura > 0, solo allora il nome vero (un troncato col nome buono
 *    verrebbe saltato per sempre); quello che non arriva si dice, per primo;
 *  - le date NON si toccano da sole: [Scarico.daDatare] e poi [sistemaData] solo col sì, giornale scritto prima;
 *  - dal telefono non si cancella niente (sorter.md, «Regole»).
 * Come si parla col telefono è di chi lo usa ([Mtp]): sul PC kioclient, domani altro.
 */
object Telefono {
    const val FOTO = "footage"; const val VOCE = "recordings"; const val CARTE = "documents"
    val NOMI = linkedMapOf(FOTO to "Phone Camera Extraction %s", VOCE to "Phone Recordings %s", CARTE to "Phone Documents %s")
    private val MESI = com.the151universe.storage.Scritte.MESI
    const val PARTE = ".part"

    private const val WA = "Android/media/com.whatsapp/WhatsApp/Media"
    private const val WA_BIZ = "Android/media/com.whatsapp.w4b/WhatsApp Business/Media"
    private val MEDIA = Smista.FOTO + Smista.VIDEO
    private val TUTTO = MEDIA + Smista.AUDIO + Smista.DOC
    /** Da dove si pesca e cosa si accetta (la musica in Music/ e Ringtones/ non si guarda proprio). */
    val SORGENTI: List<Pair<String, Set<String>>> = listOf(
        "DCIM" to MEDIA, "Pictures" to MEDIA, "Movies" to MEDIA, "Recordings" to Smista.AUDIO,
        "Documents" to Smista.DOC, "Download" to TUTTO, WA to TUTTO, WA_BIZ to TUTTO)
    /** Pezzi di nome da non guardare: figurine di WhatsApp, cache, e gli specchi di roba che sul PC c'è già. */
    private val SALTA = listOf("sticker", "animated gif", "wallpaper", "profile photo", "thumbnail", "statuses", ".trashed", "/cache")

    fun daSaltare(nome: String): Boolean = nome.lowercase().let { n -> SALTA.any { it in n } || n == "cache" }

    fun doveVa(nome: String): String? = when (Smista.ext(nome)) {
        in MEDIA -> FOTO; in Smista.AUDIO -> VOCE; in Smista.DOC -> CARTE; else -> null
    }

    /** Le tre cartelle col giorno dello scarico (mesi in inglese a mano: «24 August 2026», come quelle già sul Desktop). */
    fun cartelle(base: File, giorno: LocalDate = LocalDate.now()): Map<String, File> {
        val g = "%02d %s %d".format(giorno.dayOfMonth, MESI[giorno.monthValue - 1], giorno.year)
        return NOMI.mapValues { File(base, it.value.format(g)) }
    }

    /** Foto o video con la data del file a più di 60 s dallo scatto (solo loro: un PDF non ha uno «scatto»). */
    fun dataStorta(f: File): Boolean {
        if (Smista.famiglia(f.name) != Famiglia.FOTO && Smista.famiglia(f.name) != Famiglia.VIDEO) return false
        val vera = Date.scatto(f)
        return vera > 0 && Math.abs(f.lastModified() - vera) > 60_000
    }

    /** La data dello scatto sul file: riga nel giornale della cartella PRIMA; giornale non scritto = niente toccato. */
    fun sistemaData(f: File, cartella: File): Boolean {
        if (!f.exists() || !dataStorta(f)) return false
        val prima = f.lastModified(); val vera = Date.scatto(f)
        val riga = Giornale.riga(f, prima, vera, Date.fonte(f, vera), "telefono", "").also { it.remove("giro") }
        if (!Giornale(cartella).aggiungi(listOf(riga))) return false
        return f.setLastModified(vera).also { Date.dimentica(f) }
    }
}

/** Il telefono attaccato col cavo. [ls] = nomi (vuota se non si legge); [copia] = true se il comando dice riuscito. */
interface Mtp {
    /** (indirizzo della memoria interna, nome del telefono), o null se non si vede (cavo, schermo bloccato, «solo carica»). */
    fun trova(): Pair<String, String>?
    fun ls(url: String): List<String>
    fun copia(url: String, dest: File): Boolean
}

/** Uno scarico, in un filo suo. [avanti] (fatti, totali, cosa), [parla] una riga del resoconto. */
class Scarico(private val mtp: Mtp, val dests: Map<String, File>,
              private val avanti: (Int, Int, String) -> Unit = { _, _, _ -> }, private val parla: (String) -> Unit = {}) {
    @Volatile var fermo = false
    var presi = 0; private set
    var saltati = 0; private set
    val falliti = mutableListOf<String>()
    val daDatare = mutableListOf<Pair<File, File>>()
    val usate = linkedSetOf<File>()
    var errore = ""; private set

    private fun cammina(url: String, exts: Set<String>, prof: Int = 0): List<Pair<String, String>> {
        if (prof > 4) return emptyList()
        val out = mutableListOf<Pair<String, String>>()
        for (nome in mtp.ls(url)) {
            if (fermo) return out
            if (Telefono.daSaltare(nome)) continue
            val figlio = "$url/$nome"; val ext = Smista.ext(nome)
            if (ext in exts) out += figlio to nome
            else if (ext.isEmpty()) out += cammina(figlio, exts, prof + 1)   // senza estensione: quasi certo una cartella
        }
        return out
    }

    fun lavora() {
        val (radice, nomeTel) = mtp.trova() ?: run {
            errore = "I cannot see the phone.\n\nPlug it in with the cable, unlock the screen, and on the phone choose «File transfer» (not «Charging only»)."
            return
        }
        parla("Found: $nomeTel")
        val elenco = mutableListOf<Triple<String, String, String>>()
        val visti = HashSet<Pair<String, String>>()
        for ((cartella, exts) in Telefono.SORGENTI) {
            if (fermo) break
            val corta = cartella.substringAfterLast('/')
            avanti(0, 0, "looking inside $corta…")
            var nuovi = 0
            for ((url, nome) in cammina("$radice/$cartella", exts)) {
                val dove = Telefono.doveVa(nome) ?: continue
                val gambo = nome.substringBeforeLast('.', nome); val coda = if ('.' in nome) "." + nome.substringAfterLast('.') else ""
                var finale = nome; var n = 1
                while ((dove to finale) in visti) { n++; finale = "$gambo ($n)$coda" }
                visti += dove to finale; elenco += Triple(url, finale, dove); nuovi++
            }
            if (nuovi > 0) parla("$corta: $nuovi file")
        }
        if (fermo) return
        if (elenco.isEmpty()) {
            errore = "The phone is connected, but there are no photos, videos, voice recordings or documents left on it.\n\nNothing to pull: it has already been emptied."
            return
        }
        for ((i, t) in elenco.withIndex()) {
            if (fermo) break
            val (url, nome, dove) = t
            avanti(i + 1, elenco.size, nome)
            val dest = dests.getValue(dove); val arrivo = File(dest, nome)
            if (arrivo.exists()) { saltati++; usate += dest; continue }
            if (!dest.isDirectory && !dest.mkdirs()) { falliti += nome; continue }
            val parziale = File(dest, nome + Telefono.PARTE)
            parziale.delete()   // un relitto di un giro interrotto prima
            val ok = try { mtp.copia(url, parziale) } catch (_: Exception) { false }
            if (!ok || !parziale.isFile || parziale.length() <= 0) { parziale.delete(); falliti += nome; continue }
            val finale = if (!arrivo.exists()) arrivo else Smista.nomeLibero(dest, nome)
            if (!parziale.renameTo(finale)) { parziale.delete(); falliti += nome; continue }
            presi++; usate += dest
            if (Telefono.dataStorta(finale)) daDatare += finale to dest
        }
        pulisciVuote()
    }

    /** Via le cartelle nate e rimaste vuote; un «.part» rimasto non conta come contenuto. */
    fun pulisciVuote() {
        for (d in dests.values) {
            if (!d.isDirectory) continue
            d.listFiles()?.filter { it.isFile && it.name.endsWith(Telefono.PARTE) }?.forEach { it.delete() }
            if (d.list()?.isEmpty() == true) d.delete()
        }
    }

    /** Quanti file veri (non «.part») in una cartella d'arrivo. */
    fun quanti(d: File): Int = d.listFiles()?.count { !it.name.endsWith(Telefono.PARTE) } ?: 0
}
