package com.the151universe.storage

import com.the151universe.storage.Livelli.Livello
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * #ph09 (una cartella di foto in Oldest: «buchi» fra le foto scattate insieme, .AAE in mezzo come file,
 * i video delle Live Photo lontani dalla loro foto). Nomi finti; ognuno di questi test era ROSSO sul codice di prima.
 */
class Ph09Test {
    private fun ms(t: String) = LocalDateTime.parse(t).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    /** .AAE (le modifiche di Foto di Apple): fuori dalla vista, dai conti e dal livello; MAI dall'elenco del drive
     *  (spostare o cancellare la cartella deve portarsele dietro). */
    @Test fun aaeFuoriDallaVistaMaNonDalDrive() {
        assertTrue(Nascosti.fuoriVista("IMG_0001.AAE")); assertTrue(Nascosti.fuoriVista("img_0001.aae"))
        assertTrue(Nascosti.fuoriVista(".nascosto"))
        assertFalse(Nascosti.fuoriVista("IMG_0001.HEIC")); assertFalse(Nascosti.fuoriVista("aae.jpg"))
        assertFalse(Nascosti.nascosto("IMG_0001.AAE"), "il drive le vede ancora: cartella mai «vuota» per sposta/cancella")
        // ordina = l'elenco che si mostra (PC e telefono): le AAE escono
        val v = listOf("IMG_0002.AAE", "IMG_0001.JPG", "IMG_0002.PNG", "IMG_0001.aae")
        assertEquals(listOf("IMG_0001.JPG", "IMG_0002.PNG"), Livelli.ordina(v, { false }, { it }, compareBy { it }))
        // il livello: 1 foto + 2 AAE era «altri file» (A–Z), è una cartella di foto
        val w = listOf("IMG_0001.JPG", "IMG_0001.AAE", "IMG_0002.AAE")
        assertEquals(Livello.FOTO, Livelli.di(w, { false }, { it.endsWith(".JPG") }, { it }))
    }

    /** Live Photo: foto e video con lo stesso nome nella stessa cartella. In ogni ordine il video sta SUBITO dopo la sua
     *  foto, anche se la sua data (o il suo nome) lo metterebbe altrove; due cartelle diverse non fanno coppia. */
    @Test fun ilVideoDellaLivePhotoStaSubitoDopoLaFoto() {
        val data = mapOf("a/IMG_0001.HEIC" to 1, "a/IMG_0002.HEIC" to 2, "a/IMG_0003.JPG" to 3, "a/img_0001.mov" to 4,
            "a/IMG_0004.MOV" to 5, "b/IMG_0003.MOV" to 0)
        val v = data.keys.toList()
        val su = Livelli.ordina(v, { false }, { it.substringAfterLast('/') }, compareBy { data[it] }, chiave = { it })
        assertEquals(listOf("b/IMG_0003.MOV", "a/IMG_0001.HEIC", "a/img_0001.mov", "a/IMG_0002.HEIC", "a/IMG_0003.JPG", "a/IMG_0004.MOV"), su)
        val giu = Livelli.ordina(v, { false }, { it.substringAfterLast('/') }, compareByDescending { data[it] }, chiave = { it })
        assertEquals(listOf("a/IMG_0004.MOV", "a/IMG_0003.JPG", "a/IMG_0002.HEIC", "a/IMG_0001.HEIC", "a/img_0001.mov", "b/IMG_0003.MOV"), giu)
        assertTrue(FotoVive.video("a/IMG_0001.MOV", setOf("a/IMG_0001.HEIC", "a/IMG_0001.MOV")))
        assertFalse(FotoVive.video("a/IMG_0004.MOV", setOf("a/IMG_0004.MOV")))
    }

    /** I «buchi»: la data letta dentro un file del cloud è solo il GIORNO (mezzogiorno), quella presa dall'orologio ha
     *  l'ora vera: nello stesso giorno le foto a mezzogiorno finto si staccavano da quelle scattate insieme. Per ORDINARE,
     *  un giorno senza ora prende l'ora dell'orologio del file se l'orologio cade nello stesso giorno. */
    @Test fun ilGiornoSenzaOraPrendeLOraDellOrologio() {
        assertEquals(ms("2024-12-29T14:11:11"), Livelli.momento(ms("2024-12-29T12:00"), ms("2024-12-29T14:11:11")), "mezzogiorno finto")
        assertEquals(ms("2024-12-29T14:11:11"), Livelli.momento(ms("2024-12-29T00:00"), ms("2024-12-29T14:11:11")), "nome senza ora")
        assertEquals(ms("2024-12-29T12:00"), Livelli.momento(ms("2024-12-29T12:00"), ms("2024-12-30T09:00")), "orologio di un altro giorno: niente")
        assertEquals(ms("2024-12-29T09:03:07"), Livelli.momento(ms("2024-12-29T09:03:07"), ms("2024-12-29T14:11:11")), "un'ora vera resta")
    }

    /** Il visore: il video della Live Photo subito dopo la foto, prima delle sue simili (come una look-alike), e detto
     *  «LIVE 1 of 2 / 2 of 2». */
    @Test fun nelVisoreLaCoppiaStaInsieme() {
        val voci = listOf("a/IMG_0001.HEIC", "a/IMG_0002.HEIC", "a/IMG_0001.MOV")
        val vic = mapOf("a/IMG_0001.HEIC" to listOf("a/IMG_0001.HEIC", "x/simile.jpg"))
        val f = Giudizio.inFila(voci, { it }, { vic[it] ?: emptyList() }, { p -> p })
        assertEquals(listOf("a/IMG_0001.HEIC", "a/IMG_0001.MOV", "x/simile.jpg", "a/IMG_0002.HEIC"), f)
        assertEquals(1 to 2, FotoVive.posto(f, 0)); assertEquals(2 to 2, FotoVive.posto(f, 1)); assertNull(FotoVive.posto(f, 3))
    }
}
