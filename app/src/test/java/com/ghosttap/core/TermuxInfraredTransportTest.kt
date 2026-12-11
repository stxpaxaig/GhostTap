package com.ghosttap.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TermuxInfraredTransportTest {

    @Test
    fun parsesFrequencyRangesFromTermuxCommandEvidence() {
        val evidence = """
            state=DONE
            exit_code=0
            STDOUT:
            [{"min":30000,"max":40000},{"min":56000,"max":58000}]
        """.trimIndent()
        assertEquals(
            listOf(InfraredFrequencyRange(30000L, 40000L), InfraredFrequencyRange(56000L, 58000L)),
            TermuxInfraredTransport.parseFrequencyRanges(evidence)
        )
    }

    @Test
    fun emptyFrequencyListMeansNoEmitterWasReported() {
        assertTrue(TermuxInfraredTransport.parseFrequencyRanges("STDOUT:\n[]").isEmpty())
    }

    @Test
    fun requestedFrequencyMustBeInsideAReportedHardwareRange() {
        val ranges = listOf(InfraredFrequencyRange(30000L, 40000L))
        assertEquals(38000L, TermuxInfraredTransport.chooseSupportedFrequency(38000L, ranges))
        assertNull(TermuxInfraredTransport.chooseSupportedFrequency(56000L, ranges))
    }

    @Test
    fun acceptsBoundedRawPatternUnderTwoSeconds() {
        val result = TermuxInfraredTransport.validateRawPattern(
            38000L,
            "2410 597 1189 599 592 600 1186 602"
        )
        assertTrue(result is InfraredPatternValidation.Valid)
        val pattern = (result as InfraredPatternValidation.Valid).pattern
        assertEquals("2410,597,1189,599,592,600,1186,602", pattern.normalizedCsv)
        assertEquals(38000L, pattern.frequencyHz)
    }

    @Test
    fun rejectsPatternThatReachesTwoSeconds() {
        val result = TermuxInfraredTransport.validateRawPattern(38000L, "1000000,999999")
        assertTrue(result is InfraredPatternValidation.Invalid)
    }

    @Test
    fun rejectsMalformedOrUnboundedTimingValues() {
        assertTrue(TermuxInfraredTransport.validateRawPattern(38000L, "100,abc").let { it is InfraredPatternValidation.Invalid })
        assertTrue(TermuxInfraredTransport.validateRawPattern(38000L, "0,500").let { it is InfraredPatternValidation.Invalid })
        assertTrue(TermuxInfraredTransport.validateRawPattern(9000L, "500,500").let { it is InfraredPatternValidation.Invalid })
        assertTrue(TermuxInfraredTransport.validateRawPattern(38000L, "500").let { it is InfraredPatternValidation.Invalid })
    }

    @Test
    fun transmitCommandContainsOnlyValidatedNumericValues() {
        val valid = TermuxInfraredTransport.validateRawPattern(38000L, "500,600,700")
        val pattern = (valid as InfraredPatternValidation.Valid).pattern
        assertEquals(
            "termux-infrared-transmit -f 38000 '500,600,700'",
            TermuxInfraredTransport.buildTransmitCommand(pattern)
        )
    }

    @Test
    fun extractsTermuxApiErrors() {
        val evidence = """state=DONE
exit_code=0
STDOUT:
{"API_ERROR":"No infrared emitter"}"""
        assertEquals("No infrared emitter", TermuxInfraredTransport.apiError(evidence))
    }
}
