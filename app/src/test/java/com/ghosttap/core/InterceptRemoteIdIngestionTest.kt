package com.ghosttap.core

import com.ghosttap.core.vnic.WorldChannel
import com.ghosttap.core.vnic.WorldDomain
import com.ghosttap.core.vnic.WorldEncounterRegistry
import com.ghosttap.core.vnic.WorldEvidenceGrade
import org.junit.Assert.*
import org.junit.Test

class InterceptRemoteIdIngestionTest {
    @Test fun publishesBleLocationAsObservedVehicleEvidenceWithoutConfirmingIdentity() {
        WorldEncounterRegistry.clear()
        try {
            val location = InterceptRemoteIdMessage.Location(37.7749, -122.4194, 80.0, 12.0, 270.0)
            val encounter = InterceptRemoteIdIngestion.publishLocation(
                location = location, uasId = "SN-TEST-001",
                advertiserAddress = "AA:BB:CC:DD:EE:FF", rssiDbm = -61,
                observedAtMs = 1_700_000_000_000L
            )
            assertEquals(WorldDomain.VEHICLE, encounter.domain)
            assertEquals("UNKNOWN", encounter.identity)
            assertFalse(encounter.isIdentityConfirmed)
            val evidence = encounter.evidence.single()
            assertEquals(WorldChannel.BLE, evidence.channel)
            assertEquals(WorldEvidenceGrade.OBSERVED, evidence.grade)
            assertTrue(evidence.isPhysicalWorldEvidence)
            assertFalse(evidence.identityProof)
            assertEquals("SN-TEST-001", evidence.metadata["uas_id"])
            assertEquals("ASTM F3411 Open Drone ID", evidence.metadata["protocol"])
            assertEquals("phone-native-ble-advertisement", evidence.metadata["provenance.acquisition"])
            assertEquals("37.7749", evidence.metadata["latitude"])
        } finally {
            WorldEncounterRegistry.clear()
        }
    }

    @Test fun anonymousBroadcastUsesPseudonymousEncounterKeyWithoutStoringRawAddress() {
        WorldEncounterRegistry.clear()
        try {
            val encounter = InterceptRemoteIdIngestion.publishLocation(
                InterceptRemoteIdMessage.Location(0.0, 0.0, 0.0, 0.0, 0.0),
                uasId = null, advertiserAddress = "11:22:33:44:55:66",
                rssiDbm = -80, observedAtMs = 1_700_000_000_000L
            )
            val evidence = encounter.evidence.single()
            assertFalse(evidence.metadata.values.contains("11:22:33:44:55:66"))
            assertEquals(20, evidence.metadata["advertiser_address_sha256_prefix"]?.length)
            assertEquals(0.78, evidence.confidence, 0.0001)
            assertEquals("UNKNOWN", encounter.identity)
        } finally {
            WorldEncounterRegistry.clear()
        }
    }
}