package com.the151universe.storage.pc

import androidx.compose.ui.test.*
import com.the151universe.storage.sort.Mtp
import com.the151universe.storage.sort.Telefono
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** «Pull from the phone» dentro SORT con un telefono finto e i clic veri: date chieste, poi «OPEN THE FOLDER». */
@OptIn(ExperimentalTestApi::class)
class DalTelefonoUiTest {
    private class Finto(val radice: File) : Mtp {
        private fun f(u: String) = File(radice, u.removePrefix("mtp:/F/M").trimStart('/'))
        override fun trova() = "mtp:/F/M" to "Finto"
        override fun ls(url: String) = f(url).list()?.sorted() ?: emptyList()
        override fun copia(url: String, dest: File): Boolean { f(url).copyTo(dest, true); dest.setLastModified(f(url).lastModified()); return true }
    }

    @Test fun scaricoConIClic() = runComposeUiTest {
        val casa = File(System.getenv("XDG_DATA_HOME")).parentFile
        val tel = File(casa, "telefono-ui").apply { deleteRecursively() }
        File(tel, "DCIM/Camera").mkdirs()
        File(tel, "DCIM/Camera/20210704_120000.jpg").writeText("foto")          // data nel nome, file di oggi
        File(tel, "Recordings").mkdirs(); File(tel, "Recordings/nota.m4a").writeText("v")
        val base = File(casa, "scrivania-ui").apply { deleteRecursively(); mkdirs() }
        var aperta: File? = null
        setContent { Vestito(1f) { TiraDalTelefono(base, Finto(tel), chiudi = {}) { aperta = it } } }
        waitUntil(timeoutMillis = 20_000) { onAllNodesWithText("YES, FIX THE DATES").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("2 file(s) pulled off the phone.").assertExists()
        onAllNodesWithText("OPEN THE FOLDER").assertCountEquals(0)            // prima si risponde sulle date
        onNodeWithText("YES, FIX THE DATES").performClick(); waitForIdle()
        onNodeWithText("File dates set to the shot date: 1 of 1 photo(s) and video(s).").assertExists()
        onNodeWithText("OPEN THE FOLDER").performClick(); waitForIdle()
        val foto = Telefono.cartelle(base).getValue(Telefono.FOTO)
        assertEquals(foto, aperta)
        assertTrue(File(foto, "20210704_120000.jpg").lastModified() < 1_700_000_000_000L)
        assertTrue(File(tel, "DCIM/Camera/20210704_120000.jpg").exists(), "dal telefono non si cancella")
    }
}
