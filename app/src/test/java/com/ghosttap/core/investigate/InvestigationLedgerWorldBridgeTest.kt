package com.ghosttap.core.investigate

import com.ghosttap.core.vnic.WorldEncounterRegistry
import com.ghosttap.core.vnic.WorldEvidenceGrade
import org.junit.Assert.*
import org.junit.Test

class InvestigationLedgerWorldBridgeTest {
    @Test fun everyLiveInvestigationFeedsUnknownFirstWorldEncounter() {
        WorldEncounterRegistry.clear()
        InvestigationLedger.clear()
        try {
            val report = FindingsReport(
                targetLabel = "Nearby peripheral",
                targetKind = "Bluetooth device",
                believedIdentity = "UNKNOWN",
                confidence = Confidence.LOW,
                evidence = listOf("Heart Rate service UUID observed"),
                capabilities = emptyList(),
                risks = emptyList(),
                connectLabel = "Connect to this device",
                stateChanging = false,
                answeredHandshake = false,
                targetId = "ble:test-peripheral",
                source = InvestigationSource.BLE,
                identityCandidate = "Possible heart-rate sensor"
            )
            InvestigationLedger.upsert(report)

            val encounter = WorldEncounterRegistry.get("ble:test-peripheral")
            assertNotNull(encounter)
            assertEquals("UNKNOWN", encounter!!.identity)
            assertEquals(WorldEvidenceGrade.OBSERVED, encounter.evidence.single().grade)
            assertEquals("Possible heart-rate sensor", encounter.leadingCandidate()?.label)
        } finally {
            InvestigationLedger.clear()
            WorldEncounterRegistry.clear()
        }
    }

    @Test fun virtualEsp32InvestigationRemainsSimulationEvidence() {
        WorldEncounterRegistry.clear()
        InvestigationLedger.clear()
        try {
            val report = FindingsReport(
                targetLabel = "Virtual ESP32-C6",
                targetKind = "Embedded device",
                believedIdentity = "UNKNOWN",
                confidence = Confidence.LOW,
                evidence = listOf("Simulator returned expected response"),
                capabilities = emptyList(),
                risks = emptyList(),
                connectLabel = "Open simulator",
                stateChanging = false,
                answeredHandshake = true,
                targetId = "virtual-esp32-c6:test",
                source = InvestigationSource.VIRTUAL_ESP32
            )
            InvestigationLedger.add(report)

            val encounter = WorldEncounterRegistry.get("virtual-esp32-c6:test")
            assertNotNull(encounter)
            assertEquals(WorldEvidenceGrade.SIMULATED, encounter!!.evidence.single().grade)
            assertEquals("UNKNOWN", encounter.identity)
        } finally {
            InvestigationLedger.clear()
            WorldEncounterRegistry.clear()
        }
    }
}
