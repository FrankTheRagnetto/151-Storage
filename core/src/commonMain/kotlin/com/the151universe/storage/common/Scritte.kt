package com.the151universe.storage

import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/**
 * #cl12 — come si scrivono a schermo dimensioni, mesi e date: UNA regola per PC e telefono (prima il PC «1.2 MB» in
 * base 1024 e il telefono «1.3 MB» in base 1000 con «kB»; il PC «Sep», il telefono «Sept»). Sempre in inglese, mai la
 * lingua del telefono: i mesi sono scritti qui a mano (come quelli delle cartelle sul cloud, Sorter `MESI_EN`), così
 * nessun Locale di Java o di Android li cambia.
 */
object Scritte {
    /** I mesi in inglese, gennaio = 0. L'unica lista: cartelle del cloud, titoli dei mesi, date corte. */
    val MESI: List<String> = listOf("January", "February", "March", "April", "May", "June", "July", "August",
        "September", "October", "November", "December")

    /** «Jan» … «Sep» … «Dec» ([m] = 1..12). */
    fun meseCorto(m: Int): String = MESI[m - 1].take(3)

    /** «December 2024» ([m] = 1..12). */
    fun meseAnno(m: Int, anno: Int): String = "${MESI[m - 1]} $anno"

    private fun ora(t: Long) = Instant.ofEpochMilli(t).atZone(ZoneId.systemDefault())

    /** «7 Jun 2026». */
    fun giorno(t: Long): String = ora(t).let { "${it.dayOfMonth} ${meseCorto(it.monthValue)} ${it.year}" }

    /** «7 Jun». */
    fun giornoMese(t: Long): String = ora(t).let { "${it.dayOfMonth} ${meseCorto(it.monthValue)}" }

    /** «7 Jun 2026, 14:32». */
    fun giornoOra(t: Long): String = ora(t).let { "${it.dayOfMonth} ${meseCorto(it.monthValue)} ${it.year}, %02d:%02d".format(Locale.ROOT, it.hour, it.minute) }

    /** «2026-06-07» → «7 Jun 2026»; un testo che non è un giorno resta com'è. */
    fun giorno(iso: String): String = try {
        java.time.LocalDate.parse(iso.trim().take(10)).let { "${it.dayOfMonth} ${meseCorto(it.monthValue)} ${it.year}" }
    } catch (_: Exception) { iso }

    /** «21,180»: ogni contatore dell'app con le migliaia separate (prima il telefono «20305 to judge», il PC «20,305»). */
    fun numero(n: Int): String = "%,d".format(Locale.ENGLISH, n)
    fun numero(n: Long): String = "%,d".format(Locale.ENGLISH, n)

    /**
     * #sg06 (audit §12) la misura di un file: base 1024, migliaia separate, una cifra sotto i 100 MiB e nei GiB, niente
     * sopra, due nei TiB («812 B», «24 KiB», «2.2 MiB», «352 MiB», «1.2 GiB», «2 GiB», «2.39 TiB»). L'unità dice la base,
     * come `rclone size` («truthful all the time»). Negativo (misura ignota) = «».
     */
    fun misura(n: Long): String = when {
        n < 0 -> ""
        n < 1024 -> "%,d B".format(Locale.ENGLISH, n)
        n < 1024 * 1024 -> "%,.0f KiB".format(Locale.ENGLISH, n / 1024.0)
        n < 100L * 1024 * 1024 -> "%.1f MiB".format(Locale.ENGLISH, n / 1048576.0).replace(".0 MiB", " MiB")
        n < 1024L * 1024 * 1024 -> "%,.0f MiB".format(Locale.ENGLISH, n / 1048576.0)
        n < 1024L * 1024 * 1024 * 1024 -> "%,.1f GiB".format(Locale.ENGLISH, n / 1073741824.0).replace(".0 GiB", " GiB")
        else -> "%.2f TiB".format(Locale.ENGLISH, n / 1099511627776.0)
    }

    /**
     * #cl12 lotto D (telefono di prova: «LOOK-ALIKE 1 of 2 · 1 of 2») — il «k of n» della fila del visore. Se un gruppo detto a parte
     * (LOOK-ALIKE, LIVE) è già tutta la fila, il conto lo dice lui: una voce sola, null. [gruppi] = le n dei gruppi detti.
     */
    fun contoFila(k: Int, n: Int, gruppi: List<Int> = emptyList()): String? =
        if (n <= 1 || gruppi.any { it >= n }) null else "${numero(k)} of ${numero(n)}"

    /** #cl12 lotto D (ricerca cloud «· 500»): un conto che ha toccato il tetto della ricerca si scrive «500+», mai un numero che sembra esatto. */
    fun contoTetto(n: Int, tetto: Int): String = if (n > tetto) numero(tetto) + "+" else numero(n)

    /** Dove va il «…» di un testo accorciato. */
    enum class Taglio { FINE, MEZZO }

    /**
     * #cl12 lotto D — accorcia [s] alla larghezza [w] (misurata da [misura], i pixel veri del telefono o del PC) con «…»
     * in [dove], tenendo SEMPRE almeno [minimo] caratteri veri (il nome di una linguetta non sparisce mai: prima il taglio
     * del telefono, con meno posto del solo «…», restituiva «» e la linguetta diceva « · 258»). Se nemmeno il minimo ci
     * sta, si torna il minimo: la riga se lo taglia lei in coda, ma il pezzo c'è.
     */
    fun accorcia(s: String, w: Float, misura: (String) -> Float, dove: Taglio = Taglio.FINE, minimo: Int = 1): String {
        if (misura(s) <= w) return s
        val min = minimo.coerceIn(0, s.length)
        fun forma(k: Int) = when (dove) {
            Taglio.FINE -> s.take(k).trimEnd() + "…"
            Taglio.MEZZO -> s.take((k + 1) / 2).trimEnd() + "…" + s.takeLast(k / 2).trimStart()
        }
        var lo = min; var hi = s.length - 1 // k = caratteri veri tenuti; il più grande che ci sta
        if (hi < lo) return s
        if (misura(forma(lo)) > w) return forma(lo)
        while (lo < hi) { val m = (lo + hi + 1) / 2; if (misura(forma(m)) <= w) lo = m else hi = m - 1 }
        return forma(lo)
    }

    /** La linguetta di un posto cercando: «MEDIA · 258», stretta «ME… · 258»; il conto sempre intero, il nome mai assente. */
    fun linguetta(nome: String, conto: String, w: Float, misura: (String) -> Float): String {
        val coda = " · $conto"
        return accorcia(nome, w - misura(coda), misura, Taglio.FINE, minimo = 1) + coda
    }

    /**
     * #cl12 lotto D (telefono di prova: « · Screenshot_2026…», Similar «…(1)(1).jpg» e «….jpg» uguali) — una riga di dettagli con
     * cartella e nome: [prima] + percorso + « · » + nome + [dopo]. [prima] e [dopo] (date, misure) restano intere; il
     * percorso tiene SEMPRE almeno [minPercorso] caratteri (si accorcia nel mezzo), il nome lungo si accorcia anche lui e
     * nel MEZZO (la coda, «(1)(1).jpg», è ciò che distingue due copie). Senza nome: solo il percorso, nel mezzo.
     */
    fun rigaPercorso(prima: String, percorso: String, nome: String, dopo: String, w: Float, misura: (String) -> Float, minPercorso: Int = 12): String {
        val sep = if (nome.isEmpty() || percorso.isEmpty()) "" else " · "
        val intera = prima + percorso + sep + nome + dopo
        if (misura(intera) <= w) return intera
        val resto = w - misura(prima + sep + dopo)
        if (nome.isEmpty()) return prima + accorcia(percorso, resto, misura, Taglio.MEZZO, minPercorso) + dopo
        if (percorso.isEmpty()) return prima + accorcia(nome, resto, misura, Taglio.MEZZO, minPercorso) + dopo
        // il percorso al suo minimo; se il nome intero ci sta accanto, al percorso va tutto il resto
        val pMin = accorcia(percorso, 0f, misura, Taglio.MEZZO, minPercorso)
        val pW = misura(pMin).coerceAtMost(misura(percorso))
        if (misura(nome) + pW <= resto) return prima + accorcia(percorso, resto - misura(nome), misura, Taglio.MEZZO, minPercorso) + sep + nome + dopo
        return prima + (if (misura(percorso) <= pW) percorso else pMin) + sep + accorcia(nome, resto - pW, misura, Taglio.MEZZO, minPercorso) + dopo
    }

    /**
     * #cl12 lotto D — una riga di stato che va a capo solo fra un pezzo e l'altro: ogni spazio diventa uno spazio che non
     * si spezza (U+00A0), tranne quello subito dopo «·». Stessa lunghezza del testo (gli span del telefono restano al posto).
     *
     * #cl12 lotto E (telefono di prova: «…20 at random wi / th their look-alikes»): un pezzo che DA SOLO è più largo della riga [w]
     * (misurato con [misura]) resta spezzabile ai suoi spazi normali: se no il telefono lo spezzava dove capitava, anche
     * dentro una parola. Senza larghezza ogni pezzo conta come uno che ci sta.
     */
    fun capoFraPezzi(s: String, w: Float = Float.POSITIVE_INFINITY, misura: (String) -> Float = { 0f }): String = buildString(s.length) {
        var inizio = 0
        fun pezzo(fine: Int) {
            val p = s.substring(inizio, fine)
            val sta = misura(p) <= w
            for (c in p) append(if (c == ' ' && sta) '\u00A0' else c)
        }
        for (i in s.indices) if (s[i] == ' ' && i > 0 && s[i - 1] == '·') { pezzo(i); append(' '); inizio = i + 1 }
        pezzo(s.length)
    }

    /**
     * #cl12 lotto E (telefono di prova: «ME… · 2…», «CLOUD · 5…»): la misura di un testo COME VERRÀ DISEGNATO. Le linguette scrivono
     * «Media · 258» ma la vista disegna «MEDIA · 258» (textAllCaps), più largo: misurato com'era scritto, il taglio
     * calcolato non ci stava e la vista ritagliava. [disegna] è la trasformazione della vista (maiuscolo, …).
     */
    fun misuraDisegnata(misura: (String) -> Float, disegna: (String) -> String): (String) -> Float = { misura(disegna(it)) }
}
