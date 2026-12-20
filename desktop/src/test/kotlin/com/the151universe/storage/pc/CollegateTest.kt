package com.the151universe.storage.pc

import com.the151universe.storage.LinkPlan
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Cartelle collegate sul PC («A»), le leggi del telefono sul vero: una cartella anonima della casa delle prove
 * ⇄ un cloud finto ([NubeFinta]) con il cestino dell'app (`.trash`, la forma di un altro programma). Il cestino del computer è
 * quello vero (`gio trash`) ma della casa delle prove (XDG_DATA_HOME/Trash): mai quello dell'utente.
 */
class CollegateTest {
    private val casa = File(System.getenv("XDG_DATA_HOME"))
    private val T = 1_750_000_000_000L
    private val oggi = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date())
    private lateinit var pc: File
    private lateinit var nube: File
    private lateinit var lassu: File
    private lateinit var d: NubeFinta
    private val cestinoVero = Collegate.cestinoPc

    @BeforeTest fun prepara() {
        assertTrue(casa.path.contains("casa-prove"), "le prove non toccano la casa vera: $casa")
        for (c in Collegate.tutte()) Collegate.togli(c.id)
        val n = System.nanoTime()
        pc = File(casa, "collegata-pc-$n").apply { mkdirs() }
        nube = File(casa, "nube-$n").apply { mkdirs() }
        File(nube, ".trash").mkdirs()                  // come il cloud: il cestino di un altro programma c'è
        lassu = File(nube, "Notes/Vault").apply { mkdirs() }
        d = NubeFinta(nube)
    }

    @AfterTest fun pulisci() { Collegate.cestinoPc = cestinoVero; assertEquals(emptyList(), d.sopra, "mai sopra un file del cloud") }

    private fun File.scrivi(rel: String, testo: String, t: Long = T) = File(this, rel).apply { parentFile.mkdirs(); writeText(testo); setLastModified(t) }
    private fun File.testo(rel: String) = File(this, rel).readText()
    private fun File.tutti(): Set<String> = walkTopDown().onEnter { it == this || !it.name.startsWith(".") }.filter { it.isFile && !it.name.startsWith(".") }
        .map { it.relativeTo(this).invariantSeparatorsPath }.toSet()
    private fun cestinoCloud(): List<Pair<JSONObject, File>> = File(nube, ".trash").listFiles()!!.map { v -> JSONObject(File(v, "meta.json").readText()).let { it to File(v, it.getString("name")) } }
    /** Il cestino del computer della casa delle prove: nome nel cestino → contenuto. */
    private fun cestinoPc(): Map<String, String> = File(casa, "Trash/files").listFiles()?.filter { it.isFile }?.associate { it.name to it.readText() } ?: emptyMap()
    private fun collega() = Collegate.aggiungi(pc, "Notes/Vault")
    private fun giro(id: String, t: Collegate.Tenute = Collegate.Tenute.CHIEDI) = Collegate.giroUna({ d }, id, t)

    @Test fun primaVoltaUnisceSoltanto() {
        pc.scrivi("a.txt", "pc-a"); pc.scrivi("uguale.txt", "same"); pc.scrivi("diverso.txt", "the PC version", T + 60_000)
        lassu.scrivi("b.txt", "cloud-b"); lassu.scrivi("sub/c.txt", "cloud-c"); lassu.scrivi("uguale.txt", "same"); lassu.scrivi("diverso.txt", "cloud")
        lassu.scrivi(".obsidian/app.json", "{}")       // nascosti: ogni apparecchio tiene i suoi
        val prima = cestinoPc()
        val l = collega()
        val a = Collegate.anteprima(d, pc, "Notes/Vault")
        assertEquals(listOf("a.txt"), a.soloPc); assertEquals(listOf("b.txt", "sub/c.txt"), a.soloCloud.sorted()); assertEquals(listOf("diverso.txt"), a.diversi); assertEquals(1, a.uguali)
        giro(l.id)
        val s = Collegate.stato(l.id)
        assertNull(s.messaggio); assertTrue(s.ultimoOk > 0); assertEquals(1, s.conflitti)
        val copia = LinkPlan.conflictName("diverso.txt", "cloud", oggi)
        val atteso = setOf("a.txt", "b.txt", "sub/c.txt", "uguale.txt", "diverso.txt", copia)
        assertEquals(atteso, pc.tutti()); assertEquals(atteso, lassu.tutti())
        assertEquals("the PC version", pc.testo("diverso.txt")); assertEquals("the PC version", lassu.testo("diverso.txt"))
        assertEquals("cloud", pc.testo(copia), "cambiati tutti e due: si tengono tutti e due"); assertEquals("cloud", lassu.testo(copia))
        assertEquals("cloud-c", pc.testo("sub/c.txt")); assertEquals("pc-a", lassu.testo("a.txt"))
        assertEquals(T, File(pc, "b.txt").lastModified(), "la data del cloud, mai oggi")
        assertFalse(File(pc, ".obsidian").exists(), "i nascosti restano fuori")
        assertEquals(emptyList(), cestinoCloud(), "la prima volta niente si cancella"); assertEquals(prima, cestinoPc())
        // il giro dopo, senza cambiamenti, non fa niente
        val t0 = pc.walkTopDown().filter { it.isFile }.associate { it.path to it.lastModified() }
        giro(l.id)
        assertEquals(atteso, pc.tutti()); assertEquals(atteso, lassu.tutti()); assertEquals(emptyList(), cestinoCloud())
        assertEquals(t0, pc.walkTopDown().filter { it.isFile }.associate { it.path to it.lastModified() })
    }

    @Test fun cancellatiNelCestinoMaiPerSempre() {
        pc.scrivi("a.txt", "aaa"); pc.scrivi("b.txt", "bbb"); pc.scrivi("sub/c.txt", "ccc"); pc.scrivi("d.txt", "ddd")
        val l = collega(); giro(l.id)
        assertEquals(setOf("a.txt", "b.txt", "sub/c.txt", "d.txt"), lassu.tutti())
        // tolto dal PC → nel cestino dell'app nel cloud (con la sua scheda), non per sempre
        File(pc, "a.txt").delete()
        // tolti dal cloud → nel cestino del computer
        File(lassu, "b.txt").delete(); File(lassu, "sub/c.txt").delete()
        giro(l.id)
        assertNull(Collegate.stato(l.id).messaggio)
        assertEquals(setOf("d.txt"), pc.tutti()); assertEquals(setOf("d.txt"), lassu.tutti())
        val (meta, f) = cestinoCloud().single()
        assertEquals("Notes/Vault/a.txt", meta.getString("origRel")); assertEquals("aaa", f.readText())
        val pcT = cestinoPc()
        assertTrue(pcT.any { it.key.startsWith("b") && it.value == "bbb" } && pcT.any { it.key.startsWith("c") && it.value == "ccc" }, "nel cestino del computer: $pcT")
        assertFalse(File(pc, "sub").exists(), "la cartella rimasta vuota se ne va")
    }

    @Test fun cambiatiDaUnaParteODaTutteEDue() {
        pc.scrivi("a.txt", "a1"); pc.scrivi("b.txt", "b1"); pc.scrivi("c.txt", "c1")
        val l = collega(); giro(l.id)
        lassu.scrivi("a.txt", "a2 from the phone", T + 120_000)          // cambiato lassù
        pc.scrivi("b.txt", "b2 on the PC", T + 120_000)                  // cambiato qui
        pc.scrivi("c.txt", "c2 on the PC, longer", T + 180_000); lassu.scrivi("c.txt", "c3 phone", T + 120_000) // tutte e due
        giro(l.id)
        assertNull(Collegate.stato(l.id).messaggio)
        assertEquals("a2 from the phone", pc.testo("a.txt")); assertEquals("b2 on the PC", lassu.testo("b.txt"))
        assertTrue(cestinoPc().any { it.key.startsWith("a") && it.value == "a1" }, "la versione vecchia del PC nel cestino del computer")
        assertTrue(cestinoCloud().any { it.first.getString("origRel") == "Notes/Vault/b.txt" && it.second.readText() == "b1" }, "quella vecchia del cloud nel cestino dell'app")
        val copia = LinkPlan.conflictName("c.txt", "cloud", oggi)
        assertEquals("c2 on the PC, longer", pc.testo("c.txt")); assertEquals("c2 on the PC, longer", lassu.testo("c.txt"))
        assertEquals("c3 phone", pc.testo(copia)); assertEquals("c3 phone", lassu.testo(copia))
        assertEquals(1, Collegate.stato(l.id).conflitti)
        // il più nuovo lassù: tiene il nome, quello del PC diventa la copia «pc»
        lassu.scrivi("a.txt", "a3 phone, newest", T + 400_000); pc.scrivi("a.txt", "a4 pc", T + 300_000)
        giro(l.id)
        val copiaPc = LinkPlan.conflictName("a.txt", "pc", oggi)
        assertEquals("a3 phone, newest", pc.testo("a.txt")); assertEquals("a4 pc", pc.testo(copiaPc)); assertEquals("a4 pc", lassu.testo(copiaPc))
    }

    @Test fun troppeCancellazioniAspettanoUtente() {
        val n = LinkPlan.MAX_DELETE + 5
        for (i in 1..n) pc.scrivi("f$i.txt", "file $i")
        val l = collega(); giro(l.id)
        val via = LinkPlan.MAX_DELETE + 2
        for (i in 1..via) File(pc, "f$i.txt").delete()
        giro(l.id)
        assertEquals(via, Collegate.stato(l.id).tenute, "ferme, si chiede")
        assertEquals(n, lassu.tutti().size, "nel cloud niente è andato via"); assertEquals(emptyList(), cestinoCloud())
        // «Bring them back»: tornano sul PC
        giro(l.id, Collegate.Tenute.RIPORTA)
        assertEquals(0, Collegate.stato(l.id).tenute); assertEquals(n, pc.tutti().size); assertEquals("file 1", pc.testo("f1.txt"))
        // di nuovo via, e stavolta «Delete them too»: nel cestino dell'app, non per sempre
        for (i in 1..via) File(pc, "f$i.txt").delete()
        giro(l.id); assertEquals(via, Collegate.stato(l.id).tenute)
        giro(l.id, Collegate.Tenute.CANCELLA)
        assertEquals(0, Collegate.stato(l.id).tenute)
        assertEquals(n - via, lassu.tutti().size); assertEquals(via, cestinoCloud().size)
    }

    @Test fun unLatoVuotoNonCancellaNiente() {
        pc.scrivi("a.txt", "a"); pc.scrivi("b.txt", "b")
        val l = collega(); giro(l.id)
        File(pc, "a.txt").delete(); File(pc, "b.txt").delete()   // un disco staccato, una cartella svuotata per sbaglio
        giro(l.id)
        assertTrue(Collegate.stato(l.id).messaggio!!.contains("looks empty"))
        assertEquals(setOf("a.txt", "b.txt"), lassu.tutti()); assertEquals(emptyList(), cestinoCloud())
    }

    @Test fun unoScaricoMoncoNonPrendeIlNome() {
        pc.scrivi("a.txt", "a")
        val l = collega(); giro(l.id)
        lassu.scrivi("video.bin", "0123456789".repeat(100)); d.tronca += "video.bin"
        giro(l.id)
        assertTrue(Collegate.stato(l.id).messaggio!!.contains("incomplete"), "${Collegate.stato(l.id).messaggio}")
        assertFalse(File(pc, "video.bin").exists())
        assertEquals(listOf("a.txt"), pc.list()!!.toList(), "nessun avanzo, nemmeno nascosto")
        d.tronca.clear(); giro(l.id)
        assertEquals(1000, File(pc, "video.bin").length())
    }

    @Test fun seIlCestinoDelComputerNonVaNienteSiCancella() {
        pc.scrivi("a.txt", "a"); pc.scrivi("b.txt", "b")
        val l = collega(); giro(l.id)
        Collegate.cestinoPc = { false }
        File(lassu, "a.txt").delete()
        giro(l.id)
        assertTrue(File(pc, "a.txt").isFile, "il cestino non ha preso il file: resta")
        assertTrue(Collegate.stato(l.id).messaggio!!.contains("trash"))
    }

    @Test fun scollegaLasciaIFileDoveSono() {
        pc.scrivi("a.txt", "a"); lassu.scrivi("b.txt", "b")
        val l = collega(); giro(l.id)
        Collegate.togli(l.id)
        assertEquals(emptyList(), Collegate.tutte())
        assertEquals(setOf("a.txt", "b.txt"), pc.tutti()); assertEquals(setOf("a.txt", "b.txt"), lassu.tutti())
        assertEquals(0L, Collegate.stato(l.id).ultimoOk, "la memoria se ne va col collegamento")
    }

    @Test fun nonSiCollegaTuttoNeDueVolte() {
        assertNotNull(Collegate.nonSi(File(System.getProperty("user.home")), "Notes"))
        assertNotNull(Collegate.nonSi(pc, ""), "non tutto il cloud")
        collega()
        assertNotNull(Collegate.nonSi(pc, "Altro"), "già collegata")
        assertNotNull(Collegate.nonSi(File(pc, "dentro").apply { mkdirs() }, "Altro"), "una dentro una collegata")
        assertNull(Collegate.nonSi(File(casa, "altra-${System.nanoTime()}").apply { mkdirs() }, "Altro"))
    }

    /** i file di un giro viaggiano [Carica.INSIEME] alla volta (prima uno: 20 s per 246 MB), su e giù, tutti giusti. */
    @Test fun iFileViaggianoInsieme() {
        for (i in 1..6) { pc.scrivi("su/p$i.jpg", "pc-$i"); lassu.scrivi("giu/c$i.jpg", "cloud-$i") }
        val ora = java.util.concurrent.atomic.AtomicInteger(); val max = java.util.concurrent.atomic.AtomicInteger()
        fun lento() { max.accumulateAndGet(ora.incrementAndGet(), ::maxOf); Thread.sleep(150); ora.decrementAndGet() }
        val lenta = object : com.the151universe.storage.CloudDrive by d {
            override fun upload(dirRef: String, name: String, size: Long, open: () -> java.io.InputStream, progress: (Long) -> Unit, cancelled: () -> Boolean, mtime: Long): com.the151universe.storage.UploadResult {
                lento(); return d.upload(dirRef, name, size, open, progress, cancelled, mtime)
            }
            override fun open(entry: com.the151universe.storage.CloudEntry, start: Long, end: Long): java.io.InputStream { lento(); return d.open(entry, start, end) }
        }
        val l = collega()
        Collegate.giroUna({ lenta }, l.id)
        assertNull(Collegate.stato(l.id).messaggio)
        assertEquals((1..6).flatMap { listOf("su/p$it.jpg", "giu/c$it.jpg") }.toSet(), pc.tutti())
        assertEquals(pc.tutti(), lassu.tutti())
        for (i in 1..6) { assertEquals("pc-$i", lassu.testo("su/p$i.jpg")); assertEquals("cloud-$i", pc.testo("giu/c$i.jpg")) }
        assertEquals(Carica.INSIEME, max.get(), "viaggiano ${Carica.INSIEME} insieme")
        // la memoria scritta da più fili è intera: il giro dopo non ha niente da fare
        max.set(0); Collegate.giroUna({ lenta }, l.id)
        assertEquals(0, max.get(), "secondo giro: niente da portare")
    }
}
