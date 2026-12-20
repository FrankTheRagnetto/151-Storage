package com.the151universe.storage

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * #sj8z — OGNI vista che ordina per Newest/Oldest, su PC e telefono, ordina con la legge della data E con
 * l'ora ([Livelli.momento]/[CloudList.dataOrdine]): la stessa data che mostra. Prima tre viste erano rimaste fuori senza
 * che nessun test lo dicesse. Una vista nuova che ordina per data fa ROSSO qui finché non si mette nell'elenco, con la
 * prova di dove prende la data. Il comportamento: [Sj8zTest], LibreriaTest (telefono), CloudPaneTest (PC).
 */
class Sj8zSitiTest {
    private fun radice(): File {
        var d: File? = File(System.getProperty("user.dir")).absoluteFile
        while (d != null && !File(d, "settings.gradle.kts").isFile) d = d.parentFile
        return d ?: error("radice del progetto non trovata")
    }

    /** Un posto che ordina per data: [riga] = il pezzo che ordina, [fonte] = dove, nello stesso file, nasce la sua data. */
    private class Sito(val file: String, val riga: String, val fonte: String, val vista: String)

    private val SITI = listOf(
        // Newest/Oldest stanno in core ([Livelli.confronto]); qui chi lo chiama e da dove nasce la SUA data
        Sito("app/src/main/java/com/the151universe/storage/cloud/CloudPane.kt", "Livelli.confronto<CloudEntry>(sort, byName, { data(it) }", "CloudList.dataOrdine(act, it)", "telefono, cartella del cloud"),
        Sito("app/src/main/java/com/the151universe/storage/cloud/CloudVirtuali.kt", "Index.libreria(vecchie =", "Index.libreria(", "telefono, Whole library"),
        Sito("app/src/main/java/com/the151universe/storage/phone/FoldersPane.kt", "Livelli.confronto<Row>(sort, byName, { it.data }", "data = Livelli.momento(d, t)", "telefono, cartelle del telefono"),
        Sito("app/src/main/java/com/the151universe/storage/shell/MainDocs.kt", "Livelli.confronto<LibFile>(s, compareBy { it.nameKey }, { data!!.getValue(it) }", "Gallery.dataLegge", "telefono, Docs"),
        Sito("app/src/main/java/com/the151universe/storage/media/PhotosPane.kt", "sort == 1 -> list.sortedBy { it.time }", "it.time", "telefono, Media (MediaItem.time = la legge, UnaLeggeTest)"),
        Sito("desktop/src/main/kotlin/com/the151universe/storage/pc/shell/Ordine.kt", "Livelli.confronto<CloudEntry>(o.ordinal, Livelli.perNome { it.name }, data,", "Livelli.momento(DateVive.mostrata(e), e.mtime)", "PC, cloud e This PC"),
        // Whole library anche sul PC, la stessa fila del telefono (Index.libreria: la legge con l'ora, Index.momento)
        Sito("desktop/src/main/kotlin/com/the151universe/storage/pc/cloud/Speciali.kt", "ALL -> Index.libreria(vecchie)", "Index.libreria(", "PC, Whole library"),
        Sito("desktop/src/main/kotlin/com/the151universe/storage/pc/media/Raccolta.kt", "if (ordine == Ordine.Oldest) scelti.sortedBy { it.second }", "Livelli.momento(ShotDate.of(", "PC, Media"),
    )

    private val ORDINA = Regex("""(Order\.(NEWEST|OLDEST)|Ordine\.(Newest|Oldest))\s*->|sort == 1 -> list\.sorted|ordine == Ordine\.Oldest\)|Index\.libreria\(|Livelli\.confronto\b""")

    @Test fun ogniVistaCheOrdinaPerDataPassaDallaLegge() {
        val r = radice()
        val trovati = listOf("app/src/main", "desktop/src/main").flatMap { File(r, it).walkTopDown().filter { f -> f.isFile && f.name.endsWith(".kt") }.toList() }
            .flatMap { f -> val n = f.relativeTo(r).invariantSeparatorsPath; f.readLines().filter { l -> !l.trimStart().startsWith("//") && ORDINA.containsMatchIn(l) }.map { n to it.trim() } }
        val nuovi = trovati.filter { (n, l) -> SITI.none { it.file == n && l.contains(it.riga) } }
        if (nuovi.isNotEmpty()) fail("viste che ordinano per data fuori dall'elenco della legge (mettile sulla legge con l'ora, poi qui):\n" + nuovi.joinToString("\n") { "${it.first}: ${it.second}" })
        val morti = SITI.filter { s -> trovati.none { (n, l) -> s.file == n && l.contains(s.riga) } }
        assertTrue(morti.isEmpty(), "siti spariti (aggiorna l'elenco): " + morti.joinToString { it.vista + " «" + it.riga + "»" })
        val senzaFonte = SITI.filter { s -> !File(r, s.file).readText().contains(s.fonte) }
        assertTrue(senzaFonte.isEmpty(), "la data non nasce più dalla legge: " + senzaFonte.joinToString { it.vista + " «" + it.fonte + "»" })
    }

    /** La legge stessa con l'ora: [CloudList.dataOrdine] passa da [Livelli.momento] e la data dentro può avere l'ora. */
    @Test fun laChiaveDelCloudHaLOra() {
        val s = File(radice(), "core/src/commonMain/kotlin/com/the151universe/storage/list/CloudList.kt").readText()
        assertTrue(s.contains("Livelli.momento(it, e.mtime)") && s.contains("LeggeData.dentroDaTesto(it)"))
    }

    /** Telefono: una cartella di foto parte da una data, mai A–Z, nel Cloud e nelle cartelle del telefono. */
    @Test fun cartelleDiFotoDiBasePerData() {
        val r = radice()
        // la regola sta in core ([Livelli.base]); il telefono (Cloud, cartelle) e il PC la chiamano
        assertTrue(Livelli.base(Livelli.Livello.FOTO) == Livelli.OLDEST && Livelli.base(Livelli.Livello.CARTELLE) == Livelli.NAME)
        for (f in listOf("app/src/main/java/com/the151universe/storage/cloud/CloudPane.kt", "app/src/main/java/com/the151universe/storage/phone/FoldersPane.kt",
                "desktop/src/main/kotlin/com/the151universe/storage/pc/shell/Ordine.kt"))   // #cc13 tappa 3: gli ordini del PC stanno in Ordine.kt
            assertTrue(File(r, f).readText().contains("Livelli.base("), "$f: la cartella di foto non parte dalla regola di core")
    }

    /** il comparatore unico ordina Newest/Oldest con la data che gli dà chi chiama, mai con altro. */
    @Test fun ilComparatoreUnicoUsaLaData() {
        val s = File(radice(), "core/src/commonMain/kotlin/com/the151universe/storage/list/Livelli.kt").readText()
        assertTrue(s.contains("NEWEST -> compareByDescending(data).then(perNome)") && s.contains("OLDEST -> compareBy(data).then(perNome)"))
        val v = listOf("b" to 1L, "a" to 3L, "c" to 2L)
        fun ord(o: Int) = v.sortedWith(Livelli.confronto(o, compareBy { it.first }, { it.second }, { it.second * 10 }, { it.first })).map { it.first }
        assertTrue(ord(Livelli.NEWEST) == listOf("a", "c", "b") && ord(Livelli.OLDEST) == listOf("b", "c", "a") && ord(Livelli.NAME) == listOf("a", "b", "c"))
    }

    /**
     * #cc13 (b5) anti-sdoppio: un comparatore per ordine (Largest, Type, A–Z…) scritto a mano fuori da core fa ROSSO.
     * Resta fuori solo Raccolta del PC (Media/Docs: ordini stabili coi titoli dei mesi, senza pari merito; non è una copia
     * di [Livelli.confronto], si porta in core a parte).
     */
    @Test fun nessunComparatoreACasa() {
        val r = radice()
        val ramo = Regex("""(Order\.(SIZE|TYPE|NAME)|Ordine\.(Largest|Type|AZ))\s*->""")
        val fuori = listOf("app/src/main", "desktop/src/main").flatMap { File(r, it).walkTopDown().filter { f -> f.isFile && f.name.endsWith(".kt") }.toList() }
            .filter { it.name != "Raccolta.kt" }
            .flatMap { f -> f.readLines().filter { l -> !l.trimStart().startsWith("//") && ramo.containsMatchIn(l) }.map { f.name + ": " + it.trim() } }
        assertTrue(fuori.isEmpty(), "comparatori fuori da Livelli.confronto:\n" + fuori.joinToString("\n"))
    }
}
