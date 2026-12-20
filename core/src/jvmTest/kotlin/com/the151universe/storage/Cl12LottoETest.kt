package com.the151universe.storage

import java.io.ByteArrayInputStream
import java.io.InputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.test.*

/** #cl12 lotto E (i 3 rotti rimasti dalla verifica finale sul telefono di prova, 13/12). */
class Cl12LottoETest {
    /** Minuscolo 10 px, maiuscolo 14 px (come Archivo condensato: il maiuscolo è più largo), il resto 10 px. */
    private val misura: (String) -> Float = { s -> s.sumOf { c -> if (c.isUpperCase()) 14.0 else 10.0 }.toFloat() }
    private val maiuscolo: (String) -> String = { it.uppercase() }

    /**
     * Linguette cercando (telefono di prova: «ME… · 2…», «CLOUD · 5…»): la vista disegna in MAIUSCOLO; misurato «Media · 258» il taglio
     * calcolato, disegnato maiuscolo, usciva dalla linguetta. Misurato come disegnato, ci sta sempre.
     */
    @Test fun linguettaMisurataComeDisegnata() {
        val w = 110f
        val vecchia = Scritte.linguetta("Media", "258", w, misura)
        assertTrue(misura(maiuscolo(vecchia)) > w, "il difetto: misurata minuscola, disegnata maiuscola non ci sta («${maiuscolo(vecchia)}»)")
        val disegnata = Scritte.misuraDisegnata(misura, maiuscolo)
        for ((nome, conto) in listOf("Media" to "258", "Cloud" to "500+", "Phone" to "2", "Docs" to "0")) for (larga in listOf(60f, 90f, 110f, 140f, 300f)) {
            val t = Scritte.linguetta(nome, conto, larga, disegnata)
            assertTrue(t.endsWith(" · $conto"), "il conto sempre intero: «$t»")
            assertTrue(t.first() == nome.first(), "il nome mai assente: «$t»")
            // ci sta, o è già al minimo (una lettera + «…»): il minimo non si accorcia oltre
            assertTrue(disegnata(t) <= larga || t == nome.take(1) + "… · $conto", "«${maiuscolo(t)}» in $larga px")
        }
    }

    /** Riga di stato (telefono di prova: «…at random wi / th their look-alikes»): il pezzo che da solo non sta resta spezzabile agli spazi. */
    @Test fun pezzoTroppoLargoRestaSpezzabile() {
        val m: (String) -> Float = { it.length * 10f }
        val riga = "32 files · 20 at random with their look-alikes"
        // larga: ogni pezzo intero (NBSP), a capo solo dopo «·»
        assertEquals("32 files · 20 at random with their look-alikes", Scritte.capoFraPezzi(riga, 1000f, m))
        // stretta (il secondo pezzo, 36 caratteri = 360 px, non sta in 200): il pezzo corto resta unito, il lungo no
        val s = Scritte.capoFraPezzi(riga, 200f, m)
        assertEquals("32 files · 20 at random with their look-alikes", s)
        assertEquals(riga.length, s.length, "stessa lunghezza: gli span del telefono restano al posto")
        // senza larghezza: la regola di prima
        assertEquals(Scritte.capoFraPezzi(riga, 1000f, m), Scritte.capoFraPezzi(riga))
    }

    // ---------------------------------------------------------------- Favourites: nessuna richiesta di verifica si perde

    private class CloudLento(val ci: Set<String>) : CloudDrive {
        val dentro = CountDownLatch(1); val via = CountDownLatch(1)
        override val label = "lento-finto"; override val rootRef = "/"
        override val knowsInfo get() = true
        override fun info(ref: String): CloudEntry? {
            val p = java.net.URLDecoder.decode(ref, "UTF-8").trim('/')
            dentro.countDown(); via.await(5, TimeUnit.SECONDS) // la prima verifica resta «in corso» finché il test non la libera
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
     * telefono di prova (radice 31, vista 22): all'apertura del Cloud la verifica delle stelle gira; arriva la lista di un altro programma e la
     * radice chiede i suoi preferiti MENTRE quella gira. Prima la seconda richiesta era buttata: i preferiti di un altro programma
     * non li chiedeva più nessuno. Ora chi gira fa anche la richiesta arrivata durante.
     */
    @Test fun richiestaArrivataDuranteNonSiPerde() {
        val d = CloudLento(ci = setOf("F/a.jpg", "M/c.jpg"))
        Preferiti.dimentica(d.label)
        val stelle = listOf("cloud:F/a.jpg")
        val machine = listOf("M/c.jpg", "M/sparita.jpg")
        var primaCambiata: Boolean? = null
        val t = thread { primaCambiata = Preferiti.verificaNuove(d, stelle, machine = emptyList()) }
        assertTrue(d.dentro.await(5, TimeUnit.SECONDS))
        // la lista è arrivata: la radice conta 3 (non verificati) e chiede, mentre la prima è ancora in corso
        assertEquals(3, Preferiti.conta(d.label, stelle, machine))
        assertFalse(Preferiti.verificaNuove(d, stelle, machine), "in corso: non gira due volte, ma lascia la sua richiesta")
        d.via.countDown(); t.join(5000)
        assertEquals(true, primaCambiata, "chi girava ha fatto anche i preferiti della Machine: il numero è cambiato")
        assertFalse(Preferiti.daVerificare(d.label, stelle, machine), "nessuno resta da chiedere")
        assertEquals(2, Preferiti.conta(d.label, stelle, machine), "la radice = la vista")
        Preferiti.dimentica(d.label)
    }
}
