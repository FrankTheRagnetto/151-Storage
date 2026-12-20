package com.the151universe.storage.pc

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Il cestino del computer letto dall'app: un cestino FINTO nella casa delle prove (XDG_DATA_HOME del gradle),
 * mai quello vero dell'utente. Biglietti scritti a mano come lo standard freedesktop, più uno vero di `gio trash`.
 */
class CestinoSistemaTest {
    private val xdg = File(System.getenv("XDG_DATA_HOME") ?: error("le prove girano solo con la casa finta"))

    private fun finto(): Pair<CestinoSistema, File> {
        val t = File(xdg, "trash-" + System.nanoTime()); File(t, "files").mkdirs(); File(t, "info").mkdirs()
        val dove = File(xdg, "orig-" + System.nanoTime()).apply { mkdirs() }
        return CestinoSistema(t) to dove
    }
    private fun butta(t: CestinoSistema, orig: File, testo: String, id: String = orig.name, data: String = "2026-11-30T09:15:00") {
        File(t.dir, "files/$id").writeText(testo)
        File(t.dir, "info/$id.trashinfo").writeText("[Trash Info]\nPath=" + orig.path.replace(" ", "%20") + "\nDeletionDate=$data\n")
    }

    @Test fun ilCestinoDiCasaEQuelloFinto() {
        // la guardia: le prove non vedono mai ~/.local/share/Trash
        assertEquals(File(xdg, "Trash").path, CestinoSistema.casa().path)
        assertTrue("casa-prove" in CestinoSistema.casa().path, CestinoSistema.casa().path)
    }

    @Test fun elencoNomeDaDoveQuando() {
        val (t, dove) = finto()
        butta(t, File(dove, "una foto.jpg"), "x")
        val l = t.list()
        assertEquals(1, l.size)
        assertEquals("una foto.jpg", l[0].name)
        assertEquals(File(dove, "una foto.jpg").path, l[0].origRel)
        assertEquals(CestinoSistema.data("2026-11-30T09:15:00"), l[0].deletedAt)
        // biglietto senza file: non si mostra
        File(t.dir, "info/orfano.txt.trashinfo").writeText("[Trash Info]\nPath=/x/orfano.txt\nDeletionDate=2026-11-30T09:15:00\n")
        assertEquals(1, t.list().size)
    }

    @Test fun restoreRimetteAlSuoPosto() {
        val (t, dove) = finto()
        val f = File(dove, "nota.txt"); butta(t, f, "ciao")
        assertFalse(f.exists())
        assertEquals(f.path, t.restore(t.list().single()))
        assertEquals("ciao", f.readText())
        assertTrue(t.list().isEmpty())
        assertFalse(File(t.dir, "info/nota.txt.trashinfo").exists())
    }

    @Test fun restoreSulPostoPresoNonSovrascrive() {
        val (t, dove) = finto()
        val f = File(dove, "nota.txt"); f.writeText("nuovo"); butta(t, f, "vecchio")
        val p = t.restore(t.list().single())
        assertEquals("nuovo", f.readText())
        assertTrue(Regex("nota-restored-\\d+\\.txt").matches(File(p).name), p)
        assertEquals("vecchio", File(p).readText())
    }

    @Test fun cartellaSparitaSiRifa() {
        val (t, dove) = finto()
        val orig = File(dove, "sparita/dentro.txt"); butta(t, orig, "x")
        t.restore(t.list().single())
        assertEquals("x", orig.readText())
    }

    @Test fun purgeTogliePerSempre() {
        val (t, dove) = finto()
        butta(t, File(dove, "a.txt"), "a"); butta(t, File(dove, "b.txt"), "b")
        val l = t.list(); assertEquals(2, l.size)
        l.forEach { t.purge(it) }
        assertTrue(t.list().isEmpty())
        assertTrue(File(t.dir, "files").list()!!.isEmpty())
        assertTrue(File(t.dir, "info").list()!!.isEmpty())
    }

    @Test fun ilBigliettoVeroDiGioTrash() {
        val m = File(xdg, "gio-" + System.nanoTime()).apply { mkdirs() }
        val f = File(m, "vero.txt").apply { writeText("v") }
        val d = DiscoPc(m)
        assertEquals(emptyList(), d.cestina(listOf(d.info(f.path)!!)))
        val t = CestinoSistema()
        val v = t.list().first { it.origRel == f.path }
        assertEquals("vero.txt", v.name)
        assertTrue(System.currentTimeMillis() - v.deletedAt < 120_000)
        t.restore(v)
        assertEquals("v", f.readText())
    }
}
