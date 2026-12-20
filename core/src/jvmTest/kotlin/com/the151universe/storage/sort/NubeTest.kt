package com.the151universe.storage.sort

import com.the151universe.storage.CloudDrive
import com.the151universe.storage.CloudEntry
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * I gesti del vecchio Sorter (livello Safe) come li vede il disco, l'unica cosa che [Nube] guarda: il motore `Lavoro`
 * è andato via in #cc13 (nessuno schermo lo apriva più). MOVE sposta in `<cartella>/<nome>`; COPY copia con la sua
 * data; D porta in `_trash` della madre; Undo rifà al contrario (una copia annullata va in `_trash`, una cartella
 * rimasta vuota se ne va), come faceva lui.
 */
class Mano(private val m: File) {
    private val pila = ArrayList<() -> Unit>()
    private fun cestino(nome: String) = Smista.nomeLibero(File(m, Smista.NOME_TRASH).apply { mkdirs() }, nome)
    private fun pota(d: File) { if (d != m && d.list()?.isEmpty() == true) d.delete() }
    private fun muovi(a: File, b: File) { b.parentFile.mkdirs(); Files.move(a.toPath(), b.toPath()) }

    fun sposta(k: String, cartella: String) {
        val da = File(m, k); val a = File(m, "$cartella/${da.name}"); muovi(da, a)
        pila += { muovi(a, da); pota(a.parentFile) }
    }
    fun copia(k: String, cartella: String) {
        val da = File(m, k); val a = File(m, "$cartella/${da.name}"); a.parentFile.mkdirs()
        Files.copy(da.toPath(), a.toPath(), StandardCopyOption.COPY_ATTRIBUTES)
        pila += { muovi(a, cestino(a.name)); pota(a.parentFile) }
    }
    fun butta(k: String) { val da = File(m, k); val t = cestino(da.name); muovi(da, t); pila += { muovi(t, da) } }
    fun annulla() = pila.removeLast()()
}

/** La cartella del cloud nel Sorter, su [CloudFinto] con file anonimi fatti al momento. */
class NubeTest {
    private val casa = File(System.getProperty("casa.prove") ?: "build/casa-prove")
    private val T0 = 1_720_000_000_000L

    private class Banco(val nube: File, val lassu: File, val drive: CloudFinto, val m: File)

    private fun banco(conLista: Boolean = false): Banco {
        val base = File(casa, "nube" + System.nanoTime())
        val nube = File(base, "cloud"); val lassu = File(nube, "Camera/2024/07 2024")
        File(lassu, "sub").mkdirs(); File(nube, ".trash").mkdirs()
        for ((n, t) in listOf("a.jpg" to "aaaa", "b.jpg" to "bbbbb", "c.jpg" to "cc", "sub/d.jpg" to "dddddd")) File(lassu, n).apply { writeText(t); setLastModified(T0) }
        return Banco(nube, lassu, CloudFinto(nube, conLista), File(base, "telefono/07 2024"))
    }

    private fun giu(b: Banco) = assertEquals("", Nube.scarica(b.drive, "Camera/2024/07 2024", b.m, "finto"))
    private fun segnati() = ArrayList<String>()

    @Test fun scendeSmistaSaleFinisce() {
        for (conLista in listOf(false, true)) {
            val b = banco(conLista); giu(b)
            assertEquals("aaaa", File(b.m, "a.jpg").readText())
            assertEquals(T0, File(b.m, "a.jpg").lastModified(), "la data del cloud, mai «oggi»")
            assertEquals(4, Nube.leggi(b.m)!!.getJSONObject("file").length())
            val l = Mano(b.m)
            l.sposta("a.jpg", "Best")
            l.butta("b.jpg")
            l.copia("c.jpg", "Share")
            // il cloud ha cambiato d.jpg nel frattempo: quel gesto non si fa
            l.sposta("sub/d.jpg", "Altro")
            File(b.lassu, "sub/d.jpg").writeText("cambiato da un altro")
            // giro in sottofondo: spostamenti e cestino salgono, la copia no
            val r = Nube.sottofondo(b.m, b.drive, attesaMs = 0)
            assertEquals("", r.errore)
            assertEquals(1, r.fatti.spostati); assertEquals(1, r.fatti.cestino)
            assertTrue(File(b.lassu, "Best/a.jpg").isFile); assertFalse(File(b.lassu, "a.jpg").exists())
            assertFalse(File(b.lassu, "b.jpg").exists())
            val voce = File(b.nube, ".trash").listFiles()!!.single()
            val meta = JSONObject(File(voce, "meta.json").readText())
            assertEquals("Camera/2024/07 2024/b.jpg", meta.getString("origRel")); assertEquals(voce.name, meta.getString("id"))
            assertEquals("bbbbb", File(voce, "b.jpg").readText(), "nel cestino del cloud, intero")
            assertFalse(File(b.lassu, "Share/c.jpg").exists(), "le copie aspettano «Finished»")
            assertEquals("cambiato da un altro", File(b.lassu, "sub/d.jpg").readText(), "cambiato lassù: mai sovrascritto")
            assertEquals("Altro/d.jpg", r.guarda.single().getString("rel"))
            // Undo del cestino: b.jpg torna qui e, al giro dopo, esce dal cestino del cloud
            l.annulla(); l.annulla(); l.annulla()
            assertTrue(File(b.m, "b.jpg").isFile)
            val r2 = Nube.sottofondo(b.m, b.drive, attesaMs = 0)
            assertEquals(1, r2.fatti.ripristinati, r2.json().toString())
            assertEquals("bbbbb", File(b.lassu, "b.jpg").readText()); assertFalse(voce.exists(), "la voce del cestino se ne va col file")
            // di nuovo la copia, poi «Finished»
            l.copia("c.jpg", "Share")
            val segni = segnati()
            val fine = Nube.rientra(b.m, b.drive, { segni += it; "" })
            assertEquals("", fine.errore, fine.json().toString())
            assertEquals(1, fine.fatti.nuovi); assertEquals("cc", File(b.lassu, "Share/c.jpg").readText())
            assertEquals(T0, File(b.lassu, "Share/c.jpg").lastModified(), "la copia sale con la sua data")
            assertEquals(listOf("Camera/2024/07 2024"), segni, "a cartella finita: Sorted")
            assertEquals("cambiato da un altro", File(b.lassu, "sub/d.jpg").readText())
            assertTrue(b.drive.sopra.isEmpty(), "mai sopra un file del cloud: ${b.drive.sopra}")
            // d.jpg è solo qui: la copia non si può togliere
            assertEquals("1 file(s) to look at are only here.", Nube.restaQui(b.m, fine))
        }
    }

    @Test fun unDownloadMonconeNonPrendeMaiIlNome() {
        val b = banco(); b.drive.tronca += "c.jpg"
        val e = Nube.scarica(b.drive, "Camera/2024/07 2024", b.m, "finto")
        assertTrue("did not come down" in e, e)
        assertFalse(File(b.m, "c.jpg").exists(), "un file a metà non ha mai il nome vero")
        assertFalse(File(b.m, "c.jpg.part").exists())
        assertNull(Nube.leggi(b.m), "nessuna fotografia finché non è tutto intero")
        // la rete torna: riprende senza riscaricare ciò che è già arrivato
        b.drive.tronca.clear(); val prima = b.drive.letture
        giu(b)
        assertEquals(1, b.drive.letture - prima, "solo c.jpg di nuovo")
        assertEquals("cc", File(b.m, "c.jpg").readText())
    }

    @Test fun stopAMetaNonLasciaNomiFinti() {
        val b = banco()
        var n = 0
        val e = Nube.scarica(b.drive, "Camera/2024/07 2024", b.m, "finto", stop = { n++ > 3 }, fili = 1)
        assertTrue(e.startsWith("Stopped"), e)
        assertNull(Nube.leggi(b.m))
        for (f in b.m.walkTopDown().filter { it.isFile }) assertEquals(File(b.lassu, f.relativeTo(b.m).path).length(), f.length(), "${f.name}: solo file interi")
    }

    @Test fun cancellatoQuiMaCambiatoLassuNonSiCancella() {
        val b = banco(); giu(b)
        Mano(b.m).butta("a.jpg")
        File(b.lassu, "a.jpg").apply { writeText("nuovo contenuto"); setLastModified(T0 + 86_400_000L) }
        val r = Nube.sottofondo(b.m, b.drive, attesaMs = 0)
        assertEquals(0, r.fatti.cestino)
        assertEquals("nuovo contenuto", File(b.lassu, "a.jpg").readText(), "mai cancellato")
        assertTrue(File(b.nube, ".trash").listFiles()!!.isEmpty())
        assertEquals("a.jpg", r.guarda.single().getString("rel"))
        // stessa dimensione ma data diversa: è un altro file, anche lui intoccabile
        val b2 = banco(); giu(b2)
        Mano(b2.m).sposta("c.jpg", "Via")
        File(b2.lassu, "c.jpg").apply { writeText("zz"); setLastModified(T0 + 5_000) }
        val r2 = Nube.rientra(b2.m, b2.drive, { "" })
        assertEquals("zz", File(b2.lassu, "c.jpg").readText()); assertFalse(File(b2.lassu, "Via/c.jpg").exists())
        assertTrue(r2.guarda.any { it.getString("rel") == "Via/c.jpg" })
        assertTrue(b2.drive.sopra.isEmpty())
    }

    @Test fun unUndoVeloceNonArrivaMaiAlCloud() {
        val b = banco(); giu(b)
        val l = Mano(b.m); l.butta("a.jpg")
        val t = Thread { Thread.sleep(300); l.annulla() }; t.start()
        val r = Nube.sottofondo(b.m, b.drive, attesaMs = 1500)
        t.join()
        assertEquals(0, r.fatti.cestino); assertTrue(File(b.lassu, "a.jpg").isFile)
        assertTrue(File(b.nube, ".trash").listFiles()!!.isEmpty())
    }

    @Test fun dateENomiPresiAFinished() {
        val b = banco(); giu(b)
        val l = Mano(b.m)
        // una data nuova (Fix dates) sale SUBITO col giro di sottofondo, e solo se lassù il file è quello di prima
        File(b.m, "a.jpg").setLastModified(T0 - 86_400_000L * 365)
        File(b.m, "c.jpg").setLastModified(T0 - 86_400_000L * 365)
        File(b.lassu, "c.jpg").setLastModified(T0 + 60_000)   // cambiato lassù
        // una copia nuova il cui nome lassù è già preso da un file diverso
        File(b.lassu, "Share").mkdirs(); File(b.lassu, "Share/b.jpg").apply { writeText("di un altro"); setLastModified(T0) }
        l.copia("b.jpg", "Share")
        val s = Nube.sottofondo(b.m, b.drive, attesaMs = 0)
        assertEquals(1, s.fatti.date, s.json().toString()); assertEquals(0, s.fatti.nuovi, "le copie aspettano «Finished»")
        assertEquals(T0 - 86_400_000L * 365, File(b.lassu, "a.jpg").lastModified(), "la data sale subito, senza «Finished»")
        assertEquals(listOf("c.jpg"), s.guarda.map { it.getString("rel") })
        val r = Nube.rientra(b.m, b.drive, { "" })
        assertEquals("", r.errore, r.json().toString())
        assertEquals(0, r.fatti.date, "già salita")
        assertEquals(T0 + 60_000, File(b.lassu, "c.jpg").lastModified(), "cambiato lassù: la data non si tocca")
        assertEquals("di un altro", File(b.lassu, "Share/b.jpg").readText(), "nome preso: mai sopra")
        assertFalse(File(b.lassu, "Share/b (1).jpg").exists(), "nome preso: non sale nemmeno accanto")
        assertEquals(setOf("Share/b.jpg"), r.guarda.map { it.getString("rel") }.toSet())
        assertTrue(b.drive.sopra.isEmpty())
        assertNotEquals(null, Nube.restaQui(b.m, r))
    }

    @Test fun finitoPulitoSegnaSortedESiPuoTogliere() {
        val b = banco(); giu(b)
        val l = Mano(b.m)
        l.sposta("a.jpg", "Best")
        l.butta("b.jpg")
        val segni = segnati()
        val r = Nube.rientra(b.m, b.drive, { segni += it; "" })
        assertEquals("", r.errore); assertEquals(1, r.fatti.spostati); assertEquals(1, r.fatti.cestino)
        assertEquals(listOf("Camera/2024/07 2024"), segni)
        assertNull(Nube.restaQui(b.m, r), "il cloud ha tutto: la copia si può togliere")
        assertTrue(Nube.piano(b.m, Nube.leggi(b.m)!!).vuoto)
        // il segno che non si mette si dice
        val r2 = Nube.rientra(b.m, b.drive, { "there is no «Sorted» mark in this cloud" })
        assertEquals("there is no «Sorted» mark in this cloud", r2.segni)
    }

    @Test fun ilCloudCheNonRispondeNonPerdeNiente() {
        val b = banco(); giu(b)
        Mano(b.m).butta("a.jpg")
        val giu = object : CloudDrive by b.drive {
            override fun info(ref: String): CloudEntry? = throw java.io.IOException("network down")
        }
        val r = Nube.sottofondo(b.m, giu, attesaMs = 0)
        assertNotEquals("", r.errore)
        assertTrue(File(b.lassu, "a.jpg").isFile)
        assertTrue(r.guarda.isEmpty(), "la rete giù non è «To look at»: si riprova")
        assertEquals(1, Nube.sottofondo(b.m, b.drive, attesaMs = 0).fatti.cestino, "al giro dopo sale")
    }
}
