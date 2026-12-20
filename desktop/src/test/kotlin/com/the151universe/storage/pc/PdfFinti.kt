package com.the151universe.storage.pc

import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest

/**
 * PDF scritti a mano per le prove: pagine con testo vero (Helvetica, una riga per «\n») e, se serve, protetti
 * da password con la cifratura standard più semplice (RC4 40 bit, revisione 2) fatta qui, senza programmi esterni.
 */
object PdfFinti {
    private val PAD = "28BF4E5E4E758A4164004E56FFFA01082E2E00B6D0683E802F0CA9FE6453697A".chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    private fun md5(vararg b: ByteArray) = MessageDigest.getInstance("MD5").run { b.forEach { update(it) }; digest() }
    private fun rc4(chiave: ByteArray, dati: ByteArray): ByteArray {
        val s = IntArray(256) { it }; var j = 0
        for (i in 0 until 256) { j = (j + s[i] + (chiave[i % chiave.size].toInt() and 0xFF)) and 0xFF; val t = s[i]; s[i] = s[j]; s[j] = t }
        var a = 0; var b = 0
        return ByteArray(dati.size) { k ->
            a = (a + 1) and 0xFF; b = (b + s[a]) and 0xFF; val t = s[a]; s[a] = s[b]; s[b] = t
            (dati[k].toInt() xor s[(s[a] + s[b]) and 0xFF]).toByte()
        }
    }
    private fun riempi(pw: String) = (pw.toByteArray(Charsets.ISO_8859_1) + PAD).copyOf(32)
    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }

    fun scrivi(f: File, pagine: List<String>, password: String? = null, larghezza: Int = 300, altezza: Int = 400) {
        val n = pagine.size
        val id = ByteArray(16) { (it * 7 + 3).toByte() }
        val p = -4
        // la chiave del file (algoritmo 3.2 di PDF 1.4, revisione 2)
        var chiave: ByteArray? = null; var o = ByteArray(0); var u = ByteArray(0)
        if (password != null) {
            o = rc4(md5(riempi(password + "-capo")).copyOf(5), riempi(password))
            val pb = byteArrayOf((p and 0xFF).toByte(), (p shr 8 and 0xFF).toByte(), (p shr 16 and 0xFF).toByte(), (p shr 24 and 0xFF).toByte())
            chiave = md5(riempi(password), o, pb, id).copyOf(5)
            u = rc4(chiave, PAD)
        }
        fun cifra(num: Int, b: ByteArray): ByteArray = chiave?.let { k ->
            rc4(md5(k, byteArrayOf((num and 0xFF).toByte(), (num shr 8 and 0xFF).toByte(), (num shr 16 and 0xFF).toByte(), 0, 0)).copyOf(10), b)
        } ?: b

        val out = ByteArrayOutputStream(); val pos = ArrayList<Int>()
        fun scrivi(s: String) = out.write(s.toByteArray(Charsets.ISO_8859_1))
        fun oggetto(num: Int, corpo: String) { pos += out.size(); scrivi("$num 0 obj\n$corpo\nendobj\n") }
        scrivi("%PDF-1.4\n")
        val kids = (0 until n).joinToString(" ") { "${4 + 2 * it} 0 R" }
        oggetto(1, "<< /Type /Catalog /Pages 2 0 R >>")
        oggetto(2, "<< /Type /Pages /Kids [$kids] /Count $n >>")
        oggetto(3, "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding /WinAnsiEncoding >>")
        pagine.forEachIndexed { i, t ->
            val num = 4 + 2 * i
            oggetto(num, "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 $larghezza $altezza] /Resources << /Font << /F1 3 0 R >> >> /Contents ${num + 1} 0 R >>")
            val righe = t.lines().joinToString(" 0 -26 Td ") { "(" + it.replace("\\", "\\\\").replace("(", "\\(").replace(")", "\\)") + ") Tj" }
            val dati = cifra(num + 1, "BT /F1 18 Tf 30 ${altezza - 50} Td $righe ET".toByteArray(Charsets.ISO_8859_1))
            pos += out.size(); scrivi("${num + 1} 0 obj\n<< /Length ${dati.size} >>\nstream\n"); out.write(dati); scrivi("\nendstream\nendobj\n")
        }
        val tot = 3 + 2 * n + (if (password != null) 1 else 0)
        if (password != null) oggetto(tot, "<< /Filter /Standard /V 1 /R 2 /O <${hex(o)}> /U <${hex(u)}> /P $p >>")
        val x = out.size()
        scrivi("xref\n0 ${tot + 1}\n0000000000 65535 f \n"); pos.forEach { scrivi(String.format("%010d 00000 n \n", it)) }
        scrivi("trailer\n<< /Size ${tot + 1} /Root 1 0 R /ID [<${hex(id)}> <${hex(id)}>]" + (if (password != null) " /Encrypt $tot 0 R" else "") + " >>\nstartxref\n$x\n%%EOF\n")
        f.writeBytes(out.toByteArray())
    }
}
