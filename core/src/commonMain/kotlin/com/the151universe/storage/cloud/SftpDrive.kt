package com.the151universe.storage

import com.jcraft.jsch.ChannelSftp
import com.jcraft.jsch.JSch
import com.jcraft.jsch.Session
import com.jcraft.jsch.SftpATTRS
import com.jcraft.jsch.SftpException
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.util.Locale
import java.util.concurrent.LinkedBlockingQueue

/**
 * Un cloud SFTP (SSH) con una chiave. Nessuna password. La chiave è SOLO del telefono (una riga in
 * `.ssh/authorized_keys` del server): toglierla lì = telefono fuori, gli altri apparecchi no.
 *
 * Un collegamento solo (una Session) e dentro più «canali» SFTP insieme: per un server che limita i collegamenti
 * contemporanei è UN collegamento solo. I riferimenti sono quelli di [WebDav] (`WebDav.encPath`), così tutto il resto
 * dell'app (indici, preferiti, anteprime per percorso) non cambia. [base] = cartella di partenza ("" = la radice).
 */
class SftpDrive(
    private val host: String, private val port: Int, private val user: String, private val base: String,
    private val keyPem: String, private val knownHosts: String, override val label: String,
    // il telefono: algoritmi che il Java di Android ha di sicuro, anche su Android 8 (niente curve25519/ed25519);
    // il PC passa i suoi (la chiave del PC è ed25519)
    private val hostKeyAlgos: String = "ecdsa-sha2-nistp521,rsa-sha2-512,rsa-sha2-256",
    private val pubkeyAlgos: String = "ecdsa-sha2-nistp256",
) : CloudDrive {
    override val rootRef = "/"

    private val lock = Any()
    @Volatile private var session: Session? = null
    private val idle = LinkedBlockingQueue<ChannelSftp>()

    /** Chiude il collegamento (i collegamenti in più dei caricamenti, a fine giro). */
    fun shutdown() = synchronized(lock) {
        while (true) { val c = idle.poll() ?: break; try { c.disconnect() } catch (_: Exception) {} }
        try { session?.disconnect() } catch (_: Exception) {}
        session = null
    }
    private val gate = java.util.concurrent.Semaphore(MAX_CHANNELS, true)

    private fun session(): Session = synchronized(lock) {
        session?.takeIf { it.isConnected }?.let { return it }
        // i canali della sessione caduta si chiudono davvero (non solo si dimenticano)
        while (true) { val c = idle.poll() ?: break; try { c.disconnect() } catch (_: Exception) {} }
        val jsch = JSch()
        jsch.addIdentity("the151-phone-storage", keyPem.toByteArray(), null, null)
        jsch.setKnownHosts(ByteArrayInputStream(knownHosts.toByteArray()))
        val s = jsch.getSession(user, host, port)
        s.setConfig("StrictHostKeyChecking", "yes") // solo il server vera: la sua impronta viaggia con la chiave
        s.setConfig("PreferredAuthentications", "publickey")
        s.setConfig("server_host_key", hostKeyAlgos)
        s.setConfig("kex", "diffie-hellman-group-exchange-sha256,diffie-hellman-group16-sha512,diffie-hellman-group18-sha512")
        s.setConfig("PubkeyAcceptedAlgorithms", pubkeyAlgos)
        s.setServerAliveInterval(20_000)
        // #tq8m prova su linea lenta finta (telefono di prova: `setprop debug.storage151.linea …`); spenta = la rete vera e basta
        LineaLenta.attiva?.let { s.setSocketFactory(LineaLenta.fabbrica(it)) }
        // senza rete (o il cloud che non si trova) = [CloudOffline], lo stesso segnale del WebDAV
        val t0 = System.nanoTime()
        try { s.connect(20_000) } catch (e: com.jcraft.jsch.JSchException) { CloudOffline.di(e).let { if (it is CloudOffline) throw it }; throw e }
        Diario.i("151Storage", "Box collegata in ${(System.nanoTime() - t0) / 1_000_000} ms")
        session = s
        return s
    }

    /** Un canale SFTP per [block]; torna nel mucchio se tutto è andato bene. */
    private inline fun <T> sftp(block: (ChannelSftp) -> T): T {
        gate.acquire()
        var ch: ChannelSftp? = null
        try {
            ch = borrow()
            val r = block(ch)
            idle.offer(ch); ch = null
            return r
        } catch (e: SftpException) {
            if (ch != null && ch.isConnected) { idle.offer(ch); ch = null }
            throw mapError(e)
        } catch (e: com.jcraft.jsch.JSchException) {
            throw IOException(e.message ?: "connection failed", e)
        } finally {
            ch?.let { try { it.disconnect() } catch (_: Exception) {} }
            gate.release()
        }
    }

    private fun borrow(): ChannelSftp {
        while (true) {
            val c = idle.poll() ?: break
            if (c.isConnected && c.session.isConnected) return c
        }
        // il cloud rifiuta i canali oltre il suo
        // tetto, e su una linea lenta ogni canale resta aperto di più → come [apriExec]: si chiude uno fermo e si riprova
        var tentativo = 0
        while (true) {
            val s = session()
            // un canale che non riesce a collegarsi va chiuso: se no la libreria lo tiene nella sua lista per sempre
            val ch = s.openChannel("sftp") as ChannelSftp
            try { ch.connect(15_000); return ch } catch (e: Exception) {
                try { ch.disconnect() } catch (_: Exception) {}
                if (e.message?.contains("channel is not opened") != true || ++tentativo > 5) throw e
                idle.poll()?.let { try { it.disconnect() } catch (_: Exception) {} } ?: Thread.sleep(150L * tentativo)
            }
        }
    }

    private fun mapError(e: SftpException): Exception = when (e.id) {
        ChannelSftp.SSH_FX_NO_SUCH_FILE -> CloudException("Not found in the cloud", retry = false)
        ChannelSftp.SSH_FX_PERMISSION_DENIED -> CloudException("The cloud doesn't allow this", retry = false)
        else -> IOException(e.message ?: "cloud error ${e.id}", e)
    }

    private fun rel(ref: String) = uriDecode(ref).trim('/')
    private fun abs(relPath: String): String {
        val r = relPath.trim('/')
        return when { base.isEmpty() && r.isEmpty() -> "."; base.isEmpty() -> r; r.isEmpty() -> base; else -> "$base/$r" }
    }
    private fun entry(relPath: String, a: SftpATTRS): CloudEntry {
        val r = relPath.trim('/')
        val ref = if (r.isEmpty()) "/" else WebDav.encPath(r).let { if (a.isDir) it else it.trimEnd('/') }
        return CloudEntry(ref, r.substringAfterLast('/').ifEmpty { "/" }, a.isDir, if (a.isDir) -1 else a.size, a.mTime * 1000L, null, r)
    }
    private fun statOrNull(ch: ChannelSftp, p: String): SftpATTRS? =
        try { ch.stat(p) } catch (e: SftpException) { if (e.id == ChannelSftp.SSH_FX_NO_SUCH_FILE) null else throw e }

    // ------------------------------------------------------------------ elenco

    override fun list(dirRef: String, dirPath: String): List<CloudEntry> {
        val r = rel(dirRef)
        return sftp { ch ->
            @Suppress("UNCHECKED_CAST")
            (ch.ls(abs(r)) as java.util.Vector<ChannelSftp.LsEntry>)
                .filter { !Nascosti.nascosto(it.filename) }
                .map { entry(if (r.isEmpty()) it.filename else "$r/${it.filename}", it.attrs) }
        }.sortedWith(compareByDescending<CloudEntry> { it.isDir }.thenBy { it.name.lowercase(Locale.ROOT) })
    }

    // ------------------------------------------------------------------ comandi del server (una richiesta, niente download)

    /** Un comando del server (`ls`, `md5sum`: la Storage server li ha nella sua shell ristretta) → uscita e codice. */
    private fun exec(cmd: String, maxBytes: Int): Pair<ByteArray, Int> {
        gate.acquire()
        try {
            val (ch, input) = apriExec(cmd)
            try {
                val out = ByteArrayOutputStream(1 shl 20)
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buf); if (n < 0) break
                    out.write(buf, 0, n)
                    if (out.size() > maxBytes) throw TroppoGrande()
                }
                while (!ch.isClosed) Thread.sleep(20)
                return out.toByteArray() to ch.exitStatus
            } finally { ch.disconnect() } // anche interrotto (tetto della misura dello spazio): il canale non resta aperto
        } catch (e: com.jcraft.jsch.JSchException) {
            throw IOException(e.message ?: "connection failed", e)
        } finally { gate.release() }
    }

    /**
     * #4wbx un canale «exec» aperto. La cloud rifiuta i canali oltre il suo tetto («channel is not opened»): i canali SFTP
     * fermi nel mucchio ([idle]) contano anche loro, e all'apertura dell'app (elenco, anteprime, spazio insieme) la misura
     * dello spazio cadeva e tornava 3-8 s dopo (telefono di prova 15/12) → si chiude un canale fermo e si riprova, al più 5 volte.
     */
    private fun apriExec(cmd: String): Pair<com.jcraft.jsch.ChannelExec, java.io.InputStream> {
        var tentativo = 0
        while (true) {
            val ch = session().openChannel("exec") as com.jcraft.jsch.ChannelExec
            ch.setCommand(cmd)
            val input = ch.inputStream
            try { ch.connect(20_000); return ch to input } catch (e: com.jcraft.jsch.JSchException) {
                try { ch.disconnect() } catch (_: Exception) {}
                if (e.message?.contains("channel is not opened") != true || ++tentativo > 5) throw e
                idle.poll()?.let { try { it.disconnect() } catch (_: Exception) {} } ?: Thread.sleep(150L * tentativo)
            }
        }
    }

    /** `cp -p` (o `-rp`) dentro il cloud, verso [tmp] (assoluto). false = non fatta (comando assente, errore, rete). */
    private fun copiaLassu(src: String, tmp: String, dir: Boolean): Boolean = try {
        '\n' !in src && '\n' !in tmp && exec((if (dir) "cp -rp " else "cp -p ") + quote(abs(src)) + " " + quote(tmp), 1 shl 16).second == 0
    } catch (x: IOException) { Diario.w("151Storage", "cp lassù non riuscito: ${x.message}"); false }

    /** `'…'` per la shell del server (anche «2000's» con l'apice). */
    private fun quote(p: String) = "'" + p.replace("'", "'\\''") + "'"

    /**
     * Tutto l'albero in un colpo: `ls -lRa --time-style=+%s` (un cloud vero: 84.000 righe in 1,9 s, contro 3.100
     * richieste una per cartella). Righe: permessi, link, utente, gruppo, byte, data, nome.
     */
    override fun listAll(relRoot: String): TreeListing? = listAll(relRoot, 200 shl 20)

    override fun listAll(relRoot: String, maxBytes: Int): TreeListing? {
        val r = relRoot.trim('/')
        // l'uscita si legge riga per riga mentre arriva: prima c'erano insieme i byte interi, la String intera,
        // le righe spezzate e un Matcher per riga (su Android memoria nativa ICU fino al GC): 98→290 MB all'apertura.
        val albero = AlberoLs(abs(r).trimEnd('/'), r)
        val code = execRighe("ls -lRa --time-style=+%s " + quote(abs(r)), maxBytes) { albero.riga(it) }
        if (albero.vuoto) return null
        return TreeListing(albero.voci, code == 0)
    }

    /** #tq8m `ls -la` di «cartella/asterisco» (il cloud espande l'asterisco, ma non «asterisco/»: provato 15/12): un livello di
     *  sottocartelle, una richiesta. I file sciolti escono prima della prima intestazione e [AlberoLs] li salta. */
    override fun listFigli(relDir: String, maxBytes: Int): TreeListing? {
        val r = relDir.trim('/')
        if ('\n' in r) return null
        val a = abs(r).trimEnd('/')
        val albero = AlberoLs(a, r)
        val code = try { execRighe("ls -la --time-style=+%s " + (if (a.isEmpty()) "" else quote(a) + "/") + "*", maxBytes) { albero.riga(it) } }
            catch (_: TroppoGrande) { return null }
        if (albero.vuoto) return null
        return TreeListing(albero.voci, code == 0)
    }

    /** Come [exec], ma l'uscita va a [riga] una riga alla volta (separate solo da \n, come `split('\n')`), mai tutta
     *  in memoria; oltre [maxBytes] byte [TroppoGrande]. Torna il codice d'uscita. */
    private fun execRighe(cmd: String, maxBytes: Int, riga: (String) -> Unit): Int {
        gate.acquire()
        try {
            val (ch, input) = apriExec(cmd)
            try {
                var letti = 0L
                val conta = object : FilterInputStream(input) {
                    private fun su(n: Int): Int { if (n > 0) { letti += n; if (letti > maxBytes) throw TroppoGrande() }; return n }
                    override fun read(): Int = super.read().also { if (it >= 0) su(1) }
                    override fun read(b: ByteArray, off: Int, len: Int): Int = su(super.read(b, off, len))
                }
                val rd = java.io.InputStreamReader(conta, Charsets.UTF_8)
                val buf = CharArray(16 * 1024); val sb = StringBuilder(256)
                while (true) {
                    val n = rd.read(buf); if (n < 0) break
                    var a = 0
                    for (i in 0 until n) if (buf[i] == '\n') { sb.append(buf, a, i - a); riga(sb.toString()); sb.setLength(0); a = i + 1 }
                    sb.append(buf, a, n - a)
                }
                riga(sb.toString())
                while (!ch.isClosed) Thread.sleep(20)
                return ch.exitStatus
            } finally { ch.disconnect() }
        } catch (e: com.jcraft.jsch.JSchException) {
            throw IOException(e.message ?: "connection failed", e)
        } finally { gate.release() }
    }

    /** #88nd `df -k` del cloud: lo stesso numero di `rclone about` (provato il 15/12: 3.72 di 4.80 TiB). */
    override fun uso(): Spazio.Uso? = try {
        exec("df -k " + quote(abs("")), 1 shl 16).let { (b, c) -> if (c == 0) Spazio.leggiDf(String(b, Charsets.UTF_8)) else null }
    } catch (x: IOException) { if (x is CloudOffline) throw x; Diario.w("151Storage", "df: ${x.message}"); null }

    /**
     * #88nd #4wbx lo spazio di ogni sottocartella di [relDir], chiesto al cloud una sottocartella per canale, in parallelo:
     * un solo `du` di tutta la radice era ~5 s lassù a cache calda e ~11 s sul telefono di prova a freddo, tutto in fila dietro la
     * cartella più pesante; a pezzi il tempo è quello della più pesante (misurato 15/12 dal PC: 5,3 s → 1,8-2,0 s).
     * [prima] (l'ultima misura): quelle cartelle partono subito, le più lente l'altra volta avanti, mentre l'elenco
     * vero del cloud arriva (telefono di prova a freddo: l'elenco costava ~1 s prima dei `du`); conta solo ciò che l'elenco ha davvero:
     * una cartella nuova parte appena vista, una sparita si scarta. (A pezzi, le sottocartelle di una cartella lenta in
     * parallelo: sul PC Entertainment 1,9 → 0,85 s, ma sul telefono di prova con 6 canali tutto 3,5-6,5 s invece di 2,6-3,4: provato
     * e tolto, 15/12.) Le voci (`du --inodes`) solo per le cartelle senza sottocartelle (subito per quelle
     * che l'altra volta non ne avevano): altrove la riga dice le cartelle, non i file. Una sottocartella illeggibile resta fuori.
     */
    override fun pesi(relDir: String, prima: Map<String, Spazio.Peso>): Map<String, Spazio.Peso>? {
        val r = relDir.trim('/')
        if ('\n' in r) return null
        val a = abs(r)
        val pre = a.trimEnd('/') + "/"
        // il collegamento prima dei tempi: il primo `du` non si porta dietro i ~0,7 s dell'aggancio (sembrerebbe lento)
        try { session() } catch (e: com.jcraft.jsch.JSchException) { throw IOException(e.message ?: "connection failed", e) }
        // i canali SFTP fermi tengono ognuno un processo del cloud: ne resta uno (l'elenco qui sotto), gli altri si chiudono,
        // se no i `du` in parallelo trovano il cloud piena («channel is not opened», o nessuna risposta)
        while (idle.size > 1) idle.poll()?.let { try { it.disconnect() } catch (_: Exception) {} }
        val t0 = System.nanoTime(); fun ms() = (System.nanoTime() - t0) / 1_000_000
        // il cloud regge ~10 canali insieme (provato 15/12: 12 insieme = 2 rifiutati; oltre, sul telefono, comandi senza
        // risposta): ogni comando dello spazio passa da questo mucchio di [CANALI_SPAZIO]
        val pool = java.util.concurrent.Executors.newFixedThreadPool(CANALI_SPAZIO)
        try {
            fun du(n: String): java.util.concurrent.Future<Spazio.Peso?> = pool.submit<Spazio.Peso?> {
                val t = ms()
                val (b, _) = exec("du -b --max-depth=1 " + quote(pre + n), 8 shl 20)
                Spazio.leggiDuUna(pre + n, String(b, Charsets.UTF_8))?.let { Spazio.Peso(it.byte, it.cartelle, 0, ms() - t) }
            }
            fun inodi(n: String) = pool.submit<Pair<ByteArray, Int>> { exec("du --inodes -s " + quote(pre + n), 1 shl 16) }
            // mai appesi per sempre: oltre [TETTO_SPAZIO_MS] la misura non c'è (il diario lo dice, lo schermo resta «≈»)
            fun <T> java.util.concurrent.Future<T>.prendi(): T = try { get(maxOf(1L, TETTO_SPAZIO_MS - ms()), java.util.concurrent.TimeUnit.MILLISECONDS) }
                catch (x: java.util.concurrent.ExecutionException) { throw (x.cause ?: x) }
                catch (x: java.util.concurrent.TimeoutException) { throw IOException("space not measured in ${TETTO_SPAZIO_MS / 1000} s") }
            val pesoDi = LinkedHashMap<String, java.util.concurrent.Future<Spazio.Peso?>>()
            for (n in prima.entries.sortedWith(compareByDescending<Map.Entry<String, Spazio.Peso>> { it.value.ms }.thenByDescending { it.value.byte }).map { it.key })
                if ('\n' !in n) pesoDi[n] = du(n)
            val voci = HashMap<String, java.util.concurrent.Future<Pair<ByteArray, Int>>>()
            for ((n, p) in prima) if (p.cartelle == 0 && '\n' !in n) voci[n] = inodi(n)
            @Suppress("UNCHECKED_CAST")
            val sotto = sftp { ch -> (ch.ls(a) as java.util.Vector<ChannelSftp.LsEntry>)
                .filter { it.attrs.isDir && it.filename != "." && it.filename != ".." && '\n' !in it.filename }.map { it.filename } }
            val tLs = ms()
            for (n in sotto) if (n !in pesoDi) pesoDi[n] = du(n)
            val pesi = HashMap<String, Spazio.Peso>(); val foglie = ArrayList<String>()
            for (n in sotto) {
                val p = pesoDi.getValue(n).prendi() ?: continue
                pesi[n] = p; if (p.cartelle == 0) { foglie += n; if (n !in voci) voci[n] = inodi(n) }
            }
            for ((n, f) in pesoDi) if (n !in sotto) f.cancel(false) // le sparite, se non ancora partite
            for ((n, f) in voci) if (n !in foglie) f.cancel(false)
            for (n in foglie) {
                val v = String(voci.getValue(n).prendi().first, Charsets.UTF_8).substringBefore('\t').trim().toLongOrNull() ?: continue
                pesi[n] = Spazio.Peso(pesi[n]!!.byte, 0, maxOf(0L, v - 1), pesi[n]!!.ms)
            }
            // il diario dice dove va il tempo (elenco, la cartella più lenta) per misurare sul telefono vero
            val lenta = pesi.maxByOrNull { it.value.ms }
            Diario.i("151Storage", "spazio «$r»: elenco ${tLs} ms, ${sotto.size} cartelle (${prima.size} partite prima dell'elenco, " +
                "più lenta ${lenta?.key} ${lenta?.value?.ms} ms), " +
                "${foglie.size} conti di voci, tutto ${ms()} ms")
            if (sotto.isEmpty()) return emptyMap()
            // du risponde anche con una cartella illeggibile (codice 1): conta quello che ha letto, ma nessuna risposta no
            return pesi.ifEmpty { null }
        } finally { pool.shutdownNow() } // finito o tetto: i comandi non ancora partiti non partono
    }

    override fun md5(relPaths: List<String>): Map<String, String>? {
        val out = HashMap<String, String>()
        for (chunk in relPaths.filter { '\n' !in it }.chunked(40)) {
            val byAbs = chunk.associateBy { abs(it.trim('/')) }
            val (bytes, _) = exec("md5sum " + byAbs.keys.joinToString(" ") { quote(it) }, 1 shl 20)
            for (l in String(bytes, Charsets.UTF_8).split('\n')) {
                val m = Regex("""^([0-9a-f]{32})  (.*)$""").find(l) ?: continue
                byAbs[m.groupValues[2]]?.let { out[it] = m.groupValues[1] }
            }
        }
        return out
    }

    override fun setMtime(ref: String, mtime: Long): Boolean {
        val r = rel(ref)
        sftp { ch -> ch.setMtime(abs(r), (mtime / 1000).toInt()) }
        return true
    }

    override val knowsInfo get() = true
    override fun info(ref: String): CloudEntry? {
        val r = rel(ref)
        return sftp { ch -> statOrNull(ch, abs(r))?.let { entry(r, it) } }
    }

    override fun resolveDir(relPath: String, create: Boolean): String? {
        val segs = relPath.split('/').map { it.trim() }.filter { it.isNotEmpty() && it != "." && it != ".." }
        return sftp { ch ->
            var cur = ""
            for (s in segs) {
                cur = if (cur.isEmpty()) s else "$cur/$s"
                val st = statOrNull(ch, abs(cur))
                if (st == null) {
                    if (!create) return@sftp null
                    // due lavoratori possono crearla insieme: se l'altro è arrivato prima, va bene così
                    try { ch.mkdir(abs(cur)) } catch (e: SftpException) { if (statOrNull(ch, abs(cur))?.isDir != true) throw e }
                }
                else if (!st.isDir) throw CloudException("«$s» in the cloud is a file, not a folder", retry = false)
            }
            if (cur.isEmpty()) "/" else WebDav.encPath(cur)
        }
    }

    // ------------------------------------------------------------------ caricamento (mai sopra: provvisorio, controllo, rinomina)

    override fun upload(dirRef: String, name: String, size: Long, open: () -> InputStream, progress: (Long) -> Unit, cancelled: () -> Boolean, mtime: Long): UploadResult {
        val dir = rel(dirRef)
        return try {
            val p = { n: String -> abs(if (dir.isEmpty()) n else "$dir/$n") }
            // si chiede del nome solo, non la cartella intera: rileggerla a ogni file rendeva lente le cartelle grandi
            val finalName = sftp { ch ->
                val st = statOrNull(ch, p(name))
                if (st != null && !st.isDir && st.size == size) null else freeName(name) { statOrNull(ch, p(it)) != null }
            } ?: return UploadResult.Skipped(name)
            val tmp = p(".$finalName.151part")
            var sent = 0L
            try {
                sftp { ch ->
                    ch.put(tmp, ChannelSftp.OVERWRITE).use { out ->
                        open().use { input ->
                            val buf = ByteArray(256 * 1024); var tick = 0L
                            while (true) {
                                if (cancelled()) throw IOException("annullato")
                                val n = input.read(buf); if (n < 0) break
                                out.write(buf, 0, n); sent += n
                                val now = System.currentTimeMillis(); if (now - tick > 250) { progress(sent); tick = now }
                            }
                        }
                    }
                    progress(sent)
                    val st = statOrNull(ch, tmp)
                    if ((size >= 0 && sent != size) || st == null || st.size != sent) { try { ch.rm(tmp) } catch (_: Exception) {}; return@sftp false }
                    if (statOrNull(ch, p(finalName)) != null) { try { ch.rm(tmp) } catch (_: Exception) {}; throw CloudException("A file with the same name appeared in the cloud: try again") }
                    // la data del file del telefono, non «oggi»;
                    // sul provvisorio, prima della rinomina: il file col nome buono nasce già con la sua data
                    if (mtime > 0) try { ch.setMtime(tmp, (mtime / 1000).toInt()) } catch (x: SftpException) { Diario.w("151Storage", "data del file non tenuta: ${x.message}") }
                    ch.rename(tmp, p(finalName)); true
                }.let { ok -> if (!ok) return UploadResult.Failed("The cloud received an incomplete file: try again", true) }
            } catch (e: IOException) {
                try { sftp { it.rm(tmp) } } catch (_: Exception) {}
                if (cancelled()) return UploadResult.Cancelled
                throw e
            }
            CambiCloud.tocca()
            UploadResult.Done(finalName)
        } catch (e: CloudException) { UploadResult.Failed(e.message ?: "error", e.retry)
        } catch (e: IOException) {
            // a chi guarda la lista, parole sue e non «java.net.ConnectException: failed to connect to /192.168…»
            val net = generateSequence(e as Throwable) { it.cause }.firstOrNull { it is java.net.ConnectException || it is java.net.UnknownHostException || it is java.net.SocketTimeoutException }
            UploadResult.Failed(WebDav.netMessage((net ?: e) as Exception), true)
        }
    }

    // ------------------------------------------------------------------ lettura

    override fun open(entry: CloudEntry, start: Long, end: Long): InputStream {
        gate.acquire()
        val ch = try { borrow() } catch (e: Exception) { gate.release(); throw IOException(e.message ?: "connection failed", e) }
        val raw = try { ch.get(abs(rel(entry.ref)), null, start) } catch (e: SftpException) {
            idle.offer(ch); gate.release(); throw mapError(e)
        }
        val limit = if (end >= 0) end - start + 1 else Long.MAX_VALUE
        return object : FilterInputStream(raw) {
            var left = limit; var closed = false
            override fun read(): Int { if (left <= 0) return -1; val b = super.read(); if (b >= 0) left--; return b }
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (left <= 0) return -1
                val n = super.read(b, off, minOf(len.toLong(), left).toInt()); if (n > 0) left -= n; return n
            }
            override fun close() {
                if (closed) return; closed = true
                // un file letto a metà lascia il canale sporco: si chiude, non torna nel mucchio
                try { super.close() } catch (_: Exception) {}
                try { ch.disconnect() } catch (_: Exception) {}
                gate.release()
            }
        }
    }

    /** I video si guardano mentre arrivano: un piccolo server sul telefono (solo 127.0.0.1) li legge a pezzi da qui. */
    override fun streamUri(entry: CloudEntry): Pair<String, Map<String, String>> = LocalStream.uriFor(this, entry) to emptyMap()

    override fun check(): String? = try { list(rootRef, ""); null } catch (e: Exception) { e.message ?: "connection failed" }

    override fun readSmall(relPath: String): ByteArray? = sftp { ch ->
        val p = abs(relPath)
        if (statOrNull(ch, p) == null) return@sftp null
        ByteArrayOutputStream().also { out -> ch.get(p, out) }.toByteArray()
    }

    /**
     * `head -v -c` di 500 file in UNA richiesta (cloud: 1500 schede in 0,8 s, contro una andata e ritorno l'una).
     * Le intestazioni «==> percorso <==» dicono di chi è ogni pezzo; un file che manca non ha intestazione. Un comando
     * che la shell non ha (o la rete) → quel gruppo uno per uno, come prima.
     */
    override fun readMany(relPaths: List<String>): Map<String, ByteArray> {
        val out = HashMap<String, ByteArray>()
        for (chunk in relPaths.filter { '\n' !in it && "<==" !in it }.chunked(500)) {
            val byAbs = chunk.associateBy { abs(it.trim('/')) }
            val letti = try {
                val (bytes, _) = exec("head -v -c 65536 " + byAbs.keys.joinToString(" ") { quote(it) }, 64 shl 20)
                PezziHead.dividi(bytes)
            } catch (_: IOException) { null }
            if (letti == null) { out += super.readMany(chunk); continue }
            for ((a, b) in letti) byAbs[a]?.let { out[it] = b }
        }
        return out
    }

    /** come [readMany] ma interi fino a [maxOgni] byte, e la rete che cade si dice (eccezione), mai «non c'è». */
    override fun readManyInteri(relPaths: List<String>, maxOgni: Int): Map<String, ByteArray> {
        val out = HashMap<String, ByteArray>()
        for (chunk in relPaths.filter { '\n' !in it && "<==" !in it }.chunked(200)) {
            val byAbs = chunk.associateBy { abs(it.trim('/')) }
            // un file che manca: `head` lo dice sull'errore (non letto) e va avanti con gli altri
            val (bytes, _) = exec("head -v -c $maxOgni " + byAbs.keys.joinToString(" ") { quote(it) }, 64 shl 20)
            for ((a, b) in PezziHead.dividi(bytes)) byAbs[a]?.let { out[it] = b }
        }
        return out
    }

    /** `head -v -c` su «cartella, asterisco, nome» — il cloud espande l'asterisco da sé: 3806 schede del cestino in 0,9 s. */
    override fun readDentro(dir: String, nome: String): Map<String, ByteArray>? {
        if ('\n' in dir || '\n' in nome || '/' in nome) return null
        val a = abs(dir.trim('/'))
        val pezzi = try { PezziHead.dividi(exec("head -v -c 65536 " + quote(a) + "/*/" + quote(nome), 64 shl 20).first) } catch (_: IOException) { return null }
        if (pezzi.isEmpty()) return null
        val pre = if (base.isEmpty()) "" else "$base/"
        return pezzi.mapKeys { (k, _) -> k.removePrefix(pre) }
    }

    /**
     * mai sopra il file vero. `put(OVERWRITE)` lo troncava a 0 e poi scriveva: una rete caduta a metà (* 15:14) lasciava `.151-storage-stars.json` a 0 byte. Ora: provvisorio nascosto accanto, dimensione controllata,
     * poi una rinomina che sostituisce (posix-rename del cloud: il file c'è sempre, vecchio o nuovo). E un file vuoto
     * non va mai sopra uno pieno.
     */
    override fun putSmall(relPath: String, bytes: ByteArray) = sftp { ch ->
        val p = abs(relPath); val parent = p.substringBeforeLast('/', "")
        if (parent.isNotEmpty() && statOrNull(ch, parent) == null) {
            var cur = ""; for (s in parent.split('/')) { cur = if (cur.isEmpty()) s else "$cur/$s"; if (statOrNull(ch, cur) == null) ch.mkdir(cur) }
        }
        if (bytes.isEmpty() && (statOrNull(ch, p)?.size ?: 0L) > 0L) throw CloudException("Refusing to write an empty file over a full one", retry = false)
        val tmp = (if (parent.isEmpty()) "" else "$parent/") + "." + p.substringAfterLast('/') + "." + processoId() + "-" + Thread.currentThread().id + ".151part"
        try {
            ch.put(ByteArrayInputStream(bytes), tmp, ChannelSftp.OVERWRITE)
            val st = statOrNull(ch, tmp)
            if (st == null || st.size != bytes.size.toLong()) throw CloudException("The cloud got an incomplete copy: try again")
            ch.rename(tmp, p)
        } catch (x: Exception) { try { ch.rm(tmp) } catch (_: Exception) {}; throw x }
    }

    // ------------------------------------------------------------------ rinomina, sposta, copia, cancella

    override fun rename(e: CloudEntry, newName: String): String {
        val clean = newName.trim().replace('/', '-')
        if (clean.isEmpty() || clean.startsWith('.')) throw CloudException("Not a valid name", retry = false)
        val r = rel(e.ref); val parent = r.substringBeforeLast('/', "")
        val dest = if (parent.isEmpty()) clean else "$parent/$clean"
        sftp { ch ->
            if (statOrNull(ch, abs(dest)) != null) throw CloudException("Something called «$clean» is already there", retry = false)
            ch.rename(abs(r), abs(dest))
        }
        CambiCloud.tocca()
        return WebDav.encPath(dest).let { if (e.isDir) it else it.trimEnd('/') }
    }

    override fun transfer(e: CloudEntry, destDir: String, copy: Boolean): String =
        transferMany(listOf(e), destDir, copy).single().getOrThrow()

    /**
     * La cartella di arrivo si risolve e si legge UNA volta per tutta la selezione (prima: a ogni file, ~180 ms l'uno
     * sul cloud, #f89k), i nomi liberi si scelgono sotto chiave, poi [insieme] canali lavorano insieme.
     */
    override fun transferMany(items: List<CloudEntry>, destDir: String, copy: Boolean, insieme: Int): List<Result<String>> {
        if (items.isEmpty()) return emptyList()
        resolveDir(destDir, create = true) ?: throw CloudException("Destination folder not found", retry = false)
        val d = destDir.trim('/')
        val taken = list(WebDav.encPath(d), d).mapTo(HashSet()) { it.name }
        fun uno(e: CloudEntry): String {
            val src = rel(e.ref)
            if (!copy && e.isDir && (d == src || d.startsWith("$src/"))) throw CloudException("A folder can't go inside itself", retry = false)
            val name = synchronized(taken) { freeName(e.name) { it in taken }.also { taken += it } }
            val dest = if (d.isEmpty()) name else "$d/$name"
            if (!copy) { sftp { it.rename(abs(src), abs(dest)) } }
            else if (!e.isDir) {
                // copia: provvisorio nascosto, dimensione controllata, la data del file di partenza (mai «oggi»), rinomina
                val from = sftp { statOrNull(it, abs(src)) } ?: throw CloudException("Not found in the cloud", retry = false)
                val tmp = abs(if (d.isEmpty()) ".$name.151part" else "$d/.$name.151part")
                try {
                    // #q4ns (un video in due cartelle «so stupidly slow… it should be fucking instantaneous»):
                    // la copia la fa il cloud dentro di sé (`cp -p`, 0,7 s per 2,7 MB misurati, i byte non viaggiano); se la
                    // cloud non la fa, si torna a leggere e riscrivere
                    if (!copiaLassu(src, tmp, dir = false)) open(e).use { input -> sftp { it.put(input, tmp, ChannelSftp.OVERWRITE) } }
                    sftp { ch ->
                        val st = statOrNull(ch, tmp)
                        if (st == null || st.size != from.size) throw CloudException("The copy arrived incomplete: try again")
                        try { ch.setMtime(tmp, from.mTime) } catch (x: SftpException) { Diario.w("151Storage", "data della copia non tenuta: ${x.message}") }
                        ch.rename(tmp, abs(dest))
                    }
                } catch (x: Exception) { try { sftp { it.rm(tmp) } } catch (_: Exception) {}; throw x }
            }
            else {
                // una cartella intera, dentro il cloud: provvisoria nascosta, poi rinomina
                val tmp = abs(if (d.isEmpty()) ".$name.151part" else "$d/.$name.151part")
                if (!copiaLassu(src, tmp, dir = true)) {
                    try { exec("rm -rf " + quote(tmp), 1 shl 16) } catch (_: IOException) {}
                    throw CloudException("Copying a whole folder isn't possible on this cloud yet", retry = false)
                }
                sftp { it.rename(tmp, abs(dest)) }
            }
            CambiCloud.tocca()
            return WebDav.encPath(dest).let { if (e.isDir) it else it.trimEnd('/') }
        }
        fun prova(e: CloudEntry): Result<String> = try { Result.success(uno(e)) } catch (x: Exception) { Result.failure(x) }
        // due canali restano allo schermo (elenchi, anteprime); una copia ne tiene due (legge e scrive)
        val n = minOf(insieme.coerceIn(1, MAX_CHANNELS - 2), items.size)
        if (n == 1) return items.map(::prova)
        val pool = java.util.concurrent.Executors.newFixedThreadPool(n)
        try { return items.map { e -> pool.submit<Result<String>> { prova(e) } }.map { it.get() } } finally { pool.shutdown() }
    }

    override fun moveTo(e: CloudEntry, destDir: String, name: String) {
        resolveDir(destDir, create = true) ?: throw CloudException("Destination folder not found", retry = false)
        val d = destDir.trim('/'); val dest = if (d.isEmpty()) name else "$d/$name"
        sftp { ch ->
            if (statOrNull(ch, abs(dest)) != null) throw CloudException("Something called «$name» is already there", retry = false)
            ch.rename(abs(rel(e.ref)), abs(dest))
        }
        CambiCloud.tocca()
    }

    override fun deletePath(relPath: String, isDir: Boolean) {
        val p = abs(relPath)
        // una cartella intera con UN comando del server: file per file erano 2.400 andate e ritorno (~2,5 min, 08/11);
        // se il server non lo fa (o resta qualcosa), si torna al giro file per file
        val segs = relPath.trim('/').split('/')
        // muro: mai la radice, mai «.»/«..», sempre almeno cartella-del-cestino/voce
        val safe = segs.size >= 2 && segs.none { it.isEmpty() || it == "." || it == ".." } && '\n' !in p
        if (isDir && !safe) throw CloudException("This folder can't be deleted from here", retry = false)
        if (isDir) {
            try { exec("rm -rf " + quote(p), 1 shl 16) } catch (e: IOException) { Diario.w("151Storage", "rm -rf non riuscito: ${e.message}") }
            if (sftp { ch -> statOrNull(ch, p) } == null) return
        }
        sftp { ch -> rmTree(ch, p, isDir) }
    }

    private fun rmTree(ch: ChannelSftp, p: String, dir: Boolean) {
        if (!dir) { try { ch.rm(p) } catch (e: SftpException) { if (e.id != ChannelSftp.SSH_FX_NO_SUCH_FILE) throw e }; return }
        @Suppress("UNCHECKED_CAST")
        val kids = try { ch.ls(p) as java.util.Vector<ChannelSftp.LsEntry> } catch (e: SftpException) { if (e.id == ChannelSftp.SSH_FX_NO_SUCH_FILE) return else throw e }
        for (k in kids) if (k.filename != "." && k.filename != "..") rmTree(ch, "$p/${k.filename}", k.attrs.isDir)
        ch.rmdir(p)
    }

    companion object {
        /** Canali SFTP aperti insieme dentro l'unico collegamento (lo schermo, il giro, il visore). */
        const val MAX_CHANNELS = 8
        /** #4wbx i comandi della misura dello spazio insieme al più [CANALI_SPAZIO]; tutto entro [TETTO_SPAZIO_MS]. */
        const val CANALI_SPAZIO = 6
        const val TETTO_SPAZIO_MS = 15_000L
        init { JSch.setLogger(object : com.jcraft.jsch.Logger {
            override fun isEnabled(level: Int) = level >= com.jcraft.jsch.Logger.WARN
            override fun log(level: Int, message: String) { Diario.w("151Storage", "sftp: $message") } // mai chiavi: JSch non le scrive
        }) }
    }
}

/**
 * Le righe di `ls -lRa --time-style=+%s` lette una alla volta: intestazioni «cartella:» dopo una riga vuota,
 * poi «permessi link utente gruppo byte secondi nome». [root] = la cartella chiesta (assoluta), [r] = la stessa
 * relativa alla radice del cloud. Nascosti, link e «.»/«..» fuori. Senza Regex: su Android ogni Matcher tiene
 * memoria nativa (ICU) fino al GC, e le righe sono decine di migliaia.
 */
internal class AlberoLs(private val root: String, private val r: String) {
    val voci = ArrayList<CloudEntry>(4_096)
    /** Nessuna riga con qualcosa dentro (come il vecchio `text.isBlank`). */
    var vuoto = true; private set
    private var dir: String? = null
    private var hiddenDir = false
    private var prevBlank = true

    fun riga(l: String) {
        if (vuoto && l.isNotBlank()) vuoto = false
        if (l.isEmpty()) { prevBlank = true; return }
        if (prevBlank && l.endsWith(":") && !l.startsWith("total ")) {
            // «active/Camera/2026:» → percorso relativo alla radice del cloud dell'app
            val d = l.dropLast(1).trimEnd('/')
            val sub = when { d == root -> ""; d.startsWith("$root/") -> d.removePrefix("$root/"); else -> null }
            dir = sub?.let { listOf(r, it).filter { x -> x.isNotEmpty() }.joinToString("/") }
            hiddenDir = dir?.split('/')?.any { it.startsWith('.') } == true
            prevBlank = false
            return
        }
        prevBlank = false
        val d = dir ?: return
        if (hiddenDir) return
        val c = campi(l) ?: return
        val kind = l[0]; val name = l.substring(c[4])
        if (kind == 'l' || name == "." || name == ".." || name.startsWith('.')) return
        val size = l.substring(c[0], c[1]).toLong(); val time = l.substring(c[2], c[3]).toLong()
        val p = if (d.isEmpty()) name else "$d/$name"
        val isDir = kind == 'd'
        val ref = WebDav.encPath(p).let { if (isDir) it else it.trimEnd('/') }
        voci += CloudEntry(ref, name, isDir, if (isDir) -1 else size, time * 1000L, null, p)
    }

    companion object {
        private fun spazio(ch: Char) = ch == ' ' || ch == '\t' || ch == '\u000B' || ch == '\u000C' || ch == '\r'
        /**
         * Lo stesso di `^([dl-])\S*\s+\d+\s+\S+\s+\S+\s+(\d+)\s+(\d+)\s(.*)$`: null se la riga non è così; se no
         * [0,1] = inizio e fine dei byte, [2,3] = inizio e fine dei secondi, [4] = inizio del nome.
         */
        internal fun campi(l: String): IntArray? {
            val n = l.length
            if (n == 0 || (l[0] != 'd' && l[0] != 'l' && l[0] != '-')) return null
            val out = IntArray(5)
            var i = 0
            while (i < n && !spazio(l[i])) i++                       // permessi
            for (f in 1..5) {                                         // link, utente, gruppo, byte, secondi
                val s0 = i; while (i < n && spazio(l[i])) i++
                if (i == s0 || i >= n) return null
                val a = i
                while (i < n && !spazio(l[i])) i++
                if (f != 2 && f != 3) for (k in a until i) if (l[k] !in '0'..'9') return null
                if (f == 4) { out[0] = a; out[1] = i }
                if (f == 5) { out[2] = a; out[3] = i }
            }
            if (i >= n || !spazio(l[i])) return null                // una sola \s prima del nome (che può essere "")
            out[4] = i + 1
            return out
        }
    }
}

/**
 * L'uscita di `head -v` su più file divisa per file: «==> percorso <==\n» apre ogni pezzo, «\n» lo separa dal dopo.
 * a mano con indexOf, MAI Regex: su Android ogni risultato di findAll rifà il matcher sull'intero testo in memoria
 * nativa (3806 schede del cestino = 3,5 GB in 4 s, il telefono di prova uccideva l'app; vedi anche [AlberoLs], #rf06).
 */
object PezziHead {
    private const val APRE = "==> "
    private const val CHIUDE = " <==\n"
    fun dividi(bytes: ByteArray): Map<String, ByteArray> {
        val out = LinkedHashMap<String, ByteArray>()
        val t = String(bytes, Charsets.ISO_8859_1) // un byte = un carattere: i pezzi tornano byte per byte
        var i = if (t.startsWith(APRE)) 0 else t.indexOf("\n" + APRE).let { if (it < 0) return out else it + 1 }
        while (i >= 0 && i < t.length) {
            val fineNome = t.indexOf(CHIUDE, i + APRE.length).takeIf { it >= 0 } ?: break
            val nome = String(t.substring(i + APRE.length, fineNome).toByteArray(Charsets.ISO_8859_1), Charsets.UTF_8)
            val da = fineNome + CHIUDE.length
            val dopo = t.indexOf("\n" + APRE, da)
            out[nome] = t.substring(da, if (dopo < 0) t.length else dopo).toByteArray(Charsets.ISO_8859_1)
            i = if (dopo < 0) -1 else dopo + 1
        }
        return out
    }
}
