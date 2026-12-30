package com.ghosttap.core.vnic


/**
 * Reasoning — provider-independent by design.
 *
 * The VNIC core owns its task state, knowledge, history, capability map,
 * plans and records. A reasoning provider only ever returns text
 * (hypotheses, plan suggestions); it never owns memory or control, and the
 * core may ignore it. The default is the local rule reasoner — no network,
 * no key, no external model dependency.
 */
interface VnicReasoningProvider {
    val name: String
    fun hypotheses(observation: String, knownFacts: List<String>): List<String>
    fun planFor(goal: String, capabilityIds: List<String>): List<String>

    /**
     * Enriched planning (Defect 2 repair): the goal plus the full capability
     * entries (id AND title/description), the known facts, and the fresh
     * research findings. Known facts / findings are supporting context only —
     * they never gate planning and never override the current observation.
     * Default delegates to the ids-only call, so existing providers keep working.
     */
    fun planFor(
        goal: String,
        capabilities: List<VnicCapabilityInfo>,
        knownFacts: List<String>,
        findings: List<VnicFinding>
    ): List<String> = planFor(goal, capabilities.map { it.id })

    /**
     * Optional local diagnostic detail. No credentials or remote endpoint exist.
     */
    val lastFailureReason: String? get() = null

    /**
     * True when the last hypotheses or planFor call fell back to the
     * local helper was used instead of a remote provider.
     */
    val lastPlanFellBackToLocal: Boolean get() = false

    /**
     * Result-ingest (Gap 1): after a capability runs, its outcome goes
     * back through the reasoner so the next useful step is chosen from
     * what actually happened, not from the plan alone — the same
     * noteResult → refine pattern the older InvestigationLoop uses.
     * Returns plain-words next-step suggestions (possibly empty). The
     * default ignores the result, so existing providers keep working.
     */
    fun noteResult(capabilityId: String, outcome: VnicExecutionOutcome): List<String> = emptyList()
}

/**
 * Local rule reasoner. Keyword rules over the observation and the known
 * facts; plans are capability ids whose keywords match the goal. This is
 * the same honest approach as the existing RuleBasedReasoner: it says what
 * it can derive from the words in front of it, nothing more.
 *
 * Capability ids use short domain codes (ble, net, usb, nfc) while people
 * write the long words (bluetooth, wifi, serial). [SYNONYMS] bridges them
 * so "scan bluetooth devices" finds ble.scan.
 */
class LocalRuleReasoner : VnicReasoningProvider {
    companion object {
        val SYNONYMS = mapOf(
            "bluetooth" to "ble", "ble" to "bluetooth",
            "wifi" to "net", "wireless" to "net",
            "serial" to "usb", "uart" to "usb",
            "tag" to "nfc",
            "printer" to "print", "print" to "printer"
        )
    }

    override val name = "Built-in helper"

    override fun hypotheses(observation: String, knownFacts: List<String>): List<String> {
        val obs = observation.lowercase()
        val out = mutableListOf<String>()
        if ("bluetooth" in obs || "ble" in obs || "gatt" in obs) {
            out += "This looks like a Bluetooth device. Try finding Bluetooth devices, then connect and see what it can do."
        }
        if ("wifi" in obs || "ssid" in obs || "network" in obs || "ip" in obs) {
            out += "This looks network-related. Try checking the network first, before trying to control it."
        }
        if ("usb" in obs || "serial" in obs || "uart" in obs || "ch340" in obs) {
            out += "This looks like a device on a USB cable. Try the USB check first."
        }
        if ("nfc" in obs || "tag" in obs) {
            out += "This looks like a tap card. Try reading the card, then see what kind it is."
        }
        if ("printer" in obs || "print" in obs) {
            out += "This looks like a printer. Try finding out what kind it is, then a small test print only after you say yes."
        }
        if (knownFacts.isNotEmpty()) {
            out += "What we already know: ${knownFacts.joinToString("; ")}"
        }
        if (out.isEmpty()) {
            out += "Unknown device. No rule fits — look it up first, before trying to control it."
        }
        return out
    }

    override fun planFor(goal: String, capabilityIds: List<String>): List<String> {
        val words = goal.lowercase().split(Regex("\\W+")).filter { it.length > 2 }.toSet()
        if (words.isEmpty()) return emptyList()
        val expanded = words + words.mapNotNull { SYNONYMS[it] }
        return capabilityIds.filter { id ->
            val idWords = id.lowercase().split(Regex("[._]")).toSet()
            idWords.any { it in expanded } || expanded.any { w -> id.lowercase().contains(w) }
        }
    }

    /**
     * Enriched planning: match the goal words against id + title +
     * description, not the id alone — the registry descriptions are real
     * signal (e.g. "scan bluetooth" in a title matches "bluetooth" even
     * when the id is just "ble.scan").
     */
    override fun planFor(
        goal: String,
        capabilities: List<VnicCapabilityInfo>,
        knownFacts: List<String>,
        findings: List<VnicFinding>
    ): List<String> {
        val stopWords = setOf("the", "and", "for", "with", "this", "that", "from", "into", "onto", "then", "please", "want", "need", "help", "about", "device", "thing", "something", "find", "get", "look", "show", "tell")
        fun tokens(value: String): Set<String> {
            val normalized = value.lowercase()
                .replace(Regex("\\bwi[- ]?fi\\b"), "wifi")
                .replace(Regex("\\bbluetooth low energy\\b"), "ble")
            return Regex("[a-z0-9]+").findAll(normalized).map { it.value }.filter { it.length > 2 && it !in stopWords }.toSet()
        }
        val goalTokens = tokens(goal)
        if (goalTokens.isEmpty()) return emptyList()
        val expanded = goalTokens.toMutableSet()
        val intentAliases = mapOf(
            "nearest" to setOf("nearby", "discover", "scan", "rssi", "ble"),
            "closest" to setOf("nearby", "discover", "scan", "rssi", "ble"),
            "strongest" to setOf("signal", "spectrum", "rssi", "identify"),
            "snag" to setOf("signal", "spectrum", "capture"),
            "communicate" to setOf("connect", "gatt", "read", "notify", "listen", "subscribe", "services", "characteristics"),
            "talk" to setOf("connect", "gatt", "read", "notify", "listen", "subscribe"),
            "connection" to setOf("connect", "session", "persistent"),
            "connected" to setOf("connect", "session"),
            "leave" to setOf("hold", "persistent", "session"),
            "open" to setOf("connect", "session"),
            "dump" to setOf("read", "decode", "parse", "export", "nfc", "emv"),
            "hex" to setOf("decode", "parse", "tlv", "apdu"),
            "breakdown" to setOf("decode", "parse", "inspect", "analyze"),
            "protocol" to setOf("decode", "parse", "identify", "analyze"),
            "transfer" to setOf("copy", "write", "ndef", "nfc"),
            "cable" to setOf("usb", "serial", "uart", "inspect"),
            "cord" to setOf("usb", "serial", "uart", "inspect"),
            "plugged" to setOf("usb", "enumerate", "device"),
            "flash" to setOf("firmware", "bootloader", "program"),
            "flashed" to setOf("firmware", "bootloader", "program", "flash"),
            "emitted" to setOf("rf", "radio", "spectrum", "capture"),
            "frequency" to setOf("rf", "radio", "spectrum", "identify"),
        )
        for (word in goalTokens) {
            expanded.addAll(intentAliases[word].orEmpty())
            SYNONYMS[word]?.let { expanded += it }
            when (word) {
                "wifi", "wireless", "network", "lan", "tcp", "ip" -> expanded.addAll(listOf("wifi", "wireless", "network", "lan", "tcp", "ip"))
                "bluetooth", "ble", "gatt" -> expanded.addAll(listOf("bluetooth", "ble", "gatt"))
                "camera", "photo", "image", "visual", "ocr" -> expanded.addAll(listOf("camera", "photo", "image", "visual", "ocr"))
                "nfc", "tag", "card" -> expanded.addAll(listOf("nfc", "tag", "card"))
                "usb", "serial", "uart", "board" -> expanded.addAll(listOf("usb", "serial", "uart", "board"))
                "esp32", "espressif", "gpio", "firmware" -> expanded.addAll(listOf("esp32", "espressif", "gpio", "firmware", "virtualesp32"))
                "printer", "print", "receipt" -> expanded.addAll(listOf("printer", "print", "receipt"))
                "aircrack", "aircrack-ng", "wireless-audit" -> expanded.addAll(listOf("aircrack", "aircrack-ng", "wireless", "adapter", "monitor"))
            }
        }
        val ranked = mutableListOf<Triple<Int, Int, String>>()
        capabilities.forEachIndexed { index, cap ->
            val idTokens = tokens(cap.id)
            val titleTokens = tokens(cap.title)
            val categoryTokens = tokens(cap.category)
            val inputTokens = tokens(cap.inputs.joinToString(" "))
            val descriptionTokens = tokens(cap.description)
            var score = 0
            expanded.forEach { word ->
                score += when {
                    word in idTokens -> 6
                    word in titleTokens -> 5
                    word in categoryTokens -> 4
                    word in inputTokens -> 2
                    word in descriptionTokens -> 1
                    else -> 0
                }
            }
            val sideEffectRequested = Regex(
                """(?i)\b(turn|switch|set|toggle|send|write|display|show|print|restart|reboot|flash|erase|start|stop|activate|deactivate|unlock|lock|open|close|connect|disconnect|communicate|subscribe|notify|transfer|copy)\b"""
            ).containsMatchIn(goal)
            val requiresExplicitAction = cap.riskLevel.equals("WRITE", ignoreCase = true) ||
                cap.riskLevel.equals("CONTROL", ignoreCase = true)
            // EMV payment-card reads and protocol analysis remain available.
            // Never turn a payment-card transfer/clone phrase into a write or
            // replay capability; the NDEF two-tag workflow is for compatible
            // user data, not payment credentials or transaction secrets.
            val paymentCredentialTransfer = Regex(
                """(?i)\b(emv|payment(?:\s+card)?|credit\s+card|debit\s+card|bank\s+card)\b"""
            ).containsMatchIn(goal) && Regex(
                """(?i)\b(copy|clone|duplicate|transfer|write|replay)\b"""
            ).containsMatchIn(goal)
            // KiwiSDR operations are explicitly remote-receiver workflows.
            // A generic RF/frequency request must not silently become a
            // public remote receiver search or tune operation.
            val kiwiSdrCapability = cap.id.contains("kiwisdr", ignoreCase = true)
            val remoteReceiverRequested = Regex(
                """(?i)\b(remote|kiwisdr|receiver|kiwi\s*sdr)\b"""
            ).containsMatchIn(goal)
            if (score > 0 &&
                (!requiresExplicitAction || (sideEffectRequested && !paymentCredentialTransfer)) &&
                (!kiwiSdrCapability || remoteReceiverRequested)
            ) {
                ranked += Triple(index, score, cap.id)
            }
        }
        return ranked.sortedWith(
            compareByDescending<Triple<Int, Int, String>> { it.second }.thenBy { it.first }
        ).map { it.third }
    }

    /**
     * Result-ingest (Gap 1): rule-based evaluation of what just ran —
     * a step that worked means the next step can build on its result; a
     * step that failed means the next step should try a different check,
     * not the same one again.
     */
    override fun noteResult(capabilityId: String, outcome: VnicExecutionOutcome): List<String> = when (outcome.state) {
        VnicExecutionState.VERIFIED, VnicExecutionState.CONTROLLABLE ->
            listOf("$capabilityId worked — the device answered, so the next step can build on that result.")
        VnicExecutionState.CONNECTED ->
            listOf("$capabilityId connected — the next step can try reading from it.")
        VnicExecutionState.ATTEMPTED ->
            listOf("$capabilityId was tried but no answer came back — the next step should check the device is still there before trying again.")
        VnicExecutionState.FAILED ->
            listOf("$capabilityId did not work — the next step should try a different check, not the same one again.")
        else -> emptyList()
    }
}

/**
 * Reasoner indirection (Defect 1 repair): the core holds this one object
 * for its whole life, while the engine swaps the live delegate underneath
 * it whenever the host/runtime configuration changes. Swapping the
 * delegate never rebuilds the core, so mesh, memory, learning and
 * telemetry survive a reconfigure. Delegates every call and every
 * diagnostic label to the current delegate.
 */
class SwitchableReasoner(initial: VnicReasoningProvider) : VnicReasoningProvider {
    @Volatile
    var delegate: VnicReasoningProvider = initial

    override val name: String get() = delegate.name
    override val lastFailureReason: String? get() = delegate.lastFailureReason
    override val lastPlanFellBackToLocal: Boolean get() = delegate.lastPlanFellBackToLocal

    override fun hypotheses(observation: String, knownFacts: List<String>): List<String> =
        delegate.hypotheses(observation, knownFacts)

    override fun planFor(goal: String, capabilityIds: List<String>): List<String> =
        delegate.planFor(goal, capabilityIds)

    override fun planFor(
        goal: String,
        capabilities: List<VnicCapabilityInfo>,
        knownFacts: List<String>,
        findings: List<VnicFinding>
    ): List<String> = delegate.planFor(goal, capabilities, knownFacts, findings)

    override fun noteResult(capabilityId: String, outcome: VnicExecutionOutcome): List<String> =
        delegate.noteResult(capabilityId, outcome)
}
