package com.ghosttap.core

/**
 * Portable, serializable description of how a source capability participates
 * in a composed execution pathway. This is metadata only: execution continues
 * through the canonical CapabilityRegistry and its real provider adapters.
 *
 * Empty contracts are deliberately non-composable. Legacy capabilities remain
 * fully registered and executable through their existing routes, but they are
 * not guessed into multi-provider chains until their contracts are declared.
 */
data class CapabilityCompositionContract(
    val sourceId: String = "",
    val providerId: String = "",
    /** android | termux | external | remote | simulator | shared */
    val environment: String = "",
    /** Protocols this capability can actually speak or parse. */
    val protocols: Set<String> = emptySet(),
    /** Protocols required by this capability's target/session operation. */
    val requiresProtocols: Set<String> = emptySet(),
    /** Target classes this capability is known to support. Empty means unspecified. */
    val targetKinds: Set<String> = emptySet(),
    /** Argument name -> semantic input type, e.g. host -> ipv4 or bytes -> modbus.frame. */
    val inputTypes: Map<String, String> = emptyMap(),
    /** Result name -> semantic output type, e.g. endpoint -> tcp.endpoint. */
    val outputTypes: Map<String, String> = emptyMap(),
    /** Capability IDs that must already have completed in this pathway. */
    val dependsOn: Set<String> = emptySet(),
    val requiresPermissions: Set<String> = emptySet(),
    val requiresHardware: Set<String> = emptySet(),
    val requiresPackages: Set<String> = emptySet(),
    /** Stable target/session key passed across steps; never inferred from unrelated targets. */
    val targetAffinity: String = "same-target",
    /** Only explicitly contracted capabilities may be automatically composed. */
    val composable: Boolean = false,
    /** Highest evidence grade actually demonstrated for this capability. */
    val evidenceGrade: String = "UNKNOWN"
)

data class CapabilityDescriptor(
    val id: String,
    val title: String,
    val detail: String,
    val riskLevel: String,
    val contract: CapabilityCompositionContract,
    val inputs: List<String> = emptyList(),
    val outputs: List<String> = emptyList(),
    val preconditions: List<String> = emptyList()
)

/**
 * Coverage report for the source/capability intelligence layer.
 *
 * This audits metadata completeness without changing or suppressing any
 * registered capability. Legacy capabilities remain available through their
 * existing execution adapters; the report makes composition gaps explicit
 * instead of guessing relationships or claiming incomplete contracts work.
 */
data class CapabilityCompositionAudit(
    val totalCapabilities: Int,
    val explicitlyComposable: Int,
    val fullyContracted: Int,
    val missingSource: List<String>,
    val missingProvider: List<String>,
    val missingProtocols: List<String>,
    val missingOutputs: List<String>,
    val missingEvidenceGrade: List<String>,
    val nonComposable: Int
) {
    val compositionReady: Int get() = fullyContracted
}

/** Derives a diagnostic view from the canonical capability descriptors. */
object CapabilityCompositionAuditor {
    fun audit(capabilities: List<CapabilityDescriptor>): CapabilityCompositionAudit {
        val composable = capabilities.filter { it.contract.composable }
        fun missing(predicate: (CapabilityDescriptor) -> Boolean): List<String> =
            composable.filter(predicate).map { it.id }.sorted()
        val ready = composable.filter { capability ->
            capability.contract.sourceId.isNotBlank() &&
                capability.contract.providerId.isNotBlank() &&
                capability.contract.protocols.isNotEmpty() &&
                capability.contract.outputTypes.isNotEmpty() &&
                capability.contract.evidenceGrade.isNotBlank() &&
                capability.contract.evidenceGrade != "UNKNOWN"
        }
        return CapabilityCompositionAudit(
            totalCapabilities = capabilities.size,
            explicitlyComposable = composable.size,
            fullyContracted = ready.size,
            missingSource = missing { it.contract.sourceId.isBlank() },
            missingProvider = missing { it.contract.providerId.isBlank() },
            missingProtocols = missing { it.contract.protocols.isEmpty() },
            missingOutputs = missing { it.contract.outputTypes.isEmpty() },
            missingEvidenceGrade = missing {
                it.contract.evidenceGrade.isBlank() || it.contract.evidenceGrade == "UNKNOWN"
            },
            nonComposable = capabilities.size - composable.size
        )
    }
}

data class CapabilityEnvironmentSnapshot(
    val providerStates: Map<String, String> = emptyMap(),
    val grantedPermissions: Set<String> = emptySet(),
    val availableHardware: Set<String> = emptySet(),
    val installedPackages: Set<String> = emptySet(),
    val knownProtocols: Set<String> = emptySet(),
    val targetKind: String? = null,
    val targetId: String? = null,
    /** Typed values already supplied by the user or established evidence. */
    val initialValues: Map<String, String> = emptyMap()
)

data class CapabilityPathRequest(
    val objective: String,
    val requiredOutputTypes: Set<String>,
    val environment: CapabilityEnvironmentSnapshot = CapabilityEnvironmentSnapshot(),
    val maxSteps: Int = 10,
    val maxExploredStates: Int = 512
)

data class CapabilityPathStep(
    val capabilityId: String,
    val providerId: String,
    /** Input name -> originating input type/source. */
    val inputsFrom: Map<String, String>,
    /** Output type -> originating capability output. */
    val outputs: Map<String, String>,
    val targetId: String?,
    val riskLevel: String
)

data class CapabilityPathway(
    val steps: List<CapabilityPathStep>,
    val satisfiedOutputTypes: Set<String>,
    val missingOutputTypes: Set<String>,
    val blockers: List<String>,
    val exploredStates: Int
) {
    val complete: Boolean get() = missingOutputTypes.isEmpty() && steps.isNotEmpty()
    val executable: Boolean get() = complete && blockers.isEmpty()
}

/**
 * Deterministic contract-graph composer. It derives producer/consumer edges
 * from declared semantic types and never invents compatibility from names.
 * The returned pathway is a proposal; a caller must still dispatch every step
 * through the canonical registry and verify real adapter results.
 */
object CapabilityPathwayComposer {

    private data class State(
        val steps: List<CapabilityPathStep>,
        val produced: Map<String, String>,
        val completed: Set<String>,
        val protocols: Set<String>,
        val blockers: List<String>
    )

    fun compose(
        request: CapabilityPathRequest,
        capabilities: List<CapabilityDescriptor>
    ): CapabilityPathway {
        val required = request.requiredOutputTypes
        if (required.isEmpty()) {
            return CapabilityPathway(emptyList(), emptySet(), emptySet(),
                listOf("No required output types were specified; the objective cannot be closed against a typed result."), 0)
        }
        val eligible = capabilities.filter { it.contract.composable && it.contract.outputTypes.isNotEmpty() }
        if (eligible.isEmpty()) {
            return CapabilityPathway(emptyList(), emptySet(), required,
                listOf("No registered capability has an explicit composition contract yet."), 0)
        }

        val objectiveWords = request.objective.lowercase().split(Regex("[^a-z0-9]+"))
            .filter { it.length > 2 }.toSet()
        fun rank(cap: CapabilityDescriptor): Int {
            val words = (cap.id + " " + cap.title + " " + cap.detail + " " +
                cap.contract.sourceId + " " + cap.contract.protocols.joinToString(" "))
                .lowercase().split(Regex("[^a-z0-9]+")).toSet()
            return objectiveWords.count { it in words }
        }
        val ordered = eligible.sortedWith(
            compareByDescending<CapabilityDescriptor> { rank(it) }
                .thenBy { it.id }
        )
        val queue = ArrayDeque<State>()
        queue.add(State(emptyList(), emptyMap(), emptySet(),
            request.environment.knownProtocols.map { it.lowercase() }.toSet(), emptyList()))
        var explored = 0
        var best = queue.first()
        var completed: State? = null

        while (queue.isNotEmpty() && explored < request.maxExploredStates.coerceIn(1, 4096)) {
            val state = queue.removeFirst()
            explored++
            if (state.steps.size > best.steps.size) best = state
            if (required.all { it in state.produced }) {
                completed = state
                break
            }
            if (state.steps.size >= request.maxSteps.coerceIn(1, 32)) continue

            for (cap in ordered) {
                val contract = cap.contract
                if (cap.id in state.completed) continue
                if (contract.dependsOn.any { it !in state.completed }) continue
                if (request.environment.targetKind != null &&
                    contract.targetKinds.isNotEmpty() &&
                    request.environment.targetKind !in contract.targetKinds) continue
                if (contract.requiresProtocols.any { it.lowercase() !in state.protocols }) continue

                val inputSources = linkedMapOf<String, String>()
                var inputsSatisfied = true
                for ((inputName, inputType) in contract.inputTypes) {
                    val producer = state.produced[inputType]
                    val initial = request.environment.initialValues[inputType]
                    if (producer != null) inputSources[inputName] = producer
                    else if (initial != null) inputSources[inputName] = "input:$initial"
                    else {
                        inputsSatisfied = false
                        break
                    }
                }
                if (!inputsSatisfied) continue

                val blockers = state.blockers.toMutableList()
                val providerState = request.environment.providerStates[contract.providerId]
                if (contract.providerId.isBlank()) {
                    blockers += "${cap.id}: providerId is not declared."
                } else if (providerState != "READY" && providerState != "CONNECTED") {
                    blockers += "${cap.id}: provider '${contract.providerId}' is ${providerState ?: "UNKNOWN"}, not READY/CONNECTED."
                }
                (contract.requiresPermissions - request.environment.grantedPermissions).sorted()
                    .forEach { blockers += "${cap.id}: permission required: $it." }
                (contract.requiresHardware - request.environment.availableHardware).sorted()
                    .forEach { blockers += "${cap.id}: hardware required: $it." }
                (contract.requiresPackages - request.environment.installedPackages).sorted()
                    .forEach { blockers += "${cap.id}: package required: $it." }

                // Contract outputTypes are argument-name -> semantic-type.
                // The pathway graph is keyed by semantic type so downstream
                // inputTypes can resolve the actual producer across providers.
                val outputs = contract.outputTypes.entries.associate { (name, semanticType) ->
                    semanticType to "${cap.id}.$name"
                }
                val step = CapabilityPathStep(cap.id, contract.providerId, inputSources, outputs, request.environment.targetId, cap.riskLevel)
                val next = State(
                    steps = state.steps + step,
                    produced = state.produced + outputs.map { (type, origin) -> type to origin },
                    completed = state.completed + cap.id,
                    protocols = state.protocols + contract.protocols.map { it.lowercase() },
                    blockers = blockers.distinct()
                )
                queue.addLast(next)
            }
        }

        val selected = completed ?: best
        val satisfied = required.intersect(selected.produced.keys)
        val missing = required - satisfied
        val blockers = selected.blockers.toMutableList()
        if (missing.isNotEmpty()) {
            blockers += "No complete compatible pathway was found for: ${missing.sorted().joinToString()}."
        }
        if (selected.steps.isEmpty() && blockers.isEmpty()) {
            blockers += "No capability chain could be constructed from the supplied inputs and contracts."
        }
        return CapabilityPathway(
            steps = selected.steps,
            satisfiedOutputTypes = satisfied,
            missingOutputTypes = missing,
            blockers = blockers.distinct(),
            exploredStates = explored
        )
    }
}
