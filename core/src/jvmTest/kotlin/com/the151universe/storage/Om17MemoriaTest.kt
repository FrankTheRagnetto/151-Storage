package com.the151universe.storage

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * misurato sul telefono di prova, 41 foto spostate insieme = 41
 * [CloudList.spostaDentro], ognuna riscriveva TUTTO `dates.tsv` costruendolo in una String: 3,8 GB allocati, heap a
 * 221 MB su 256. Qui le due regole che lo curano:
 *  - una raffica di spostamenti salva UNA volta, poco dopo l'ultimo (non una volta per file);
 *  - il salvataggio va a flusso: la memoria che usa non cresce col file.
 */
class Om17MemoriaTest {
    private fun casa(): File = Files.createTempDirectory("om17").toFile()
    private val mx = java.lang.management.ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean
    private fun allocati(blocco: () -> Unit): Long {
        val id = Thread.currentThread().id
        val prima = mx.getThreadAllocatedBytes(id); blocco(); return mx.getThreadAllocatedBytes(id) - prima
    }

    @Test fun unaRafficaDiSpostamentiSalvaUnaVolta() {
        val ctx = CasaDati(casa()); CloudList.forget(ctx)
        for (i in 0 until 50) CloudList.notaDentro(ctx, "F/05 2023/f$i.jpg", 100L + i, "2023-05-04")
        CloudList.saveDates(ctx)
        val tsv = File(CloudList.dir(ctx), "dates.tsv")
        val scritto = tsv.lastModified(); val prima = tsv.readText()
        Thread.sleep(20)
        for (i in 0 until 50) CloudList.spostaDentro(ctx, "F/05 2023/f$i.jpg", "F/06 2023/f$i.jpg")
        // subito dopo la raffica il disco non è stato riscritto 50 volte: è ancora quello di prima
        assertEquals(prima, tsv.readText(), "una riscrittura per ogni file spostato (#om17)")
        assertEquals(scritto, tsv.lastModified())
        // e in memoria la data ha già seguito i file
        assertEquals("2023-05-04", CloudList.embedded(ctx, "F/06 2023/f7.jpg", 107))
        // poco dopo l'ultimo gesto, un salvataggio solo con tutto dentro
        val fine = System.currentTimeMillis() + 6_000
        while (!tsv.readText().contains("F/06 2023/f49.jpg") && System.currentTimeMillis() < fine) Thread.sleep(100)
        val dopo = tsv.readText()
        assertTrue(dopo.contains("F/06 2023/f0.jpg\t100\t2023-05-04") && !dopo.contains("F/05 2023/"), dopo.take(300))
        CloudList.forget(ctx)
    }

    @Test fun ilSalvataggioDelleDateVaAFlusso() {
        val ctx = CasaDati(casa()); CloudList.forget(ctx)
        // ~140 000 righe come il cloud (dates.tsv ~11 MB)
        for (i in 0 until 140_000) CloudList.notaDentro(ctx, "Camera/20${10 + i % 15}/${1 + i % 12} cartella/IMG_${100000 + i}.JPG", 1_000_000L + i, "2019-0${1 + i % 9}-1${i % 10}T12:34:56")
        allocati { CloudList.saveDates(ctx) } // il primo giro scalda
        CloudList.notaDentro(ctx, "Camera/2019/x.jpg", 1, "2019-01-01")
        val tsv = File(CloudList.dir(ctx), "dates.tsv")
        val b = allocati { CloudList.saveDates(ctx) }
        val mb = tsv.length() / 1_048_576.0
        println("om17 · dates.tsv %.1f MB · allocati dal salvataggio %.1f MB".format(mb, b / 1_048_576.0))
        assertTrue(mb > 8, "il file di prova deve essere grande come quello vero")
        // a flusso: pochi MB qualunque sia il file; prima la String intera (e le sue copie) superava la dimensione del file
        assertTrue(b < tsv.length() / 2, "salvare le date alloca %.1f MB per un file di %.1f MB (#om17)".format(b / 1_048_576.0, mb))
        assertTrue(tsv.readText().contains("Camera/2019/x.jpg\t1\t2019-01-01\n"))
        CloudList.forget(ctx)
    }
}
