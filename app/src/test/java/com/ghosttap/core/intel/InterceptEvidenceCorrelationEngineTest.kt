package com.ghosttap.core.intel

import com.ghosttap.core.vnic.WorldChannel
import com.ghosttap.core.vnic.WorldDomain
import com.ghosttap.core.vnic.WorldEncounter
import com.ghosttap.core.vnic.WorldEvidence
import com.ghosttap.core.vnic.WorldEvidenceGrade
import org.junit.Assert.*
import org.junit.Test

class InterceptEvidenceCorrelationEngineTest {
    private fun encounter(
        id: String,
        channel: WorldChannel,
        grade: WorldEvidenceGrade = WorldEvidenceGrade.OBSERVED,
        fingerprint: String? = null,
        metadata: Map<String, String> = emptyMap(),
        observedAt: Long = 1_000_000L,
        sourceId: String = "provider.$id"
    ) = WorldEncounter(
        id = id,
        domain = WorldDomain.RADIO,
        evidence = listOf(
            WorldEvidence(
                channel = channel,
                grade = grade,
                sourceId = sourceId,
                summary = "Test observation for $id",
                fingerprint = fingerprint,
                observedAt = observedAt,
                metadata = metadata
            )
        )
    )

    @Test fun exactFingerprintAcrossIndependentSourcesCreatesUnconfirmedLink() {
        val links = InterceptEvidenceCorrelationEngine.correlate(
            listOf(
                encounter("target-a", WorldChannel.BLE, fingerprint = "sha256:0123456789", sourceId = "ble.adapter"),
                encounter("target-b", WorldChannel.WIFI, fingerprint = "sha256:0123456789", sourceId = "wifi.adapter")
            ),
            nowMs = 1_000_000L
        )
        val link = links.single { it.kind == InterceptCorrelationKind.SHARED_FINGERPRINT }
        assertEquals(setOf("target-a", "target-b"), setOf(link.leftEncounterId, link.rightEncounterId))
        assertEquals(0.72, link.confidence, 0.001)
        assertTrue(link.explanation.contains("not proof"))
    }

    @Test fun matchingFingerprintFromSameProviderIsNotIndependentEvidence() {
        val links = InterceptEvidenceCorrelationEngine.correlate(
            listOf(
                encounter("target-a", WorldChannel.BLE, fingerprint = "sha256:0123456789", sourceId = "same.provider"),
                encounter("target-b", WorldChannel.BLE, fingerprint = "sha256:0123456789", sourceId = "same.provider")
            ),
            nowMs = 1_000_000L
        )
        assertTrue(links.isEmpty())
    }

    @Test fun referenceEvidenceProducesLowerConfidenceThanPhysicalObservations() {
        val links = InterceptEvidenceCorrelationEngine.correlate(
            listOf(
                encounter("target-a", WorldChannel.HTTP_API, WorldEvidenceGrade.REFERENCE, "catalog:0123456789", sourceId = "remote.a"),
                encounter("target-b", WorldChannel.REPOSITORY, WorldEvidenceGrade.REFERENCE, "catalog:0123456789", sourceId = "remote.b")
            ),
            nowMs = 1_000_000L
        )
        assertEquals(0.42, links.single().confidence, 0.001)
    }

    @Test fun sameFrequencyAcrossDifferentChannelsCreatesContextOnlyLink() {
        val links = InterceptEvidenceCorrelationEngine.correlate(
            listOf(
                encounter("target-a", WorldChannel.BLE, metadata = mapOf("frequency_hz" to "433920000")),
                encounter("target-b", WorldChannel.SUB_GHZ, metadata = mapOf("frequency_hz" to "433920000"))
            ),
            nowMs = 1_000_000L
        )
        assertTrue(links.any { it.kind == InterceptCorrelationKind.COINCIDENT_FREQUENCY })
        assertTrue(links.all { it.confidence < 0.5 })
    }

    @Test fun staleEvidenceAndSameEncounterAreExcluded() {
        val links = InterceptEvidenceCorrelationEngine.correlate(
            listOf(
                encounter("target-a", WorldChannel.BLE, fingerprint = "sha256:0123456789", observedAt = 1L),
                encounter("target-b", WorldChannel.WIFI, fingerprint = "sha256:0123456789", observedAt = 1_000_000L)
            ),
            nowMs = 1_000_000L,
            windowMs = 60_000L
        )
        assertTrue(links.isEmpty())
    }

    @Test fun protocolLabelsAreContextNotIdentity() {
        val links = InterceptEvidenceCorrelationEngine.correlate(
            listOf(
                encounter("target-a", WorldChannel.BLE, metadata = mapOf("protocol" to "zigbee")),
                encounter("target-b", WorldChannel.IEEE_802154, metadata = mapOf("protocol" to "zigbee"))
            ),
            nowMs = 1_000_000L
        )
        val link = links.single { it.kind == InterceptCorrelationKind.SHARED_PROTOCOL_CONTEXT }
        assertEquals(0.25, link.confidence, 0.001)
        assertTrue(link.explanation.contains("not a device identity"))
    }
}
