package com.ghosttap.core.vnic

/**
 * Android application's adapter from portable VNIC research findings into
 * Ghost Tap's canonical world-evidence intake. The shared cognition core
 * depends only on VnicEvidenceSink and never calls Android-owned globals.
 */
object AndroidVnicEvidenceSink : VnicEvidenceSink {
    override fun publishResearchFinding(observation: VnicObservation, finding: VnicFinding) {
        val isRepository = finding.url.contains("github.com", ignoreCase = true) ||
            finding.url.contains("gitlab.com", ignoreCase = true) ||
            finding.source.contains("repository", ignoreCase = true)
        val safeUrl = finding.url.substringBefore("?").substringBefore("#")
        val referenceId = safeUrl.ifBlank { finding.title }.take(600)
        WorldEvidenceIngestion.publish(
            targetId = "reference:$referenceId",
            domain = if (observation.text.contains("protocol", ignoreCase = true) ||
                observation.text.contains("firmware", ignoreCase = true) ||
                observation.text.contains("device", ignoreCase = true)
            ) WorldDomain.PROTOCOL else WorldDomain.SOFTWARE,
            evidence = WorldEvidence(
                channel = if (isRepository) WorldChannel.REPOSITORY else WorldChannel.DOCUMENTATION,
                grade = WorldEvidenceGrade.REFERENCE,
                sourceId = finding.source,
                summary = "${finding.title} — ${finding.snippet}".take(800),
                fingerprint = safeUrl.ifBlank { finding.title },
                confidence = finding.confidence.coerceIn(0.0, 1.0),
                metadata = mapOf(
                    "url" to safeUrl,
                    "sourceMarkedVerified" to finding.verified.toString()
                )
            ),
            provenance = EvidenceProvenance(
                sourceFamily = if (isRepository) "vnic.research.repository" else "vnic.research.documentation",
                acquisition = "external-research-reference",
                sourceUri = safeUrl.takeIf { it.startsWith("https://") }
            )
        )
    }
}
