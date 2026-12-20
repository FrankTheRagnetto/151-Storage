package com.the151universe.storage.pc

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ContextMenuItem
import androidx.compose.foundation.Image
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.key.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.the151universe.storage.Cat
import com.the151universe.storage.CloudDrive
import com.the151universe.storage.CloudEntry
import com.the151universe.storage.Tipi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Image as SkImage
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * I documenti dentro l'app, come i Docs del telefono (il Viewer): PDF a pagine, Word/Excel/PowerPoint passati in PDF da
 * LibreOffice (una volta, in cache), testo e codice da leggere, l'audio col lettore. Il resto: «Open with…».
 */
object Pagine {
    internal val cache get() = File(Anteprime.cartella.parentFile, "documenti")

    /**
     * 01/12 («ogni tipo si vede dentro»): prima SVG, TIFF, archivi, APK, EPUB, email, vCard e iCal
     * finivano in «can't be shown here». Adesso: IMMAGINE (vips, come il Visore), ELENCO (il contenuto di un archivio,
     * bsdtar), LIBRO (il testo dell'EPUB), e un file sconosciuto che è testo si legge come testo (come il Viewer).
     */
    enum class Modo { PDF, TESTO, AUDIO, IMMAGINE, ELENCO, LIBRO, PAGINA, POSTA, NIENTE }

    /** I tipi scritti in chiaro che non stanno nella linguetta «Text» ma si leggono così (come fa il Viewer del telefono). */
    private val CHIARI = setOf("json", "xml", "yml", "yaml", "toml", "ini", "conf", "kt", "py", "js", "ts", "sh", "c", "h", "cpp", "java",
        "css", "sql", "vcf", "ics", "gpx", "kml", "geojson", "ipynb", "url", "desktop", "pem", "crt")
    private val IMMAGINI = setOf("svg", "tif", "tiff", "psd", "eps", "ai")

    fun modo(nome: String): Modo {
        val c = Tipi.catOfName(nome); val ext = Tipi.extOf(nome)
        return when {
            c == Cat.PDF || c == Cat.WORD || c == Cat.EXCEL || c == Cat.PPT -> Modo.PDF
            c == Cat.AUDIO -> Modo.AUDIO
            ext in IMMAGINI -> Modo.IMMAGINE
            ext == "epub" -> Modo.LIBRO
            // 01/12: la pagina HTML disegnata (prima il sorgente), l'email impaginata (prima il testo grezzo)
            ext == "html" || ext == "htm" -> Modo.PAGINA
            ext == "eml" -> Modo.POSTA
            c == Cat.ARCHIVE || ext in setOf("cbz", "cbr", "cb7", "jar", "kmz") -> Modo.ELENCO
            c == Cat.TEXT || ext in CHIARI -> Modo.TESTO
            else -> Modo.NIENTE
        }
    }

    /** Niente byte zero e pochissimi caratteri di controllo nei primi 8 KB: si legge come testo (Resolver.looksLikeText del telefono). */
    fun sembraTesto(f: File): Boolean {
        val b = f.inputStream().use { it.readNBytes(8192) }
        if (b.isEmpty()) return true
        var ctrl = 0
        for (x in b) { val c = x.toInt() and 0xFF; if (c == 0) return false; if (c < 0x09 || (c in 0x0E..0x1F && c != 0x1B)) ctrl++ }
        return ctrl * 100 < b.size
    }

    /** Un'immagine che il Visore non sfoglia (SVG, TIFF di scansioni, PSD): vips la disegna in PNG, in cache. */
    fun immagine(f: File): ImageBitmap? {
        val dir = File(cache, chiave(f)); dir.mkdirs()
        val png = File(dir, "immagine.png")
        if (!png.isFile) {
            val part = File(dir, "immagine.${ProcessHandle.current().pid()}.part.png")
            val p = ProcessBuilder("vipsthumbnail", f.path, "-s", "2560x2560>", "-o", part.path)
                .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
            if (!p.waitFor(60, TimeUnit.SECONDS)) { p.destroyForcibly(); part.delete(); return null }
            if (p.exitValue() != 0 || part.length() < 50 || !part.renameTo(png)) { part.delete(); return null }
        }
        return try { SkImage.makeFromEncoded(png.readBytes()).toComposeImageBitmap() } catch (_: Exception) { null }
    }

    /** Il contenuto di un archivio (zip, 7z, rar, tar.*, apk…), una riga per voce: bsdtar (libarchive, c'è su ogni Arch). */
    fun elenco(f: File): String {
        val p = ProcessBuilder("bsdtar", "-tvf", f.path).redirectErrorStream(true).start()
        val t = p.inputStream.bufferedReader().use { r -> r.lineSequence().take(5000).joinToString("\n") }
        if (!p.waitFor(60, TimeUnit.SECONDS)) { p.destroyForcibly(); throw java.io.IOException("This archive takes too long to read") }
        val voci = t.lines().count { it.isNotBlank() && !it.startsWith("bsdtar:") }
        if (p.exitValue() != 0 && voci == 0) throw java.io.IOException("This archive can't be read")
        return "$voci " + (if (voci == 1) "item" else "items") + "\n\n" + t
    }

    /** Il testo di un EPUB nell'ordine del libro (container.xml → .opf → spine), senza i tag. */
    fun libro(f: File): String = java.util.zip.ZipFile(f).use { z ->
        fun leggi(n: String) = z.getEntry(n)?.let { e -> z.getInputStream(e).use { String(it.readBytes(), Charsets.UTF_8) } }
        val opf = Regex("full-path=\"([^\"]+)\"").find(leggi("META-INF/container.xml") ?: "")?.groupValues?.get(1)
            ?: throw java.io.IOException("This book can't be read")
        val base = opf.substringBeforeLast('/', "").let { if (it.isEmpty()) "" else "$it/" }
        val o = leggi(opf) ?: throw java.io.IOException("This book can't be read")
        val href = Regex("<item\\b[^>]*>").findAll(o).mapNotNull { m ->
            val id = Regex("\\bid=\"([^\"]+)\"").find(m.value)?.groupValues?.get(1)
            val h = Regex("\\bhref=\"([^\"]+)\"").find(m.value)?.groupValues?.get(1)
            if (id != null && h != null) id to h else null
        }.toMap()
        val titolo = Regex("<dc:title[^>]*>([^<]*)</dc:title>").find(o)?.groupValues?.get(1)?.trim()
        val capitoli = Regex("<itemref\\b[^>]*idref=\"([^\"]+)\"").findAll(o).mapNotNull { href[it.groupValues[1]] }.mapNotNull { h ->
            leggi(base + com.the151universe.storage.uriDecode(h))?.let { x ->
                x.substringAfter("<body", x).substringAfter('>').replace(Regex("(?is)<(script|style)\\b.*?</\\1>"), "").replace(Regex("(?i)<(br|/p|/h[1-6]|/div|/li|/tr)\\b[^>]*>"), "\n").replace(Regex("<[^>]+>"), "")
                    .replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'").replace("&amp;", "&")
                    .lines().joinToString("\n") { it.trim() }.replace(Regex("\n{3,}"), "\n\n").trim()
            }
        }.toList()
        listOfNotNull(titolo?.takeIf { it.isNotEmpty() }).plus(capitoli).joinToString("\n\n\n").take(2 shl 20)
    }

    internal fun chiave(f: File) = MessageDigest.getInstance("SHA-1").digest((f.path + f.length() + f.lastModified()).toByteArray()).joinToString("") { "%02x".format(it) }.take(16)

    /**
     * Il PDF da mostrare: il file stesso, o la sua copia PDF fatta da LibreOffice (profilo suo, non quello dell'utente).
     * Una pagina HTML passa prima da [Html.pulita] (niente script né rete; figure e fogli di stile accanto dentro la
     * pagina): [vicini] = la cartella del file è davvero la sua (un file del PC), non la cache dei file scaricati.
     */
    fun pdf(f: File, vicini: Boolean = true): File {
        if (Tipi.catOfName(f.name) == Cat.PDF) return f
        val dir = File(cache, chiave(f))
        if (modo(f.name) != Modo.PAGINA) return converti(f, dir)
        val out = File(dir, "pagina.pdf")
        if (out.isFile && out.length() > 0) return out
        dir.mkdirs()
        val h = File(dir, "pagina.html"); h.writeText(Html.pulita(Html.leggi(f), if (vicini) f.parentFile else null))
        return converti(h, dir)
    }

    /** Il corpo HTML di un'email in PDF (le figure cid: dentro, niente dalla rete). */
    fun posta(eml: File, m: Posta.Messaggio): File {
        val dir = File(cache, chiave(eml)); val out = File(dir, "messaggio.pdf")
        if (out.isFile && out.length() > 0) return out
        dir.mkdirs()
        val h = File(dir, "messaggio.html"); h.writeText(Html.pulita(m.html ?: "", null, m.figure))
        return converti(h, dir)
    }

    private fun converti(f: File, dir: File): File {
        val out = File(dir, f.nameWithoutExtension + ".pdf")
        if (out.isFile && out.length() > 0) return out
        dir.mkdirs()
        val profilo = File(cache, "libreoffice-profilo").toURI().toString()
        val p = try {
            ProcessBuilder("soffice", "-env:UserInstallation=$profilo", "--headless", "--convert-to", "pdf", "--outdir", dir.path, f.path)
                .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
        } catch (_: java.io.IOException) { throw java.io.IOException("LibreOffice isn't installed, so this can't be shown here") }
        if (!p.waitFor(120, TimeUnit.SECONDS)) { p.destroyForcibly(); throw java.io.IOException("This document takes too long to prepare") }
        if (!out.isFile || out.length() == 0L) throw java.io.IOException("This document can't be shown here")
        return out
    }

    /** Le pagine del PDF (0 = non si legge); [codice] = la password di un PDF protetto. */
    fun quante(pdf: File, codice: Sfoglia.Codice? = null): Int = try {
        val p = ProcessBuilder(listOf("pdfinfo") + (codice?.argomenti() ?: emptyList()) + pdf.path).redirectErrorStream(true).start()
        val t = p.inputStream.bufferedReader().readText(); p.waitFor(20, TimeUnit.SECONDS)
        Regex("Pages:\\s+(\\d+)").find(t)?.groupValues?.get(1)?.toInt() ?: 0
    } catch (_: Exception) { 0 }

    /**
     * La pagina [n] (da 1) in PNG, in cache. Un PDF con password non va in cache: la pagina aperta non resta sul disco
     * in chiaro, si disegna ogni volta.
     */
    fun pagina(pdf: File, n: Int, codice: Sfoglia.Codice? = null): ImageBitmap? {
        val dir = File(cache, chiave(pdf)); dir.mkdirs()
        val png = File(dir, if (codice == null) "p$n.png" else "aperta-$n-${ProcessHandle.current().pid()}-${System.nanoTime()}.png")
        if (!png.isFile) {
            val base = File(dir, "tmp-$n-${ProcessHandle.current().pid()}-${System.nanoTime()}")
            val p = ProcessBuilder(listOf("pdftoppm", "-r", "110", "-f", "$n", "-l", "$n", "-png", "-singlefile") + (codice?.argomenti() ?: emptyList()) + listOf(pdf.path, base.path))
                .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
            if (!p.waitFor(60, TimeUnit.SECONDS)) { p.destroyForcibly(); return null }
            val fatto = File(base.path + ".png")
            if (p.exitValue() != 0 || !fatto.isFile || !fatto.renameTo(png)) { fatto.delete(); return null }
        }
        return try { SkImage.makeFromEncoded(png.readBytes()).toComposeImageBitmap() } catch (_: Exception) { null }
        finally { if (codice != null) png.delete() }
    }

    /** Il testo da leggere: al massimo 2 MB, come il Viewer per i file grandi. */
    fun testo(f: File): String = f.inputStream().use { i -> String(i.readNBytes(2 shl 20), Charsets.UTF_8) }

    /** Il testo di un HTML senza i tag (il corpo di un'email quando la pagina disegnata non si può fare). */
    fun senzaTag(h: String): String = h.substringAfter("<body", h).substringAfter('>').replace(Regex("(?is)<(script|style|head)\\b.*?</\\1>"), "")
        .replace(Regex("(?i)<(br|/p|/h[1-6]|/div|/li|/tr)\\b[^>]*>"), "\n").replace(Regex("<[^>]+>"), "")
        .replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'").replace("&amp;", "&")
        .lines().joinToString("\n") { it.trim() }.replace(Regex("\n{3,}"), "\n\n").trim()
}

/**
 * Le pagine di un PDF una sotto l'altra, disegnate quando arrivano sullo schermo ([codice] di un PDF protetto,
 * [giro] la rotazione, [scure] le pagine scure, [segni] le occorrenze della ricerca per pagina, [qui] quella corrente).
 */
private fun LazyListScope.fogli(pdf: File, pagine: Int, codice: Sfoglia.Codice? = null, giro: Int = 0, scure: Boolean = false,
                                 indice: List<Sfoglia.Foglio>? = null, segni: Map<Int, List<Sfoglia.Trovato>> = emptyMap(), qui: Sfoglia.Trovato? = null) {
    items((1..pagine).toList(), key = { it }) { n ->
        var img by remember(pdf, n, codice) { mutableStateOf<ImageBitmap?>(null) }
        LaunchedEffect(pdf, n, codice) { img = withContext(Dispatchers.IO) { Pagine.pagina(pdf, n, codice) } }
        val dritta = img
        val i = remember(dritta, giro) { dritta?.let { Sfoglia.ruota(it, giro) } }
        val storta = giro % 180 == 90
        if (i == null) Box(Modifier.fillMaxWidth().aspectRatio(if (storta) 1 / 0.707f else 0.707f).background(Tinte.carta), contentAlignment = Alignment.Center) { Text("$n", color = Tinte.inkMuted, fontFamily = Caratteri.mono) }
        else Box(Modifier.fillMaxWidth().aspectRatio(i.width.toFloat() / i.height)) {
            Image(i, "page $n", Modifier.fillMaxSize(), contentScale = ContentScale.Fit, colorFilter = if (scure) Sfoglia.scuro else null)
            // le occorrenze sopra la pagina (non scurite): oro, quella corrente inchiostro (audit §10: il vermiglio è dell'errata)
            val qui_ = segni[n].orEmpty(); val f = indice?.getOrNull(n - 1)
            if (qui_.isNotEmpty() && f != null && f.larghezza > 0) {
                val (pw, ph) = if (storta) f.altezza to f.larghezza else f.larghezza to f.altezza
                Canvas(Modifier.matchParentSize().semantics { contentDescription = "${qui_.size} " + (if (qui_.size == 1) "match" else "matches") + " on page $n" }) {
                    val sx = size.width / pw; val sy = size.height / ph
                    for (t in qui_) for (r0 in t.riquadri) {
                        val r = Sfoglia.gira(r0, f.larghezza, f.altezza, giro)
                        drawRect(if (t === qui) Tinte.trovatoQui else Tinte.trovato, Offset(r.x0 * sx - 1, r.y0 * sy - 1), Size((r.x1 - r.x0) * sx + 2, (r.y1 - r.y0) * sy + 2))
                    }
                }
            }
        }
    }
}

/**
 * [apri]: un file tirato fuori da questo documento (allegato di un'email, voce di un archivio) da aprire sopra, col
 * visore dell'app ([DentroFile]). [cestina] null = niente «Delete» (una copia in cache, non un file dell'utente).
 */
@Composable
fun Documento(drive: CloudDrive, e: CloudEntry, azioni: List<ContextMenuItem>, chiudi: () -> Unit, cestina: (() -> Unit)?, apri: (File) -> Unit = {}) {
    val modo = remember(e.ref) { Pagine.modo(e.name) }
    var file by remember(e.ref) { mutableStateOf<File?>(null) }
    var pdf by remember(e.ref) { mutableStateOf<File?>(null) }
    var pagine by remember(e.ref) { mutableStateOf(0) }
    var testo by remember(e.ref) { mutableStateOf<String?>(null) }
    var figura by remember(e.ref) { mutableStateOf<ImageBitmap?>(null) }
    var letto by remember(e.ref) { mutableStateOf(false) }
    var errore by remember(e.ref) { mutableStateOf<String?>(null) }
    var posta by remember(e.ref) { mutableStateOf<Posta.Messaggio?>(null) }
    var voci by remember(e.ref) { mutableStateOf<List<Archivio.Voce>?>(null) }
    // una riga sotto l'intestazione: «Opening…», o perché un allegato/una voce non si apre, o perché l'HTML non si disegna
    var stato by remember(e.ref) { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    // #uf30, gli strumenti del visore PDF del telefono: cerca, vai a pagina, pagine scure, ruota, password
    val strumenti = modo == Pagine.Modo.PDF || modo == Pagine.Modo.PAGINA
    val cercabileTesto = modo == Pagine.Modo.TESTO || modo == Pagine.Modo.LIBRO || modo == Pagine.Modo.NIENTE
    var codice by remember(e.ref) { mutableStateOf<Sfoglia.Codice?>(null) }
    // il PDF che chiede la password; [sbagliata] = la domanda dopo una password che non apre
    var chiuso by remember(e.ref) { mutableStateOf<File?>(null) }
    var sbagliata by remember(e.ref) { mutableStateOf(false) }
    var giro by remember(e.ref) { mutableStateOf(0) }
    var scure by remember { mutableStateOf(Sfoglia.scure()) }
    // la striscia aperta sotto l'intestazione: «cerca» o «vai» (a pagina), null nessuna
    var striscia by remember(e.ref) { mutableStateOf<String?>(null) }
    var cosa by remember(e.ref) { mutableStateOf("") }
    var cercato by remember(e.ref) { mutableStateOf("") }
    var numero by remember(e.ref) { mutableStateOf("") }
    var indice by remember(e.ref) { mutableStateOf<List<Sfoglia.Foglio>?>(null) }
    var trovati by remember(e.ref) { mutableStateOf<List<Sfoglia.Trovato>>(emptyList()) }
    var nelTesto by remember(e.ref) { mutableStateOf<List<Int>>(emptyList()) }
    var corrente by remember(e.ref) { mutableStateOf(-1) }
    val lista = remember(e.ref) { LazyListState() }
    val scorri = remember(e.ref) { ScrollState(0) }
    var disposto by remember(e.ref) { mutableStateOf<TextLayoutResult?>(null) }
    val quanteTrovate = if (strumenti) trovati.size else nelTesto.size
    val fuoco = remember { FocusRequester() }

    /** Porta l'occorrenza corrente sullo schermo, a un terzo dall'alto (come il salto di pdf.js). */
    suspend fun salta() {
        if (strumenti) {
            val t = trovati.getOrNull(corrente) ?: return
            val i = t.pagina - 1
            lista.scrollToItem(i)
            val f = indice?.getOrNull(i); val info = lista.layoutInfo.visibleItemsInfo.firstOrNull { it.index == i }
            if (f != null && info != null && t.riquadri.isNotEmpty() && f.altezza > 0) {
                val r = Sfoglia.gira(t.riquadri[0], f.larghezza, f.altezza, giro)
                val ph = if (giro % 180 == 90) f.larghezza else f.altezza
                val giu = (r.y0 / ph * info.size - lista.layoutInfo.viewportSize.height / 3f).toInt()
                if (giu > 0) lista.scrollToItem(i, giu)
            }
        } else {
            val o = nelTesto.getOrNull(corrente) ?: return
            val l = disposto ?: return
            if (o >= l.layoutInput.text.length) return
            scorri.animateScrollTo((l.getBoundingBox(o).top - scorri.viewportSize / 3f).toInt().coerceIn(0, scorri.maxValue))
        }
    }
    fun passo(indietro: Boolean) {
        if (quanteTrovate == 0) return
        corrente = (corrente + (if (indietro) -1 else 1)).mod(quanteTrovate)
        scope.launch { salta() }
    }
    fun chiudiRicerca() { striscia = null; cosa = ""; cercato = ""; trovati = emptyList(); nelTesto = emptyList(); corrente = -1 }
    fun vaiA() {
        val n = numero.toIntOrNull() ?: return
        striscia = null
        scope.launch { lista.scrollToItem(n.coerceIn(1, maxOf(1, pagine)) - 1) }
    }
    // la ricerca parte 300 ms dopo l'ultima lettera, come il telefono; l'indice delle parole si fa una volta sola
    LaunchedEffect(e.ref, cosa, pdf, codice, testo) {
        if (cosa.isBlank()) { trovati = emptyList(); nelTesto = emptyList(); corrente = -1; cercato = ""; return@LaunchedEffect }
        delay(300)
        if (strumenti) {
            val p = pdf ?: return@LaunchedEffect
            val ind = indice ?: withContext(Dispatchers.IO) { Sfoglia.fogli(p, codice) }.also { indice = it }
            val t = withContext(Dispatchers.Default) { Sfoglia.cerca(ind, cosa) }
            trovati = t
            // dalla pagina che si sta guardando in giù, come pdf.js
            val da = lista.firstVisibleItemIndex + 1
            corrente = if (t.isEmpty()) -1 else t.indexOfFirst { it.pagina >= da }.let { if (it < 0) 0 else it }
        } else {
            val t = testo ?: return@LaunchedEffect
            nelTesto = withContext(Dispatchers.Default) { Sfoglia.occorrenze(t, cosa) }
            corrente = if (nelTesto.isEmpty()) -1 else 0
        }
        cercato = cosa
        if (corrente >= 0) salta()
    }
    fun tiraFuori(nome: String, come: (File) -> File) {
        stato = "Opening «$nome»…"
        scope.launch {
            try { val x = withContext(Dispatchers.IO) { come(file!!) }; stato = null; apri(x) }
            catch (x: Exception) { stato = Sbagli.riga("«$nome» can't be opened", x, pc = true) }
        }
    }
    LaunchedEffect(e.ref) {
        try {
            val f = withContext(Dispatchers.IO) { if (drive is DiscoPc) File(e.ref) else Apri.scarica(drive, e) }
            file = f
            when (modo) {
                Pagine.Modo.PDF, Pagine.Modo.PAGINA -> {
                    val p = withContext(Dispatchers.IO) { Pagine.pdf(f, drive is DiscoPc) }
                    // un PDF protetto chiede la password prima di mostrarsi (passwordDialog del telefono)
                    if (withContext(Dispatchers.IO) { Sfoglia.prova(p) } == Sfoglia.Esito.SERVE_PASSWORD) chiuso = p
                    else withContext(Dispatchers.IO) { Pagine.quante(p) }.let { n -> pdf = p; pagine = n; if (n == 0) errore = "This document can't be shown here" }
                }
                Pagine.Modo.TESTO -> testo = withContext(Dispatchers.IO) { Pagine.testo(f) }
                Pagine.Modo.ELENCO -> voci = withContext(Dispatchers.IO) { Archivio.voci(f) }
                Pagine.Modo.POSTA -> {
                    val m = withContext(Dispatchers.IO) { Posta.leggi(f) }
                    posta = m
                    // il corpo HTML disegnato come una pagina; finché si prepara (o se non si può) il testo del messaggio
                    if (m.html != null) try {
                        withContext(Dispatchers.IO) { Pagine.posta(f, m).let { p -> p to Pagine.quante(p) } }.let { (p, n) -> if (n > 0) { pdf = p; pagine = n } else stato = "The formatted message can't be shown: this is its text" }
                    } catch (x: Exception) { System.err.println("151Storage: posta: $x"); stato = "The formatted message can't be shown: this is its text" }
                }
                Pagine.Modo.LIBRO -> testo = withContext(Dispatchers.IO) { Pagine.libro(f) }
                Pagine.Modo.IMMAGINE -> withContext(Dispatchers.IO) { Pagine.immagine(f) }.let { figura = it; if (it == null) errore = "This image can't be shown here" }
                // un tipo che non conosciamo ma che è testo si legge (come il Viewer del telefono); il resto: il messaggio
                Pagine.Modo.NIENTE -> testo = withContext(Dispatchers.IO) { if (Pagine.sembraTesto(f)) Pagine.testo(f) else null }
                Pagine.Modo.AUDIO -> {}
            }
            letto = true
        } catch (x: Exception) { errore = Sbagli.riga("This document can't be shown here", x, drive is DiscoPc) }
    }
    // Ctrl+F cerca, Ctrl+G vai a pagina (i tasti del PC per i due comandi del menu del telefono)
    LaunchedEffect(e.ref) { try { fuoco.requestFocus() } catch (_: Exception) {} }
    // fondo pieno come il visore
    val lento by produceState(false, e.ref) { kotlinx.coroutines.delay(Moto.PAROLA_DI_ATTESA); value = true }
    val attesa = if (lento) "Opening…" else ""
    Box(Modifier.fillMaxSize().background(Tinte.fondoVisore).focusRequester(fuoco).focusable().onKeyEvent { k ->
        if (k.type != KeyEventType.KeyDown || !k.isCtrlPressed) false
        else if (k.key == Key.F && ((strumenti && pagine > 0) || (cercabileTesto && testo != null))) { striscia = "cerca"; true }
        else if (k.key == Key.G && strumenti && pagine > 1) { numero = ""; striscia = "vai"; true }
        else false
    }) {
        Box(Modifier.fillMaxSize().padding(top = 60.dp, bottom = 58.dp), contentAlignment = Alignment.TopCenter) {
            when {
                // il motivo in una frase al centro (Garamond); «Opening…» solo dopo 400 ms
                errore != null -> Text(errore!!, Modifier.align(Alignment.Center).widthIn(max = 520.dp), color = Tinte.inkMuted, style = Testo.prosa, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                modo == Pagine.Modo.IMMAGINE -> figura?.let { Image(it, e.name, Modifier.fillMaxSize().padding(horizontal = 40.dp), contentScale = ContentScale.Fit) }
                    ?: Text(attesa, Modifier.align(Alignment.Center), color = Tinte.inkMuted, fontFamily = Caratteri.mono, fontSize = Testo.meta)
                modo == Pagine.Modo.NIENTE && testo == null && letto -> Text("This kind of file can't be shown here: More › Open with…", Modifier.align(Alignment.Center), color = Tinte.inkMuted, style = Testo.prosa)
                modo == Pagine.Modo.AUDIO -> file?.let { LettoreVideo(it.path, {}, Modifier.fillMaxWidth().height(120.dp).align(Alignment.Center), visore = true) }
                    ?: Text(attesa, Modifier.align(Alignment.Center), color = Tinte.inkMuted, fontFamily = Caratteri.mono, fontSize = Testo.meta)
                modo == Pagine.Modo.POSTA -> posta?.let { m ->
                    LazyColumn(Modifier.widthIn(max = 980.dp).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(vertical = 8.dp)) {
                        item(key = "testa") {
                            Column(Modifier.fillMaxWidth().background(Tinte.carta).padding(22.dp)) {
                                Text(m.oggetto.ifBlank { "(no subject)" }, fontFamily = Caratteri.archivo, fontSize = Testo.headline, color = Tinte.ink)
                                Spacer(Modifier.height(10.dp))
                                for ((k, v) in listOf("From" to m.da, "To" to m.a, "Cc" to m.cc, "Date" to m.data)) if (v.isNotBlank()) Row(Modifier.padding(vertical = 2.dp)) {
                                    Text(k, Modifier.width(56.dp), fontFamily = Caratteri.mono, fontSize = Testo.meta, color = Tinte.inkMuted)
                                    SelectionContainer { Text(v, fontFamily = Caratteri.archivo, fontSize = Testo.label, color = Tinte.ink) }
                                }
                            }
                        }
                        if (m.allegati.isNotEmpty()) item(key = "allegati") {
                            Column(Modifier.fillMaxWidth().background(Tinte.carta).padding(vertical = 12.dp)) {
                                Text(if (m.allegati.size == 1) "1 attachment" else "${m.allegati.size} attachments", Modifier.padding(horizontal = 22.dp), fontFamily = Caratteri.mono, fontSize = Testo.meta, color = Tinte.inkMuted)
                                m.allegati.forEachIndexed { i, a ->
                                    Row(Modifier.fillMaxWidth().clickable { tiraFuori(a.nome) { Posta.estrai(it, i, a) } }.mano().padding(horizontal = 22.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Text(a.nome, Modifier.weight(1f), fontFamily = Caratteri.archivo, fontSize = Testo.body, color = Tinte.ink, maxLines = 1)
                                        Text(misura(a.dati.size.toLong()), fontFamily = Caratteri.mono, fontSize = Testo.meta, color = Tinte.inkMuted)
                                    }
                                }
                            }
                        }
                        stato?.let { s -> item(key = "stato") { Text(s, Modifier.padding(horizontal = 4.dp), fontFamily = Caratteri.mono, fontSize = Testo.meta, color = Tinte.inkMuted) } }
                        val p = pdf
                        if (p != null) fogli(p, pagine)
                        else item(key = "corpo") {
                            val t = m.testo ?: if (m.html != null && stato == null) null else m.html?.let { Pagine.senzaTag(it) }
                            if (t == null) Text("Preparing the message…", Modifier.padding(22.dp), fontFamily = Caratteri.mono, color = Tinte.inkMuted)
                            else SelectionContainer(Modifier.fillMaxWidth().background(Tinte.carta).padding(22.dp)) {
                                Text(t.ifBlank { "(empty message)" }, fontFamily = Caratteri.archivo, fontSize = Testo.body, color = Tinte.ink)
                            }
                        }
                    }
                } ?: Text(attesa, Modifier.align(Alignment.Center), color = Tinte.inkMuted, fontFamily = Caratteri.mono, fontSize = Testo.meta)
                modo == Pagine.Modo.ELENCO -> voci?.let { l ->
                    // ogni voce si apre col visore dell'app (tirata fuori in cache), le cartelle no
                    LazyColumn(Modifier.widthIn(max = 980.dp).fillMaxHeight().background(Tinte.carta), contentPadding = PaddingValues(vertical = 12.dp)) {
                        item(key = "quante") { Text((if (l.size == 1) "1 item" else "${l.size} items") + if (l.size >= 5000) " (the first 5000)" else "", Modifier.padding(horizontal = 22.dp, vertical = 6.dp), fontFamily = Caratteri.mono, fontSize = Testo.meta, color = Tinte.inkMuted) }
                        stato?.let { s -> item(key = "stato") { Text(s, Modifier.padding(horizontal = 22.dp, vertical = 6.dp), fontFamily = Caratteri.mono, fontSize = Testo.meta, color = Tinte.vermilion) } }
                        itemsIndexed(l, key = { i, _ -> i }) { i, v ->
                            Row(Modifier.fillMaxWidth().then(if (v.cartella) Modifier else Modifier.clickable { tiraFuori(Archivio.nomeSicuro(v.nome)) { Archivio.estrai(it, i, v) } }.mano())
                                .padding(horizontal = 22.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(v.nome, Modifier.weight(1f), fontFamily = Caratteri.mono, fontSize = Testo.label, color = if (v.cartella) Tinte.inkMuted else Tinte.ink, maxLines = 1)
                                if (v.misura >= 0) Text(misura(v.misura), Modifier.padding(start = 12.dp), fontFamily = Caratteri.mono, fontSize = Testo.meta, color = Tinte.inkMuted)
                            }
                        }
                    }
                } ?: Text(attesa, Modifier.align(Alignment.Center), color = Tinte.inkMuted, fontFamily = Caratteri.mono, fontSize = Testo.meta)
                modo == Pagine.Modo.TESTO || modo == Pagine.Modo.LIBRO || modo == Pagine.Modo.NIENTE -> testo?.let { t ->
                    // le occorrenze della ricerca evidenziate nel testo, la corrente in vermiglio
                    val lungo = Sfoglia.lunghezza(cercato)
                    val segnato = remember(t, nelTesto, corrente, lungo) {
                        buildAnnotatedString {
                            append(t)
                            if (lungo > 0) nelTesto.forEachIndexed { k, o -> addStyle(SpanStyle(background = if (k == corrente) Tinte.trovatoQui else Tinte.trovato, color = if (k == corrente) Tinte.board else androidx.compose.ui.graphics.Color.Unspecified), o, minOf(t.length, o + lungo)) }
                        }
                    }
                    SelectionContainer(Modifier.widthIn(max = 980.dp).fillMaxHeight().background(Tinte.carta).verticalScroll(scorri).padding(22.dp)) {
                        Text(segnato, fontFamily = Caratteri.mono, fontSize = Testo.label, color = Tinte.ink, onTextLayout = { disposto = it })
                    }
                } ?: Text(attesa, Modifier.align(Alignment.Center), color = Tinte.inkMuted, fontFamily = Caratteri.mono, fontSize = Testo.meta)
                pdf == null -> Text(when { !lento -> ""; Tipi.catOfName(e.name) == Cat.PDF -> "Opening…"; modo == Pagine.Modo.PAGINA -> "Preparing the page…"; else -> "Preparing the document…" },
                    Modifier.align(Alignment.Center), color = Tinte.inkMuted, fontFamily = Caratteri.mono, fontSize = Testo.meta)
                else -> LazyColumn(Modifier.widthIn(max = 980.dp).fillMaxHeight(), state = lista, verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(vertical = 8.dp)) {
                    fogli(pdf!!, pagine, codice, giro, scure, indice, trovati.groupBy { it.pagina }, trovati.getOrNull(corrente))
                }
            }
        }
        // in alto il nome e le pagine, in basso la barra del telefono: Share · Download/Upload · Delete · Info · More
        // la barra velata al 90% della tavolozza, l'icona vera per chiudere
        Row(Modifier.fillMaxWidth().align(Alignment.TopStart).background(Tinte.velo90).padding(horizontal = Spazi.largo, vertical = Spazi.piccolo), verticalAlignment = Alignment.CenterVertically) {
            Bottone("", "ic_close", aiuto = "Close (Esc)") { chiudi() }
            Spacer(Modifier.width(Spazi.largo))
            Column(Modifier.weight(1f)) {
                Text(e.name, fontFamily = Caratteri.archivo, fontWeight = FontWeight.Medium, fontSize = Testo.title, color = Tinte.ink, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.MiddleEllipsis)
                Text(listOfNotNull(tipoDi(e.name), if (pagine > 0) "${numero(pagine)} " + (if (pagine == 1) "page" else "pages") else null,
                    voci?.size?.let { n -> if (n == 1) "1 item" else "${numero(n)} items" }, if (e.size >= 0) misura(e.size) else null).joinToString(" · "),
                    fontFamily = Caratteri.mono, fontSize = Testo.meta, color = Tinte.inkMuted)
            }
            // gli strumenti del menu del visore del telefono: Search · Go to page · Dark pages · Rotate
            Row(horizontalArrangement = Arrangement.spacedBy(Spazi.piccolo), verticalAlignment = Alignment.CenterVertically) {
                if ((strumenti && pagine > 0) || (cercabileTesto && testo != null)) {
                    // la striscia chiusa con una ricerca ancora accesa: il conto e le frecce restano qui
                    if (cercato.isNotBlank() && striscia != "cerca") {
                        Text(if (quanteTrovate == 0) "No matches" else "${corrente + 1} of $quanteTrovate", fontFamily = Caratteri.mono, fontSize = Testo.meta, color = Tinte.inkMuted)
                        Tocco("ic_up", "Previous match") { passo(true) }
                        Tocco("ic_down", "Next match") { passo(false) }
                        Tocco("ic_close", "Close search") { chiudiRicerca() }
                    }
                    Bottone("FIND", "ic_search") { striscia = "cerca" }
                }
                if (strumenti && pagine > 1) Bottone("GO TO") { numero = ""; striscia = "vai" }
                if (strumenti && pagine > 0) {
                    Bottone(if (scure) "LIGHT PAGES" else "DARK PAGES") { scure = !scure; Sfoglia.salvaScure(scure) }
                    Bottone("ROTATE", "ic_rotate") { giro = (giro + 90) % 360 }
                }
            }
        }
        when (striscia) {
            "cerca" -> StrisciaCampo(cosa, { cosa = it }, "Find in document", { striscia = null; try { fuoco.requestFocus() } catch (_: Exception) {} },
                { indietro -> if (cercato == cosa) passo(indietro) }) {
                Text(when { cosa.isBlank() || cercato != cosa -> ""; quanteTrovate == 0 -> "No matches"; else -> "${corrente + 1} of $quanteTrovate" },
                    Modifier.widthIn(min = 96.dp), fontFamily = Caratteri.mono, fontSize = Testo.meta, color = Tinte.inkMuted)
                Tocco("ic_up", "Previous match") { passo(true) }
                Tocco("ic_down", "Next match") { passo(false) }
                Tocco("ic_close", "Close search") { chiudiRicerca(); try { fuoco.requestFocus() } catch (_: Exception) {} }
            }
            "vai" -> StrisciaCampo(numero, { numero = it }, "${lista.firstVisibleItemIndex + 1}", { striscia = null; try { fuoco.requestFocus() } catch (_: Exception) {} },
                { vaiA(); try { fuoco.requestFocus() } catch (_: Exception) {} }, numeri = true) {
                Text("Page (1–$pagine)", fontFamily = Caratteri.mono, fontSize = Testo.meta, color = Tinte.inkMuted)
                Bottone("GO") { vaiA(); try { fuoco.requestFocus() } catch (_: Exception) {} }
            }
        }
        // il PDF chiede la password: la stessa domanda del telefono, «Wrong password» se non apre
        chiuso?.let { p ->
            var parola by remember(p) { mutableStateOf("") }
            // il campo pronto a scrivere, anche dopo una password sbagliata
            val campo = remember { FocusRequester() }
            LaunchedEffect(sbagliata) { try { campo.requestFocus() } catch (_: Exception) {} }
            fun prova() {
                val pw = parola
                scope.launch {
                    val c = withContext(Dispatchers.IO) { Sfoglia.apri(p, pw) }
                    if (c == null) { sbagliata = true; parola = "" }
                    else {
                        val n = withContext(Dispatchers.IO) { Pagine.quante(p, c) }
                        codice = c; chiuso = null; sbagliata = false; pdf = p; pagine = n
                        if (n == 0) errore = "This document can't be shown here"
                    }
                }
            }
            CopriVideo()   // il dialogo sopra il video (la tela di mpv è una finestra a parte)
            Dialogo({}, "Protected PDF",
                conferma = { BottoneDialogo("OK", Peso.Primario) { prova() } },
                annulla = { BottoneDialogo("Cancel") { chiuso = null; errore = "Password-protected PDF." } }) {
                    Column(verticalArrangement = Arrangement.spacedBy(Spazi.medio)) {
                        // «Wrong password» resta vermiglio: è un errore vero (audit §2)
                        if (sbagliata) Spiega("Wrong password, try again.", colore = Tinte.vermilion)
                        OutlinedTextField(parola, { parola = it }, label = { Text("Password", fontFamily = Caratteri.archivo) }, singleLine = true, shape = Forme.taglio,
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.testTag("campo-documento").focusRequester(campo).scrive().onPreviewKeyEvent { k -> if (k.type == KeyEventType.KeyDown && (k.key == Key.Enter || k.key == Key.NumPadEnter)) { prova(); true } else false })
                    }
            }
        }
        Row(Modifier.fillMaxWidth().align(Alignment.BottomStart).background(Tinte.velo90).padding(horizontal = Spazi.largo, vertical = Spazi.piccolo),
            horizontalArrangement = Arrangement.spacedBy(Spazi.piccolo, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
            val condividi = azioni.firstOrNull { it.label == "Share" }
            val su = azioni.firstOrNull { it.label == "Download" || it.label.startsWith("Upload") }
            val info = azioni.firstOrNull { it.label == "Info" }
            val altre = azioni.filter { it !== su && it !== info && it !== condividi && !it.label.endsWith("trash") }
            condividi?.let { v -> Bottone("SHARE", "ic_share") { v.onClick() } }
            su?.let { v -> Bottone(if (v.label == "Download") "DOWNLOAD" else "UPLOAD", if (v.label == "Download") "ic_download" else "ic_upload") { v.onClick() } }
            cestina?.let { c -> Bottone("DELETE", "ic_delete") { c() } }
            info?.let { v -> Bottone("INFO", "ic_info") { v.onClick() } }
            if (altre.isNotEmpty()) Box {
                var aperto by remember { mutableStateOf(false) }
                Bottone("MORE", "ic_more") { aperto = true }
                DropdownMenu(aperto, { aperto = false }, containerColor = Tinte.raised, shape = Forme.taglio) {
                    for (v in altre) DropdownMenuItem(text = { Text(v.label, color = Tinte.ink, fontFamily = Caratteri.archivo, fontSize = Testo.label) }, onClick = { aperto = false; v.onClick() }, modifier = Modifier.mano())
                }
            }
        }
    }
}
