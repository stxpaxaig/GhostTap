package com.ghosttap.core.intel

import com.ghosttap.core.vnic.WorldEncounterRegistry
import com.ghosttap.core.vnic.WorldEvidenceGrade
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class InterceptTleProviderTest {
    @Test fun parsesAndPublishesTleAsRemoteReferenceEvidence() {
        WorldEncounterRegistry.clear()
        try {
            val raw = """
                ISS (ZARYA)
                1 25544U 98067A   23321.52083333  .00016717  00000-0  30171-3 0  9992
                2 25544  51.6416  20.4567 0004561  45.3212  67.8912 15.49876543123456
            """.trimIndent()
            val record = InterceptTleProvider.parseTleSet(raw).single()
            assertEquals(25544, record.noradId)
            assertEquals("ISS (ZARYA)", record.name)
            assertEquals(51.6416, record.inclinationDegrees, 0.0001)
            assertEquals(0.0004561, record.eccentricity, 0.0000001)
            assertTrue(record.meanMotionRevolutionsPerDay > 15.0)
            val encounter = InterceptTleProvider.publishRecord(
                record,
                "stations",
                "https://celestrak.org/NORAD/elements/gp.php?GROUP=stations&FORMAT=tle",
                1_700_000_000_000L
            )
            assertEquals(WorldEvidenceGrade.REFERENCE, encounter.evidence.single().grade)
            assertEquals("25544", encounter.evidence.single().metadata["norad_id"])
            assertEquals("d1a655e41123ee25d5b2179d7706be90cbd568b7", encounter.evidence.single().metadata["provenance.source_revision"])
            assertEquals("UNKNOWN", encounter.identity)
            assertFalse(encounter.evidence.single().isPhysicalWorldEvidence)
        } finally {
            WorldEncounterRegistry.clear()
        }
    }

    @Test fun rejectsMismatchedNoradIdsAndInvalidElements() {
        val raw = """
            BAD RECORD
            1 25544U 98067A   23321.52083333  .00016717  00000-0  30171-3 0  9992
            2 12345  51.6416  20.4567 0004561  45.3212  67.8912 15.49876543123456
        """.trimIndent()
        assertTrue(InterceptTleProvider.parseTleSet(raw).isEmpty())
    }

    @Test fun rejectsUnsupportedGroupsAndOversizedPayloads() = runBlocking {
        assertNotNull(runCatching { InterceptTleProvider.fetchAndPublish("all") }.exceptionOrNull())
        assertNotNull(runCatching { InterceptTleProvider.parseTleSet("x".repeat(2_000_001)) }.exceptionOrNull())
    }
}
