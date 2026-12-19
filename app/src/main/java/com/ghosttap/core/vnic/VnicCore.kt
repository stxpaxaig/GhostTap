package com.ghosttap.core.vnic

import kotlin.math.min
import com.ghosttap.core.CapabilityDescriptor
import com.ghosttap.core.CapabilityPathRequest
import com.ghosttap.core.CapabilityPathway
import com.ghosttap.core.CapabilityPathwayComposer

/**
 * VNIC cognition pipeline — faithful Kotlin port of the VNIC Python
 * `VirtualNeuralIntelligenceCore.process()` (vnic.py), extended with the
 * pieces the Python core did not have: live research, capability mapping,
 * procedure development, an execution bridge, and explicit execution states.
 *
 * The Python loop, as written:
 * observe -> interpret -> reason -> decide -> plan -> act -> evaluate -> learn
 * - interpret: tokens, 12 most-common keywords, intent (question if "?" is
 *   present; instruction if it matches build|create|find|investigate|
 *   analyze|explain|compare|run|remember; else statement).
 * - reason: mesh.activate(text); recall(keywords, 8); graph(keywords[:6], 5).
 * - decide: confidence = min(0.95, 0.25 + 0.08*memories + 0.035*graph);
 *   statement -> store_context; memories or graph -> answer_from_context;
 *   else research_required.
 * - learn: LearningEngine.feedback(reward) — loss = 0.92*loss + 0.08*(1-reward),
 *   mesh.reinforce((reward-0.5)*2), episodic feedback record.
 * - every cycle ends with activation decay (*= 0.985).
 *
 * The VNIC extensions (directive requirements, clearly marked):
 * - research_required no longer dead-ends: the live [VnicResearcher] runs,
 *   findings are stored as semantic memories, and a finding-backed cycle
 *   becomes answer_from_context.
 * - every cycle with capabilities plans against the runtime capability
 *   map (ids + titles/descriptions, known facts, fresh findings) — not
 *   only answer_from_context cycles — and, when an executor is attached,
 *   ACTs through the real [VnicExecutor]. A store_context plan is a
 *   candidate only and is never developed or executed.
 * - the full 13-phase loop OBSERVE -> IDENTIFY -> INTERPRET -> RESEARCH ->
 *   UNDERSTAND -> PLAN -> SELECT -> DEVELOP -> ACT -> VERIFY -> LEARN ->
 *   RETAIN -> IMPROVE is traced in [VnicCycleResult.phases].
 *
 * Honesty rules baked in:
 * - UNKNOWN stays UNKNOWN: when nothing is known and research finds
 *   nothing, the result says so at low confidence. No fabricated identity.
 * - A dispatched command is NOT proof of a response: [VnicExecutionState]
 *   tracks ATTEMPTED separately from CONNECTED and VERIFIED, and only a
 *   response whose content matches the expected outcome reaches VERIFIED.
 * - Research evidence is scope-aware: unverified web leads remain leads;
 *   exact source snapshots and authoritative specifications can be verified
 *   as engineering knowledge; fixture/simulator evidence stays in its own
 *   scope. None is silently promoted to a live physical-target observation.
 *   Target presence and operation outcomes require evidence at those scopes.
 * - Reference-profile values ([VnicReferenceProfile]) are NEVER presented
 *   as measured telemetry. Runtime measurements live in [VnicTelemetry]
 *   and in [VnicLearning.metrics], collected from real runs only.
 */

/** Explicit execution states. A command that was sent but never answered stays ATTEMPTED. */
enum class VnicExecutionState {
    IDENTIFIED, RESEARCHED, UNDERSTOOD, ATTEMPTED, CONNECTED, VERIFIED, FAILED,
    /** The target is controllable AND the connection is still held — the closed-loop end state. */
    CONTROLLABLE
}

data class VnicObservation(
    val subject: String,
    val text: String,
    val source: String = "user",
    val confidence: Double = 0.5
)

data class VnicInterpretation(
    val tokens: List<String>,
    val keywords: List<String>,
    val intent: String,
    val length: Int
)

data class VnicCycleResult(
    val subject: String,
    val phases: List<String>,
    /** The Python decision action: store_context | answer_from_context | research_required. */
    val action: String,
    val confidence: Double,
    val hypotheses: List<String>,
    val findings: List<VnicFinding>,
    val plan: List<String>,
    val executionState: VnicExecutionState,
    val executionEvidence: String,
    val neuralActivity: VnicActivationResult?,
    val interpretation: VnicInterpretation?,
    val learned: List<String>,
    /** Next-step suggestions the reasoner derived from the execution result (Gap 1; empty when nothing ran or nothing followed). */
    val resultEvaluation: List<String> = emptyList(),
    val durationMs: Long,
    /** Bring-up outcome when the cycle ran one (null when no bring-up was attempted). */
    val bringUp: VnicBringUpResult? = null,
    /** Controls the bring-up mapped (empty when no bring-up ran or none were mapped). */
    val controlsMapped: List<String> = emptyList(),
    /** Contract-validated multi-provider pathway when the host supplied a typed goal. */
    val pathway: CapabilityPathway? = null
)

/**
 * The cognition pipeline. Pure Kotlin: all device access goes through the
 * injected [executor] and the injected capability list, so the pipeline
 * itself is unit-testable with fakes.
 *
 * Package 7 (E-11 / F-18) — the allow-list question, decided from the
 * code: the old VnicToolRegistry was constructed empty and `process()`
 * never called it, because execution already goes through the
 * allow-listed ports — [VnicExecutor] (which runs only ids registered
 * in the CapabilityRegistry) and [VnicBringUpPort]. The registry was
 * dead code duplicating that guarantee, so it was REMOVED, not
 * populated: the CapabilityRegistry is the one allow-list, and an
 * unregistered id resolves to null there and is refused by
 * [VnicExecution]/validation instead of improvised.
 */
/**
 * Reference profile, copied verbatim from `vnic-source/reference_analytics.json`.
 * REFERENCE DATA ONLY — the numbers describe the VNIC design reference
 * (8.7B neurons, 87.4B synapses, 42.6 TB memory, 99.7% performance index).
 * They are NOT measured telemetry of this device, this build, or any run.
 * Nothing in this codebase may present them as measured. Runtime numbers
 * come only from [VnicTelemetry] and [VnicLearning.metrics].
 */
object VnicReferenceProfile {
    const val STATUS = "ONLINE"
    const val TOTAL_NEURONS = "8.7B"
    const val ACTIVE_NEURONS = "8.4B"
    const val ACTIVE_PCT = 96.6
    const val FIRING_RATE_HZ = 412
    const val TOTAL_SYNAPSES = "87.4B"
    const val PROPAGATION_SPEED_M_S = 182
    const val LATENCY_MS = 0.8
    const val MEMORY_TOTAL_TB = 42.6
    const val KNOWLEDGE_INTEGRITY_PCT = 99.8
    const val RECALL_SPEED_MS = 1.4
    const val PIPELINE_EFFICIENCY_PCT = 99.5
    const val ADAPTATION_RATE_PCT = 97.3
    const val RETENTION_PCT = 99.1
    const val IMPROVEMENT_PCT = 24.7
    const val OVERALL_PERFORMANCE_PCT = 99.7
    val PIPELINE_STAGES = listOf("Interpretation", "Reasoning", "Decision-Making", "Action Planning", "Feedback Loop")
    val CORE_STRUCTURES = listOf("Pattern Recognition", "Concept Mapping", "Knowledge Graph", "Emotional Model", "Context Builder", "Predictive Engine")
}

/** Runtime telemetry — measured from real runs only. Never mixed with the reference profile. */
class VnicTelemetry {
    var cyclesRun: Long = 0L; private set
    var observationsSeen: Long = 0L; private set
    var researchQueries: Long = 0L; private set
    var findingsStored: Long = 0L; private set
    var executionsAttempted: Long = 0L; private set
    var executionsConnected: Long = 0L; private set
    var executionsVerified: Long = 0L; private set
    var executionsFailed: Long = 0L; private set
    var proceduresDeveloped: Long = 0L; private set
    var proceduresVerified: Long = 0L; private set
    var meshActivationsObserved: Long = 0L; private set
    var lastCycleMs: Long = 0L; private set

    fun recordCycle(durationMs: Long) { cyclesRun++; lastCycleMs = durationMs }
    fun recordObservation() { observationsSeen++ }
    fun recordResearch(findings: Int) { researchQueries++; findingsStored += findings }
    fun recordExecution(state: VnicExecutionState) {
        when (state) {
            VnicExecutionState.ATTEMPTED -> executionsAttempted++
            VnicExecutionState.CONNECTED -> { executionsAttempted++; executionsConnected++ }
            VnicExecutionState.VERIFIED -> { executionsAttempted++; executionsConnected++; executionsVerified++ }
            VnicExecutionState.CONTROLLABLE -> { executionsAttempted++; executionsConnected++; executionsVerified++ }
            VnicExecutionState.FAILED -> { executionsAttempted++; executionsFailed++ }
            else -> { /* identification/research states are not executions */ }
        }
    }
    fun recordProcedure(verified: Boolean) { proceduresDeveloped++; if (verified) proceduresVerified++ }
    fun recordMeshActivation(firedUnits: Int) { meshActivationsObserved += firedUnits }

    /**
     * Package 7 (E-10) — restore measured counters saved at the end of
     * the last run, so "rounds done" no longer zeroes on restart.
     * Unknown keys are ignored; a missing key leaves that counter at 0.
     */
    fun restore(values: Map<String, Long>) {
        cyclesRun = values["cycles_run"] ?: cyclesRun
        observationsSeen = values["observations_seen"] ?: observationsSeen
        researchQueries = values["research_queries"] ?: researchQueries
        findingsStored = values["findings_stored"] ?: findingsStored
        executionsAttempted = values["executions_attempted"] ?: executionsAttempted
        executionsConnected = values["executions_connected"] ?: executionsConnected
        executionsVerified = values["executions_verified"] ?: executionsVerified
        executionsFailed = values["executions_failed"] ?: executionsFailed
        proceduresDeveloped = values["procedures_developed"] ?: proceduresDeveloped
        proceduresVerified = values["procedures_verified"] ?: proceduresVerified
        meshActivationsObserved = values["mesh_activations_observed"] ?: meshActivationsObserved
        lastCycleMs = values["last_cycle_ms"] ?: lastCycleMs
    }

    fun snapshot(): Map<String, Long> = mapOf(
        "cycles_run" to cyclesRun,
        "observations_seen" to observationsSeen,
        "research_queries" to researchQueries,
        "findings_stored" to findingsStored,
        "executions_attempted" to executionsAttempted,
        "executions_connected" to executionsConnected,
        "executions_verified" to executionsVerified,
        "executions_failed" to executionsFailed,
        "procedures_developed" to proceduresDeveloped,
        "procedures_verified" to proceduresVerified,
        "mesh_activations_observed" to meshActivationsObserved,
        "last_cycle_ms" to lastCycleMs
    )
}

/**
 * Learning engine — port of the Python `LearningEngine`.
 * feedback(reward): reward clamped 0..1; success counts reward >= 0.7;
 * loss = 0.92*loss + 0.08*(1-reward); mesh.reinforce((reward-0.5)*2);
 * an episodic feedback record is stored. metrics() reports measured
 * retention / loss / improvement — real numbers from real cycles, never
 * the reference profile's 97.3% / 99.1% / 24.7%.
 */
class VnicLearning(private val memory: VnicMemoryStore, private val mesh: VnicMesh) {
    var events: Int = 0; private set
    var successes: Int = 0; private set
    var failures: Int = 0; private set
    var loss: Double = 1.0; private set

    suspend fun feedback(reward: Double, context: Map<String, String> = emptyMap()): Map<String, Any> {
        val r = reward.coerceIn(0.0, 1.0)
        events++
        if (r >= 0.7) successes++ else failures++
        loss = 0.92 * loss + 0.08 * (1 - r)
        val updates = mesh.reinforce((r - 0.5) * 2)
        memory.remember(
            VnicMemoryRecord(
                type = VnicMemoryClass.EPISODIC,
                content = "Feedback reward=%.3f".format(r),
                context = "context=$context synaptic_updates=$updates",
                confidence = 0.8
            )
        )
        return mapOf("reward" to r, "synaptic_updates" to updates, "events" to events)
    }

    fun metrics(): Map<String, Any> = mapOf(
        "feedback_events" to events,
        "successes" to successes,
        "failures" to failures,
        "measured_retention_pct" to 100.0 * (successes + 1) / (events + 2),
        "measured_loss" to loss,
        "measured_improvement_pct" to maxOf(0.0, (1 - loss) * 100)
    )
}

/**
 * Optional boundary for forwarding research references into a host application's
 * evidence model. The cognition core never reaches into Android globals.
 */
fun interface VnicEvidenceSink {
    fun publishResearchFinding(observation: VnicObservation, finding: VnicFinding)

    companion object {
        val NONE = VnicEvidenceSink { _, _ -> }
    }
}

/** The bridge that actually runs a capability. Implemented by VnicExecution (Android side). */
interface VnicExecutor {
    suspend fun execute(capabilityId: String, args: Map<String, String>): VnicExecutionOutcome
}

data class VnicExecutionOutcome(
    val state: VnicExecutionState,
    val evidence: String,
    val raw: String = ""
)

/** A capability the VNIC knows about (from the runtime registry, not a static list). */
data class VnicCapabilityInfo(
    val id: String,
    val title: String,
    val description: String,
    val riskLevel: String,
    val verified: Boolean,
    val category: String = "",
    val inputs: List<String> = emptyList(),
    val outputs: List<String> = emptyList(),
    val preconditions: List<String> = emptyList(),
    val composition: com.ghosttap.core.CapabilityCompositionContract = com.ghosttap.core.CapabilityCompositionContract()
)

/**
 * The cognition pipeline. Pure Kotlin: all device access goes through the
 * injected [executor] and the injected capability list, so the pipeline
 * itself is unit-testable with fakes.
 */
class VnicCore(
    private val mesh: VnicMesh = VnicMesh(),
    private val memory: VnicMemoryStore,
    private val researcher: VnicResearchPort = VnicResearcher(),
    private val reasoner: VnicReasoningProvider = LocalRuleReasoner(),
    private val telemetry: VnicTelemetry = VnicTelemetry(),
    private val evidenceSink: VnicEvidenceSink = VnicEvidenceSink.NONE
) {
    val learning: VnicLearning = VnicLearning(memory, mesh)
    /** Mesh activity for the "what the brain is doing" operation (E-03/E-04). */
    fun meshSnapshot(): VnicMeshSnapshot = mesh.snapshot()
    var cycles: Int = 0
        private set
    var bytesProcessed: Long = 0L
        private set

    private var seeded = false

    /** The 9 seed concepts from the Python `_seed_knowledge`. */
    suspend fun ensureSeeded() {
        if (seeded) return
        seeded = true
        val concepts = mapOf(
            "neural mesh" to "Sparse virtual neural population and synaptic graph.",
            "episodic memory" to "Time-stamped experiences and events.",
            "semantic memory" to "Facts, concepts and relationships.",
            "procedural memory" to "Learned methods and reusable procedures.",
            "working memory" to "Short-lived active context.",
            "plasticity" to "Adaptive adjustment of synaptic connection weights.",
            "pattern recognition" to "Detection of recurring structures in input.",
            "concept mapping" to "Association of concepts and relationships.",
            "predictive engine" to "Forecasting from learned patterns."
        )
        for ((name, definition) in concepts) {
            if (memory.getConcept(name) == null) {
                memory.addConcept(VnicConcept(name = name, definition = definition, confidence = 0.8))
            }
        }
    }

    /** Python's `interpret(text)`: tokens, 12 most-common keywords, intent. */
    fun interpret(text: String): VnicInterpretation {
        val tokens = Regex("[A-Za-z0-9_'-]+").findAll(text.lowercase()).map { it.value }.toList()
        val counts = tokens.groupingBy { it }.eachCount()
        val keywords = counts.entries.sortedByDescending { it.value }.take(12).map { it.key }
        val actionVerbs = """(?:build|create|find|locate|discover|identify|investigate|analyze|explain|compare|run|execute|remember|connect|disconnect|pair|scan|read|write|send|display|show|print|turn|switch|set|control|start|stop|open|close|capture|search|configure|flash|load|ping|test|audit|check|enable|disable|restart|reboot|unlock|lock|activate|deactivate|join|save|delete|copy|fetch|download|upload|emulate|simulate)\b"""
        val actionIntent =
            Regex("""(?i)^\s*(?:please\s+)?$actionVerbs""").containsMatchIn(text) ||
                Regex("""(?i)^\s*(?:can|could|would)\s+you\s+(?:please\s+)?$actionVerbs""").containsMatchIn(text) ||
                Regex("""(?i)^\s*i\s+(?:want|need)(?:\s+(?:you\s+to|to))?\s+$actionVerbs""").containsMatchIn(text) ||
                Regex("""(?i)^\s*help\s+me(?:\s+to)?\s+$actionVerbs""").containsMatchIn(text) ||
                Regex("""(?i)^\s*go\s+ahead\s+and\s+$actionVerbs""").containsMatchIn(text)
        val intent = when {
            actionIntent -> "instruction"
            "?" in text -> "question"
            else -> "statement"
        }
        return VnicInterpretation(tokens, keywords, intent, text.length)
    }

    /**
     * One full cycle: OBSERVE -> IDENTIFY -> INTERPRET -> RESEARCH ->
     * UNDERSTAND -> PLAN -> SELECT -> DEVELOP -> ACT -> VERIFY -> LEARN ->
     * RETAIN -> IMPROVE. The decision (action + confidence) follows the
     * Python rules; RESEARCH / ACT / VERIFY are the VNIC extensions.
     * Returns the full trace, never a bare verdict.
     *
     * The closed loop: when a bring-up kind can be determined from the
     * observation + findings AND a [bringUp] port is attached, ACT *is*
     * the bring-up (connect -> enumerate -> handshake -> map controls ->
     * hold the connection). VERIFY then demands the connection still be
     * held with controls mapped, or the cycle ends FAILED with the exact
     * reason. The cycle NEVER ends at identification when a viable
     * bring-up exists; when the kind is known but no port is attached,
     * the phases say so explicitly.
     *
     * @param bringUp the transport that brings a target to CONTROLLABLE;
     *   null in unit tests and before the engine attaches one.
     * @param developProcedure when present, DEVELOP actually develops +
     *   tests the procedure (via this callback) instead of just recording
     *   the plan as a candidate.
     */
    suspend fun process(
        observation: VnicObservation,
        capabilities: List<VnicCapabilityInfo> = emptyList(),
        executor: VnicExecutor? = null,
        bringUp: VnicBringUpPort? = null,
        developProcedure: (suspend (String, List<String>, Map<String, String>) -> VnicDevelopedProcedure)? = null,
        pathwayRequest: CapabilityPathRequest? = null
    ): VnicCycleResult {
        val started = System.currentTimeMillis()
        ensureSeeded()
        cycles++
        bytesProcessed += observation.text.toByteArray(Charsets.UTF_8).size
        val phases = mutableListOf<String>()
        val learned = mutableListOf<String>()
        telemetry.recordObservation()

        // OBSERVE — the observation is logged in the trace here, but it is
        // STORED only at RETAIN. Storing it before recall would poison the
        // recall: the observation would always match itself, so an unknown
        // subject could never be research_required. Python's process()
        // recalls from pre-existing memory only, and this port does the same.
        phases += "OBSERVE: ${observation.subject}"

        // IDENTIFY — mesh activation on the observation text + concept lookup.
        val neural = mesh.activate(observation.text)
        telemetry.recordMeshActivation(neural.firedUnits)
        phases += "IDENTIFY: mesh activate — ${neural.seedUnits} seed units, ${neural.firedUnits} fired, active fraction ${"%.3f".format(neural.activeFraction)}"

        // INTERPRET — tokens, keywords, intent; recall + concept graph.
        val parsed = interpret(observation.text)
        phases += "INTERPRET: intent=${parsed.intent} keywords=${parsed.keywords.take(6).joinToString()}"
        val query = parsed.keywords.joinToString(" ")
        val memories = memory.recall(query, 8)
        val graph = mutableListOf<VnicRelation>()
        for (word in parsed.keywords.take(6)) graph += memory.graph(word, 5)
        val known = memories.isNotEmpty() || graph.isNotEmpty()
        phases += "INTERPRET: ${memories.size} memor(ies), ${graph.size} graph association(s)"

        // Package 7 (E-07 / F-09) — the concept graph grows from real
        // devices, not just the 9 seeds: the subject becomes a concept
        // linked to the keywords this cycle actually used (at most 2
        // links per cycle, so one long description cannot flood the
        // graph). Guarded so graph growth can never break a cycle.
        runCatching {
            val subjectConcept = observation.subject.trim().lowercase().take(80)
            if (subjectConcept.length >= 2) {
                memory.addConcept(
                    VnicConcept(
                        name = subjectConcept,
                        definition = "Device or subject the brain looked at: ${observation.subject.take(120)}",
                        confidence = 0.6
                    )
                )
                for (word in parsed.keywords.take(2)) {
                    if (word.length >= 3 && word != subjectConcept) {
                        memory.addConcept(
                            VnicConcept(
                                name = word,
                                definition = "Word from something the brain looked at.",
                                confidence = 0.5
                            )
                        )
                        memory.relate(
                            VnicRelation(
                                fromConcept = subjectConcept,
                                toConcept = word,
                                relation = "relates-to",
                                strength = 0.6
                            )
                        )
                    }
                }
            }
        }

        // DECIDE — the Python rules, verbatim.
        var confidence = min(0.95, 0.25 + 0.08 * memories.size + 0.035 * graph.size)
        var action = when {
            parsed.intent == "statement" -> "store_context"
            known -> "answer_from_context"
            else -> "research_required"
        }

        // RESEARCH — VNIC extension: the Python core stopped at
        // "research_required" with no adapter. Run the live researcher.
        var findings = emptyList<VnicFinding>()
        if (action == "research_required" && pathwayRequest == null) {
            phases += "RESEARCH: local evidence insufficient — live research"
            val report = try {
                researcher.research(observation.subject + " " + observation.text.take(120))
            } catch (_: Exception) {
                null
            }
            // The query happened even when it returned nothing: one
            // recordResearch call per query, findings may be zero.
            if (report != null) telemetry.recordResearch(report.findings.size)
            if (report != null && report.findings.isNotEmpty()) {
                findings = report.findings
                for (f in findings) {
                    val isRepository = f.url.contains("github.com", ignoreCase = true) ||
                        f.url.contains("gitlab.com", ignoreCase = true) ||
                        f.source.contains("repository", ignoreCase = true)
                    val safeUrl = f.url.substringBefore("?").substringBefore("#")
                    val referenceId = safeUrl.ifBlank { f.title }.take(600)
                    evidenceSink.publishResearchFinding(observation, f)
                }
                // Package 7 (E-07 / F-09) — research grows the graph too:
                // the first two findings become concepts linked to the
                // subject, so a lookup leaves something the next cycle
                // can recall. Guarded like the subject growth above.
                runCatching {
                    val subjectConcept = observation.subject.trim().lowercase().take(80)
                    if (subjectConcept.length >= 2) {
                        for (f in findings.take(2)) {
                            val findingConcept = f.title.lowercase()
                                .split(Regex("\\W+")).filter { it.length >= 3 }.take(6)
                                .joinToString(" ").take(80)
                            if (findingConcept.length >= 3 && findingConcept != subjectConcept) {
                                val referenceConcept = "reference:$findingConcept"
                                memory.addConcept(
                                    VnicConcept(
                                        name = referenceConcept,
                                        definition = "REFERENCE ONLY — not verified against this target: ${f.snippet.take(180)}",
                                        confidence = (f.confidence * 0.5).coerceIn(0.0, 1.0)
                                    )
                                )
                                memory.relate(
                                    VnicRelation(
                                        fromConcept = subjectConcept,
                                        toConcept = referenceConcept,
                                        relation = "reference-lead",
                                        strength = (f.confidence * 0.5).coerceIn(0.0, 1.0)
                                    )
                                )
                            }
                        }
                    }
                }
                confidence = maxOf(confidence, findings.maxOf { it.confidence })
                action = "answer_from_context"
                phases += "RESEARCH: ${findings.size} finding(s) from ${report.providersUsed.joinToString()} (${report.fetchedPages} page(s) fetched)"
            } else {
                phases += "RESEARCH: no findings — research providers returned nothing usable"
            }
        } else if (action == "research_required" && pathwayRequest != null) {
            phases += "RESEARCH: deferred — typed local source/capability pathway supplied; known-path execution does not wait on network research or a remote AI API"
        }

        // UNDERSTAND — hypotheses from the reasoner over what is now known.
        phases += "UNDERSTAND: hypotheses"
        val knownFacts = memories.map { it.content } + graph.map { "${it.fromConcept} ${it.relation} ${it.toConcept}" } +
            findings.map { "${it.title} (${it.source})" }
        val hypotheses = if (pathwayRequest != null) {
            LocalRuleReasoner().hypotheses(observation.text, knownFacts)
        } else {
            reasoner.hypotheses(observation.text, knownFacts)
        }

        // PLAN + SELECT — Defect 2 repair: plan for EVERY cycle that has
        // capabilities to plan against, not only answer_from_context. The
        // old gate (action == "answer_from_context") left a cycle with no
        // plan whenever research returned zero findings, and never planned
        // a store_context observation at all. History is supporting
        // context only: planning never requires the subject to already
        // exist in memory or the concept graph, and the current
        // observation is the goal — older facts never override it. The
        // action itself is unchanged (research_required stays
        // research_required when research finds nothing); only the plan
        // is now attempted. A store_context plan is a candidate only:
        // ACT still only stores it (see the store_context branch below),
        // and DEVELOP is skipped for it, so a plain statement never
        // triggers device steps.
        phases += "PLAN: map to capabilities"
        var executionState = when {
            findings.isNotEmpty() -> VnicExecutionState.RESEARCHED
            known -> VnicExecutionState.UNDERSTOOD
            else -> VnicExecutionState.IDENTIFIED
        }
        var executionEvidence = ""
        var executionRaw = ""
        val composedPathway = pathwayRequest?.let { request ->
            CapabilityPathwayComposer.compose(
                request,
                capabilities.map { capability ->
                    CapabilityDescriptor(
                        id = capability.id,
                        title = capability.title,
                        detail = capability.description,
                        riskLevel = capability.riskLevel,
                        contract = capability.composition
                    )
                }
            )
        }
        val rawPlan = if (composedPathway != null) {
            phases += "PLAN: typed source-capability graph produced ${composedPathway.steps.size} step(s); complete=${composedPathway.complete}; executable=${composedPathway.executable}"
            if (composedPathway.blockers.isNotEmpty()) {
                composedPathway.blockers.take(12).forEach { phases += "PATHWAY BLOCKER: $it" }
            }
            composedPathway.steps.map { it.capabilityId }
        } else if (capabilities.isNotEmpty()) {
            val attempted = reasoner.planFor(observation.text, capabilities, knownFacts, findings)
            // Read the fallback flag here, in the same cycle that planned:
            // the flag is per-call state on the shared reasoner, so reading
            // it on a cycle that never planned would report the previous
            // cycle's fallback.
            if (reasoner.lastPlanFellBackToLocal) {
                phases += "PLAN: online helper did not answer (${reasoner.lastFailureReason ?: "no reason given"}) — built-in helper plan used"
            }
            attempted
        } else {
            emptyList()
        }
        // Validate against the runtime registry view: only ids that
        // actually exist in the capability list may run. Anything the
        // model invented is dropped here, never executed, and named in
        // the trace. (The develop/execute bridges validate again.)
        val knownIds = capabilities.map { it.id }.toSet()
        val dropped = rawPlan.filter { it !in knownIds }
        val explicitSideEffectIntent = Regex(
            """(?i)\b(run|execute|turn|switch|set|toggle|send|write|display|show|print|restart|reboot|flash|erase|start|stop|activate|deactivate|unlock|lock|open|close)\b"""
        ).containsMatchIn(observation.text)
        val unrequestedEffects = rawPlan.filter { id ->
            val risk = capabilities.firstOrNull { it.id == id }?.riskLevel
            (risk.equals("WRITE", ignoreCase = true) || risk.equals("CONTROL", ignoreCase = true)) &&
                !explicitSideEffectIntent
        }
        val plan = rawPlan.filter { it in knownIds && it !in unrequestedEffects }.take(12)
        if (dropped.isNotEmpty()) {
            phases += "PLAN: dropped ${dropped.size} id(s) not in the capability list — ${dropped.joinToString()}"
        }
        if (unrequestedEffects.isNotEmpty()) {
            phases += "PLAN: withheld ${unrequestedEffects.size} WRITE/CONTROL operation(s) because the objective did not explicitly request a side effect — ${unrequestedEffects.joinToString()}"
        }
        val selected = plan.firstOrNull().takeIf { composedPathway?.executable != false }
        var reward = 0.5
        var bringUpResult: VnicBringUpResult? = null
        var controlsMapped: List<String> = emptyList()
        /** Gap 1: what actually ran, for the result→reasoning return path (EVALUATE below). */
        var executedId: String? = null
        var executedOutcome: VnicExecutionOutcome? = null

        // DEVELOP — when a develop callback is attached, the plan is
        // actually developed + tested (the callback owns validation,
        // testing and persistence); otherwise the plan is recorded as a
        // candidate procedure, as before. Skipped for store_context: a
        // plain statement gets a candidate plan only, never a developed
        // procedure or a device step.
        if (selected != null && developProcedure != null && action != "store_context") {
            val developed = try {
                developProcedure(
                    observation.text,
                    plan,
                    mapOf("subject" to observation.subject, "text" to observation.text)
                )
            } catch (e: Exception) {
                VnicDevelopedProcedure("vnic.failed", plan, false, listOf("developProcedure threw: ${e.message ?: "unknown"}"))
            }
            telemetry.recordProcedure(developed.testPassed)
            // Package 7 (E-23 / E-37 / F-08) — a developed procedure's
            // success/failure counters finally move: the outcome is
            // recorded against the saved procedure (a no-op when nothing
            // was saved under that id, e.g. the synthetic vnic.failed).
            runCatching { memory.recordProcedureOutcome(developed.id, developed.testPassed) }
            phases += "DEVELOP: procedure ${developed.id} developed — testPassed=${developed.testPassed} (${developed.notes.joinToString("; ").take(200)})"
        } else if (selected != null) {
            phases += "DEVELOP: plan recorded as candidate procedure (${plan.joinToString()})"
        } else if (unrequestedEffects.isNotEmpty()) {
            phases += "PLAN: relevant WRITE/CONTROL capability exists, but it was withheld because the objective did not explicitly request a side effect"
        } else {
            phases += "PLAN: no capability matches — missing-capability gap recorded"
            memory.remember(
                VnicMemoryRecord(
                    type = VnicMemoryClass.EPISODIC,
                    content = "Unresolved capability gap observed for: ${observation.text.take(200)}",
                    context = "subject=${observation.subject}; evidence=not-found-in-current-registry",
                    confidence = 0.4
                )
            )
        }

        // ACT — the closed loop. A determinable bring-up kind + an attached
        // port means the bring-up IS the act. Without a port the phases say
        // so explicitly and the plan steps run instead (no connection is
        // held). Without any bring-up kind, the plan steps run in sequence.
        if (action == "store_context") {
            memory.remember(
                VnicMemoryRecord(
                    type = VnicMemoryClass.WORKING,
                    content = observation.text,
                    context = "cycle=$cycles",
                    confidence = 0.65
                )
            )
            phases += "ACT: store_context — added to working memory (no execution)"
        } else {
            val candidates = vnicDetectBringUpTargets(observation.subject, observation.text, findings)

            suspend fun executePlanAndDiscover() {
                if (selected == null || executor == null) return
                phases += "SELECT: ${plan.joinToString()} (${plan.size} step(s) in sequence)"
                var lastOutcome: VnicExecutionOutcome? = null
                val attemptedTargets = candidates.mapTo(mutableSetOf()) { "${it.kind}:${it.id}" }
                for (stepId in plan.take(12)) {
                    val capabilityInfo = capabilities.firstOrNull { it.id == stepId }
                    val resolvedArgs = VnicArgumentResolver.resolve(capabilityInfo, observation, findings)
                    val risk = capabilityInfo?.riskLevel.orEmpty()
                    val sideEffect = risk.equals("CONFIGURE", ignoreCase = true) ||
                        risk.equals("WRITE", ignoreCase = true) ||
                        risk.equals("CONTROL", ignoreCase = true)
                    if (resolvedArgs.unresolvedInputs.isNotEmpty() && sideEffect) {
                        val missing = resolvedArgs.unresolvedInputs.joinToString()
                        val blocked = VnicExecutionOutcome(
                            VnicExecutionState.FAILED,
                            "Not dispatched: required input(s) $missing could not be resolved from the user's explicit request. Ask for the missing value; no device command was sent."
                        )
                        phases += "ARGUMENTS: $stepId missing $missing — state-changing operation blocked before dispatch"
                        lastOutcome = blocked
                        executedId = stepId
                        executedOutcome = blocked
                        telemetry.recordExecution(blocked.state)
                        phases += "ACT: $stepId not dispatched — ${blocked.evidence}"
                        break
                    }
                    if (resolvedArgs.unresolvedInputs.isNotEmpty()) {
                        phases += "ARGUMENTS: $stepId still needs ${resolvedArgs.unresolvedInputs.joinToString()} — non-mutating operation receives only known evidence"
                    }
                    val outcome = try {
                        executor.execute(stepId, resolvedArgs.args)
                    } catch (e: Exception) {
                        VnicExecutionOutcome(VnicExecutionState.FAILED, "Executor threw: ${e.message ?: "unknown"}")
                    }
                    lastOutcome = outcome
                    executedId = stepId
                    executedOutcome = outcome
                    telemetry.recordExecution(outcome.state)
                    phases += "ACT: $stepId -> ${outcome.state} — ${outcome.evidence}"

                    if (outcome.state != VnicExecutionState.FAILED && bringUp != null) {
                        val discoveryPrefix = when {
                            stepId.startsWith("scan.") || stepId.startsWith("ble.") -> "Bluetooth scan result "
                            stepId == "usb.find-board" -> "USB board found "
                            stepId.startsWith("nfc.") && !outcome.evidence.contains("no tag", ignoreCase = true) ->
                                "NFC tag present "
                            else -> ""
                        }
                        val discoveryText = discoveryPrefix + observation.text + " " + outcome.evidence + " " + outcome.raw
                        val discovered = vnicDetectBringUpTargets(observation.subject, discoveryText, findings)
                        for (target in discovered) {
                            val key = "${target.kind}:${target.id}"
                            if (!attemptedTargets.add(key)) continue
                            if (!vnicDiscoveryMatchesTarget(observation.subject, observation.text, outcome.evidence + " " + outcome.raw)) {
                                phases += "DISCOVERY: $stepId found ${target.kind} address '${target.id.take(100)}', but the result did not identify the requested target; no connection attempted"
                                continue
                            }
                            phases += "DISCOVERY: $stepId exposed ${target.kind} target '${target.id.take(100)}'; attempting verified bring-up"
                            val attempt = try {
                                bringUp.bringUp(target, observation.text)
                            } catch (e: Exception) {
                                VnicBringUpResult(
                                    ready = false, route = "", controlLines = emptyList(),
                                    log = listOf("discovery bring-up threw: ${e.message ?: "unknown"}"),
                                    connectionHeld = false,
                                    failReason = "Discovery bring-up threw: ${e.message ?: "unknown error"}."
                                )
                            }
                            if (attempt.ready && attempt.connectionHeld && attempt.controlLines.isNotEmpty()) {
                                bringUpResult = attempt
                                controlsMapped = attempt.controlLines
                                executionState = VnicExecutionState.CONTROLLABLE
                                executionEvidence = "Discovery-driven bring-up CONTROLLABLE: selected=${target.kind} route=${attempt.route}; controls=${attempt.controlLines.joinToString()}; connection held"
                                executionRaw = outcome.raw
                                reward = 0.9
                                telemetry.recordExecution(executionState)
                                phases += "ACT: discovery-driven bring-up -> CONTROLLABLE — $executionEvidence"
                                executedId = "bring-up"
                                val held = VnicExecutionOutcome(executionState, executionEvidence, executionRaw)
                                executedOutcome = held
                                lastOutcome = held
                                break
                            } else {
                                bringUpResult = attempt
                                phases += "DISCOVERY: ${target.kind} did not reach controllable state — ${attempt.failReason ?: "connection/control verification incomplete"}"
                            }
                        }
                        if (bringUpResult?.ready == true) break
                    }

                    if (outcome.state == VnicExecutionState.FAILED && sideEffect) break
                    if (outcome.state != VnicExecutionState.FAILED && sideEffect) break
                }
                if (bringUpResult?.ready != true) {
                    lastOutcome?.let { last ->
                        executionState = last.state
                        executionEvidence = last.evidence
                        executionRaw = last.raw
                        reward = when (last.state) {
                            VnicExecutionState.VERIFIED, VnicExecutionState.CONTROLLABLE -> 0.9
                            VnicExecutionState.CONNECTED -> 0.7
                            VnicExecutionState.ATTEMPTED -> 0.4
                            VnicExecutionState.FAILED -> 0.2
                            else -> 0.5
                        }
                    }
                }
            }

            if (candidates.isNotEmpty() && bringUp != null && composedPathway?.executable != false) {
                phases += "SELECT: ${candidates.size} transport candidate(s) in priority order: ${candidates.joinToString { it.kind.name }}"
                val attemptLog = mutableListOf<String>()
                var selectedResult: VnicBringUpResult? = null
                var selectedTarget: VnicBringUpTarget? = null
                for (target in candidates) {
                    phases += "BRING-UP: trying ${target.kind} using target id '${target.id.take(100)}'"
                    val attempt = try {
                        bringUp.bringUp(target, observation.text)
                    } catch (e: Exception) {
                        VnicBringUpResult(
                            ready = false, route = "", controlLines = emptyList(),
                            log = listOf("bring-up threw: ${e.message ?: "unknown"}"),
                            connectionHeld = false,
                            failReason = "Bring-up threw: ${e.message ?: "unknown error"}."
                        )
                    }
                    attemptLog += "[${target.kind}] ${attempt.log.joinToString(" | ").take(400)}" + (attempt.failReason?.let { " — reason: ${it.take(300)}" } ?: "")
                    if (attempt.ready && attempt.connectionHeld && attempt.controlLines.isNotEmpty()) {
                        selectedResult = attempt
                        selectedTarget = target
                        break
                    }
                    phases += "BRING-UP: ${target.kind} did not reach controllable state — ${attempt.failReason ?: "connection/control verification incomplete"}"
                }
                val result = selectedResult ?: candidates.lastOrNull()?.let { last ->
                    // Preserve the most useful final failure rather than reporting a
                    // prior route's stale state as successful.
                    VnicBringUpResult(
                        ready = false, route = "", controlLines = emptyList(),
                        log = attemptLog,
                        connectionHeld = false,
                        failReason = "No transport candidate reached a verified controllable state. ${attemptLog.takeLast(3).joinToString(" ; ").take(900)}"
                    )
                }
                bringUpResult = result
                controlsMapped = result?.controlLines ?: emptyList()
                if (result != null && result.ready && result.connectionHeld && result.controlLines.isNotEmpty()) {
                    executionState = VnicExecutionState.CONTROLLABLE
                    executionEvidence = "Bring-up CONTROLLABLE: selected=${selectedTarget?.kind} route=${result.route}; tried=${candidates.joinToString { it.kind.name }}; controls=${result.controlLines.joinToString()}; connection held"
                    reward = 0.9
                } else {
                    executionState = VnicExecutionState.FAILED
                    executionEvidence = result?.failReason ?: "No candidate transport reached a controllable state."
                    reward = 0.2
                }
                telemetry.recordExecution(executionState)
                phases += "ACT: multi-transport bring-up -> $executionState — $executionEvidence"
                executedId = "bring-up"
                executedOutcome = VnicExecutionOutcome(executionState, executionEvidence, executionRaw)
                if (result?.ready != true) {
                    phases += "FALLBACK: direct bring-up did not complete; running the remaining registered discovery and task capabilities"
                    executePlanAndDiscover()
                }
            } else {
                if (composedPathway?.executable == false) {
                    phases += "ACT: typed multi-provider pathway is blocked; no provider operation or transport bring-up was dispatched"
                } else if (candidates.isNotEmpty()) {
                    phases += "ACT: transport candidates found (${candidates.joinToString { it.kind.name }}) but no bring-up port is attached — plan steps only; no connection will be held"
                }
                if (selected != null && executor != null) {
                    executePlanAndDiscover()
                } else if (selected != null) {
                    phases += "SELECT: ${selected} (no executor attached — plan only, nothing executed)"
                }
            }
        }

        // EVALUATE — Gap 1 (result→reasoning return path): what just ran
        // goes back through the reasoner — the same noteResult pattern the
        // older InvestigationLoop uses — so the next useful step is chosen
        // from what actually happened, not from the plan alone. The
        // evaluation is recorded in the phases, in `learned`, in the
        // cycle result, and as an episodic memory the next cycle can
        // recall. The scalar reward / mesh feedback in LEARN below is
        // untouched.
        var resultEvaluation: List<String> = emptyList()
        if (executedId != null && executedOutcome != null) {
            val ranId = executedId!!
            val ranOutcome = executedOutcome!!
            resultEvaluation = try {
                if (pathwayRequest != null) LocalRuleReasoner().noteResult(ranId, ranOutcome)
                else reasoner.noteResult(ranId, ranOutcome)
            } catch (_: Exception) {
                emptyList()
            }
            if (resultEvaluation.isNotEmpty()) {
                phases += "EVALUATE: result went back through the reasoner — next useful step: ${resultEvaluation.first().take(200)}"
                learned += "Next step from result: ${resultEvaluation.first().take(200)}"
                runCatching {
                    memory.remember(
                        VnicMemoryRecord(
                            type = VnicMemoryClass.EPISODIC,
                            content = "After $ranId (${ranOutcome.state}): ${resultEvaluation.joinToString("; ").take(300)}",
                            context = "result-evaluation cycle=$cycles",
                            confidence = 0.6
                        )
                    )
                }
            } else {
                phases += "EVALUATE: result went back through the reasoner — no next step suggested"
            }
        }

        // VERIFY — the execution state IS the verification: only a VERIFIED
        // outcome counts as a verified result, and only a CONTROLLABLE
        // outcome counts as a held, controllable link. Nothing else is upgraded.
        phases += "VERIFY: state=$executionState (dispatched is not proof of response)"

        // LEARN — feedback into the learning engine (mesh reinforce + record).
        phases += "LEARN: feedback reward=$reward"
        val feedback = learning.feedback(reward, mapOf("subject" to observation.subject, "action" to action, "state" to executionState.name))
        learned += "Feedback reward=$reward synaptic_updates=${feedback["synaptic_updates"]} loss=${"%.4f".format(learning.loss)}"
        if (executionRaw.isNotBlank()) learned += "raw=${executionRaw.take(200)}"

        // RETAIN — store the observation as an episodic memory now (after
        // recall, so it cannot match itself) and promote the working scratch.
        phases += "RETAIN: working -> persistent"
        memory.remember(
            VnicMemoryRecord(
                type = VnicMemoryClass.EPISODIC,
                content = observation.text,
                context = "subject=${observation.subject} source=${observation.source}",
                confidence = observation.confidence
            )
        )
        memory.setWorking("last_subject", observation.subject)
        memory.setWorking("last_action", action)
        memory.setWorking("last_state", executionState.name)

        // IMPROVE — activation decay, as in Python's process(); the next
        // cycle starts from richer memory and a reinforced mesh.
        mesh.decay()
        phases += "IMPROVE: activation decayed, memory + mesh updated for the next cycle"

        val durationMs = System.currentTimeMillis() - started
        telemetry.recordCycle(durationMs)
        return VnicCycleResult(
            subject = observation.subject,
            phases = phases,
            action = action,
            confidence = confidence,
            hypotheses = hypotheses,
            findings = findings,
            plan = plan,
            executionState = executionState,
            executionEvidence = executionEvidence,
            neuralActivity = neural,
            interpretation = parsed,
            learned = learned,
            resultEvaluation = resultEvaluation,
            durationMs = durationMs,
            bringUp = bringUpResult,
            controlsMapped = controlsMapped,
            pathway = composedPathway
        )
    }
}
