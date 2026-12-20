package com.the151universe.storage.pc

import java.io.File
import kotlin.test.*

/** GIF e WebP animate nel visore del PC: tutti i fotogrammi con la loro durata; una foto ferma resta ferma. */
class AnimataTest {
    private val casa = File(System.getenv("XDG_DATA_HOME"), "animata-" + System.nanoTime()).apply { mkdirs() }

    private fun ffmpeg(vararg a: String) = ProcessBuilder(listOf("ffmpeg", "-loglevel", "error", "-y") + a).redirectErrorStream(true).start().waitFor()

    @Test fun gifAnimataHaIFotogrammi() {
        val g = File(casa, "giro.gif")
        assertEquals(0, ffmpeg("-f", "lavfi", "-i", "testsrc2=size=160x120:rate=10", "-t", "1", g.path))
        val d = DiscoPc(casa)
        val e = d.info(g.path) ?: com.the151universe.storage.CloudEntry(g.path, g.name, false, g.length(), g.lastModified(), null, g.path)
        val f = Animata.fotogrammi(d, e)
        assertNotNull(f, "una GIF animata dà i suoi fotogrammi")
        assertTrue(f.size >= 9, "10 fotogrammi in un secondo (${f.size})")
        assertTrue(f.all { it.second in 50..200 }, "durata ~100 ms ciascuno")
        assertTrue(Animata.forse("x.GIF") && Animata.forse("y.webp") && !Animata.forse("z.jpg"))
    }

    @Test fun gifFermaResta() {
        val g = File(casa, "ferma.gif")
        assertEquals(0, ffmpeg("-f", "lavfi", "-i", "color=red:size=64x64", "-frames:v", "1", g.path))
        val d = DiscoPc(casa)
        assertNull(Animata.fotogrammi(d, com.the151universe.storage.CloudEntry(g.path, g.name, false, g.length(), g.lastModified(), null, g.path)))
    }
}
