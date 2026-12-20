package com.the151universe.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Storage proposto da Android per ogni file che sa aprire («Apri con», e «Sempre» al posto del
 * selettore). Si legge il manifest VERO (src/main/AndroidManifest.xml) e si controlla che ogni foto della tabella
 * [Apri] arrivi a MediaActivity, che i file senza tipo arrivino al Viewer, che nessun tipo sia di due porte insieme
 * (Storage due volte nella scelta) e che nessun permesso sia stato aggiunto.
 */
class ApriTest {
    private class Filtro(val actions: Set<String>, val categories: Set<String>, val schemes: Set<String>, val types: Set<String>, val priority: Int)

    private val manifest: Element by lazy {
        val f = listOf(File("src/main/AndroidManifest.xml"), File("app/src/main/AndroidManifest.xml")).first { it.exists() }
        DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(f).documentElement
    }

    private fun Element.figli(tag: String): List<Element> {
        val l = getElementsByTagName(tag)
        return (0 until l.length).map { l.item(it) as Element }
    }

    private fun filtriView(activity: String): List<Filtro> {
        val a = manifest.figli("activity").single { it.getAttribute("android:name") == activity }
        assertEquals("$activity deve essere esportata", "true", a.getAttribute("android:exported"))
        return a.figli("intent-filter").map { f ->
            val data = f.figli("data")
            Filtro(
                f.figli("action").map { it.getAttribute("android:name") }.toSet(),
                f.figli("category").map { it.getAttribute("android:name") }.toSet(),
                data.map { it.getAttribute("android:scheme") }.filter { it.isNotEmpty() }.toSet(),
                data.map { it.getAttribute("android:mimeType") }.filter { it.isNotEmpty() }.toSet(),
                f.getAttribute("android:priority").ifEmpty { "0" }.toInt(),
            )
        }.filter { "android.intent.action.VIEW" in it.actions }
    }

    private fun copre(filtro: String, tipo: String) =
        filtro == tipo || filtro == "*/*" || (filtro.endsWith("/*") && tipo.substringBefore('/') == filtro.substringBefore('/'))

    @Test fun ogniFotoDellaTabellaArrivaAlVisoreDelleFoto() {
        val media = filtriView(".MediaActivity").flatMap { it.types }.toSet()
        val mancano = Apri.FOTO_MIME.filter { it !in media }
        assertTrue("MediaActivity non dichiara: $mancano", mancano.isEmpty())
        assertTrue("video/* deve restare", "video/*" in media)
        // e niente image/* largo: SVG, TIFF, PSD sono documenti del Viewer
        assertTrue("image/* su MediaActivity ruberebbe SVG/TIFF/PSD al Viewer", "image/*" !in media)
    }

    @Test fun ogniEstensioneFotoHaUnTipoDichiarato() {
        for ((ext, mime) in Apri.FOTO_EXT) assertTrue("$ext → $mime manca in FOTO_MIME", mime in Apri.FOTO_MIME)
        for (ext in listOf("avif", "jxl", "cr3", "dng", "nef", "arw", "AVIF")) assertTrue("$ext senza tipo", Tipi.FOTO_EXT[ext.lowercase(java.util.Locale.ROOT)] != null)
    }

    @Test fun nessunTipoDiDuePorte() {
        val media = filtriView(".MediaActivity").flatMap { it.types }
        val viewer = filtriView(".ViewerActivity").flatMap { it.types }
        val doppi = media.filter { m -> viewer.any { v -> copre(v, m) || copre(m, v) } }
        assertTrue("dichiarati sia da MediaActivity sia da ViewerActivity (Storage due volte nella scelta): $doppi", doppi.isEmpty())
    }

    @Test fun iFileSenzaTipoArrivanoAlViewer() {
        val senzaTipo = filtriView(".ViewerActivity").filter { it.types.isEmpty() }
        assertEquals("un solo filtro VIEW senza mimeType sul Viewer", 1, senzaTipo.size)
        val f = senzaTipo.single()
        assertEquals(setOf("content", "file"), f.schemes)
        assertTrue("senza DEFAULT Android non lo propone", "android.intent.category.DEFAULT" in f.categories)
        assertEquals("a priorità 0, come gli altri (priorità diverse = niente scelta)", 0, f.priority)
    }

    @Test fun ogniFiltroViewSiApreDaAltreApp() {
        for (a in listOf(".MediaActivity", ".ViewerActivity")) for (f in filtriView(a)) {
            assertTrue("$a: filtro VIEW senza DEFAULT", "android.intent.category.DEFAULT" in f.categories)
            assertEquals("$a: filtro VIEW senza content+file", setOf("content", "file"), f.schemes)
        }
    }

    @Test fun nessunPermessoNuovo() {
        val permessi = manifest.figli("uses-permission").filter { it.getAttribute("tools:node") != "remove" }
            .map { it.getAttribute("android:name") }.toSet()
        assertEquals(setOf(
            "android.permission.INTERNET", "android.permission.FOREGROUND_SERVICE", "android.permission.FOREGROUND_SERVICE_DATA_SYNC",
            "android.permission.POST_NOTIFICATIONS", "android.permission.WAKE_LOCK", "android.permission.RECEIVE_BOOT_COMPLETED",
            "android.permission.ACCESS_NETWORK_STATE", "android.permission.MANAGE_EXTERNAL_STORAGE",
            "android.permission.READ_EXTERNAL_STORAGE", "android.permission.WRITE_EXTERNAL_STORAGE",
        ), permessi)
    }
}
