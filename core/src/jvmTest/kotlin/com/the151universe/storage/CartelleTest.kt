package com.the151universe.storage

import kotlin.test.Test
import kotlin.test.assertEquals

/** il Move unico — cercare una cartella e spostare in più cartelle (copie + l'originale nell'ultima). */
class CartelleTest {
    @Test fun piuCartelleCopieEPoiLOriginale() {
        // una sola cartella: come prima, un Move
        assertEquals(listOf("A" to false), Cartelle.piano(listOf("A"), copia = false))
        // tre: copia in A e B, l'originale va in C; le copie PRIMA dello spostamento
        assertEquals(listOf("A" to true, "B" to true, "C" to false), Cartelle.piano(listOf("A", "B", "C"), copia = false))
        // «Copy to» in più cartelle: copie in tutte, l'originale resta
        assertEquals(listOf("A" to true, "B" to true), Cartelle.piano(listOf("A", "B"), copia = true))
        // la stessa cartella scelta due volte non fa due copie
        assertEquals(listOf("A" to true, "B" to false), Cartelle.piano(listOf("A", "B", "A"), copia = false))
        assertEquals(emptyList(), Cartelle.piano(emptyList(), copia = false))
    }

    @Test fun cercaUnaCartellaPerNome() {
        val tutte = listOf("Foto/Vacanze 2024", "Foto/2024", "Lavoro/vacanze", "Vacanze", "Documenti/Varie", "Foto/Vacanze 2024/Mare")
        // il nome uguale prima, poi chi comincia così, poi il resto; il nome, non il percorso
        assertEquals(listOf("Vacanze", "Lavoro/vacanze", "Foto/Vacanze 2024"), Cartelle.filtra(tutte, "vacanze"))
        // tutte le parole, in qualunque ordine
        assertEquals(listOf("Foto/Vacanze 2024"), Cartelle.filtra(tutte, "2024 vac"))
        // «Foto» è solo nel percorso di «Foto/2024»: non conta
        assertEquals(emptyList(), Cartelle.filtra(tutte, "foto"))
        assertEquals(emptyList(), Cartelle.filtra(tutte, "   "))
        // percorsi del telefono con la «/» finale
        assertEquals(listOf("/sdcard/DCIM/"), Cartelle.filtra(listOf("/sdcard/DCIM/", "/sdcard/Music/"), "dc"))
    }

    /** Un cloud finto fatto di sole cartelle: percorso → sottocartelle. */
    private fun dirs(tree: Map<String, List<String>>): CloudDrive =
        java.lang.reflect.Proxy.newProxyInstance(CloudDrive::class.java.classLoader, arrayOf(CloudDrive::class.java)) { _, m, a ->
            when (m.name) {
                "getRootRef" -> "/"
                "resolveDir" -> (a[0] as String).trim('/').let { if (it.isEmpty() || it in tree) "/$it/" else null }
                "list" -> { val p = (a[1] as String).trim('/'); (tree[p] ?: emptyList()).map { n -> val f = if (p.isEmpty()) n else "$p/$n"; CloudEntry("/$f/", n, true, -1, 0, null, f) } }
                else -> null
            }
        } as CloudDrive

    // senza la lista di tutto il cloud: si cammina tutto, le nascoste fuori, e la ricerca trova anche quelle in fondo
    @Test fun senzaListaSiCamminaTuttoIlCloud() {
        val casa = CasaDati(kotlin.io.path.createTempDirectory("cartelle").toFile())
        Index.forget(casa) // nessuna lista di tutto il cloud
        val d = dirs(mapOf("" to listOf("Foto", ".trash", "Scuola"), "Foto" to listOf("2024"), "Foto/2024" to listOf("Mare"), ".trash" to listOf("x"), "Scuola" to emptyList()))
        var ultimo = emptyList<String>()
        Cartelle.delCloud(casa, d, { false }) { ultimo = it }
        assertEquals(setOf("Foto", "Scuola", "Foto/2024", "Foto/2024/Mare"), ultimo.toSet())
        assertEquals(listOf("Foto/2024/Mare"), Cartelle.filtra(ultimo, "mare"))
    }
}
