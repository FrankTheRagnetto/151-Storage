package com.the151universe.storage

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * il telefono scrive misure e date con la regola del PC (core [Scritte]). Rosso sul vecchio: «1.5 kB» (base
 * 1000) e «7 Sept 2026» (Locale.UK) dove il PC dice «1 KB» e «7 Sep 2026».
 */
class MisureDateTest {
    @Test fun misureComeIlPc() {
        assertEquals("1 KiB", Sizes.short(1500))
        assertEquals("1.4 MiB", Sizes.short(1_500_000))
        assertEquals("1.2 GiB", Sizes.short((1.2 * 1073741824).toLong()))
        assertEquals("", Sizes.short(-1))
    }

    @Test fun dateComeIlPc() {
        val t = java.util.Calendar.getInstance().apply { clear(); set(2026, 8, 7, 14, 32) }.timeInMillis
        assertEquals("7 Sep 2026", Dates.short(t))
        assertEquals("7 Sep 2026, 14:32", Dates.withTime(t))
    }
}
