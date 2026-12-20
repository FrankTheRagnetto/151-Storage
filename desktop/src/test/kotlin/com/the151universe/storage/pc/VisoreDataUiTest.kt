package com.the151universe.storage.pc

import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.*
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * #so05 «Fix date» dal visore, col gesto vero: la foto ha dentro una data sbagliata (2016), il visore la mostra, FIX DATE,
 * si scrive la data giusta, Save → il visore mostra quella nuova, la foto ce l'ha DENTRO (pixel intatti) e il registro pure.
 */
@OptIn(ExperimentalTestApi::class)
class VisoreDataUiTest {
    /** Una JPEG con DateTime, DateTimeOriginal e DateTimeDigitized (come una fotocamera). */
    private fun jpegConExif(f: File, data: String) {
        val img = BufferedImage(320, 200, BufferedImage.TYPE_INT_RGB)
        for (y in 0 until 200) for (x in 0 until 320) img.setRGB(x, y, (x shl 16) or (y shl 8) or ((x + y) and 255))
        val jpg = ByteArrayOutputStream().also { ImageIO.write(img, "jpg", it) }.toByteArray()
        val t = ByteArrayOutputStream()
        fun u16(v: Int) { t.write(v and 255); t.write(v shr 8 and 255) }
        fun u32(v: Int) { u16(v and 0xffff); u16(v ushr 16) }
        val d = (data + "\u0000").toByteArray(Charsets.US_ASCII)
        t.write("II".toByteArray()); u16(42); u32(8)
        u16(2); u16(0x0132); u16(2); u32(20); u32(68); u16(0x8769); u16(4); u32(1); u32(38); u32(0)
        u16(2); u16(0x9003); u16(2); u32(20); u32(88); u16(0x9004); u16(2); u32(20); u32(108); u32(0)
        t.write(d); t.write(d); t.write(d)
        val tiff = t.toByteArray()
        val app1 = ByteArrayOutputStream().apply { write(0xFF); write(0xE1); val len = 2 + 6 + tiff.size; write(len shr 8); write(len and 255); write("Exif\u0000\u0000".toByteArray(Charsets.ISO_8859_1)); write(tiff) }.toByteArray()
        f.writeBytes(jpg.copyOfRange(0, 2) + app1 + jpg.copyOfRange(2, jpg.size))
    }

    // la data è il titolo del visore, come sul telefono (prima «1 of 1 · data» nella riga sotto)
    @Test fun fixDateDalVisore() = runComposeUiTest {
        val casa = File(System.getenv("XDG_DATA_HOME"), "visdata-" + System.nanoTime()); val m = File(casa, "Album"); m.mkdirs()
        val foto = File(m, "IMG_7.jpg"); jpegConExif(foto, "2016:01:01 00:00:05")
        val pixel = ImageIO.read(foto).let { i -> IntArray(i.width * i.height) { i.getRGB(it % i.width, it / i.width) } }
        Casa.date // il registro dell'app, come all'avvio (Main)
        setContent { Vestito(1f) { val d = DiscoPc(casa); Pannello(d, "HOME", d, "Album#0") } }
        waitUntil(timeoutMillis = 20000) { onAllNodesWithText("1 Jan 2016", substring = true).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("FIX DATE").performMouseInput { click() }; waitForIdle()
        waitUntil(timeoutMillis = 10000) { onAllNodesWithText("Shown everywhere as", substring = true).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("read inside the file", substring = true).assertExists()
        onNode(hasSetTextAction() and hasText("2016-01-01 00:00", substring = true)).performTextReplacement("2021-01-09 18:30")
        onNodeWithText("SAVE").performMouseInput { click() }
        try { waitUntil(timeoutMillis = 20000) { onAllNodesWithText("9 Jan 2021", substring = true).fetchSemanticsNodes().isNotEmpty() } }
        catch (x: Throwable) {
            ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", File(System.getProperty("user.dir"), "build/visore-data-rotto.png"))
            println("TESTI: " + onAllNodes(hasText("", substring = true)).fetchSemanticsNodes().map { n -> n.config.firstOrNull { it.key.name == "Text" }?.value.toString() })
            println("EXIF: " + com.the151universe.storage.dateExif(foto) + " REG: " + Casa.date.tutte())
            throw x
        }
        onNodeWithText("written inside the photo", substring = true).assertExists()
        assertEquals(listOf("2021:01:09 18:30:00", "2021:01:09 18:30:00", "2021:01:09 18:30:00"), com.the151universe.storage.dateExif(foto))
        assertTrue(pixel.contentEquals(ImageIO.read(foto).let { i -> IntArray(i.width * i.height) { i.getRGB(it % i.width, it / i.width) } }), "pixel intatti")
        assertTrue(Casa.date.data("file:" + foto.absolutePath) != null, "anche nel registro (vince e si annulla)")
    }
}
