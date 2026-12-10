package com.ghosttap.core.intel

import com.ghosttap.core.intel.orbit.sgp4.Tle
import com.ghosttap.core.vnic.WorldEncounterRegistry
import com.ghosttap.core.vnic.WorldEvidenceGrade
import org.junit.Assert.*
import org.junit.Test

class InterceptOrbitPredictionEngineTest {
    private val line1 = "1 00005U 58002B   00179.78495062  .00000023  00000-0  28098-4 0  4753"
    private val line2 = "2 00005  34.2682 348.7242 1859667 331.7664  19.3264 10.82419157413667"

    private fun record(): InterceptTleRecord {
        val tle = Tle(line1, line2)
        assertNull(tle.getParseErrors())
        return InterceptTleRecord(
            name = "VANGUARD 1",
            noradId = 5,
            line1 = line1,
            line2 = line2,
            epochText = "00179.78495062",
            epochMs = tle.getEpoch().time,
            inclinationDegrees = 34.2682,
            raanDegrees = 348.7242,
            eccentricity = 0.1859667,
            argumentOfPerigeeDegrees = 331.7664,
            meanAnomalyDegrees = 19.3264,
            meanMotionRevolutionsPerDay = 10.82419157
        )
    }

    @Test fun matchesPublishedValladoVerificationVectorAtEpoch() {
        val tle = Tle(line1, line2)
        val rv = tle.getRV(0.0)
        assertEquals(0, tle.getSgp4Error())
        assertEquals(7022.46529266, rv[0][0], 0.00001)
        assertEquals(-1400.08296755, rv[0][1], 0.00001)
        assertEquals(0.03995155, rv[0][2], 0.00001)
        assertEquals(1.893841015, rv[1][0], 0.000001)
        assertEquals(6.405893759, rv[1][1], 0.000001)
        assertEquals(4.534807250, rv[1][2], 0.000001)
    }

    @Test fun predictsTopocentricPassesAndPublishesReferenceEvidence() {
        WorldEncounterRegistry.clear()
        try {
            val satellite = record()
            val report = InterceptOrbitPredictionEngine.predictPasses(
                satellite = satellite,
                observerLatitude = 0.0,
                observerLongitude = 0.0,
                horizonHours = 12,
                minimumElevationDegrees = 0.0,
                startAtMs = satellite.epochMs
            )
            assertTrue(report.passes.isNotEmpty())
            val pass = report.passes.first()
            assertTrue(pass.aosAtMs <= pass.tcaAtMs)
            assertTrue(pass.tcaAtMs <= pass.losAtMs)
            assertTrue(pass.tcaElevationDegrees >= 0.0)
            assertEquals(25, pass.trajectory.size)
            assertEquals(49, pass.groundTrack.size)

            val encounters = InterceptOrbitPredictionEngine.publishReport(
                report,
                "https://celestrak.org/NORAD/elements/gp.php?GROUP=stations&FORMAT=tle"
            )
            assertTrue(encounters.isNotEmpty())
            val evidence = encounters.first().evidence.last()
            assertEquals(WorldEvidenceGrade.REFERENCE, evidence.grade)
            assertEquals("5", evidence.metadata["norad_id"])
            assertEquals("derived-from-public-tle", evidence.metadata["provenance.acquisition"])
            assertFalse(evidence.isPhysicalWorldEvidence)
            assertEquals("UNKNOWN", encounters.first().identity)
        } finally {
            WorldEncounterRegistry.clear()
        }
    }

    @Test fun rejectsInvalidObserverAndPredictionBounds() {
        val satellite = record()
        assertNotNull(runCatching {
            InterceptOrbitPredictionEngine.predictPasses(satellite, 91.0, 0.0)
        }.exceptionOrNull())
        assertNotNull(runCatching {
            InterceptOrbitPredictionEngine.predictPasses(satellite, 0.0, 0.0, horizonHours = 73)
        }.exceptionOrNull())
    }
}
