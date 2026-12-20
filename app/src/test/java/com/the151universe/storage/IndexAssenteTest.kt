package com.the151universe.storage

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * #st5a (telefono di prova 28/11: Cloud pronto in 1165 ms invece di ~200). La cloud non ha più gli indici di un altro apparecchio (`.151-index`): i
 * preferiti di un altro programma non ci sono, l'importazione non si segnava mai fatta e ogni apertura del Cloud rifaceva le
 * stesse quattro domande al cloud. Sul codice di prima «nonRibussa» conta 8 domande, «importazioneSegnata» resta aperta.
 */
class IndexAssenteTest {
    private val top: File = Files.createTempDirectory("index-assente").toFile()
    private val ctx = TestCtx(File(top, "files"))
    private var domande = 0
    private var rete = false   // true = il cloud non risponde (errore), non «non c'è»
    private val drive: CloudDrive =
        java.lang.reflect.Proxy.newProxyInstance(CloudDrive::class.java.classLoader, arrayOf(CloudDrive::class.java)) { p, m, a ->
            when (m.name) {
                "getLabel" -> "test-cloud"; "toString" -> "drive"; "hashCode" -> 1; "equals" -> p === a?.get(0)
                "readSmall" -> { domande++; if (rete) throw CloudException("rete giù") else null }
                else -> null
            }
        } as CloudDrive
    private val dir get() = File(ctx.filesDir, "index-phone")
    private fun write(name: String, text: String) = File(dir, name).apply { parentFile!!.mkdirs(); writeText(text) }

    @Before fun fixtures() {
        Index.forget(ctx)
        write("meta.json", """{"cloud":"test-cloud","builtAt":1,"scanAt":1,"base":"active","dupGroups":0}""")   // senza favsImported
        write("media-index.json", """{"version":1,"builtAt":1,"buckets":{}}""")
        write("duplicates.json", """{"version":1,"groups":[]}""")
        write("similar.json", """{"version":1,"groups":[]}""")
    }

    @After fun clean() { Index.forget(ctx); top.deleteRecursively() }

    @Test fun nonRibussa() {
        Index.load(ctx, drive)
        val prime = domande
        assertTrue("la prima volta si chiede alla Box ($prime)", prime > 0)
        assertTrue("«non c'è» resta scritto (vale anche al prossimo avvio)", CloudList.meta(ctx, drive)!!.has("favsImported"))
        Index.load(ctx, drive, force = true); Index.load(ctx, drive, force = true)
        assertEquals("già detto «non c'è»: niente domande nuove", prime, domande)
    }

    @Test fun conLaReteGiuSiRiprova() {
        rete = true
        Index.load(ctx, drive, force = true)
        val prime = domande
        Index.load(ctx, drive, force = true)
        assertTrue("un errore di rete non vale «non c'è»", domande > prime)
        assertTrue(!Index.missingOnBox(drive, "favorites"))
    }

    @Test fun importazioneSegnata() {
        Index.load(ctx, drive, force = true)
        assertTrue(Index.missingOnBox(drive, "favorites"))
        val scan = CloudList.Scan("active", emptyList(), true, 1L)
        CloudList.importMachineFavorites(ctx, drive, scan, emptyList(), none = Index.missingOnBox(drive, "favorites"))
        assertTrue("segnata fatta, con zero preferiti", CloudList.meta(ctx, drive)!!.has("favsImported"))
        assertEquals(0, CloudList.meta(ctx, drive)!!.getInt("favsKept"))
    }

    @Test fun reteGiuNonSegna() {
        rete = true
        Index.load(ctx, drive, force = true)
        val scan = CloudList.Scan("active", emptyList(), true, 1L)
        CloudList.importMachineFavorites(ctx, drive, scan, emptyList(), none = Index.missingOnBox(drive, "favorites"))
        assertTrue("con la rete giù i preferiti restano da prendere", !CloudList.meta(ctx, drive)!!.has("favsImported"))
    }
}
