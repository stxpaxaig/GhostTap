package com.ghosttap.core

import android.app.Application
import org.json.JSONArray
import org.json.JSONObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * One machine-readable belief the reasoning engine holds about the target.
 * Hypotheses are EVIDENCE — they update as results come in, and they are
 * never presented as verified facts. Confidence is 0.0..1.0.
 */
data class Hypothesis(
    val text: String,
    val confidence: Double,
    val supporting: List<String> = emptyList(),
    val contradicting: List<String> = emptyList()
)

/**
 * A reasoning provider refines investigation plans and learns from results.
 *
 * The phone has no on-device LLM. The default provider is [RuleBasedReasoner]:
 * an evidence-driven local reasoner (hypotheses with confidence, failure
 * tracking, identifier extraction) that works fully offline. It is NEVER
 * labeled as AI — its statusLine says exactly what it is.
 *
 * All investigation reasoning is local and deterministic. VNIC task planning
 * and capability execution are coordinated by the authenticated Termux host.
 */
interface ReasoningProvider {
    val name: String
    val configured: Boolean

    /** One line describing exactly which engine is active. Always shown in UI. */
    val statusLine: String

    suspend fun refinePlan(
        target: IntelTarget,
        steps: List<PlanStep>,
        knowledge: String
    ): List<PlanStep>

    /** Feed an execution result back into the engine's evidence. */
    fun noteResult(capabilityId: String, result: OpResult) {}

    /**
     * Feed research findings into the engine's evidence (default: ignore).
     * Findings carry their own verified flag — unverified findings must stay
     * leads, never facts.
     */
    fun noteFindings(findings: List<Finding>) {}

    /**
     * Ask for background on identifiers (default: nothing). Local providers
     * return only context they can ground in available evidence.
     */
    suspend fun backgroundOn(topic: String): String = ""

    /**
     * Draft a DynamicCapabilityDef JSON for a capability gap (default: none).
     * The draft is NEVER trusted — DynamicCapabilityRuntime validates it and
     * PROVES it by running its steps through the real engine before anything
     * is registered. An empty string means "no draft".
     */
    suspend fun draftCapabilityJson(
        gapDescription: String,
        available: List<IntelCapability>
    ): String = ""

    /**
     * Draft a JavaScript extension for a capability gap (default: none).
     * Returns JSON {"title": "...", "jsSource": "..."} or "".
     * The draft is NEVER trusted — ScriptRuntime validates the syntax and
     * contract and PROVES it by executing it in the locked-down sandbox
     * before anything is registered. An empty string means "no draft".
     */
    suspend fun draftScriptJson(
        gapDescription: String,
        available: List<IntelCapability>
    ): String = ""

    /** Current hypotheses, newest understanding first. */
    fun hypotheses(): List<Hypothesis> = emptyList()

    /** Free-text notes from the last refine (remote engine only). */
    fun lastNotes(): String = ""

    /** Clear per-investigation evidence when a new investigation starts. */
    fun reset() {}
}

/**
 * Evidence-driven local reasoner. More than keyword matching:
 * - tracks per-capability failures and deprioritizes repeat offenders,
 * - extracts identifiers (MAC/IP/host) from successful results into context,
 * - maintains hypotheses with confidence that strengthen/weaken on evidence,
 * - folds memory (knowledge string) into ordering.
 *
 * Fully offline. Labeled "Local reasoning (on-device rules)" — never AI.
 */
class RuleBasedReasoner : ReasoningProvider {
    override val name = "Local reasoning (on-device rules)"
    override val configured = true
    override val statusLine = "Local reasoning (on-device rules) — not an AI model."

    private val failures = mutableMapOf<String, Int>()
    private val failureNotes = mutableMapOf<String, MutableList<String>>()
    private val successes = mutableSetOf<String>()
    private val foundIdentifiers = mutableMapOf<String, String>() // id -> where
    private val hyps = mutableListOf<Hypothesis>()

    private val macRegex = Regex("(?i)\\b([0-9A-F]{2}[:-]){5}[0-9A-F]{2}\\b")
    private val ipv4Regex = Regex("\\b(?:\\d{1,3}\\.){3}\\d{1,3}\\b")
    private val hostRegex = Regex("(?i)\\b([a-z0-9-]+\\.)+(com|net|org|io|local|lan)\\b")

    override fun reset() {
        failures.clear()
        failureNotes.clear()
        successes.clear()
        foundIdentifiers.clear()
        hyps.clear()
    }

    override fun noteResult(capabilityId: String, result: OpResult) {
        val evidence = "${result.summary.take(160)}"
        if (result.ok) {
            successes.add(capabilityId)
            // Extract identifiers from real output into the target context.
            val hay = result.summary + "\n" + result.data
            macRegex.findAll(hay).map { it.value }.distinct().take(3).forEach {
                foundIdentifiers[it] = capabilityId
            }
            ipv4Regex.findAll(hay).map { it.value }.distinct().take(3).forEach {
                foundIdentifiers[it] = capabilityId
            }
            hostRegex.findAll(hay).map { it.value }.distinct().take(3).forEach {
                foundIdentifiers[it] = capabilityId
            }
            upsertHypothesis(
                "Evidence from $capabilityId looks usable on this target.",
                0.7, evidence, null
            )
        } else {
            val n = (failures[capabilityId] ?: 0) + 1
            failures[capabilityId] = n
            failureNotes.getOrPut(capabilityId) { mutableListOf() }.add(evidence)
            upsertHypothesis(
                "$capabilityId has failed $n time(s) on this target.",
                (0.5 + 0.15 * n).coerceAtMost(0.95),
                evidence, null
            )
            // A contradicting data point weakens any success hypothesis for it.
            weakenHypothesesContaining(capabilityId, "looks usable")
        }
    }

    override fun hypotheses(): List<Hypothesis> = hyps.toList()

    /**
     * Fold research findings into hypotheses. Verified findings (past
     * investigations, learned controls, the app's own tables) strengthen a
     * belief; unverified ones are capped at 0.5 and labeled as leads.
     */
    override fun noteFindings(findings: List<Finding>) {
        for (f in findings.take(10)) {
            val conf = if (f.verified) {
                (f.confidence + 0.1).coerceAtMost(1.0)
            } else {
                f.confidence.coerceAtMost(0.5)
            }
            upsertHypothesis(
                "Research: ${f.text.take(140)}",
                conf,
                "source: ${f.source}",
                if (!f.verified) "unverified — a lead, not a fact" else null
            )
        }
    }

    /**
     * Draft a capability for a gap by composing READ-only registry tools whose
     * titles match the gap's keywords, filling args from identifiers spotted
     * in the gap text. Best-effort: the runtime TEST proves it, and an empty
     * string here just means "no draft" — never a fake capability.
     */
    override suspend fun draftCapabilityJson(
        gapDescription: String,
        available: List<IntelCapability>
    ): String {
        val picked = pickGapTools(gapDescription, available)
        if (picked.isEmpty()) return ""
        val keywords = gapKeywords(gapDescription)
        val def = DynamicCapabilityDef(
            id = "dyn.gap" + (System.currentTimeMillis() % 100000),
            title = "Gap probe: ${keywords.take(3).joinToString(" ")}",
            detail = "Auto-composed probe for: ${gapDescription.take(200)}. " +
                "Each step is an existing read-only tool; the test run proves it.",
            riskLevel = "READ",
            steps = picked.map { (c, args) -> DynStep(c.id, args) },
            assertions = listOf(DynAssertion("ok", "true")),
            origin = "ghost-intel/rule-based"
        )
        return DynamicCapabilityDef.toJson(def)
    }

    /**
     * Draft a genuine JavaScript probe for a gap: a template script that runs
     * the same READ-only tools the composer would pick, but as real scripted
     * logic (loop, JSON shaping, findings) through the ghost.run host API.
     * The sandbox TEST proves it; an empty string means "no draft".
     */
    override suspend fun draftScriptJson(
        gapDescription: String,
        available: List<IntelCapability>
    ): String {
        val picked = pickGapTools(gapDescription, available).take(3)
        if (picked.isEmpty()) return ""
        val sb = StringBuilder()
        sb.append("// Auto-drafted probe for: ")
            .append(gapDescription.take(120).replace("\n", " ")).append("\n")
        sb.append("function main(args) {\n")
        sb.append("  var findings = [];\n")
        sb.append("  var data = {};\n")
        sb.append("  var allOk = true;\n")
        for ((i, pair) in picked.withIndex()) {
            val (cap, capArgs) = pair
            val argsJson = JSONObject(capArgs).toString()
                .replace("\\", "\\\\")
                .replace("\"", "\\\"")
            sb.append("  var r$i = JSON.parse(ghost.run(\"${cap.id}\", \"$argsJson\"));\n")
            sb.append("  data[\"${cap.id}\"] = r$i.summary;\n")
            sb.append("  if (!r$i.ok) { allOk = false; }\n")
            val safeTitle = cap.title.replace("\"", "'").take(80)
            sb.append("  findings.push({title: \"$safeTitle\", text: r$i.summary});\n")
        }
        sb.append("  ghost.log(\"probe done: \" + findings.length + \" tool(s) ran\");\n")
        sb.append("  return JSON.stringify({ok: allOk, findings: findings, data: data});\n")
        sb.append("}\n")
        val title = "Scripted probe: ${picked.first().first.title.take(40)}"
        return ScriptDraft.toJson(title, sb.toString())
    }

    private fun gapKeywords(gapDescription: String): List<String> {
        // Ignore structural prose from the generated gap description. Only
        // target-specific terms should be allowed to select existing tools.
        val stopWords = setOf(
            "capability", "capabilities", "target", "kind", "needed",
            "unregistered", "text", "this", "that", "with", "from",
            "unknown", "thing", "matching", "tools", "tool", "there",
            "into", "about", "what", "when", "where", "which", "have",
            "just", "some", "them", "their", "they", "does", "could",
            "would", "should", "nothing", "at", "all", "for"
        )
        return gapDescription.split(Regex("[^A-Za-z0-9]+"))
            .map { it.trim() }
            .filter { it.length >= 4 && it.lowercase() !in stopWords }
            .distinct()
            .take(8)
    }

    /**
     * READ-only registry tools matching the gap's keywords, with args filled
     * from identifiers spotted in the gap text. Shared by the composed and
     * scripted drafters.
     */
    private fun pickGapTools(
        gapDescription: String,
        available: List<IntelCapability>
    ): List<Pair<IntelCapability, Map<String, String>>> {
        val keywords = gapKeywords(gapDescription)
        val reads = available.filter { it.riskLevel == "READ" && !it.id.startsWith("intel.") }
        val picked = mutableListOf<IntelCapability>()
        fun takeMatch(pred: (IntelCapability) -> Boolean) {
            if (picked.size >= 4) return
            reads.firstOrNull { c -> c.id !in picked.map { it.id } && pred(c) }
                ?.let { picked.add(it) }
        }
        for (kw in keywords) {
            takeMatch { c ->
                c.title.contains(kw, ignoreCase = true) ||
                    c.detail.contains(kw, ignoreCase = true) ||
                    c.id.contains(kw, ignoreCase = true)
            }
        }
        if (picked.isEmpty()) {
            // Identifier-driven fallback: a MAC wants a scan, an IP wants a ping.
            val mac = macRegex.find(gapDescription)?.value
            val ip = ipv4Regex.find(gapDescription)?.value
            if (mac != null) takeMatch { it.id.contains("scan", ignoreCase = true) }
            if (ip != null) takeMatch { it.id.contains("ping", ignoreCase = true) }
        }
        return picked.map { c -> c to fillArgs(c, gapDescription) }
    }

    /** Best-effort arg fill from identifiers spotted in the gap text. */
    private fun fillArgs(cap: IntelCapability, gap: String): Map<String, String> {
        val out = mutableMapOf<String, String>()
        val mac = macRegex.find(gap)?.value
        val ip = ipv4Regex.find(gap)?.value
        for (inp in cap.inputs) {
            val v = when {
                mac != null && (inp.contains("mac", ignoreCase = true) || inp == "hint") -> mac
                ip != null && (inp.contains("host", ignoreCase = true) || inp == "url") -> ip
                else -> null
            }
            if (v != null) out[inp] = v
        }
        return out
    }

    override suspend fun refinePlan(
        target: IntelTarget,
        steps: List<PlanStep>,
        knowledge: String
    ): List<PlanStep> {
        // Dedupe by capability id, keep first.
        val seen = mutableSetOf<String>()
        val deduped = steps.filter { seen.add(it.capabilityId) }
        // Memory-informed: knowledge mentioning past failures of an id counts
        // as one more strike against it.
        val memoryStrikes = mutableMapOf<String, Int>()
        if (knowledge.isNotBlank()) {
            for (s in deduped) {
                val id = s.capabilityId
                if (knowledge.contains(id, ignoreCase = true) &&
                    knowledge.contains("fail", ignoreCase = true)
                ) {
                    memoryStrikes[id] = (memoryStrikes[id] ?: 0) + 1
                }
            }
        }

        // Order: untried auto probes first, then untried proposed, then
        // previously-failed (demoted, auto cleared, reason noted).
        val fresh = mutableListOf<PlanStep>()
        val stale = mutableListOf<PlanStep>()
        for (s in deduped) {
            val strikes = (failures[s.capabilityId] ?: 0) + (memoryStrikes[s.capabilityId] ?: 0)
            if (strikes > 0) {
                stale.add(
                    s.copy(
                        why = s.why + " (failed ${strikes}x before — tap RUN to retry anyway)",
                        auto = false
                    )
                )
            } else {
                fresh.add(s)
            }
        }
        val ordered = (fresh.sortedByDescending { it.auto } +
            stale.sortedByDescending { it.auto })

        // Identifier follow-ups: if we extracted an identifier and no step
        // references it yet, note it — the planner's next planFor will pick
        // it up, and the UI shows it via hypotheses.
        //
        // Termux guard (v3 piece 3): a Termux step the gate forbids
        // (setting off, Termux missing, probe never said the tool is
        // there) never reaches the plan, whichever reasoner drafted it.
        return TermuxPlanSelection.filterSteps(ordered)
    }

    private fun upsertHypothesis(
        text: String, confidence: Double, support: String?, contradict: String?
    ) {
        val i = hyps.indexOfFirst { it.text == text }
        val clamped = confidence.coerceIn(0.0, 1.0)
        if (i >= 0) {
            val h = hyps[i]
            val sup = (h.supporting + listOfNotNull(support)).distinct().take(5)
            val con = (h.contradicting + listOfNotNull(contradict)).distinct().take(5)
            hyps[i] = h.copy(confidence = clamped, supporting = sup, contradicting = con)
        } else {
            hyps.add(
                0, Hypothesis(
                    text, clamped,
                    supporting = listOfNotNull(support).take(5),
                    contradicting = listOfNotNull(contradict).take(5)
                )
            )
        }
        if (hyps.size > 12) hyps.subList(12, hyps.size).clear()
    }

    private fun weakenHypothesesContaining(id: String, phrase: String) {
        for (i in hyps.indices) {
            val h = hyps[i]
            if (h.text.contains(id) && h.text.contains(phrase)) {
                hyps[i] = h.copy(confidence = (h.confidence - 0.2).coerceAtLeast(0.1))
            }
        }
    }
}


/**
 * Investigation reasoning adapter for the authenticated Termux VNIC core.
 *
 * Termux supplies persistent cognition, research-backed hypotheses and plan
 * ordering. The existing local reasoner remains active as a complementary
 * source and fallback; host output never removes locally available steps.
 * Dynamic capability/script drafting and result evidence remain intact.
 */
class TermuxReasoningProvider(
    private val fallback: RuleBasedReasoner,
    private val submitter: (String, List<String>, List<Finding>) -> JSONObject?
) : ReasoningProvider {
    override val name = "Termux-hosted VNIC cognition core"
    override val configured = true

    @Volatile private var hostHypotheses: List<Hypothesis> = emptyList()
    @Volatile private var hostNotes: String = ""
    @Volatile private var hostFailure: String? = null
    @Volatile private var latestFindings: List<Finding> = emptyList()

    override val statusLine: String
        get() = hostFailure?.let { "Termux VNIC unavailable ($it); local evidence reasoning remains active." }
            ?: "Termux VNIC cognition core · persistent local memory, research and planning."

    private fun strings(payload: JSONObject, key: String): List<String> {
        val array = payload.optJSONArray(key) ?: return emptyList()
        return buildList {
            for (index in 0 until array.length()) {
                val value = array.optString(index)
                if (value.isNotBlank()) add(value)
            }
        }
    }

    private suspend fun request(goal: String, knowledge: List<String>): JSONObject? =
        withContext(Dispatchers.IO) {
            runCatching { submitter(goal, knowledge, latestFindings) }
                .getOrNull()
                ?.takeIf { it.optBoolean("accepted", false) }
        }

    override suspend fun refinePlan(
        target: IntelTarget,
        steps: List<PlanStep>,
        knowledge: String
    ): List<PlanStep> {
        val localPlan = fallback.refinePlan(target, steps, knowledge)
        val response = request(target.text, knowledge.lineSequence().filter { it.isNotBlank() }.toList())
        if (response == null) {
            hostFailure = "no authenticated planning response"
            hostNotes = "Termux host did not return an accepted plan; local reasoning was retained."
            return localPlan
        }
        hostFailure = null
        hostHypotheses = strings(response, "hypotheses").map { text ->
            Hypothesis(text = text, confidence = 0.5, supporting = listOf("Termux VNIC core output"))
        }
        hostNotes = (strings(response, "phases") + strings(response, "findings"))
            .joinToString("\n")
        val hostIds = strings(response, "plan")
        val hostOrdered = hostIds.mapNotNull { id ->
            localPlan.firstOrNull { it.capabilityId == id }
                ?: steps.firstOrNull { it.capabilityId == id }
        }
        // Host ordering is additive: every locally available step survives.
        return (hostOrdered + localPlan).distinctBy { it.capabilityId }
    }

    override fun noteResult(capabilityId: String, result: OpResult) {
        fallback.noteResult(capabilityId, result)
    }

    override fun noteFindings(findings: List<Finding>) {
        latestFindings = findings.toList()
        fallback.noteFindings(findings)
    }

    override suspend fun backgroundOn(topic: String): String {
        val response = request(topic, emptyList()) ?: return ""
        hostFailure = null
        hostNotes = (strings(response, "phases") + strings(response, "findings"))
            .joinToString("\n")
        return hostNotes
    }

    override suspend fun draftCapabilityJson(
        gapDescription: String,
        available: List<IntelCapability>
    ): String = fallback.draftCapabilityJson(gapDescription, available)

    override suspend fun draftScriptJson(
        gapDescription: String,
        available: List<IntelCapability>
    ): String = fallback.draftScriptJson(gapDescription, available)

    override fun hypotheses(): List<Hypothesis> =
        (hostHypotheses + fallback.hypotheses()).distinctBy { it.text }

    override fun lastNotes(): String = hostNotes

    override fun reset() {
        fallback.reset()
        hostHypotheses = emptyList()
        hostNotes = ""
        hostFailure = null
        latestFindings = emptyList()
    }
}

/** Local-only reasoning selector. No remote model, endpoint, key, or API transport exists. */
object ReasonerPicker {
    @Suppress("UNUSED_PARAMETER")
    fun pick(app: Application, local: RuleBasedReasoner): ReasoningProvider = local

    @Suppress("UNUSED_PARAMETER")
    fun activeName(app: Application, local: RuleBasedReasoner): String = local.name

    @Suppress("UNUSED_PARAMETER")
    fun activeStatus(app: Application, local: RuleBasedReasoner): String =
        "Local reasoning — Termux VNIC host coordinates task execution when connected."
}
