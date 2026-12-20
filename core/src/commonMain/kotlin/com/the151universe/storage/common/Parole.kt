package com.the151universe.storage

/**
 * #sg06 — l'unica traduzione degli errori per PC e telefono (audit designer, difetto 1).
 * Mai più `e.message` nudo a schermo: titolo e spiegazione in parole semplici,
 * il testo tecnico resta in [Errore.dettaglio] dietro «DETAILS» (copiabile).
 */
object Parole {

    data class Errore(val titolo: String, val spiega: String, val dettaglio: String, val riprovabile: Boolean = true)

    /** un [CloudOffline] (anche dentro un'altra eccezione) è sempre «Can't reach the cloud»; il tecnico resta nel dettaglio. */
    fun errore(e: Throwable): Errore =
        if (CloudOffline.senzaRete(e) && e !is CloudOffline) errore("CloudOffline", CloudOffline.TESTO + " ← ${e::class.simpleName}: ${e.message}")
        else errore(e::class.simpleName ?: "", e.message ?: "")

    /** Il testo per un avviso breve (toast, riga di stato): una [CloudException] parla già umano, il resto si traduce. */
    fun vista(e: Throwable): String = if (e is CloudException) e.message ?: errore(e).titolo else errore(e).titolo

    /** Separata per le prove e per i punti che hanno solo il testo. */
    fun errore(classe: String, messaggio: String): Errore {
        val t = "$classe: $messaggio"
        val giu = t.lowercase()
        fun ha(vararg k: String) = k.any { giu.contains(it) }
        return when {
            ha("unknownhost", "no route", "network is unreachable", "no connection", "connection refused", "connect timed out", "failed to connect", "econnrefused", "ehostunreach") ->
                Errore("Can't reach the cloud", "The Box didn't answer. Check the connection, then try again — nothing was lost.", t)
            ha("timeout", "timed out", "socketexception", "connection reset", "broken pipe", "eof", "channel is not opened") ->
                Errore("The cloud took too long", "The connection dropped halfway. Try again — nothing was lost.", t)
            ha("auth fail", "auth cancel", "authentication", "permission denied", "publickey", "password", "401", "403") ->
                Errore("The cloud didn't accept the key", "This phone's key no longer opens the Box. Reconnect the cloud account to make a fresh one.", t, riprovabile = false)
            ha("hostkey", "host key", "known_hosts", "fingerprint") ->
                Errore("The cloud doesn't look like itself", "The Box answered with an identity this app doesn't know. If you haven't changed servers, don't continue — reconnect from Settings.", t, riprovabile = false)
            ha("kex", "algorithm", "cipher", "negotiation") ->
                Errore("The cloud and this app can't agree on a safe connection", "Try again; if it keeps happening, the Box software changed and the app needs an update.", t, riprovabile = false)
            ha("no space", "quota", "disk full", "enospc") ->
                Errore("The cloud is full", "There's no room left on the Box for this. Free some space, then try again.", t, riprovabile = false)
            ha("file not found", "no such file", "enoent", "404") ->
                Errore("That file isn't there any more", "It was moved or deleted on another device. Refresh to see the folder as it is now.", t)
            else ->
                Errore("Something went wrong with the cloud", "It wasn't your fault and nothing was lost. Try again.", t)
        }
    }
}
