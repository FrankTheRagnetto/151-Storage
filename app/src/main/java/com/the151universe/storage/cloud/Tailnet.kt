package com.the151universe.storage

import okhttp3.Dns
import java.net.InetAddress
import java.net.UnknownHostException

/**
 * il chiaro (http) verso *.ts.net è permesso perché lì dentro viaggia già cifrato da Tailscale. Ma il nome
 * lo risolve un DNS: uno falso (Wi-Fi di un bar) potrebbe mandare *.ts.net a un suo computer e ricevere la chiave del cloud.
 * Qui si accetta un indirizzo solo se è davvero dentro Tailscale (100.64.0.0/10, l'unico spazio che Tailscale dà).
 */
object Tailnet {
    /** 100.64.0.0/10: primo byte 100, secondo fra 64 e 127. Solo IPv4. */
    fun isTailscale(a: InetAddress): Boolean {
        val b = a.address
        return b.size == 4 && (b[0].toInt() and 0xff) == 100 && (b[1].toInt() and 0xc0) == 64
    }

    private fun isLoopback127(a: InetAddress): Boolean = a.address.contentEquals(byteArrayOf(127, 0, 0, 1))

    fun isTsName(host: String): Boolean = host.lowercase(java.util.Locale.ROOT).trimEnd('.').let { it == "ts.net" || it.endsWith(".ts.net") }

    /**
     * Il giudice: degli indirizzi [found] trovati per [host] tiene quelli permessi. [onlyTailnet] = qualunque nome deve portare
     * dentro Tailscale o al telefono stesso (127.0.0.1); altrimenti la regola vale solo per i nomi *.ts.net. Nessuno permesso → errore.
     */
    fun allowed(host: String, found: List<InetAddress>, onlyTailnet: Boolean): List<InetAddress> {
        val keep = when {
            onlyTailnet -> found.filter { isTailscale(it) || isLoopback127(it) }
            isTsName(host) -> found.filter { isTailscale(it) }
            else -> found
        }
        if (keep.isEmpty()) throw UnknownHostException("$host: not inside Tailscale")
        return keep
    }

    /** Per i client che possono parlare http con *.ts.net. */
    val dns: Dns = object : Dns { override fun lookup(hostname: String) = allowed(hostname, Dns.SYSTEM.lookup(hostname), onlyTailnet = false) }
    /** Per il campanello del computer (Links.ping): l'indirizzo arriva dal cloud, quindi solo Tailscale o 127.0.0.1. */
    val dnsOnlyTailnet: Dns = object : Dns { override fun lookup(hostname: String) = allowed(hostname, Dns.SYSTEM.lookup(hostname), onlyTailnet = true) }
}
