package com.the151universe.storage

import java.io.InputStream

/**
 * Il cloud, intercambiabile. l'utente collega la sua Storage cloud WebDAV/SFTP (WebDAV: va anche con Nextcloud e
 * ogni servizio WebDAV), un altro utente il suo Proton Drive, che non ha un'API pubblica e passa dall'app
 * ufficiale (vedi [Clouds.KIND_PROTON]).
 * Il resto dell'app parla SOLO con [CloudDrive]: chi sta dietro non conta.
 *
 * Riferimenti: una cartella o un file si indicano con un [CloudEntry.ref] opaco (per WebDAV il percorso). I percorsi «leggibili»
 * ("Camera/2026/10 2026") servono solo per scegliere dove caricare.
 */
data class CloudEntry(
    val ref: String,
    val name: String,
    val isDir: Boolean,
    val size: Long,
    val mtime: Long,
    val mime: String?,
    /** Percorso leggibile dalla radice ("Documents/To Sort/x.pdf"), per i messaggi e i segni «già caricato». */
    val path: String,
)

sealed class UploadResult {
    /** Arrivato e controllato (la dimensione sul cloud è quella del telefono). */
    data class Done(val finalName: String) : UploadResult()
    /** C'era già un file con lo stesso nome e la stessa dimensione: non si ricarica. */
    data class Skipped(val existingName: String) : UploadResult()
    data class Failed(val message: String, val retry: Boolean) : UploadResult()
    object Cancelled : UploadResult()
}

class CloudException(message: String, val retry: Boolean = true) : Exception(message)

/**
 * #cl12 — il cloud non si raggiunge: niente rete sul telefono, o l'indirizzo non si trova. Il segnale tipizzato che
 * [WebDav] (ogni richiesta, dal suo client) e [SftpDrive] (l'apertura del collegamento) alzano tutti e due: chi
 * mostra «You're offline» guarda QUESTO, mai le parole del messaggio (prima il telefono guardava «No connection…»,
 * che solo il WebDAV scriveva: sul cloud via SFTP lo stato offline non si riconosceva mai).
 * Resta una [java.io.IOException]: chi già prende gli errori di rete continua a prenderlo.
 */
class CloudOffline(cause: Throwable? = null) : java.io.IOException(TESTO, cause) {
    companion object {
        const val TESTO = "No connection: the cloud can't be reached."

        /** [e], o una sua causa, è un collegamento che non è nemmeno partito per colpa della rete. */
        fun senzaRete(e: Throwable): Boolean = generateSequence(e) { it.cause }.take(10).any { x ->
            x is CloudOffline || x is java.net.UnknownHostException || x is java.net.NoRouteToHostException ||
                (x is java.net.ConnectException && (x.message ?: "").lowercase().let { "unreachable" in it || "no route" in it })
        }

        /** [e] tradotta nel segnale se è un problema di rete, se no [e] com'è. */
        fun di(e: Throwable): Throwable = if (e !is CloudOffline && senzaRete(e)) CloudOffline(e) else e
    }
}

/**
 * Un gesto di questa app ha cambiato il cloud (rinomina, sposta, copia, cestino, carica): chi tiene una copia di una
 * cartella del cloud (il Sorter sul PC, #x9rm) lo guarda subito invece di aspettare il suo giro.
 */
object CambiCloud {
    @Volatile var giro = 0L; private set
    fun tocca() { synchronized(this) { giro++ } }
}

interface CloudDrive {
    /** Nome da mostrare: «WebDAV/SFTP · u123456-sub1», «Proton Drive». */
    val label: String
    val rootRef: String
    /** Elenca una cartella (cartelle prima, poi per nome). Lancia [CloudException] con un messaggio da mostrare. */
    fun list(dirRef: String, dirPath: String): List<CloudEntry>
    /** La cartella al percorso leggibile, creandola se [create]; null se non c'è (e non la si crea). */
    fun resolveDir(relPath: String, create: Boolean): String?
    /**
     * Carica un file: prima con un nome provvisorio nascosto, poi lo rinomina; mai sopra un file che
     * c'è già (stesso nome e stessa dimensione = già caricato; stessa dimensione no = « (1)»).
     * [mtime] = la data del file sul telefono: lassù il file la tiene, mai «oggi». 0 = non si sa.
     */
    fun upload(dirRef: String, name: String, size: Long, open: () -> InputStream, progress: (Long) -> Unit, cancelled: () -> Boolean, mtime: Long = 0): UploadResult
    /** Legge un file (tutto o un pezzo: [end] incluso, -1 = fino alla fine). */
    fun open(entry: CloudEntry, start: Long = 0, end: Long = -1): InputStream
    /** Per i video: un indirizzo (testo) da dare al lettore, con le intestazioni (null = prima si scarica). */
    fun streamUri(entry: CloudEntry): Pair<String, Map<String, String>>?
    /** Prova la connessione: null se va, altrimenti il messaggio da mostrare. */
    fun check(): String?
    /** Rinomina dentro la stessa cartella; mai sopra un nome che c'è (CloudException). Torna il ref nuovo. */
    fun rename(e: CloudEntry, newName: String): String
    /** Sposta o copia dentro il cloud, nella cartella [destDir] (percorso leggibile); nome libero se c'è già. */
    fun transfer(e: CloudEntry, destDir: String, copy: Boolean): String
    /**
     * Più voci nella stessa cartella [destDir] (Move/Copy di una selezione), [insieme] alla volta dove il cloud lo sa
     * fare. Una risposta per voce, nello stesso ordine: il ref nuovo o l'errore. Di base una per una con [transfer].
     */
    fun transferMany(items: List<CloudEntry>, destDir: String, copy: Boolean, insieme: Int = 1): List<Result<String>> =
        items.map { e -> try { Result.success(transfer(e, destDir, copy)) } catch (x: Exception) { Result.failure(x) } }
    /** Un file piccolo letto intero (gli indici di un altro programma); null se non c'è. */
    fun readSmall(relPath: String): ByteArray?
    /**
     * Tanti file piccoli in poche richieste (le 3503 schede del cestino, una per una, non arrivavano in 15 s).
     * Torna solo quelli letti (percorso → contenuto). Di base uno per uno con [readSmall].
     */
    /**
     * il file [nome] di OGNI sottocartella di [dir] in UNA richiesta (percorso dalla radice → contenuto), o null se
     * questo cloud non lo sa fare (o non ce n'è nessuno): allora [list] + [readMany].
     */
    fun readDentro(dir: String, nome: String): Map<String, ByteArray>? = null
    fun readMany(relPaths: List<String>): Map<String, ByteArray> =
        relPaths.mapNotNull { p -> try { readSmall(p)?.let { p to it } } catch (_: Exception) { null } }.toMap()
    /**
     * tanti file piccoli INTERI (fino a [maxOgni] byte l'uno)
     * in una richiesta sola — le anteprime di una cartella intera in un'andata e ritorno invece di una a file. Torna solo
     * quelli letti; la rete che cade è un'eccezione (chi chiama riprova). Di base come [readMany].
     */
    fun readManyInteri(relPaths: List<String>, maxOgni: Int): Map<String, ByteArray> = readMany(relPaths)
    /**
     * #tq8m il contenuto di OGNI sottocartella di [relDir] (un livello) in una richiesta: aperta una cartella, entrare in
     * una sua sottocartella è subito, anche su 4G la prima volta. null = questo cloud non lo sa fare, o troppo grande.
     */
    fun listFigli(relDir: String, maxBytes: Int): TreeListing? = null
    /** Scrive un file piccolo (la scheda di un elemento nel cestino dell'app). */
    fun putSmall(relPath: String, bytes: ByteArray)
    /** Sposta [e] nella cartella [destDir] col nome [name] (mai sopra: CloudException se c'è già). */
    fun moveTo(e: CloudEntry, destDir: String, name: String)
    /** Cancella davvero un percorso (solo per svuotare il cestino dell'app). */
    fun deletePath(relPath: String, isDir: Boolean)
    /** Dimensione e data vere di un file (le voci degli indici di un altro programma non le hanno); null se non c'è. */
    fun info(ref: String): CloudEntry? = null
    /** true se [info] risponde davvero (null = il file non c'è); false = non lo sa, null non vuol dire niente. */
    val knowsInfo: Boolean get() = false
    /**
     * Tutto l'albero sotto [relRoot] in UNA richiesta (cartelle e file, nascosti esclusi), o null se questo cloud non
     * lo sa fare: allora si cammina cartella per cartella con [list]. [complete] = false se il server ha saltato qualcosa.
     */
    fun listAll(relRoot: String): TreeListing? = null
    /** Come [listAll] ma con un tetto alla risposta (l'albero di Camera è ~25 MB e sul telefono finiva la memoria);
     *  oltre il tetto [TroppoGrande]. Un cloud che non sa fare il tetto risponde come [listAll]. */
    fun listAll(relRoot: String, maxBytes: Int): TreeListing? = listAll(relRoot)
    /** L'impronta md5 calcolata DAL SERVER (niente download), percorso → md5; null se questo cloud non la dà. */
    fun md5(relPaths: List<String>): Map<String, String>? = null
    /**
     * Mette a un file del cloud la data [mtime] (ms), senza toccarne il contenuto (le date del Sorter, #uf30).
     * false = questo cloud non lo sa fare; errore di rete = eccezione.
     */
    fun setMtime(ref: String, mtime: Long): Boolean = false
    /** #88nd lo spazio del cloud intero, chiesto a lui; null = questo cloud non lo sa dire. */
    fun uso(): Spazio.Uso? = null
    /** #88nd lo spazio di ogni sottocartella di [relDir] (nome → [Spazio.Peso]), misurato dal cloud; null = non lo sa dire.
     *  [prima] = l'ultima misura, per cominciare prima e dalle più lente. */
    fun pesi(relDir: String, prima: Map<String, Spazio.Peso> = emptyMap()): Map<String, Spazio.Peso>? = null
}

class TreeListing(val entries: List<CloudEntry>, val complete: Boolean)

/** L'albero chiesto supera il tetto: si rinuncia (nessun giro cartella per cartella al posto suo). */
class TroppoGrande : java.io.IOException("answer too big")

/** Un nome libero accanto a quelli che ci sono: «foto.jpg» → «foto (1).jpg» (come il Sorter, nome_libero). */
/** Spostamenti (solo rinomine lassù, nessun dato che viaggia) fatti insieme in una selezione: [CloudDrive.transferMany]. */
const val SPOSTA_INSIEME = 6
/** Copie dentro il cloud insieme (ognuna legge e riscrive il file: come i caricamenti). */
const val COPIA_INSIEME = 3

fun freeName(name: String, taken: (String) -> Boolean): String {
    if (!taken(name)) return name
    val dot = name.lastIndexOf('.').takeIf { it > 0 } ?: name.length
    val base = name.substring(0, dot)
    val ext = name.substring(dot)
    var i = 1
    while (true) {
        val n = "$base ($i)$ext"
        if (!taken(n)) return n
        i++
    }
}

