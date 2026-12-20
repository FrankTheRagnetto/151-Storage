package com.the151universe.storage.pc

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.*
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * in Duplicates, scelte TUTTE le copie di un file, vanno via TUTTE nel cestino (prima una restava in
 * silenzio, «that shouldn't be how it works»). Cloud finto ([NubeFinta] con le impronte), tre copie anonime e una sola
 * diversa; gesti veri: Ctrl+A, Delete, MOVE TO TRASH.
 */
@OptIn(ExperimentalTestApi::class)
class Ut45UiTest {
    private fun dimentica() {
        try { com.the151universe.storage.Index.forget(Lista.casa); com.the151universe.storage.CloudList.forget(Lista.casa) } catch (_: Exception) {}
    }

    @Test fun tutteLeCopieScelteVannoTutte() = runComposeUiTest { try {
        dimentica()
        val dir = Files.createTempDirectory("nube-ut45").toFile()
        val nube = NubeFinta(dir, impronte = true)
        val uguale = ByteArray(70_000) { (it * 31 % 251).toByte() }
        val copie = listOf("Musica/a/brano.bin", "Musica/b/brano.bin", "Musica/b/brano copia.bin").map { File(dir, it) }
        copie.forEach { it.parentFile.mkdirs(); it.writeBytes(uguale) }
        File(dir, "Musica/a/altro.bin").writeBytes(ByteArray(70_000) { (it * 7 % 253).toByte() })
        val scan = kotlin.test.assertNotNull(com.the151universe.storage.CloudList.scan(nube) { false })
        com.the151universe.storage.CloudList.publish(Lista.casa, nube, scan, emptyMap())
        com.the151universe.storage.CloudList.duplicates(Lista.casa, nube, scan) { false }
        com.the151universe.storage.Index.load(Lista.casa, nube, force = true)
        assertEquals(1, com.the151universe.storage.Index.duplicates().size, "un gruppo: le tre copie")

        setContent { Vestito(1f) { Pannello(nube, "CLOUD", null, Speciali.DUPS) } }
        fun vede(t: String) = onAllNodesWithText(t, substring = true).fetchSemanticsNodes().isNotEmpty()
        waitUntil(timeoutMillis = 30_000) { vede("brano copia.bin") }
        onRoot().performKeyInput { keyDown(Key.CtrlLeft); pressKey(Key.A); keyUp(Key.CtrlLeft) }; waitForIdle()
        onRoot().performKeyInput { pressKey(Key.Delete) }; waitForIdle()
        // Canc butta subito (UNDO e Ctrl+Z la riportano), niente più «Move to trash?»
        waitUntil(timeoutMillis = 15_000) { copie.none { it.exists() } }
        assertEquals(emptyList(), copie.filter { it.exists() }.map { it.name }, "tutte le copie nel cestino, nessuna tenuta")
        assert(File(dir, "Musica/a/altro.bin").exists()) { "il file diverso non si tocca" }
        waitUntil(timeoutMillis = 8000) { !vede("only copy") && !vede("kept") }
        waitForIdle()
        } finally { dimentica() }
    }
}
