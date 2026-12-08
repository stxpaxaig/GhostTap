package com.ghosttap.core.vnic

import com.ghosttap.core.CapabilityRegistry
import java.util.UUID

/**
 * The shared world-encounter model for Ghost Tap.
 *
 * Every target starts UNKNOWN. Stored knowledge may rank candidates, but only
 * fresh evidence from the current encounter can support a current identity.
 * This model deliberately distinguishes references, hypotheses, simulations,
 * observations, connections and verified outcomes.
 */
enum class WorldDomain {
    UNKNOWN, RADIO, NETWORK, DEVICE, EMBEDDED, COMPUTER, VEHICLE, APPLIANCE,
    SENSOR, INFRASTRUCTURE, SOFTWARE, FIRMWARE, PROTOCOL, ENERGY, SERVICE, OTHER
}

enum class WorldChannel {
    ANDROID_API, WIFI, BLUETOOTH_CLASSIC, BLE, NFC, RFID, INFRARED, SUB_GHZ,
    IEEE_802154, CELLULAR, USB, UART, GPIO, I2C, SPI, ONE_WIRE, CAN, LIN,
    JTAG, SWD, ETHERNET, TCP_UDP, DNS_DHCP, MDNS_NSD, HTTP_API, CAMERA,
    AUDIO, FILE_IMPORT, REPOSITORY, DOCUMENTATION, SIMULATOR, USER_SUPPLIED,
    OTHER
}

/** Evidence grades are intentionally not interchangeable. */
enum class WorldEvidenceGrade {
    HYPOTHESIS, REFERENCE, SIMULATED, OBSERVED, CONNECTED, VERIFIED
}

data class WorldEvidence(
    val id: String = UUID.randomUUID().toString(),
    val channel: WorldChannel,
    val grade: WorldEvidenceGrade,
    val sourceId: String,
    val summary: String,
    val fingerprint: String? = null,
    val observedAt: Long = System.currentTimeMillis(),
    val confidence: Double = 0.5,
    val metadata: Map<String, String> = emptyMap()
) {
    init {
        require(sourceId.isNotBlank()) { "Evidence must identify its source." }
        require(summary.isNotBlank()) { "Evidence must have a summary." }
        require(confidence in 0.0..1.0) { "Evidence confidence must be between 0 and 1." }
    }

    val isPhysicalWorldEvidence: Boolean
        get() = grade == WorldEvidenceGrade.OBSERVED ||
            grade == WorldEvidenceGrade.CONNECTED || grade == WorldEvidenceGrade.VERIFIED
}

data class WorldIdentityCandidate(
    val id: String = UUID.randomUUID().toString(),
    val label: String,
    val manufacturer: String? = null,
    val model: String? = null,
    val protocol: String? = null,
    val confidence: Double,
    val supportingEvidenceIds: Set<String>,
    val rationale: String
) {
    init {
        require(label.isNotBlank())
        require(confidence in 0.0..1.0)
        require(supportingEvidenceIds.isNotEmpty()) {
            "An identity candidate must cite evidence from this encounter."
        }
        require(rationale.isNotBlank())
    }
}

data class WorldEncounter(
    val id: String = UUID.randomUUID().toString(),
    val startedAt: Long = System.currentTimeMillis(),
    val domain: WorldDomain = WorldDomain.UNKNOWN,
    val identity: String = "UNKNOWN",
    val manufacturer: String? = null,
    val model: String? = null,
    val protocol: String? = null,
    val evidence: List<WorldEvidence> = emptyList(),
    val candidates: List<WorldIdentityCandidate> = emptyList(),
    val confirmedByEvidenceId: String? = null,
    val notes: List<String> = emptyList()
) {
    val isIdentityConfirmed: Boolean
        get() = identity != "UNKNOWN" &&
            confirmedByEvidenceId != null &&
            evidence.any {
                it.id == confirmedByEvidenceId &&
                    it.grade == WorldEvidenceGrade.VERIFIED &&
                    it.isPhysicalWorldEvidence
            }

    /** Best-supported lead, not a confirmed identity. */
    fun leadingCandidate(): WorldIdentityCandidate? =
        candidates.filter { candidate ->
            candidate.supportingEvidenceIds.all { id -> evidence.any { it.id == id } }
        }.maxByOrNull { it.confidence }

    fun addEvidence(item: WorldEvidence): WorldEncounter {
        require(evidence.none { it.id == item.id }) { "Evidence IDs must be unique within an encounter." }
        return copy(evidence = evidence + item)
    }

    fun addCandidate(candidate: WorldIdentityCandidate): WorldEncounter {
        require(candidate.supportingEvidenceIds.all { id -> evidence.any { it.id == id } }) {
            "Candidate evidence must belong to this encounter."
        }
        return copy(candidates = candidates.filterNot { it.id == candidate.id } + candidate)
    }

    /**
     * Identity can only be promoted by VERIFIED evidence from this encounter.
     * A reference, visual resemblance, simulator result or candidate score
     * can never confirm the physical target.
     */
    fun confirmIdentity(
        candidateId: String,
        verificationEvidenceId: String
    ): WorldEncounter {
        val candidate = candidates.firstOrNull { it.id == candidateId }
            ?: error("Unknown identity candidate.")
        val verification = evidence.firstOrNull { it.id == verificationEvidenceId }
            ?: error("Verification evidence is not part of this encounter.")
        require(verification.grade == WorldEvidenceGrade.VERIFIED && verification.isPhysicalWorldEvidence) {
            "Only verified physical-world evidence can confirm an encountered target."
        }
        require(verificationEvidenceId in candidate.supportingEvidenceIds) {
            "The candidate must explicitly cite the evidence used to verify it."
        }
        require(candidate.supportingEvidenceIds.any { id -> evidence.any { it.id == id && it.isPhysicalWorldEvidence } }) {
            "Identity candidate lacks physical-world evidence."
        }
        return copy(
            identity = candidate.label,
            manufacturer = candidate.manufacturer,
            model = candidate.model,
            protocol = candidate.protocol,
            confirmedByEvidenceId = verificationEvidenceId
        )
    }
}

/** A live view of what Ghost Tap can actually invoke right now. */
data class WorldCapabilityDescriptor(
    val id: String,
    val title: String,
    val domain: String,
    val description: String,
    val inputs: List<String>,
    val outputs: List<String>,
    val requirements: List<String>,
    val riskLevel: String,
    val sourceMethod: String,
    val verifiedOnHardware: Boolean
)

object WorldCapabilitySurface {
    /**
     * CapabilityRegistry remains the single source of truth. This is a
     * descriptive projection, not a second registry or a list of fake tools.
     */
    fun snapshot(): List<WorldCapabilityDescriptor> =
        CapabilityRegistry.all().map { capability ->
            WorldCapabilityDescriptor(
                id = capability.id,
                title = capability.title,
                domain = capability.category,
                description = capability.detail,
                inputs = capability.inputs,
                outputs = capability.outputs,
                requirements = capability.preconditions,
                riskLevel = capability.riskLevel,
                sourceMethod = capability.sourceMethod,
                verifiedOnHardware = capability.verified
            )
        }
}

/**
 * Retains encounter evidence in the existing VNIC memory database.
 * Hypotheses and external references remain episodic leads; only explicitly
 * verified physical-world evidence is eligible for semantic memory.
 */
class WorldEncounterMemory(private val memory: VnicMemoryStore) {
    suspend fun retain(encounter: WorldEncounter) {
        memory.remember(
            VnicMemoryRecord(
                type = VnicMemoryClass.EPISODIC,
                content = "World encounter ${encounter.id}: ${encounter.identity}; domain=${encounter.domain}; evidence=${encounter.evidence.size}; candidates=${encounter.candidates.size}",
                context = encounter.evidence.joinToString(" | ") {
                    "${it.channel}/${it.grade}/${it.sourceId}: ${it.summary.take(240)}"
                },
                confidence = encounter.evidence.maxOfOrNull { it.confidence } ?: 0.0,
                ts = encounter.startedAt
            )
        )

        encounter.evidence
            .filter { it.grade == WorldEvidenceGrade.VERIFIED && it.isPhysicalWorldEvidence }
            .forEach { evidence ->
                memory.remember(
                    VnicMemoryRecord(
                        type = VnicMemoryClass.SEMANTIC,
                        content = "Verified world evidence: ${encounter.identity} — ${evidence.summary}",
                        context = "encounter=${encounter.id}; channel=${evidence.channel}; source=${evidence.sourceId}; fingerprint=${evidence.fingerprint.orEmpty()}",
                        confidence = evidence.confidence,
                        ts = evidence.observedAt
                    )
                )
            }
    }
}


/**
 * Feeds a real-world encounter into the existing VNIC cognition loop.
 * This is an adapter into the current brain, not a second reasoning engine.
 * Unknown remains the subject until current evidence earns a confirmed name.
 */
suspend fun VnicCore.processEncounter(
    encounter: WorldEncounter,
    capabilities: List<VnicCapabilityInfo> = emptyList(),
    executor: VnicExecutor? = null,
    bringUp: VnicBringUpPort? = null
): VnicCycleResult {
    val subject = if (encounter.isIdentityConfirmed) {
        encounter.identity
    } else {
        "Unknown ${encounter.domain.name.lowercase()} encounter"
    }
    val evidenceText = encounter.evidence.joinToString("\\n") { item ->
        "- ${item.channel} [${item.grade}] from ${item.sourceId}: ${item.summary}"
    }.ifBlank { "- No observations have been attached yet." }
    val candidateText = encounter.candidates.joinToString("\\n") { candidate ->
        "- Candidate only: ${candidate.label} (confidence ${"%.2f".format(candidate.confidence)}): ${candidate.rationale}"
    }
    val text = buildString {
        appendLine("Current world encounter ID: ${encounter.id}")
        appendLine("Current identity: ${encounter.identity}")
        appendLine("Domain: ${encounter.domain}")
        appendLine("Current encounter evidence:")
        appendLine(evidenceText)
        if (candidateText.isNotBlank()) {
            appendLine("Unconfirmed identity candidates:")
            appendLine(candidateText)
        }
        if (encounter.notes.isNotEmpty()) {
            appendLine("Investigation notes: ${encounter.notes.joinToString("; ")}")
        }
    }
    val confidence = encounter.evidence
        .filter { it.isPhysicalWorldEvidence }
        .maxOfOrNull { it.confidence } ?: 0.0

    return process(
        observation = VnicObservation(
            subject = subject,
            text = text,
            source = "world-encounter:${encounter.id}",
            confidence = confidence
        ),
        capabilities = capabilities,
        executor = executor,
        bringUp = bringUp
    )
}
