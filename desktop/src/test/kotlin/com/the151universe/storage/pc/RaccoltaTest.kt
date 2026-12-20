package com.the151universe.storage.pc

import com.the151universe.storage.CloudEntry
import java.util.Calendar
import kotlin.test.Test
import kotlin.test.assertEquals

/** Media e Docs del PC: mesi dal più nuovo, album = cartella (Media) o tipo (Docs), i nascosti fuori da «All». */
class RaccoltaTest {
    private fun t(y: Int, m: Int) = Calendar.getInstance().apply { clear(); set(y, m - 1, 10, 12, 0) }.timeInMillis
    private fun f(p: String, time: Long) = CloudEntry(p, p.substringAfterLast('/'), false, 10, time, null, p) to time

    @Test fun mesiAlbumNascosti() {
        val r = Raccolta("media")
        val tutto = listOf(f("/c/Viaggi/a.jpg", t(2026, 11)), f("/c/Viaggi/b.jpg", t(2025, 3)), f("/c/Sprite/s.png", t(2026, 11)))
        val v = r.voci(tutto, "", Ordine.Newest)
        assertEquals(listOf("NOVEMBER 2026", "a.jpg", "s.png", "MARCH 2025", "b.jpg"), v.map { it.name })
        assertEquals(listOf("/c/Viaggi" to 2, "/c/Sprite" to 1), r.album(tutto))
        Sorgenti.nascondi("media", "/c/Sprite", true)
        try {
            assertEquals(listOf("a.jpg", "b.jpg"), r.voci(tutto, "", Ordine.Newest).filter { !Speciali.eTitolo(it) }.map { it.name })
            assertEquals(listOf("s.png"), r.voci(tutto, "/c/Sprite", Ordine.Newest).filter { !Speciali.eTitolo(it) }.map { it.name }, "un album nascosto si apre ancora")
        } finally { Sorgenti.nascondi("media", "/c/Sprite", false) }
    }

    @Test fun preferiteETipo() {
        val r = Raccolta("docs")
        val tutto = listOf(f("/c/b.pdf", t(2026, 1)), f("/c/a.txt", t(2026, 2)), f("/c/a.pdf", t(2026, 3)))
        assertEquals(listOf("a.pdf", "b.pdf", "a.txt"), r.voci(tutto, "", Ordine.Type).map { it.name })
        // l'album Favourites del telefono: solo le voci con la stella, coi loro mesi
        assertEquals(listOf("a.txt"), r.voci(tutto, Raccolta.PREFERITI, Ordine.Newest) { it.name == "a.txt" }.filter { !Speciali.eTitolo(it) }.map { it.name })
    }

    @Test fun recentiComeIDocsDelTelefono() {
        val r = Raccolta("docs")
        val tutto = listOf(f("/c/a.pdf", t(2026, 1)), f("/c/b.txt", t(2026, 2)), f("/c/c.docx", t(2026, 3)))
        Recenti.svuota(); Recenti.aperto("/c/a.pdf"); Recenti.aperto("/c/c.docx"); Recenti.aperto("/c/a.pdf"); Recenti.aperto("/c/sparito.pdf")
        assertEquals(listOf("a.pdf", "c.docx"), r.voci(tutto, Raccolta.RECENTI, Ordine.Newest).map { it.name }, "il più recente prima, senza doppioni né file spariti")
        Recenti.togli(listOf("/c/a.pdf")); assertEquals(listOf("c.docx"), r.voci(tutto, Raccolta.RECENTI, Ordine.Newest).map { it.name })
        Recenti.svuota(); assertEquals(emptyList(), r.voci(tutto, Raccolta.RECENTI, Ordine.Newest))
    }

    @Test fun docsPerTipo() {
        val r = Raccolta("docs")
        assertEquals("PDF", r.nomeAlbum(r.albumDi(f("/c/x.pdf", 0).first)))
        assertEquals("Word", r.nomeAlbum(r.albumDi(f("/c/x.docx", 0).first)))
    }
}
