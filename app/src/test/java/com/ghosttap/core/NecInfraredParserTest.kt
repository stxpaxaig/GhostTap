package com.ghosttap.core

import org.junit.Assert.*
import org.junit.Test

class NecInfraredParserTest {
    private fun frame(address: Int, command: Int): LongArray {
        val bytes = intArrayOf(address, address xor 0xFF, command, command xor 0xFF)
        val bits = mutableListOf<Long>(9000, 4500)
        for (byte in bytes) {
            for (bit in 0 until 8) {
                bits += 560
                bits += if ((byte shr bit) and 1 == 1) 1690 else 560
            }
        }
        bits += 560
        return bits.toLongArray()
    }

    @Test fun decodesAndValidatesStandardNecFrame() {
        val decoded = decodeNecInfrared(
            RawSignalCapture(frame(0x10, 0x5A), "fixture", RawSignalCapture.SignalKind.INFRARED)
        )!!
        assertEquals(0x10, decoded.address)
        assertEquals(0x5A, decoded.command)
        assertEquals("0010", decoded.addressHex)
        assertEquals("5A", decoded.commandHex)
        assertFalse(decoded.repeatFrame)
    }

    @Test fun rejectsFrameWithInvalidInverseByte() {
        val pulses = frame(0x10, 0x5A)
        pulses[2 + 8 * 2 + 1] = 560 // corrupt inverse-address bit
        assertNull(decodeNecInfrared(
            RawSignalCapture(pulses, "fixture", RawSignalCapture.SignalKind.INFRARED)
        ))
    }

    @Test fun recognizesRepeatFrameWithoutInventingCommand() {
        val decoded = decodeNecInfrared(
            RawSignalCapture(longArrayOf(9000, 2250, 560), "fixture", RawSignalCapture.SignalKind.INFRARED)
        )!!
        assertTrue(decoded.repeatFrame)
        assertEquals(0, decoded.command)
    }
}
