package com.the151universe.storage.pc

import com.the151universe.storage.Chiavi
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * * una foto rinominata o spostata FUORI dall'app (un altro programma, una sessione) si porta dietro stella, tenuto e
 * data sistemata alla lista completa seguente del PC ([Lista.prepara]). ROSSO sul codice del 13/12 (fffe4f4): i
 * giudizi restavano sul percorso vecchio. Cloud finto ([NubeFinta]), file anonimi fatti qui.
 */
class U838SeguiTest {
    private fun foto(dir: File, rel: String, n: Int) = File(dir, rel).apply { parentFile.mkdirs(); writeBytes(ByteArray(n) { (it * 13 % 251).toByte() }) }

    @Test fun stellaTenutoEDataSeguonoLaFotoRinominataFuoriDallApp() {
        val casa = Lista.casa
        assertTrue(Casa.dati.path.contains("casa-prove"), "le prove non toccano la casa vera: ${Casa.dati}")
        val dir = java.nio.file.Files.createTempDirectory("nube-u838").toFile()
        val s = Casa.stelle; val v = Giudice.visti; val r = Casa.date
        try {
            val nube = NubeFinta(dir)
            foto(dir, "U838/01 2021/a.jpg", 1000)               // rinominata
            foto(dir, "U838/01 2021/b.jpg", 1100)               // spostata in un'altra cartella
            foto(dir, "U838/Vecchia/c.jpg", 1200)               // la cartella intera rinominata
            foto(dir, "U838/01 2021/d.jpg", 1300)               // finisce nel cestino: non si segue
            foto(dir, "U838/01 2021/e.jpg", 1400)               // due posti possibili: non si indovina
            assertTrue(Lista.prepara(nube, forza = true), "prima lista")
            val k = { p: String -> Chiavi.CLOUD + p }
            s.metti(listOf(k("U838/01 2021/a.jpg"), k("U838/01 2021/b.jpg"), k("U838/Vecchia/c.jpg"), k("U838/01 2021/e.jpg")), true, conta = false)
            v.metti(listOf(k("U838/01 2021/a.jpg"), k("U838/01 2021/d.jpg")), true)
            val giorno = 1_610_000_000_000L
            r.metti(k("U838/01 2021/a.jpg"), giorno, null)

            // fuori dall'app: rinomine e spostamenti sul cloud, nessun gesto di Storage
            File(dir, "U838/01 2021/a.jpg").renameTo(File(dir, "U838/01 2021/20210107_a.jpg"))
            File(dir, "U838/02 2021").mkdirs(); File(dir, "U838/01 2021/b.jpg").renameTo(File(dir, "U838/02 2021/b.jpg"))
            File(dir, "U838/Vecchia").renameTo(File(dir, "U838/03 2021 - Neve"))
            File(dir, ".trash/x1").mkdirs(); File(dir, "U838/01 2021/d.jpg").renameTo(File(dir, ".trash/x1/d.jpg"))
            File(dir, "U838/Uno").mkdirs(); File(dir, "U838/Due").mkdirs()
            File(dir, "U838/01 2021/e.jpg").copyTo(File(dir, "U838/Uno/e.jpg")); File(dir, "U838/01 2021/e.jpg").renameTo(File(dir, "U838/Due/e.jpg"))

            assertTrue(Lista.prepara(nube, forza = true), "lista dopo le rinomine")

            assertTrue(s.ha(k("U838/01 2021/20210107_a.jpg")), "rinominata (data davanti): la stella segue")
            assertTrue(k("U838/01 2021/20210107_a.jpg") in v.tutte(), "rinominata: il tenuto segue")
            assertEquals(giorno, r.data(k("U838/01 2021/20210107_a.jpg")), "rinominata: la data sistemata segue")
            assertTrue(s.ha(k("U838/02 2021/b.jpg")), "spostata: la stella segue")
            assertFalse(s.ha(k("U838/01 2021/b.jpg")), "spostata: al posto vecchio si spegne (anche sugli altri apparecchi)")
            assertTrue(s.ha(k("U838/03 2021 - Neve/c.jpg")), "cartella rinominata: la stella del file dentro segue")
            assertTrue(k("U838/01 2021/d.jpg") in v.tutte(), "nel cestino: il tenuto resta, ripristinata torna com'era")
            assertTrue(s.ha(k("U838/01 2021/e.jpg")), "due candidati: non si indovina, resta")
            assertFalse(s.ha(k("U838/Uno/e.jpg")) || s.ha(k("U838/Due/e.jpg")), "due candidati: nessuno prende la stella")
        } finally {
            dir.deleteRecursively()
        }
    }
}
