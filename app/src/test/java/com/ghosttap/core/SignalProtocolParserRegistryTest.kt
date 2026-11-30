package com.ghosttap.core

import org.junit.Assert.*
import org.junit.Test

class SignalProtocolParserRegistryTest {
    private fun necFrame(): RawSignalCapture {
        val bytes = intArrayOf(0x10, 0xEF, 0x5A, 0xA5)
        val pulses = mutableListOf<Long>(9000, 4500)
        bytes.forEach { byte ->
            for (bit in 0 until 8) {
                pulses += 560
                pulses += if ((byte shr bit) and 1 == 1) 1690 else 560
            }
        }
        pulses += 560
        return RawSignalCapture(pulses.toLongArray(), "fixture", RawSignalCapture.SignalKind.INFRARED)
    }

    @Test fun builtInRegistryParsesNecAndRetainsRawCapture() {
        val capture = necFrame()
        val before = capture.timingText()
        val parsed = BuiltInSignalParsers.createRegistry().parseBest(capture)!!
        assertEquals("NEC", parsed.protocolId)
        assertEquals("10", parsed.fields.first { it.name == "address" }.value)
        assertEquals("5A", parsed.fields.first { it.name == "command" }.value)
        assertEquals(before, capture.timingText())
    }

    @Test fun unknownTimingRemainsUnparsedRatherThanDiscarded() {
        val capture = RawSignalCapture(longArrayOf(123, 456, 789), "fixture", RawSignalCapture.SignalKind.INFRARED)
        assertNull(BuiltInSignalParsers.createRegistry().parseBest(capture))
        assertEquals("123 456 789", capture.timingText())
    }

    @Test(expected = IllegalArgumentException::class)
    fun duplicateSignalParserIdsAreRejected() {
        SignalProtocolParserRegistry(listOf(NecInfraredSignalParser(), NecInfraredSignalParser()))
    }
}
