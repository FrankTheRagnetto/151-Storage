package com.the151universe.storage

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * l'albero di `ls -lRa` letto riga per riga, senza Regex (98→290 MB all'apertura sul telefono di prova). Deve dare
 * ESATTAMENTE le voci del vecchio lettore (byte interi + Regex), che qui resta come metro.
 */
class AlberoLsTest {
    /** Il lettore di prima (SftpDrive.listAll fino a 9d7bd3c), copiato tale e quale. */
    private fun vecchio(text: String, root: String, r: String): List<CloudEntry>? {
        if (text.isBlank()) return null
        val out = ArrayList<CloudEntry>()
        val line = Regex("""^([dl-])\S*\s+\d+\s+\S+\s+\S+\s+(\d+)\s+(\d+)\s(.*)$""")
        var dir: String? = null; var hiddenDir = false; var prevBlank = true
        for (l in text.split('\n')) {
            if (l.isEmpty()) { prevBlank = true; continue }
            if (prevBlank && l.endsWith(":") && !l.startsWith("total ")) {
                val d = l.dropLast(1).trimEnd('/')
                val sub = when { d == root -> ""; d.startsWith("$root/") -> d.removePrefix("$root/"); else -> null }
                dir = sub?.let { listOf(r, it).filter { x -> x.isNotEmpty() }.joinToString("/") }
                hiddenDir = dir?.split('/')?.any { it.startsWith('.') } == true
                prevBlank = false; continue
            }
            prevBlank = false
            val m = line.find(l) ?: continue
            val d = dir ?: continue
            if (hiddenDir) continue
            val (kind, size, time, name) = m.destructured
            if (kind == "l" || name == "." || name == ".." || name.startsWith('.')) continue
            val p = if (d.isEmpty()) name else "$d/$name"
            val isDir = kind == "d"
            val ref = WebDav.encPath(p).let { if (isDir) it else it.trimEnd('/') }
            out += CloudEntry(ref, name, isDir, if (isDir) -1 else size.toLong(), time.toLong() * 1000L, null, p)
        }
        return out
    }

    private fun nuovo(text: String, root: String, r: String): List<CloudEntry>? {
        val a = AlberoLs(root, r)
        text.split('\n').forEach { a.riga(it) }
        return if (a.vuoto) null else a.voci
    }

    private fun voce(e: CloudEntry) = listOf(e.ref, e.name, e.isDir, e.size, e.mtime, e.path).joinToString("|")

    private val ls = """
/home/active/Camera:
total 12
drwxr-xr-x  4 u123456 u123456     4096 1700000000 .
drwxr-xr-x 20 u123456 u123456     4096 1700000001 ..
drwxr-xr-x  2 u123456 u123456     4096 1700000002 2021
-rw-r--r--  1 u123456 u123456 12345678 1700000003 GOPR0001.MP4
-rw-r--r--  1 u123456 u123456       10 1700000004 nome con  due spazi.jpg
-rw-r--r--  1 u123456 u123456       10 1700000005  spazio davanti.jpg
-rw-r--r--  1 u123456 u123456       10 1700000006 .nascosto.jpg
lrwxrwxrwx  1 u123456 u123456        7 1700000007 link -> 2021
-rw-r--r--  1 u123456 u123456       10 1700000008 Città d'estate «2000's» 🌊.jpg
-rw-r--r--  1 u123456 u123456      1x0 1700000009 byte storti.jpg
-rw-r--r--  1 u123456 u123456       10 1700000010
-rw-r--r--  1 u123456 u123456       10 1700000011
-rw-r--r--	1	u123456	u123456	10	1700000012	tab.jpg
crw-r--r--  1 u123456 u123456       10 1700000013 dispositivo
drwxr-xr-x  2 u123456 u123456     4096 1700000014 .trash

/home/active/Camera/2021:
total 4
-rw-r--r--  1 u123456 u123456     2048 1600000000 IMG_0001.JPG
-rw-r--r--  1 u123456 u123456     2048 1600000001 finisce con due punti:

/home/active/Camera/.trash:
-rw-r--r--  1 u123456 u123456     2048 1600000002 via.jpg

/altrove:
-rw-r--r--  1 u123456 u123456     2048 1600000003 fuori.jpg
""".trimStart('\n')

    /** #tq8m l'uscita di «ls -la cartella/asterisco» (CloudDrive.listFigli): i file sciolti PRIMA della prima intestazione si saltano. */
    @Test fun figliUnLivello() {
        val out = "-rw-rw-r-- 1 u u 5367367 1757323398 Covers/Loose.png\n\nCovers/1. A:\ntotal 2\n" +
            "drwxrwxr-x 2 u u 11 1797344547 .\ndrwxrwxr-x 10 u u 11 1797344353 ..\n-rw-rw-r-- 1 u u 710663 1797194333 1. One.png\n\n" +
            "Covers/2. B:\ntotal 1\n-rw-rw-r-- 1 u u 10 1797194334 x.jpg\n"
        val v = nuovo(out, "Covers", "Covers")!!
        assertEquals(listOf("Covers/1. A/1. One.png", "Covers/2. B/x.jpg"), v.map { it.path })
        assertEquals(710663L, v[0].size)
    }

    @Test fun stesseVociDelLettoreDiPrima() {
        val v = vecchio(ls, "/home/active/Camera", "Camera")!!
        val n = nuovo(ls, "/home/active/Camera", "Camera")!!
        assertEquals(v.map(::voce), n.map(::voce))
        assertTrue(n.any { it.name == "nome con  due spazi.jpg" } && n.any { it.name == " spazio davanti.jpg" } && n.any { it.name == "tab.jpg" })
        assertTrue(n.none { it.name.startsWith(".") || it.name == "link -> 2021" || it.name == "via.jpg" || it.name == "fuori.jpg" })
        assertEquals(12345678L, n.first { it.name == "GOPR0001.MP4" }.size)
        assertEquals(1600000000_000L, n.first { it.name == "IMG_0001.JPG" }.mtime)
    }

    @Test fun radiceDelCloudEVuoto() {
        val r = ls.replace("/home/active/Camera", "/home/active")
        assertEquals(vecchio(r, "/home/active", "")!!.map(::voce), nuovo(r, "/home/active", "")!!.map(::voce))
        assertNull(nuovo("", "/x", "x")); assertNull(nuovo("\n  \n", "/x", "x")); assertNull(vecchio("\n  \n", "/x", "x"))
    }

    @Test fun righeACaso() {
        // stesse risposte del Regex su righe storte fatte a caso coi pezzi che contano (senza \r: per il Regex «$» sta
        // anche prima di un \r finale e «.» non lo prende; ls non lo scrive mai)
        val pezzi = listOf("-", "d", "l", "c", "rw-", " ", "  ", "\t", "1", "12", "u", "x", "1700000000", ":", ".", "a b", "\u000B")
        val rnd = java.util.Random(151)
        val re = Regex("""^([dl-])\S*\s+\d+\s+\S+\s+\S+\s+(\d+)\s+(\d+)\s(.*)$""")
        repeat(20_000) {
            val l = buildString { repeat(1 + rnd.nextInt(14)) { append(pezzi[rnd.nextInt(pezzi.size)]) } }
            val m = re.find(l); val c = AlberoLs.campi(l)
            if (m == null) assertNull(c, "solo il lettore nuovo: «$l»")
            else {
                val ok = c ?: error("solo il Regex: «$l»")
                assertEquals(m.groupValues[2], l.substring(ok[0], ok[1]), l); assertEquals(m.groupValues[3], l.substring(ok[2], ok[3]), l)
                assertEquals(m.groupValues[4], l.substring(ok[4]), l)
            }
        }
    }
}
