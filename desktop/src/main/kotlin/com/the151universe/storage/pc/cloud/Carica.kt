package com.the151universe.storage.pc

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.the151universe.storage.CloudDrive
import com.the151universe.storage.Destinazioni
import com.the151universe.storage.ShotDate
import com.the151universe.storage.Tipi
import com.the151universe.storage.UploadResult
import com.the151universe.storage.mimePerNome
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Caricare dal PC al cloud, con le regole del telefono: foto e video nel mese di scatto ([ShotDate], la regola
 * del Sorter), gli altri file nei documenti da smistare, una cartella intera com'è; dentro una cartella del Cloud, lì.
 * Mai sopra un file: stesso nome e stessa dimensione = già lassù, saltato ([CloudDrive.upload]). Uno alla volta; la coda
 * sta in `uploads.json` nella casa del PC e riparte alla prossima apertura.
 */
object Carica {
    /** [dopo] = «Delete from this PC after upload» del telefono: arrivato (o già lassù), il file del PC va nel cestino del computer. */
    class Lavoro(val src: String, val dest: String, var stato: String = "wait", var nota: String = "", val dopo: Boolean = false)

    private val lock = Any()
    private val coda = ArrayList<Lavoro>()
    private val file get() = File(Casa.dati, "uploads.json")
    @Volatile private var fermo = false
    @Volatile private var acceso = false

    /** Cosa mostra la barra in fondo: null = niente in corso o da dire. */
    var riga by mutableStateOf<String?>(null)
        private set
    /** Cresce a ogni file arrivato: chi mostra una cartella del cloud la rilegge. */
    var arrivati by mutableStateOf(0)
        private set

    private fun salva() = synchronized(lock) {
        val a = JSONArray(); for (l in coda) if (l.stato == "wait" || l.stato == "run" || l.stato == "failed") a.put(JSONObject().put("src", l.src).put("dest", l.dest).put("stato", if (l.stato == "run") "wait" else l.stato).put("dopo", l.dopo))
        try { Casa.scriviAtomico(file, JSONObject().put("v", 1).put("jobs", a).toString()) } catch (_: Exception) {}
    }

    /** All'apertura: la coda rimasta dall'ultima volta riparte. */
    fun riprendi(drive: CloudDrive) {
        val vecchi = try { JSONObject(file.readText()).getJSONArray("jobs").let { a -> (0 until a.length()).map { a.getJSONObject(it) } } } catch (_: Exception) { emptyList() }
        if (vecchi.isEmpty()) return
        synchronized(lock) { for (o in vecchi) if (File(o.getString("src")).isFile) coda += Lavoro(o.getString("src"), o.getString("dest"), dopo = o.optBoolean("dopo")) }
        avvia(drive)
    }

    /**
     * Mette in coda [files] (file o cartelle del PC). [qui] = la cartella del cloud aperta adesso (tutto lì, le cartelle
     * con le loro sottocartelle); null = ognuno al suo posto. Legge il cloud e le date: fuori dal filo dello schermo.
     */
    fun aggiungi(drive: CloudDrive, files: List<File>, qui: String?, dopo: Boolean = false): Int {
        val (media, docs) = Destinazioni.per(drive)
        val nuovi = ArrayList<Lavoro>()
        for (f in files) {
            if (f.isDirectory) {
                val base = qui ?: docs
                f.walkTopDown().filter { it.isFile && !it.name.startsWith(".") }.forEach { x ->
                    val rel = x.parentFile.relativeTo(f.parentFile).path
                    nuovi += Lavoro(x.path, listOf(base.trim('/'), rel).filter { it.isNotEmpty() }.joinToString("/"), dopo = dopo)
                }
            } else if (f.isFile) {
                val dest = qui ?: if (Tipi.isMedia(f.name)) ShotDate.fill(media, ShotDate.of(f.path, f.name, mimePerNome(f.name), 0, f.lastModified())) else docs
                nuovi += Lavoro(f.path, dest.trim('/'), dopo = dopo)
            }
        }
        synchronized(lock) { coda += nuovi }
        salva(); avvia(drive)
        return nuovi.size
    }

    fun ferma() { fermo = true }

    /** Solo dopo che il cloud ha il file intero (Done/Skipped: provvisorio, misura, rinomina): nel cestino del computer, si recupera. */
    private fun cestinaDopo(f: File) { try { ProcessBuilder("gio", "trash", "--", f.path).redirectErrorStream(true).start().waitFor() } catch (_: Exception) {} }

    /** La lista dei caricamenti, come il foglio «Uploads» del telefono: (nome, stato, nota). */
    fun lavori(): List<Triple<String, String, String>> = synchronized(lock) { coda.map { Triple(File(it.src).name, it.stato, it.nota) } }
    /** «Try again»: i falliti tornano in coda e si riparte. */
    fun riprova(drive: CloudDrive) { synchronized(lock) { coda.filter { it.stato == "failed" }.forEach { it.stato = "wait"; it.nota = "" } }; salva(); avvia(drive) }
    /** «Clear»: via i falliti dalla lista. */
    fun pulisci() { synchronized(lock) { coda.removeAll { it.stato == "failed" } }; salva(); riga = null }
    fun inCorso() = acceso

    /**
     * Quanti file salgono (e scendono) insieme (cloud vera, 22 file 246 MB: uno alla volta 17,8 s; rclone a 4
     * 11,2 s). Il collegamento SFTP ne apre al più [com.the151universe.storage.SftpDrive.MAX_CHANNELS]: ne restano per
     * lo schermo (liste, anteprime, visore). WebDAV/SFTP: max 10 collegamenti per account.
     */
    const val INSIEME = 3

    private fun avvia(drive: CloudDrive) {
        synchronized(lock) { if (acceso) return; acceso = true; fermo = false }
        Thread({
            val fatti = java.util.concurrent.atomic.AtomicInteger(); val saltati = java.util.concurrent.atomic.AtomicInteger(); val falliti = java.util.concurrent.atomic.AtomicInteger()
            fun operaio() {
                while (!fermo) {
                    // il prossimo in attesa, preso sotto chiave: due operai mai sullo stesso file
                    val l = synchronized(lock) { coda.firstOrNull { it.stato == "wait" }?.also { it.stato = "run" } } ?: return
                    val f = File(l.src)
                    val tot = synchronized(lock) { coda.size }; val n = synchronized(lock) { coda.count { it.stato != "wait" } }
                    riga = "Uploading $n of $tot · ${f.name}"
                    val r = try {
                        val dir = drive.resolveDir(l.dest, create = true) ?: throw java.io.IOException("no folder ${l.dest}")
                        drive.upload(dir, f.name, f.length(), { f.inputStream() }, { b ->
                            if (f.length() > 0) riga = "Uploading $n of $tot · ${f.name} · ${b * 100 / f.length()}%"
                        }, { fermo }, f.lastModified())
                    } catch (x: Exception) { UploadResult.Failed(x.message ?: "failed", true) }
                    synchronized(lock) {
                        when (r) {
                            is UploadResult.Done -> { l.stato = "done"; fatti.incrementAndGet(); arrivati++ }
                            is UploadResult.Skipped -> { l.stato = "skipped"; saltati.incrementAndGet() }
                            is UploadResult.Failed -> { l.stato = "failed"; l.nota = r.message; falliti.incrementAndGet() }
                            UploadResult.Cancelled -> { l.stato = "wait"; return }
                        }
                    }
                    if (r is UploadResult.Done || r is UploadResult.Skipped) { Caricati.segna(f); if (l.dopo) cestinaDopo(f) }
                    salva()
                }
            }
            try {
                val operai = (1..INSIEME).map { Thread(::operaio, "carica-$it").apply { isDaemon = true; start() } }
                operai.forEach { it.join() }
            } finally {
                synchronized(lock) { coda.removeAll { it.stato == "done" || it.stato == "skipped" }; coda.filter { it.stato == "run" }.forEach { it.stato = "wait" }; acceso = false }
                salva()
                riga = listOfNotNull(
                    if (fatti.get() > 0) "Uploaded ${fatti.get()}" else null, if (saltati.get() > 0) "${saltati.get()} already in the cloud" else null,
                    if (falliti.get() > 0) "${falliti.get()} failed (they retry next time)" else null, if (fermo) "stopped" else null,
                ).joinToString(" · ").ifEmpty { null }
            }
        }, "carica").apply { isDaemon = true }.start()
    }

    /** Una cartella del cloud: dove vanno i file lasciati cadere dentro. null = alla radice o in una vista speciale. */
    fun qui(ref: String, percorso: String): String? = if (ref.startsWith("v:") || percorso.isBlank()) null else percorso.trim('/')
}

/**
 * Il cloud collegato, per chi lo usa fuori dal Cloud (This PC → «Upload to the cloud»). Lo accende il Cloud quando si
 * apre ([accesa]); se il Cloud non è mai stato aperto lo accende [accendi], allo stesso modo.
 */
object Nube {
    @Volatile var drive: CloudDrive? = null
    /** Come si apre il cloud collegato (null = nessuno); le prove ci mettono un cloud finto. */
    @Volatile var apri: () -> CloudDrive? = { Casa.cloud()?.apri() }

    /** L'accensione del Cloud: il cloud per chi lo usa fuori, e la coda dei caricamenti rimasta che riparte. */
    fun accesa(d: CloudDrive) { drive = d; Carica.riprendi(d) }

    /** Il cloud già acceso, o acceso adesso come fa il Cloud; null = nessun cloud collegato. Fuori dal filo dello schermo. */
    @Synchronized fun accendi(): CloudDrive? = drive ?: apri()?.also { accesa(it) }
}

/**
 * I file del PC già nel cloud, come `uploaded.json` del telefono («Already in the cloud», l'icona sulla foto): percorso,
 * misura e data al momento del caricamento; un file cambiato dopo non risulta più caricato.
 */
object Caricati {
    private val file get() = File(Casa.dati, "caricati.json")
    private var insieme: MutableSet<String>? = null
    private fun chiave(f: File) = "${f.path}|${f.length()}|${f.lastModified()}"
    private fun carica(): MutableSet<String> = insieme ?: (try { JSONObject(file.readText()).getJSONArray("k").let { a -> (0 until a.length()).map { a.getString(it) }.toMutableSet() } } catch (_: Exception) { HashSet() }).also { insieme = it }
    @Synchronized fun segna(f: File) { if (carica().add(chiave(f))) try { Casa.scriviAtomico(file, JSONObject().put("k", JSONArray(carica().toList())).toString()) } catch (_: Exception) {} }
    @Synchronized fun ha(f: File): Boolean = chiave(f) in carica()
}
