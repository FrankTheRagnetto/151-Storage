package com.the151universe.storage

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * un cloudOp finito dopo destroy richiamava load → loadVirtual →
 * `quick.execute` su un esecutore già chiuso → RejectedExecutionException, app caduta.
 * Tutti i posti ora mandano i lavori con [lavora]: su un esecutore chiuso il lavoro muore in silenzio.
 */
class LavoraTest {

    @Test
    fun vivoEsegue() {
        val ex = Executors.newSingleThreadExecutor()
        val fatto = CountDownLatch(1)
        ex.lavora { fatto.countDown() }
        assertTrue("un esecutore vivo deve eseguire il lavoro", fatto.await(2, TimeUnit.SECONDS))
        ex.shutdownNow()
    }

    @Test
    fun chiusoNonCadeENonEsegue() {
        val ex = Executors.newSingleThreadExecutor()
        ex.shutdownNow() // destroy del posto
        var girato = false
        // la versione rotta (execute nudo) qui cadeva con RejectedExecutionException
        ex.lavora { girato = true }
        assertFalse("dopo la chiusura il lavoro non parte", girato)
    }

    @Test
    fun chiusoMentreLavora() {
        // il caso vero del crash: il lavoro è GIÀ in corsa quando arriva destroy, e alla fine ne rimanda un altro
        val ex = Executors.newSingleThreadExecutor()
        val partito = CountDownLatch(1)
        val chiuso = CountDownLatch(1)
        val finito = CountDownLatch(1)
        ex.execute {
            partito.countDown()
            try { chiuso.await(5, TimeUnit.SECONDS) } catch (_: InterruptedException) {} // shutdownNow interrompe: come la rete vera
            ex.lavora { } // il «load» dopo destroy: non deve cadere
            finito.countDown()
        }
        assertTrue(partito.await(2, TimeUnit.SECONDS))
        ex.shutdownNow()
        chiuso.countDown()
        assertTrue("il filo sopravvive al rifiuto", finito.await(2, TimeUnit.SECONDS))
    }
}
