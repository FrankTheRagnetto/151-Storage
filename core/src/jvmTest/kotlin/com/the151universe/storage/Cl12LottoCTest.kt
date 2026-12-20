package com.the151universe.storage

import kotlin.test.*

/** #cl12 lotto C (decisioni di): le regole comuni nuove di PC e telefono. */
class Cl12LottoCTest {
    /** «tipi file alla buona»: UNA regola, «Word» e non «DOCX» (prima il PC diceva l'estensione, il telefono la parola). */
    @Test fun tipiAllaBuona() {
        assertEquals("Word", Tipi.tipoDetto("lettera.docx"))
        assertEquals("Excel", Tipi.tipoDetto("conti.xlsx"))
        assertEquals("PowerPoint", Tipi.tipoDetto("lezione.pptx"))
        assertEquals("PDF", Tipi.tipoDetto("a.pdf"))
        assertEquals("Photo JPG", Tipi.tipoDetto("IMG_1.jpeg"))
        assertEquals("Photo HEIC", Tipi.tipoDetto("IMG_2.HEIC"))
        assertEquals("Video MP4", Tipi.tipoDetto("b.MP4"))
        assertEquals("Audio MP3", Tipi.tipoDetto("c.mp3"))
        assertEquals("Text MD", Tipi.tipoDetto("note.md"))
        assertEquals("Archive ZIP", Tipi.tipoDetto("x.zip"))
        assertEquals("File", Tipi.tipoDetto("senzatipo"))
    }

    /** Random del telefono continua: i mucchi restano in fila; avanti = quello dopo già pescato, poi uno nuovo; indietro = quello prima. */
    @Test fun mucchiInFila() {
        MucchiRandom.svuota(); MucchiRandom.cambiaCloud("finto")
        val primo = MucchiRandom.nuovo { listOf("a", "b") }
        val secondo = MucchiRandom.nuovo { listOf("c") }
        assertEquals(0, primo); assertEquals(1, secondo)
        assertEquals(-1, MucchiRandom.nuovo { emptyList() }, "niente da pescare: nessun mucchio vuoto in fila")
        assertEquals(1, MucchiRandom.dopo(0) { true })
        assertEquals(-1, MucchiRandom.dopo(1) { true }, "finiti: se ne pesca uno nuovo")
        assertEquals(0, MucchiRandom.prima(1) { true })
        assertEquals(-1, MucchiRandom.prima(1) { it != "a" && it != "b" }, "un mucchio senza più niente da vedere si salta")
        MucchiRandom.cambiaCloud("altro")
        assertEquals(0, MucchiRandom.quanti(), "un altro cloud, altri mucchi")
        MucchiRandom.svuota()
    }
}
