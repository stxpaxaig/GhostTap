package com.ghosttap.core.intel

import com.ghosttap.core.vnic.WorldChannel
import com.ghosttap.core.vnic.WorldDomain
import com.ghosttap.core.vnic.WorldEncounterRegistry
import com.ghosttap.core.vnic.WorldEvidenceGrade
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class InterceptSatnogsProviderTest {
    @Before fun setUp() {
        WorldEncounterRegistry.clear()
        InterceptSatnogsProvider.clearCacheForTests()
    }

    @After fun tearDown() {
        WorldEncounterRegistry.clear()
        InterceptSatnogsProvider.clearCacheForTests()
    }

    @Test fun parsesSatelliteTransmitterFrequenciesAndModes() {
        val report = InterceptSatnogsProvider.parseTransmitterList(
            """
            [
              {
                "norad_cat_id": 25544,
                "uuid": "iss-aprs",
                "description": "ISS APRS digipeater",
                "downlink_low": 145825000,
                "downlink_high": 145825000,
                "uplink_low": null,
                "uplink_high": null,
                "center_frequency": 145825000,
                "mode": "AFSK",
                "baud": 1200,
                "status": "active",
                "type": "Transmitter",
                "service": "Amateur",
                "inverted": false,
                "unconfirmed": false
              }
            ]
            """.trimIndent(),
            noradId = 25544,
            retrievedAtMs = 1_797_000_000_000L
        )

        assertEquals(1, report.transmitters.size)
        val transmitter = report.transmitters.single()
        assertEquals(145.825, transmitter.downlinkLowMhz!!, 0.000001)
        assertEquals(145.825, transmitter.centerFrequencyMhz!!, 0.000001)
        assertEquals("AFSK", transmitter.mode)
        assertEquals(1200.0, transmitter.baud!!, 0.001)
        assertTrue(transmitter.isActive)
        assertTrue(report.summary().contains("CC BY-SA 4.0"))
        assertTrue(report.summary().contains("does not transmit"))
    }

    @Test fun filtersForeignNoradRowsAndRetainsInactiveStatus() {
        val report = InterceptSatnogsProvider.parseTransmitterList(
            """
            [
              {"norad_cat_id": 25544, "description": "ISS beacon", "downlink_low": 145800000, "mode": "FM", "status": "active"},
              {"norad_cat_id": 99999, "description": "Other satellite", "downlink_low": 437000000, "mode": "FSK", "status": "active"},
              {"norad_cat_id": 25544, "description": "Old record", "downlink_low": 145900000, "mode": "USB", "status": "inactive"}
            ]
            """.trimIndent(),
            noradId = 25544,
            retrievedAtMs = 1_797_000_000_000L
        )

        assertEquals(2, report.transmitters.size)
        assertEquals("active", report.transmitters.first().status)
        assertEquals("inactive", report.transmitters.last().status)
        assertTrue(report.summary().contains("Old record"))
    }

    @Test fun emptyCatalogueIsExplicitAndNotAnInventedObservation() {
        val report = InterceptSatnogsProvider.parseTransmitterList(
            "[]", 25544, 1_797_000_000_000L
        )
        assertTrue(report.transmitters.isEmpty())
        assertTrue(report.summary().contains("No transmitter records"))
    }

    @Test fun publishesCcBySaReferenceIntoTheExistingSatelliteEncounter() {
        val report = InterceptSatnogsProvider.parseTransmitterList(
            """[{"norad_cat_id":25544,"uuid":"iss","description":"ISS APRS","downlink_low":145825000,"mode":"AFSK","status":"active"}]""",
            25544,
            1_797_000_000_000L
        )

        val encounter = InterceptSatnogsProvider.recordReport(report)
        val sharedEncounter = WorldEncounterRegistry.get("public:satellite:norad:25544")
        assertNotNull(sharedEncounter)
        assertEquals(encounter.id, sharedEncounter!!.id)
        assertEquals(WorldDomain.INFRASTRUCTURE, encounter.domain)
        assertFalse(encounter.isIdentityConfirmed)
        assertEquals(WorldEvidenceGrade.REFERENCE, encounter.evidence.single().grade)
        assertEquals(WorldChannel.HTTP_API, encounter.evidence.single().channel)
        assertEquals("CC-BY-SA-4.0", encounter.evidence.single().metadata["license"])
        assertNotNull(encounter.evidence.single().metadata["attribution"])
    }
}
