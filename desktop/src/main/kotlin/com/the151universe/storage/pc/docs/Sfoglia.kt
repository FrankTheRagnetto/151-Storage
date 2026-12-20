package com.the151universe.storage.pc

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import org.json.JSONObject
import org.jetbrains.skia.Image as SkImage
import org.jetbrains.skia.Surface
import java.io.File
import java.text.Normalizer
import java.util.concurrent.TimeUnit

/**
 * Gli strumenti del visore PDF del telefono (`ViewerActivity.updateMenu`/`onMenu`, pdf.mjs `window.V`) portati sul PC
 * (parità 01/12): cerca nel documento, vai a pagina, pagine scure, ruota, PDF con password. Tutto con poppler
 * (pdfinfo, pdftoppm, pdftotext), la stessa libreria che già disegna le pagine in [Pagine]: niente librerie nuove.
 */
object Sfoglia {
    /** La password di un PDF protetto, come la vuole poppler: `-upw` (dell'utente) o `-opw` (del proprietario). */
    class Codice(val opzione: String, val valore: String) {
        fun argomenti() = listOf(opzione, valore)
    }

    enum class Esito { APERTO, SERVE_PASSWORD, ROTTO }

    /** pdfinfo dice se il PDF si apre (col [codice], se c'è) o se chiede la password («Incorrect password»). */
    fun prova(pdf: File, codice: Codice? = null): Esito = try {
        val p = ProcessBuilder(listOf("pdfinfo") + (codice?.argomenti() ?: emptyList()) + pdf.path).redirectErrorStream(true).start()
        val t = p.inputStream.bufferedReader().readText()
        if (!p.waitFor(20, TimeUnit.SECONDS)) { p.destroyForcibly(); Esito.ROTTO }
        else when {
            t.contains("Incorrect password") -> Esito.SERVE_PASSWORD
            Regex("Pages:\\s+\\d+").containsMatchIn(t) -> Esito.APERTO
            else -> Esito.ROTTO
        }
    } catch (_: Exception) { Esito.ROTTO }

    /** La password scritta dall'utente: va come password dell'utente o del proprietario (come pdf.js sul telefono); null = sbagliata. */
    fun apri(pdf: File, password: String): Codice? =
        listOf("-upw", "-opw").map { Codice(it, password) }.firstOrNull { prova(pdf, it) == Esito.APERTO }

    // ------------------------------------------------------------------ ricerca

    /** Una parola del PDF col suo riquadro in punti (origine in alto a sinistra, come pdftotext -bbox). */
    class Parola(val x0: Float, val y0: Float, val x1: Float, val y1: Float, val testo: String)
    class Foglio(val larghezza: Float, val altezza: Float, val parole: List<Parola>)
    /** Un riquadro da evidenziare, in punti della pagina. */
    data class Riquadro(val x0: Float, val y0: Float, val x1: Float, val y1: Float)
    /** Un'occorrenza: la pagina (da 1) e i pezzi di parola che copre. */
    class Trovato(val pagina: Int, val riquadri: List<Riquadro>)

    private fun xml(s: String) = s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&#39;", "'").replace("&amp;", "&")

    /** Le parole di ogni pagina con la loro posizione: `pdftotext -bbox` (poppler). */
    fun fogli(pdf: File, codice: Codice? = null): List<Foglio> {
        val p = ProcessBuilder(listOf("pdftotext", "-bbox", "-enc", "UTF-8") + (codice?.argomenti() ?: emptyList()) + listOf(pdf.path, "-"))
            .redirectError(ProcessBuilder.Redirect.DISCARD).start()
        val fuori = ArrayList<Foglio>()
        var w = 0f; var h = 0f; var parole = ArrayList<Parola>(); var dentro = false
        val pagina = Regex("<page width=\"([0-9.]+)\" height=\"([0-9.]+)\"")
        val parola = Regex("<word xMin=\"([-0-9.]+)\" yMin=\"([-0-9.]+)\" xMax=\"([-0-9.]+)\" yMax=\"([-0-9.]+)\">(.*)</word>")
        p.inputStream.bufferedReader(Charsets.UTF_8).useLines { righe ->
            for (r in righe) {
                val mp = pagina.find(r)
                if (mp != null) {
                    if (dentro) fuori += Foglio(w, h, parole)
                    w = mp.groupValues[1].toFloat(); h = mp.groupValues[2].toFloat(); parole = ArrayList(); dentro = true
                } else parola.find(r)?.let { m -> parole += Parola(m.groupValues[1].toFloat(), m.groupValues[2].toFloat(), m.groupValues[3].toFloat(), m.groupValues[4].toFloat(), xml(m.groupValues[5])) }
            }
        }
        if (dentro) fuori += Foglio(w, h, parole)
        if (!p.waitFor(120, TimeUnit.SECONDS)) p.destroyForcibly()
        return fuori
    }

    /** Minuscole e senza accenti, un carattere per un carattere (le posizioni restano quelle del testo vero), come pdf.js con matchDiacritics=false. */
    fun piega(s: String): String {
        val b = CharArray(s.length)
        for (i in s.indices) {
            val c = Character.toLowerCase(s[i])
            b[i] = if (c.code < 0x80) c else Normalizer.normalize(c.toString(), Normalizer.Form.NFD).firstOrNull() ?: c
        }
        return String(b)
    }

    /** Quanti caratteri copre un'occorrenza di [q] (gli spazi ripetuti contano uno). */
    fun lunghezza(q: String) = q.trim().replace(Regex("\\s+"), " ").length

    /** Dove sta [q] in [t] (senza maiuscole né accenti): gli inizi, uno dopo l'altro. */
    fun occorrenze(t: String, q: String): List<Int> {
        val qq = piega(q.trim().replace(Regex("\\s+"), " ")); if (qq.isEmpty()) return emptyList()
        val tt = piega(t); val fuori = ArrayList<Int>()
        var i = tt.indexOf(qq)
        while (i >= 0 && fuori.size < 10000) { fuori += i; i = tt.indexOf(qq, i + qq.length) }
        return fuori
    }

    /** Ogni occorrenza di [q] nelle pagine, anche a cavallo di due parole; il riquadro segue la parte di parola trovata. */
    fun cerca(fogli: List<Foglio>, q: String): List<Trovato> {
        val lungo = lunghezza(q)
        if (lungo == 0) return emptyList()
        val fuori = ArrayList<Trovato>()
        fogli.forEachIndexed { k, f ->
            val inizi = IntArray(f.parole.size); val sb = StringBuilder()
            f.parole.forEachIndexed { i, p -> if (i > 0) sb.append(' '); inizi[i] = sb.length; sb.append(p.testo) }
            for (a in occorrenze(sb.toString(), q)) {
                val b = a + lungo
                val pezzi = f.parole.indices.mapNotNull { i ->
                    val p = f.parole[i]; val s = inizi[i]; val e = s + p.testo.length
                    if (e <= a || s >= b || p.testo.isEmpty()) null
                    else {
                        val da = (maxOf(a, s) - s).toFloat() / p.testo.length; val a2 = (minOf(b, e) - s).toFloat() / p.testo.length
                        Riquadro(p.x0 + (p.x1 - p.x0) * da, p.y0, p.x0 + (p.x1 - p.x0) * a2, p.y1)
                    }
                }
                if (pezzi.isNotEmpty()) fuori += Trovato(k + 1, pezzi)
            }
        }
        return fuori
    }

    // ------------------------------------------------------------------ ruota

    /** La pagina girata di [giro] gradi in senso orario (0, 90, 180, 270), come `pagesRotation` di pdf.js. */
    fun ruota(img: ImageBitmap, giro: Int): ImageBitmap {
        val g = ((giro % 360) + 360) % 360
        if (g == 0) return img
        val (w, h) = if (g % 180 == 90) img.height to img.width else img.width to img.height
        val s = Surface.makeRasterN32Premul(w, h)
        s.canvas.translate(w / 2f, h / 2f); s.canvas.rotate(g.toFloat()); s.canvas.translate(-img.width / 2f, -img.height / 2f)
        s.canvas.drawImage(SkImage.makeFromBitmap(img.asSkiaBitmap()), 0f, 0f)
        return s.makeImageSnapshot().toComposeImageBitmap()
    }

    /** Un riquadro di una pagina [w]×[h] dopo il [giro]: nelle coordinate della pagina girata. */
    fun gira(r: Riquadro, w: Float, h: Float, giro: Int): Riquadro = when (((giro % 360) + 360) % 360) {
        90 -> Riquadro(h - r.y1, r.x0, h - r.y0, r.x1)
        180 -> Riquadro(w - r.x1, h - r.y1, w - r.x0, h - r.y0)
        270 -> Riquadro(r.y0, w - r.x1, r.y1, w - r.x0)
        else -> r
    }

    // ------------------------------------------------------------------ pagine scure

    /**
     * Pagine scure come il telefono (pdf.css `.pdf-dark`: `invert(0.92) hue-rotate(180deg)`): testo chiaro su fondo
     * scuro, i colori restano riconoscibili. Le foto si vedono invertite: lo stesso compromesso del telefono.
     */
    val scuro: ColorFilter = run {
        // hue-rotate(180°) (matrice CSS con cos=-1, sin=0) per invert(0.92): c' = c·(1-2·0.92) + 0.92
        val k = -0.84f; val o = 0.92f * 255f
        ColorFilter.colorMatrix(ColorMatrix(floatArrayOf(
            -0.574f * k, 1.430f * k, 0.144f * k, 0f, o,
            0.426f * k, 0.430f * k, 0.144f * k, 0f, o,
            0.426f * k, 1.430f * k, -0.856f * k, 0f, o,
            0f, 0f, 0f, 1f, 0f,
        )))
    }

    private val filePreferenze get() = File(Casa.config, "documenti.json")
    /** «Dark pages» resta scelto anche alla prossima apertura, come `pdfDark` nelle preferenze del telefono. */
    fun scure(): Boolean = try { JSONObject(filePreferenze.readText()).optBoolean("scure", false) } catch (_: Exception) { false }
    fun salvaScure(on: Boolean) = try { Casa.scriviAtomico(filePreferenze, JSONObject().put("scure", on).toString()) } catch (_: Exception) {}
}

// ------------------------------------------------------------------ le strisce sotto l'intestazione

/** Un'icona del telefono che si clicca, piccola, per le strisce (▲ ▼ ✕). */
@Composable
internal fun Tocco(icona: String, descrizione: String, tocca: () -> Unit) {
    // taglio 4, la mano, il nome dopo 500 ms
    Suggerimento(descrizione) {
        Box(Modifier.clip(Forme.taglio).premi(onClick = tocca).padding(Spazi.piccolo)) {
            Icon(Icone[icona], descrizione, tint = Tinte.ink, modifier = Modifier.size(22.dp))
        }
    }
}

/**
 * Il campo di una striscia (cerca, vai a pagina). Sta in un Popup che prende il fuoco: i tasti scritti (Backspace, Esc)
 * restano suoi e non arrivano ai tasti del pannello, che con un documento aperto userebbero Backspace per chiuderlo.
 */
@Composable
internal fun StrisciaCampo(
    valore: String, cambia: (String) -> Unit, suggerimento: String, chiudi: () -> Unit,
    invio: (indietro: Boolean) -> Unit, numeri: Boolean = false, accanto: @Composable RowScope.() -> Unit,
) {
    val y = with(LocalDensity.current) { 64.dp.roundToPx() }
    val fuoco = remember { FocusRequester() }
    Popup(alignment = Alignment.TopCenter, offset = IntOffset(0, y), onDismissRequest = chiudi, properties = PopupProperties(focusable = true)) {
        Row(Modifier.clip(Forme.foglio).background(Tinte.raised).border(1.dp, Tinte.seam, Forme.foglio).padding(horizontal = Spazi.medio, vertical = Spazi.piccolo),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spazi.piccolo)) {
            Box(Modifier.width(if (numeri) 90.dp else 300.dp).clip(Forme.taglio).background(Tinte.sunk).padding(horizontal = Spazi.medio, vertical = Spazi.piccolo)) {
                if (valore.isEmpty()) Text(suggerimento, fontFamily = Caratteri.mono, fontSize = Testo.body, color = Tinte.inkMuted)
                BasicTextField(valore, { cambia(if (numeri) it.filter(Char::isDigit).take(6) else it) },
                    Modifier.fillMaxWidth().testTag("campo-documento").focusRequester(fuoco).scrive().onPreviewKeyEvent { k ->
                        if (k.type == KeyEventType.KeyDown && (k.key == Key.Enter || k.key == Key.NumPadEnter)) { invio(k.isShiftPressed); true } else false
                    },
                    singleLine = true, textStyle = TextStyle(color = Tinte.ink, fontFamily = Caratteri.mono, fontSize = Testo.body), cursorBrush = SolidColor(Tinte.ink),
                    keyboardOptions = KeyboardOptions(keyboardType = if (numeri) KeyboardType.Number else KeyboardType.Text, imeAction = if (numeri) ImeAction.Go else ImeAction.Search),
                    keyboardActions = KeyboardActions(onGo = { invio(false) }, onSearch = { invio(false) }))
            }
            accanto()
        }
    }
    LaunchedEffect(Unit) { try { fuoco.requestFocus() } catch (_: Exception) {} }
}
