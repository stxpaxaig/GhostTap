package com.ghosttap.core.ops

import com.ghosttap.core.OpResult
import com.ghosttap.core.InfraredPatternValidation
import com.ghosttap.core.TermuxInfraredTransport
import com.ghosttap.core.engines.FlipperEmuEngine
import com.ghosttap.termux.TermuxCapabilityState

/**
 * Termux as one more tool (additive).
 *
 * Mirrors OperationAreaVnic.kt: every operation wraps a function that
 * already exists on [com.ghosttap.TermuxViewModel] — nothing is
 * re-implemented here. Registering these operations also publishes
 * them into the CapabilityRegistry (via
 * OperationRegistry.publishToCapabilityRegistry), so the planner, the
 * loop and VNIC see Termux as one more tool option with Ghost Tap as
 * orchestrator. Termux never controls Ghost Tap.
 *
 * Plain-words rule: every title, description, prompt and outcome here
 * is in plain words. Operation ids are machine names, never shown.
 * verified = false everywhere until a real run on a real phone proves it.
 */
fun registerAreaTermuxOperations() {

    // ----- Open the Termux screen -----
    // UNIFIED BUILD (2026-11-18) — there is no Termux screen any
    // more: Termux is core plumbing, not a page. This operation stays
    // in the registry so plans can still use Termux tools, but it no
    // longer opens anything — it checks Termux is there and says so
    // in plain words. The one-paste setup is reachable from the
    // command box's status line when Termux isn't ready.
    OperationRegistry.register(
        Operation(
            id = "screen.termux",
            title = "Use Termux tools",
            description = "Uses Termux's native RUN_COMMAND service as Ghost Tap's command-execution backend. Commands and results flow directly between the apps; the optional localhost bridge is not required for ordinary execution.",
            area = OperationArea.TERMUX,
            sourceMethods = listOf("TermuxViewModel.executionHealthCheck", "TermuxViewModel.discoverTermux"),
            execute = { context ->
                val termux = context.termux
                if (termux != null) {
                    val check = termux.executionHealthCheck()
                    if (!check.ok) {
                        check
                    } else {
                        termux.discoverTermux()
                        OpResult(
                            true,
                            "Termux is installed and its native command permission is available. Direct capability discovery has started; only tools confirmed by Termux will be offered.",
                            "termux"
                        )
                    }
                } else {
                    OpResult(false, "Termux tools aren't available right now.")
                }
            },
            riskLevel = "READ",
            verified = false
        )
    )

    // ----- Check Termux is there -----
    OperationRegistry.register(
        Operation(
            id = "termux.check-installed",
            title = "Check Termux is on this phone",
            description = "Checks whether Termux is installed and Android has granted Ghost Tap permission to execute commands directly in its environment.",
            area = OperationArea.TERMUX,
            sourceMethods = listOf("TermuxViewModel.checkInstalledNow"),
            composition = com.ghosttap.core.CapabilityCompositionContract(
                sourceId = "termux.app-and-permission-probe",
                providerId = "termux.shell",
                environment = "termux",
                outputTypes = mapOf("status" to "termux.runtime.status"),
                targetKinds = setOf("phone-local-runtime"),
                composable = true,
                evidenceGrade = "SOURCE_IMPLEMENTED"
            ),
            execute = { context ->
                val termux = context.termux
                    ?: return@Operation OpResult(false, "Termux tools aren't available right now.")
                termux.checkInstalledNow()
            },
            riskLevel = "READ",
            verified = false
        )
    )

    // ----- Check the link is up -----
    OperationRegistry.register(
        Operation(
            id = "termux.check-bridge-health",
            title = "Check the link to Termux",
            description = "Checks whether Ghost Tap's own link — the one Termux scripts send answers back on — is up and answering.",
            area = OperationArea.TERMUX,
            sourceMethods = listOf("TermuxViewModel.checkInstalledNow", "TermuxViewModel.bridgeHealthCheck"),
            preparation = listOf(
                PreparationStep("Checking Termux is there") { context ->
                    val termux = context.termux
                        ?: return@PreparationStep PreparationOutcome.Failed("Termux tools aren't available right now.")
                    val check = termux.checkInstalledNow()
                    if (check.ok) PreparationOutcome.Ready
                    else PreparationOutcome.Failed(check.summary)
                }
            ),
            execute = { context ->
                val termux = context.termux
                    ?: return@Operation OpResult(false, "Termux tools aren't available right now.")
                termux.bridgeHealthCheck()
            },
            riskLevel = "READ",
            verified = false
        )
    )

    // ----- Run a helper script (built-in or one of the user's own) -----
    OperationRegistry.register(
        Operation(
            id = "termux.run-approved-script",
            title = "Run a Termux script",
            description = "Runs a Termux script and returns its real output. User-added scripts run directly through RUN_COMMAND; legacy built-in helpers may use the optional response bridge.",
            area = OperationArea.TERMUX,
            sourceMethods = listOf("TermuxViewModel.userScripts", "TermuxViewModel.runScriptAndWait"),
            preparation = listOf(
                PreparationStep("Picking a script to run") { context ->
                    val termux = context.termux
                        ?: return@PreparationStep PreparationOutcome.Failed("Termux tools aren't available right now.")
                    val scripts = termux.userScripts()
                    if (scripts.isEmpty()) {
                        return@PreparationStep PreparationOutcome.Failed("No scripts are set up yet.")
                    }
                    val choice = context.pendingChoice
                    if (choice != null && scripts.any { it.title == choice }) {
                        return@PreparationStep PreparationOutcome.Ready
                    }
                    PreparationOutcome.NeedsUserChoice(
                        prompt = "Which script?",
                        choices = scripts.map { it.title }
                    )
                }
            ),
            execute = { context ->
                val termux = context.termux
                    ?: return@Operation OpResult(false, "Termux tools aren't available right now.")
                val title = context.pendingChoice
                context.pendingChoice = null
                // Named script arguments a plan step supplied (e.g. the
                // host for "Check the network") — carried on the context
                // by Operation.asCapability from the step's "arg.*" args.
                val scriptArgs = context.pendingArgs
                context.pendingArgs = emptyMap()
                val script = title?.let { t -> termux.userScripts().firstOrNull { it.title == t } }
                    ?: return@Operation OpResult(false, "Couldn't find that script any more.")
                termux.runScriptAndWait(script.id, scriptArgs)
            },
            riskLevel = "WRITE",
            verified = false
        )
    )

    // ----- Run a typed command -----
    OperationRegistry.register(
        Operation(
            id = "termux.run-command",
            title = "Run a command in Termux",
            description = "Runs a command you typed — or one the plan put together — in Termux, exactly as written, and brings the answer back. Pipes and redirects work.",
            area = OperationArea.TERMUX,
            sourceMethods = listOf("TermuxViewModel.recentFreeCommands", "TermuxViewModel.runFreeCommandAndWait"),
            inputs = listOf("command"),
            composition = com.ghosttap.core.CapabilityCompositionContract(
                sourceId = "termux.native-run-command",
                providerId = "termux.shell",
                environment = "termux",
                inputTypes = mapOf("command" to "shell.command"),
                outputTypes = mapOf("result" to "shell.result"),
                targetKinds = setOf("phone-local-runtime"),
                composable = true,
                evidenceGrade = "SOURCE_IMPLEMENTED"
            ),
            preparation = listOf(
                PreparationStep("Getting the command") { context ->
                    val termux = context.termux
                        ?: return@PreparationStep PreparationOutcome.Failed("Termux tools aren't available right now.")
                    val typed = context.pendingChoice
                    if (!typed.isNullOrBlank()) {
                        return@PreparationStep PreparationOutcome.Ready
                    }
                    val recent = termux.recentFreeCommands()
                    if (recent.isNotEmpty()) {
                        PreparationOutcome.NeedsUserChoice(
                            prompt = "What should Termux run? Pick one you ran before — or type a new one in the box at the top.",
                            choices = recent
                        )
                    } else {
                        // UNIFIED BUILD (2026-11-18) — there is no
                        // Termux screen to open any more: the command
                        // is typed in the box at the top of the screen.
                        PreparationOutcome.Failed(
                            "No command yet — type it in the box at the top of the screen, and Ghost Tap runs it from there."
                        )
                    }
                }
            ),
            execute = { context ->
                val termux = context.termux
                    ?: return@Operation OpResult(false, "Termux tools aren't available right now.")
                val command = context.pendingChoice
                context.pendingChoice = null
                if (command.isNullOrBlank()) {
                    return@Operation OpResult(false, "No command was given — type one in the box at the top of the screen.")
                }
                termux.runFreeCommandAndWait(command)
            },
            riskLevel = "WRITE",
            verified = false
        )
    )

    // ----- Check what scripts the user added -----
    OperationRegistry.register(
        Operation(
            id = "termux.refresh-library",
            title = "Check what scripts are in Termux",
            description = "Lists the scripts in Termux's tasker folder directly through RUN_COMMAND and shows user-added scripts under Your scripts. No helper script or bridge is required.",
            area = OperationArea.TERMUX,
            sourceMethods = listOf("TermuxViewModel.checkInstalledNow", "TermuxViewModel.refreshLibrary"),
            preparation = listOf(
                PreparationStep("Checking Termux is there") { context ->
                    val termux = context.termux
                        ?: return@PreparationStep PreparationOutcome.Failed("Termux tools aren't available right now.")
                    val check = termux.checkInstalledNow()
                    if (check.ok) PreparationOutcome.Ready
                    else PreparationOutcome.Failed(check.summary)
                }
            ),
            execute = { context ->
                val termux = context.termux
                    ?: return@Operation OpResult(false, "Termux tools aren't available right now.")
                val check = termux.refreshLibraryAndWait()
                if (!check.ok) {
                    check
                } else {
                    OpResult(
                        true,
                        "Termux completed the direct script-library check. The discovered list is now updated.",
                        check.data.ifBlank { check.summary }
                    )
                }
            },
            riskLevel = "READ",
            verified = false
        )
    )

    // ----- List the user's own scripts -----
    OperationRegistry.register(
        Operation(
            id = "termux.list-library",
            title = "List your Termux scripts",
            description = "Says which scripts you added in Termux yourself, from the last check.",
            area = OperationArea.TERMUX,
            sourceMethods = listOf("TermuxViewModel.libraryScripts"),
            execute = { context ->
                val termux = context.termux
                    ?: return@Operation OpResult(false, "Termux tools aren't available right now.")
                val found = termux.libraryScripts
                if (found.isEmpty()) {
                    OpResult(true, "No scripts of your own in Termux yet — add one in Termux and run this check again.")
                } else {
                    OpResult(true, "Your scripts in Termux: ${found.joinToString(", ") { it.title }}.")
                }
            },
            riskLevel = "READ",
            verified = false
        )
    )

    // ----- List what Termux can do -----
    OperationRegistry.register(
        Operation(
            id = "termux.list-capabilities",
            title = "List what Termux can do",
            description = "Says what Termux can do on this phone, from the last real check — Python, network checks, file tools, and the rest.",
            area = OperationArea.TERMUX,
            sourceMethods = listOf("TermuxViewModel.capabilitySummary"),
            execute = { context ->
                val termux = context.termux
                    ?: return@Operation OpResult(false, "Termux tools aren't available right now.")
                OpResult(true, termux.capabilitySummary(), "capabilities=${termux.capabilities.size}")
            },
            riskLevel = "READ",
            verified = false
        )
    )
    
    // ----- Aircrack-ng local readiness (read-only preflight) -----
    // This does not install tools, enable monitor mode, capture traffic,
    // inject frames, or attempt access to any network. It reports only
    // what is already present in the user's Termux environment and what
    // the current Wi-Fi driver advertises.
    OperationRegistry.register(
        Operation(
            id = "aircrack.preflight",
            title = "Check Aircrack-ng readiness",
            description = "Checks whether Aircrack-ng tools are already installed in Termux and whether the Wi-Fi driver reports monitor-mode support. This is a read-only local check; it does not capture traffic or change network settings.",
            area = OperationArea.TERMUX,
            sourceMethods = listOf("TermuxViewModel.checkInstalledNow", "TermuxViewModel.runFreeCommandAndWait"),
            prerequisites = listOf(
                "Termux is installed and Ghost Tap is allowed to run commands in it"
            ),
            preparation = listOf(
                PreparationStep("Checking the Termux connection") { context ->
                    val termux = context.termux
                        ?: return@PreparationStep PreparationOutcome.Failed(
                            "Termux tools aren't available right now."
                        )
                    val check = termux.checkInstalledNow()
                    if (check.ok) PreparationOutcome.Ready
                    else PreparationOutcome.Failed(check.summary)
                }
            ),
            execute = { context ->
                val termux = context.termux
                    ?: return@Operation OpResult(false, "Termux tools aren't available right now.")
                val command = """
                    for tool in aircrack-ng airodump-ng aireplay-ng airmon-ng iw lsusb ip rfkill; do
                      printf '%s=' "${'$'}tool"
                      command -v "${'$'}tool" 2>/dev/null || printf 'MISSING'
                      printf '\n'
                    done
                    printf 'uid='
                    id -u 2>/dev/null || printf 'UNKNOWN'
                    printf '\n'
                    if command -v iw >/dev/null 2>&1; then
                      echo '=== Visible wireless interfaces ==='
                      iw dev 2>&1
                      echo '=== Driver monitor-mode support ==='
                      iw list 2>/dev/null | awk '
                        /Supported interface modes:/ { in_modes=1; next }
                        in_modes && /^[[:space:]]*\*/ {
                          if ($0 ~ /monitor/) found=1
                        }
                        in_modes && /Band [0-9]+:/ { in_modes=0 }
                        END { print "monitor_mode=" (found ? "YES" : "NO") }
                      '
                    else
                      printf 'monitor_mode=UNKNOWN (iw missing)\n'
                    fi
                    echo '=== USB adapter visibility ==='
                    if command -v lsusb >/dev/null 2>&1; then lsusb -t 2>&1; else echo 'lsusb is not installed'; fi
                    echo '=== Kernel and Android identity ==='
                    uname -r 2>&1
                    getprop ro.build.version.release 2>/dev/null | sed 's/^/Android /'
                """.trimIndent()
                val probe = termux.runFreeCommandAndWait(command, timeoutMs = 20000)
                if (!probe.ok) {
                    OpResult(false, "The local readiness check did not complete: ${probe.summary}", probe.data)
                } else {
                    OpResult(
                        true,
                        "Local Aircrack-ng readiness check completed. No packets were captured or transmitted, and no settings were changed.",
                        probe.data.ifBlank { probe.summary }
                    )
                }
            },
            riskLevel = "READ",
            verified = false
        )
    )

    // ----- Read-only firmware triage through the separate Termux backend -----
    OperationRegistry.register(
        Operation(
            id = "termux.firmware.inspect",
            title = "Inspect a firmware file",
            description = "Identifies a user-supplied firmware file and scans its structure with available local tools. It does not extract, modify, flash, or execute the file.",
            area = OperationArea.TERMUX,
            sourceMethods = listOf("TermuxViewModel.runFreeCommandAndWait"),
            inputs = listOf("path"),
            prerequisites = listOf("Termux is connected", "The firmware file is readable from Termux"),
            preparation = listOf(
                PreparationStep("Checking the firmware file path") { context ->
                    val path = context.pendingArgs["path"].orEmpty().trim()
                    if (path.isBlank()) {
                        PreparationOutcome.Failed("Enter the exact firmware file path in the field above. Use a path without spaces. Nothing was run.")
                    } else if (!Regex("^[A-Za-z0-9_./-]{1,240}$").matches(path) ||
                        path.split('/').any { it == ".." }
                    ) {
                        PreparationOutcome.Failed("That path contains unsupported characters or a parent-directory segment. Nothing was run.")
                    } else {
                        PreparationOutcome.Ready
                    }
                }
            ),
            execute = { context ->
                val termux = context.termux
                    ?: return@Operation OpResult(false, "Termux tools aren't available right now.")
                val path = context.pendingArgs["path"].orEmpty().trim()
                context.pendingArgs = emptyMap()
                if (path.isBlank() || !Regex("^[A-Za-z0-9_./-]{1,240}$").matches(path) ||
                    path.split('/').any { it == ".." }
                ) {
                    return@Operation OpResult(false, "A valid exact firmware path is required. Nothing was run.")
                }
                val quoted = "'" + path.replace("'", "'\\''") + "'"
                val command = """
                    set -u
                    if [ ! -f $quoted ] || [ ! -r $quoted ]; then
                      echo "File is missing or unreadable: $path"
                      exit 2
                    fi
                    analyzers=0
                    echo "=== File identification ==="
                    if command -v file >/dev/null 2>&1; then file $quoted; analyzers=1; else echo "file utility not installed"; fi
                    echo "=== Firmware signatures (read-only; no extraction) ==="
                    if command -v binwalk >/dev/null 2>&1; then binwalk $quoted; analyzers=1; else echo "binwalk not installed"; fi
                    if ! command -v file >/dev/null 2>&1 && ! command -v binwalk >/dev/null 2>&1; then
                      echo "No supported firmware analyzer is installed. Install file or binwalk, then run this again."
                      exit 127
                    fi
                    echo "=== Size and checksum ==="
                    wc -c $quoted
                    if command -v sha256sum >/dev/null 2>&1; then sha256sum $quoted; fi
                """.trimIndent()
                val result = termux.runFreeCommandAndWait(command, timeoutMs = 60000)
                if (!result.ok) {
                    OpResult(false, "Firmware triage did not complete: ${result.summary}", result.data)
                } else {
                    OpResult(
                        true,
                        "Read-only firmware triage completed. No extraction, modification, or flashing was performed.",
                        result.data.ifBlank { result.summary }
                    )
                }
            },
            riskLevel = "READ",
            verified = false
        )
    )

    // ----- Local mDNS service discovery through Termux -----
    OperationRegistry.register(
        Operation(
            id = "termux.iot.discover-services",
            title = "Discover local IoT services",
            description = "Uses Avahi's read-only mDNS browse to list services visible on the connected local network. It does not join, pair, authenticate, or change devices.",
            area = OperationArea.TERMUX,
            sourceMethods = listOf("TermuxViewModel.runFreeCommandAndWait"),
            prerequisites = listOf("Termux is connected", "The local network is one you own or are authorized to inspect"),
            execute = { context ->
                // Prefer Ghost's native Android NSD; Termux/Avahi is compatibility fallback only.
                val nativeNetwork = context.net
                if (nativeNetwork != null) {
                    nativeNetwork.discoverServices()
                    val deadline = System.currentTimeMillis() + 15_000L
                    while (nativeNetwork.isDiscoveringNsd && System.currentTimeMillis() < deadline) {
                        kotlinx.coroutines.delay(250)
                    }
                    val observed = nativeNetwork.nsdServices
                    if (observed.isNotEmpty()) {
                        val evidence = observed.joinToString("\n") { "${it.name} | ${it.host}:${it.port} | ${it.type}" }
                        return@Operation OpResult(true, "Ghost Tap's built-in Android discovery found ${observed.size} advertised service(s). No Termux command was needed.", evidence)
                    }
                }
                val termux = context.termux
                    ?: return@Operation OpResult(false, "Ghost Tap's native discovery returned no services; the Termux/Avahi fallback is unavailable.")
                val command = "if ! command -v avahi-browse >/dev/null 2>&1; then echo 'avahi-browse is not installed'; exit 127; fi; avahi-browse -art"
                val result = termux.runFreeCommandAndWait(command, timeoutMs = 30000)
                if (!result.ok) OpResult(false, "Native discovery returned no services and the Avahi fallback failed: ${result.summary}", result.data)
                else OpResult(true, "Native discovery returned no services; the Termux/Avahi compatibility fallback completed.", result.data.ifBlank { result.summary })
            },
            riskLevel = "READ",
            verified = false
        )
    )


    // ----- One-shot raw infrared transmission through Termux:API -----
    OperationRegistry.register(
        Operation(
            id = "termux.infrared.transmit-raw",
            title = "Transmit one raw infrared signal",
            description = "Sends one validated raw Flipper .ir timing capture through the phone's Consumer IR emitter using Termux:API. It does not repeat or mass-broadcast the signal, and it does not claim the target device responded.",
            area = OperationArea.TERMUX,
            sourceMethods = listOf(
                "FlipperInfraredFileParser.parse",
                "TermuxInfraredTransport.validateRawPattern",
                "TermuxViewModel.runFreeCommandAndWait",
                "Termux:API InfraredTransmit"
            ),
            inputs = listOf("frequency_hz", "raw_timings"),
            prerequisites = listOf(
                "Termux and Termux:API are connected",
                "Android exposes a physical Consumer IR emitter",
                "The imported raw timing capture is valid and shorter than two seconds"
            ),
            preparation = listOf(
                PreparationStep("Checking the raw signal and infrared emitter") { context ->
                    val termux = context.termux
                        ?: return@PreparationStep PreparationOutcome.Failed("Termux is not connected. No infrared signal was sent.")
                    val install = termux.checkInstalledNow()
                    if (!install.ok) {
                        return@PreparationStep PreparationOutcome.Failed("Termux is not ready: " + install.summary)
                    }
                    val capability = termux.capabilities.firstOrNull { it.id == "termux-api" }
                    if (capability?.state != TermuxCapabilityState.YES || !capability.enabled) {
                        return@PreparationStep PreparationOutcome.Failed("Termux:API was not confirmed by the live probe. No infrared signal was sent.")
                    }
                    val frequency = context.pendingArgs["frequency_hz"]?.toLongOrNull()
                        ?: return@PreparationStep PreparationOutcome.Failed("The imported raw capture has no valid carrier frequency.")
                    val raw = context.pendingArgs["raw_timings"].orEmpty()
                    val validated = when (val result = TermuxInfraredTransport.validateRawPattern(frequency, raw)) {
                        is InfraredPatternValidation.Valid -> result.pattern
                        is InfraredPatternValidation.Invalid -> return@PreparationStep PreparationOutcome.Failed(result.reason)
                    }
                    // Direct RUN_COMMAND is sufficient; the optional localhost bridge is not required for IR API calls.
                    val probe = termux.runFreeCommandAndWait("termux-infrared-frequencies", timeoutMs = 15000)
                    if (!probe.ok) {
                        return@PreparationStep PreparationOutcome.Failed("The phone's infrared hardware check did not complete: " + probe.summary)
                    }
                    val ranges = TermuxInfraredTransport.parseFrequencyRanges(probe.data)
                    if (ranges.isEmpty()) {
                        val apiError = TermuxInfraredTransport.apiError(probe.data)
                        val detail = apiError ?: "Android did not report a Consumer IR emitter or supported frequency range."
                        return@PreparationStep PreparationOutcome.Failed(detail + " No infrared signal was sent.")
                    }
                    if (TermuxInfraredTransport.chooseSupportedFrequency(validated.frequencyHz, ranges) == null) {
                        val supported = ranges.joinToString(", ") { it.minHz.toString() + "-" + it.maxHz + " Hz" }
                        return@PreparationStep PreparationOutcome.Failed(
                            "The requested carrier frequency is not supported by this phone. Supported ranges: " + supported + ". No signal was sent."
                        )
                    }
                    context.pendingArgs = context.pendingArgs + mapOf(
                        "frequency_hz" to validated.frequencyHz.toString(),
                        "raw_timings" to validated.normalizedCsv
                    )
                    PreparationOutcome.Ready
                }
            ),
            execute = { context ->
                val termux = context.termux
                    ?: return@Operation OpResult(false, "Termux is not connected. No infrared signal was sent.")
                val frequency = context.pendingArgs["frequency_hz"]?.toLongOrNull()
                    ?: return@Operation OpResult(false, "A valid carrier frequency is required.")
                val raw = context.pendingArgs["raw_timings"].orEmpty()
                val pattern = when (val result = TermuxInfraredTransport.validateRawPattern(frequency, raw)) {
                    is InfraredPatternValidation.Valid -> result.pattern
                    is InfraredPatternValidation.Invalid -> return@Operation OpResult(false, result.reason)
                }
                val command = TermuxInfraredTransport.buildTransmitCommand(pattern)
                val sent = termux.runFreeCommandAndWait(command, timeoutMs = 15000)
                if (!sent.ok) {
                    OpResult(false, "Termux:API did not complete the infrared transmission: " + sent.summary, sent.data)
                } else {
                    val apiError = TermuxInfraredTransport.apiError(sent.data)
                    if (apiError != null) {
                        OpResult(false, "Termux:API rejected the infrared transmission: " + apiError, sent.data)
                    } else {
                        OpResult(
                            true,
                            "Termux:API accepted one raw infrared transmission at " + frequency + " Hz. The target device's response has not been verified.",
                            sent.data.ifBlank { sent.summary }
                        )
                    }
                }
            },
            verify = { _, result ->
                if (result.ok && TermuxInfraredTransport.apiError(result.data) == null) {
                    VerificationOutcome.Verified("Termux:API completed one Consumer IR transmit request. The target device's response remains unverified.")
                } else {
                    VerificationOutcome.NotVerified(result.summary.ifBlank { "The infrared transmission was not confirmed by Termux:API." })
                }
            },
            riskLevel = "CONTROL",
            verified = false
        )
    )


    registerFlipperEmuOperations()

}


/**
 * FlipperZeroEmu runs as a QEMU guest hosted by Termux/PRoot. These
 * operations exercise virtual firmware/peripherals only; their results
 * must never be merged into physical radio/device observations.
 */
private fun registerFlipperEmuOperations() {
    fun readinessStep() = PreparationStep("Checking the Flipper emulator runtime") { context ->
        val termux = context.termux
            ?: return@PreparationStep PreparationOutcome.Failed("Termux is not available to Ghost Tap.")
        val ready = termux.runFreeCommandAndWait(
            FlipperEmuEngine.readinessCommand(),
            timeoutMs = 30_000L
        )
        if (ready.ok) PreparationOutcome.Ready
        else PreparationOutcome.Failed(
            ready.summary.ifBlank { "FlipperZeroEmu is not installed. Run the install operation first." }
        )
    }

    OperationRegistry.register(
        Operation(
            id = "termux.flipperemu.install",
            title = "Install FlipperZeroEmu and headless QEMU",
            description = "Builds the pinned FlipperZeroEmu/QEMU runtime inside Debian PRoot managed by Termux. This is a large first-time install and may take a while.",
            area = OperationArea.TERMUX,
            prerequisites = listOf("Termux direct command execution is available.", "A stable internet connection and sufficient free storage."),
            preparation = listOf(
                PreparationStep("Checking direct Termux execution") { context ->
                    val termux = context.termux
                        ?: return@PreparationStep PreparationOutcome.Failed("Termux is not available to Ghost Tap.")
                    val check = termux.executionHealthCheck()
                    if (check.ok) PreparationOutcome.Ready
                    else PreparationOutcome.Failed(check.summary)
                }
            ),
            execute = { context ->
                val termux = context.termux
                    ?: return@Operation OpResult(false, "Termux is not available to Ghost Tap.")
                val result = termux.runFreeCommandAndWait(
                    FlipperEmuEngine.provisioningCommand(),
                    timeoutMs = FlipperEmuEngine.INSTALL_TIMEOUT_MS
                )
                OpResult(result.ok, if (result.ok) "FlipperZeroEmu and headless QEMU installation completed." else result.summary, result.data)
            },
            verify = { context, result ->
                if (!result.ok) VerificationOutcome.NotVerified(result.summary)
                else {
                    val termux = context.termux
                    if (termux == null) VerificationOutcome.NotVerified("Termux is no longer available.")
                    else {
                        val ready = termux.runFreeCommandAndWait(FlipperEmuEngine.readinessCommand(), timeoutMs = 30_000L)
                        if (ready.ok) VerificationOutcome.Verified(
                            "Pinned FlipperZeroEmu " + FlipperEmuEngine.UPSTREAM_COMMIT + " and headless QEMU answer from Termux."
                        ) else VerificationOutcome.NotVerified(ready.summary)
                    }
                }
            },
            riskLevel = "WRITE",
            verified = false,
            sourceMethods = listOf("FlipperEmuEngine.provisioningCommand", "TermuxViewModel.runFreeCommandAndWait")
        )
    )

    OperationRegistry.register(
        Operation(
            id = "termux.flipperemu.download-unleashed",
            title = "Download and verify Unleashed firmware",
            description = "Downloads the pinned Unleashed update package and checks its SHA-256 before making it available to the virtual Flipper.",
            area = OperationArea.TERMUX,
            preparation = listOf(readinessStep()),
            execute = { context ->
                val termux = context.termux
                    ?: return@Operation OpResult(false, "Termux is not available to Ghost Tap.")
                val result = termux.runFreeCommandAndWait(
                    FlipperEmuEngine.downloadUnleashedFirmwareCommand(),
                    timeoutMs = FlipperEmuEngine.FIRMWARE_TIMEOUT_MS
                )
                OpResult(result.ok, if (result.ok) "Unleashed " + FlipperEmuEngine.UNLEASHED_TAG + " firmware downloaded and SHA-256 verified." else result.summary, result.data)
            },
            verify = { _, result ->
                if (result.ok && result.data.contains("UNLEASHED_FIRMWARE_READY")) {
                    VerificationOutcome.Verified("Unleashed " + FlipperEmuEngine.UNLEASHED_TAG + " update package passed the pinned SHA-256 check.")
                } else VerificationOutcome.NotVerified(result.summary)
            },
            riskLevel = "WRITE",
            verified = false,
            sourceMethods = listOf("FlipperEmuEngine.downloadUnleashedFirmwareCommand")
        )
    )

    OperationRegistry.register(
        Operation(
            id = "termux.flipperemu.boot-unleashed",
            title = "Boot the Unleashed virtual Flipper",
            description = "Starts a headless FlipperZeroEmu guest using the verified Unleashed firmware package. GPIO, serial, IR, Sub-GHz, NFC, RFID and BLE behavior stays simulated inside QEMU.",
            area = OperationArea.TERMUX,
            preparation = listOf(
                readinessStep(),
                PreparationStep("Checking the verified Unleashed firmware file") { context ->
                    val termux = context.termux
                        ?: return@PreparationStep PreparationOutcome.Failed("Termux is not available to Ghost Tap.")
                    val checkCommand = "test -f \"\$HOME/FlipperFirmware/" +
                        FlipperEmuEngine.UNLEASHED_FIRMWARE_FILE + "\" && echo UNLEASHED_FILE_PRESENT"
                    val check = termux.runFreeCommandAndWait(checkCommand, timeoutMs = 20_000L)
                    if (check.ok) PreparationOutcome.Ready
                    else PreparationOutcome.Failed("Download and verify the Unleashed firmware package first.")
                }
            ),
            execute = { context ->
                val termux = context.termux
                    ?: return@Operation OpResult(false, "Termux is not available to Ghost Tap.")
                val result = termux.runFreeCommandAndWait(FlipperEmuEngine.bootUnleashedCommand(), timeoutMs = 180_000L)
                OpResult(result.ok, if (result.ok) "The virtual Flipper boot command returned from QEMU." else result.summary, result.data)
            },
            verify = { context, result ->
                if (!result.ok) VerificationOutcome.NotVerified(result.summary)
                else {
                    val termux = context.termux
                    if (termux == null) VerificationOutcome.NotVerified("Termux is no longer available.")
                    else {
                        val status = termux.runFreeCommandAndWait(FlipperEmuEngine.statusCommand(), timeoutMs = 30_000L)
                        val running = Regex("\"running\"\\s*:\\s*true").containsMatchIn(status.data)
                        if (status.ok && running) VerificationOutcome.Verified(
                            "FlipperZeroEmu reports the GHOSTTAP virtual device running Unleashed firmware."
                        ) else VerificationOutcome.NotVerified(
                            "The boot command returned, but QEMU did not verify a running virtual device. " + status.summary
                        )
                    }
                }
            },
            riskLevel = "CONTROL",
            verified = false,
            sourceMethods = listOf("FlipperEmuEngine.bootUnleashedCommand", "FlipperEmuEngine.statusCommand")
        )
    )

    OperationRegistry.register(
        Operation(
            id = "termux.flipperemu.status",
            title = "Inspect the virtual Flipper",
            description = "Reads the QEMU guest's simulated USB, battery, GPIO, UART, I2C, SPI, IR, Sub-GHz, NFC, RFID, BLE and firmware state.",
            area = OperationArea.TERMUX,
            preparation = listOf(readinessStep()),
            execute = { context ->
                val termux = context.termux
                    ?: return@Operation OpResult(false, "Termux is not available to Ghost Tap.")
                val result = termux.runFreeCommandAndWait(FlipperEmuEngine.statusCommand(), timeoutMs = FlipperEmuEngine.COMMAND_TIMEOUT_MS)
                OpResult(result.ok, if (result.ok) "SIMULATION ONLY — FlipperZeroEmu guest status." else result.summary, result.data)
            },
            riskLevel = "READ",
            verified = false,
            sourceMethods = listOf("FlipperEmuEngine.statusCommand")
        )
    )

    OperationRegistry.register(
        Operation(
            id = "termux.flipperemu.command",
            title = "Control the virtual Flipper",
            description = "Runs a FlipperZeroEmu CLI operation against the GHOSTTAP virtual device. Use GPIO, UART, I2C, SPI, BLE, IR, Sub-GHz, NFC, RFID, USB, firmware, SD-card, app, log and snapshot commands. This never transmits through physical radios.",
            area = OperationArea.TERMUX,
            prerequisites = listOf("FlipperZeroEmu is installed.", "The GHOSTTAP virtual device is booted for commands that require running firmware."),
            preparation = listOf(
                readinessStep(),
                PreparationStep("Validating the virtual-device command") { context ->
                    val raw = context.pendingArgs["args"].orEmpty()
                    runCatching { FlipperEmuEngine.buildUserCommand(raw) }
                        .fold(
                            onSuccess = { PreparationOutcome.Ready },
                            onFailure = { PreparationOutcome.Failed(it.message ?: "The FlipperEmu command is invalid.") }
                        )
                }
            ),
            execute = { context ->
                val termux = context.termux
                    ?: return@Operation OpResult(false, "Termux is not available to Ghost Tap.")
                val command = runCatching {
                    FlipperEmuEngine.buildUserCommand(context.pendingArgs["args"].orEmpty())
                }.getOrElse { return@Operation OpResult(false, it.message ?: "The FlipperEmu command is invalid.") }
                val result = termux.runFreeCommandAndWait(command, timeoutMs = FlipperEmuEngine.COMMAND_TIMEOUT_MS)
                OpResult(
                    result.ok,
                    if (result.ok) "SIMULATION ONLY — FlipperZeroEmu command completed." else result.summary,
                    "SIMULATION ONLY — no physical radio or device was accessed.\n" + result.data
                )
            },
            riskLevel = "CONTROL",
            verified = false,
            inputs = listOf("args"),
            sourceMethods = listOf("FlipperEmuEngine.buildUserCommand", "TermuxViewModel.runFreeCommandAndWait")
        )
    )

    OperationRegistry.register(
        Operation(
            id = "termux.flipperemu.stop",
            title = "Stop the virtual Flipper",
            description = "Stops the GHOSTTAP QEMU guest without changing physical hardware or radios.",
            area = OperationArea.TERMUX,
            preparation = listOf(readinessStep()),
            execute = { context ->
                val termux = context.termux
                    ?: return@Operation OpResult(false, "Termux is not available to Ghost Tap.")
                val result = termux.runFreeCommandAndWait(FlipperEmuEngine.stopCommand(), timeoutMs = 30_000L)
                OpResult(result.ok, if (result.ok) "The GHOSTTAP virtual Flipper stopped." else result.summary, result.data)
            },
            riskLevel = "CONTROL",
            verified = false,
            sourceMethods = listOf("FlipperEmuEngine.stopCommand")
        )
    )
}
