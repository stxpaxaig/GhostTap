package com.ghosttap.core.intel

import com.ghosttap.core.vnic.WorldEncounterRegistry
import com.ghosttap.core.vnic.WorldEvidenceGrade
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class InterceptSignalReferenceIndexTest {
    private val entries = listOf(
        InterceptSignalReference(
            id = "noaa-weather-radio",
            name = "NOAA Weather Radio",
            description = "Public weather broadcast",
            categories = listOf("broadcast", "weather"),
            frequencyRanges = listOf(SignalFrequencyRange(162_400_000L, 162_550_000L)),
            modulations = listOf("NFM", "FM"),
            regions = listOf("US"),
            referenceUrl = "https://www.sigidwiki.com/wiki/NOAA_Weather_Radio"
        ),
        InterceptSignalReference(
            id = "ais",
            name = "Automatic Identification System",
            description = "Public vessel tracking broadcast",
            categories = listOf("maritime", "navigation"),
            frequencyRanges = listOf(SignalFrequencyRange(161_974_500L, 161_975_500L)),
            modulations = listOf("GMSK"),
            regions = listOf("GLOBAL"),
            referenceUrl = null
        )
    )

    @Before fun setUp() = WorldEncounterRegistry.clear()
    @After fun tearDown() = WorldEncounterRegistry.clear()

    @Test fun frequencyAndModulationProduceRankedReferenceMatch() {
        val matches = InterceptSignalReferenceIndex.match(
            entries = entries,
            frequencyHz = 162_450_000L,
            modulation = "NFM"
        )
        assertEquals(1, matches.size)
        assertEquals("noaa-weather-radio", matches.first().reference.id)
        assertTrue(matches.first().confidence >= 0.8)
    }

    @Test fun queryFindsPublicSignalByNameOrCategory() {
        val matches = InterceptSignalReferenceIndex.match(entries, query = "weather broadcast")
        assertEquals("noaa-weather-radio", matches.first().reference.id)
    }

    @Test fun outOfRangeFrequencyDoesNotReturnUnrelatedEntries() {
        assertTrue(
            InterceptSignalReferenceIndex.match(entries, frequencyHz = 900_000_000L).isEmpty()
        )
    }

    @Test fun blankQueryDoesNotReturnWholeCatalog() {
        assertTrue(InterceptSignalReferenceIndex.match(entries).isEmpty())
    }

    @Test fun catalogResultsRemainReferenceEvidenceAndNeverConfirmIdentity() {
        val match = InterceptSignalReferenceIndex.match(entries, frequencyHz = 162_450_000L).first()
        val encounter = InterceptSignalReferenceIndex.recordMatches(
            targetId = "test-signal",
            frequencyHz = 162_450_000L,
            modulation = "NFM",
            matches = listOf(match)
        )!!
        assertEquals("UNKNOWN", encounter.identity)
        assertFalse(encounter.isIdentityConfirmed)
        assertEquals(WorldEvidenceGrade.REFERENCE, encounter.evidence.single().grade)
        assertEquals("d1a655e41123ee25d5b2179d7706be90cbd568b7", encounter.evidence.single().metadata["source_commit"])
    }

    @Test fun parserRejectsEntriesWithoutStableIdentityAndParsesRanges() {
        val json = """[
          {"id":"ok","name":"Signal","description":"test","categories":["weather"],
           "frequency_ranges":[{"min_hz":100,"max_hz":200}],"modulations":["FM"],
           "regions":["US"],"sigidwiki_url":"https://example.org/ref"},
          {"id":"","name":"missing id","frequency_ranges":[]},
          {"id":"missing-name","name":" "}
        ]"""
        val parsed = InterceptSignalReferenceIndex.parse(json)
        assertEquals(1, parsed.size)
        assertTrue(parsed.single().frequencyRanges.single().contains(150L))
    }
}
