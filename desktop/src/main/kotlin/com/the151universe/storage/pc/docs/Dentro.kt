package com.the151universe.storage.pc

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import com.the151universe.storage.CloudEntry
import com.the151universe.storage.Tipi
import com.the151universe.storage.mimePerNome
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.Base64
import java.util.concurrent.TimeUnit

/**
 * Tre tipi che il telefono apre per bene e il PC no («It should open it natively inside this app»):
 * la pagina HTML disegnata (non il sorgente), l'email impaginata coi suoi allegati, la voce di un archivio aperta.
 * Tutto dentro l'app e senza rete: nessuna risorsa remota si carica, nessuno script gira.
 */

/** La pagina HTML ripulita per LibreOffice: niente script, niente risorse dalla rete, le figure locali dentro la pagina. */
object Html {
    private val SCHEMA = Regex("^[a-z][a-z0-9+.-]*:", RegexOption.IGNORE_CASE)
    private const val MAX_FIGURA = 10L shl 20
    private const val MAX_TUTTE = 40L shl 20

    /** Il testo della pagina col suo charset (la meta charset, se no UTF-8, se no Windows-1252), senza BOM. */
    fun leggi(f: File): String {
        val b = f.inputStream().use { it.readNBytes(20 shl 20) }
        val testa = String(b, 0, minOf(b.size, 4096), Charsets.ISO_8859_1)
        val dichiarato = Regex("(?i)charset\\s*=\\s*[\"']?([A-Za-z0-9_.:-]+)").find(testa)?.groupValues?.get(1)
        return Posta.testo(b, dichiarato).removePrefix("\uFEFF")
    }

    /**
     * [base]: la cartella della pagina, per le figure e i fogli di stile accanto (null = nessun file vicino, come per una
     * email). [figure]: le figure già in mano (le «cid:» di un'email), tipo e byte.
     */
    fun pulita(html: String, base: File?, figure: Map<String, Pair<String, ByteArray>> = emptyMap()): String {
        var tot = 0L
        fun risorsa(v: String, dir: File?): String {
            val u = v.trim().replace("&amp;", "&")
            if (u.startsWith("data:", true)) return u
            if (u.startsWith("cid:", true)) return figure[u.substring(4).trim('<', '>')]?.let { (t, b) -> tot += b.size; dati(t, b) } ?: ""
            val f = when {
                u.startsWith("file:", true) -> try { File(java.net.URI(u)) } catch (_: Exception) { null }
                SCHEMA.containsMatchIn(u) || u.startsWith("//") -> null   // http, https, ftp, //host…: la rete no
                u.isEmpty() || dir == null -> null
                else -> com.the151universe.storage.uriDecode(u.substringBefore('#').substringBefore('?')).let { p -> if (p.startsWith("/")) File(p) else File(dir, p) }
            } ?: return ""
            if (!f.isFile || f.length() > MAX_FIGURA || tot + f.length() > MAX_TUTTE) return ""
            tot += f.length()
            return dati(mimePerNome(f.name), f.readBytes())
        }
        fun css(c: String, dir: File?): String = c
            .replace(Regex("(?i)@import\\b[^;]*;?"), "")
            .replace(Regex("(?i)url\\(\\s*(['\"]?)([^'\")]*)\\1\\s*\\)")) { m -> "url(" + risorsa(m.groupValues[2], dir).let { if (it.isEmpty()) "" else "\"$it\"" } + ")" }

        var h = html
        h = h.replace(Regex("(?is)<(script|iframe|object|embed|applet|frameset|audio|video)\\b.*?</\\1\\s*>"), "")
        h = h.replace(Regex("(?is)</?(script|iframe|object|embed|applet|frame|frameset|base|source|track|audio|video)\\b[^>]*>"), "")
        h = h.replace(Regex("(?is)<meta\\b[^>]*(charset|http-equiv\\s*=\\s*[\"']?refresh)[^>]*>"), "")
        // un foglio di stile accanto entra nella pagina; quelli dalla rete, le icone e i preload no
        h = Regex("(?is)<link\\b[^>]*>").replace(h) { m ->
            val t = m.value
            val href = Regex("(?is)\\bhref\\s*=\\s*(\"([^\"]*)\"|'([^']*)'|([^\\s>]+))").find(t)?.let { it.groupValues[2] + it.groupValues[3] + it.groupValues[4] }
            val foglio = Regex("(?i)\\brel\\s*=\\s*[\"']?[^\"'>]*stylesheet").containsMatchIn(t)
            val f = href?.trim()?.takeIf { foglio && base != null && !SCHEMA.containsMatchIn(it) && !it.startsWith("//") }
                ?.let { p -> com.the151universe.storage.uriDecode(p.substringBefore('?')).let { if (it.startsWith("/")) File(it) else File(base, it) } }
            if (f != null && f.isFile && f.length() < (2 shl 20)) "<style>" + css(f.readText(), f.parentFile).replace("</", "<\\/") + "</style>" else ""
        }
        h = Regex("(?is)(<style\\b[^>]*>)(.*?)(</style\\s*>)").replace(h) { it.groupValues[1] + css(it.groupValues[2], base) + it.groupValues[3] }
        h = Regex("(?is)(\\sstyle\\s*=\\s*)(\"([^\"]*)\"|'([^']*)')").replace(h) { m ->
            val q = m.groupValues[2][0]
            m.groupValues[1] + q + css(m.groupValues[3] + m.groupValues[4], base).replace(q.toString(), "") + q
        }
        h = h.replace(Regex("(?is)\\s(srcset|ping)\\s*=\\s*(\"[^\"]*\"|'[^']*'|[^\\s>]+)"), "")
        h = Regex("(?is)\\s(src|background|poster)\\s*=\\s*(\"([^\"]*)\"|'([^']*)'|([^\\s>]+))").replace(h) { m ->
            " ${m.groupValues[1]}=\"" + risorsa(m.groupValues[3] + m.groupValues[4] + m.groupValues[5], base) + "\""
        }
        val meta = "<meta http-equiv=\"Content-Type\" content=\"text/html; charset=utf-8\">"
        val testa = Regex("(?i)<head\\b[^>]*>").find(h)
        return if (testa != null) h.substring(0, testa.range.last + 1) + meta + h.substring(testa.range.last + 1) else meta + "\n" + h
    }

    private fun dati(tipo: String, b: ByteArray) = "data:$tipo;base64," + Base64.getEncoder().encodeToString(b)
}

/** Un'email (.eml): le intestazioni decodificate, il corpo (testo e/o HTML), gli allegati. Letta a mano, niente librerie. */
object Posta {
    class Allegato(val nome: String, val tipo: String, val dati: ByteArray)
    class Messaggio(val da: String, val a: String, val cc: String, val oggetto: String, val data: String,
                    val testo: String?, val html: String?, val allegati: List<Allegato>, val figure: Map<String, Pair<String, ByteArray>>)

    private class Raccolta {
        var testo: String? = null; var html: String? = null
        val allegati = mutableListOf<Triple<Allegato, String?, Boolean>>()   // allegato, content-id, «attachment» dichiarato
        val figure = LinkedHashMap<String, Pair<String, ByteArray>>()
    }

    fun leggi(f: File): Messaggio {
        if (f.length() > (100L shl 20)) throw IOException("This email is too big to show here")
        val (h, corpo) = dividi(String(f.readBytes(), Charsets.ISO_8859_1))
        val r = Raccolta()
        cammina(h, corpo, r, 0)
        fun v(k: String) = h.firstOrNull { it.first == k }?.second?.let { intestazione(it) } ?: ""
        // le figure dentro l'HTML (cid:) non sono allegati da elencare, a meno che il messaggio le dichiari tali
        val allegati = r.allegati.filter { (_, cid, dichiarato) -> dichiarato || cid == null || r.html?.contains("cid:$cid", true) != true }.map { it.first }
        return Messaggio(v("from"), v("to"), v("cc"), v("subject"), data(v("date")), r.testo, r.html, allegati, r.figure)
    }

    /** Intestazioni (piegate e srotolate) e corpo; s è in ISO-8859-1, un carattere per byte. */
    private fun dividi(s: String): Pair<List<Pair<String, String>>, String> {
        val m = Regex("\r?\n\r?\n").find(s)
        val testa = if (m == null) s else s.substring(0, m.range.first)
        val corpo = if (m == null) "" else s.substring(m.range.last + 1)
        val righe = mutableListOf<Pair<String, String>>()
        for (r in testa.split(Regex("\r?\n"))) {
            if ((r.startsWith(" ") || r.startsWith("\t")) && righe.isNotEmpty()) { val (k, v) = righe.last(); righe[righe.lastIndex] = k to (v + " " + r.trim()) }
            else { val i = r.indexOf(':'); if (i > 0) righe += r.substring(0, i).trim().lowercase() to r.substring(i + 1).trim() }
        }
        return righe to corpo
    }

    private fun cammina(h: List<Pair<String, String>>, corpo: String, r: Raccolta, prof: Int) {
        fun v(k: String) = h.firstOrNull { it.first == k }?.second
        val (tipo, p) = valori(v("content-type") ?: "text/plain")
        if (tipo.startsWith("multipart/") && prof < 20) {
            val b = p["boundary"]
            if (b != null) { for (x in parti(corpo, b)) { val (hh, cc) = dividi(x); cammina(hh, cc, r, prof + 1) }; return }
        }
        val cte = v("content-transfer-encoding")?.trim()?.lowercase()
        val dati = when (cte) {
            "base64" -> try { Base64.getMimeDecoder().decode(corpo.filter { !it.isWhitespace() }.toByteArray(Charsets.ISO_8859_1)) } catch (_: Exception) { ByteArray(0) }
            "quoted-printable" -> qp(corpo)
            else -> corpo.toByteArray(Charsets.ISO_8859_1)
        }
        val (disp, dp) = valori(v("content-disposition") ?: "")
        val nome = (dp["filename"] ?: p["name"])?.let { intestazione(it) }?.substringAfterLast('/')?.substringAfterLast('\\')?.takeIf { it.isNotBlank() }
        val cid = v("content-id")?.trim()?.trim('<', '>')
        val allegato = disp == "attachment"
        when {
            !allegato && nome == null && tipo == "text/plain" && r.testo == null -> r.testo = testo(dati, p["charset"])
            !allegato && nome == null && tipo == "text/html" && r.html == null -> r.html = testo(dati, p["charset"])
            else -> {
                if (cid != null && tipo.startsWith("image/")) r.figure[cid] = tipo to dati
                val n = nome ?: if (tipo == "message/rfc822") "message.eml" else "attachment-${r.allegati.size + 1}" +
                    (Tipi.extOf("x." + tipo.substringAfter('/')).takeIf { it.length in 2..4 }?.let { ".$it" } ?: "")
                r.allegati += Triple(Allegato(n, tipo, dati), cid, allegato)
            }
        }
    }

    private fun parti(s: String, boundary: String): List<String> {
        val ms = Regex("(?m)^--" + Regex.escape(boundary) + "(--)?[ \\t]*\\r?$").findAll(s).toList()
        val out = mutableListOf<String>()
        for (k in ms.indices) {
            if (ms[k].groupValues[1].isNotEmpty()) break
            var a = ms[k].range.last + 1
            if (s.startsWith("\r\n", a)) a += 2 else if (s.startsWith("\n", a)) a++
            var z = if (k + 1 < ms.size) ms[k + 1].range.first else s.length
            if (z > a && s[z - 1] == '\n') z--; if (z > a && s[z - 1] == '\r') z--
            out += if (z > a) s.substring(a, z) else ""
        }
        return out
    }

    /** «tipo; chiave=valore; …», anche le chiavi spezzate e codificate di RFC 2231 (filename*0*=utf-8''…). */
    private fun valori(v: String): Pair<String, Map<String, String>> {
        val tipo = v.substringBefore(';').trim().lowercase()
        val pezzi = LinkedHashMap<String, MutableList<Triple<Int, Boolean, String>>>()
        for (m in Regex(";\\s*([^=;\\s]+)\\s*=\\s*(\"((?:[^\"\\\\]|\\\\.)*)\"|[^;]*)").findAll(v)) {
            val k = m.groupValues[1].lowercase()
            val x = if (m.groupValues[2].startsWith("\"")) m.groupValues[3].replace(Regex("\\\\(.)"), "$1") else m.groupValues[2].trim()
            val base = k.substringBefore('*')
            val resto = k.substringAfter('*', "")
            val n = resto.trimEnd('*').toIntOrNull() ?: 0
            pezzi.getOrPut(base) { mutableListOf() } += Triple(n, k.endsWith("*"), x)
        }
        val p = pezzi.mapValues { (_, l) ->
            val ord = l.sortedBy { it.first }
            if (ord.none { it.second }) ord.joinToString("") { it.third }
            else {
                var cs: Charset = Charsets.UTF_8
                val b = ByteArrayOutputStream()
                ord.forEachIndexed { i, (_, codificato, x) ->
                    var t = x
                    if (i == 0 && codificato && t.count { it == '\'' } >= 2) { cs = charset(t.substringBefore('\'')) ?: Charsets.UTF_8; t = t.substringAfter('\'').substringAfter('\'') }
                    if (codificato) { var j = 0; while (j < t.length) { if (t[j] == '%' && j + 2 < t.length && t.substring(j + 1, j + 3).toIntOrNull(16) != null) { b.write(t.substring(j + 1, j + 3).toInt(16)); j += 3 } else { b.write(t[j].code and 0xFF); j++ } } }
                    else b.write(t.toByteArray(Charsets.ISO_8859_1))
                }
                String(b.toByteArray(), cs)
            }
        }
        return tipo to p
    }

    /** RFC 2047 (=?utf-8?Q?…?= / =?…?B?…?=), le parole vicine dello stesso charset unite prima di decodificare. */
    fun intestazione(v0: String): String {
        val v = testo(v0.toByteArray(Charsets.ISO_8859_1), null)
        val r = Regex("=\\?([^?\\s]+)\\?([bBqQ])\\?([^?\\s]*)\\?=")
        val out = StringBuilder(); var i = 0
        var cs: Charset? = null; val buf = ByteArrayOutputStream()
        fun svuota() { cs?.let { out.append(String(buf.toByteArray(), it)) }; buf.reset(); cs = null }
        for (m in r.findAll(v)) {
            val tra = v.substring(i, m.range.first)
            val c = charset(m.groupValues[1].substringBefore('*')) ?: Charsets.UTF_8
            if (!(tra.isBlank() && cs == c && i > 0)) { svuota(); out.append(tra) }
            cs = c
            val t = m.groupValues[3]
            buf.write(if (m.groupValues[2].equals("B", true)) try { Base64.getMimeDecoder().decode(t) } catch (_: Exception) { ByteArray(0) } else qp(t.replace('_', ' ')))
            i = m.range.last + 1
        }
        svuota(); out.append(v.substring(i))
        return out.toString().trim()
    }

    private fun qp(s: String): ByteArray {
        val o = ByteArrayOutputStream(); var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '=') {
                if (s.startsWith("=\r\n", i)) { i += 3; continue }
                if (s.startsWith("=\n", i)) { i += 2; continue }
                val n = if (i + 2 < s.length) s.substring(i + 1, i + 3).toIntOrNull(16) else null
                if (n != null) { o.write(n); i += 3; continue }
            }
            o.write(c.code and 0xFF); i++
        }
        return o.toByteArray()
    }

    private fun charset(n: String?): Charset? = try { n?.trim('"', ' ')?.let { Charset.forName(if (it.equals("us-ascii", true)) "UTF-8" else it) } } catch (_: Exception) { null }

    /** I byte in testo: il charset dichiarato; se manca, UTF-8 se lo è davvero, se no Windows-1252. */
    fun testo(b: ByteArray, dichiarato: String?): String {
        charset(dichiarato)?.let { return String(b, it) }
        return try {
            Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(java.nio.ByteBuffer.wrap(b)).toString()
        } catch (_: Exception) { String(b, Charset.forName("windows-1252")) }
    }

    private fun data(v: String): String = try {
        java.time.ZonedDateTime.parse(v.replace(Regex("\\s*\\([^)]*\\)\\s*$"), "").trim(), java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME)
            .format(java.time.format.DateTimeFormatter.ofPattern("EEE d MMM yyyy, HH:mm", java.util.Locale.ENGLISH))
    } catch (_: Exception) { v }

    /** Un allegato tirato fuori in cache (.part poi rinomina), per aprirlo col visore dell'app. */
    fun estrai(eml: File, i: Int, a: Allegato): File {
        val dir = File(Pagine.cache, Pagine.chiave(eml) + "/allegati/$i"); dir.mkdirs()
        val out = File(dir, Archivio.nomeSicuro(a.nome))
        if (out.isFile && out.length() == a.dati.size.toLong()) return out
        val part = File(dir, out.name + ".part")
        part.writeBytes(a.dati)
        if (!part.renameTo(out)) { part.delete(); throw IOException("Can't open «${a.nome}»") }
        return out
    }
}

/** Le voci di un archivio (zip, 7z, rar, tar.*) e una voce sola tirata fuori, con bsdtar. */
object Archivio {
    class Voce(val nome: String, val cartella: Boolean, val misura: Long)

    private fun bsdtar(vararg a: String) = try {
        ProcessBuilder("bsdtar", *a).also { it.environment()["LC_ALL"] = "C" }.redirectErrorStream(false).start()
    } catch (_: IOException) { throw IOException("bsdtar isn't installed, so archives can't be opened here") }

    fun voci(f: File): List<Voce> {
        val nomi = bsdtar("-tf", f.path).let { p ->
            val err = Thread { p.errorStream.readBytes() }.apply { start() }
            val l = p.inputStream.bufferedReader().use { r -> r.lineSequence().take(5000).toList() }
            if (!p.waitFor(60, TimeUnit.SECONDS)) { p.destroyForcibly(); throw IOException("This archive takes too long to read") }
            err.join(1000)
            if (p.exitValue() != 0 && l.isEmpty()) throw IOException("This archive can't be read")
            l
        }
        // le misure e le cartelle dall'elenco lungo, riga per riga nello stesso ordine (se i conti non tornano: solo i nomi)
        val lunghe = try { bsdtar("-tvf", f.path).let { p ->
            val err = Thread { p.errorStream.readBytes() }.apply { start() }
            val l = p.inputStream.bufferedReader().use { r -> r.lineSequence().take(5000).toList() }
            p.waitFor(60, TimeUnit.SECONDS); err.join(1000); l
        } } catch (_: Exception) { emptyList() }
        val pari = lunghe.size == nomi.size
        return nomi.mapIndexed { i, n ->
            val riga = if (pari) lunghe[i] else ""
            val dir = n.endsWith("/") || riga.startsWith("d")
            Voce(n, dir, if (dir || !pari) -1 else riga.trim().split(Regex("\\s+")).getOrNull(4)?.toLongOrNull() ?: -1)
        }
    }

    /** Un nome che sta in una cartella: l'ultimo pezzo del percorso, senza caratteri strani. */
    fun nomeSicuro(n: String) = n.trimEnd('/').substringAfterLast('/').substringAfterLast('\\').replace(Regex("[\\u0000-\\u001f]"), "_")
        .takeIf { it.isNotBlank() && it != "." && it != ".." } ?: "file"

    /** La voce [i] (nome [v]) in cache: bsdtar la scrive su un .part, poi si rinomina. Le cartelle no. */
    fun estrai(f: File, i: Int, v: Voce): File {
        if (v.cartella) throw IOException("«${v.nome}» is a folder")
        val dir = File(Pagine.cache, Pagine.chiave(f) + "/voci/$i"); dir.mkdirs()
        val out = File(dir, nomeSicuro(v.nome))
        if (out.isFile) return out
        val part = File(dir, out.name + ".part")
        // il nome è un modello per bsdtar: * ? [ \ si scrivono col backslash
        val modello = v.nome.replace(Regex("([*?\\[\\\\])"), "\\\\$1")
        val p = try {
            ProcessBuilder("bsdtar", "-xOqf", f.path, "--", modello).also { it.environment()["LC_ALL"] = "C" }.redirectOutput(part).start()
        } catch (_: IOException) { throw IOException("bsdtar isn't installed, so archives can't be opened here") }
        val err = p.errorStream.bufferedReader().readText()
        if (!p.waitFor(300, TimeUnit.SECONDS)) { p.destroyForcibly(); part.delete(); throw IOException("«${out.name}» takes too long to extract") }
        if (p.exitValue() != 0) {
            part.delete()
            val perche = err.lines().firstOrNull { it.isNotBlank() }?.removePrefix("bsdtar: ")?.let { ": $it" } ?: ""
            throw IOException("«${out.name}» can't be extracted$perche")
        }
        if (!part.renameTo(out)) { part.delete(); throw IOException("Can't open «${out.name}»") }
        return out
    }
}

/**
 * Un file tirato fuori (allegato, voce d'archivio) aperto sopra il documento, col visore dell'app: foto e video nel
 * Visore, il resto nel Documento (che a sua volta può aprirne altri: uno zip dentro un'email). Niente «Delete»: è una
 * copia in cache. Copre del tutto quello che ha sotto: un clic non arriva al documento di sotto.
 */
@Composable
fun DentroFile(f: File, apri: (File) -> Unit, chiudi: () -> Unit) {
    val d = remember(f) { DiscoPc(f.parentFile) }
    val e = remember(f) { CloudEntry(f.path, f.name, false, f.length(), f.lastModified(), null, f.path) }
    // fondo pieno: il documento di sotto non traspare
    Box(Modifier.fillMaxSize().background(Tinte.fondoVisore).pointerInput(f) { awaitPointerEventScope { while (true) awaitPointerEvent() } }) {
        if (Tipi.isMedia(f.name)) Visore(d, listOf(e), 0, false, vai = {}, chiudi = chiudi, stella = null, cestina = null)
        else Documento(d, e, emptyList(), chiudi = chiudi, cestina = null, apri = apri)
    }
}
