package com.the151universe.storage

import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Due apparecchi, un cloud finto in memoria: una stella messa su uno compare sull'altro, e una tolta si toglie. */
class StelleTest {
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

    private fun casa(): File = Files.createTempDirectory("stelle").toFile()

    @Test fun stellaDaPcATelefonoEIndietro() {
        val cloud = CloudFinto()
        val pc = Stelle(casa()); val tel = Stelle(casa())
        pc.metti(listOf("cloud:Camera/a.jpg"), true, now = 100)
        assertFalse(pc.allinea(cloud))
        assertTrue(tel.allinea(cloud))
        assertTrue(tel.ha("cloud:Camera/a.jpg"))
        tel.metti(listOf("cloud:Camera/a.jpg"), false, now = 200)
        tel.allinea(cloud)
        assertTrue(pc.allinea(cloud))
        assertFalse(pc.ha("cloud:Camera/a.jpg"))
    }

    @Test fun vinceLaPiuRecenteVocePerVoce() {
        val cloud = CloudFinto()
        val a = Stelle(casa()); val b = Stelle(casa())
        a.metti(listOf("cloud:x"), true, now = 10); a.allinea(cloud)
        b.metti(listOf("cloud:x"), false, now = 5); b.metti(listOf("cloud:y"), true, now = 20)
        b.allinea(cloud); a.allinea(cloud)
        assertEquals(listOf("cloud:x", "cloud:y"), a.tutte().sorted())
        assertEquals(listOf("cloud:x", "cloud:y"), b.tutte().sorted())
    }

    @Test fun stessoMomentoVinceTolta() {
        val cloud = CloudFinto()
        val a = Stelle(casa()); val b = Stelle(casa())
        a.metti(listOf("cloud:x"), true, now = 7); a.allinea(cloud)
        b.metti(listOf("cloud:x"), false, now = 7); b.allinea(cloud); a.allinea(cloud)
        assertFalse(a.ha("cloud:x")); assertFalse(b.ha("cloud:x"))
        // e non rimbalza: un altro giro non cambia niente
        assertFalse(a.allinea(cloud)); assertFalse(b.allinea(cloud))
    }

    @Test fun leVecchieNonBattonoUnaSceltaFattaAltrove() {
        val cloud = CloudFinto()
        val pc = Stelle(casa()); pc.metti(listOf("cloud:z"), false, now = 50); pc.allinea(cloud)
        val tel = Stelle(casa()); tel.importa(listOf("cloud:z"))
        tel.allinea(cloud)
        assertFalse(tel.ha("cloud:z"))
    }

    @Test fun rinominaSpostaLaStellaEResistaAlRiavvio() {
        val d = casa()
        val s = Stelle(d); s.metti(listOf("cloud:a/b.jpg"), true, now = 1)
        s.sposta("cloud:a/b.jpg", "cloud:c/b.jpg", now = 2)
        val dopo = Stelle(d)
        assertEquals(listOf("cloud:c/b.jpg"), dopo.tutte())
    }

    // l'11/12 il cloud aveva le stelle a 0 byte e nessun apparecchio le rimetteva più (JSONObject("") falliva muto)
    @Test fun lassuVuotoSiRiscriveDaQui() {
        val cloud = CloudFinto()
        cloud.file[Stelle.REMOTE] = ByteArray(0)
        val pc = Stelle(casa()); pc.metti(listOf("cloud:Camera/a.jpg", "cloud:Camera/b.jpg"), true, now = 100)
        pc.allinea(cloud)
        val su = String(cloud.file[Stelle.REMOTE]!!)
        assertTrue(su.contains("cloud:Camera/a.jpg") && su.contains("cloud:Camera/b.jpg"), "le stelle tornano lassù: $su")
        val tel = Stelle(casa()); assertTrue(tel.allinea(cloud)); assertEquals(2, tel.tutte().size)
    }

    // un file pieno che non si legge (troncato a metà) non si copre: si dice e si aspetta
    @Test fun lassuRottoNonSiCopre() {
        val cloud = CloudFinto()
        val rotto = "{\"v\":1,\"stars\":{\"cloud:x\":{\"on\":tr".toByteArray()
        cloud.file[Stelle.REMOTE] = rotto
        val pc = Stelle(casa()); pc.metti(listOf("cloud:y"), true, now = 100)
        assertFalse(pc.allinea(cloud))
        assertTrue(rotto.contentEquals(cloud.file[Stelle.REMOTE]!!))
    }

    // mai un file vuoto, mai uno che perde una voce di lassù
    @Test fun maiVuotoNePiuCortoSopraPieno() {
        val cloud = CloudFinto()
        val pieno = org.json.JSONObject("{\"v\":1,\"stars\":{\"cloud:x\":{\"on\":true,\"at\":1},\"cloud:y\":{\"on\":true,\"at\":2}}}")
        cloud.file[Stelle.REMOTE] = pieno.toString().toByteArray()
        val vuoto = org.json.JSONObject("{\"v\":1,\"stars\":{}}")
        assertFalse(GiudiziCloud.scrivi(cloud, Stelle.REMOTE, vuoto, "stars", pieno))
        val corto = org.json.JSONObject("{\"v\":1,\"stars\":{\"cloud:x\":{\"on\":true,\"at\":1}}}")
        assertFalse(GiudiziCloud.scrivi(cloud, Stelle.REMOTE, corto, "stars", pieno))
        assertEquals(pieno.toString(), String(cloud.file[Stelle.REMOTE]!!))
        val giusto = org.json.JSONObject(pieno.toString()).also { it.getJSONObject("stars").put("cloud:z", org.json.JSONObject().put("on", true).put("at", 3)) }
        assertTrue(GiudiziCloud.scrivi(cloud, Stelle.REMOTE, giusto, "stars", pieno))
    }
}
