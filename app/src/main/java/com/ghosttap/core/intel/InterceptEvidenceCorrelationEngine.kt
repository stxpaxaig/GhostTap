package com.ghosttap.core.intel

import com.ghosttap.core.vnic.WorldEncounter
import com.ghosttap.core.vnic.WorldEvidence
import kotlin.math.abs

/**
 * Conservative cross-domain evidence correlation adapted from iNTERCEPT's
 * observation/correlation/TSCM workflows.
 *
 * Links describe shared evidence context only. They never merge encounters,
 * identify a device, or promote evidence grades.
 */
enum class InterceptCorrelationKind {
    SHARED_FINGERPRINT,
    COINCIDENT_FREQUENCY,
    SHARED_PROTOCOL_CONTEXT
}

data class InterceptEvidenceLink(
    val leftEncounterId: String,
    val rightEncounterId: String,
    val kind: InterceptCorrelationKind,
    val confidence: Double,
    val supportingEvidenceIds: Set<String>,
    val explanation: String
)

object InterceptEvidenceCorrelationEngine {
    const val SOURCE_REVISION = "d1a655e41123ee25d5b2179d7706be90cbd568b7"
    private const val DEFAULT_WINDOW_MS = 120_000L
    private const val MAX_LINKS = 100

    fun correlate(
        encounters: List<WorldEncounter>,
        nowMs: Long = System.currentTimeMillis(),
        windowMs: Long = DEFAULT_WINDOW_MS
    ): List<InterceptEvidenceLink> {
        require(nowMs > 0L) { "nowMs must be positive." }
        require(windowMs in 1_000L..3_600_000L) { "Correlation window must be between 1 second and 1 hour." }

        data class Observation(val encounterId: String, val evidence: WorldEvidence)
        val observations = encounters.flatMap { encounter ->
            encounter.evidence
                .filter { nowMs - it.observedAt in 0..windowMs }
                .map { Observation(encounter.id, it) }
        }
        val links = LinkedHashMap<String, InterceptEvidenceLink>()

        fun add(left: Observation, right: Observation, kind: InterceptCorrelationKind, confidence: Double, explanation: String) {
            if (left.encounterId == right.encounterId || left.evidence.id == right.evidence.id) return
            val first = minOf(left.encounterId, right.encounterId)
            val second = maxOf(left.encounterId, right.encounterId)
            val evidenceIds = setOf(left.evidence.id, right.evidence.id)
            val key = "$first|$second|$kind|" + evidenceIds.sorted().joinToString("|")
            links[key] = InterceptEvidenceLink(first, second, kind, confidence, evidenceIds, explanation)
        }

        observations.mapNotNull { item ->
            item.evidence.fingerprint?.trim()?.takeIf { it.length >= 8 }?.let { it to item }
        }.groupBy({ it.first }, { it.second }).values.forEach { group ->
            for (i in 0 until group.size) for (j in i + 1 until group.size) {
                val a = group[i]
                val b = group[j]
                if (a.encounterId == b.encounterId || a.evidence.sourceId == b.evidence.sourceId) continue
                val bothPhysical = a.evidence.isPhysicalWorldEvidence && b.evidence.isPhysicalWorldEvidence
                add(
                    a, b, InterceptCorrelationKind.SHARED_FINGERPRINT,
                    if (bothPhysical) 0.72 else 0.42,
                    "Independent evidence records share an exact fingerprint. This is a relationship lead, not proof that the encounters are the same physical device."
                )
            }
        }

        observations.mapNotNull { item ->
            item.evidence.metadata["frequency_hz"]?.toLongOrNull()
                ?.takeIf { it > 0L }?.let { it to item }
        }.groupBy({ it.first }, { it.second }).values.forEach { group ->
            for (i in 0 until group.size) for (j in i + 1 until group.size) {
                val a = group[i]
                val b = group[j]
                if (a.encounterId == b.encounterId || a.evidence.channel == b.evidence.channel) continue
                if (abs(a.evidence.observedAt - b.evidence.observedAt) > windowMs) continue
                add(
                    a, b, InterceptCorrelationKind.COINCIDENT_FREQUENCY, 0.38,
                    "Different observation channels reported the same center frequency within the correlation window. Frequency coincidence alone does not establish a common transmitter."
                )
            }
        }

        observations.mapNotNull { item ->
            item.evidence.metadata.entries.firstOrNull {
                it.key.equals("protocol", true) || it.key.equals("protocol_id", true)
            }?.value?.trim()?.lowercase()?.takeIf { it.length >= 3 }?.let { it to item }
        }.groupBy({ it.first }, { it.second }).values.forEach { group ->
            for (i in 0 until group.size) for (j in i + 1 until group.size) {
                val a = group[i]
                val b = group[j]
                if (a.encounterId == b.encounterId || a.evidence.channel == b.evidence.channel) continue
                add(
                    a, b, InterceptCorrelationKind.SHARED_PROTOCOL_CONTEXT, 0.25,
                    "Different channels reference the same protocol label. This describes shared protocol context only, not a device identity or a direct communication link."
                )
            }
        }

        return links.values
            .sortedWith(compareByDescending<InterceptEvidenceLink> { it.confidence }.thenBy { it.leftEncounterId }.thenBy { it.rightEncounterId })
            .take(MAX_LINKS)
    }
}
