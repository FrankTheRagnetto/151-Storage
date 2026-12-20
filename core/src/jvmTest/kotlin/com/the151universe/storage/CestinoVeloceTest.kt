package com.the151universe.storage

import com.the151universe.storage.sort.CloudFinto
import java.io.File
import kotlin.test.*

/**
 * il cestino del cloud aveva 3503 voci e
 * [FolderTrash.list] leggeva le schede una per una. Ora tutte in [CloudDrive.readMany] (sul cloud: `head -v`, poche richieste).
 */
class CestinoVeloceTest {
    private class Contato(val base: CloudFinto) : CloudDrive by base {
        var una = 0; var molte = 0
        override fun readSmall(relPath: String): ByteArray? { una++; return base.readSmall(relPath) }
        override fun readMany(relPaths: List<String>): Map<String, ByteArray> {
            molte++; return relPaths.mapNotNull { p -> base.readSmall(p)?.let { p to it } }.toMap()
        }
    }

    @Test fun leSchedeInUnColpo() {
        val casa = File(System.getProperty("casa.prove") ?: "build/casa-prove", "cestino-" + System.nanoTime()).apply { mkdirs() }
        for (i in 1..40) File(casa, "Foto/f$i.jpg").apply { parentFile.mkdirs(); writeText("x$i") }
        val vero = CloudFinto(casa)
        val t0 = Trashes.forDrive(vero)
        for (e in vero.list(WebDav.encPath("Foto"), "Foto")) t0.deleteOne(e)
        val d = Contato(vero)
        val l = Trashes.forDrive(d).list()
        assertEquals(40, l.size, "tutte le voci, con nome e posto di prima")
        assertTrue(l.all { it.origRel.startsWith("Foto/f") })
        assertEquals(0, d.una, "nessuna scheda letta da sola")
        assertEquals(1, d.molte, "una richiesta per tutte le schede")
    }

    /** Dove il cloud legge tutte le schede in un colpo ([CloudDrive.readDentro], il cloud): nessun elenco, nessuna lettura sola. */
    @Test fun unaRichiestaSolaDoveSiPuo() {
        val casa = File(System.getProperty("casa.prove") ?: "build/casa-prove", "cestino1-" + System.nanoTime()).apply { mkdirs() }
        for (i in 1..12) File(casa, "Foto/f$i.jpg").apply { parentFile.mkdirs(); writeText("x$i") }
        val vero = CloudFinto(casa)
        val t0 = Trashes.forDrive(vero)
        for (e in vero.list(WebDav.encPath("Foto"), "Foto")) t0.deleteOne(e)
        val dir = (t0 as FolderTrash).dirPath
        var dentro = 0; var elenchi = 0
        val d = object : CloudDrive by vero {
            override fun list(dirRef: String, dirPath: String): List<CloudEntry> { if (dirPath.trim('/') == dir) elenchi++; return vero.list(dirRef, dirPath) }
            override fun readSmall(relPath: String): ByteArray? = error("una per una: no")
            override fun readDentro(dir: String, nome: String): Map<String, ByteArray>? {
                dentro++
                return File(casa, dir).listFiles()!!.mapNotNull { c -> File(c, nome).takeIf { it.isFile }?.let { "$dir/${c.name}/$nome" to it.readBytes() } }.toMap()
            }
        }
        val l = Trashes.forDrive(d).list()
        assertEquals(12, l.size)
        assertEquals(1, dentro); assertEquals(0, elenchi, "niente elenco del cestino")
    }

    @Test fun lUscitaDiHeadDivisaPerFile() {
        val out = "==> .trash/a/meta.json <==\n{\"name\":\"a\"}\n==> .trash/b c/meta.json <==\n{\"name\":\"è\"}".toByteArray()
        val m = PezziHead.dividi(out)
        assertEquals(setOf(".trash/a/meta.json", ".trash/b c/meta.json"), m.keys)
        assertEquals("{\"name\":\"a\"}", String(m.getValue(".trash/a/meta.json")).trim())
        assertEquals("{\"name\":\"è\"}", String(m.getValue(".trash/b c/meta.json"), Charsets.UTF_8))
        assertTrue(PezziHead.dividi(ByteArray(0)).isEmpty(), "nessun file trovato = niente")
    }

    /** #ph09 sul telefono di prova: con Regex 3806 schede = 3,5 GB di memoria nativa in 4 s (app uccisa). Senza, e tutte lette. */
    @Test fun tantiPezziSenzaRegex() {
        val testo = (1..4000).joinToString("\n") { "==> .trash/id$it/meta.json <==\n{\"name\":\"f$it\"}" }
        val m = PezziHead.dividi(testo.toByteArray())
        assertEquals(4000, m.size)
        assertEquals("{\"name\":\"f4000\"}", String(m.getValue(".trash/id4000/meta.json")))
        val sorgente = File("src/commonMain/kotlin/com/the151universe/storage/cloud/SftpDrive.kt").takeIf { it.isFile }
            ?: File("core/src/commonMain/kotlin/com/the151universe/storage/cloud/SftpDrive.kt")
        val corpo = sorgente.readText().substringAfter("object PezziHead")
        assertFalse("Regex" in corpo, "PezziHead senza Regex (memoria nativa su Android)")
    }
}
