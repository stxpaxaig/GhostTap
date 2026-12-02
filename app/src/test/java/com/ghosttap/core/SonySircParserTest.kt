package com.ghosttap.core

import org.junit.Assert.*
import org.junit.Test

class SonySircParserTest {
    private fun frame(bits: Int): LongArray {
        val value = 0x35 or (0x12 shl 7) or if (bits == 20) (0xA6 shl 12) else 0
        val pulses = mutableListOf(2400L, 600L)
        for (bit in 0 until bits) {
            pulses += if ((value shr bit) and 1 == 1) 1200L else 600L
            pulses += 600L
        }
        return pulses.toLongArray()
    }

    @Test fun decodesTwelveBitSirc() {
        val d = decodeSonySirc(RawSignalCapture(frame(12), "fixture", RawSignalCapture.SignalKind.INFRARED))!!
        assertEquals(12, d.bitCount)
        assertEquals(0x35, d.command)
        assertEquals(0x12, d.address)
        assertNull(d.extendedAddress)
    }

    @Test fun decodesFifteenBitSirc() {
        val d = decodeSonySirc(RawSignalCapture(frame(15), "fixture", RawSignalCapture.SignalKind.INFRARED))!!
        assertEquals(15, d.bitCount)
        assertEquals(0x35, d.command)
        assertEquals(0x12, d.address)
    }

    @Test fun decodesTwentyBitSircExtendedAddress() {
        val d = decodeSonySirc(RawSignalCapture(frame(20), "fixture", RawSignalCapture.SignalKind.INFRARED))!!
        assertEquals(20, d.bitCount)
        assertEquals(0xA6, d.extendedAddress)
    }

    @Test fun builtInRegistrySelectsSonyParserAndReturnsValidatedFields() {
        val capture = RawSignalCapture(frame(15), "fixture", RawSignalCapture.SignalKind.INFRARED)
        val parsed = BuiltInSignalParsers.createRegistry().parseBest(capture)!!
        assertEquals("infrared.sony-sirc", parsed.parserId)
        assertEquals("Sony SIRC", parsed.protocolId)
        assertTrue(parsed.fields.any { it.name == "command" && it.value == "35" })
    }

    @Test fun rejectsCorruptedLeaderAndNonInfraredEvidence() {
        val bad = frame(12).also { it[0] = 900L }
        assertNull(decodeSonySirc(RawSignalCapture(bad, "fixture", RawSignalCapture.SignalKind.INFRARED)))
        assertNull(decodeSonySirc(RawSignalCapture(frame(12), "fixture", RawSignalCapture.SignalKind.SUB_GHZ)))
    }
}
