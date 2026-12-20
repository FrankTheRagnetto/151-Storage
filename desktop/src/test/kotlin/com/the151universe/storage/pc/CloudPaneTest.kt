package com.the151universe.storage.pc

import com.the151universe.storage.CloudEntry
import com.the151universe.storage.Tipi
import kotlin.test.Test
import kotlin.test.assertEquals

/** Ordine, conteggio e misure come il telefono. Voci finte, nessun cloud. */
class CloudPaneTest {
    private fun v(n: String, dir: Boolean = false, size: Long = 0, t: Long = 0) = CloudEntry("/$n", n, dir, size, t, null, n)

    @Test fun cartellePrimaPoiOrdine() {
        val l = listOf(v("b.jpg", size = 5, t = 3), v("Zeta", true, t = 1), v("a.jpg", size = 9, t = 1), v("alfa", true, t = 9))
        assertEquals(listOf("alfa", "Zeta", "a.jpg", "b.jpg"), ordina(l, Ordine.AZ).map { it.name })
        assertEquals(listOf("alfa", "Zeta", "b.jpg", "a.jpg"), ordina(l, Ordine.Newest).map { it.name })
        // le cartelle sempre A–Z (gli anni in fila), l'ordine scelto vale per i file
        assertEquals(listOf("alfa", "Zeta", "a.jpg", "b.jpg"), ordina(l, Ordine.Oldest).map { it.name })
        assertEquals(listOf("a.jpg", "b.jpg"), ordina(l, Ordine.Largest).filter { !it.isDir }.map { it.name })
    }

    /** Newest/Oldest = la data MOSTRATA (LeggeData: nome, cartella…), mai il solo orologio del file.
     *  Il caso vero dell'utente (Camera/2024/12 2024): foto esportate da OneDrive il 14/12 col giorno di scatto 9/12 nel NOME
     *  finivano fra quelle del 14; sul codice vecchio (ordine per mtime) questo test è rosso. */
    @Test fun newestOldestSeguonoLaLeggeDellaData() {
        fun ms(g: String) = java.time.LocalDateTime.parse(g).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        fun f(n: String, t: String) = CloudEntry("/12 2024/$n", n, false, 1, ms(t), null, "Camera/2024/12 2024/$n")
        val l = listOf(
            f("IMG_4428.MOV", "2024-12-09T10:18:37"),              // orologio giusto: 9/12
            f("20241209_190908248_iOS.heic", "2024-12-14T19:18:58"), // scattata il 9/12 (nome), caricata il 14/12
            f("KGNB2012.MP4", "2024-12-14T16:42:41"))               // orologio giusto: 14/12
        assertEquals(listOf("IMG_4428.MOV", "20241209_190908248_iOS.heic", "KGNB2012.MP4"),
            ordina(l, Ordine.Oldest).map { it.name })
        assertEquals(listOf("KGNB2012.MP4", "20241209_190908248_iOS.heic", "IMG_4428.MOV"),
            ordina(l, Ordine.Newest).map { it.name })
    }

    /** anche la data IN RIGA segue la legge (prima: registro ?: orologio → la stessa foto diceva 14/12 in
     *  elenco e 9/12 nel visore). Rosso sul codice vecchio. */
    @Test fun dataInRigaSegueLaLegge() {
        val e = CloudEntry("w1", "20241209_190908248_iOS.heic", false, 1,
            java.time.LocalDateTime.parse("2024-12-14T19:18:58").atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli(),
            null, "Camera/2024/12 2024/20241209_190908248_iOS.heic")
        val g = java.util.Calendar.getInstance().apply { timeInMillis = DateVive.mostrata(e) }
        assertEquals(listOf(2024, 11, 9), listOf(g.get(java.util.Calendar.YEAR), g.get(java.util.Calendar.MONTH), g.get(java.util.Calendar.DAY_OF_MONTH)))
    }

    /** una foto del CLOUD (ref «/…» come quelli di SftpDrive, percorso relativo) usa la data letta dentro, con
     *  l'ora; prima passava per «file del PC» e valeva l'orologio (caricata il 14/12 → 14/12 in riga e in Oldest). */
    @Test fun fotoDelCloudConLaDataDentro() {
        fun ms(g: String) = java.time.LocalDateTime.parse(g).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        val p = "sj8zpc/12 2024/IMG_0001.HEIC"
        com.the151universe.storage.CloudList.notaDentro(Lista.casa, p, 7, "2024-12-09T20:09:30")
        val e = CloudEntry(com.the151universe.storage.WebDav.encPath(p).trimEnd('/'), "IMG_0001.HEIC", false, 7, ms("2024-12-14T18:00:00"), null, p)
        assertEquals(ms("2024-12-09T20:09:30"), DateVive.mostrata(e))
        val altra = CloudEntry("/sj8zpc/12%202024/IMG_0002.HEIC", "IMG_0002.HEIC", false, 7, ms("2024-12-09T21:00:00"), null, "sj8zpc/12 2024/IMG_0002.HEIC")
        assertEquals(listOf("IMG_0001.HEIC", "IMG_0002.HEIC"), ordina(listOf(altra, e), Ordine.Oldest).map { it.name })
    }

    @Test fun tipoEScelteComeIlTelefono() {
        val l = listOf(v("b.pdf"), v("a.txt"), v("Dir", true), v("c.jpg"), v("a.pdf"))
        assertEquals(listOf("Dir", "c.jpg", "a.pdf", "b.pdf", "a.txt"), ordina(l, Ordine.Type).map { it.name })
        assertEquals(listOf(Ordine.Newest, Ordine.Oldest, Ordine.Largest), Ordine.scelte(media = true))   // in Media niente A–Z né tipo
        assertEquals(listOf("NEWEST", "OLDEST", "A–Z", "LARGEST", "TYPE"), Ordine.scelte(media = false).map { it.nome })
    }

    @Test fun vistaRicordataPerPosto() {
        Casa.salvaVista("prova-media", "Largest", 0); Casa.salvaVista("prova-cloud", "Type", 220)
        assertEquals("Largest" to 0, Casa.vista("prova-media"))
        assertEquals("Type" to 220, Casa.vista("prova-cloud"))
        assertEquals(null to null, Casa.vista("mai-visto"))
    }

    @Test fun conteggio() {
        assertEquals("8 folders", conta(List(8) { v("d$it", true) }))
        assertEquals("33 files", conta(List(33) { v("f$it") }))
        assertEquals("1 folder · 1 file", conta(listOf(v("d", true), v("f"))))
        assertEquals("0 files", conta(emptyList()))
        // Favourites e Trash in cima non contano (il telefono dice «8 folders» con 8 cartelle vere)
        assertEquals("2 folders", conta(listOf(CloudEntry("v:favs", "Favourites", true, 1, 0, null, ""), CloudEntry("v:trash", "Trash", true, 0, 0, null, ""), v("a", true), v("b", true))))
    }

    @Test fun misure() {
        assertEquals("2 MiB", misura(2L * 1048576))
        assertEquals("2.2 MiB", misura((2.2 * 1048576).toLong()))
        assertEquals("512 B", misura(512))
    }

    @Test fun tipiComeIlTelefono() {
        assertEquals("M4A", Tipi.badgeText("Diet Man.m4a"))
        assertEquals("JPG", Tipi.badgeText("x.jpeg"))
        assertEquals(true, Tipi.isMedia("IMG_1.JPG")); assertEquals(true, Tipi.isMedia("v.mov"))
        assertEquals(false, Tipi.isMedia("a.svg")); assertEquals(false, Tipi.isMedia("a.m4a"))
    }
}
