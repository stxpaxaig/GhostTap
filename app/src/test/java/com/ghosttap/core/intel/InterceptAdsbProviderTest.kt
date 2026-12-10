package com.ghosttap.core.intel

import com.ghosttap.core.vnic.WorldEncounterRegistry
import com.ghosttap.core.vnic.WorldEvidenceGrade
import org.junit.Assert.*
import org.junit.Test

class InterceptAdsbProviderTest {
    @Test fun parsesAndPublishesRemoteAircraftAsReferenceEvidence() {
        WorldEncounterRegistry.clear()
        try {
            val url = "https://api.adsb.lol/v2/point/37.99/-120.38/25"
            val json = """{
                "now": 1700000000000,
                "total": 1,
                "ac": [{
                    "hex": "a1b2c3",
                    "flight": "TEST123 ",
                    "r": "N123AB",
                    "t": "C172",
                    "lat": 37.99,
                    "lon": -120.38,
                    "alt_baro": 6500,
                    "gs": 112.5,
                    "track": 270.0,
                    "baro_rate": -128,
                    "squawk": "1200",
                    "seen": 2.5
                }]
            }"""
            val report = InterceptAdsbProvider.parseResponse(json, url, 1_700_000_001_000L)
            val aircraft = report.aircraft.single()
            assertEquals("a1b2c3", aircraft.icaoHex)
            assertEquals("TEST123", aircraft.callsign)
            assertEquals(6500, aircraft.barometricAltitudeFeet)
            assertEquals(1700000000000L - 2500L, aircraft.sourceObservedAtMs)

            val encounter = InterceptAdsbProvider.publishAircraft(
                aircraft, url, report.feedTimeMs, report.retrievedAtMs
            )
            val evidence = encounter.evidence.single()
            assertEquals(WorldEvidenceGrade.REFERENCE, evidence.grade)
            assertEquals("ODbL-1.0", evidence.metadata["license"])
            assertEquals("a1b2c3", evidence.metadata["icao_hex"])
            assertEquals("UNKNOWN", encounter.identity)
            assertFalse(evidence.isPhysicalWorldEvidence)
            assertEquals("adsb.lol.public-aircraft-feed", evidence.metadata["provenance.source_family"])
        } finally {
            WorldEncounterRegistry.clear()
        }
    }

    @Test fun rejectsInvalidIcaoRecordsAndUnsafeEndpoint() {
        val url = "https://api.adsb.lol/v2/point/0.0/0.0/25"
        val json = """{"now":1700000000000,"ac":[{"hex":"not-icao"},{"hex":"12345"}]}"""
        assertTrue(InterceptAdsbProvider.parseResponse(json, url, 1_700_000_001_000L).aircraft.isEmpty())
        assertNotNull(runCatching {
            InterceptAdsbProvider.parseResponse(json, "https://evil.example/v2/point/0/0/25", 1_700_000_001_000L)
        }.exceptionOrNull())
    }

    @Test fun enforcesCoordinateRadiusAndPayloadBounds() {
        assertNotNull(runCatching {
            InterceptAdsbProvider.parseResponse("{}", "https://api.adsb.lol/v2/point/0/0/251", 1_700_000_001_000L)
        }.exceptionOrNull())
        assertNotNull(runCatching {
            InterceptAdsbProvider.parseResponse("x".repeat(2_000_001), "https://api.adsb.lol/v2/point/0/0/25", 1_700_000_001_000L)
        }.exceptionOrNull())
    }
}
