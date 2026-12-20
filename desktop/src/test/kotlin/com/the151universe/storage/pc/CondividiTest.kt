package com.the151universe.storage.pc

import java.awt.datatransfer.DataFlavor
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** «Share» sul PC: i file negli appunti come li mette il gestore dei file; «Open with…» trova i programmi del tipo. */
class CondividiTest {
    @Test fun fileNegliAppunti() {
        if (java.awt.GraphicsEnvironment.isHeadless()) { println("SALTATA: senza schermo non ci sono appunti"); return }
        val d = Files.createTempDirectory("cond").toFile()
        try {
            val a = File(d, "foto uno.jpg").apply { writeText("x") }; val b = File(d, "b.txt").apply { writeText("y") }
            assertEquals("Copied 2 files: paste in any app (Ctrl+V)", Condividi.appunti(listOf(a, b)))
            val c = java.awt.Toolkit.getDefaultToolkit().systemClipboard
            @Suppress("UNCHECKED_CAST") assertEquals(listOf(a, b), c.getData(DataFlavor.javaFileListFlavor) as List<File>)
            val uri = c.getData(DataFlavor("text/uri-list;class=java.lang.String")) as String
            assertTrue(uri.startsWith("file:///") && "foto%20uno.jpg" in uri, uri)
        } finally { d.deleteRecursively() }
    }

    @Test fun programmiDelTipo() {
        // sul PC delle prove c'è almeno un programma per il testo; ognuno col suo nome e il suo .desktop
        val l = ApriCon.per("nota.txt")
        assertTrue(l.all { it.file.isFile && it.nome.isNotBlank() })
    }
}
