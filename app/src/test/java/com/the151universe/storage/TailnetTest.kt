package com.the151universe.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.net.InetAddress
import java.net.UnknownHostException

/** la chiave del cloud e il campanello vanno SOLO dentro Tailscale (100.64.0.0/10), qualunque cosa dica il DNS. */
class TailnetTest {
    private fun ip(s: String) = InetAddress.getByName(s) // letterali: nessuna domanda al DNS

    @Test fun ilGiudiceDegliIndirizzi() {
        assertTrue(Tailnet.isTailscale(ip("100.100.1.2")))
        assertTrue(Tailnet.isTailscale(ip("100.64.0.1")))
        assertTrue(Tailnet.isTailscale(ip("100.127.255.254")))
        assertFalse(Tailnet.isTailscale(ip("192.168.1.5")))
        assertFalse(Tailnet.isTailscale(ip("8.8.8.8")))
        assertFalse(Tailnet.isTailscale(ip("100.63.255.255"))) // appena fuori, sotto
        assertFalse(Tailnet.isTailscale(ip("100.128.0.1"))) // appena fuori, sopra
        assertFalse(Tailnet.isTailscale(ip("127.0.0.1")))
        assertFalse(Tailnet.isTailscale(ip("fd7a:115c:a1e0::1")))
    }

    private fun rifiutato(host: String, found: List<InetAddress>, onlyTailnet: Boolean) {
        try { Tailnet.allowed(host, found, onlyTailnet); fail("$host → $found doveva essere rifiutato") } catch (_: UnknownHostException) {}
    }

    @Test fun nomeTsNetSoloDentroTailscale() {
        val h = "pc.example-tailnet.ts.net"
        assertEquals(listOf(ip("100.100.1.2")), Tailnet.allowed(h, listOf(ip("100.100.1.2")), false))
        rifiutato(h, listOf(ip("192.168.1.5")), false)
        rifiutato(h, listOf(ip("8.8.8.8")), false)
        rifiutato("PC.EXAMPLE-TAILNET.TS.NET.", listOf(ip("8.8.8.8")), false)
        // un DNS che mescola: si tiene solo quello buono
        assertEquals(listOf(ip("100.100.1.2")), Tailnet.allowed(h, listOf(ip("8.8.8.8"), ip("100.100.1.2")), false))
    }

    @Test fun altriNomiNonToccati() {
        assertEquals(listOf(ip("10.0.2.2")), Tailnet.allowed("10.0.2.2", listOf(ip("10.0.2.2")), false))
        assertEquals(listOf(ip("8.8.8.8")), Tailnet.allowed("example.com", listOf(ip("8.8.8.8")), false))
        assertFalse(Tailnet.isTsName("evilts.net"))
        assertTrue(Tailnet.isTsName("ts.net"))
    }

    @Test fun campanelloSoloTailscaleOTelefonoStesso() {
        assertEquals(listOf(ip("100.100.1.3")), Tailnet.allowed("pc.example-tailnet.ts.net", listOf(ip("100.100.1.3")), true))
        assertEquals(listOf(ip("127.0.0.1")), Tailnet.allowed("127.0.0.1", listOf(ip("127.0.0.1")), true))
        rifiutato("example.com", listOf(ip("8.8.8.8")), true)
        rifiutato("192.168.1.5", listOf(ip("192.168.1.5")), true)
        rifiutato("127.0.0.2", listOf(ip("127.0.0.2")), true)
    }
}
