package com.the151universe.storage

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * #ph09 «tutta la libreria»: ogni foto e video dal più nuovo; dove la lista non ha la data vale il mese della
 * cartella; nello stesso giorno l'ora del nome; la foto prima del suo video (Live Photo insieme). Lista anonima fatta qui. Sul codice di prima: non c'è.
 */
class LibreriaTest {
    private val top: File = Files.createTempDirectory("libreria-test").toFile()
    private val ctx = TestCtx(File(top, "files"))
    private val dir get() = File(ctx.filesDir, "index-phone")
    private fun w(name: String, text: String) = File(dir, name).apply { parentFile!!.mkdirs(); writeText(text) }
    private fun i(p: String, d: String, video: Boolean = false, t: Long = 0L) =
        """{"path":"$p","name":"${p.substringAfterLast('/')}","kind":"${if (video) "video" else "image"}","capturedDate":"$d","year":"${d.take(4)}"${if (t > 0) ",\"t\":$t" else ""}}"""
    private fun ms(s: String) = java.time.LocalDateTime.parse(s).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()

    @Before fun fixtures() {
        Index.forget(ctx)
        w("meta.json", """{"cloud":"test-cloud","builtAt":1,"scanAt":1,"base":"active","favsImported":1,"dupGroups":0}""")
        w("similar.json", """{"version":1,"groups":[]}""")
        w("media-index.json", """{"version":1,"builtAt":1,"buckets":{
            "03-15":[${i("F/2020/a.jpg", "2020-03-15")},${i("F/2020/Screenshot_20200315_080000.png", "2020-03-15")},${i("F/2020/20200315_210000.jpg", "2020-03-15")}],
            "12-09":[${i("F/12 2024/IMG_2.MOV", "2024-12-09", true)},${i("F/12 2024/IMG_2.HEIC", "2024-12-09")}],
            "12-10":[${i("F/12 2024/IMG_7.HEIC", "2024-12-10", t = ms("2024-12-10T09:00:00"))},${i("F/12 2024/IMG_3.HEIC", "2024-12-10", t = ms("2024-12-10T21:00:00"))}],
            "":[${i("F/11 2023/senza.jpg", "")}]
        }}""")
    }
    @After fun clean() { Index.forget(ctx); top.deleteRecursively() }

    @Test fun dallaPiuNuovaColMeseDellaCartella() {
        Index.load(ctx, testDrive(), force = true)
        val l = Index.libreria()
        assertEquals(listOf("F/12 2024/IMG_3.HEIC", "F/12 2024/IMG_7.HEIC", "F/12 2024/IMG_2.HEIC", "F/12 2024/IMG_2.MOV", "F/11 2023/senza.jpg", "F/2020/20200315_210000.jpg", "F/2020/Screenshot_20200315_080000.png", "F/2020/a.jpg"), l.map { it.path })
        assertEquals("2023-11-01", l[4].date) // senza data: il mese della cartella «11 2023»
    }

    /** Whole library anche dalla più vecchia; nello stesso giorno il momento vero ([Index.Item.t]),
     *  non il nome (IMG_7 alle 9, IMG_3 alle 21). Sul codice di prima: libreria senza ordine e senza «t». */
    @Test fun ancheDallaPiuVecchiaColMomentoVero() {
        Index.load(ctx, testDrive(), force = true)
        val l = Index.libreria(vecchie = true).map { it.path }
        assertEquals(listOf("F/2020/a.jpg", "F/2020/Screenshot_20200315_080000.png", "F/2020/20200315_210000.jpg", "F/11 2023/senza.jpg",
            "F/12 2024/IMG_2.HEIC", "F/12 2024/IMG_2.MOV", "F/12 2024/IMG_7.HEIC", "F/12 2024/IMG_3.HEIC"), l)
        assertEquals(listOf("F/12 2024/IMG_7.HEIC", "F/12 2024/IMG_3.HEIC"), Index.onThisDay("12-10").single().second.map { it.path })
        assertEquals(listOf(Order.NEWEST, Order.OLDEST), Order.choices("cloud/all").toList())
    }
}
