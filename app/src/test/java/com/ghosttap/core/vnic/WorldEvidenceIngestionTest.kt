package com.ghosttap.core.vnic

import org.junit.Assert.*
import org.junit.Test

class WorldEvidenceIngestionTest {
    @Test fun remoteReferenceKeepsProviderAndSeparateSourceAndRetrievalTimes() {
        WorldEncounterRegistry.clear()
        try {
            val sourceTime = 1_700_000_000_000L
            val retrievedTime = sourceTime + 60_000L
            val evidence = WorldEvidence(
                channel = WorldChannel.HTTP_API,
                grade = WorldEvidenceGrade.REFERENCE,
                sourceId = "test.public-feed",
                summary = "Public feed snapshot",
                confidence = 0.9
            )
            val encounter = WorldEvidenceIngestion.publish(
                targetId = "public:test-feed",
                domain = WorldDomain.ENERGY,
                evidence = evidence,
                provenance = EvidenceProvenance(
                    sourceFamily = "intercept.public-space-weather",
                    acquisition = "remote-public-api",
                    sourceUri = "https://example.org/feed.json",
                    sourceRevision = "test-revision",
                    sourceObservedAtMs = sourceTime,
                    retrievedAtMs = retrievedTime
                )
            )
            val stored = encounter.evidence.single()
            assertEquals(sourceTime, stored.observedAt)
            assertEquals("intercept.public-space-weather", stored.metadata["provenance.source_family"])
            assertEquals("remote-public-api", stored.metadata["provenance.acquisition"])
            assertEquals(retrievedTime.toString(), stored.metadata["provenance.retrieved_at_ms"])
            assertEquals("https://example.org/feed.json", stored.metadata["provenance.source_uri"])
            assertEquals("test-revision", stored.metadata["provenance.source_revision"])
            assertEquals("UNKNOWN", encounter.identity)
            assertFalse(encounter.isIdentityConfirmed)
        } finally {
            WorldEncounterRegistry.clear()
        }
    }

    @Test fun intakeDoesNotPromoteReferenceToPhysicalObservation() {
        WorldEncounterRegistry.clear()
        try {
            val encounter = WorldEvidenceIngestion.publish(
                targetId = "remote:receiver",
                domain = WorldDomain.RADIO,
                evidence = WorldEvidence(
                    channel = WorldChannel.REPOSITORY,
                    grade = WorldEvidenceGrade.REFERENCE,
                    sourceId = "remote.receiver.directory",
                    summary = "Receiver directory entry"
                ),
                provenance = EvidenceProvenance(
                    sourceFamily = "intercept.remote-receiver-directory",
                    acquisition = "remote-directory"
                ),
                candidateLabel = "Possible KiwiSDR receiver",
                candidateConfidence = 0.8
            )
            assertEquals(WorldEvidenceGrade.REFERENCE, encounter.evidence.single().grade)
            assertFalse(encounter.evidence.single().isPhysicalWorldEvidence)
            assertEquals("UNKNOWN", encounter.identity)
            assertEquals("Possible KiwiSDR receiver", encounter.leadingCandidate()?.label)
        } finally {
            WorldEncounterRegistry.clear()
        }
    }

    @Test fun identityProofCannotEnterIntakeWithoutVerifiedGrade() {
        val error = runCatching {
            WorldEvidenceIngestion.publish(
                targetId = "target",
                domain = WorldDomain.DEVICE,
                evidence = WorldEvidence(
                    channel = WorldChannel.BLE,
                    grade = WorldEvidenceGrade.OBSERVED,
                    sourceId = "test.adapter",
                    summary = "Observed device",
                    identityProof = true
                ),
                provenance = EvidenceProvenance(
                    sourceFamily = "android-native",
                    acquisition = "live-scan"
                )
            )
        }.exceptionOrNull()
        assertNotNull(error)
        assertTrue(error?.message.orEmpty().contains("VERIFIED"))
    }

    @Test fun nonHttpsProviderUrlIsRejected() {
        val error = runCatching {
            EvidenceProvenance(
                sourceFamily = "external",
                acquisition = "api",
                sourceUri = "http://example.org/feed"
            )
        }.exceptionOrNull()
        assertNotNull(error)
    }

    @Test fun sourceNamesAndTargetIdsMustBeBoundedAndMachineSafe() {
        assertNotNull(runCatching {
            EvidenceProvenance(sourceFamily = "untrusted source", acquisition = "api")
        }.exceptionOrNull())
        assertNotNull(runCatching {
            WorldEvidenceIngestion.publish(
                targetId = "x".repeat(513),
                domain = WorldDomain.DEVICE,
                evidence = WorldEvidence(
                    channel = WorldChannel.OTHER,
                    grade = WorldEvidenceGrade.REFERENCE,
                    sourceId = "test",
                    summary = "bounded input test"
                ),
                provenance = EvidenceProvenance(sourceFamily = "test", acquisition = "fixture")
            )
        }.exceptionOrNull())
    }

    @Test fun oversizedEvidenceMetadataIsRejected() {
        val error = runCatching {
            WorldEvidenceIngestion.publish(
                targetId = "target:bounded-test",
                domain = WorldDomain.DEVICE,
                evidence = WorldEvidence(
                    channel = WorldChannel.OTHER,
                    grade = WorldEvidenceGrade.REFERENCE,
                    sourceId = "test",
                    summary = "oversized metadata test",
                    metadata = mapOf("oversized" to "x".repeat(4097))
                ),
                provenance = EvidenceProvenance(sourceFamily = "test", acquisition = "fixture")
            )
        }.exceptionOrNull()
        assertNotNull(error)
    }
    @Test fun nativeScanTargetFlowsThroughProvenanceAwareIntake() {
        WorldEncounterRegistry.clear()
        try {
            val seenAt = 1_700_000_000_000L
            val target = com.ghosttap.data.ScanTarget(
                id = "ble:test-device",
                name = "Test BLE Device",
                type = com.ghosttap.data.TargetType.BLE,
                identity = mapOf("service_uuid" to "0000180f-0000-1000-8000-00805f9b34fb"),
                lastSeenMs = seenAt,
                likely = "BLE peripheral",
                confidence = "medium"
            )
            val encounter = WorldEncounterRegistry.observeScanTarget(target)
            val evidence = encounter.evidence.single()
            assertEquals(seenAt, evidence.observedAt)
            assertEquals("android.discovery.ble", evidence.metadata["provenance.source_family"])
            assertEquals("android-native-scan", evidence.metadata["provenance.acquisition"])
            assertTrue(evidence.metadata["provenance.retrieved_at_ms"]!!.toLong() >= seenAt)
            assertEquals("UNKNOWN", encounter.identity)
        } finally {
            WorldEncounterRegistry.clear()
        }
    }
}
