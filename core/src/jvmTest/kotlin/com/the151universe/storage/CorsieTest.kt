package com.the151universe.storage

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertTrue

/** il lettore di Android salta fra due punti del file; ogni salto non deve riaprire il cloud. */
class CorsieTest {
    private val dati = Random(151).nextBytes(40 * 1024 * 1024 + 12345)   // ultimo blocco a metà
    private fun corsie() = Corsie(dati.size.toLong(), { da -> Thread.sleep(30); ByteArrayInputStream(dati, da.toInt(), dati.size - da.toInt()) })
    private fun pezzo(c: Corsie, a: Long, b: Long): ByteArray = ByteArrayOutputStream().also { assertTrue(c.copia(a, b, it)) }.toByteArray()

    @Test fun dueRegioniAlterneAprono_dueCorsie() {
        val c = corsie()
        var a = 5L shl 20; var b = 25L shl 20          // immagine e «il resto», come il GoPro misurato
        repeat(12) {
            val pa = pezzo(c, a, a + 1_500_000 - 1); assertContentEquals(dati.copyOfRange(a.toInt(), (a + 1_500_000).toInt()), pa); a += 1_400_000   // si sovrappone, come il lettore vero
            val pb = pezzo(c, b, b + 900_000 - 1); assertContentEquals(dati.copyOfRange(b.toInt(), (b + 900_000).toInt()), pb); b += 900_000
        }
        assertTrue(c.aperture <= 2, "aperture ${c.aperture}: ogni salto riapriva il cloud")
        c.chiudi()
    }

    @Test fun fileInteroEFondoAMetaBlocco() {
        val c = corsie()
        assertContentEquals(dati, pezzo(c, 0, dati.size - 1L))
        val coda = pezzo(c, dati.size - 100L, dati.size - 1L)
        assertContentEquals(dati.copyOfRange(dati.size - 100, dati.size), coda)
        c.chiudi()
    }

    @Test fun saltoLontanoApreUnaCorsiaNuova() {
        val c = corsie()
        pezzo(c, 0, 1000)
        val lontano = 35L shl 20
        assertContentEquals(dati.copyOfRange(lontano.toInt(), lontano.toInt() + 1000), pezzo(c, lontano, lontano + 999))
        assertTrue(c.aperture == 2, "aperture ${c.aperture}")
        c.chiudi()
    }

    @Test fun cloudCheSiInterrompeNonBlocca() {
        val c = Corsie(dati.size.toLong(), { da -> ByteArrayInputStream(dati, da.toInt(), 100) })   // chiude dopo 100 byte
        val out = ByteArrayOutputStream()
        val t0 = System.currentTimeMillis()
        assertTrue(!c.copia(0, 5000, out), "doveva dire che il cloud ha smesso")
        assertTrue(System.currentTimeMillis() - t0 < 10_000)
        c.chiudi()
    }
}
