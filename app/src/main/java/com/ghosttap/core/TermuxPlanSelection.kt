package com.ghosttap.core

import java.net.URI

/**
 * Piece 3 (v3) — the intelligence picks Termux tools.
 *
 * This is the selection wiring only. It does NOT run anything, does
 * NOT replace the planner, and does NOT touch the loop. It answers two
 * questions the planner and the reasoners ask before a Termux step is
 * ever offered:
 *
 * 1. "Can this Termux job run right now?" — the gate ([TermuxPlanGate]).
 *    A Termux step is offered when Termux is installed, Ghost Tap has
 *    the required run permission, and the last real probe confirms
 *    the specific capability is present and enabled. The legacy
 *    useTermuxInPlans preference is not a master switch: it cannot
 *    hide an installed, verified execution subsystem from intelligence.
 *    A capability the probe says is absent or has not checked is never
 *    offered as if it works.
 * 2. "Which Termux tool does this job need?" — the capability→op map
 *    ([TermuxJob]) plus [stepsFor], which turns a target into concrete
 *    plan steps only when every input the step needs can be read from
 *    the target itself.
 *
 * How the gate gets its live values: the app sets [gateProvider] once
 * at startup (GhostTapApp, next to the TermuxEngine registration) to a
 * function that reads the TermuxViewModel's current state. Until it is
 * set — and in unit tests, where it is never set — every answer is
 * "no": nothing Termux is ever offered. The planner, the loop and the
 * reasoners all read through here, so there is one gate, not three.
 *
 * Commands are composed from FIXED templates plus identifiers pulled
 * out of the target text by regex (an IP, a host name, a URL). Raw
 * target text is NEVER pasted into a command: the host must match the
 * same letters-digits-dots-dashes pattern the Termux screen's host box
 * already enforces, and an IP's octets must each be 0–255. A job whose
 * inputs cannot be pinned down this way gets no step — the plan simply
 * does not offer it.
 *
 * Pure Kotlin, no Android framework — unit-testable on the JVM.
 */
object TermuxPlanSelection {

    // ----- Plan-step arg keys (the contract with Operation.asCapability) -----
    //
    // A plan step carries its details in its args map. The operations
    // layer reads a pending choice from OperationContext, so
    // asCapability seeds that channel from these keys before running:
    // "command" -> the composed command for termux.run-command,
    // "scriptTitle" -> the script title for termux.run-approved-script,
    // "arg.<name>" -> one named argument for that script (e.g.
    // "arg.host" for the check-network script's host box).

    /** Args key: the composed command a termux.run-command step runs. */
    const val ARG_COMMAND = "command"

    /** Args key: the script title a termux.run-approved-script step runs. */
    const val ARG_SCRIPT_TITLE = "scriptTitle"

    /** Args prefix: "arg.<name>" carries one named script argument. */
    const val ARG_PREFIX = "arg."

    // ----- The gate -----

    /**
     * A snapshot of "can Termux do this job right now". Built by the
     * app from the TermuxViewModel; [availableCapabilities] holds the
     * ids of the probed capabilities that are YES and switched on.
     * Capability ids come from TermuxRegistry.defaultCapabilities.
     * Advanced families are gated independently: firmware-analysis,
     * embedded-debug, iot-protocols, bluetooth-analysis, matter-thread,
     * zigbee-tools, sdr-rf-tools, serial-usb-tools, canbus-tools, jtag-swd-tools.
     */
    data class TermuxPlanGate(
        val useTermuxInPlans: Boolean,
        val termuxInstalled: Boolean,
        val hasRunPermission: Boolean,
        val availableCapabilities: Set<String> = emptySet()
    ) {
        /** Termux itself is usable for a job at all (no capability needed). */
        fun termuxReady(): Boolean =
            termuxInstalled && hasRunPermission

        /** One probed capability is usable right now. */
        fun canOffer(capabilityId: String): Boolean =
            termuxReady() && capabilityId in availableCapabilities
    }

    /**
     * The live gate source, set once by the app at startup. Null until
     * set — and deliberately never set in unit tests — which means
     * "Termux is not available", never "assume it is".
     */
    @Volatile
    var gateProvider: (() -> TermuxPlanGate?)? = null

    /** The gate right now, or null when the app has not wired one in. */
    fun currentGate(): TermuxPlanGate? = try {
        gateProvider?.invoke()
    } catch (_: Exception) {
        null
    }

    /** True when this Termux capability may be offered right now. */
    fun canOffer(capabilityId: String): Boolean =
        currentGate()?.canOffer(capabilityId) ?: false

    /** True when Termux itself may be offered right now (no capability needed). */
    fun termuxReady(): Boolean = currentGate()?.termuxReady() ?: false

    /** True when this capability id belongs to a Termux operation. */
    fun isTermuxStep(capabilityId: String): Boolean =
        capabilityId == "screen.termux" || capabilityId.startsWith("termux.")

    // ----- The capability -> op map -----

    /**
     * One row of the map: a probed Termux capability, the operation
     * that runs it, and how the step is built.
     *
     * [commandTemplate] holds "{host}", "{ip}" or "{url}" where the
     * identifier goes, or is null when the job runs a script instead.
     * [scriptTitle] is the title the run-approved-script preparation
     * step matches on, or null when the job runs a command instead.
     * [needs] names, in plain words, what the target must supply for
     * the step to be concrete — a job whose input is not in the target
     * gets no step.
     */
    data class TermuxJob(
        val capabilityId: String,
        val opId: String,
        val commandTemplate: String? = null,
        val scriptTitle: String? = null,
        val needs: String
    )

    /**
     * The full map, one row per probed capability. Rows with a command
     * template run through termux.run-command; rows with a script title
     * run through termux.run-approved-script. Rows whose [needs] cannot
     * be read from a target (a file path, a repo, a log to search) have
     * no template yet — the map still names the op, so a future step
     * builder (or the remote reasoner, offering it as a manual step)
     * knows where the job lives.
     */
    val jobs: List<TermuxJob> = listOf(
        TermuxJob(
            "python", "termux.run-approved-script",
            scriptTitle = "Check what Python is there",
            needs = "the target mentions Python"
        ),
        TermuxJob(
            "network", "termux.run-command",
            commandTemplate = "ping -c 3 {host}",
            needs = "an IP or host name, and the built-in ping already failed on this target"
        ),
        TermuxJob(
            "dns", "termux.run-command",
            commandTemplate = "nslookup {host}",
            needs = "a host name"
        ),
        TermuxJob(
            "http", "termux.run-command",
            commandTemplate = "curl -sS -m 15 -o /dev/null -w 'code=%{http_code} size=%{size_download}' {url}",
            needs = "a web address, and the built-in fetch already failed on this target"
        ),
        TermuxJob(
            "discovery", "termux.run-command",
            commandTemplate = "nmap {ip}",
            needs = "an IP address, and the built-in port scan already failed on this target"
        ),
        TermuxJob(
            "wireless-audit", "termux.run-command",
            commandTemplate = """echo '=== Aircrack-ng version ==='; aircrack-ng --version 2>&1 | head -n 3; echo '=== Wireless interfaces (iw) ==='; if command -v iw >/dev/null 2>&1; then iw dev 2>&1; else echo 'iw is not installed'; fi; echo '=== Adapter and driver view (airmon-ng) ==='; airmon-ng 2>&1; echo '=== Network interfaces ==='; if command -v ip >/dev/null 2>&1; then ip -brief link 2>&1; else echo 'ip is not installed'; fi; echo '=== Radio block state ==='; if command -v rfkill >/dev/null 2>&1; then rfkill list 2>&1; else echo 'rfkill is not installed'; fi""",
            needs = "the operator explicitly requests Aircrack-ng availability or wireless adapter diagnostics; the diagnostic command inspects the installed suite, wireless interfaces, adapter and driver visibility, and radio block state; further audit actions depend on detected hardware support and authorized scope"
        ),
        TermuxJob(
            "files", "termux.run-command",
            needs = "a file path and words to look for — not in a target on its own"
        ),
        TermuxJob(
            "json", "termux.run-command",
            needs = "a data file to read — not in a target on its own"
        ),
        TermuxJob(
            "data", "termux.run-command",
            needs = "a data file or database to work on — not in a target on its own"
        ),
        TermuxJob(
            "dev", "termux.run-command",
            needs = "a code folder to work in — not in a target on its own"
        ),
        TermuxJob(
            "logs", "termux.run-command",
            needs = "a log file and words to look for — not in a target on its own"
        ),
        TermuxJob(
            "build", "termux.run-command",
            needs = "code to build and where it lives — not in a target on its own"
        ),
        TermuxJob(
            "bash", "termux.run-approved-script",
            scriptTitle = "Say hello",
            needs = "the target is about Termux itself — a hello run proves the link works"
        ),
        TermuxJob(
            "automation", "termux.run-command",
            needs = "a job to run on a schedule — the plan cannot schedule from a target on its own"
        ),
        TermuxJob(
            "termux-api", "termux.infrared.transmit-raw",
            needs = "an imported Flipper .ir raw capture and an explicit request to transmit it once"
        ),
        TermuxJob(
            "firmware-analysis", "termux.run-command",
            needs = "an exact firmware file path and an explicit request to inspect or extract it"
        ),
        TermuxJob(
            "embedded-debug", "termux.run-command",
            needs = "an identified board, compatible adapter, and an explicit flashing or debugging request"
        ),
        TermuxJob(
            "iot-protocols", "termux.run-command",
            needs = "an identified authorized endpoint and a protocol-specific discovery or diagnostic request"
        ),
        TermuxJob(
            "bluetooth-analysis", "termux.run-command",
            needs = "a compatible Bluetooth controller interface and an explicit local diagnostic request"
        ),
        TermuxJob(
            "matter-thread", "termux.run-command",
            needs = "an identified Matter or Thread fabric and an explicit diagnostic or commissioning request"
        ),
        TermuxJob(
            "zigbee-tools", "termux.run-command",
            needs = "a supported 802.15.4 radio and an authorized Zigbee discovery or diagnostic request"
        ),
        TermuxJob(
            "sdr-rf-tools", "termux.run-command",
            needs = "a supported SDR device, permitted frequency range, and an explicit RF inspection request"
        ),
        TermuxJob(
            "serial-usb-tools", "termux.run-command",
            needs = "an identified serial/USB adapter and an explicit console or interface diagnostic request"
        ),
        TermuxJob(
            "canbus-tools", "termux.run-command",
            needs = "an authorized CAN bench or vehicle interface and an explicit diagnostic request"
        ),
        TermuxJob(
            "jtag-swd-tools", "termux.run-command",
            needs = "an identified debug probe and target board with explicit approval for any target access"
        )
    )

    /** The map row for one capability, or null when it has no row. */
    fun jobFor(capabilityId: String): TermuxJob? =
        jobs.firstOrNull { it.capabilityId == capabilityId }

    // ----- Matching: target -> plan steps -----

    private val ipv4Regex = Regex("\\b(?:\\d{1,3}\\.){3}\\d{1,3}\\b")
    private val urlRegex = Regex("(?i)\\bhttps?://[^\\s]+")
    /** Parse URLs as data and quote them before composing a shell command. */
    private fun safeHttpUrl(raw: String): String? {
        val candidate = raw.trim().trimEnd('.', ',', ';', ')', ']', '}')
        if (candidate.length > 500) return null
        return try {
            val uri = URI(candidate)
            val scheme = uri.scheme?.lowercase()
            val host = uri.host
            if (scheme !in setOf("http", "https") || host.isNullOrBlank() ||
                uri.rawUserInfo != null || (uri.port != -1 && uri.port !in 1..65535) ||
                !isSafeHost(host)
            ) null else candidate
        } catch (_: Exception) {
            null
        }
    }

    /** POSIX single-quote escaping; the URL remains one literal shell argument. */
    private fun shellQuote(value: String): String = "'" + value.replace("'", "'\\''") + "'"
    private val hostRegex = Regex("(?i)\\b([a-z0-9-]+\\.)+(com|net|org|io|local|lan)\\b")
    private val pythonWords = Regex("(?i)\\bpython\\b")
    private val termuxWords = Regex("(?i)\\b(termux|linux terminal|shell script)\\b")

    /**
     * The host pattern the Termux screen's host box already enforces
     * (see TermuxRegistry.hostArg): letters, digits, dots, dashes,
     * colons, underscores, 1–200 chars. A host that does not match is
     * never put in a command.
     */
    private val hostPattern = Regex("^[A-Za-z0-9._:-]{1,200}$")

    /** True when this host name is safe to put in a composed command. */
    fun isSafeHost(host: String): Boolean = hostPattern.matches(host)

    /** True when this is a real IPv4 address (shape AND octet range). */
    fun isValidIpv4(ip: String): Boolean {
        val parts = ip.split(".")
        if (parts.size != 4) return false
        return parts.all { p ->
            p.isNotEmpty() && p.all { it.isDigit() } &&
                (p.toIntOrNull() ?: 256) in 0..255
        }
    }

    /**
     * Builds the concrete plan steps Termux can add for this target.
     * Called by [Planner.planFor]; the planner's own add() still
     * dedupes, takes risk from the registry, and demotes steps whose
     * id already failed on this investigation.
     *
     * What is offered, in order — each line only when its gate holds:
     * - the built-in ping failed and the probe says network checks are
     *   there: the same ping from Termux (retry with another tool);
     * - the built-in web fetch failed and the probe says web fetching
     *   is there: the same fetch from Termux;
     * - the built-in port scan failed and the probe says discovery is
     *   there: a Termux scan of that one host;
     * - a host name is on the target and the probe says address
     *   lookups are there: look it up (no built-in tool does this);
     * - a network-kind target with an IP and the probe says discovery
     *   is there: look for everything else answering on that network;
     * - the target mentions Python and the probe says Python is there:
     *   ask Termux what Python it has;
     * - the target is about Termux itself and Termux is ready: list
     *   what Termux can do on this phone.
     *
     * A step is never offered for a capability the gate refuses, and
     * a step is never built when its identifier is missing or unsafe.
     */
    fun stepsFor(target: IntelTarget, failedIds: Set<String> = emptySet()): List<PlanStep> {
        val out = mutableListOf<PlanStep>()
        val text = (target.text + " " + target.markings.joinToString(" ") +
            " " + target.barcodes.joinToString(" "))
        val ip = ipv4Regex.find(text)?.value?.takeIf { isValidIpv4(it) }
        val requestsWirelessAudit = Regex("(?i)\\b(aircrack|wireless|wi-?fi|802\\.11)\\b").containsMatchIn(text)
        val requestsMdnsDiscovery = Regex("(?i)\\b(mdns|bonjour|avahi|discover services|service discovery)\\b").containsMatchIn(text)
        val requestsInfraredTransmit =
            Regex("(?i)\\b(transmit|send|emit)\\b").containsMatchIn(text) &&
                Regex("(?i)\\b(infrared|infra-red|ir)\\b").containsMatchIn(text)

        // An imported Flipper .ir RAW capture can be sent only when the
        // operator explicitly asks to transmit/send/emit it. Parsed protocol
        // records remain decode-only until a separately verified encoder exists.
        if (requestsInfraredTransmit && canOffer("termux-api")) {
            val imported = FlipperInfraredFileParser.parse(text)
            if (imported is FlipperInfraredImportResult.Imported) {
                val capture = imported.summary.rawCapture
                val frequency = capture?.carrierFrequencyHz
                if (capture != null && capture.signalKind == RawSignalCapture.SignalKind.INFRARED && frequency != null) {
                    val raw = capture.durationsMicros().joinToString(",")
                    val validation = TermuxInfraredTransport.validateRawPattern(frequency, raw)
                    if (validation is InfraredPatternValidation.Valid) {
                        out.add(
                            PlanStep(
                                "termux.infrared.transmit-raw",
                                mapOf(
                                    "frequency_hz" to validation.pattern.frequencyHz.toString(),
                                    "raw_timings" to validation.pattern.normalizedCsv
                                ),
                                why = "Transmit this one imported raw infrared capture through the phone's Consumer IR emitter. The target response will not be assumed.",
                                auto = false
                            )
                        )
                    }
                }
            }
        }

        if (requestsMdnsDiscovery && canOffer("iot-protocols")) {
            val command = "if command -v avahi-browse >/dev/null 2>&1; then avahi-browse -art; else echo 'avahi-browse is not installed in Termux'; exit 127; fi"
            out.add(
                PlanStep(
                    "termux.run-command",
                    mapOf(ARG_COMMAND to command),
                    why = "Run a read-only mDNS browse for services visible on the authorized local network.",
                    auto = false
                )
            )
        }
        if (requestsWirelessAudit && canOffer("wireless-audit")) {
            val command = jobFor("wireless-audit")?.commandTemplate
            if (command != null) {
                out.add(
                    PlanStep(
                        "termux.run-command",
                        mapOf(ARG_COMMAND to command),
                        why = "Inspect Aircrack-ng and the phone's actual wireless adapter, driver, interface, and radio state.",
                        auto = true
                    )
                )
            }
        }
        val url = urlRegex.find(text)?.value?.let { safeHttpUrl(it) }
        val host = hostRegex.find(text)?.value
            ?: ip
        val safeHost = host?.takeIf { isSafeHost(it) }

        // WRITE steps below are manual (auto = false): Justin taps to
        // run them. Standing rule — autonomous investigation, not
        // autonomous control — and it matches the remote reasoner path,
        // which forces WRITE steps manual. Only the READ step (7) runs
        // on its own.
        // 1. Built-in ping failed -> the same check from Termux.
        // The command comes from the map row, not a second copy here.
        if ("net.ping" in failedIds && safeHost != null && canOffer("network")) {
            val command = jobFor("network")?.commandTemplate?.replace("{host}", safeHost)
            if (command != null) {
                out.add(
                    PlanStep(
                        "termux.run-command",
                        mapOf(ARG_COMMAND to command),
                        why = "The built-in ping didn't get an answer from $safeHost — " +
                            "try the same check from Termux instead.",
                        auto = false
                    )
                )
            }
        }

        // 2. Built-in web fetch failed -> the same fetch from Termux.
        if ("net.http_fetch" in failedIds && url != null && canOffer("http")) {
            val command = jobFor("http")?.commandTemplate?.replace("{url}", shellQuote(url))
            if (command != null) {
                out.add(
                    PlanStep(
                        "termux.run-command",
                        mapOf(ARG_COMMAND to command),
                        why = "The built-in fetch didn't load $url — " +
                            "try fetching it from Termux instead.",
                        auto = false
                    )
                )
            }
        }

        // 3. Built-in port scan failed -> a Termux scan of that one host.
        if ("net.port_scan" in failedIds && ip != null && canOffer("discovery")) {
            val command = jobFor("discovery")?.commandTemplate?.replace("{ip}", ip)
            if (command != null) {
                out.add(
                    PlanStep(
                        "termux.run-command",
                        mapOf(ARG_COMMAND to command),
                        why = "The built-in port scan didn't work on $ip — " +
                            "try Termux's network scanner on that host instead.",
                        auto = false
                    )
                )
            }
        }

        // 4. A host name is on the target -> look it up (no built-in tool does this).
        if (safeHost != null && canOffer("dns")) {
            val command = jobFor("dns")?.commandTemplate?.replace("{host}", safeHost)
            if (command != null) {
                out.add(
                    PlanStep(
                        "termux.run-command",
                        mapOf(ARG_COMMAND to command),
                        why = "Found a host name ($safeHost) — look up its address in Termux.",
                        auto = false
                    )
                )
            }
        }

        // 5. A network-kind target with an IP -> what else is answering on that network.
        if (target.kind == "NETWORK" && ip != null && canOffer("discovery")) {
            val network = ip.substringBeforeLast(".") + ".0/24"
            out.add(
                PlanStep(
                    "termux.run-command",
                    mapOf(ARG_COMMAND to "nmap -sn $network"),
                    why = "This is a network to look at — ask Termux's scanner " +
                        "what else is answering on $network.",
                    auto = false
                )
            )
        }

        // 6. The target mentions Python -> ask Termux what Python it has.
        if (pythonWords.containsMatchIn(text) && canOffer("python")) {
            val scriptTitle = jobFor("python")?.scriptTitle
            if (scriptTitle != null) {
                out.add(
                    PlanStep(
                        "termux.run-approved-script",
                        mapOf(ARG_SCRIPT_TITLE to scriptTitle),
                        why = "This mentions Python — ask Termux what Python it has.",
                        auto = false
                    )
                )
            }
        }

        // 7. The target is about Termux itself -> list what Termux can do.
        if (termuxWords.containsMatchIn(text) && termuxReady()) {
            out.add(
                PlanStep(
                    "termux.list-capabilities",
                    why = "This is about Termux itself — list what Termux can do on this phone first.",
                    auto = true
                )
            )
        }

        return out
    }

    // ----- Guard: keep ungated Termux steps out of a refined plan -----

    /**
     * Which probed capability a composed command needs, from the tool
     * it starts with. Null when the command names no tool this map
     * knows — then only the Termux-ready check applies.
     */
    private val commandCapabilityTokens: Map<String, String> = buildMap {
        listOf("ping").forEach { put(it, "network") }
        listOf("curl", "wget").forEach { put(it, "http") }
        listOf("nslookup", "dig").forEach { put(it, "dns") }
        listOf("nmap", "arp-scan").forEach { put(it, "discovery") }
        listOf("aircrack-ng", "airmon-ng", "airodump-ng", "aireplay-ng", "iw", "rfkill").forEach { put(it, "wireless-audit") }
        listOf("termux-infrared-frequencies", "termux-infrared-transmit").forEach { put(it, "termux-api") }
        listOf("python3", "python", "pip").forEach { put(it, "python") }
        listOf("jq").forEach { put(it, "json") }
        listOf("git", "ssh", "scp").forEach { put(it, "dev") }
        listOf("grep", "sed", "awk", "tail", "sort", "less").forEach { put(it, "files") }
        listOf("sqlite3").forEach { put(it, "data") }
        listOf("gcc", "clang", "make", "cargo", "go").forEach { put(it, "build") }
        listOf("binwalk", "unblob", "file", "strings", "xxd", "hexdump").forEach { put(it, "firmware-analysis") }
        listOf("esptool.py", "esptool", "idf.py", "platformio", "openocd", "gdb").forEach { put(it, "embedded-debug") }
        listOf("mosquitto_sub", "mosquitto_pub", "coap-client", "avahi-browse", "tshark", "tcpdump", "socat", "nc").forEach { put(it, "iot-protocols") }
        listOf("btmon", "bluetoothctl", "btmgmt", "gatttool", "hcitool").forEach { put(it, "bluetooth-analysis") }
        listOf("chip-tool", "ot-ctl", "otbr-agent").forEach { put(it, "matter-thread") }
        listOf("zigpy", "bellows", "zigator", "killerbee", "zbstumbler").forEach { put(it, "zigbee-tools") }
        listOf("rtl_test", "rtl_sdr", "hackrf_info", "hackrf_transfer", "ubertooth-util", "ubertooth-rx", "inspectrum").forEach { put(it, "sdr-rf-tools") }
        listOf("picocom", "minicom", "tio", "usb-devices", "stty", "screen").forEach { put(it, "serial-usb-tools") }
        listOf("candump", "cansend", "cangen", "isotpsend", "isotprecv").forEach { put(it, "canbus-tools") }
        listOf("pyocd", "JLinkExe", "st-flash", "st-info", "avrdude", "dfu-util", "flashrom").forEach { put(it, "jtag-swd-tools") }
    }

    /** All probed tool families referenced anywhere in a composed shell command. */
    fun capabilitiesForCommand(command: String): Set<String> {
        val found = commandCapabilityTokens.entries.filter { (tool, _) ->
            Regex("(?<![A-Za-z0-9_.-])" + Regex.escape(tool) + "(?![A-Za-z0-9_.-])")
                .containsMatchIn(command)
        }.map { it.value }.toMutableSet()
        // "host" is also a common MQTT/CoAP argument, so only treat it as
        // the DNS utility when it begins a shell command segment.
        if (Regex("(?m)(?:^|[;|&]\\s*)host(?:\\s|$)").containsMatchIn(command)) {
            found += "dns"
        }
        return found
    }

    /** First matched family, retained for callers that need a single category. */
    fun capabilityForCommand(command: String): String? =
        capabilitiesForCommand(command).firstOrNull()

    /** Which probed capability a built-in script needs. Null when none. */
    fun capabilityForScriptTitle(scriptTitle: String): String? = when (scriptTitle) {
        "Check what Python is there" -> "python"
        "Check the network" -> "network"
        else -> null
    }

    /**
     * Drops Termux steps the gate forbids — the enforcement point for
     * every path that can put a Termux step in a plan (the rule-based
     * planner AND the remote reasoner, which picks from the same
     * registry JSON). Non-Termux steps pass through untouched.
     *
     * - "Check Termux is there" and "Use Termux tools" need only the
     *   setting on: they are how the user finds out Termux is missing.
     * - Every other Termux step needs Termux ready (setting on,
     *   installed, permission on).
     * - A run-command step needs the capability its command's tool
     *   belongs to, when the tool is one this map knows.
     * - A run-approved-script step needs the capability its script
     *   belongs to, when the script is one this map knows.
     * - A run-command step with no command, and a run-approved-script
     *   step with no script title, are dropped — there is nothing to run.
     */
    fun filterSteps(steps: List<PlanStep>): List<PlanStep> {
        return steps.filter { step ->
            if (!isTermuxStep(step.capabilityId)) return@filter true
            val gate = currentGate() ?: return@filter false
            when (step.capabilityId) {
                "termux.check-installed", "screen.termux" ->
                    gate.useTermuxInPlans
                else -> {
                    if (!gate.termuxReady()) return@filter false
                    when (step.capabilityId) {
                        "termux.infrared.transmit-raw" -> gate.canOffer("termux-api")
                        "termux.firmware.inspect" -> gate.canOffer("firmware-analysis")
                        "termux.iot.discover-services" -> gate.canOffer("iot-protocols")
                        "termux.run-command" -> {
                            val command = step.args[ARG_COMMAND].orEmpty()
                            if (command.isBlank()) return@filter false
                            val needed = capabilitiesForCommand(command)
                            needed.isEmpty() || needed.all { gate.canOffer(it) }
                        }
                        "termux.run-approved-script" -> {
                            val title = step.args[ARG_SCRIPT_TITLE].orEmpty()
                            if (title.isBlank()) return@filter false
                            val needed = capabilityForScriptTitle(title)
                            needed == null || gate.canOffer(needed)
                        }
                        else -> true
                    }
                }
            }
        }
    }
}
