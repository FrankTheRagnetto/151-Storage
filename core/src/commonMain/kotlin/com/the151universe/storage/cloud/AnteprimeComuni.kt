package com.the151universe.storage

import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/**
 * Le anteprime del cloud condivise fra gli apparecchi (punto 4: «una miniatura fatta da un
 * apparecchio serve a tutti gli altri, così nessuno la rifà dal cloud»). Una regola sola, per telefono e PC:
 *  - lassù in [radice] (`.151-thumbs`), un cassetto per i primi due caratteri del nome: `.151-thumbs/ab/<nome>.jpg`;
 *  - [nome] = sha1 di «percorso|peso|data» (24 caratteri): il file cambiato lassù ha un nome nuovo, niente date da
 *    confrontare; JPEG col lato lungo [LATO];
 *  - chi la cerca legge l'elenco del cassetto UNA volta per apertura dell'app (non una domanda a file);
 *  - chi la fa la carica dopo, mai sopra una che c'è già; una rotta (che non si decodifica) la si ignora e si rifà.
 * Il cloud resta generico: la cartella è dell'app come il cestino `.trash` (Trashes.kt), non dell'utente.
 */
object AnteprimeComuni {
    const val LATO = 512
    /** Dove stanno lassù. Le prove la spostano in una cartella di prova (mai sulla radice delil cloud). */
    @Volatile var radice = ".151-thumbs"

    fun nome(e: CloudEntry): String = MessageDigest.getInstance("SHA-1")
        .digest("${e.path.trim('/')}|${e.size}|${e.mtime}".toByteArray()).joinToString("") { "%02x".format(it) }.take(24)

    fun cassetto(nome: String) = "$radice/${nome.take(2)}"
    fun percorso(nome: String) = "${cassetto(nome)}/$nome.jpg"

    /** Cassetto → nomi già lassù (letti una volta per apertura; ci si aggiungono quelli caricati da qui). */
    private val elenchi = ConcurrentHashMap<String, MutableSet<String>>()

    /** Le anteprime di questo cloud non si cercano più (un'altra radice, un altro cloud): si rilegge tutto. */
    fun dimentica() = elenchi.clear()

    private fun elenco(drive: CloudDrive, cassetto: String): MutableSet<String> = elenchi.getOrPut(cassetto) {
        val s: MutableSet<String> = ConcurrentHashMap.newKeySet()
        try {
            drive.resolveDir(cassetto, false)?.let { ref -> drive.list(ref, cassetto).forEach { if (!it.isDir) s += it.name.removeSuffix(".jpg") } }
        } catch (_: Exception) { /* senza rete o senza cassetto: si fa come prima */ }
        s
    }

    /**
     * I byte dell'anteprima lassù, o null (non c'è, o non si legge). Non scarica mai il file vero. [diretta] (lo schermo,
     * #tq8m): si chiede il file e basta, senza leggere prima l'elenco del suo cassetto (~700 nomi l'uno: su 4G 15
     * copertine = fino a 15 cassetti letti prima di vederne una); il giro di tutto il cloud usa l'elenco (una lettura
     * per cassetto vale per migliaia di file).
     */
    fun prendi(drive: CloudDrive, e: CloudEntry, diretta: Boolean = false): ByteArray? {
        if (e.isDir) return null
        val n = nome(e)
        val noto = if (diretta) elenchi[cassetto(n)] else elenco(drive, cassetto(n))
        if (noto != null && n !in noto) return null
        return try { drive.readSmall(percorso(n))?.takeIf { it.size > 100 && jpeg(it) } } catch (_: Exception) { null }
    }

    /** Un'anteprima condivisa sta sotto questo peso (512 px JPEG: 20-150 KB): oltre, non è una delle nostre. */
    const val MAX_BYTE = 1 shl 20

    /**
     * #tq8m le anteprime lassù di tante voci in UNA richiesta ([CloudDrive.readManyInteri]): una cartella di copertine su
     * 4G = un'andata e ritorno, non quindici. Solo quelle intere (JPEG chiuso). La rete che cade = eccezione.
     */
    fun prendiTante(drive: CloudDrive, voci: List<CloudEntry>): Map<CloudEntry, ByteArray> {
        val per = voci.filter { !it.isDir }.associateBy { percorso(nome(it)) }
        if (per.isEmpty()) return emptyMap()
        val out = HashMap<CloudEntry, ByteArray>()
        for ((p, b) in drive.readManyInteri(per.keys.toList(), MAX_BYTE)) per[p]?.takeIf { b.size > 100 && jpeg(b) }?.let { out[it] = b }
        return out
    }

    /** Carica [jpg] lassù se non c'è già (mai sopra). Torna true se l'ha caricata adesso. */
    fun metti(drive: CloudDrive, e: CloudEntry, jpg: ByteArray): Boolean {
        if (e.isDir || jpg.size < 100 || !jpeg(jpg)) return false
        val n = nome(e)
        val l = elenco(drive, cassetto(n))
        if (n in l) return false
        return try { drive.putSmall(percorso(n), jpg); l += n; true } catch (_: Exception) { false }
    }

    /** Una rotta trovata lassù (non si decodifica sul telefono o sul PC): la si rifà e la si ricarica. */
    fun rotta(e: CloudEntry) { val n = nome(e); elenchi[cassetto(n)]?.remove(n) }

    /**
     * Ciò che chi fa l'anteprima ha letto dal file (la data di scatto «AAAA-MM-GG…» di [CloudList.note], la durata
     * del video in ms) viaggia DENTRO l'anteprima, in un commento JPEG («151;data=…;durata=…»): chi la prende lassù
     * sa le stesse cose senza aprire il file (durate in griglia, Oggi e A caso).
     */
    fun conNote(jpg: ByteArray, data: String?, durataMs: Long?): ByteArray {
        if (!jpeg(jpg) || (data == null && durataMs == null)) return jpg
        val t = buildString { append("151"); data?.let { append(";data=").append(it.replace(";", "")) }; durataMs?.let { append(";durata=").append(it) } }.toByteArray()
        if (t.size > 60_000) return jpg
        val len = t.size + 2
        return byteArrayOf(jpg[0], jpg[1], 0xFF.toByte(), 0xFE.toByte(), (len shr 8).toByte(), (len and 0xFF).toByte()) + t + jpg.copyOfRange(2, jpg.size)
    }

    /** (data, durata) dal commento «151;…» di [conNote]; null dove non c'è. */
    fun note(jpg: ByteArray): Pair<String?, Long?> {
        var i = 2
        while (i + 4 <= jpg.size && jpg[i] == 0xFF.toByte()) {
            val m = jpg[i + 1].toInt() and 0xFF
            if (m == 0xDA || m == 0xD9) break
            val len = ((jpg[i + 2].toInt() and 0xFF) shl 8) or (jpg[i + 3].toInt() and 0xFF)
            if (len < 2 || i + 2 + len > jpg.size) break
            if (m == 0xFE) {
                val s = String(jpg, i + 4, len - 2)
                if (s.startsWith("151")) {
                    val kv = s.split(';').drop(1).associate { it.substringBefore('=') to it.substringAfter('=', "") }
                    return kv["data"] to kv["durata"]?.toLongOrNull()
                }
            }
            i += 2 + len
        }
        return null to null
    }

    /** I primi byte di un JPEG (FF D8) e gli ultimi (FF D9): un file caricato a metà non passa. */
    fun jpeg(b: ByteArray) = b.size > 4 && b[0] == 0xFF.toByte() && b[1] == 0xD8.toByte() &&
        b[b.size - 2] == 0xFF.toByte() && b[b.size - 1] == 0xD9.toByte()
}
