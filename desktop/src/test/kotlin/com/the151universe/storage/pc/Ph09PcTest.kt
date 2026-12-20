package com.the151universe.storage.pc

import com.the151universe.storage.CloudEntry
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * #ph09 sul PC (una cartella di foto in Oldest): .AAE in mezzo come file, il video della Live Photo lontano
 * dalla sua foto, e i «buchi» di un giorno senza ora. Nomi finti, file del PC (niente cloud). Rosso sul codice di prima.
 */
class Ph09PcTest {
    private fun ms(t: String) = java.time.LocalDateTime.parse(t).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
    private fun f(n: String, t: String, dir: String = "12 2024") = CloudEntry("/tmp/ph09/$dir/$n", n, false, 1, ms(t), null, "/tmp/ph09/$dir/$n")

    @Test fun oldestNewestConLivePhotoSenzaAaeESenzaBuchi() {
        val l = listOf(
            f("IMG_0001.JPG", "2024-12-29T10:00:00"),
            f("IMG_0002.JPG", "2024-12-29T10:00:30"),
            f("IMG_0001.MOV", "2024-12-29T10:01:00"),      // il video scritto dopo: prima finiva dopo IMG_0002
            f("IMG_0001.AAE", "2024-12-29T10:00:05"),      // le modifiche di Foto: mai in vista
            f("VID-20241229-WA0001.mp4", "2024-12-29T15:00:00"), // giorno nel nome SENZA ora: prima stava a mezzanotte, in testa
            f("IMG_0003.JPG", "2024-12-29T14:00:00"))
        assertEquals(listOf("IMG_0001.JPG", "IMG_0001.MOV", "IMG_0002.JPG", "IMG_0003.JPG", "VID-20241229-WA0001.mp4"),
            ordina(l, Ordine.Oldest).map { it.name })
        assertEquals(listOf("VID-20241229-WA0001.mp4", "IMG_0003.JPG", "IMG_0002.JPG", "IMG_0001.JPG", "IMG_0001.MOV"),
            ordina(l, Ordine.Newest).map { it.name })
        // stesso nome in un'altra cartella: niente coppia (le viste che mescolano cartelle)
        val m = listOf(f("IMG_0009.JPG", "2024-12-29T10:00:00"), f("IMG_0008.JPG", "2024-12-29T11:00:00"), f("IMG_0009.MOV", "2024-12-29T12:00:00", "12 2024 - altra"))
        assertEquals(listOf("IMG_0009.JPG", "IMG_0008.JPG", "IMG_0009.MOV"), ordina(m, Ordine.Oldest).map { it.name })
    }
}
