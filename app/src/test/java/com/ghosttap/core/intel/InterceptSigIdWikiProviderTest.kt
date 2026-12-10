package com.ghosttap.core.intel

import com.ghosttap.core.vnic.WorldEncounterRegistry
import com.ghosttap.core.vnic.WorldEvidenceGrade
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class InterceptSigIdWikiProviderTest {
    @Test fun parsesSemanticMediaWikiReferenceMetadata() {
        val json = JSONObject(
            """{"query":{"results":{"POCSAG":{"fulltext":"POCSAG","fullurl":"https://www.sigidwiki.com/wiki/POCSAG","printouts":{"Frequencies":[929662500,929687500],"Mode":["NFM"],"Modulation":["FSK"]}}}}}"""
        )
        val matches = InterceptSigIdWikiProvider.parseAskResponse(json)
        assertEquals(1, matches.size)
        assertEquals("POCSAG", matches.single().title)
        assertEquals("https://www.sigidwiki.com/wiki/POCSAG", matches.single().url)
        assertEquals(listOf(929.6625, 929.6875), matches.single().frequenciesMHz)
        assertEquals(listOf("NFM"), matches.single().modes)
        assertEquals(listOf("FSK"), matches.single().modulations)
    }

    @Test fun ranksByFrequencyDistanceAndModulationWithoutCopyingPageText() {
        val matches = listOf(
            SigIdWikiMatch("Nearby", "https://www.sigidwiki.com/wiki/Nearby", listOf(433.921), listOf("NFM"), listOf("FSK"), null, 0),
            SigIdWikiMatch("Exact", "https://www.sigidwiki.com/wiki/Exact", listOf(433.920), listOf("NFM"), listOf("FSK"), null, 0),
            SigIdWikiMatch("Unknown", "https://www.sigidwiki.com/wiki/Unknown", listOf(433.920), emptyList(), emptyList(), null, 0)
        )
        val ranked = InterceptSigIdWikiProvider.rankMatches(matches, 433.920, "FSK")
        assertEquals("Exact", ranked.first().title)
        assertEquals(0L, ranked.first().distanceHz ?: -1L)
        assertTrue(ranked.first().score > ranked.last().score)
    }

    @Test fun publishesExternalPagesAsReferenceEvidence() {
        WorldEncounterRegistry.clear()
        try {
            val match = SigIdWikiMatch(
                "POCSAG", "https://www.sigidwiki.com/wiki/POCSAG",
                listOf(929.6625), listOf("NFM"), listOf("FSK"), 0L, 145
            )
            val report = SigIdWikiReport(1_700_000_000_000L, listOf(match), false, emptyList())
            val encounter = InterceptSigIdWikiProvider.publishReport(report, 929.6625, "FSK").single()
            val evidence = encounter.evidence.single()
            assertEquals(WorldEvidenceGrade.REFERENCE, evidence.grade)
            assertEquals("POCSAG", evidence.metadata["page_title"])
            assertEquals("https://www.sigidwiki.com/wiki/POCSAG", evidence.metadata["provenance.source_uri"])
            assertEquals("UNKNOWN", encounter.identity)
            assertFalse(evidence.isPhysicalWorldEvidence)
        } finally {
            WorldEncounterRegistry.clear()
        }
    }

    @Test fun rejectsUntrustedPageUrls() {
        val json = JSONObject(
            """{"query":{"results":{"Evil":{"fulltext":"Evil","fullurl":"https://evil.example/wiki/Evil","printouts":{"Frequencies":[433920000]}}}}}"""
        )
        assertTrue(InterceptSigIdWikiProvider.parseAskResponse(json).isEmpty())
    }
}
