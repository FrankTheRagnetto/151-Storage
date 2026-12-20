package com.the151universe.storage.pc

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.foundation.focusable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.the151universe.storage.CloudDrive
import com.the151universe.storage.CloudEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch

/**
 * Invio = il gesto principale del dialogo, Esc =
 * annulla. Sta sul contenitore del dialogo: la casella col fuoco lo passa prima a lui ([onPreviewKeyEvent]).
 */
fun Modifier.invioEsc(ok: () -> Unit, annulla: () -> Unit): Modifier = this.onPreviewKeyEvent { k ->
    if (k.type != androidx.compose.ui.input.key.KeyEventType.KeyDown) false
    else if (k.key == androidx.compose.ui.input.key.Key.Enter || k.key == androidx.compose.ui.input.key.Key.NumPadEnter) { ok(); true }
    else if (k.key == androidx.compose.ui.input.key.Key.Escape) { annulla(); true }
    else false
}

/**
 * la tela di mpv è una finestra
 * a parte e copre tutto ciò che Compose disegna. Ogni dialogo la conta; finché ce n'è uno aperto la tela esce di scena.
 */
object Coperture { var aperte by mutableStateOf(0) }

@Composable
fun CopriVideo() { DisposableEffect(Unit) { Coperture.aperte++; onDispose { Coperture.aperte-- } } }

/** Un dialogo senza casella col fuoco: un punto invisibile lo prende, così Invio ed Esc arrivano al dialogo. */
@Composable
fun FuocoDialogo() {
    val f = remember { androidx.compose.ui.focus.FocusRequester() }
    Box(Modifier.size(1.dp).focusRequester(f).focusable())
    LaunchedEffect(Unit) { try { f.requestFocus() } catch (_: Exception) {} }
}

/** Rinomina: il nome di prima già scritto, l'estensione fuori dalla scelta come sul telefono. */
@Composable
fun Rinomina(e: CloudEntry, chiudi: () -> Unit, fatto: (String) -> Unit) {
    CopriVideo()
    var nome by remember { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(e.name,
        androidx.compose.ui.text.TextRange(0, if (e.isDir) e.name.length else e.name.lastIndexOf('.').takeIf { it > 0 } ?: e.name.length))) }
    val fuoco = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(Unit) { try { fuoco.requestFocus() } catch (_: Exception) {} }
    // il dialogo dell'app, il «sì» inchiostro (rinominare non distrugge niente)
    Dialogo(chiudi, "Rename",
        conferma = { BottoneDialogo("Rename", Peso.Primario) { nome.text.trim().takeIf { it.isNotEmpty() && it != e.name }?.let(fatto) ?: chiudi() } },
        annulla = { BottoneDialogo("Cancel") { chiudi() } }) {
        OutlinedTextField(nome, { nome = it }, singleLine = true, modifier = Modifier.focusRequester(fuoco).fillMaxWidth().scrive()
            .invioEsc({ nome.text.trim().takeIf { it.isNotEmpty() && it != e.name }?.let(fatto) ?: chiudi() }, chiudi),
            shape = Forme.taglio, textStyle = androidx.compose.ui.text.TextStyle(color = Tinte.ink, fontFamily = Caratteri.archivo, fontSize = Testo.body))
    }
}

/** «New folder», come sul telefono: un nome e OK. */
@Composable
fun NuovaCartella(chiudi: () -> Unit, fatto: (String) -> Unit) {
    CopriVideo()
    var nome by remember { mutableStateOf("") }
    val fuoco = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(Unit) { try { fuoco.requestFocus() } catch (_: Exception) {} }
    Dialogo(chiudi, "New folder",
        conferma = { BottoneDialogo("OK", Peso.Primario) { nome.trim().takeIf { it.isNotEmpty() }?.let(fatto) ?: chiudi() } },
        annulla = { BottoneDialogo("Cancel") { chiudi() } }) {
        OutlinedTextField(nome, { nome = it }, singleLine = true, placeholder = { Text("Folder name", color = Tinte.inkMuted, fontFamily = Caratteri.archivo) },
            modifier = Modifier.focusRequester(fuoco).fillMaxWidth().scrive().invioEsc({ nome.trim().takeIf { it.isNotEmpty() }?.let(fatto) ?: chiudi() }, chiudi),
            shape = Forme.taglio, textStyle = androidx.compose.ui.text.TextStyle(color = Tinte.ink, fontFamily = Caratteri.archivo, fontSize = Testo.body))
    }
}

/**
 * Scegli una cartella del [drive] dove spostare o copiare: si entra con un clic, «‹» torna su. la
 * casella in cima cerca in tutte le cartelle (risultati mentre si scrive: l'elenco di tutte si fa all'apertura, il filtro
 * è in memoria, [Cartelle.filtra]); con [piu] (Move e Copy) tenere premuto, o Ctrl+clic, sceglie più cartelle e il
 * bottone le dà tutte a [piu].
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun ScegliCartella(drive: CloudDrive, titolo: String, bottone: String, chiudi: () -> Unit, piu: ((List<String>) -> Unit)? = null, scelta0: (String) -> Unit) {
    CopriVideo()
    var pila by remember { mutableStateOf(listOf(drive.rootRef to "")) }
    var cartelle by remember { mutableStateOf<List<CloudEntry>?>(null) }
    var nuova by remember { mutableStateOf(false) }
    var giro by remember { mutableStateOf(0) }
    var cerca by remember { mutableStateOf("") }
    var tutte by remember { mutableStateOf<List<String>>(emptyList()) }
    var finite by remember { mutableStateOf(false) }
    var scelte by remember { mutableStateOf<List<String>>(emptyList()) }
    val (ref, percorso) = pila.last()
    val disco = drive as? DiscoPc
    // le ultime tre destinazioni in cima, come «Move to…» del telefono (`moveDest_<tipo>`)
    val chiave = if (disco != null) "pc" else "cloud"
    val recenti = remember { UltimeCartelle.ultime(chiave) }
    val scelta: (String) -> Unit = { d -> UltimeCartelle.usata(chiave, d); scelta0(d) }
    val scope = rememberCoroutineScope()
    val finestra = androidx.compose.ui.platform.LocalWindowInfo.current
    val fuoco = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(Unit) { try { fuoco.requestFocus() } catch (_: Exception) {} }
    LaunchedEffect(ref, giro) {
        cartelle = null
        cartelle = withContext(Dispatchers.IO) { try { drive.list(ref, percorso).filter { it.isDir && !it.name.startsWith(".") } } catch (_: Exception) { emptyList() } }
    }
    // tutte le cartelle, una volta, a pezzi: la ricerca filtra in memoria
    DisposableEffect(Unit) {
        val basta = java.util.concurrent.atomic.AtomicBoolean(false)
        scope.launch(Dispatchers.IO) {
            val pezzo: (List<String>) -> Unit = { l -> scope.launch { tutte = l } }
            if (disco != null) {
                val out = ArrayList<String>(); var ultimo = 0L
                disco.casa.walkTopDown().onEnter { it == disco.casa || !it.name.startsWith(".") }.forEach { f ->
                    if (basta.get()) return@forEach
                    if (f != disco.casa && f.isDirectory && !f.name.startsWith(".")) out += f.path
                    val ora = System.currentTimeMillis(); if (ora - ultimo > 200) { ultimo = ora; pezzo(out.toList()) }
                }
                pezzo(out.toList())
            } else com.the151universe.storage.Cartelle.delCloud(Lista.casa, drive, { basta.get() }, pezzo = pezzo)
            // le cartelle viste sfogliando entrano sempre (una fatta da poco non è ancora nella lista del cloud)
            scope.launch { finite = true }
        }
        onDispose { basta.set(true) }
    }
    val trovate = remember(cerca, tutte, cartelle) { com.the151universe.storage.Cartelle.filtra((tutte + (cartelle ?: emptyList()).map { if (disco != null) it.ref else it.path.trim('/') }).distinct(), cerca) }
    /** Il percorso come lo vede la pila: dalla casa sul PC, dalla radice nel cloud. */
    fun nome(p: String) = p.trimEnd('/').substringAfterLast('/').ifEmpty { "/" }
    fun dove(p: String) = (if (disco != null) p.removePrefix(disco.casa.path) else p).trim('/').substringBeforeLast('/', "").replace("/", " › ")
    fun alterna(p: String) { scelte = if (p in scelte) scelte - p else scelte + p }
    /** Entra in [p] da una ricerca: la pila si rifà dalla cima, così «‹» risale una cartella alla volta. */
    fun vaiA(p: String) = scope.launch {
        cerca = ""
        val nuovaPila = withContext(Dispatchers.IO) {
            val parti = (if (disco != null) p.removePrefix(disco.casa.path) else p).trim('/').split('/').filter { it.isNotEmpty() }
            val l = arrayListOf(drive.rootRef to "")
            for (k in parti.indices) {
                val rel = parti.take(k + 1).joinToString("/")
                val r = try { drive.resolveDir(rel, create = false) } catch (_: Exception) { null } ?: break
                l += r to (if (disco != null) r else rel)
            }
            l
        }
        pila = nuovaPila
    }
    @Composable
    fun Riga(p: String, conDove: Boolean, apri: () -> Unit) {
        val on = p in scelte
        val h = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
        val sopra by h.collectIsHoveredAsState()
        Row(Modifier.fillMaxWidth().clip(Forme.taglio).background(if (on) Tinte.rowSelected else if (sopra) Tinte.softButton else androidx.compose.ui.graphics.Color.Transparent)
            .hoverable(h).premi(
                onClick = { if (piu != null && finestra.keyboardModifiers.isCtrlPressed) alterna(p) else apri() },
                onLongClick = if (piu != null) ({ alterna(p) }) else null)
            .padding(horizontal = Spazi.piccolo, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
            // la cartella scelta ha la spunta d'inchiostro (il vermiglio è dell'errata)
            Icon(Icone[if (on) "ic_check" else "ic_folder"], null, tint = Tinte.ink, modifier = Modifier.size(20.dp)); Spacer(Modifier.width(Spazi.medio))
            Text(nome(p), color = Tinte.ink, fontFamily = Caratteri.archivo, fontSize = Testo.body, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal)
            if (conDove) { Spacer(Modifier.width(Spazi.medio)); Text(dove(p), color = Tinte.inkMuted, fontFamily = Caratteri.mono, fontSize = Testo.meta, maxLines = 1) }
        }
    }
    // #q4ns Invio: le cartelle scelte, o questa; cercando senza scelte, entra nella prima trovata
    val conferma: () -> Unit = {
        if (piu != null && scelte.isNotEmpty()) { scelte.forEach { UltimeCartelle.usata(chiave, it) }; piu(scelte) }
        else if (cerca.isBlank()) scelta(percorso)
        else trovate.firstOrNull()?.let { vaiA(it) }
    }
    Dialogo(chiudi, titolo,
        conferma = {
            // «Move here» → «Move to 3 folders» (solo Move e Copy hanno [piu])
            BottoneDialogo(if (scelte.isNotEmpty()) bottone.substringBefore(" here") + " to ${scelte.size} folder" + (if (scelte.size == 1) "" else "s") else bottone,
                Peso.Primario, attivo = scelte.isNotEmpty() || cerca.isBlank()) { conferma() }
        },
        annulla = { BottoneDialogo("Cancel") { chiudi() } }) {
            Column(Modifier.width(520.dp).height(480.dp).invioEsc(conferma, chiudi)) {
                OutlinedTextField(cerca, { cerca = it }, singleLine = true, shape = Forme.taglio, placeholder = { Text("Search folders", color = Tinte.inkMuted, fontFamily = Caratteri.archivo) },
                    leadingIcon = { Icon(Icone["ic_search"], null, tint = Tinte.inkMuted, modifier = Modifier.size(18.dp)) },
                    modifier = Modifier.focusRequester(fuoco).fillMaxWidth().scrive(),
                    textStyle = androidx.compose.ui.text.TextStyle(color = Tinte.ink, fontFamily = Caratteri.archivo, fontSize = Testo.body))
                if (piu != null) Text(
                    if (scelte.isEmpty()) "Hold a folder (or Ctrl+click) to choose more than one."
                    else "Chosen: " + scelte.joinToString(", ") { nome(it) } + " · click here to clear",
                    style = Testo.prosaPiccola, color = Tinte.inkMuted,
                    modifier = Modifier.padding(top = Spazi.piccolo).then(if (scelte.isNotEmpty()) Modifier.clickable { scelte = emptyList() }.mano() else Modifier))
                if (cerca.isNotBlank()) {
                    Spacer(Modifier.height(Spazi.piccolo))
                    if (trovate.isEmpty()) Spiega(if (finite) "No folder with that name." else "Looking through all folders…", colore = Tinte.inkMuted)
                    LazyColumn(Modifier.fillMaxSize()) {
                        items(trovate, key = { it }) { p -> Riga(p, true) { vaiA(p) } }
                        if (trovate.isNotEmpty() && !finite) item { Text("Looking through all folders…", color = Tinte.inkMuted, style = Testo.prosaPiccola, modifier = Modifier.padding(Spazi.piccolo)) }
                    }
                    return@Column
                }
                Row(Modifier.padding(top = Spazi.piccolo), verticalAlignment = Alignment.CenterVertically) {
                    // l'icona vera al posto del glifo «‹»
                    if (pila.size > 1) Suggerimento("Up one folder") {
                        Icon(Icone["ic_chevron_left"], "Up one folder", tint = Tinte.ink, modifier = Modifier.clip(Forme.taglio).clickable { pila = pila.dropLast(1) }.mano().padding(Spazi.stretto).size(24.dp))
                    }
                    Spacer(Modifier.width(Spazi.piccolo))
                    Text(if (percorso.isEmpty()) "/" else percorso.trim('/').replace("/", " › "), fontFamily = Caratteri.mono, fontSize = Testo.meta, color = Tinte.inkMuted, modifier = Modifier.weight(1f))
                    BottoneDialogo("+ New folder") { nuova = true }
                }
                if (recenti.isNotEmpty() && pila.size == 1) {
                    Etichetta("RECENT", Modifier.padding(top = Spazi.piccolo, bottom = 2.dp))
                    for (d in recenti) Riga(d, true) { scelta(d) }
                    Etichetta("ALL FOLDERS", Modifier.padding(top = Spazi.piccolo))
                }
                if (nuova) NuovaCartella({ nuova = false }) { n ->
                    nuova = false
                    val nome = n.trim().replace('/', '-')
                    scope.launch {
                        val r = withContext(Dispatchers.IO) { try { drive.resolveDir(if (disco != null) java.io.File(ref, nome).path else (percorso.trim('/') + "/" + nome).trim('/'), create = true) } catch (_: Exception) { null } }
                        if (r != null) pila = pila + (r to if (disco != null) r else (percorso.trim('/') + "/" + nome).trim('/'))
                        giro++
                    }
                }
                Spacer(Modifier.height(Spazi.piccolo))
                val l = cartelle
                // righe segnaposto ferme invece di «…»
                if (l == null) Column(verticalArrangement = Arrangement.spacedBy(Spazi.stretto)) { repeat(6) { Box(Modifier.fillMaxWidth().height(36.dp).clip(Forme.taglio).background(Tinte.sunk)) } }
                else if (l.isEmpty()) Spiega("No folders in here.", Modifier.padding(Spazi.piccolo), colore = Tinte.inkMuted)
                else LazyColumn(Modifier.fillMaxSize()) {
                    items(l, key = { it.ref }) { c -> Riga(if (disco != null) c.ref else c.path.trim('/'), false) { pila = pila + (c.ref to c.path) } }
                }
            }
    }
}

/** Le informazioni di una voce, come l'Info del telefono: che cos'è, quanto pesa, quando, dove; per una cartella del PC quanti file. */
@Composable
fun Info(e: CloudEntry, scatto: String?, chiudi: () -> Unit, stella: Boolean = false) {
    CopriVideo()
    var contenuto by remember(e.ref) { mutableStateOf<String?>(null) }
    LaunchedEffect(e.ref) {
        // una cartella del computer: i file dentro e quanto pesano (come il telefono); quelle del cloud no, sarebbe un giro lungo
        // «del computer» = percorso assoluto (anche il ref di una voce del cloud comincia con «/»: prima «0 files»)
        if (e.isDir && e.path.startsWith("/")) contenuto = withContext(Dispatchers.IO) {
            val f = java.io.File(e.ref).walkTopDown().filter { it.isFile }.toList()
            "${f.size} " + (if (f.size == 1) "file" else "files") + " · " + misura(f.sumOf { it.length() })
        }
    }
    Dialogo(chiudi, e.name, conferma = { BottoneDialogo("OK", Peso.Primario) { chiudi() } }) {
            Column(verticalArrangement = Arrangement.spacedBy(Spazi.piccolo)) {
                @Composable fun riga(k: String, v: String) = Row { Text(k, Modifier.width(90.dp), fontFamily = Caratteri.mono, fontSize = Testo.meta, color = Tinte.inkMuted); SelectionContainer { Text(v, fontFamily = Caratteri.archivo, fontSize = Testo.label, color = Tinte.ink) } }
                if (!e.isDir) riga("Kind", tipoDi(e.name))
                if (!e.isDir && e.size >= 0) riga("Size", misura(e.size))
                contenuto?.let { riga("Contains", it) }
                scatto?.let { riga("Taken", it) }
                if (e.mtime > 0) riga("Modified", conOra(e.mtime))
                riga("Where", e.path.substringBeforeLast('/', "").ifEmpty { "/" })
                if (e.path.startsWith("/") && !e.isDir && Caricati.ha(java.io.File(e.ref))) riga("", "Already in the cloud")
                if (stella) Row(verticalAlignment = Alignment.CenterVertically) {
                    Spacer(Modifier.width(90.dp)); Icon(Icone["ic_star"], null, tint = Tinte.ink, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(Spazi.stretto)); Text("In favourites", fontFamily = Caratteri.archivo, fontSize = Testo.label, color = Tinte.ink)
                }
            }
    }
}

/** «Photo JPG», «Video MP4», «Audio M4A», se no l'estensione: come `PhoneOps.kindLabel` del telefono. */
fun tipoDi(nome: String): String = com.the151universe.storage.Tipi.tipoDetto(nome) // la regola comune («Word», «Photo JPG»)

/** «7 Jun 2026, 14:32»: la regola delle date in core. */
fun conOra(t: Long): String = com.the151universe.storage.Scritte.giornoOra(t)

/** Le ultime tre cartelle dove si è spostato o copiato, per tipo (cloud, PC), in config: `destinazioni.json`. */
object UltimeCartelle {
    private val file get() = java.io.File(Casa.config, "destinazioni.json")
    fun ultime(tipo: String): List<String> = try {
        org.json.JSONObject(file.readText()).optJSONArray(tipo)?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList()
    } catch (_: Exception) { emptyList() }
    fun usata(tipo: String, d: String) = try {
        val o = try { org.json.JSONObject(file.readText()) } catch (_: Exception) { org.json.JSONObject() }
        Casa.scriviAtomico(file, o.put(tipo, org.json.JSONArray((listOf(d) + ultime(tipo).filter { it != d }).take(3))).toString())
    } catch (_: Exception) {}
}

/** «Share» del telefono sul PC: i file negli appunti come li mette il gestore dei file, da incollare dove si vuole. */
object Condividi {
    fun appunti(files: List<java.io.File>): String {
        if (files.isEmpty()) return "Nothing to share: pick files, not folders"
        val uri = files.joinToString("\r\n") { it.toURI().toString().replace("file:/", "file:///").replace("file:////", "file:///") }
        val t = object : java.awt.datatransfer.Transferable {
            val uriFlavor = java.awt.datatransfer.DataFlavor("text/uri-list;class=java.lang.String")
            override fun getTransferDataFlavors() = arrayOf(java.awt.datatransfer.DataFlavor.javaFileListFlavor, uriFlavor, java.awt.datatransfer.DataFlavor.stringFlavor)
            override fun isDataFlavorSupported(f: java.awt.datatransfer.DataFlavor) = f in transferDataFlavors
            override fun getTransferData(f: java.awt.datatransfer.DataFlavor): Any = when (f) {
                java.awt.datatransfer.DataFlavor.javaFileListFlavor -> files
                java.awt.datatransfer.DataFlavor.stringFlavor -> files.joinToString("\n") { it.path }
                else -> uri
            }
        }
        java.awt.Toolkit.getDefaultToolkit().systemClipboard.setContents(t, null)
        return "Copied ${files.size} " + (if (files.size == 1) "file" else "files") + ": paste in any app (Ctrl+V)"
    }
}

/** «Open with…» del telefono: i programmi del PC che aprono quel tipo di file (`gio mime`), col loro nome. */
object ApriCon {
    data class App(val id: String, val nome: String, val file: java.io.File)
    private fun cartelle() = (listOf(System.getenv("XDG_DATA_HOME")?.takeIf { it.isNotBlank() } ?: (System.getProperty("user.home") + "/.local/share")) +
        (System.getenv("XDG_DATA_DIRS")?.takeIf { it.isNotBlank() } ?: "/usr/local/share:/usr/share").split(':')).map { java.io.File(it, "applications") }

    fun per(nome: String): List<App> {
        val mime = com.the151universe.storage.mimePerNome(nome)
        val out = try { ProcessBuilder("gio", "mime", mime).redirectErrorStream(true).start().let { p -> p.inputStream.bufferedReader().readText().also { p.waitFor() } } } catch (_: Exception) { "" }
        val ids = out.lineSequence().dropWhile { !it.startsWith("Registered applications:") }.drop(1).takeWhile { it.startsWith("\t") }.map { it.trim() }.toList()
        return ids.mapNotNull { id ->
            val f = cartelle().map { java.io.File(it, id) }.firstOrNull { it.isFile } ?: return@mapNotNull null
            val n = f.readLines().firstOrNull { it.startsWith("Name=") }?.removePrefix("Name=") ?: id.removeSuffix(".desktop")
            App(id, n, f)
        }.distinctBy { it.nome }
    }

    fun lancia(a: App, f: java.io.File): String? {
        ProcessBuilder("gio", "launch", a.file.path, f.path).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
        return null
    }
}

@Composable
fun ScegliProgramma(nome: String, chiudi: () -> Unit, scelto: (ApriCon.App) -> Unit) {
    CopriVideo()
    var apps by remember { mutableStateOf<List<ApriCon.App>?>(null) }
    LaunchedEffect(nome) { apps = withContext(Dispatchers.IO) { ApriCon.per(nome) } }
    Dialogo(chiudi, "Open with…", conferma = { BottoneDialogo("Cancel") { chiudi() } }) {
            val l = apps
            if (l == null) Column(Modifier.width(420.dp), verticalArrangement = Arrangement.spacedBy(Spazi.stretto)) { repeat(4) { Box(Modifier.fillMaxWidth().height(36.dp).clip(Forme.taglio).background(Tinte.sunk)) } }
            else if (l.isEmpty()) Spiega("No program on this PC opens this kind of file.", colore = Tinte.inkMuted)
            else LazyColumn(Modifier.width(420.dp).heightIn(max = 420.dp)) {
                items(l, key = { it.id }) { a ->
                    Text(a.nome, color = Tinte.ink, fontFamily = Caratteri.archivo, fontSize = Testo.body,
                        modifier = Modifier.fillMaxWidth().clip(Forme.taglio).clickable { scelto(a) }.mano().padding(horizontal = Spazi.piccolo, vertical = Spazi.medio))
                }
            }
    }
}

/** I caricamenti verso il cloud, come il foglio «Uploads» del telefono: ognuno col suo stato; i falliti si riprovano o si tolgono. */
@Composable
fun Caricamenti(chiudi: () -> Unit, riprova: () -> Unit, pulisci: () -> Unit) {
    CopriVideo()
    val l = remember { Carica.lavori() }
    val falliti = l.count { it.second == "failed" }
    Dialogo(chiudi, "Uploads", conferma = {
            if (falliti > 0) { BottoneDialogo("Clear") { pulisci() }; BottoneDialogo("Try again", Peso.Primario) { riprova() } }
            if (Carica.inCorso()) BottoneDialogo("Stop all") { Carica.ferma(); chiudi() }
            BottoneDialogo("OK", if (falliti > 0) Peso.Testo else Peso.Primario) { chiudi() }
        }) {
            if (l.isEmpty()) Spiega(Carica.riga ?: "Nothing to upload.", colore = Tinte.inkMuted)
            else LazyColumn(Modifier.width(520.dp).heightIn(max = 420.dp)) {
                items(l) { (nome, stato, nota) ->
                    Row(Modifier.fillMaxWidth().padding(vertical = Spazi.piccolo), verticalAlignment = Alignment.CenterVertically) {
                        Text(nome, Modifier.weight(1f), color = Tinte.ink, fontFamily = Caratteri.archivo, fontSize = Testo.label, maxLines = 1)
                        // il motivo a parole, non il messaggio tecnico
                        Text(when (stato) { "wait" -> "waiting"; "run" -> "uploading"; "failed" -> "failed" + if (nota.isNotBlank()) " · " + Sbagli.testo(nota) else ""; else -> stato },
                            color = if (stato == "failed") Tinte.vermilion else Tinte.inkMuted, fontFamily = Caratteri.mono, fontSize = Testo.meta, maxLines = 1)
                    }
                }
            }
    }
}

/**
 * Il foglio «Upload» del telefono: foto e video ognuno nel mese in cui è stato scattato (o tutto in una cartella scelta),
 * quanti sono già lassù, e «Delete from this PC after upload» (nel cestino del computer, solo quando il cloud ha il file intero).
 */
@Composable
fun FoglioCarica(drive: CloudDrive, l: List<CloudEntry>, chiudi: () -> Unit, via: (String?, Boolean) -> Unit) {
    CopriVideo()
    var qui by remember { mutableStateOf<String?>(null) }
    var scegli by remember { mutableStateOf(false) }
    var dopo by remember { mutableStateOf(false) }
    val gia = remember(l) { l.count { !it.isDir && Caricati.ha(java.io.File(it.ref)) } }
    if (scegli) { ScegliCartella(drive, "Upload to…", "Upload here", { scegli = false }) { d -> qui = d.trim('/'); scegli = false }; return }
    Dialogo(chiudi, if (l.size == 1) "Upload «${l[0].name}»" else "Upload ${numero(l.size)} items",
        conferma = { BottoneDialogo(if (l.size == 1) "Upload" else "Upload ${numero(l.size)}", Peso.Primario) { via(qui, dopo) } },
        annulla = { BottoneDialogo("Cancel") { chiudi() } }) {
            Column(Modifier.width(500.dp), verticalArrangement = Arrangement.spacedBy(Spazi.medio)) {
                Etichetta("WHERE")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(qui?.let { "«${it.ifEmpty { "/" }}»" } ?: "Photos and videos each in their own month · other files in Documents", Modifier.weight(1f),
                        color = Tinte.ink, fontFamily = Caratteri.archivo, fontSize = Testo.body)
                    Spacer(Modifier.width(Spazi.medio))
                    Bottone("CHANGE…") { scegli = true }
                    if (qui != null) { Spacer(Modifier.width(Spazi.piccolo)); Bottone("BY MONTH") { qui = null } }
                }
                if (gia > 0) Spiega("${numero(gia)} already in the cloud: they will be skipped.", colore = Tinte.inkMuted)
                Row(Modifier.clip(Forme.taglio).clickable { dopo = !dopo }.mano(), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(dopo, { dopo = it })
                    Text("Delete from this PC after upload (to the computer's trash)", color = Tinte.ink, fontFamily = Caratteri.archivo, fontSize = Testo.label)
                }
            }
    }
}

/**
 * #so05 «Fix date» dal visore di ogni vista: la data che TUTTE le viste mostrano ([com.the151universe.storage.LeggeData]),
 * da dove viene, e il campo per scriverla giusta. Un file del cloud: nel registro, subito su ogni apparecchio, il file non si
 * tocca. Un file del PC: dentro la foto se si può senza toccare un pixel, sempre nel registro. «Undo last fix» lo rimette.
 */
@Composable
fun SistemaData(drive: CloudDrive, e: CloudEntry, chiudi: () -> Unit, fatto: (String) -> Unit) {
    CopriVideo()
    val disco = drive is DiscoPc
    val L = com.the151universe.storage.LeggeData
    val C = com.the151universe.storage.CorreggiData
    var eletta by remember(e.ref) { mutableStateOf<com.the151universe.storage.LeggeData.Eletta?>(null) }
    var letta by remember(e.ref) { mutableStateOf(false) }
    var testo by remember(e.ref) { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue("")) }
    var lavora by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val fuoco = remember { androidx.compose.ui.focus.FocusRequester() }
    val chiave = if (disco) L.chiaveDi(java.io.File(e.ref)) else C.chiaveCloud(e.path)
    LaunchedEffect(e.ref) {
        eletta = withContext(Dispatchers.IO) { if (disco) L.di(java.io.File(e.ref)) else com.the151universe.storage.CloudList.eletta(Lista.casa, e) }
        val t = eletta?.let { L.testo(it.ms) } ?: ""
        testo = androidx.compose.ui.text.input.TextFieldValue(t, androidx.compose.ui.text.TextRange(0, t.length)); letta = true
        try { fuoco.requestFocus() } catch (_: Exception) {}
    }
    val ms = L.leggiTesto(testo.text)
    val annullabile = Casa.date.data(chiave) != null
    fun quando(el: com.the151universe.storage.LeggeData.Eletta) =
        if (el.oraVera) com.the151universe.storage.sort.Date.quando(el.ms) else com.the151universe.storage.sort.Date.giornoTesto(el.ms)
    fun fai(lavoro: () -> com.the151universe.storage.CorreggiData.Esito) = scope.launch {
        lavora = true
        val r = withContext(Dispatchers.IO) { try { lavoro() } catch (x: Exception) { com.the151universe.storage.CorreggiData.Esito(false, Sbagli.riga("Not saved", x, disco)) } }
        lavora = false; fatto(r.messaggio)
    }
    Dialogo(chiudi, "Fix the date",
        conferma = { BottoneDialogo(if (lavora) "Saving…" else "Save", Peso.Primario, attivo = ms != null && letta && !lavora) {
            ms?.let { m -> fai { if (disco) C.locale(java.io.File(e.ref), m, eletta?.ms, Casa.date) else C.cloud(drive, Casa.date, e, m, eletta?.ms) } } } },
        annulla = {
            if (annullabile) BottoneDialogo("Undo last fix", attivo = !lavora) { fai { if (disco) C.annullaLocale(java.io.File(e.ref), eletta?.ms, Casa.date) else C.annullaCloud(drive, Casa.date, e, eletta?.ms) } }
            BottoneDialogo("Cancel") { chiudi() }
        }) {
        Column(Modifier.width(460.dp).invioEsc({ val m = ms; if (m != null && letta && !lavora) fai { if (disco) C.locale(java.io.File(e.ref), m, eletta?.ms, Casa.date) else C.cloud(drive, Casa.date, e, m, eletta?.ms) } }, chiudi),
            verticalArrangement = Arrangement.spacedBy(Spazi.medio)) {
            Text(e.name, color = Tinte.inkMuted, fontFamily = Caratteri.mono, fontSize = Testo.meta, maxLines = 1)
            Spiega(when { !letta -> "Reading the date…"; eletta == null -> "No date found."
                else -> "Shown everywhere as ${quando(eletta!!)} — ${eletta!!.fonte.parole}." })
            OutlinedTextField(testo, { testo = it }, singleLine = true, shape = Forme.taglio, placeholder = { Text("2021-01-09 18:30", color = Tinte.inkMuted, fontFamily = Caratteri.mono) },
                modifier = Modifier.focusRequester(fuoco).fillMaxWidth().scrive(),
                textStyle = androidx.compose.ui.text.TextStyle(color = Tinte.ink, fontFamily = Caratteri.mono, fontSize = Testo.body))
            // una data scritta male è un errore (vermiglio); la nota sotto è una frase (Garamond)
            Text(if (testo.text.isNotBlank() && ms == null) "Write it like 2021-01-09 or 2021-01-09 18:30."
                else if (disco) "Written inside the photo when that can be done without touching it." else "Every device sees it right away. The file in the cloud is not touched.",
                style = Testo.prosaPiccola, color = if (testo.text.isNotBlank() && ms == null) Tinte.vermilion else Tinte.inkMuted)
        }
    }
}

/**
 * #fd06 «Fix dates» di una cartella («mostly confirmed, not all the way — why?», «There's no fix the dates
 * button… why?»). Due gruppi, due gesti ([com.the151universe.storage.Giudizio.DateCartella]):
 *  - senza data dentro né nel nome: «Keep <mese> for these N» conferma per ognuna la data che mostra adesso (messa a mano,
 *    quindi vera), oppure «One date for all» ne mette una sola a tutte;
 *  - quelle che dicono un altro mese: un clic apre il visore su di lei (F sistema), una alla volta.
 * Il lavoro fuori dal filo dello schermo, un viaggio solo del registro ([com.the151universe.storage.CorreggiData.cloudTutte]);
 * [fatto] riceve la frase e i file toccati (per l'Undo).
 */
@Composable
fun SistemaDateCartella(drive: CloudDrive, dc: com.the151universe.storage.Giudizio.DateCartella<CloudEntry>, chiudi: () -> Unit,
                        apri: (CloudEntry) -> Unit, sposta: (List<CloudEntry>, String?) -> Unit = { _, _ -> }, fatto: (String, List<CloudEntry>) -> Unit) {
    CopriVideo()
    val L = com.the151universe.storage.LeggeData
    var lavora by remember { mutableStateOf(false) }
    var testo by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val conData = dc.senza.filter { it.second != null }
    val senzaNiente = dc.senza.size - conData.size
    val ms = L.leggiTesto(testo)
    fun fai(voci: List<Triple<CloudEntry, Long, Long?>>, qui: Boolean = false) = scope.launch {
        lavora = true
        val r = withContext(Dispatchers.IO) { try { com.the151universe.storage.CorreggiData.cloudTutte(drive, Casa.date, voci, qui = qui) } catch (x: Exception) { 0 to Sbagli.riga("Not saved", x) } }
        lavora = false
        fatto(r.second, if (r.first > 0) voci.map { it.first } else emptyList())
    }
    fun perche(el: com.the151universe.storage.LeggeData.Eletta?) = when {
        el == null -> "no date at all"
        el.fonte == com.the151universe.storage.LeggeData.Fonte.CARTELLA -> "a guess from the folder"
        el.fonte == com.the151universe.storage.LeggeData.Fonte.OROLOGIO -> "a guess from the file's clock"
        else -> el.fonte.parole
    }
    // le parole del telefono, una per funzione: il titolo è il contatore, come là
    Dialogo({ if (!lavora) chiudi() }, dc.contatore(), conferma = { BottoneDialogo("Close", attivo = !lavora) { chiudi() } }) {
        // #q4ns Invio: con una data scritta, SET; se no «Keep … for these N»
        Column(Modifier.width(620.dp).invioEsc({ if (!lavora) {
            val m = ms
            if (testo.isNotBlank()) { if (m != null && dc.senza.isNotEmpty()) fai(dc.senza.map { (e, el) -> Triple(e, m, el?.ms) }) }
            else if (conData.isNotEmpty()) fai(conData.map { (e, el) -> Triple(e, el!!.ms, el.ms) })
        } }, { if (!lavora) chiudi() }), verticalArrangement = Arrangement.spacedBy(Spazi.medio)) {
            FuocoDialogo()
            dc.parole()?.let { Spiega(it) }
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 320.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (dc.senza.isNotEmpty()) item { Text("No date inside · ${numero(dc.senza.size)}", color = Tinte.inkMuted, fontFamily = Caratteri.mono, fontSize = Testo.meta, modifier = Modifier.padding(top = Spazi.stretto)) }
                items(dc.senza, key = { "s" + it.first.ref }) { (e, el) ->
                    Row(Modifier.fillMaxWidth().padding(vertical = Spazi.minimo), verticalAlignment = Alignment.CenterVertically) {
                        Text(e.name, Modifier.weight(1f), color = Tinte.ink, fontFamily = Caratteri.mono, fontSize = Testo.meta, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        Text(el?.let { giorno(it.ms) } ?: "—", Modifier.width(110.dp), color = Tinte.ink, fontFamily = Caratteri.mono, fontSize = Testo.meta, maxLines = 1)
                        Text(perche(el), Modifier.width(190.dp), color = Tinte.inkMuted, fontFamily = Caratteri.archivo, fontSize = Testo.label, maxLines = 1)
                    }
                }
                // #dt06 («maybe there's an April picture in May… how can I personally spot errors in the dates?»):
                // le foto di un altro mese, una domanda per cartella e mese, una risposta = un clic
                val domande = dc.domande()
                if (domande.isNotEmpty()) item { Text("Another month · ${numero(dc.fuori.size)} in ${domande.size} ${if (domande.size == 1) "question" else "questions"} · click the line to look at them", color = Tinte.inkMuted, fontFamily = Caratteri.mono, fontSize = Testo.meta, modifier = Modifier.padding(top = Spazi.medio)) }
                items(domande, key = { "q" + it.cartella + it.mese }) { q ->
                    val periodo = L.cartella(q.cartella)
                    // il mese giusto, se c'è già una sua cartella nell'albero aperto («07 2021», non un evento)
                    val dove = dc.mediaDove.keys.filter { d -> d != q.cartella && L.cartella(d)?.let { com.the151universe.storage.Giudizio.meseDi(it.first) == q.mese && it.second - it.first > 86_400_000L * 2 } == true }
                        .minByOrNull { it.substringAfterLast('/').length }
                    Column(Modifier.fillMaxWidth().padding(vertical = Spazi.piccolo)) {
                        Text(q.testo(), Modifier.fillMaxWidth().clip(Forme.taglio).clickable { if (!lavora) apri(q.voci.first().first) }.mano().padding(vertical = 2.dp),
                            color = Tinte.ink, fontFamily = Caratteri.archivo, fontWeight = FontWeight.Bold, fontSize = Testo.label)
                        Text(q.voci.take(3).joinToString(" · ") { (e, el) -> e.name + " " + giorno(el.ms) } + if (q.voci.size > 3) " …" else "",
                            color = Tinte.inkMuted, fontFamily = Caratteri.mono, fontSize = Testo.meta, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        Row(Modifier.padding(top = Spazi.stretto), horizontalArrangement = Arrangement.spacedBy(Spazi.piccolo)) {
                            Bottone("IT BELONGS HERE") { if (!lavora) fai(q.voci.map { (e, el) -> Triple(e, el.ms, el.ms as Long?) }, qui = true) }
                            val mc = q.meseCartella
                            if (periodo != null && mc != null) Bottone("THE CAMERA WAS WRONG: ${mc.uppercase()}") {
                                if (!lavora) fai(q.voci.map { (e, el) -> Triple(e, com.the151universe.storage.Giudizio.spostaNelMese(el.ms, periodo), el.ms as Long?) }) }
                            Bottone(if (dove != null) "MOVE TO ${dove.substringAfterLast('/').uppercase()}" else "MOVE…") { if (!lavora) sposta(q.voci.map { it.first }, dove) }
                        }
                    }
                }
            }
            if (conData.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically) {
                // maiuscolo come ogni bottone
                Bottone(if (lavora) "SAVING…" else dc.mese?.let { m -> "KEEP ${m.uppercase()} FOR THESE ${numero(conData.size)}" } ?: "KEEP THESE DATES FOR ${numero(conData.size)}") {
                    if (!lavora) fai(conData.map { (e, el) -> Triple(e, el!!.ms, el.ms) })
                }
            }
            if (senzaNiente > 0) Text((if (senzaNiente == 1) "1 has" else "${numero(senzaNiente)} have") + " no date at all: set one for all below, or open it and press T.",
                style = Testo.prosaPiccola, color = Tinte.inkMuted)
            if (dc.senza.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically) {
                Text("One date for all ${numero(dc.senza.size)}…", color = Tinte.ink, fontFamily = Caratteri.archivo, fontSize = Testo.label)
                Spacer(Modifier.width(Spazi.medio))
                OutlinedTextField(testo, { testo = it }, singleLine = true, shape = Forme.taglio, placeholder = { Text("2021-01-09", color = Tinte.inkMuted, fontFamily = Caratteri.mono) },
                    modifier = Modifier.width(200.dp).scrive(), textStyle = androidx.compose.ui.text.TextStyle(color = Tinte.ink, fontFamily = Caratteri.mono, fontSize = Testo.body))
                Spacer(Modifier.width(Spazi.medio))
                Bottone("SET") { val m = ms; if (m != null && !lavora) fai(dc.senza.map { (e, el) -> Triple(e, m, el?.ms) }) }
            }
            if (testo.isNotBlank() && ms == null) Text("Write it like 2021-01-09 or 2021-01-09 18:30.", style = Testo.prosaPiccola, color = Tinte.vermilion)
        }
    }
}
