package com.ghosttap.core.vnic

import com.ghosttap.data.ScanTarget
import com.ghosttap.data.TargetType
import org.junit.Assert.*
import org.junit.Test
import kotlinx.coroutines.runBlocking

class WorldEncounterTest {
    @Test fun everyEncounterStartsUnknown() {
        val encounter = WorldEncounter()
        assertEquals("UNKNOWN", encounter.identity)
        assertFalse(encounter.isIdentityConfirmed)
        assertNull(encounter.leadingCandidate())
    }

    @Test fun referenceAndSimulationCannotConfirmPhysicalIdentity() {
        val reference = WorldEvidence(
            channel = WorldChannel.REPOSITORY,
            grade = WorldEvidenceGrade.REFERENCE,
            sourceId = "vendor-docs",
            summary = "Documentation describes Model X"
        )
        val encounter = WorldEncounter().addEvidence(reference)
        val candidate = WorldIdentityCandidate(
            label = "Model X",
            confidence = 0.95,
            supportingEvidenceIds = setOf(reference.id),
            rationale = "Reference documentation only"
        )
        val withCandidate = encounter.addCandidate(candidate)
        val simulated = WorldEvidence(
            channel = WorldChannel.SIMULATOR,
            grade = WorldEvidenceGrade.SIMULATED,
            sourceId = "c6-lab",
            summary = "Simulated response matched expected frame"
        )
        val withSimulation = withCandidate.addEvidence(simulated)
        val error = runCatching {
            withSimulation.confirmIdentity(candidate.id, simulated.id)
        }.exceptionOrNull()
        assertNotNull(error)
        assertEquals("UNKNOWN", withSimulation.identity)
    }

    @Test fun verifiedPhysicalEvidenceCanConfirmCandidate() {
        val observed = WorldEvidence(
            channel = WorldChannel.BLE,
            grade = WorldEvidenceGrade.OBSERVED,
            sourceId = "android-ble-scan",
            summary = "Advertisement observed with matching service UUID"
        )
        val verified = WorldEvidence(
            channel = WorldChannel.BLE,
            grade = WorldEvidenceGrade.VERIFIED,
            sourceId = "android-gatt-session",
            summary = "Target returned the expected authenticated service response",
            identityProof = true
        )
        val candidate = WorldIdentityCandidate(
            label = "Test peripheral",
            manufacturer = "Example",
            model = "P-1",
            protocol = "BLE GATT",
            confidence = 0.9,
            supportingEvidenceIds = setOf(observed.id, verified.id),
            rationale = "Fresh advertisement and target response"
        )
        val encounter = WorldEncounter()
            .addEvidence(observed)
            .addEvidence(verified)
            .addCandidate(candidate)
            .confirmIdentity(candidate.id, verified.id)

        assertEquals("Test peripheral", encounter.identity)
        assertTrue(encounter.isIdentityConfirmed)
    }

    @Test fun candidateMustReferenceEvidenceFromItsOwnEncounter() {
        val foreign = WorldEvidence(
            channel = WorldChannel.WIFI,
            grade = WorldEvidenceGrade.OBSERVED,
            sourceId = "wifi-scan",
            summary = "Observed access point"
        )
        val candidate = WorldIdentityCandidate(
            label = "Foreign target",
            confidence = 0.7,
            supportingEvidenceIds = setOf(foreign.id),
            rationale = "Evidence from another encounter"
        )
        assertNotNull(runCatching { WorldEncounter().addCandidate(candidate) }.exceptionOrNull())
    }
    @Test fun scanTargetsEnterSharedRegistryAsUnknownAndVnicKeepsRealTargetId() {
        WorldEncounterRegistry.clear()
        try {
            val target = ScanTarget(
                id = "ble:AA:BB:CC:DD:EE:FF",
                name = "Nearby gadget",
                type = TargetType.BLE,
                identity = mapOf("protocol" to "BLE", "advertisedServices" to "180F"),
                likely = "Possible battery device",
                confidence = "High",
                evidence = listOf("Battery service UUID observed")
            )
            val encounter = WorldEncounterRegistry.observeScanTarget(target)
            assertEquals("UNKNOWN", encounter.identity)
            assertEquals("BLE", encounter.evidence.single().channel.name)
            assertEquals("Possible battery device", encounter.leadingCandidate()?.label)

            val observation = encounter.toVnicObservation(target.id, "Investigate its services")
            assertEquals(target.id, observation.subject)
            assertTrue(observation.text.contains("Current identity: UNKNOWN"))
            assertTrue(observation.text.contains("Unconfirmed identity candidates"))
        } finally {
            WorldEncounterRegistry.clear()
        }
    }

    @Test fun repeatedSensorSamplesRefreshOneEvidenceRecordInsteadOfGrowingHistory() {
        WorldEncounterRegistry.clear()
        try {
            val first = ScanTarget(
                id = "sensor:1",
                name = "Motion sensor",
                type = TargetType.SENSOR,
                identity = mapOf("vendor" to "Example", "version" to "1", "power_mA" to "0.2"),
                watchValues = mapOf("values" to "[0.1, 0.2, 0.3]"),
                lastSeenMs = 1_700_000_000_000L
            )
            val second = first.copy(
                watchValues = mapOf("values" to "[0.4, 0.5, 0.6]"),
                lastSeenMs = first.lastSeenMs + 1_000L
            )

            val firstEncounter = WorldEncounterRegistry.observeScanTarget(first)
            val refreshed = WorldEncounterRegistry.observeScanTarget(second)

            assertEquals(1, firstEncounter.evidence.size)
            assertEquals(1, refreshed.evidence.size)
            assertEquals(second.lastSeenMs, refreshed.evidence.single().observedAt)
            assertEquals("UNKNOWN", refreshed.identity)
        } finally {
            WorldEncounterRegistry.clear()
        }
    }

    @Test fun encounterMemoryRetainsEpisodesAndVerifiedFactsWithoutDuplicates() = runBlocking {
        val memory = InMemoryVnicMemory()
        val evidence = WorldEvidence(
            channel = WorldChannel.USB,
            grade = WorldEvidenceGrade.VERIFIED,
            sourceId = "usb-uart-session",
            summary = "The attached adapter returned the expected serial response",
            fingerprint = "usb:vid-pid:serial"
        )
        val encounter = WorldEncounter(domain = WorldDomain.EMBEDDED)
            .addEvidence(evidence)
        val store = WorldEncounterMemory(memory)

        store.retain(encounter)
        store.retain(encounter)

        val counts = memory.counts()
        assertEquals(1, counts[VnicMemoryClass.EPISODIC])
        assertEquals(1, counts[VnicMemoryClass.SEMANTIC])
        val recalled = memory.recall("serial response", limit = 5, type = VnicMemoryClass.EPISODIC)
        assertEquals(1, recalled.size)
        assertTrue(recalled.single().content.contains("expected serial response"))
    }

    @Test fun sameFingerprintCanProgressFromObservedToConnectedToVerified() {
        WorldEncounterRegistry.clear()
        try {
            val first = WorldEvidence(
                channel = WorldChannel.BLE,
                grade = WorldEvidenceGrade.OBSERVED,
                sourceId = "android.discovery.ble",
                summary = "Advertisement received",
                fingerprint = "ble:service:180F"
            )
            val connected = first.copy(
                id = java.util.UUID.randomUUID().toString(),
                grade = WorldEvidenceGrade.CONNECTED,
                sourceId = "android.connection.ble",
                summary = "GATT connection established"
            )
            val verified = first.copy(
                id = java.util.UUID.randomUUID().toString(),
                grade = WorldEvidenceGrade.VERIFIED,
                sourceId = "vnic.execution",
                summary = "Expected device response verified"
            )
            WorldEncounterRegistry.observe("ble:target", WorldDomain.RADIO, first)
            WorldEncounterRegistry.observe("ble:target", WorldDomain.RADIO, connected)
            val result = WorldEncounterRegistry.observe("ble:target", WorldDomain.RADIO, verified)

            assertEquals(3, result.evidence.size)
            assertEquals(
                listOf(
                    WorldEvidenceGrade.OBSERVED,
                    WorldEvidenceGrade.CONNECTED,
                    WorldEvidenceGrade.VERIFIED
                ),
                result.evidence.map { it.grade }
            )
            assertEquals("UNKNOWN", result.identity)
        } finally {
            WorldEncounterRegistry.clear()
        }
    }

    @Test fun connectedScanTargetIsNotMistakenForConfirmedIdentity() {
        WorldEncounterRegistry.clear()
        try {
            val target = ScanTarget(
                id = "usb:7",
                name = "USB serial adapter",
                type = TargetType.USB,
                identity = mapOf("vendorId" to "4292", "productId" to "60000"),
                connected = true
            )
            val encounter = WorldEncounterRegistry.observeScanTarget(target)
            assertEquals(WorldEvidenceGrade.CONNECTED, encounter.evidence.single().grade)
            assertEquals("UNKNOWN", encounter.identity)
            assertFalse(encounter.isIdentityConfirmed)
        } finally {
            WorldEncounterRegistry.clear()
        }
    }

    @Test fun repeatedCandidateAccumulatesEvidenceInsteadOfDuplicatingIdentity() {
        WorldEncounterRegistry.clear()
        try {
            val first = WorldEvidence(
                channel = WorldChannel.BLE,
                grade = WorldEvidenceGrade.OBSERVED,
                sourceId = "ble-scan",
                summary = "Heart Rate service advertised",
                fingerprint = "target-1"
            )
            val second = first.copy(
                id = java.util.UUID.randomUUID().toString(),
                sourceId = "investigation.ble",
                summary = "Heart Rate service and manufacturer data observed"
            )
            WorldEncounterRegistry.observe(
                "target-1", WorldDomain.RADIO, first,
                candidateLabel = "Possible heart-rate sensor",
                candidateConfidence = 0.6
            )
            val result = WorldEncounterRegistry.observe(
                "target-1", WorldDomain.RADIO, second,
                candidateLabel = "Possible heart-rate sensor",
                candidateConfidence = 0.8
            )

            assertEquals(1, result.candidates.size)
            assertEquals(2, result.leadingCandidate()?.supportingEvidenceIds?.size)
            assertEquals(0.8, result.leadingCandidate()?.confidence ?: 0.0, 0.001)
            assertEquals("UNKNOWN", result.identity)
        } finally {
            WorldEncounterRegistry.clear()
        }
    }

    @Test fun externalResearchReferencesAreNotPromotedToSemanticFacts() = runBlocking {
        val memory = InMemoryVnicMemory()
        val encounter = WorldEncounter(domain = WorldDomain.PROTOCOL).addEvidence(
            WorldEvidence(
                channel = WorldChannel.DOCUMENTATION,
                grade = WorldEvidenceGrade.REFERENCE,
                sourceId = "official-documentation",
                summary = "Documentation describes a protocol frame",
                fingerprint = "https://docs.example.invalid/protocol"
            )
        )
        WorldEncounterMemory(memory).retain(encounter)

        val counts = memory.counts()
        assertEquals(1, counts[VnicMemoryClass.EPISODIC])
        assertEquals(0, counts[VnicMemoryClass.SEMANTIC])
        val recalled = memory.recall("protocol frame", limit = 5, type = VnicMemoryClass.EPISODIC)
        assertEquals(1, recalled.size)
        assertTrue(recalled.single().content.contains("protocol frame"))
    }

    @Test fun verifiedConnectivityAloneDoesNotConfirmDeviceIdentity() {
        val observed = WorldEvidence(
            channel = WorldChannel.BLE,
            grade = WorldEvidenceGrade.OBSERVED,
            sourceId = "ble-scan",
            summary = "Advertisement observed"
        )
        val connectedAndVerified = WorldEvidence(
            channel = WorldChannel.BLE,
            grade = WorldEvidenceGrade.VERIFIED,
            sourceId = "gatt-read",
            summary = "A characteristic returned a response",
            identityProof = false
        )
        val candidate = WorldIdentityCandidate(
            label = "Possible smart device",
            confidence = 0.8,
            supportingEvidenceIds = setOf(observed.id, connectedAndVerified.id),
            rationale = "Classifier lead plus a successful read"
        )
        val encounter = WorldEncounter()
            .addEvidence(observed)
            .addEvidence(connectedAndVerified)
            .addCandidate(candidate)

        assertNotNull(
            runCatching {
                encounter.confirmIdentity(candidate.id, connectedAndVerified.id)
            }.exceptionOrNull()
        )
        assertEquals("UNKNOWN", encounter.identity)
    }

    @Test fun confirmedIdentityFlagCannotBeForgedByVerifiedConnectivityEvidence() {
        val evidence = WorldEvidence(
            channel = WorldChannel.USB,
            grade = WorldEvidenceGrade.VERIFIED,
            sourceId = "usb-read",
            summary = "A response was received",
            identityProof = false
        )
        val encounter = WorldEncounter(
            identity = "Claimed device model",
            evidence = listOf(evidence),
            confirmedByEvidenceId = evidence.id
        )
        assertFalse(encounter.isIdentityConfirmed)
    }

    @Test fun laterEvidenceRefinesUnknownDomainWithoutChangingEncounterIdentity() {
        WorldEncounterRegistry.clear()
        try {
            val first = WorldEvidence(
                channel = WorldChannel.OTHER,
                grade = WorldEvidenceGrade.OBSERVED,
                sourceId = "generic-discovery",
                summary = "An electronic target was detected",
                fingerprint = "first-observation"
            )
            val second = WorldEvidence(
                channel = WorldChannel.BLE,
                grade = WorldEvidenceGrade.OBSERVED,
                sourceId = "ble-discovery",
                summary = "BLE advertisement observed",
                fingerprint = "ble-advertisement"
            )
            WorldEncounterRegistry.observe("target:1", WorldDomain.UNKNOWN, first)
            val refined = WorldEncounterRegistry.observe("target:1", WorldDomain.RADIO, second)

            assertEquals(WorldDomain.RADIO, refined.domain)
            assertEquals("UNKNOWN", refined.identity)
            assertEquals(2, refined.evidence.size)
        } finally {
            WorldEncounterRegistry.clear()
        }
    }

    @Test fun anotherChannelFingerprintDoesNotInvalidateConfirmedIdentity() {
        WorldEncounterRegistry.clear()
        try {
            val observed = WorldEvidence(
                channel = WorldChannel.BLE,
                grade = WorldEvidenceGrade.OBSERVED,
                sourceId = "ble-scan",
                summary = "BLE identity candidate observed",
                fingerprint = "ble:device-a"
            )
            val proof = WorldEvidence(
                channel = WorldChannel.BLE,
                grade = WorldEvidenceGrade.VERIFIED,
                sourceId = "ble-authenticated-identification",
                summary = "Authenticated response proves candidate identity",
                fingerprint = "ble:identity-proof-a",
                identityProof = true
            )
            val candidateLabel = "Verified BLE target"
                WorldEncounterRegistry.observe(
                "target:multi-radio",
                WorldDomain.RADIO,
                observed,
                candidateLabel,
                0.8,
                "BLE evidence"
            )
            val withProof = WorldEncounterRegistry.observe(
                "target:multi-radio",
                WorldDomain.RADIO,
                proof,
                candidateLabel,
                0.95,
                "Authenticated identity proof"
            )
            val confirmed = WorldEncounterRegistry.confirmIdentity(
                "target:multi-radio",
                withProof.candidates.single().id,
                proof.id
            )
            assertTrue(confirmed.isIdentityConfirmed)

            val wifi = WorldEvidence(
                channel = WorldChannel.WIFI,
                grade = WorldEvidenceGrade.OBSERVED,
                sourceId = "wifi-scan",
                summary = "A related Wi-Fi broadcast was observed",
                fingerprint = "wifi:ap-1"
            )
            val afterWifi = WorldEncounterRegistry.observe(
                "target:multi-radio",
                WorldDomain.NETWORK,
                wifi
            )

            assertEquals("Verified BLE target", afterWifi.identity)
            assertTrue(afterWifi.isIdentityConfirmed)
        } finally {
            WorldEncounterRegistry.clear()
        }
    }

    @Test fun changedExplicitIdentityProofResetsOldConfirmation() {
        WorldEncounterRegistry.clear()
        try {
            val proofA = WorldEvidence(
                channel = WorldChannel.USB,
                grade = WorldEvidenceGrade.VERIFIED,
                sourceId = "usb-identity-check",
                summary = "First attached unit identity confirmed",
                fingerprint = "usb:unit-a",
                identityProof = true
            )
            val first = WorldEncounterRegistry.observe(
                "usb:port-1",
                WorldDomain.EMBEDDED,
                proofA,
                "Unit A",
                0.99,
                "Identity proof for first unit"
            )
            val confirmed = WorldEncounterRegistry.confirmIdentity(
                "usb:port-1",
                first.candidates.single().id,
                proofA.id
            )
            assertTrue(confirmed.isIdentityConfirmed)

            val proofB = proofA.copy(
                id = java.util.UUID.randomUUID().toString(),
                summary = "A different attached unit identity confirmed",
                fingerprint = "usb:unit-b"
            )
            val afterReplacement = WorldEncounterRegistry.observe(
                "usb:port-1",
                WorldDomain.EMBEDDED,
                proofB,
                "Unit B",
                0.99,
                "Identity proof for replacement unit"
            )

            assertEquals("UNKNOWN", afterReplacement.identity)
            assertFalse(afterReplacement.isIdentityConfirmed)
            assertEquals("Unit B", afterReplacement.leadingCandidate()?.label)
        } finally {
            WorldEncounterRegistry.clear()
        }
    }

}
