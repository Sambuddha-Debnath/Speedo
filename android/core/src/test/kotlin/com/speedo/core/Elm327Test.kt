package com.speedo.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Elm327Test {
    @Test fun rpmWithSpaces() = assertEquals(1726.0, Elm327.decode(Elm327.RPM, "41 0C 1A F8 \r\r>")!!, 0.01)
    @Test fun rpmNoSpacesAfterSearching() = assertEquals(1726.0, Elm327.decode(Elm327.RPM, "SEARCHING...\r410C1AF8\r\r>")!!, 0.01)
    @Test fun speed() = assertEquals(52.0, Elm327.decode(Elm327.SPEED, "410D34")!!, 0.0)
    @Test fun coolant() = assertEquals(90.0, Elm327.decode(Elm327.COOLANT, "41 05 82")!!, 0.0)
    @Test fun noData() {
        assertNull(Elm327.decode(Elm327.RPM, "NO DATA\r\r>"))
        assertTrue(Elm327.isError("NO DATA\r>"))
        assertTrue(!Elm327.isError("410C1AF8"))
    }
    @Test fun twoEcusTakesFirst() = assertEquals(52.0, Elm327.decode(Elm327.SPEED, "7E8 03 41 0D 34\r7E9 03 41 0D 35")!!, 0.0)
    @Test fun voltage() = assertEquals(12.6, Elm327.voltage("12.6V\r>")!!, 0.0)
    @Test fun supportedPids() {
        // BE 1F A8 13: the classic example bitmap.
        val s = Elm327.supported("41 00 BE 1F A8 13", 0x00)
        assertTrue(0x01 in s && 0x0C in s && 0x0D in s && 0x05 in s && 0x20 in s)
        assertTrue(0x02 !in s)
    }
    @Test fun troubleCodesCan() = assertEquals(listOf("P0133", "C0300"), Elm327.troubleCodes("43 02 01 33 43 00", can = true))
    @Test fun troubleCodesNone() = assertEquals(emptyList<String>(), Elm327.troubleCodes("43 00", can = true))
    @Test fun vinMultiFrame() = assertEquals(
        "1G1JC5444R7252367",
        Elm327.vin("014\r0:490201314731\r1:4A433534343452\r2:37323532333637\r\r>"),
    )
    @Test fun protocol() = assertEquals("CAN 11-bit 500k", Elm327.protocolName("A6\r>"))
}
