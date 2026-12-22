package com.ghosttap.core.ops

import com.ghosttap.core.CapabilityRegistry
import com.ghosttap.core.IntelCapability
import com.ghosttap.core.OpResult
import com.ghosttap.core.TermuxPlanSelection

/**
 * The single list of operations the user can pick. The entry screen,
 * the planner, the loop and VNIC all read from here — an operation
 * that is not registered is invisible to all of them.
 *
 * Registration is idempotent: registering the same id twice keeps the
 * latest definition. That is what lets area packages (1–7) add their
 * operations later without touching this file.
 */
object OperationRegistry {

    private val ops = LinkedHashMap<String, Operation>()

    /** Register one operation (overwrites any earlier definition with the same id). */
    @Synchronized
    fun register(op: Operation) {
        ops[op.id] = op
    }

    /** Look one operation up by id. Null when nothing is registered under that id. */
    @Synchronized
    fun get(id: String): Operation? = ops[id]

    /**
     * Resolve an explicitly named operation command without invoking the
     * intelligence planner or any transport/device matcher. Only exact
     * registered IDs are accepted; this is deliberately not fuzzy matching.
     */
    @Synchronized
    fun resolveExplicitCommand(command: String): Operation? {
        var candidate = command.trim().lowercase()
        candidate = candidate.removeSurrounding("`", "`").removeSurrounding("\"", "\"")
        val prefixes = listOf("please run ", "run ", "execute ", "perform ")
        prefixes.firstOrNull { candidate.startsWith(it) }?.let {
            candidate = candidate.removePrefix(it).trim()
        }
        return ops[candidate]
    }


    /**
     * Resolve common user language to a native, app-owned Android operation.
     * These deterministic intents run before VNIC/privileged backend selection,
     * so basic phone diagnostics never accidentally request Shizuku or Termux.
     */
    @Synchronized
    fun resolveNativeIntent(command: String): Operation? {
        val normalized = command.trim().lowercase()
            .replace(Regex("[^a-z0-9 ]"), " ")
            .replace(Regex("\\s+"), " ")
        val operationId = when (normalized) {
            "device info", "device information", "phone info", "phone information",
            "show device info", "show device information", "show phone details",
            "what phone is this", "identify this phone", "read device details" ->
                "native.android.device-summary"
            "storage", "storage status", "check storage", "show storage",
            "how much storage is left", "how much phone storage is available",
            "phone storage" -> "native.android.storage"
            "battery", "battery status", "check battery", "show battery",
            "phone battery", "what is my battery level" ->
                "native.android.battery"
            "network", "network status", "check network", "check network status",
            "check network connection", "internet status", "what network am i on",
            "show active network" -> "native.android.network-state"
            else -> return null
        }
        return ops[operationId]
    }

    /** Every registered operation, in registration order. */
    @Synchronized
    fun all(): List<Operation> = ops.values.toList()

    /** Every registered operation in one area, in registration order. */
    @Synchronized
    fun byArea(area: OperationArea): List<Operation> =
        ops.values.filter { it.area == area }

    /** The areas that have at least one operation, in first-seen order. */
    @Synchronized
    fun areas(): List<OperationArea> = ops.values.map { it.area }.distinct()

    /** Test-only: empties the registry so tests start from a known state. Never called by the app. */
    @Synchronized
    internal fun clear() {
        ops.clear()
    }

    /**
     * Publishes every registered operation to the [CapabilityRegistry] so
     * the planner, the loop and VNIC can see and run them through the
     * same [com.ghosttap.core.IntelEngine.run] path as every other
     * capability. Idempotent — safe to call again when new operations
     * are registered later.
     */
    @Synchronized
    fun publishToCapabilityRegistry(context: OperationContext) {
        ops.values.forEach { op ->
            CapabilityRegistry.register(op.asCapability(context))
        }
    }
}

/**
 * The bridge to the existing [CapabilityRegistry]: one operation becomes
 * one [IntelCapability] with the same id, title and plain-words detail,
 * so the planner can emit the operation's id and the loop can run it.
 * The capability's run executes the operation through a fresh
 * [OperationRunner] bound to [context] — preparation, execution and
 * verification all still happen, and the [OperationResult] is mapped to
 * an [OpResult] (DONE → ok=true, anything else → ok=false with the
 * plain-words reason). Nothing is re-implemented here.
 *
 * Plan-step args reach the operation through the context's choice
 * channel: before the runner starts, the step's args are seeded into
 * [OperationContext.pendingChoice] ([TermuxPlanSelection.ARG_COMMAND]
 * for a composed command, [TermuxPlanSelection.ARG_SCRIPT_TITLE] for
 * a script to run, "choice"/"pendingChoice" for anything else that
 * asks the user to pick) and into [OperationContext.pendingArgs]
 * ([TermuxPlanSelection.ARG_PREFIX] keys become the named script
 * arguments). Without this the args map was dropped here and a step
 * like termux.run-command could never carry the command the plan
 * composed — its preparation step would ask the user to type one
 * instead, and the autonomous loop would log a failure. The seeded
 * values are restored afterwards, so a manual run that already had a
 * pending choice is never clobbered.
 */
fun Operation.asCapability(context: OperationContext): IntelCapability =
    IntelCapability(
        id = id,
        title = title,
        detail = description,
        category = area.capabilityCategory,
        inputs = inputs,
        outputs = listOf("outcome: what actually happened, in plain words"),
        preconditions = prerequisites,
        readOnly = riskLevel == "READ",
        riskLevel = riskLevel,
        effects = description,
        verified = verified,
        composition = composition,
        sourceMethod = when {
            sourceMethods.isNotEmpty() -> sourceMethods.joinToString(";")
            route != null -> "Manual: $route screen (operation $id)"
            else -> "Operation: $id"
        },
        run = { args ->
            val savedChoice = context.pendingChoice
            val savedArgs = context.pendingArgs
            val seededChoice = args["pendingChoice"]
                ?: args[TermuxPlanSelection.ARG_COMMAND]
                ?: args[TermuxPlanSelection.ARG_SCRIPT_TITLE]
                ?: args["choice"]
            if (seededChoice != null) context.pendingChoice = seededChoice
            // Preserve every declared operation input as a named argument,
            // while retaining the existing arg.* convention used by scripts.
            // Reserved choice keys remain in pendingChoice, not pendingArgs.
            val seededArgs = args
                .filterKeys {
                    it in inputs || it.startsWith(TermuxPlanSelection.ARG_PREFIX)
                }
                .mapKeys {
                    if (it.key.startsWith(TermuxPlanSelection.ARG_PREFIX)) {
                        it.key.removePrefix(TermuxPlanSelection.ARG_PREFIX)
                    } else it.key
                }
            if (seededArgs.isNotEmpty()) context.pendingArgs = seededArgs
            try {
                when (val result = OperationRunner(context).run(this)) {
                    is OperationResult.Done ->
                        OpResult(true, result.reason.removePrefix("${title}: "), result.evidence)
                    is OperationResult.Failed ->
                        OpResult(false, result.reason, result.evidence)
                    is OperationResult.NeedsUserAction ->
                        OpResult(false, result.prompt, result.evidence)
                    is OperationResult.NeedsUserChoice ->
                        OpResult(false, result.reason, result.evidence)
                }
            } catch (cancel: kotlinx.coroutines.CancellationException) {
     throw cancel
 } catch (e: Exception) {
                OpResult(false, "Operation '$id' failed: ${e.message ?: "unknown problem"}")
            } finally {
                context.pendingChoice = savedChoice
                context.pendingArgs = savedArgs
            }
        }
    )
