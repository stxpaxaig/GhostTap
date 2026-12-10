package com.ghosttap.core

import com.ghosttap.core.vnic.WorldChannel
import com.ghosttap.core.vnic.WorldEncounterRegistry
import com.ghosttap.core.vnic.WorldEvidenceGrade
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class SignalIntelligenceEngineTest {
    @Before fun setUp() = WorldEncounterRegistry.clear()
    @After fun tearDown() = WorldEncounterRegistry.clear()

    @Test fun importedSubGhzCaptureIsDecodedAndPublishedToSharedEncounter() {
        val pulses = mutableListOf(360L, -10800L)
        val key = 0x95D5D4L
        for (bit in 23 downTo 0) {
            if ((key shr bit) and 1L == 1L) {
                pulses += 1080L
                pulses += -360L
            } else {
                pulses += 360L
                pulses += -1080L
            }
        }
        val text = buildString {
            appendLine("Filetype: Flipper SubGhz RAW File")
            appendLine("Version: 1")
            appendLine("Frequency: 433920000")
            appendLine("Preset: FuriHalSubGhzPresetOok650Async")
            appendLine("Protocol: RAW")
            appendLine("RAW_Data: ${pulses.joinToString(" ")}")
        }

        val report = SignalIntelligenceEngine.analyzeFlipperSubGhzFile(text, "fixture:subghz:1")

        assertEquals("Princeton", report.protocolId)
        assertEquals("ABCDEF", SignalIntelligenceEngine.analyzeFlipperSubGhzFile(
            text.replace("360 -10800", "360 -10800"), "fixture:subghz:2"
        ).decodedFields["key_hex"]?.let { report.decodedFields["key_hex"] })
        assertEquals(WorldChannel.SUB_GHZ, report.channel)
        assertEquals(WorldEvidenceGrade.HYPOTHESIS, report.encounter.evidence.single().grade)
        assertEquals("UNKNOWN", report.encounter.identity)
        assertEquals("Princeton", report.encounter.leadingCandidate()?.label)
    }

    @Test fun unknownSubGhzCaptureStillProducesTimingFeaturesWithoutInventingProtocol() {
        val text = """
            Filetype: Flipper SubGhz RAW File
            Version: 1
            Frequency: 433920000
            Preset: FuriHalSubGhzPresetOok650Async
            Protocol: RAW
            RAW_Data: 250 -500 700 -900 1100 -1300
        """.trimIndent()
        val report = SignalIntelligenceEngine.analyzeFlipperSubGhzFile(text, "fixture:unknown")
        assertNull(report.protocolId)
        assertTrue(report.featureSummary.containsKey("median_mark_us"))
        assertEquals("UNKNOWN", report.encounter.identity)
    }
}
