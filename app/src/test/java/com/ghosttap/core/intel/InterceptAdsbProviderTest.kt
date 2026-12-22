package com.ghosttap.core.intel

import com.ghosttap.core.vnic.WorldEncounterRegistry
import com.ghosttap.core.vnic.WorldEvidenceGrade
import org.junit.Assert.*
import org.junit.Test

class InterceptAdsbProviderTest {
    @Test fun parsesReadsbSecondsAndPreservesMlatPositionProvenance() {
        WorldEncounterRegistry.clear()
        try {
            val url = "https://api.adsb.lol/v2/point/37.99/-120.38/25"
            val json = """{
                "now": 1700000000.0,
                "total": 1,
                "ac": [{
                    "hex": "a1b2c3",
                    "type": "mlat",
                    "mlat": ["lat", "lon"],
                    "tisb": [],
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
                    "seen": 1.0,
                    "seen_pos": 2.5,
                    "rssi": -18.2
                }]
            }"""
            val report = InterceptAdsbProvider.parseResponse(json, url, 1_700_000_001_000L)
            val aircraft = report.aircraft.single()
            assertEquals("a1b2c3", aircraft.transponderAddress)
            assertEquals("TEST123", aircraft.callsign)
            assertEquals(6500, aircraft.barometricAltitudeFeet)
            assertEquals("mlat", aircraft.positionSource)
            assertEquals(listOf("lat", "lon"), aircraft.mlatFields)
            assertEquals(1_700_000_000_000L, report.feedTimeMs)
            assertEquals(1_699_999_997_500L, aircraft.sourceObservedAtMs)

            val encounter = InterceptAdsbProvider.publishAircraft(
                aircraft, url, report.feedTimeMs, report.retrievedAtMs
            )
            val evidence = encounter.evidence.single()
            assertEquals(WorldEvidenceGrade.REFERENCE, evidence.grade)
            assertEquals("ODbL-1.0", evidence.metadata["license"])
            assertEquals("a1b2c3", evidence.metadata["transponder_address"])
            assertEquals("mlat", evidence.metadata["position_source"])
            assertEquals("UNKNOWN", encounter.identity)
            assertFalse(evidence.isPhysicalWorldEvidence)
            assertEquals("adsb.lol.public-aircraft-feed", evidence.metadata["provenance.source_family"])
            assertEquals("1.0", evidence.metadata["last_seen_seconds"])
            assertEquals("2.5", evidence.metadata["position_age_seconds"])
        } finally {
            WorldEncounterRegistry.clear()
        }
    }

    @Test fun acceptsNonIcaoTisbAddressesAndGroundState() {
        val url = "https://api.adsb.lol/v2/point/0.0/0.0/25"
        val json = """{"now":1700000000.0,"ac":[{"hex":"~abc123","type":"tisb_icao","alt_baro":"ground","seen":0.2,"seen_pos":0.2}]}"""
        val aircraft = InterceptAdsbProvider.parseResponse(json, url, 1_700_000_001_000L).aircraft.single()
        assertEquals("~abc123", aircraft.transponderAddress)
        assertTrue(aircraft.onGround)
        assertEquals("tisb_icao", aircraft.positionSource)
    }

    @Test fun rejectsInvalidAddressesAndUnsafeEndpoint() {
        val url = "https://api.adsb.lol/v2/point/0.0/0.0/25"
        val json = """{"now":1700000000.0,"ac":[{"hex":"not-icao"},{"hex":"12345"}]}"""
        assertTrue(InterceptAdsbProvider.parseResponse(json, url, 1_700_000_001_000L).aircraft.isEmpty())
        assertNotNull(runCatching {
            InterceptAdsbProvider.parseResponse(json, "https://evil.example/v2/point/0/0/25", 1_700_000_001_000L)
        }.exceptionOrNull())
    }

    @Test fun enforcesPayloadBoundsAndRadiusInEndpoint() {
        assertNotNull(runCatching {
            InterceptAdsbProvider.parseResponse("{}", "https://api.adsb.lol/v2/point/0/0/251", 1_700_000_001_000L)
        }.exceptionOrNull())
        assertNotNull(runCatching {
            InterceptAdsbProvider.parseResponse("x".repeat(2_000_001), "https://api.adsb.lol/v2/point/0/0/25", 1_700_000_001_000L)
        }.exceptionOrNull())
    }
}
