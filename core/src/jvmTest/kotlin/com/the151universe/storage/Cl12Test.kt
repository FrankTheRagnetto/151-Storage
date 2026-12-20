package com.the151universe.storage

import java.util.Calendar
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * #cl12 — una regola sola per PC e telefono: misure, mesi e date ([Scritte]); il segnale «offline» tipizzato
 * ([CloudOffline]) alzato dal WebDAV e dal cloud via SFTP; il giorno e il titolo dei gruppi Similar.
 */
class Cl12Test {
    private fun t(y: Int, m: Int, d: Int, h: Int = 12, min: Int = 0) = Calendar.getInstance().apply { clear(); set(y, m - 1, d, h, min) }.timeInMillis

    // ---- misure: la regola del PC, base 1024, «KB», migliaia separate

    @Test fun misura() {
        assertEquals("", Scritte.misura(-1))
        assertEquals("512 B", Scritte.misura(512))
        assertEquals("1 KiB", Scritte.misura(1500))                  // il telefono diceva «1.5 kB» (base 1000)
        assertEquals("1.4 MiB", Scritte.misura(1_500_000))           // il telefono diceva «1.5 MB»
        assertEquals("2 MiB", Scritte.misura(2L * 1048576))
        assertEquals("352 MiB", Scritte.misura(352L * 1048576))
        assertEquals("1,000 KiB", Scritte.misura(1000L * 1024))
        assertEquals("1.2 GiB", Scritte.misura((1.2 * 1073741824).toLong()))
        assertEquals("2 GiB", Scritte.misura(2L * 1073741824))
        assertEquals("1,023.9 GiB", Scritte.misura(1024L * 1073741824 - 100L * 1048576))
        assertEquals("1.00 TiB", Scritte.misura(1024L * 1073741824))                // #4wbx come `rclone size`
        assertEquals("2.39 TiB", Scritte.misura(2625273796532L))
    }

    // ---- mesi e date: inglese scritto a mano, «Sep» e mai «Sept», qualunque sia la lingua del sistema

    @Test fun dateCorte() {
        val prima = java.util.Locale.getDefault()
        try {
            for (l in listOf(java.util.Locale.UK, java.util.Locale.ITALY, java.util.Locale.GERMANY)) {
                java.util.Locale.setDefault(l)
                assertEquals("7 Sep 2026", Scritte.giorno(t(2026, 9, 7)))
                assertEquals("7 Sep 2026, 09:05", Scritte.giornoOra(t(2026, 9, 7, 9, 5)))
                assertEquals("7 Sep", Scritte.giornoMese(t(2026, 9, 7)))
                assertEquals("September 2026", Scritte.meseAnno(9, 2026))
            }
        } finally { java.util.Locale.setDefault(prima) }
        assertEquals("7 Jun 2026", Scritte.giorno("2026-06-07"))   // il giorno dei gruppi Similar, prima grezzo sul PC
        assertEquals("boh", Scritte.giorno("boh"))
        assertEquals(12, Scritte.MESI.size)
        assertEquals(listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"), (1..12).map { Scritte.meseCorto(it) })
    }

    @Test fun unaListaSolaDiMesi() {
        // le liste che prima erano scritte a mano in sei posti ora sono la stessa
        assertTrue(com.the151universe.storage.sort.Date.MESI === Scritte.MESI)
        assertTrue(com.the151universe.storage.sort.Telefono.cartelle(java.io.File("/x"), java.time.LocalDate.of(2026, 9, 1)).values.all { it.name.endsWith(" 01 September 2026") })
        assertEquals("2022-08-01", LeggeData.giorno(LeggeData.cartella("x/August 2022")!!.first))
    }

    // ---- offline: un segnale tipizzato, mai le parole del messaggio

    @Test fun offlineSiRiconosceDalTipo() {
        assertTrue(CloudOffline.senzaRete(CloudOffline()))
        assertTrue(CloudOffline.senzaRete(java.io.IOException("x", java.net.UnknownHostException("box"))))
        assertTrue(CloudOffline.senzaRete(java.net.ConnectException("Network is unreachable")))
        assertFalse(CloudOffline.senzaRete(java.net.ConnectException("Connection refused")))   // la rete c'è: è il cloud che non risponde
        assertFalse(CloudOffline.senzaRete(java.net.SocketTimeoutException("timeout")))
        assertEquals("Can't reach the cloud", Parole.errore(CloudOffline()).titolo)
        assertEquals("Can't reach the cloud", Parole.errore(java.io.IOException("Session.connect: boh", java.net.UnknownHostException("box"))).titolo)
    }

    /** Rosso sul vecchio: il WebDAV alzava una UnknownHostException nuda (il telefono guardava il testo «No connection»). */
    @Test fun webDavSenzaReteAlzaIlSegnale() {
        val d = WebDav("https://nessuno.invalid/dav", "u", "p", "finto")
        try { d.list("/", ""); fail("doveva fallire") } catch (e: Exception) {
            assertTrue(e is CloudOffline, "WebDAV senza rete: ${e::class.simpleName}: ${e.message}")
        }
    }

    /** Rosso sul vecchio: il cloud via SFTP alzava «IOException: java.net.UnknownHostException…» e il telefono non diceva mai offline. */
    @Test fun sftpSenzaReteAlzaIlSegnale() {
        val jsch = com.jcraft.jsch.JSch()
        val kp = com.jcraft.jsch.KeyPair.genKeyPair(jsch, com.jcraft.jsch.KeyPair.ECDSA, 256)
        val pem = java.io.ByteArrayOutputStream().also { kp.writePrivateKey(it) }.toString(Charsets.UTF_8)
        val d = SftpDrive("nessuno.invalid", 23, "u", "", pem, "", "finto")
        try { d.list("/", ""); fail("doveva fallire") } catch (e: Exception) {
            assertTrue(e is CloudOffline, "SFTP senza rete: ${e::class.simpleName}: ${e.message}")
        } finally { d.shutdown() }
    }

    // ---- Similar: il giorno del gruppo e il titolo per tipo

    @Test fun giornoDelGruppo() {
        // prima: il più vecchio («2023-01-10»), anche se le foto mostrate sono quasi tutte del 31 maggio
        assertEquals("2024-05-31", CloudList.giornoDelGruppo(listOf("2024-05-31", "2023-01-10", "2024-05-31", "2024-06-02")))
        assertEquals("2024-06-02", CloudList.giornoDelGruppo(listOf("2023-01-10", "2024-06-02")))   // pari merito: il più nuovo
        assertEquals("2024-05-31", CloudList.giornoDelGruppo(listOf("2024-05-31")))
    }

    @Test fun titoloDeiSimiliPerTipo() {
        fun g(vararg p: String) = Index.SimGroup("2024-05-31", p.map { it to 1L })
        assertEquals("Similar · 2 photos", g("a.jpg", "b.heic").titolo)
        assertEquals("Similar · 2 videos", g("a.mp4", "b.mov").titolo)
        assertEquals("Similar · 3 photos and videos", g("a.jpg", "a.mov", "b.jpg").titolo)
    }
}
