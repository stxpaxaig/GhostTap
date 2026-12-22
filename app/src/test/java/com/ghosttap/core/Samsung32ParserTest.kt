package com.ghosttap.core

import org.junit.Assert.*
import org.junit.Test

class Samsung32ParserTest {
    private fun frame(address: Int, command: Int): LongArray {
        val value = (address and 0xFFFF).toLong() or
            ((command and 0xFF).toLong() shl 16) or
            (((command xor 0xFF) and 0xFF).toLong() shl 24)
        val p = mutableListOf(4500L, 4500L)
        for (bit in 0 until 32) {
            p += 560L
            p += if ((value shr bit) and 1L == 1L) 1690L else 560L
        }
        p += 560L
        return p.toLongArray()
    }

    @Test fun decodesValidatedSamsung32Frame() {
        val d = decodeSamsung32(RawSignalCapture(frame(0x1234, 0x5A), "fixture", RawSignalCapture.SignalKind.INFRARED))!!
        assertEquals("1234", d.addressHex)
        assertEquals("5A", d.commandHex)
    }

    @Test fun rejectsInvalidCommandComplementAndWrongLeader() {
        val badComplement = frame(0x1234, 0x5A).also { it[2 + 24 * 2 + 1] = 560L }
        assertNull(decodeSamsung32(RawSignalCapture(badComplement, "fixture", RawSignalCapture.SignalKind.INFRARED)))
        val badLeader = frame(0x1234, 0x5A).also { it[0] = 9000L }
        assertNull(decodeSamsung32(RawSignalCapture(badLeader, "fixture", RawSignalCapture.SignalKind.INFRARED)))
    }
}
