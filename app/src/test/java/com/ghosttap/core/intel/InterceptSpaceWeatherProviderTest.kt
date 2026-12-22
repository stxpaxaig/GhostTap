package com.ghosttap.core.intel

import com.ghosttap.core.vnic.WorldChannel
import com.ghosttap.core.vnic.WorldEncounterRegistry
import com.ghosttap.core.vnic.WorldEvidenceGrade
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class InterceptSpaceWeatherProviderTest {
    @Before fun setUp() {
        WorldEncounterRegistry.clear()
        InterceptSpaceWeatherProvider.clearCacheForTests()
    }

    @After fun tearDown() {
        WorldEncounterRegistry.clear()
        InterceptSpaceWeatherProvider.clearCacheForTests()
    }

    @Test fun parsesCurrentKpScalesSolarWindAndAlerts() {
        val kp = """[
          {"time_tag":"2026-12-10T00:00:00","Kp":2.0,"a_running":7,"station_count":8},
          {"time_tag":"2026-12-10T03:00:00","Kp":3.33,"a_running":18,"station_count":8}
        ]"""
        val scales = """{"0":{"DateStamp":"2026-12-10","TimeStamp":"08:43:00",
          "R":{"Scale":"0","Text":"none"},"S":{"Scale":"0","Text":"none"},"G":{"Scale":"1","Text":"minor storm"}}}"""
        val alerts = """[{"message_type":"ALERT","issue_datetime":"2026-12-10T08:00:00Z","message":"Geomagnetic storm watch"}]"""
        val plasma = """[{"time_tag":"2026-12-10T08:40:00","proton_speed":512.5,"proton_density":4.2}]"""
        val mag = """[{"time_tag":"2026-12-10T08:40:00","bz_gsm":-5.6,"bt":9.1}]"""

        val result = InterceptSpaceWeatherProvider.parseSnapshot(
            kp, scales, alerts, plasma, mag, 1_797_000_000_000L
        )!!

        assertEquals(3.33, result.kp!!, 0.001)
        assertEquals("2026-12-10T03:00:00", result.kpTime)
        assertEquals("1", result.geomagneticScale)
        assertEquals("512.5", result.solarWindSpeedKmS.toString())
        assertEquals(-5.6, result.bzGsmNt!!, 0.001)
        assertEquals(1, result.alerts.size)
        assertTrue(result.summary().contains("NOAA SWPC"))
    }

    @Test fun partialFeedsStillProduceAUsefulSnapshot() {
        val result = InterceptSpaceWeatherProvider.parseSnapshot(
            kpJson = """[{"time_tag":"2026-12-10T03:00:00","Kp":2.67}]""",
            scalesJson = null,
            alertsJson = null,
            plasmaJson = null,
            magJson = null,
            retrievedAtMs = 1_797_000_000_000L
        )
        assertNotNull(result)
        assertEquals(2.67, result!!.kp!!, 0.001)
        assertTrue(result.alerts.isEmpty())
    }

    @Test fun emptyOrMalformedFeedsDoNotCreateInventedSnapshot() {
        assertNull(
            InterceptSpaceWeatherProvider.parseSnapshot(
                kpJson = "not-json",
                scalesJson = "{",
                alertsJson = "[]",
                plasmaJson = "[]",
                magJson = null,
                retrievedAtMs = 1L
            )
        )
    }

    @Test fun noaaResultIsRecordedAsRemoteReferenceEvidence() {
        val snapshot = InterceptSpaceWeatherProvider.parseSnapshot(
            kpJson = """[{"time_tag":"2026-12-10T03:00:00","Kp":2.67}]""",
            scalesJson = null,
            alertsJson = null,
            plasmaJson = null,
            magJson = null,
            retrievedAtMs = 1_797_000_000_000L
        )!!
        val encounter = InterceptSpaceWeatherProvider.recordSnapshot(snapshot)
        assertEquals(com.ghosttap.core.vnic.WorldDomain.ENERGY, encounter.domain)
        assertFalse(encounter.isIdentityConfirmed)
        assertEquals(WorldEvidenceGrade.REFERENCE, encounter.evidence.single().grade)
        assertEquals(WorldChannel.HTTP_API, encounter.evidence.single().channel)
        assertEquals("https://services.swpc.noaa.gov", encounter.evidence.single().metadata["source_base"])
    }
}
