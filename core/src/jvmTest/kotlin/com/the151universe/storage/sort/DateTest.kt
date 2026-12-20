package com.the151universe.storage.sort

import java.io.File
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Le date del Sorter rimaste vive: dal nome, dalla scatola `mvhd`, le date scelte dei lavori a metà raccolte nel registro. */
class DateTest {
    private fun ms(y: Int, mo: Int, d: Int, h: Int = 0, mi: Int = 0, s: Int = 0) = LocalDateTime.of(y, mo, d, h, mi, s).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    @Test fun dalNome() {
        assertEquals(ms(2022, 7, 1, 19, 44, 31) to true, Date.nome("IMG_20220701_194431.jpg"))
        assertEquals(ms(2020, 1, 1) to false, Date.nome("20200101_report.jpg"))
        assertEquals(LocalDateTime.of(2024, 5, 25, 23, 10, 0).toInstant(ZoneOffset.UTC).toEpochMilli() to true, Date.nome("20240525_231000123_iOS.heic"))
        assertNull(Date.nome("20261399_x.jpg"), "numeri che non sono una data")
        assertNull(Date.nome("foto.jpg"))
    }

    @Test fun mvhdDiUnVideoVero() {
        val f = File(System.getProperty("casa.prove"), "v.mp4"); f.parentFile.mkdirs()
        val p = ProcessBuilder("ffmpeg", "-loglevel", "error", "-y", "-f", "lavfi", "-i", "testsrc=size=64x64:rate=5", "-t", "1",
            "-metadata", "creation_time=2021-03-04T05:06:07Z", f.path).start()
        assertEquals(0, p.waitFor())
        assertEquals(LocalDateTime.of(2021, 3, 4, 5, 6, 7).toInstant(ZoneOffset.UTC).toEpochMilli(), Date.video(f))
        assertEquals(1.0, Date.mvhd(f)!!.second!!, 0.05)
    }

    private fun cartella(): File {
        val m = File(System.getProperty("casa.prove"), "date-" + System.nanoTime()); m.mkdirs()
        File(m, "20200101_report.jpg").writeText("r")
        return m
    }

    @Test fun raccolteDaiLavoriAMetaPrimaDellaPulizia() {
        val m = cartella()
        File(m, Smista.STATO).writeText("""{"versione":1,"date_scelte":{"20200101_report.jpg":${ms(2022, 8, 20, 10) / 1000.0}}}""")
        // l'elenco dei lavori come lo scrive il Sorter Python (`lavori.json`)
        val l = Lavori(File(m.parentFile, "lavori-" + System.nanoTime() + ".json").apply { writeText("""[{"cartella": "${m.path}", "evento": "", "quando": 1.0}]""") })
        val reg = com.the151universe.storage.RegistroDate(File(m.parentFile, "reg-" + System.nanoTime()).apply { mkdirs() })
        assertEquals(1, l.raccogliDate(reg)); assertEquals(0, l.raccogliDate(reg), "una volta")
        assertEquals(ms(2022, 8, 20, 10), reg.data(com.the151universe.storage.LeggeData.chiaveDi(File(m, "20200101_report.jpg"))))
    }
}
