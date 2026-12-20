package com.the151universe.storage.pc

import com.the151universe.storage.CasaDati
import com.the151universe.storage.CloudList
import com.the151universe.storage.CloudState
import com.the151universe.storage.Index
import com.the151universe.storage.Trashes
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Duplicates sul telefono mostrava i doppioni tolti la mattina dal PC: ogni apparecchio
 * sa solo dei SUOI cancellati, e il telefono rifà la lista al più ogni 6 ore. Il cestino del cloud è la verità comune:
 * ciò che un altro apparecchio vi ha messo dopo la lista di qui sparisce da Duplicates ([CloudState.dalCestino]);
 * rimesso dal cestino, torna. Un cloud finto ([NubeFinta] con le impronte), due copie anonime e una sola diversa.
 */
class Cestino38zdTest {
    @Test fun ilCestinoDellAltroApparecchioValeAncheQui() {
        val casa = CasaDati(Files.createTempDirectory("casa-38zd").toFile())
        val dir = Files.createTempDirectory("nube-38zd").toFile()
        try {
            val nube = NubeFinta(dir, impronte = true)
            val uguale = ByteArray(70_000) { (it * 31 % 251).toByte() }
            listOf("Scansioni/a/foglio.bin", "Scansioni/b/foglio.bin").forEach { File(dir, it).apply { parentFile.mkdirs(); writeBytes(uguale) } }
            File(dir, "Scansioni/a/altro.bin").writeBytes(ByteArray(70_000) { (it * 7 % 253).toByte() })
            // questo apparecchio fa la sua lista e i suoi doppioni
            val scan = assertNotNull(CloudList.scan(nube) { false })
            CloudList.publish(casa, nube, scan, emptyMap())
            CloudList.duplicates(casa, nube, scan) { false }
            Index.load(casa, nube, force = true)
            assertEquals(1, Index.duplicates().size, "le due copie sono un gruppo")
            assertFalse(CloudState.dalCestino(casa, nube), "cestino vuoto: niente da cambiare")

            // l'ALTRO apparecchio (dopo la lista di qui) toglie una copia: va nel cestino del cloud, questo non lo sa
            Thread.sleep(5)
            val via = nube.list("/Scansioni/b", "Scansioni/b").single { it.name == "foglio.bin" }
            val trash = Trashes.forDrive(nube)
            trash.deleteOne(via)
            assertEquals(1, Index.duplicates().size, "prima della cura: il doppione tolto altrove resta qui (il difetto)")

            assertTrue(CloudState.dalCestino(casa, nube), "letto il cestino: è cambiato qualcosa")
            assertEquals(emptyList(), Index.duplicates().map { it.files }, "la copia tolta altrove sparisce anche qui: niente gruppo")
            assertFalse(CloudState.dalCestino(casa, nube), "seconda lettura: niente di nuovo")

            // rimessa dal cestino (da qui): il gruppo torna
            val voce = trash.list().single()
            trash.restore(voce)
            CloudState.revived(casa, listOf(voce.origRel))
            assertEquals(1, Index.duplicates().size, "rimessa: il gruppo torna subito")
        } finally {
            try { Index.forget(casa) } catch (_: Exception) {}
            casa.filesDir.deleteRecursively(); dir.deleteRecursively()
        }
    }

    /**
     * #9n69 — prima: tolto da un altro apparecchio e poi RICOPIATO allo stesso posto (dal disco di backup, un import), il
     * file restava nascosto qui anche nella cartella letta dal vivo, e a ogni rilettura del cestino tornava nascosto.
     */
    @Test fun ricopiatoAlloStessoPostoSiVede() {
        val casa = CasaDati(Files.createTempDirectory("casa-9n69").toFile())
        val dir = Files.createTempDirectory("nube-9n69").toFile()
        try {
            val nube = NubeFinta(dir, impronte = true)
            val uguale = ByteArray(70_000) { (it * 31 % 251).toByte() }
            listOf("Scansioni/a/foglio.bin", "Scansioni/b/foglio.bin").forEach { File(dir, it).apply { parentFile.mkdirs(); writeBytes(uguale) } }
            val scan = assertNotNull(CloudList.scan(nube) { false })
            CloudList.publish(casa, nube, scan, emptyMap())
            CloudList.duplicates(casa, nube, scan) { false }
            Index.load(casa, nube, force = true)
            Thread.sleep(5)
            Trashes.forDrive(nube).deleteOne(nube.list("/Scansioni/b", "Scansioni/b").single { it.name == "foglio.bin" })
            assertTrue(CloudState.dalCestino(casa, nube))
            assertEquals(null, CloudState.current("Scansioni/b/foglio.bin"), "tolto altrove: nascosto")
            // ricopiato allo stesso posto; la cartella si legge dal vivo
            Thread.sleep(5)
            File(dir, "Scansioni/b/foglio.bin").writeBytes(uguale)
            val da = System.currentTimeMillis()
            val viva = nube.list("/Scansioni/b", "Scansioni/b").map { it.path }
            CloudState.seenLive(casa, viva, da)
            assertEquals("Scansioni/b/foglio.bin", CloudState.current("Scansioni/b/foglio.bin"), "visto dal vivo: c'è")
            CloudState.dalCestino(casa, nube)
            assertEquals("Scansioni/b/foglio.bin", CloudState.current("Scansioni/b/foglio.bin"), "rilettura del cestino: resta visibile")
            assertEquals(1, Index.duplicates().size, "e il gruppo c'è di nuovo")
        } finally {
            try { Index.forget(casa) } catch (_: Exception) {}
            casa.filesDir.deleteRecursively(); dir.deleteRecursively()
        }
    }
}
