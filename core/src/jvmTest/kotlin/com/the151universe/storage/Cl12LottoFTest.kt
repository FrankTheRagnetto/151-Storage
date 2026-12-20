package com.the151universe.storage

import java.io.ByteArrayInputStream
import java.io.InputStream
import kotlin.test.*

/** #cl12 lotto F (le ultime pezze viste sul telefono di prova, 13/12). */
class Cl12LottoFTest {
    private class CloudFinto(val ci: Set<String>) : CloudDrive {
        var domande = 0
        override val label = "freddo-finto"; override val rootRef = "/"
        override val knowsInfo get() = true
        override fun info(ref: String): CloudEntry? {
            val p = java.net.URLDecoder.decode(ref, "UTF-8").trim('/'); domande++
            return if (p in ci) CloudEntry(ref, p.substringAfterLast('/'), false, 1, 1, null, p) else null
        }
        override fun list(dirRef: String, dirPath: String) = emptyList<CloudEntry>()
        override fun resolveDir(relPath: String, create: Boolean): String? = null
        override fun upload(dirRef: String, name: String, size: Long, open: () -> InputStream, progress: (Long) -> Unit, cancelled: () -> Boolean, mtime: Long) = UploadResult.Cancelled
        override fun open(entry: CloudEntry, start: Long, end: Long): InputStream = ByteArrayInputStream(ByteArray(0))
        override fun streamUri(entry: CloudEntry): Pair<String, Map<String, String>>? = null
        override fun check(): String? = null
        override fun rename(e: CloudEntry, newName: String) = ""
        override fun transfer(e: CloudEntry, destDir: String, copy: Boolean) = ""
        override fun readSmall(relPath: String): ByteArray? = null
        override fun putSmall(relPath: String, bytes: ByteArray) {}
        override fun moveTo(e: CloudEntry, destDir: String, name: String) {}
        override fun deletePath(relPath: String, isDir: Boolean) {}
        override fun setMtime(ref: String, mtime: Long) = false
    }

    /**
     * telefono di prova a freddo: la radice del Cloud «31 items» per 1-3 s, poi 22. Le stelle di file spariti erano imparate solo in
     * memoria: ogni avvio ripartiva da zero e le contava finché la domanda al cloud non tornava. Ora sono su disco: un
     * processo nuovo conta giusto PRIMA di ogni domanda; la verifica in sottofondo resta e un file tornato rientra.
     */
    @Test fun spariteRicordateFraUnAvvioELAltro() {
        val dir = kotlin.io.path.createTempDirectory("cl12f").toFile()
        try {
            val f = java.io.File(java.io.File(dir, "index"), "preferiti-mancanti.json")
            val vivi = (1..4).map { "F/v$it.jpg" }.toSet()
            val stelle = (vivi + listOf("F/morta1.jpg", "F/morta2.jpg", "F/morta3.jpg")).map { "cloud:$it" }
            val d = CloudFinto(ci = vivi)

            Preferiti.nuovoProcesso(); Preferiti.carica(f)
            assertEquals(7, Preferiti.conta(d.label, stelle, machine = emptyList()), "primo avvio in assoluto: nessuno sa ancora")
            assertTrue(Preferiti.verificaNuove(d, stelle, machine = emptyList()))
            assertEquals(4, Preferiti.conta(d.label, stelle, machine = emptyList()))
            assertTrue(f.isFile, "le sparite sono scritte su disco")

            // processo nuovo: memoria vuota, si rilegge il file; il numero è giusto prima di qualunque domanda al cloud
            Preferiti.nuovoProcesso(); Preferiti.carica(f)
            val prima = d.domande
            assertEquals(4, Preferiti.conta(d.label, stelle, machine = emptyList()), "a freddo: già il numero della vista")
            assertEquals(prima, d.domande, "senza chiedere niente al cloud")
            // la verifica in sottofondo resta: nessuna è stata chiesta in questo processo
            assertTrue(Preferiti.daVerificare(d.label, stelle, machine = emptyList()))

            // una delle morte torna (ripristinata): la verifica la rimette nel numero e il file lo ricorda
            val d2 = CloudFinto(ci = vivi + "F/morta1.jpg")
            assertTrue(Preferiti.verificaNuove(d2, stelle, machine = emptyList()))
            assertEquals(5, Preferiti.conta(d2.label, stelle, machine = emptyList()))
            Preferiti.nuovoProcesso(); Preferiti.carica(f)
            assertEquals(5, Preferiti.conta(d2.label, stelle, machine = emptyList()), "la tornata resta contata anche al riavvio")

            // file rotto: come prima di oggi (si reimpara), mai un errore
            f.writeText("{rotto")
            Preferiti.nuovoProcesso(); Preferiti.carica(f)
            assertEquals(7, Preferiti.conta(d.label, stelle, machine = emptyList()))
        } finally {
            Preferiti.nuovoProcesso()
            dir.deleteRecursively()
        }
    }
}
