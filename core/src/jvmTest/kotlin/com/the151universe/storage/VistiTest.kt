package com.the151universe.storage

import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** #so05 passo 2: il «visto» (A) messo su un apparecchio si ritrova sull'altro, segue le rinomine, e i colori delle cartelle. */
class VistiTest {
    private class CloudFinto : CloudDrive {
        val file = HashMap<String, ByteArray>()
        override val label = "finto"; override val rootRef = "/"
        override fun list(dirRef: String, dirPath: String) = emptyList<CloudEntry>()
        override fun resolveDir(relPath: String, create: Boolean): String? = null
        override fun upload(dirRef: String, name: String, size: Long, open: () -> InputStream, progress: (Long) -> Unit, cancelled: () -> Boolean, mtime: Long) = UploadResult.Cancelled
        override fun open(entry: CloudEntry, start: Long, end: Long): InputStream = ByteArrayInputStream(ByteArray(0))
        override fun streamUri(entry: CloudEntry): Pair<String, Map<String, String>>? = null
        override fun check(): String? = null
        override fun rename(e: CloudEntry, newName: String) = ""
        override fun transfer(e: CloudEntry, destDir: String, copy: Boolean) = ""
        override fun readSmall(relPath: String) = file[relPath]
        override fun putSmall(relPath: String, bytes: ByteArray) { file[relPath] = bytes }
        override fun moveTo(e: CloudEntry, destDir: String, name: String) {}
        override fun deletePath(relPath: String, isDir: Boolean) {}
    }

    private fun casa(): File = Files.createTempDirectory("visti").toFile()

    @Test fun vistoDalPcSulTelefonoESoloIlCloudSale() {
        val cloud = CloudFinto()
        val pc = Visti(casa()); val tel = Visti(casa())
        pc.metti(listOf("cloud:Camera/2021/01 2021/a.jpg", "file:/home/x/b.jpg"), true, now = 100)
        pc.allinea(cloud)
        assertFalse(String(cloud.file[Visti.REMOTE]!!).contains("file:/home"), "un file del solo PC resta sul PC")
        assertTrue(tel.allinea(cloud))
        assertTrue(tel.ha("cloud:Camera/2021/01 2021/a.jpg"))
        assertFalse(tel.ha("file:/home/x/b.jpg"))
        // riaperto (un'altra accensione dell'app): il segno c'è ancora
        val d = casa(); Visti(d).metti(listOf("cloud:q.jpg"), true)
        assertTrue(Visti(d).ha("cloud:q.jpg"))
    }

    @Test fun tolto_vinceIlPiuRecente() {
        val cloud = CloudFinto()
        val a = Visti(casa()); val b = Visti(casa())
        a.metti(listOf("cloud:x.jpg"), true, now = 10); a.allinea(cloud); b.allinea(cloud)
        b.metti(listOf("cloud:x.jpg"), false, now = 20); b.allinea(cloud)
        assertTrue(a.allinea(cloud)); assertFalse(a.ha("cloud:x.jpg"))
    }

    @Test fun seguRinomineESpostamentiDiCartella() {
        val cloud = CloudFinto()
        val a = Visti(casa()); val b = Visti(casa())
        a.metti(listOf("cloud:F/01 2021/a.jpg", "cloud:F/01 2021/b.jpg"), true, now = 10)
        a.sposta("cloud:F/01 2021/a.jpg", "cloud:F/01 2021/20210105_120000_a.jpg", now = 20)
        a.spostaCartella("cloud:F/01 2021", "cloud:F/02 2021", now = 30)
        assertEquals(setOf("cloud:F/02 2021/20210105_120000_a.jpg", "cloud:F/02 2021/b.jpg"), a.tutte())
        // l'altro apparecchio, che li aveva coi nomi vecchi, li vede spegnersi là e accendersi qui
        b.metti(listOf("cloud:F/01 2021/b.jpg"), true, now = 10); b.allinea(cloud)
        a.allinea(cloud); b.allinea(cloud)
        assertEquals(a.tutte(), b.tutte())
    }

    @Test fun cloudStateMovedPortaIlVisto() {
        val v = Visti(casa()); Visti.attivo = v
        try {
            v.metti(listOf("cloud:F/01 2021/a.jpg"), true)
            val ctx = CasaDati(casa()); CloudState.forget(ctx)
            CloudState.moved(ctx, "F/01 2021/a.jpg", "F/01 2021/IMG_a.jpg")
            assertTrue(v.ha("cloud:F/01 2021/IMG_a.jpg")); assertFalse(v.ha("cloud:F/01 2021/a.jpg"))
        } finally { Visti.attivo = null }
    }

    private fun e(nome: String, dir: String = "Camera/2021/01 2021", mtime: Long = 0) = CloudEntry("/$dir/$nome", nome, false, 10, mtime, null, "$dir/$nome")

    @Test fun coloriDellaCartella() {
        val dir = "Camera/2021/01 2021"
        val voci = listOf(e("20210105_120000.jpg"), e("20210107_090000.jpg"), e("note.pdf"))
        val legge: (CloudEntry) -> LeggeData.Eletta? = { x -> LeggeData.elegge(null, null, LeggeData.nome(x.name), LeggeData.cartella(dir), x.mtime) }
        // niente giudicato, date vere e del mese: blu (il PDF non conta)
        Giudizio.di(dir, voci, { false }, legge).let { assertEquals(Giudizio.Colore.BLU, it.colore); assertEquals(2, it.media) }
        // tutto giudicato: oro
        assertEquals(Giudizio.Colore.ORO, Giudizio.di(dir, voci, { true }, legge).colore)
        // una foto con la data solo dalla cartella: giudicata tutta = verde, non oro
        val conDubbio = voci + e("IMG_1234.jpg", mtime = 1)
        Giudizio.di(dir, conDubbio, { true }, legge).let { assertEquals(Giudizio.Colore.VERDE, it.colore); assertEquals(2, it.dateGiuste) }
        // una foto di febbraio nel mese di gennaio: non è sua, niente blu
        Giudizio.di(dir, voci + e("20210203_100000.jpg"), { false }, legge).let { assertEquals(Giudizio.Colore.NESSUNO, it.colore) }
        assertTrue(Giudizio.dataDubbia(legge(e("IMG_1234.jpg", mtime = 1)), dir))
        assertFalse(Giudizio.dataDubbia(legge(e("20210105_120000.jpg")), dir))
        // «date?» detto a parole (non capiva cosa fosse)
        assertEquals(null, Giudizio.perche(legge(e("20210105_120000.jpg")), dir))
        assertTrue(Giudizio.perche(legge(e("IMG_1234.jpg", mtime = 1)), dir)!!.startsWith("Date is a guess"))
        assertTrue(Giudizio.perche(legge(e("20210203_100000.jpg")), dir)!!.contains("the folder says January 2021"))
    }

    @Test fun simiUnaDopoLAltra() {
        // a b c d, b simile a d, c simile a x (fuori dalla vista): a b d c x
        val vic = mapOf("b" to listOf("b", "d"), "d" to listOf("b", "d"), "c" to listOf("c", "x"))
        val f = Giudizio.inFila(listOf("a", "b", "c", "d"), { it }, { vic[it] ?: emptyList() }, { p -> if (p == "x") p else null })
        assertEquals(listOf("a", "b", "d", "c", "x"), f)
        // un ospite sparito si salta
        assertEquals(listOf("a", "b", "d", "c"), Giudizio.inFila(listOf("a", "b", "c", "d"), { it }, { vic[it] ?: emptyList() }, { null }))
    }
}
