package com.the151universe.storage.pc

import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Una cartella del cloud nel Sorter, su un cloud FINTO (rclone «alias» su una cartella della casa delle prove; la
 * config vera di rclone non si legge: RCLONE_CONFIG punta lì). Scende, si smista, i gesti salgono, si finisce.
 */
class NuvolaTest {
    /**
     * I gesti del vecchio Sorter (Safe) come li vede il disco, l'unica cosa che [Nuvola] guarda (il motore `Lavoro` è
     * andato via in #cc13; gemello di `Mano` in NubeTest): MOVE in `<cartella>/<nome>`, COPY con la sua data, D in
     * `_trash`; Undo al contrario (copia annullata in `_trash`, cartella vuota via).
     */
    private class Mano(private val m: File) {
        private val pila = ArrayList<() -> Unit>()
        private fun cestino(nome: String): File { val d = File(m, "_trash").apply { mkdirs() }; var f = File(d, nome); var i = 1
            while (f.exists()) { f = File(d, nome.substringBeforeLast('.') + " (${i++})." + nome.substringAfterLast('.')) }; return f }
        private fun pota(d: File) { if (d != m && d.list()?.isEmpty() == true) d.delete() }
        private fun muovi(a: File, b: File) { b.parentFile.mkdirs(); Files.move(a.toPath(), b.toPath()) }
        fun sposta(k: String, cartella: String) { val da = File(m, k); val a = File(m, "$cartella/${da.name}"); muovi(da, a); pila += { muovi(a, da); pota(a.parentFile) } }
        fun copia(k: String, cartella: String) {
            val da = File(m, k); val a = File(m, "$cartella/${da.name}"); a.parentFile.mkdirs()
            Files.copy(da.toPath(), a.toPath(), StandardCopyOption.COPY_ATTRIBUTES); pila += { muovi(a, cestino(a.name)); pota(a.parentFile) }
        }
        fun butta(k: String) { val da = File(m, k); val t = cestino(da.name); muovi(da, t); pila += { muovi(t, da) } }
        fun annulla() = pila.removeLast()()
    }

    private val casa = File(System.getenv("XDG_DATA_HOME")).parentFile
    private val nube = File(casa, "nube")

    private fun prepara(): File {
        nube.deleteRecursively()
        Nuvola.cartellaLocale("finto:", "Camera/2024/07 2024").deleteRecursively()   // ogni prova parte da zero, in qualunque ordine
        File(casa, "rclone.conf").writeText("[finto]\ntype = alias\nremote = ${nube.path}\n")
        val c = File(nube, "Camera/2024/07 2024"); File(c, "sub").mkdirs(); File(nube, ".trash").mkdirs()
        for ((n, t) in listOf("a.jpg" to "aaaa", "b.jpg" to "bbbbb", "c.jpg" to "cc", "sub/d.jpg" to "dddddd")) File(c, n).apply { writeText(t); setLastModified(1_720_000_000_000L) }
        return c
    }

    @Test fun scendeSmistaSaleFinisce() {
        val lassu = prepara()
        val m = Nuvola.cartellaLocale("finto:", "Camera/2024/07 2024")
        assertEquals("", Nuvola.scarica("finto:", "Camera/2024/07 2024", m))
        assertTrue(Nuvola.delCloud(m)); assertEquals("aaaa", File(m, "a.jpg").readText())
        assertEquals(4, Nuvola.leggiManifest(m)!!.getJSONObject("file").length())
        // si smista: a.jpg in una MOVE, b.jpg al cestino (Safe), c.jpg in una COPY
        val l = Mano(m)
        l.sposta("a.jpg", "Best")
        l.butta("b.jpg")
        l.copia("c.jpg", "Share")
        // il cloud ha cambiato d.jpg nel frattempo: quel gesto non si fa
        l.sposta("sub/d.jpg", "Altro")
        File(lassu, "sub/d.jpg").writeText("cambiato dal telefono")
        // giro in sottofondo: spostamenti e cestino salgono, la copia no
        val r = Nuvola.sottofondo(m, attesaMs = 0)
        assertEquals("", r.errore)
        assertEquals(1, r.fatti.spostati); assertEquals(1, r.fatti.cestino)
        assertTrue(File(lassu, "Best/a.jpg").isFile); assertFalse(File(lassu, "a.jpg").exists())
        assertFalse(File(lassu, "b.jpg").exists())
        val voce = File(nube, ".trash").listFiles()!!.single()
        val meta = JSONObject(File(voce, "meta.json").readText())
        assertEquals("Camera/2024/07 2024/b.jpg", meta.getString("origRel")); assertTrue(File(voce, "b.jpg").isFile)
        assertFalse(File(lassu, "Share/c.jpg").exists(), "le copie aspettano la fine")
        assertEquals("cambiato dal telefono", File(lassu, "sub/d.jpg").readText(), "cambiato lassù: mai sovrascritto")
        assertEquals("sub/d.jpg".let { "Altro/d.jpg" }, r.guarda.single().getString("rel"))
        // Ctrl+Z del cestino: b.jpg torna qui e, al giro dopo, esce dal cestino del cloud
        l.annulla() // l'ultima azione è la conferma di d
        l.annulla(); l.annulla() // c, poi il cestino di b
        assertTrue(File(m, "b.jpg").isFile)
        val r2 = Nuvola.sottofondo(m, attesaMs = 0)
        assertEquals(1, r2.fatti.ripristinati); assertTrue(File(lassu, "b.jpg").isFile); assertFalse(voce.exists())
        // fine: la copia sale, una data nuova, e il segno «Sorted» sulla cartella
        l.copia("c.jpg", "Share")
        File(m, "b.jpg").setLastModified(1_600_000_000_000L)
        val p = Nuvola.piano(m, Nuvola.leggiManifest(m)!!)
        assertEquals(listOf("Share/c.jpg"), p.nuovi); assertEquals(listOf("b.jpg"), p.date.map { it.getString("rel") })
        val f = Nuvola.rientra(m, finito = true)
        assertEquals("", f.errore); assertEquals(1, f.fatti.nuovi); assertEquals(1, f.fatti.date)
        assertEquals("cc", File(lassu, "Share/c.jpg").readText())
        assertEquals(1_600_000_000_000L, File(lassu, "b.jpg").lastModified())
        // niente più segno «Sorted» messo dal ritorno (i segni a mano sono tolti)
        assertTrue(!File(nube, ".151-storage-marks.json").exists(), "il ritorno ha scritto un segno")
        assertTrue(Nuvola.piano(m, Nuvola.leggiManifest(m)!!).vuoto, "dopo il ritorno non resta niente da mandare")
    }

    /**
     * #x9rm «it's like it's disconnected»: cartella scesa per smistare, poi foto cancellate e spostate fuori dal Sorter
     * (Cloud di Storage, telefono, cloud): la copia sul PC le segue; ciò che il Sorter ha in mano non si tocca.
     */
    @Test fun ilCloudCambiaFuoriEIlSorterLoVede() {
        val lassu = prepara()
        val m = Nuvola.cartellaLocale("finto:", "Camera/2024/07 2024")
        assertEquals("", Nuvola.scarica("finto:", "Camera/2024/07 2024", m))
        val l = Mano(m)
        assertTrue(Nuvola.giu(m).niente, "niente cambiato lassù = niente da fare")
        // qui il Sorter butta c.jpg (in attesa di salire); lassù, fuori: via a.jpg e c.jpg, b.jpg spostato, e.jpg nuovo
        l.butta("c.jpg")
        File(lassu, "a.jpg").delete(); File(lassu, "c.jpg").delete()
        File(lassu, "altro").mkdirs(); File(lassu, "b.jpg").renameTo(File(lassu, "altro/b.jpg"))
        File(lassu, "e.jpg").apply { writeText("eeeeeee"); setLastModified(1_730_000_000_000L) }
        val g = Nuvola.giu(m)
        assertEquals("", g.errore)
        assertEquals(1, g.tolti); assertEquals(1, g.spostati); assertEquals(1, g.arrivati)
        assertFalse(File(m, "a.jpg").exists(), "cancellata altrove: via anche dal PC")
        assertTrue(File(System.getenv("XDG_DATA_HOME"), "Trash/files").listFiles()!!.any { it.name.startsWith("a") }, "nel cestino del sistema, si riprende")
        assertEquals("bbbbb", File(m, "altro/b.jpg").readText()); assertFalse(File(m, "b.jpg").exists())
        assertEquals("eeeeeee", File(m, "e.jpg").readText())
        assertEquals(1_730_000_000_000L, File(m, "e.jpg").lastModified())
        assertTrue(m.listFiles()!!.none { it.name.endsWith(".part") })
        val man = Nuvola.leggiManifest(m)!!.getJSONObject("file")
        assertEquals(setOf("altro/b.jpg", "c.jpg", "e.jpg", "sub/d.jpg"), man.keySet())
        assertTrue(Nuvola.giu(m).niente, "il giro dopo: già tutto a posto")
        // il gesto del Sorter su c.jpg sale ancora (sparito anche lassù: niente da fare, niente errore)
        val r = Nuvola.sottofondo(m, attesaMs = 0)
        assertEquals("", r.errore)
    }

    /** una data sistemata sulla copia del PC sale SUBITO (niente FINISHED); una sistemata altrove scende. */
    @Test fun leDateSalgonoSubitoEScendono() {
        val lassu = prepara()
        val m = Nuvola.cartellaLocale("finto:", "Camera/2024/07 2024")
        assertEquals("", Nuvola.scarica("finto:", "Camera/2024/07 2024", m))
        val giusta = 1_721_000_000_000L
        File(m, "a.jpg").setLastModified(giusta)     // il Fix dates del Sorter (scrive l'orologio della copia)
        val r = Nuvola.sottofondo(m, attesaMs = 0)
        assertEquals("", r.errore); assertEquals(1, r.fatti.date)
        assertEquals(giusta / 1000, File(lassu, "a.jpg").lastModified() / 1000, "lassù subito, senza FINISHED")
        assertEquals(0, Nuvola.sottofondo(m, attesaMs = 0).fatti.date, "una volta sola")
        assertEquals("aaaa", File(lassu, "a.jpg").readText(), "mai un byte del file")
        // sistemata da un'altra vista (lassù cambia solo l'orologio): scende nella copia, il file non si riscarica
        val altra = 1_722_000_000_000L
        File(lassu, "b.jpg").setLastModified(altra)
        val g = Nuvola.giu(m)
        assertEquals("", g.errore); assertEquals(1, g.date)
        assertEquals(altra / 1000, File(m, "b.jpg").lastModified() / 1000)
        assertEquals(0, Nuvola.sottofondo(m, attesaMs = 0).fatti.date, "scesa: non torna su")
        assertEquals(0, Nuvola.giu(m).date)
    }
}
