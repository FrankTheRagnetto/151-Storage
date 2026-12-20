package com.the151universe.storage.pc

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.the151universe.storage.CloudDrive
import com.the151universe.storage.SftpDrive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Settings › Linked folders, come Settings › Linked folders del telefono (LinkUi.kt): l'elenco con lo stato (ultimo giro,
 * cancellazioni ferme, conflitti), «Sync now», le cancellazioni ferme da decidere, «Unlink» (i file restano dove sono);
 * «Link a folder…»: una cartella del PC, poi la gemella nel cloud, poi il confronto PRIMA di toccare qualcosa.
 * [apri] = un cloud nuovo per ogni giro (chiuso alla fine); null = nessun cloud collegato.
 */
@Composable
fun CartelleCollegate(apri: (() -> CloudDrive?)?) {
    val versione = Collegate.versione
    val corre = Collegate.inCorso
    val elenco = remember(versione) { Collegate.tutte() }
    var sicuro by remember { mutableStateOf<String?>(null) }
    var cartella by remember { mutableStateOf<File?>(null) }
    var nube by remember { mutableStateOf<CloudDrive?>(null) }
    var errore by remember { mutableStateOf<String?>(null) }
    DisposableEffect(nube) { val n = nube; onDispose { (n as? SftpDrive)?.let { Thread { it.shutdown() }.start() } } }

    fun gira(id: String, t: Collegate.Tenute) {
        val a = apri ?: return
        Thread({ try { Collegate.giroUna(a, id, t) } catch (e: Throwable) { System.err.println("collegata: ${e.message}") } }, "collegata-ora").start()
    }

    Etichetta("LINKED FOLDERS", Modifier.padding(top = Spazi.piccolo))
    if (elenco.isEmpty()) Spiega("A folder on this PC and one in the cloud, kept identical both ways while the app is open. Deletions go to the trash, never forever.", colore = Tinte.inkMuted)
    for (l in elenco) key(l.id) {
        val s = remember(versione, l.id) { Collegate.stato(l.id) }
        val (riga, avviso) = rigaStato(s, corre == l.id)
        Column(Modifier.fillMaxWidth().clip(Forme.foglio).background(Tinte.sunk).padding(Spazi.medio), verticalArrangement = Arrangement.spacedBy(Spazi.piccolo)) {
            Text("${File(l.locale).name}  ⇄  ${l.remota.substringAfterLast('/')}", fontFamily = Caratteri.condensed, fontWeight = FontWeight.Bold, fontSize = Testo.title, color = Tinte.ink)
            Text("${l.locale}  ⇄  ${l.remota}", fontFamily = Caratteri.mono, fontSize = Testo.meta, color = Tinte.inkMuted, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(riga, fontFamily = Caratteri.archivo, fontSize = Testo.label, color = if (!avviso) Tinte.ink else if (s.tenute > 0) Tinte.oro else Tinte.vermilion)
            if (s.tenute > 0) Spiega("${s.tenute} files were deleted on one side. Bring them back, or delete them on the other side too (they go to the trash).", colore = Tinte.inkMuted)
            // le cancellazioni ferme in una riga a sé: quattro bottoni in fila non stanno nella finestra delle impostazioni
            if (apri != null && s.tenute > 0) Row(horizontalArrangement = Arrangement.spacedBy(Spazi.piccolo)) {
                Bottone("BRING THEM BACK") { gira(l.id, Collegate.Tenute.RIPORTA) }
                Bottone("DELETE THEM TOO") { gira(l.id, Collegate.Tenute.CANCELLA) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(Spazi.piccolo)) {
                if (apri != null) Bottone("SYNC NOW") { gira(l.id, Collegate.Tenute.CHIEDI) }
                Bottone(if (sicuro == l.id) "SURE? UNLINK" else "UNLINK") { if (sicuro == l.id) { Collegate.togli(l.id); sicuro = null } else sicuro = l.id }
            }
            if (sicuro == l.id) Spiega("Files stay on both sides: only the link goes.", colore = Tinte.inkMuted)
        }
    }
    if (apri != null) Bottone("LINK A FOLDER…", "ic_folder") {
        errore = null
        val ch = javax.swing.JFileChooser(System.getProperty("user.home")).apply { fileSelectionMode = javax.swing.JFileChooser.DIRECTORIES_ONLY; dialogTitle = "Pick a folder on this PC to link" }
        if (ch.showOpenDialog(null) == javax.swing.JFileChooser.APPROVE_OPTION) {
            val f = ch.selectedFile
            val no = Collegate.nonSi(f, "x")
            if (no != null) errore = no
            else { nube = try { apri() } catch (e: Exception) { errore = Sbagli.riga("Couldn't open the cloud", e); null }; if (nube != null) cartella = f }
        }
    }
    errore?.let { Spiega(it, colore = Tinte.vermilion) }

    val n0 = nube; val f0 = cartella
    if (n0 != null && f0 != null && apri != null) CollegaCon(n0, f0, apri, { errore = it }) { cartella = null; nube = null }
}

/**
 * «Link to cloud» di una cartella del PC: la gemella nel cloud, il confronto, poi il collegamento — da
 * Settings (LINK A FOLDER…) e dalla selezione di This PC, come il telefono. [n] il cloud aperto per scegliere.
 */
@Composable
fun CollegaCon(n: CloudDrive, f: File, apri: () -> CloudDrive?, errore: (String) -> Unit, chiudi: () -> Unit) {
    var proposta by remember { mutableStateOf<Pair<File, String>?>(null) }
    var anteprima by remember { mutableStateOf<Collegate.Anteprima?>(null) }
    val scope = rememberCoroutineScope()
    fun gira(id: String, t: Collegate.Tenute) { Thread({ try { Collegate.giroUna(apri, id, t) } catch (e: Throwable) { System.err.println("collegata: ${e.message}") } }, "collegata-ora").start() }
    if (proposta == null) ScegliCartella(n, "Link «${f.name}» with a cloud folder", "LINK HERE", { chiudi() }) { remota ->
        Collegate.nonSi(f, remota)?.let { errore(it); chiudi(); return@ScegliCartella }
        proposta = f to remota; anteprima = null
        scope.launch {
            anteprima = withContext(Dispatchers.IO) { try { Collegate.anteprima(n, f, remota) } catch (e: Exception) { errore(Sbagli.riga("Couldn't compare the two folders", e)); null } }
            if (anteprima == null) { proposta = null; chiudi() }
        }
    }
    proposta?.let { (pf, remota) ->
        val a = anteprima
        CopriVideo()   // il dialogo sopra il video (la tela di mpv è una finestra a parte)
        Dialogo({ proposta = null; chiudi() }, "Link «${pf.name}» with «${remota.substringAfterLast('/')}»?",
            conferma = { BottoneDialogo("Link", Peso.Primario, attivo = a != null) {
                if (a == null) return@BottoneDialogo
                val l = try { Collegate.aggiungi(pf, remota) } catch (e: Exception) { errore(Sbagli.riga("Couldn't link them", e, pc = true)); null }
                proposta = null; chiudi()
                if (l != null) gira(l.id, Collegate.Tenute.CHIEDI)
            } },
            annulla = { BottoneDialogo("Cancel") { proposta = null; chiudi() } }) {
                Column(Modifier.width(480.dp), verticalArrangement = Arrangement.spacedBy(Spazi.piccolo)) {
                    Text("${pf.path}  ⇄  $remota", fontFamily = Caratteri.mono, fontSize = Testo.meta, color = Tinte.inkMuted)
                    if (a == null) Text("Comparing…", color = Tinte.inkMuted, fontFamily = Caratteri.mono, fontSize = Testo.meta)
                    else {
                        Text("${a.uguali} the same · ${a.soloPc.size} only on this PC · ${a.soloCloud.size} only in the cloud · ${a.diversi.size} different (both kept)",
                            color = Tinte.ink, fontFamily = Caratteri.archivo, fontSize = Testo.body)
                        Spiega("The first sync only adds: nothing is deleted on either side.", colore = Tinte.inkMuted)
                    }
                }
        }
    }
}

/** La riga di stato di un collegamento, in parole; true = da guardare (ferme o errore). */
fun rigaStato(s: StatoCollegata, adesso: Boolean, ora: Long = System.currentTimeMillis()): Pair<String, Boolean> = when {
    adesso -> "Syncing…" to false
    s.tenute > 0 -> "${s.tenute} deletions waiting for your OK" to true
    // il motivo a parole (il messaggio tecnico resta nello stato salvato e nel registro)
    s.messaggio != null -> "Couldn't sync · ${Sbagli.testo(s.messaggio)}" to true
    s.ultimoOk > 0 -> ("In sync · " + quando(s.ultimoOk, ora) + if (s.conflitti > 0) " · ${s.conflitti} conflicts, both versions kept" else "") to false
    else -> "Not synced yet" to false
}

private fun quando(t: Long, ora: Long): String {
    val s = (ora - t) / 1000
    return when {
        s < 60 -> "just now"
        s < 3600 -> "${s / 60} min ago"
        s < 86_400 -> "${s / 3600} h ago"
        else -> giorno(t)
    }
}
