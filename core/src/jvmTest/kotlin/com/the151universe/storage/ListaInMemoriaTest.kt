package com.the151universe.storage

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * #cs13 giro 2: una cartella mai aperta guarda la lista di tutto il cloud solo se è già in memoria
 * ([CloudList.kidsInMemoria]); leggerla (24 MB, 2,3 s sul telefono di prova) non deve mai stare davanti alla rete.
 */
class ListaInMemoriaTest {
    @Test fun soloSeGiaLetta() {
        val casa = Files.createTempDirectory("cs13-lista").toFile()
        try {
            val ctx = CasaDati(casa)
            CloudList.forget(ctx)
            val f = CloudList.listFile(ctx).apply { parentFile.mkdirs() }
            f.bufferedWriter().use { w -> ListFile.row(w, "Foto", "a.jpg", false, 10, 1000); ListFile.row(w, "Foto", "b.jpg", false, 20, 2000) }
            assertNull(CloudList.kidsInMemoria(ctx), "non ancora letta: niente, e nessuna lettura")
            assertEquals(2, CloudList.kids(ctx)?.get("Foto")?.size)
            assertNotNull(CloudList.kidsInMemoria(ctx), "letta: subito dalla memoria")
            f.appendText(""); f.setLastModified(f.lastModified() + 5000)
            assertNull(CloudList.kidsInMemoria(ctx), "file cambiato: la copia in memoria non vale più")
        } finally { CloudList.forget(CasaDati(casa)); casa.deleteRecursively() }
    }
}
