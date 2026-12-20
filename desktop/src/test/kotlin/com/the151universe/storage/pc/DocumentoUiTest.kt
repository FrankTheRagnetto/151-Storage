package com.the151universe.storage.pc

import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.*
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test

/** I documenti dentro l'app come i Docs del telefono: testo, PDF a pagine, un RTF passato in PDF. Doppio clic vero. */
@OptIn(ExperimentalTestApi::class)
class DocumentoUiTest {
    /** Un PDF di due pagine scritto a mano (formato minimo valido). */
    private fun pdf(f: File) {
        val ogg = listOf("<< /Type /Catalog /Pages 2 0 R >>", "<< /Type /Pages /Kids [3 0 R 4 0 R] /Count 2 >>",
            "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 300 400] >>", "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 300 400] >>")
        val sb = StringBuilder("%PDF-1.4\n"); val pos = ArrayList<Int>()
        ogg.forEachIndexed { i, o -> pos += sb.length; sb.append("${i + 1} 0 obj\n$o\nendobj\n") }
        val x = sb.length
        sb.append("xref\n0 ${ogg.size + 1}\n0000000000 65535 f \n"); pos.forEach { sb.append(String.format("%010d 00000 n \n", it)) }
        sb.append("trailer\n<< /Size ${ogg.size + 1} /Root 1 0 R >>\nstartxref\n$x\n%%EOF\n")
        f.writeText(sb.toString())
    }

    @Test fun testoPdfRtf() = runComposeUiTest {
        val m = File(System.getenv("XDG_DATA_HOME"), "doc-" + System.nanoTime()); m.mkdirs()
        File(m, "appunti.txt").writeText("Ciao dal documento di prova\nseconda riga")
        pdf(File(m, "due-pagine.pdf"))
        File(m, "lettera.rtf").writeText("{\\rtf1\\ansi Lettera di prova}")
        setContent { Vestito(1f) { val d = DiscoPc(m); Pannello(d, "HOME", d, "") } }
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText("appunti.txt").fetchSemanticsNodes().isNotEmpty() }
        fun apri(n: String) { onNodeWithText(n).performMouseInput { doubleClick() }; waitForIdle() }
        fun chiudi() { onNodeWithContentDescription("Close (Esc)").performMouseInput { click() }; waitForIdle() }

        apri("appunti.txt")
        waitUntil(timeoutMillis = 5000) { onAllNodesWithText("Ciao dal documento", substring = true).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("SHARE").assertExists(); onNodeWithText("INFO").assertExists()
        chiudi()

        apri("due-pagine.pdf")
        waitUntil(timeoutMillis = 20000) { onAllNodesWithText("2 pages", substring = true).fetchSemanticsNodes().isNotEmpty() }
        waitUntil(timeoutMillis = 20000) { onAllNodesWithContentDescription("page 1").fetchSemanticsNodes().isNotEmpty() }
        chiudi()

        apri("lettera.rtf")
        waitUntil(timeoutMillis = 120000) { onAllNodesWithText("1 page", substring = true).fetchSemanticsNodes().isNotEmpty() }
        waitUntil(timeoutMillis = 20000) { onAllNodesWithContentDescription("page 1").fetchSemanticsNodes().isNotEmpty() }
        ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", File(System.getProperty("user.dir"), "build/foto-documento.png"))
        chiudi()
        waitForIdle(); Thread.sleep(300); waitForIdle()
    }
}
