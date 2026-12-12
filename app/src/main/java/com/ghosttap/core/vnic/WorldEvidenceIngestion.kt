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
        require(sourceFamily.isNotBlank() && sourceFamily.length <= 128 &&
            sourceFamily.all { it.isLetterOrDigit() || it in "._:-" }) {
            "Evidence provenance requires a bounded, machine-safe source family."
        }
        require(acquisition.isNotBlank() && acquisition.length <= 64 &&
            acquisition.all { it.isLetterOrDigit() || it in "._:-" }) {
            "Evidence provenance requires a bounded, machine-safe acquisition method."
        }
        require(sourceUri == null || (
            sourceUri.length <= 512 && sourceUri.startsWith("https://") &&
                sourceUri.none { it.isWhitespace() || it.isISOControl() }
        )) {
            "External provenance URLs must be bounded HTTPS URLs without whitespace or control characters."
        }
        require(sourceRevision == null || (
            sourceRevision.length <= 128 && sourceRevision.none { it.isWhitespace() || it.isISOControl() }
        )) {
            "Source revision is too long or contains invalid characters."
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
        require(targetId.isNotBlank() && targetId.length <= 512 &&
            targetId.none { it.isISOControl() }) {
            "An evidence target ID is required and must be bounded."
        }
        require(evidence.metadata.size <= 64 &&
            evidence.metadata.all { (key, value) -> key.isNotBlank() && key.length <= 128 && value.length <= 4096 }) {
            "Evidence metadata exceeds the bounded intake schema."
        }
        require(candidateConfidence in 0.0..1.0) { "Candidate confidence must be between 0 and 1." }
        require(candidateRationale.isNotBlank() && candidateRationale.length <= 1000) {
            "Candidate rationale must be non-empty and bounded."
        }
        require(candidateLabel == null || (candidateLabel.isNotBlank() && candidateLabel.length <= 256)) {
            "Candidate labels must be non-empty and bounded."
        }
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
        val encounter = WorldEncounterRegistry.observe(
            targetId = targetId,
            domain = domain,
            evidence = normalized,
            candidateLabel = candidateLabel,
            candidateConfidence = candidateConfidence,
            candidateRationale = candidateRationale
        )
        ProviderRuntimeRegistry.noteEvidence(
            sourceFamily = provenance.sourceFamily,
            grade = normalized.grade,
            summary = normalized.summary,
            sourceId = normalized.sourceId,
            metadata = normalized.metadata
        )
        return encounter
    }
}
