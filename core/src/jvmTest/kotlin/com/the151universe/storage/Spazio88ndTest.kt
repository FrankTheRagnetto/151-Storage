package com.the151universe.storage

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** #88nd lo spazio vero (uscite di `df`/`du` come le dà la Storage cloud) e dove si giudica. Dati inventati. */
class Spazio88ndTest {
    @Test fun dfDellaBox() {
        val u = Spazio.leggiDf("Filesystem      1K-blocks       Used  Available Use% Mounted on\nu1        5155185280 3995864192 1159321088  78% /home\n")!!
        assertEquals(5155185280L * 1024, u.totale); assertEquals(3995864192L * 1024, u.usato)
        assertEquals("3.72 of 4.80 TiB used", Spazio.rigaUso(u, true))
        assertEquals("≈3.72 of 4.80 TiB used", Spazio.rigaUso(u, false))
        assertNull(Spazio.leggiDf("df: not allowed\n"))
    }

    @Test fun duDiUnaSottocartella() {
        // #4wbx una sottocartella per comando: `du -b --max-depth=1 <percorso>`, alla radice «./Nome» (abs("") = ".")
        val p = Spazio.leggiDuUna("./Foto", "300\t./Foto/2019\n200\t./Foto/2020\n50\t./Foto/.nascosta\n600\t./Foto\n")!!
        assertEquals(600, p.byte); assertEquals(2, p.cartelle) // la nascosta non conta
        assertEquals("2 folders · 600 B", Spazio.riga(p, true))
        assertEquals("11 files · ≈" + Scritte.misura(9000), Spazio.riga(Spazio.Peso(9000, 0, 11), false))
        assertEquals("Empty", Spazio.riga(Spazio.leggiDuUna("Vuota", "4096\tVuota\n")!!, true))
        // nomi con spazi e apici; un «Foto 2» accanto non è dentro «Foto»
        val q = Spazio.leggiDuUna("Foto/07 2019 - Amster'dam", "300\tFoto/07 2019 - Amster'dam\n")!!
        assertEquals(300, q.byte); assertEquals(0, q.cartelle)
        assertEquals(1, Spazio.leggiDuUna("Foto", "5\tFoto 2\n7\tFoto/a\n9\tFoto\n")!!.cartelle)
        // illeggibile: du non stampa la riga della cartella
        assertNull(Spazio.leggiDuUna("Chiusa", "du: cannot read directory 'Chiusa': Permission denied\n"))
    }

    /** Un cloud finto coi soli file piccoli (le liste nascoste alla radice); [muto] = la rete non risponde. */
    private class Piccoli : CloudDrive {
        val file = HashMap<String, ByteArray>(); var muto = false
        override val label = "finto"; override val rootRef = "/"
        override fun list(dirRef: String, dirPath: String) = emptyList<CloudEntry>()
        override fun resolveDir(relPath: String, create: Boolean): String? = null
        override fun upload(dirRef: String, name: String, size: Long, open: () -> java.io.InputStream, progress: (Long) -> Unit, cancelled: () -> Boolean, mtime: Long) = UploadResult.Cancelled
        override fun open(entry: CloudEntry, start: Long, end: Long): java.io.InputStream = java.io.ByteArrayInputStream(ByteArray(0))
        override fun streamUri(entry: CloudEntry): Pair<String, Map<String, String>>? = null
        override fun check(): String? = null
        override fun rename(e: CloudEntry, newName: String) = ""
        override fun transfer(e: CloudEntry, destDir: String, copy: Boolean) = ""
        override fun readSmall(relPath: String): ByteArray? { if (muto) throw java.io.IOException("muto"); return file[relPath] }
        override fun putSmall(relPath: String, bytes: ByteArray) { if (muto) throw java.io.IOException("muto"); file[relPath] = bytes }
        override fun moveTo(e: CloudEntry, destDir: String, name: String) {}
        override fun deletePath(relPath: String, isDir: Boolean) {}
    }

    /**
     * #88nd riaperta (13:17: in «Projects › … › Covers › Techno» «27 dates to confirm», FIX DATES e nel visore
     * la data col «?» al posto del nome). La regola vecchia accendeva una cima con un ✓, una ★ o UNA DATA: le date seguono
     * le foto spostate, e una foto spostata da Camera accendeva tutto Projects. Adesso una lista scritta nel cloud.
     */
    @Test fun siGiudicaSoloNelleCartelleScelte() {
        val casa = CasaDati(kotlin.io.path.createTempDirectory("dove-88nd").toFile())
        val altra = CasaDati(kotlin.io.path.createTempDirectory("dove-88nd-2").toFile())
        try {
            val drive = Piccoli()
            // il seme: solo i ✓ (non le stelle, non le date), solo le cime, niente cartelle nascoste né preferite
            assertEquals(setOf("Foto", "Scuola"), DoveSiGiudica.cimeDi(sequenceOf("cloud:Foto/2021/a.jpg", "cloud:Scuola/x.JPG", "cloud:Film/", "cloud:.prove/y.jpg", "file:/home/a.jpg", "phone:/x")))
            // il primo apparecchio non trova la lista: la scrive dai suoi ✓ (una data sistemata in «Progetti» non conta)
            val visti = sequenceOf("cloud:Foto/2021/01 2021/a.jpg", "cloud:Scuola/b.jpg")
            assertEquals(setOf("Foto", "Scuola"), DoveSiGiudica.leggi(casa, drive) { visti })
            assertTrue(drive.file.containsKey(DoveSiGiudica.REMOTE), "la lista è nel cloud")
            val c = DoveSiGiudica.cartelle(casa)
            assertTrue(DoveSiGiudica.si("Foto/2021/01 2021", c)); assertTrue(DoveSiGiudica.si("Foto/2021/01 2021/a.jpg", c)); assertTrue(DoveSiGiudica.si("Scuola", c))
            // il caso dell'utente, con nomi inventati: una cartella profonda fuori dalla lista, e il suo file
            assertFalse(DoveSiGiudica.si("Progetti/Arte/Playlist/Covers/Techno", c)); assertFalse(DoveSiGiudica.si("Progetti/Arte/Playlist/Covers/Techno/x.jpg", c))
            assertFalse(DoveSiGiudica.si("Fotografi/x.jpg", c), "solo la cartella, non i nomi che cominciano uguale"); assertFalse(DoveSiGiudica.si("", c))
            // l'altro apparecchio legge la stessa (il suo seme, diverso, non vale: la lista c'è già)
            assertEquals(setOf("Foto", "Scuola"), DoveSiGiudica.leggi(altra, drive) { sequenceOf("cloud:Progetti/z.jpg") })
            // scelta a mano: «Stop judging here» su una, «Judge photos here» su un'altra; il secondo apparecchio la vede
            DoveSiGiudica.metti(casa, drive, listOf("Scuola"), false); DoveSiGiudica.metti(casa, drive, listOf("Progetti/Arte"), true)
            assertEquals(setOf("Foto", "Progetti/Arte"), DoveSiGiudica.leggi(altra, drive) { emptySequence() })
            assertTrue(DoveSiGiudica.qui(altra, "Progetti/Arte/Playlist")); assertFalse(DoveSiGiudica.qui(altra, "Scuola/b.jpg"))
            // spostata dall'app: la scelta la segue
            DoveSiGiudica.spostato(casa, drive, "Foto", "Archivio/Foto")
            assertEquals(setOf("Archivio/Foto", "Progetti/Arte"), DoveSiGiudica.cartelle(casa))
            // cloud muto: quella ricordata sul disco, niente scritto; rotta lassù: non toccata
            drive.muto = true; DoveSiGiudica.dimentica()
            assertEquals(setOf("Archivio/Foto", "Progetti/Arte"), DoveSiGiudica.leggi(casa, drive) { sequenceOf("cloud:Altro/a.jpg") })
            drive.muto = false; drive.file[DoveSiGiudica.REMOTE] = "{rotto".toByteArray()
            assertEquals(setOf("Archivio/Foto", "Progetti/Arte"), DoveSiGiudica.leggi(casa, drive) { sequenceOf("cloud:Altro/a.jpg") })
            assertEquals("{rotto", String(drive.file[DoveSiGiudica.REMOTE]!!))
        } finally { casa.filesDir.deleteRecursively(); altra.filesDir.deleteRecursively(); DoveSiGiudica.dimentica() }
    }

    @Test fun memoFrescaPoiVecchiaEDopoUnGesto() {
        val dir = kotlin.io.path.createTempDirectory("spazio").toFile()
        val drive = object : CloudDrive {
            override fun uso() = Spazio.Uso(1000, 400)
            override fun pesi(relDir: String, prima: Map<String, Spazio.Peso>) = mapOf("A" to Spazio.Peso(10, 0, 3))
            override val label = "finto"; override val rootRef = "/"
            override fun list(dirRef: String, dirPath: String) = emptyList<CloudEntry>()
            override fun resolveDir(relPath: String, create: Boolean): String? = null
            override fun upload(dirRef: String, name: String, size: Long, open: () -> java.io.InputStream, progress: (Long) -> Unit, cancelled: () -> Boolean, mtime: Long) = UploadResult.Cancelled
            override fun open(entry: CloudEntry, start: Long, end: Long): java.io.InputStream = java.io.ByteArrayInputStream(ByteArray(0))
            override fun streamUri(entry: CloudEntry): Pair<String, Map<String, String>>? = null
            override fun check(): String? = null
            override fun rename(e: CloudEntry, newName: String) = ""
            override fun transfer(e: CloudEntry, destDir: String, copy: Boolean) = ""
            override fun readSmall(relPath: String): ByteArray? = null
            override fun putSmall(relPath: String, bytes: ByteArray) {}
            override fun moveTo(e: CloudEntry, destDir: String, name: String) {}
            override fun deletePath(relPath: String, isDir: Boolean) {}
        }
        val m = Spazio.Memo(); m.usa(dir, "prova")
        assertTrue(m.serve(""))
        assertTrue(m.misura(drive, ""))
        assertEquals(true, m.peso("", "A")!!.second); assertEquals(true, m.uso()!!.second)
        assertFalse(m.serve(""))
        CambiCloud.tocca() // un gesto dell'app sul cloud: la misura non è più vera
        assertEquals(false, m.peso("", "A")!!.second); assertTrue(m.serve(""))
        // riaperta: l'ultima misura c'è subito, ma «≈»
        val m2 = Spazio.Memo(); m2.usa(dir, "prova")
        assertEquals(10, m2.peso("", "A")!!.first.byte); assertEquals(false, m2.peso("", "A")!!.second); assertEquals(false, m2.uso()!!.second)
        dir.deleteRecursively()
    }
}
