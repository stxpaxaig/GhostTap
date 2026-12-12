package com.ghosttap.core.vnic

import com.ghosttap.core.CapabilityRegistry
import com.ghosttap.data.ScanTarget
import com.ghosttap.data.TargetType
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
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
    val metadata: Map<String, String> = emptyMap(),
    /** True only when this response specifically proves the candidate's identity, not merely connectivity. */
    val identityProof: Boolean = false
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
                    it.isPhysicalWorldEvidence &&
                    it.identityProof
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
     * Identity can only be promoted by VERIFIED, explicit identity-proof
     * evidence from this encounter. A connection, ordinary read response,
     * reference, visual resemblance, simulator result or candidate score
     * alone can never confirm the physical target.
     */
    fun confirmIdentity(
        candidateId: String,
        verificationEvidenceId: String
    ): WorldEncounter {
        val candidate = candidates.firstOrNull { it.id == candidateId }
            ?: error("Unknown identity candidate.")
        val verification = evidence.firstOrNull { it.id == verificationEvidenceId }
            ?: error("Verification evidence is not part of this encounter.")
        require(
            verification.grade == WorldEvidenceGrade.VERIFIED &&
                verification.isPhysicalWorldEvidence &&
                verification.identityProof
        ) {
            "Only verified evidence that specifically proves identity can confirm an encountered target."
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
        val evidenceIds = encounter.evidence.joinToString(",") { it.id }
        val evidenceSummary = encounter.evidence.joinToString(" | ") {
            "${it.channel}/${it.grade}: ${it.summary.take(180)}"
        }.take(1800)
        val candidateState = encounter.candidates.joinToString(",") {
            "${it.id}:${it.label}:${"%.3f".format(it.confidence)}"
        }
        // Put safe evidence summaries in searchable content as well as
        // provenance context. VNIC recall searches content, not context.
        val episodeContent = "World encounter ${encounter.id}: ${encounter.identity}; domain=${encounter.domain}; evidenceIds=$evidenceIds; observations=$evidenceSummary; candidates=$candidateState"
        val previousEpisodes = memory.recall(encounter.id, limit = 50, type = VnicMemoryClass.EPISODIC)
        if (previousEpisodes.none { it.content == episodeContent }) {
            memory.remember(
                VnicMemoryRecord(
                    type = VnicMemoryClass.EPISODIC,
                    content = episodeContent,
                    context = encounter.evidence.joinToString(" | ") {
                        "${it.channel}/${it.grade}/${it.sourceId}: ${it.summary.take(240)}; fingerprint=${it.fingerprint.orEmpty()}; metadata=${it.metadata.entries.joinToString(", ") { pair -> "${pair.key}=${pair.value}" }}"
                    },
                    confidence = encounter.evidence.maxOfOrNull { it.confidence } ?: 0.0,
                    ts = encounter.evidence.maxOfOrNull { it.observedAt } ?: encounter.startedAt
                )
            )
        }

        encounter.evidence
            .filter { it.grade == WorldEvidenceGrade.VERIFIED && it.isPhysicalWorldEvidence }
            .forEach { evidence ->
                val semanticContent = "Verified world evidence [${evidence.id}] for ${encounter.identity}: ${evidence.summary}"
                val previousFacts = memory.recall(evidence.id, limit = 20, type = VnicMemoryClass.SEMANTIC)
                if (previousFacts.none { it.content == semanticContent }) {
                    memory.remember(
                        VnicMemoryRecord(
                            type = VnicMemoryClass.SEMANTIC,
                            content = semanticContent,
                            context = "encounter=${encounter.id}; channel=${evidence.channel}; source=${evidence.sourceId}; fingerprint=${evidence.fingerprint.orEmpty()}",
                            confidence = evidence.confidence,
                            ts = evidence.observedAt
                        )
                    )
                }
            }
    }
}


/**
 * Turns current encounter evidence into the observation consumed by VNIC.
 * Additional user context is appended, but never replaces the evidence.
 */
fun WorldEncounter.toVnicObservation(targetId: String, additionalContext: String? = null): VnicObservation {
    require(targetId.isNotBlank()) { "VNIC needs the real target ID for bring-up routing." }
    val evidenceText = evidence.joinToString("\\n") { item ->
        val metadata = item.metadata.entries.joinToString(", ") { "${it.key}=${it.value}" }
        "- ${item.channel} [${item.grade}] from ${item.sourceId}: ${item.summary}" +
            (item.fingerprint?.let { " (fingerprint: ${it.take(240)})" } ?: "") +
            (metadata.takeIf { it.isNotBlank() }?.let { " (metadata: $it)" } ?: "")
    }.ifBlank { "- No observations have been attached yet." }
    val candidateText = candidates.joinToString("\\n") { candidate ->
        "- Unconfirmed candidate only: ${candidate.label} (confidence ${"%.2f".format(candidate.confidence)}): ${candidate.rationale}"
    }
    val text = buildString {
        appendLine("Current world encounter ID: $id")
        appendLine("Current identity: $identity")
        appendLine("Domain: $domain")
        appendLine("Current encounter evidence:")
        appendLine(evidenceText)
        if (candidateText.isNotBlank()) {
            appendLine("Unconfirmed identity candidates:")
            appendLine(candidateText)
        }
        if (notes.isNotEmpty()) appendLine("Investigation notes: ${notes.joinToString("; ")}")
        if (!additionalContext.isNullOrBlank()) {
            appendLine("Additional user request: $additionalContext")
        }
    }
    val confidence = evidence.filter { it.isPhysicalWorldEvidence }
        .maxOfOrNull { it.confidence } ?: 0.0
    return VnicObservation(targetId, text, "world-encounter:$id", confidence)
}

/**
 * Shared in-process encounter index. All discovery providers publish into
 * this one index so Wi-Fi, BLE, USB, NFC, NSD and future adapters feed the
 * same world model. The persistent history is retained by VNIC memory.
 */
object WorldEncounterRegistry {
    private val encounters = ConcurrentHashMap<String, WorldEncounter>()
    @Volatile private var persistenceScope: CoroutineScope? = null
    @Volatile private var retainEncounter: (suspend (WorldEncounter) -> Unit)? = null
    @Volatile private var persistentMemory: VnicMemoryStore? = null
    @Volatile private var persistentMemoryDurable: Boolean = false

    // Polling providers (especially Android sensors) refresh observation times
    // on every callback. Those timestamps describe freshness, not a new fact;
    // they must not turn one stable target into an unbounded evidence list.
    private val volatileObservationMetadataKeys = setOf(
        "provenance.retrieved_at_ms",
        "provenance.source_observed_at_ms"
    )

    private fun sameStableMetadata(
        first: Map<String, String>,
        second: Map<String, String>
    ): Boolean =
        first.filterKeys { it !in volatileObservationMetadataKeys } ==
            second.filterKeys { it !in volatileObservationMetadataKeys }

    /**
     * Attach the existing VNIC memory store. Encounters discovered before
     * VNIC initialization are replayed into memory as soon as it attaches.
     */
    fun attachPersistence(
        scope: CoroutineScope,
        retain: suspend (WorldEncounter) -> Unit
    ) {
        val snapshot = synchronized(this) {
            persistenceScope = scope
            retainEncounter = retain
            encounters.values.toList()
        }
        snapshot.forEach(::persist)
    }

    /** Attach the existing VNIC store for durable baseline and investigation records. */
    fun attachMemoryStore(memory: VnicMemoryStore, durable: Boolean = true) {
        persistentMemory = memory
        persistentMemoryDurable = durable
    }

    /** Write through to the one existing VNIC memory store; null means VNIC is not attached. */
    suspend fun rememberMemoryRecord(record: VnicMemoryRecord): Long? =
        if (persistentMemoryDurable) persistentMemory?.remember(record) else null

    /** Recall from the same VNIC memory store used by cognition and encounter retention. */
    suspend fun recallMemoryRecords(
        query: String,
        limit: Int = 5,
        type: VnicMemoryClass? = null
    ): List<VnicMemoryRecord> =
        if (persistentMemoryDurable) persistentMemory?.recall(query, limit, type) ?: emptyList() else emptyList()

    private fun persist(encounter: WorldEncounter) {
        val scope = persistenceScope ?: return
        val retain = retainEncounter ?: return
        scope.launch {
            runCatching { retain(encounter) }
        }
    }

    @Synchronized
    fun observe(
        targetId: String,
        domain: WorldDomain,
        evidence: WorldEvidence,
        candidateLabel: String? = null,
        candidateConfidence: Double = 0.25,
        candidateRationale: String = "Unconfirmed discovery lead."
    ): WorldEncounter {
        require(targetId.isNotBlank())
        val current = encounters[targetId] ?: WorldEncounter(domain = domain)
        val previous = evidence.fingerprint?.let { fingerprint ->
            current.evidence.firstOrNull {
                it.channel == evidence.channel &&
                    it.fingerprint == fingerprint &&
                    it.grade == evidence.grade &&
                    it.sourceId == evidence.sourceId &&
                    it.summary == evidence.summary &&
                    sameStableMetadata(it.metadata, evidence.metadata) &&
                    it.identityProof == evidence.identityProof
            }
        }
        val activeEvidence = previous ?: evidence
        // Refresh the existing evidence record in place when only polling
        // timestamps changed. This keeps freshness current without appending
        // another copy or scheduling a durable-memory write for every sample.
        var updated = if (previous == null) {
            current.addEvidence(evidence)
        } else {
            current.copy(
                evidence = current.evidence.map { existing ->
                    if (existing.id == previous.id) {
                        existing.copy(observedAt = evidence.observedAt, metadata = evidence.metadata)
                    } else existing
                }
            )
        }
        var changed = previous == null

        // A target can expose several channels at once (BLE + Wi-Fi + USB).
        // Their channel-specific fingerprints are not interchangeable. Only
        // a new, explicit identity-proof fingerprint can invalidate a prior
        // confirmed identity for this target.
        val priorIdentityProof = current.confirmedByEvidenceId?.let { proofId ->
            current.evidence.firstOrNull { it.id == proofId && it.identityProof }
        }
        val identityFingerprintChanged = previous == null &&
            evidence.isPhysicalWorldEvidence &&
            evidence.identityProof &&
            evidence.fingerprint != null &&
            priorIdentityProof?.fingerprint != null &&
            priorIdentityProof.fingerprint != evidence.fingerprint
        if (identityFingerprintChanged && current.isIdentityConfirmed) {
            updated = updated.copy(
                identity = "UNKNOWN",
                manufacturer = null,
                model = null,
                protocol = null,
                confirmedByEvidenceId = null,
                candidates = emptyList()
            )
            changed = true
        }

        // The first discovery may be generic (UNKNOWN); later evidence can
        // refine its domain without creating a second encounter.
        if (updated.domain == WorldDomain.UNKNOWN && domain != WorldDomain.UNKNOWN) {
            updated = updated.copy(domain = domain)
            changed = true
        }

        val label = candidateLabel?.takeIf { it.isNotBlank() }
        if (label != null) {
            val existingCandidate = updated.candidates.firstOrNull { it.label == label }
            if (existingCandidate == null) {
                updated = updated.addCandidate(
                    WorldIdentityCandidate(
                        label = label,
                        confidence = candidateConfidence.coerceIn(0.0, 1.0),
                        supportingEvidenceIds = setOf(activeEvidence.id),
                        rationale = candidateRationale
                    )
                )
                changed = true
            } else if (activeEvidence.id !in existingCandidate.supportingEvidenceIds) {
                updated = updated.copy(
                    candidates = updated.candidates.map { candidate ->
                        if (candidate.id == existingCandidate.id) {
                            candidate.copy(
                                confidence = maxOf(candidate.confidence, candidateConfidence.coerceIn(0.0, 1.0)),
                                supportingEvidenceIds = candidate.supportingEvidenceIds + activeEvidence.id,
                                rationale = listOf(candidate.rationale, candidateRationale).distinct().joinToString(" ")
                            )
                        } else candidate
                    }
                )
                changed = true
            }
        }
        encounters[targetId] = updated
        if (changed) persist(updated)
        return updated
    }

    /** Convert every live Android ScanTarget into fresh, unknown-first evidence. */
    fun observeScanTarget(target: ScanTarget): WorldEncounter {
        val channel = when (target.type) {
            TargetType.BLE -> WorldChannel.BLE
            TargetType.BLUETOOTH_CLASSIC -> WorldChannel.BLUETOOTH_CLASSIC
            TargetType.NFC -> WorldChannel.NFC
            TargetType.USB -> WorldChannel.USB
            TargetType.NETWORK -> WorldChannel.MDNS_NSD
            TargetType.SENSOR -> WorldChannel.ANDROID_API
        }
        val domain = when (target.type) {
            TargetType.BLE, TargetType.BLUETOOTH_CLASSIC, TargetType.NFC -> WorldDomain.RADIO
            TargetType.USB -> WorldDomain.EMBEDDED
            TargetType.NETWORK -> WorldDomain.NETWORK
            TargetType.SENSOR -> WorldDomain.SENSOR
        }
        val stableIdentity = target.identity.filterKeys { key ->
            !key.contains("serial", ignoreCase = true) &&
                !key.contains("password", ignoreCase = true) &&
                !key.contains("credential", ignoreCase = true) &&
                !key.contains("address", ignoreCase = true) &&
                !key.contains("mac", ignoreCase = true) &&
                !key.contains("bssid", ignoreCase = true) &&
                !key.equals("uid", ignoreCase = true)
        }.toSortedMap()
        val fingerprint = buildString {
            append(target.type.name).append('|')
            stableIdentity.forEach { (key, value) -> append(key).append('=').append(value).append('|') }
            append("caps=").append(target.capabilities.map { it.id }.sorted().joinToString(","))
        }.take(1200)
        val evidenceGrade = if (target.connected) {
            WorldEvidenceGrade.CONNECTED
        } else {
            WorldEvidenceGrade.OBSERVED
        }
        val evidence = WorldEvidence(
            channel = channel,
            grade = evidenceGrade,
            sourceId = if (target.connected) {
                "android.connection.${channel.name.lowercase()}"
            } else {
                "android.discovery.${channel.name.lowercase()}"
            },
            summary = if (target.connected) {
                "Android has an active ${target.type.name.lowercase()} connection to '${target.name}'. " +
                    "Observed identity fields: ${stableIdentity.entries.joinToString("; ") { "${it.key}=${it.value.take(160)}" }.ifBlank { "none" }}."
            } else {
                "Android observed a ${target.type.name.lowercase()} target named '${target.name}'. " +
                    "Advertised identity fields: ${stableIdentity.entries.joinToString("; ") { "${it.key}=${it.value.take(160)}" }.ifBlank { "none" }}."
            },
            fingerprint = fingerprint,
            observedAt = target.lastSeenMs,
            confidence = 0.65
        )
        val candidateConfidence = when (target.confidence?.lowercase()) {
            "high" -> 0.8
            "medium" -> 0.6
            "low" -> 0.35
            else -> 0.25
        }
        return WorldEvidenceIngestion.publish(
            targetId = target.id,
            domain = domain,
            evidence = evidence,
            provenance = EvidenceProvenance(
                sourceFamily = evidence.sourceId,
                acquisition = if (target.connected) "android-native-connection" else "android-native-scan",
                sourceObservedAtMs = target.lastSeenMs,
                retrievedAtMs = System.currentTimeMillis()
            ),
            candidateLabel = target.likely?.takeIf { !it.equals("unknown", ignoreCase = true) },
            candidateConfidence = candidateConfidence,
            candidateRationale = "Offline classifier suggestion; not a confirmed identity."
        )
    }

    /** Confirm a candidate only with this encounter's explicit identity-proof evidence. */
    @Synchronized
    fun confirmIdentity(
        targetId: String,
        candidateId: String,
        verificationEvidenceId: String
    ): WorldEncounter {
        val current = encounters[targetId] ?: error("Unknown world encounter.")
        val confirmed = current.confirmIdentity(candidateId, verificationEvidenceId)
        encounters[targetId] = confirmed
        persist(confirmed)
        return confirmed
    }

    fun get(targetId: String): WorldEncounter? = encounters[targetId]

    fun all(): List<WorldEncounter> =
        encounters.values.sortedByDescending { it.startedAt }

    @Synchronized
    fun clear() {
        encounters.clear()
        persistenceScope = null
        retainEncounter = null
        persistentMemory = null
        persistentMemoryDurable = false
    }
}
