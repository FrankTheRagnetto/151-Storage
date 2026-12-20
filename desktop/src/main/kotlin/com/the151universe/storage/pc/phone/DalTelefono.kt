package com.the151universe.storage.pc

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.the151universe.storage.sort.Mtp
import com.the151universe.storage.sort.Scarico
import com.the151universe.storage.sort.Telefono
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Il telefono col cavo sul PC: MTP non è un disco, lo parla KDE (`kioclient`, già sul PC, porta anche la data giusta).
 * Come `_kio` del Sorter Python: mai una finestra di KDE (offscreen); `ls` tiene solo i nomi non nascosti; dal telefono
 * solo `ls` e `copy`, mai altro.
 */
object Kio : Mtp {
    const val RADICE = "mtp:/"
    private fun kio(vararg a: String, secondi: Long): Pair<Int, String>? = try {
        val p = ProcessBuilder(listOf("kioclient") + a).redirectErrorStream(false)
            .also { it.environment()["QT_QPA_PLATFORM"] = "offscreen" }.start()
        val out = p.inputStream.bufferedReader().readText()
        if (!p.waitFor(secondi, TimeUnit.SECONDS)) { p.destroyForcibly(); null } else p.exitValue() to out
    } catch (_: Exception) { null }

    override fun ls(url: String): List<String> {
        val (rc, out) = kio("ls", url, secondi = 240) ?: return emptyList()
        if (rc != 0) return emptyList()
        return out.lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith(".") }
    }

    /** La memoria interna è sempre la prima; con «solo carica» MTP risponde ma non elenca niente. */
    override fun trova(): Pair<String, String>? {
        val nome = ls(RADICE).firstOrNull() ?: return null
        val memoria = ls("$RADICE$nome").firstOrNull() ?: return null
        return "$RADICE$nome/$memoria" to nome
    }

    /** kioclient accetta il nome nel destinatario (verificato nel Sorter): il «.part» si passa com'è. */
    override fun copia(url: String, dest: File): Boolean = kio("copy", url, "file://${dest.path}", secondi = 900)?.first == 0
}

/**
 * «Pulling from the phone» (`PhoneDialog`): una barra, le righe, STOP che lascia quello che è arrivato. Alla fine i
 * falliti per primi, le date chieste (mai cambiate da sole), e «OPEN THE FOLDER» sulle foto, l'unica che si sfoglia.
 */
@Composable
fun TiraDalTelefono(base: File, mtp: Mtp = Kio, chiudi: () -> Unit, apri: (File) -> Unit) {
    val righe = remember { mutableStateListOf<String>() }
    var barra by remember { mutableStateOf(0 to 0) }
    var cosa by remember { mutableStateOf("Looking for the phone…") }
    var finito by remember { mutableStateOf<Scarico?>(null) }
    var fermando by remember { mutableStateOf(false) }
    var date by remember { mutableStateOf<String?>(null) }
    val sc = remember {
        Scarico(mtp, Telefono.cartelle(base), avanti = { f, t, c -> barra = f to t; cosa = if (t > 0) "$f / $t   ·   $c" else c }, parla = { righe += it })
    }
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) { try { sc.lavora() } catch (e: Exception) { righe += Sbagli.riga("Stopped", e, pc = true) } }
        if (sc.errore.isEmpty()) {
            for (k in listOf(Telefono.FOTO, Telefono.VOCE, Telefono.CARTE)) {
                val d = sc.dests.getValue(k); val n = sc.quanti(d)
                righe += if (n > 0) "→ ${d.name}   ($n file)" else "·  ${d.name} — nothing of this kind on the phone"
            }
            if (sc.falliti.isNotEmpty()) {
                righe += ""; righe += "NOT pulled (${sc.falliti.size}) — still on the phone:"
                sc.falliti.take(20).forEach { righe += "✗  $it" }
                if (sc.falliti.size > 20) righe += "…and ${sc.falliti.size - 20} more"
            }
            date = if (sc.daDatare.isEmpty()) "Dates come from the phone as they are." else null
        }
        finito = sc
    }
    val foto = sc.dests.getValue(Telefono.FOTO)
    // letti qui, fuori dalle parti del dialogo: dentro il dialogo i cambi fatti dal filo dello scarico non lo ridisegnavano
    val f0 = finito; val testa = if (fermando) "Stopping… what already arrived stays." else cosa; val passo = barra; val d0 = date
    CopriVideo()   // il dialogo sopra il video (la tela di mpv è una finestra a parte)
    // il dialogo dell'app, barra d'inchiostro, frasi in Garamond, niente glifo ⚠ (il vermiglio basta)
    Dialogo({}, "Pulling from the phone",
        conferma = {
            val f = f0
            if (f != null && f.errore.isEmpty() && foto in f.usate && d0 != null) BottoneDialogo("Open the folder", Peso.Primario) { apri(foto) }
        },
        annulla = { BottoneDialogo(if (f0 != null) "Close" else "Stop") { if (f0 != null) chiudi() else { fermando = true; sc.fermo = true } } }) {
        Column(Modifier.width(620.dp).heightIn(max = 520.dp), verticalArrangement = Arrangement.spacedBy(Spazi.medio)) {
            val f = f0
            when {
                f == null -> {
                    Text(testa, color = Tinte.inkMuted, fontFamily = Caratteri.mono, fontSize = Testo.meta)
                    val (a, t) = passo
                    if (t > 0) LinearProgressIndicator({ (a.toFloat() / t).coerceIn(0f, 1f) }, Modifier.fillMaxWidth(), color = Tinte.ink, trackColor = Tinte.seam)
                    else LinearProgressIndicator(Modifier.fillMaxWidth(), color = Tinte.ink, trackColor = Tinte.seam)
                }
                f.errore.isNotEmpty() -> Spiega(f.errore, colore = Tinte.vermilion)
                else -> {
                    val coda = if (f.saltati > 0) ", ${f.saltati} were already there" else ""
                    Spiega("${f.presi} file(s) pulled off the phone$coda.")
                    if (f.falliti.isNotEmpty()) Spiega("${f.falliti.size} file(s) did NOT arrive and are still on the phone. Nothing was left half-copied. Run the pull again to get them.",
                        colore = Tinte.vermilion)
                    val d = d0
                    if (d != null) Spiega(d, colore = Tinte.inkMuted)
                    else Column(verticalArrangement = Arrangement.spacedBy(Spazi.piccolo)) {
                        Spiega("${f.daDatare.size} photo(s) and video(s) arrived with a file date that is not the day they were shot. Set their file date to the shot date? The old dates are saved in the folder's date journal first.")
                        Row(horizontalArrangement = Arrangement.spacedBy(Spazi.piccolo)) {
                            Bottone("YES, FIX THE DATES") {
                                val fatte = f.daDatare.count { (file, cartella) -> Telefono.sistemaData(file, cartella) }
                                date = "File dates set to the shot date: $fatte of ${f.daDatare.size} photo(s) and video(s)."
                            }
                            Bottone("NO, KEEP THEM") { date = "${f.daDatare.size} photo(s) and video(s) kept the file date the phone gave them." }
                        }
                    }
                }
            }
            val lista = rememberLazyListState()
            LaunchedEffect(righe.size) { if (righe.isNotEmpty()) lista.scrollToItem(righe.size - 1) }
            LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false), state = lista) {
                items(righe) { Text(it, color = Tinte.inkMuted, fontFamily = Caratteri.mono, fontSize = Testo.meta) }
            }
        }
    }
}
