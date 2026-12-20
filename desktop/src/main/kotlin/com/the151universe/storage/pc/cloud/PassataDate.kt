package com.the151universe.storage.pc

import com.the151universe.storage.Chiavi
import com.the151universe.storage.CloudEntry
import com.the151universe.storage.CloudList
import com.the151universe.storage.CorreggiData
import com.the151universe.storage.Giudizio
import com.the151universe.storage.LeggeData
import com.the151universe.storage.RegistroDate
import com.the151universe.storage.Tipi
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * #dt06 la passata della flotta sulle date («I want all the dates to be confirmed by a session, and then to
 * fact-check and see if maybe there's an April picture in May… why can we not just do it automatically»). Senza finestra:
 *  1. legge DENTRO ogni foto e video che questo PC non ha mai letto (`--rileggi`: anche dove aveva trovato niente), da un mount in sola
 *     lettura del cloud: EXIF (DateTimeOriginal, DateTimeDigitized: mai DateTime, che è il giorno della modifica) e la
 *     data dei video; le date vanno in [CloudList] e nel cloud per tutti gli apparecchi ([CloudList.allineaDentro]);
 *  2. conta con la stessa legge e lo stesso giudizio delle viste ([Giudizio.dateDi]): cartelle blu prima e dopo;
 *  3. con `--scrivi`: le foto che dentro e nel nome non dicono niente, in una cartella che dice il mese, prendono il
 *     mese della cartella come fa «Keep <mese> for these N» (registro + giornale, segnate «#dt06»: si annullano);
 *     prima l'elenco in ~/Backups/apps/dt06/. Le foto che dicono un ALTRO mese non si toccano: sono le domande all'utente
 *     (FIX DATES della cartella).
 * Mai un byte dei file dell'utente: il mount è in sola lettura, il registro e le date dentro sono file dell'app.
 */
object PassataDate {
    fun via(a: List<String>) {
        val c = DaRclone.remote()[a.getOrNull(0)] ?: run { System.err.println("no cloud"); return }
        val base = a.getOrNull(1)?.trim('/') ?: run { System.err.println("which folder?"); return }
        val mount = File(a.getOrNull(2) ?: run { System.err.println("which read-only mount?"); return })
        val scrivi = "--scrivi" in a
        val d = c.apri(); val ctx = Lista.casa; val reg = Casa.date
        RegistroDate.attivo = reg
        reg.allinea(d)
        println("date dentro dal cloud: " + CloudList.allineaDentro(ctx, d))
        val albero = d.listAll(base, 256 shl 20)?.takeIf { it.complete }?.entries ?: run { System.err.println("tree not read"); return }
        val media = albero.filter { e -> !e.isDir && Tipi.isMedia(e.name) && e.path.trim('/').split('/').none { it.startsWith('.') } }
        println("file: ${media.size}")
        val prima = conta(base, media)
        // 1. leggere dentro
        // mai lette; con `--rileggi` anche quelle dove si era trovato niente (un lettore nuovo, un altro apparecchio)
        val rileggi = "--rileggi" in a
        // #sj8z `--ore`: anche quelle di cui si sa solo il giorno (la lista teneva solo quello): si rilegge per l'ora
        val ore = "--ore" in a
        val daLeggere = media.filter { e -> CloudList.embedded(ctx, e.path, e.size).let { it == null || (rileggi && it.isEmpty()) || (ore && it.length == 10) } }
        println("da leggere dentro: ${daLeggere.size}")
        val fatti = AtomicInteger(); val trovate = AtomicInteger(); val errori = AtomicInteger()
        val pool = Executors.newFixedThreadPool(4)
        val t0 = System.currentTimeMillis()
        for (e in daLeggere) pool.execute {
            val f = File(mount, e.path.trim('/').removePrefix(base).trim('/'))
            val ms = try {
                if (com.the151universe.storage.mimePerNome(e.name).startsWith("image/"))
                    // tutti e tre i testimoni EXIF come LeggeData.exif (prima senza DateTime: scanner e export solo-IFD0 senza data)
                    com.the151universe.storage.dateExif(f).firstNotNullOfOrNull { v -> v?.trim()?.takeIf { it.length >= 19 && !it.startsWith("0000") }?.let { LeggeData.exifMs(it) } }
                        ?.takeIf { LeggeData.buona(it) }
                else LeggeData.dentro(f)
            } catch (x: Throwable) { if (!f.isFile) { errori.incrementAndGet(); null } else null }
            // il giorno E l'ora (prima solo il giorno: nello stesso giorno tutte a mezzogiorno)
            if (f.isFile) CloudList.notaDentro(ctx, e.path, e.size, ms?.let { LeggeData.momentoTesto(it) } ?: "")
            if (ms != null) trovate.incrementAndGet()
            val n = fatti.incrementAndGet()
            if (n % 200 == 0) { println("  letti $n/${daLeggere.size} · con data $trovate · ${(System.currentTimeMillis() - t0) / 1000}s"); try { CloudList.saveDates(ctx) } catch (_: Exception) {} }
        }
        pool.shutdown(); pool.awaitTermination(6, TimeUnit.HOURS)
        CloudList.saveDates(ctx)
        println("letti ${fatti.get()} · con una data dentro ${trovate.get()} · non trovati sul mount ${errori.get()}")
        println("date dentro nel cloud: " + CloudList.allineaDentro(ctx, d))
        val dopo = conta(base, media)
        // 3. le senza data in una cartella-mese
        val conferma = dopo.senza.mapNotNull { (e, el) ->
            val dir = e.path.trim('/').substringBeforeLast('/', "")
            if (el == null || el.fonte != LeggeData.Fonte.CARTELLA || LeggeData.cartella(dir) == null) null else Triple(e, el.ms, el.ms as Long?)
        }
        println("senza data in una cartella-mese (il mese della cartella): ${conferma.size}")
        val out = File("/var/tmp/dt06").apply { mkdirs() }
        File(out, "domande.tsv").printWriter().use { w ->
            for (q in dopo.domande()) w.println(q.cartella + "\t" + q.voci.size + "\t" + q.mese + "\t" + (q.meseCartella ?: "") + "\t" + q.tutta)
        }
        File(out, "senza-resto.tsv").printWriter().use { w -> for ((e, el) in dopo.senza) if (conferma.none { it.first === e }) w.println(e.path + "\t" + (el?.fonte ?: "")) }
        if (scrivi && conferma.isNotEmpty()) {
            val bk = File(System.getProperty("user.home"), "Backups/apps/dt06").apply { mkdirs() }
            val man = File(bk, "confermate-" + System.currentTimeMillis() + ".tsv")
            man.printWriter().use { w -> for ((e, ms, _) in conferma) w.println(CorreggiData.chiaveCloud(e.path) + "\t" + ms + "\t" + e.mtime) }
            println("elenco per l'undo: $man")
            val r = CorreggiData.cloudTutte(d, reg, conferma, chi = "#dt06 passata")
            println("confermate: ${r.first} · ${r.second}")
        }
        val fine = conta(base, media)
        println("cartelle blu: prima ${prima.blu}/${prima.cartelle} · dopo la lettura ${dopo.blu}/${dopo.cartelle} · alla fine ${fine.blu}/${fine.cartelle}")
        println("file con la data sicura: prima ${prima.ok} · dopo ${fine.ok} su ${media.size}; senza data ${fine.senza.size}, altro mese ${fine.fuori.size} in ${fine.domande().size} domande")
        for (q in fine.domande().take(40)) println("  ? " + q.testo())
    }

    class Conto(val ok: Int, val blu: Int, val cartelle: Int, val senza: List<Pair<CloudEntry, LeggeData.Eletta?>>, val fuori: List<Pair<CloudEntry, LeggeData.Eletta>>,
                val dc: Giudizio.DateCartella<CloudEntry>) {
        fun domande() = dc.domande()
    }

    /** Lo stesso conto delle viste: ogni cartella (albero intero sotto) è blu se ogni sua data è sicura e del suo mese. */
    fun conta(base: String, media: List<CloudEntry>): Conto {
        val ctx = Lista.casa
        val dc = Giudizio.dateDi(base, media, { it.name }, { true }, { CloudList.eletta(ctx, it) }, { it.path.trim('/').substringBeforeLast('/', "") })
        val male = HashSet<String>().apply { dc.senza.forEach { add(it.first.path) }; dc.fuori.forEach { add(it.first.path) } }
        val tot = HashMap<String, Int>(); val buone = HashMap<String, Int>()
        for (e in media) {
            val parti = e.path.trim('/').split('/').dropLast(1)
            for (k in 1..parti.size) { val p = parti.take(k).joinToString("/"); if (p.length <= base.length) continue
                tot[p] = (tot[p] ?: 0) + 1; if (e.path !in male) buone[p] = (buone[p] ?: 0) + 1 }
        }
        return Conto(media.size - male.size, tot.count { (p, n) -> buone[p] == n }, tot.size, dc.senza, dc.fuori, dc)
    }

    /**
     * #dt06 un elenco di spostamenti e cestini deciso dall'utente («Yes, move and trash», 06/12): righe «percorso\tcartella» o
     * «percorso\t-» (cestino dell'app, 30 giorni). Le stesse strade dell'app: [CloudState.moved] porta dietro data, visto
     * e data dentro; le stelle col loro registro; il cestino è quello di Delete. Un file che non c'è più si salta.
     * Prima l'elenco (giornale) in ~/Backups/apps/dt06/, poi una riga per esito.
     */
    fun esegui(a: List<String>) {
        val c = DaRclone.remote()[a.getOrNull(0)] ?: run { System.err.println("no cloud"); return }
        val righe = File(a.getOrNull(1) ?: run { System.err.println("which list?"); return }).readLines().filter { it.contains('\t') }.map { it.substringBefore('\t') to it.substringAfter('\t') }
        val d = c.apri(); val ctx = Lista.casa
        RegistroDate.attivo = Casa.date; com.the151universe.storage.Visti.attivo = Giudice.visti
        Casa.date.allinea(d); Giudice.visti.allinea(d); Casa.stelle.allinea(d)
        val bk = File(System.getProperty("user.home"), "Backups/apps/dt06").apply { mkdirs() }
        val gio = File(bk, "esegui-" + System.currentTimeMillis() + ".tsv")
        gio.writeText(righe.joinToString("") { "${it.first}\t${it.second}\n" })
        println("giornale: $gio · righe ${righe.size}")
        val cestino = com.the151universe.storage.Trashes.forDrive(d)
        var mosse = 0; var buttate = 0; var saltate = 0
        val via = ArrayList<String>()
        for ((p, dest) in righe) {
            val e = d.info(com.the151universe.storage.WebDav.encPath(p).trimEnd('/')) ?: d.info(p)
            if (e == null || e.isDir) { println("saltata (non c'è): $p"); saltate++; continue }
            try {
                if (dest == "-") {
                    val dove = cestino.deleteOne(e); via += e.path; buttate++; println("cestino: $p -> $dove")
                } else {
                    val r = d.transferMany(listOf(e), dest.trim('/'), false, 1).single().getOrThrow()
                    val np = com.the151universe.storage.uriDecode(r).trim('/')
                    com.the151universe.storage.CloudState.moved(ctx, e.path, np)
                    val sk = Chiavi.cloud(e.path); if (Casa.stelle.ha(sk)) Casa.stelle.sposta(sk, Chiavi.cloud(np))
                    mosse++; println("spostata: $p -> $np")
                }
            } catch (x: Exception) { println("NON fatta: $p · ${x.message}"); saltate++ }
        }
        if (via.isNotEmpty()) com.the151universe.storage.CloudState.deleted(ctx, via)
        Casa.date.allinea(d); Giudice.visti.allinea(d); Casa.stelle.allinea(d); CloudList.allineaDentro(ctx, d)
        println("spostate $mosse · nel cestino $buttate · saltate $saltate")
    }
}
