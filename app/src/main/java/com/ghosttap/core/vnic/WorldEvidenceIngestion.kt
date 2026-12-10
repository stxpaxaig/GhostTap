package com.ghosttap.core.vnic

/**
 * Provenance supplied by the adapter/provider that produced an observation.
 *
 * Source time and retrieval time are deliberately separate: a remote feed can
 * be old even when Ghost Tap fetched it just now. sourceRevision is useful for
 * pinned repositories, firmware, parser datasets and protocol specifications.
 */
data class EvidenceProvenance(
    val sourceFamily: String,
    val acquisition: String,
    val sourceUri: String? = null,
    val sourceRevision: String? = null,
    val sourceObservedAtMs: Long? = null,
    val retrievedAtMs: Long = System.currentTimeMillis()
) {
    init {
        require(sourceFamily.isNotBlank() && sourceFamily.length <= 128) {
            "Evidence provenance requires a bounded source family."
        }
        require(acquisition.isNotBlank() && acquisition.length <= 64) {
            "Evidence provenance requires a bounded acquisition method."
        }
        require(sourceUri == null || (sourceUri.length <= 512 && sourceUri.startsWith("https://"))) {
            "External provenance URLs must be bounded HTTPS URLs."
        }
        require(sourceRevision == null || sourceRevision.length <= 128) {
            "Source revision is too long."
        }
        require(retrievedAtMs > 0L)
        require(sourceObservedAtMs == null || sourceObservedAtMs > 0L)
    }
}

/**
 * The single evidence intake used by imported captures and external providers.
 *
 * This is intentionally not another registry or memory store. It validates
 * provenance, annotates the canonical WorldEvidence record, and forwards it
 * to WorldEncounterRegistry, which remains the shared encounter/evidence
 * authority consumed by VNIC, investigations and persistent memory.
 *
 * Evidence grades are never upgraded here. A file stays HYPOTHESIS, a public
 * feed stays REFERENCE, a simulator stays SIMULATED, and only a real adapter
 * may submit OBSERVED/CONNECTED evidence. Identity proof is accepted only on
 * VERIFIED evidence and still passes the encounter's existing confirmation
 * rules.
 */
object WorldEvidenceIngestion {
    fun publish(
        targetId: String,
        domain: WorldDomain,
        evidence: WorldEvidence,
        provenance: EvidenceProvenance,
        candidateLabel: String? = null,
        candidateConfidence: Double = 0.25,
        candidateRationale: String = "Unconfirmed discovery lead."
    ): WorldEncounter {
        require(targetId.isNotBlank()) { "An evidence target ID is required." }
        require(!evidence.identityProof || evidence.grade == WorldEvidenceGrade.VERIFIED) {
            "Identity proof requires VERIFIED evidence."
        }
        val metadata = evidence.metadata.toMutableMap().apply {
            put("provenance.source_family", provenance.sourceFamily)
            put("provenance.acquisition", provenance.acquisition)
            put("provenance.retrieved_at_ms", provenance.retrievedAtMs.toString())
            provenance.sourceUri?.let { put("provenance.source_uri", it) }
            provenance.sourceRevision?.let { put("provenance.source_revision", it) }
            provenance.sourceObservedAtMs?.let { put("provenance.source_observed_at_ms", it.toString()) }
        }
        val normalized = evidence.copy(
            observedAt = provenance.sourceObservedAtMs ?: evidence.observedAt,
            metadata = metadata
        )
        return WorldEncounterRegistry.observe(
            targetId = targetId,
            domain = domain,
            evidence = normalized,
            candidateLabel = candidateLabel,
            candidateConfidence = candidateConfidence,
            candidateRationale = candidateRationale
        )
    }
}
