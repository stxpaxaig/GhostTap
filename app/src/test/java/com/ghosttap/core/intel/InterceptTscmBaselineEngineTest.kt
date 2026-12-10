package com.ghosttap.core.intel

import com.ghosttap.core.vnic.InMemoryVnicMemory
import com.ghosttap.core.vnic.WorldChannel
import com.ghosttap.core.vnic.WorldDomain
import com.ghosttap.core.vnic.WorldEncounter
import com.ghosttap.core.vnic.WorldEncounterRegistry
import com.ghosttap.core.vnic.WorldEvidence
import com.ghosttap.core.vnic.WorldEvidenceGrade
import com.ghosttap.core.vnic.VnicMemoryClass
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class InterceptTscmBaselineEngineTest {
    private lateinit var memory: InMemoryVnicMemory

    @Before fun setUp() {
        WorldEncounterRegistry.clear()
        memory = InMemoryVnicMemory()
        WorldEncounterRegistry.attachMemoryStore(memory)
    }

    @After fun tearDown() {
        WorldEncounterRegistry.clear()
    }

    private fun encounter(
        target: String,
        channel: WorldChannel,
        grade: WorldEvidenceGrade = WorldEvidenceGrade.OBSERVED,
        protocol: String? = null,
        frequencyHz: Long? = null,
        rssi: Int? = null,
        observedAt: Long = 10_000L
    ): WorldEncounter {
        val metadata = buildMap {
            protocol?.let { put("protocol", it) }
            frequencyHz?.let { put("frequency_hz", it.toString()) }
            rssi?.let { put("rssi_dbm", it.toString()) }
            put("bssid", "AA:BB:CC:DD:EE:FF")
        }
        val evidence = WorldEvidence(
            channel = channel,
            grade = grade,
            sourceId = "test.${channel.name.lowercase()}",
            summary = "Test observation",
            fingerprint = "private-device-fingerprint",
            observedAt = observedAt,
            confidence = 0.8,
            metadata = metadata
        )
        return WorldEncounter(id = target, domain = WorldDomain.RADIO, evidence = listOf(evidence))
    }

    @Test fun captureUsesOnlyFreshPhysicalEvidenceAndDoesNotPersistDeviceIdentifiers() = runBlocking {
        val encounters = listOf(
            encounter("wifi-1", WorldChannel.WIFI, protocol = "802.11", frequencyHz = 2_437_000_000L, rssi = -55, observedAt = 1_500_000L),
            encounter("ble-1", WorldChannel.BLE, grade = WorldEvidenceGrade.REFERENCE, observedAt = 1_500_000L),
            encounter("sim-1", WorldChannel.SIMULATOR, grade = WorldEvidenceGrade.SIMULATED, observedAt = 1_500_000L),
            encounter("remote-1", WorldChannel.HTTP_API, grade = WorldEvidenceGrade.CONNECTED, observedAt = 1_500_000L),
            encounter("old-1", WorldChannel.WIFI, observedAt = 1L)
        )
        val result = InterceptTscmBaselineEngine.capture("Office", encounters, nowMs = 2_000_000L)
        assertEquals("office", result.name)
        assertEquals(1, result.evidenceCount)
        assertEquals(1, result.signatures.size)
        val record = memory.recent(5).single()
        assertEquals(VnicMemoryClass.EPISODIC, record.type)
        assertFalse(record.content.contains("AA:BB:CC:DD:EE:FF"))
        assertFalse(record.context.contains("AA:BB:CC:DD:EE:FF"))
        assertFalse(record.context.contains("private-device-fingerprint"))
        assertTrue(record.context.contains("2437000000"))
        val key = java.security.MessageDigest.getInstance("SHA-256").digest("office".toByteArray())
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
        assertEquals(WorldEvidenceGrade.HYPOTHESIS,
            WorldEncounterRegistry.get("environment:tscm-baseline:$key")?.evidence?.single()?.grade)
    }

    @Test fun comparisonSeparatesNewMissingAndUnassessedChannels() = runBlocking {
        val baseline = listOf(
            encounter("wifi-old", WorldChannel.WIFI, protocol = "802.11", frequencyHz = 2_437_000_000L),
            encounter("ble-old", WorldChannel.BLE, protocol = "gatt")
        )
        InterceptTscmBaselineEngine.capture("office", baseline, nowMs = 10_000L)
        val current = listOf(
            encounter("wifi-new", WorldChannel.WIFI, protocol = "802.11", frequencyHz = 2_462_000_000L, observedAt = 20_000L)
        )
        val result = InterceptTscmBaselineEngine.compare("office", current, nowMs = 20_000L)
        assertEquals(1, result.newSignatures.size)
        assertEquals(1, result.missingSignatures.size)
        assertEquals(1, result.unassessedSignatures.size)
        assertTrue(result.summary().contains("not threat findings"))
    }

    @Test fun baselineSurvivesEncounterRegistryResetThroughExistingMemoryStore() = runBlocking {
        val initial = listOf(encounter("wifi-1", WorldChannel.WIFI, protocol = "802.11"))
        InterceptTscmBaselineEngine.capture("home", initial, nowMs = 10_000L)
        WorldEncounterRegistry.clear()
        WorldEncounterRegistry.attachMemoryStore(memory)
        val current = listOf(encounter("wifi-2", WorldChannel.WIFI, protocol = "802.11", observedAt = 20_000L))
        val result = InterceptTscmBaselineEngine.compare("home", current, nowMs = 20_000L)
        assertTrue(result.newSignatures.isEmpty())
        assertTrue(result.missingSignatures.isEmpty())
    }

    @Test fun signalLevelShiftRequiresRepeatedSamplesAndThreshold() = runBlocking {
        val baseline = listOf(
            encounter("wifi-1", WorldChannel.WIFI, protocol = "802.11", rssi = -70),
            encounter("wifi-2", WorldChannel.WIFI, protocol = "802.11", rssi = -70)
        )
        InterceptTscmBaselineEngine.capture("lab", baseline, nowMs = 10_000L)
        val current = listOf(
            encounter("wifi-3", WorldChannel.WIFI, protocol = "802.11", rssi = -50, observedAt = 20_000L),
            encounter("wifi-4", WorldChannel.WIFI, protocol = "802.11", rssi = -50, observedAt = 20_000L)
        )
        val result = InterceptTscmBaselineEngine.compare("lab", current, nowMs = 20_000L)
        assertEquals(1, result.rssiShiftsDb.size)
        assertEquals(20.0, result.rssiShiftsDb.values.single(), 0.001)
    }

    @Test fun invalidNamesAndMissingBaselinesAreRejected() = runBlocking {
        assertTrue(runCatching {
            InterceptTscmBaselineEngine.capture("!", listOf(encounter("wifi", WorldChannel.WIFI)), nowMs = 10_000L)
        }.isFailure)
        assertTrue(runCatching {
            InterceptTscmBaselineEngine.compare("missing", listOf(encounter("wifi", WorldChannel.WIFI)), nowMs = 10_000L)
        }.isFailure)
    }
    @Test fun nonDurableVnicFallbackDoesNotClaimBaselineWasSaved() = runBlocking {
        WorldEncounterRegistry.clear()
        WorldEncounterRegistry.attachMemoryStore(memory, durable = false)
        val local = listOf(encounter("wifi-1", WorldChannel.WIFI, protocol = "802.11"))
        assertTrue(runCatching {
            InterceptTscmBaselineEngine.capture("fallback", local, nowMs = 10_000L)
        }.isFailure)
        assertTrue(memory.recent(5).isEmpty())
    }

    @Test fun nativeWifiFrequencyAndRssiMetadataAreAggregated() = runBlocking {
        val wifiEvidence = WorldEvidence(
            channel = WorldChannel.WIFI,
            grade = WorldEvidenceGrade.OBSERVED,
            sourceId = "android.wifi.scan",
            summary = "Wi-Fi observation",
            observedAt = 10_000L,
            metadata = mapOf("frequencyMhz" to "2437", "rssi_dbm" to "-60")
        )
        val result = InterceptTscmBaselineEngine.capture(
            "wifi-lab",
            listOf(WorldEncounter(id = "wifi-target", domain = WorldDomain.NETWORK, evidence = listOf(wifiEvidence))),
            nowMs = 10_000L
        )
        assertEquals(2_437_000_000L, result.signatures.single().frequencyBucketHz)
        assertEquals(-60.0, result.signatures.single().meanRssiDbm!!, 0.001)
    }

}
