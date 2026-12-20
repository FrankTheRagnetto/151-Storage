package com.the151universe.storage

import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * lo spazio vero,
 * chiesto al cloud ([CloudDrive.uso], [CloudDrive.pesi]: sul cloud `df` e `du`, comandi della sua shell), mai sommato
 * da un elenco vecchio. L'ultima misura resta ([Memo]) per mostrarla subito, ma detta «≈» finché quella nuova non arriva.
 */
object Spazio {
    /** Una misura più vecchia di così (o fatta prima di un gesto dell'app sul cloud, [CambiCloud]) si rifà. */
    const val FRESCA_MS = 60_000L

    /** Lo spazio del cloud intero, in byte. */
    class Uso(val totale: Long, val usato: Long)

    /** Una sottocartella: i byte di tutto il suo albero, le sottocartelle dirette che l'app mostra, e quante voci ha
     *  l'albero intero (file e cartelle, lei esclusa: senza sottocartelle sono i suoi file); [ms] quanto il cloud ci ha messo
     *  a misurarla (la volta dopo le più lente partono prime; 0 = non si sa). */
    class Peso(val byte: Long, val cartelle: Int, val voci: Long, val ms: Long = 0)

    /** «7 folders · 177.6 GiB», «128 files · 3.4 GiB», «Empty»; [fresca] false = «≈» davanti allo spazio (non ancora riletto). */
    fun riga(p: Peso, fresca: Boolean): String {
        val conto = when {
            p.cartelle > 0 -> "${Scritte.numero(p.cartelle)} " + if (p.cartelle == 1) "folder" else "folders"
            p.voci > 0 -> "${Scritte.numero(p.voci.toInt())} " + if (p.voci == 1L) "file" else "files"
            else -> return "Empty"
        }
        return conto + " · " + (if (fresca) "" else "≈") + Scritte.misura(p.byte)
    }

    /** Solo lo spazio, per chi ha già un'altra riga (le cartelle che si giudicano): «177.6 GiB», «≈177.6 GiB». */
    fun peso(p: Peso, fresca: Boolean): String = (if (fresca) "" else "≈") + Scritte.misura(p.byte)

    /** «3.72 of 4.80 TiB used»: base 1024 come [Scritte.misura], con l'unità che dice la base, come `rclone about`. */
    fun rigaUso(u: Uso, fresca: Boolean): String {
        val tb = 1024.0 * 1024 * 1024 * 1024
        return (if (fresca) "" else "≈") + "%.2f of %.2f TiB used".format(Locale.ENGLISH, u.usato / tb, u.totale / tb)
    }

    /** L'uscita di `df -k`: la riga dopo l'intestazione, «nome blocchi-da-1K usati liberi uso% montato». */
    fun leggiDf(testo: String): Uso? {
        val r = testo.lines().drop(1).firstOrNull { it.isNotBlank() } ?: return null
        val c = r.trim().split(Regex("\\s+"))
        if (c.size < 3) return null
        val tot = c[1].toLongOrNull() ?: return null
        val usati = c[2].toLongOrNull() ?: return null
        return if (tot > 0) Uso(tot * 1024, usati * 1024) else null
    }

    /**
     * #4wbx `du -b --max-depth=1 <dir>` di UNA sottocartella (righe «byte\tpercorso», percorsi come scritti nel comando)
     * → il suo [Peso]: i byte dalla riga di [dir], le sottocartelle dirette non nascoste ([Nascosti.nascosto]) dalle altre;
     * le voci restano 0 (le chiede chi ne ha bisogno). Nessuna riga di [dir] (illeggibile) = null.
     */
    fun leggiDuUna(dir: String, testo: String): Peso? {
        val d = dir.trimEnd('/'); val pre = "$d/"
        var byte: Long? = null; var sotto = 0
        for (l in testo.lines()) {
            val t = l.indexOf('\t'); if (t <= 0) continue
            val n = l.substring(0, t).trim().toLongOrNull() ?: continue
            val p = l.substring(t + 1)
            if (p == d) byte = n
            else if (p.startsWith(pre)) { val r = p.substring(pre.length); if ('/' !in r && !Nascosti.nascosto(r)) sotto++ }
        }
        return byte?.let { Peso(it, sotto, 0) }
    }

    /**
     * Le misure di un cloud: in memoria e su disco (una riga per sottocartella), così all'apertura si vede subito l'ultima,
     * con «≈». Fresca = fatta da meno di [FRESCA_MS] e dopo l'ultimo gesto dell'app sul cloud. [misura] la rifà (bloccante,
     * fuori dal filo dello schermo); due richieste della stessa cartella insieme = una sola lettura.
     */
    class Memo {
        private class Misura(val pesi: Map<String, Peso>, val at: Long, val giro: Long)
        private val misure = ConcurrentHashMap<String, Misura>()
        @Volatile private var uso: Pair<Uso, Long>? = null
        @Volatile private var usoGiro = -1L
        private val inCorso: MutableSet<String> = ConcurrentHashMap.newKeySet()
        /** Una misura non riuscita (senza rete, cloud che non sa dire) non si ritenta a ogni riga disegnata. */
        private val fallite = ConcurrentHashMap<String, Long>()
        @Volatile private var file: File? = null
        @Volatile private var chi = ""
        /** Sale a ogni misura nuova: chi disegna lo guarda per ridisegnare. */
        @Volatile var versione = 0L; private set

        /** Il file di questo cloud in [dir] (una volta per cloud: cambiato cloud, le misure dell'altro si dimenticano). */
        fun usa(dir: File, label: String) {
            if (chi == label) return
            synchronized(this) {
                if (chi == label) return
                misure.clear(); uso = null; chi = label
                val f = File(dir, "spazio-" + label.replace(Regex("[^A-Za-z0-9._-]"), "_") + ".tsv"); file = f
                try {
                    if (f.isFile) f.forEachLine { l ->
                        val c = l.split('\t')
                        if (c.size == 3 && c[0] == "uso") { val t = c[1].toLongOrNull(); val u = c[2].toLongOrNull(); if (t != null && u != null) uso = Uso(t, u) to 0L }
                        else if (c.size == 5 || c.size == 6) {
                            val p = Peso(c[2].toLongOrNull() ?: return@forEachLine, c[3].toIntOrNull() ?: 0, c[4].toLongOrNull() ?: 0, c.getOrNull(5)?.toLongOrNull() ?: 0)
                            val m = misure[c[0]]
                            misure[c[0]] = Misura((m?.pesi ?: emptyMap()) + (c[1] to p), 0L, -1L)
                        }
                    }
                } catch (x: Exception) { Diario.w("151Storage", "spazio non letto: ${x.message}") }
            }
        }

        private fun fresca(at: Long, giro: Long) = giro == CambiCloud.giro && System.currentTimeMillis() - at < FRESCA_MS

        /** Il peso della sottocartella [nome] di [dir] e se è fresco; null = mai misurato. */
        fun peso(dir: String, nome: String): Pair<Peso, Boolean>? {
            val m = misure[dir.trim('/')] ?: return null
            return (m.pesi[nome] ?: return null) to fresca(m.at, m.giro)
        }
        /** Lo spazio del cloud intero e se è fresco; null = mai misurato (o il cloud non lo sa dire). */
        fun uso(): Pair<Uso, Boolean>? = uso?.let { (u, at) -> u to fresca(at, usoGiro) }

        /** Va riletta? (mai misurata, vecchia, o un gesto dell'app sul cloud dopo). */
        fun serve(dir: String): Boolean {
            fallite[dir.trim('/')]?.let { if (System.currentTimeMillis() - it < FRESCA_MS) return false }
            val m = misure[dir.trim('/')] ?: return true
            return !fresca(m.at, m.giro)
        }

        /** Rilegge [dir] (e, alla radice, lo spazio intero) dal cloud. Bloccante. true = c'è una misura nuova. */
        fun misura(drive: CloudDrive, dir: String): Boolean {
            val d = dir.trim('/')
            if (!serve(d) && (d.isNotEmpty() || uso()?.second == true)) return false
            if (!inCorso.add(d)) return false
            try {
                val giro = CambiCloud.giro
                var nuova = false
                // #4wbx lo spazio intero insieme alle cartelle, non prima di loro
                val tutto = if (d.isEmpty()) java.util.concurrent.CompletableFuture.supplyAsync { drive.uso() } else null
                val prima = misure[d]?.pesi ?: emptyMap()
                drive.pesi(d, prima)?.let { misure[d] = Misura(it, System.currentTimeMillis(), giro); nuova = true }
                tutto?.let { f ->
                    val u = try { f.get() } catch (x: java.util.concurrent.ExecutionException) { throw (x.cause ?: x) }
                    u?.let { uso = it to System.currentTimeMillis(); usoGiro = giro; nuova = true }
                }
                if (nuova) { versione++; salva(); fallite.remove(d) } else fallite[d] = System.currentTimeMillis()
                return nuova
            } catch (x: Exception) {
                fallite[d] = System.currentTimeMillis()
                Diario.w("151Storage", "spazio di «$d» non misurato: ${x.message}"); return false
            } finally { inCorso.remove(d) }
        }

        private fun salva() {
            val f = file ?: return
            try {
                val sb = StringBuilder()
                uso?.let { (u, _) -> sb.append("uso\t").append(u.totale).append('\t').append(u.usato).append('\n') }
                for ((d, m) in misure) for ((n, p) in m.pesi) if ('\t' !in n && '\n' !in n && '\t' !in d && '\n' !in d)
                    sb.append(d).append('\t').append(n).append('\t').append(p.byte).append('\t').append(p.cartelle).append('\t').append(p.voci).append('\t').append(p.ms).append('\n')
                f.parentFile?.mkdirs()
                scriviAtomico(f, sb.toString())
            } catch (x: Exception) { Diario.w("151Storage", "spazio non salvato: ${x.message}") }
        }
    }
}
