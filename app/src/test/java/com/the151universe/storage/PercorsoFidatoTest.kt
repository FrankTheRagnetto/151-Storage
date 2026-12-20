package com.the151universe.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** il visualizzatore crede a EXTRA_PATH solo se coincide col percorso dietro l'uri del nostro FileProvider. */
class PercorsoFidatoTest {
    private val p = "/storage/emulated/0/Documents/nota.md"

    @Test fun libreriaDellaAppValida() {
        assertEquals(p, percorsoFidato(p, p)) // MainActivity: uri del nostro FileProvider + lo stesso percorso
    }

    @Test fun appEsternaNonDecide() {
        assertNull(percorsoFidato(null, p)) // uri di un'altra app (content://altro/…): Storage.ownPath = null
        assertNull(percorsoFidato("/storage/emulated/0/Download/innocuo.txt", p)) // il file mostrato è un altro
        assertNull(percorsoFidato(p, null)) // nessun percorso dato: si lavora sull'uri
        assertNull(percorsoFidato(p, "/storage/emulated/0/Documents/../DCIM/foto.jpg"))
    }
}
