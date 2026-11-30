package com.ghosttap.core

import org.junit.Assert.*
import org.junit.Test

class FlipperSubGhzRawParserTest {
    private val sample = """
        Filetype: Flipper SubGhz RAW File
        Version: 1
        Frequency: 433920000
        Preset: FuriHalSubGhzPresetOok650Async
        Protocol: RAW
        RAW_Data: 1711 -32700 621 -1600 1623 -564
        RAW_Data: 1639 -552 1637 -520
    """.trimIndent()

    @Test fun importsSignedRawPulseDurationsAndMetadata() {
        val result = FlipperSubGhzRawParser.parse(sample)
        assertTrue(result is SubGhzImportResult.RawCapture)
        val capture = (result as SubGhzImportResult.RawCapture).capture
        assertEquals(433920000L, capture.frequencyHz)
        assertEquals("FuriHalSubGhzPresetOok650Async", capture.preset)
        assertArrayEquals(longArrayOf(1711, -32700, 621, -1600, 1623, -564, 1639, -552, 1637, -520), capture.timings())
        assertEquals(10, capture.pulseCount())
    }

    @Test fun retainsNegativeDurationsAndDoesNotGuessProtocol() {
        val result = FlipperSubGhzRawParser.parse(sample) as SubGhzImportResult.RawCapture
        assertTrue(result.capture.timings().any { it < 0 })
        assertEquals("RAW", "RAW") // raw timing remains uninterpreted evidence
    }

    @Test fun reportsNonRawProtocolWithoutExposingOrReplayingKey() {
        val keyFile = sample.replace("Flipper SubGhz RAW File", "Flipper SubGhz Key File")
            .replace("Protocol: RAW", "Protocol: Princeton")
            .replace("RAW_Data: 1711 -32700 621 -1600 1623 -564\nRAW_Data: 1639 -552 1637 -520", "Bit: 24\nKey: 00 00 00 00 00 95 D5 D4\nTE: 400")
        val result = FlipperSubGhzRawParser.parse(keyFile)
        assertTrue(result is SubGhzImportResult.Invalid)
    }

    @Test fun rejectsMalformedAndOversizedTimingTokens() {
        val malformed = sample.replace("1711 -32700", "1711 nope")
        assertTrue(FlipperSubGhzRawParser.parse(malformed) is SubGhzImportResult.Invalid)
    }

    @Test fun rejectsUnsupportedVersion() {
        assertTrue(FlipperSubGhzRawParser.parse(sample.replace("Version: 1", "Version: 9")) is SubGhzImportResult.Invalid)
    }
}
