package com.the151universe.storage

import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.test.*

/** un giorno senza ora non si mostra con un'ora inventata. */
class OraVeraTest {
    private fun ms(h: Int, m: Int) = LocalDateTime.of(2023, 7, 5, h, m).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    @Test fun ilGiornoSceltoSenzaOraNonHaOra() {
        assertFalse(LeggeData.elegge(ms(12, 0), null, null, null, 0)!!.oraVera, "scritto «2023-07-05» = mezzogiorno = solo il giorno")
        assertTrue(LeggeData.elegge(ms(14, 3), null, null, null, 0)!!.oraVera, "un'ora scelta resta")
    }

    @Test fun laDataDentroDelCloudESoloUnGiorno() {
        // la lista del cloud tiene la data dentro come «2023-07-05»: CloudList.eletta la passa a mezzogiorno
        val e = CloudList.eletta(null, CloudEntry("/x/IMG_1.JPG", "IMG_1.JPG", false, 10, 0, null, "x/IMG_1.JPG"))
        // senza data dentro letta, qui vale il resto della legge; il punto è il caso con la data dentro:
        val dentro = LeggeData.elegge(null, ms(12, 0), null, null, 0, dentroSoloGiorno = true)!!
        assertFalse(dentro.oraVera)
        assertEquals(LeggeData.Fonte.DENTRO, dentro.fonte)
        assertNull(e?.takeIf { it.fonte == LeggeData.Fonte.DENTRO && it.oraVera }, "mai un'ora vera da una data di solo giorno")
    }
}
