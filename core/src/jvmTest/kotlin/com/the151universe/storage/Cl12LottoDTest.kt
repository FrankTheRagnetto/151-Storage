package com.the151universe.storage

import java.io.ByteArrayInputStream
import java.io.InputStream
import kotlin.test.*

/** #cl12 lotto D (gli ultimi rotti visti sul telefono di prova, 12/12): le regole comuni di PC e telefono. */
class Cl12LottoDTest {
    /** Un carattere = 10 px, «…» compreso: la misura finta, uguale per tutti i casi. */
    private val misura: (String) -> Float = { it.length * 10f }

    /** Linguette cercando (telefono di prova: «● · 258», «· 0»): il nome si accorcia ma c'è SEMPRE, il conto è intero. */
    @Test fun linguettaMaiSenzaNome() {
        assertEquals("MEDIA · 258", Scritte.linguetta("MEDIA", "258", 200f, misura))
        assertEquals("ME… · 258", Scritte.linguetta("MEDIA", "258", 90f, misura))
        // meno posto del solo «…»: prima il taglio tornava «» e la linguetta diceva « · 258»
        assertEquals("M… · 258", Scritte.linguetta("MEDIA", "258", 40f, misura))
        assertEquals("M… · 500+", Scritte.linguetta("MEDIA", Scritte.contoTetto(501, 500), 10f, misura))
    }

    /** La regola del taglio: mai meno di [minimo] caratteri veri; nel MEZZO resta la coda. */
    @Test fun accorciaTieneIlMinimo() {
        assertEquals("abc", Scritte.accorcia("abc", 30f, misura))
        assertEquals("ab…", Scritte.accorcia("abcdef", 30f, misura))
        assertEquals("a…", Scritte.accorcia("abcdef", 0f, misura))
        assertEquals("ab…gh", Scritte.accorcia("abcdefgh", 50f, misura, Scritte.Taglio.MEZZO))
    }

    /** Ricerca cloud «· 500»: il tetto si dice «500+», mai un numero che sembra esatto. */
    @Test fun contoAlTetto() {
        assertEquals("500+", Scritte.contoTetto(501, Index.TETTO_RICERCA))
        assertEquals("500", Scritte.contoTetto(500, Index.TETTO_RICERCA))
        assertEquals("1,234+", Scritte.contoTetto(5000, 1234))
        assertEquals("12", Scritte.contoTetto(12, 500))
    }

    /** Visore aperto dalla ricerca: «LOOK-ALIKE 1 of 2 · 1 of 2» → una voce sola. */
    @Test fun contoFilaUnaVoce() {
        assertNull(Scritte.contoFila(1, 2, listOf(2)), "il gruppo È la fila: lo dice LOOK-ALIKE")
        assertNull(Scritte.contoFila(1, 10, listOf(10)))
        assertEquals("3 of 40", Scritte.contoFila(3, 40, listOf(2)), "il gruppo è un pezzo della fila: tutti e due")
        assertEquals("1 of 2", Scritte.contoFila(1, 2))
        assertNull(Scritte.contoFila(1, 1), "una sola: niente «1 of 1»")
        assertEquals("1,000 of 1,200", Scritte.contoFila(1000, 1200))
    }

    /**
     * Riga meta coi nomi lunghi (telefono di prova: « · Screenshot_2026…»: la cartella sparita; Similar: «…(1)(1).jpg» e «….jpg» uguali):
     * la cartella tiene sempre ~12 caratteri, il nome si accorcia nel MEZZO e la coda che distingue le copie resta.
     */
    @Test fun rigaPercorsoCartellaENome() {
        val cartella = "Camera/2025/09 2025 - Settembre"
        val a = "20250928_193902_05a6b7c8d9e0f1(1)(1).jpg"
        val b = "20250928_193902_05a6b7c8d9e0f1.jpg"
        val w = 400f // 40 caratteri
        val ra = Scritte.rigaPercorso("", cartella, a, "", w, misura)
        val rb = Scritte.rigaPercorso("", cartella, b, "", w, misura)
        assertTrue(misura(ra) <= w && misura(rb) <= w, "$ra / $rb")
        val cartA = ra.substringBefore(" · ")
        assertTrue(cartA.count { it != '…' } >= 12, "la cartella non sparisce: «$cartA»")
        assertTrue(ra.endsWith("(1)(1).jpg"), "la coda che distingue resta: «$ra»")
        assertTrue(rb.endsWith(".jpg"))
        assertNotEquals(ra, rb, "due copie diverse non si leggono uguali")
        // tutto ci sta: niente tagli
        assertEquals("F/a · x.jpg", Scritte.rigaPercorso("", "F/a", "x.jpg", "", 1000f, misura))
        // senza nome (il nome è il titolo): solo la cartella, nel mezzo, con prima e dopo interi
        val t = Scritte.rigaPercorso("deleted 2 Dec 2026 · from ", "Camera/2019/01 2019/sotto/ancora", "", "", 400f, misura)
        assertTrue(t.startsWith("deleted 2 Dec 2026 · from "), t)
        assertTrue(t.contains('…') && t.endsWith("ancora") && misura(t) <= 400f, t)
        // il nome intero ci sta accanto alla cartella minima: il nome resta intero, la cartella prende il resto
        val c = Scritte.rigaPercorso("", cartella, "IMG_1.jpg", "", 300f, misura)
        assertTrue(c.endsWith(" · IMG_1.jpg"), c)
        assertTrue(misura(c) <= 300f, c)
    }

    /** Righe di stato del telefono su due righe: a capo solo dopo «·», mai dentro un pezzo. */
    @Test fun capoSoloFraIPezzi() {
        val s = Scritte.capoFraPezzi("8 folders · 0/8 folders judged")
        assertEquals("8 folders · " + "0/8 folders judged", s)
        assertEquals("abc".length, Scritte.capoFraPezzi("abc").length)
        assertEquals("20 files · 20 at random with their look-alikes", Scritte.capoFraPezzi("20 files · " + Index.rigaRandom))
    }

    // ---------------------------------------------------------------- Favourites: il numero della radice = quello della vista

    private class CloudStelle(val ci: Set<String>, val rotti: MutableSet<String> = HashSet()) : CloudDrive {
        var domande = 0
        override val label = "stelle-finto"; override val rootRef = "/"
        override val knowsInfo get() = true
        override fun info(ref: String): CloudEntry? {
            val p = java.net.URLDecoder.decode(ref, "UTF-8").trim('/'); domande++
            if (p in rotti) throw java.io.IOException("rete")
            return if (p in ci) CloudEntry(ref, p.substringAfterLast('/'), false, 1, 1, null, p) else null
        }
        override fun list(dirRef: String, dirPath: String) = emptyList<CloudEntry>()
        override fun resolveDir(relPath: String, create: Boolean): String? = null
        override fun upload(dirRef: String, name: String, size: Long, open: () -> InputStream, progress: (Long) -> Unit, cancelled: () -> Boolean, mtime: Long) = UploadResult.Cancelled
        override fun open(entry: CloudEntry, start: Long, end: Long): InputStream = ByteArrayInputStream(ByteArray(0))
        override fun streamUri(entry: CloudEntry): Pair<String, Map<String, String>>? = null
        override fun check(): String? = null
        override fun rename(e: CloudEntry, newName: String) = ""
        override fun transfer(e: CloudEntry, destDir: String, copy: Boolean) = ""
        override fun readSmall(relPath: String): ByteArray? = null
        override fun putSmall(relPath: String, bytes: ByteArray) {}
        override fun moveTo(e: CloudEntry, destDir: String, name: String) {}
        override fun deletePath(relPath: String, isDir: Boolean) {}
        override fun setMtime(ref: String, mtime: Long) = false
    }

    /**
     * telefono di prova: radice «31 items», dentro 22. Il telefono verificava UNA volta, all'apertura del Cloud, quando i preferiti della
     * Machine non erano ancora arrivati: «fatto», e quelli arrivati dopo non li chiedeva più nessuno fino alla vista.
     */
    @Test fun preferitiDellaMachineArrivatiDopoSiVerificano() {
        val d = CloudStelle(ci = setOf("F/a.jpg", "F/b.jpg", "M/c.jpg"))
        Preferiti.dimentica(d.label)
        val stelle = listOf("cloud:F/a.jpg", "cloud:F/b.jpg")
        // all'apertura: la lista di un altro programma non c'è ancora
        assertFalse(Preferiti.verificaNuove(d, stelle, machine = emptyList()), "le stelle ci sono tutte: numero uguale")
        assertEquals(2, Preferiti.conta(d.label, stelle, machine = emptyList()))
        // arriva la lista: due preferiti di un altro programma, uno sparito dal cloud
        val machine = listOf("M/c.jpg", "M/sparita.jpg")
        assertEquals(4, Preferiti.conta(d.label, stelle, machine), "prima di chiedere: il numero vecchio")
        assertTrue(Preferiti.daVerificare(d.label, stelle, machine))
        assertTrue(Preferiti.verificaNuove(d, stelle, machine), "i nuovi si chiedono: il numero cambia")
        assertEquals(3, Preferiti.conta(d.label, stelle, machine))
        assertEquals(Preferiti.voci(d, stelle, machine).size, Preferiti.conta(d.label, stelle, machine), "la radice = la vista")
        // già chiesti: niente domande di nuovo
        val prima = d.domande
        assertFalse(Preferiti.daVerificare(d.label, stelle, machine))
        assertFalse(Preferiti.verificaNuove(d, stelle, machine)); assertEquals(prima, d.domande)
        Preferiti.dimentica(d.label)
    }

    /** Una domanda finita in errore non conta come risposta: si richiede la volta dopo. */
    @Test fun unErroreNonChiudeLaVerifica() {
        val d = CloudStelle(ci = setOf("F/a.jpg"), rotti = mutableSetOf("F/via.jpg"))
        Preferiti.dimentica(d.label)
        val stelle = listOf("cloud:F/a.jpg", "cloud:F/via.jpg")
        assertFalse(Preferiti.verificaNuove(d, stelle, machine = emptyList()))
        assertTrue(Preferiti.daVerificare(d.label, stelle, machine = emptyList()), "la rete ha fallito: resta da chiedere")
        d.rotti.clear()
        assertTrue(Preferiti.verificaNuove(d, stelle, machine = emptyList()))
        assertEquals(1, Preferiti.conta(d.label, stelle, machine = emptyList()))
        Preferiti.dimentica(d.label)
    }
}
