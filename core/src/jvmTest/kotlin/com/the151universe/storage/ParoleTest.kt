package com.the151universe.storage

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** #sg06 — la versione rotta mostrava «java.net.ConnectException: Connection refused» nudo a schermo. */
class ParoleTest {

    @Test fun rifiutata() {
        val e = Parole.errore("ConnectException", "Connection refused")
        assertEquals("Can't reach the cloud", e.titolo)
        assertTrue(e.dettaglio.contains("Connection refused")) // il tecnico resta dietro DETAILS
        assertFalse(e.spiega.contains("Exception")) // mai gergo nella spiegazione
    }

    @Test fun chiaveRifiutata() {
        val e = Parole.errore("JSchException", "Auth fail")
        assertEquals("The cloud didn't accept the key", e.titolo)
        assertFalse(e.riprovabile)
    }

    @Test fun ignotoMaGentile() {
        val e = Parole.errore(IllegalStateException("boh"))
        assertEquals("Something went wrong with the cloud", e.titolo)
        assertTrue(e.dettaglio.contains("boh"))
    }

    @Test fun maiGergoNeiTitoli() {
        for (coppia in listOf("UnknownHostException" to "x", "SocketTimeoutException" to "timed out",
            "JSchException" to "kex error", "SftpException" to "No such file", "IOException" to "disk full")) {
            val e = Parole.errore(coppia.first, coppia.second)
            assertFalse(e.titolo.contains("Exception") || e.spiega.contains("Exception"), e.titolo)
        }
    }
}
