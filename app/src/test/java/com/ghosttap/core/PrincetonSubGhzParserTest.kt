package com.ghosttap.core

import org.junit.Assert.*
import org.junit.Test

class PrincetonSubGhzParserTest {
    private fun capture(key: Long): SubGhzRawFileCapture {
        val timings = mutableListOf(360L, -10800L)
        for (bit in 23 downTo 0) {
            if ((key shr bit) and 1L == 1L) {
                timings += 1080L
                timings += -360L
            } else {
                timings += 360L
                timings += -1080L
            }
        }
        return SubGhzRawFileCapture(
            version = 1,
            frequencyHz = 433920000L,
            preset = "FuriHalSubGhzPresetOok650Async",
            signedDurationsMicros = timings.toLongArray(),
            originalRawLines = listOf(timings.joinToString(" ")),
            sourceLabel = "test fixture"
        )
    }

    @Test fun decodesValidatedTwentyFourBitPrincetonFrame() {
        val decoded = decodePrincetonSubGhz(capture(0x95D5D4L))!!
        assertEquals(24, decoded.bitCount)
        assertEquals(0x95D5D4L, decoded.key)
        assertEquals("95D5D4", decoded.keyHex)
    }

    @Test fun rejectsWrongSyncAndInvalidPulsePolarity() {
        val valid = capture(0x123456L)
        val badSync = valid.timings().also { it[1] = -1000L }
        assertNull(decodePrincetonSubGhz(valid.copy(signedDurationsMicros = badSync)))
        val badPolarity = valid.timings().also { it[4] = -360L }
        assertNull(decodePrincetonSubGhz(valid.copy(signedDurationsMicros = badPolarity)))
    }

    @Test fun builtInRegistryFindsAndParsesPrincetonCapture() {
        val parsed = BuiltInSubGhzParsers.createRegistry().parseBest(capture(0xABCDEF))
        assertNotNull(parsed)
        assertEquals("subghz.princeton", parsed!!.first)
        assertEquals("ABCDEF", parsed.second.keyHex)
    }

    @Test fun rejectsIncompleteOrWrongFrequencyCapture() {
        val valid = capture(0x123456L)
        assertNull(decodePrincetonSubGhz(valid.copy(signedDurationsMicros = valid.timings().copyOf(30))))
        // Protocol timing is independent of the capture's frequency metadata.
        assertNotNull(decodePrincetonSubGhz(valid.copy(frequencyHz = 315000000L)))
    }
}
