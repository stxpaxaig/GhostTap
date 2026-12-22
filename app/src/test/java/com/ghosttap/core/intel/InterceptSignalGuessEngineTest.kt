package com.ghosttap.core.intel

import org.junit.Assert.*
import org.junit.Test

class InterceptSignalGuessEngineTest {
    @Test fun recognizesAviation1090MhzAsHedgedHypothesis() {
        val result = InterceptSignalGuessEngine.guess(
            1_090_000_000L, "PPM", 1_500_000L, 500L, 3, "GLOBAL"
        )
        assertEquals("ADS-B Aircraft Tracking", result.primaryLabel)
        assertEquals(SignalGuessConfidence.HIGH, result.confidence)
        assertTrue(result.explanation.contains("hypothesis"))
        assertTrue(result.tags.contains("aviation"))
        assertTrue(result.confidenceValue < 1.0)
    }

    @Test fun ranksUs315MhzBurstCandidatesWithAlternatives() {
        val result = InterceptSignalGuessEngine.guess(315_000_000L, "OOK", 20_000L, 200L, 3, "US")
        assertEquals("ISM Device (315 MHz)", result.primaryLabel)
        assertTrue(result.alternatives.isNotEmpty())
        assertTrue(result.alternatives.size <= 3)
        assertTrue(result.confidence == SignalGuessConfidence.MEDIUM || result.confidence == SignalGuessConfidence.HIGH)
    }

    @Test fun appliesRegionalFrequencyAllocations() {
        val us = InterceptSignalGuessEngine.guess(446_100_000L, modulation = "NFM", region = "US")
        val eu = InterceptSignalGuessEngine.guess(446_100_000L, modulation = "NFM", region = "UK/EU")
        assertEquals("Unknown Signal", us.primaryLabel)
        assertEquals("PMR446 Radio", eu.primaryLabel)
        assertTrue(InterceptSignalGuessEngine.frequencyAllocations(446_100_000L, "UK/EU").contains("PMR446 Radio"))
    }

    @Test fun unknownFrequencyIsNotClaimedAsUnused() {
        val result = InterceptSignalGuessEngine.guess(70_000_000_000L, region = "US")
        assertEquals("Unknown Signal", result.primaryLabel)
        assertTrue(result.explanation.lowercase().contains("does not mean the frequency is unused"))
        assertEquals(SignalGuessConfidence.LOW, result.confidence)
    }

    @Test fun rejectsInvalidMeasurements() {
        assertNotNull(runCatching { InterceptSignalGuessEngine.guess(0L) }.exceptionOrNull())
        assertNotNull(runCatching { InterceptSignalGuessEngine.guess(433_920_000L, bandwidthHz = 0L) }.exceptionOrNull())
    }
}
