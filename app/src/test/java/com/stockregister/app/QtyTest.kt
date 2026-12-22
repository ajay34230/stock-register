package com.stockregister.app

import com.stockregister.app.core.Qty
import com.stockregister.app.core.Units
import org.junit.Assert.*
import org.junit.Test

class QtyTest {
    @Test fun parsesExactly() {
        assertEquals(1_250_000L, Qty.parse("1.25"))
        assertEquals(25_000_000L, Qty.parse("२५"))
        assertEquals(500_000L, Qty.parse(".5"))
        assertEquals("2.5", Qty.format(2_500_000))
        assertEquals("100", Qty.format(100_000_000))
    }

    @Test fun rejectsBadInput() {
        listOf("", "-1", "1,5", "abc", "1e3", "NaN", "99999999999").forEach { assertNull(it, Qty.parse(it)) }
        assertNull(Qty.parse("1.5", 0))
        assertNull(Qty.parse("1.0000001"))
    }

    @Test fun convertsOnlyCompatibleUnits() {
        assertEquals(250_000L, Qty.convert(Qty.parse("250")!!, Units.factorMicro("mL", "L", null)!!))
        assertEquals(2_500_000_000L, Qty.convert(Qty.parse("2.5")!!, Units.factorMicro("kg", "g", null)!!))
        assertNull(Units.factorMicro("L", "kg", null))
        assertNull(Units.factorMicro("Packet", "kg", null))
        assertEquals(2_500_000L, Units.factorMicro("Packet", "kg", 2_500_000L))
        assertNull(Qty.convert(1L, Units.factorMicro("g", "kg", null)!!))
    }
}
