package com.ghosttap.core.ops

import com.ghosttap.core.OpResult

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
            description = "Uses the installed Termux companion app as Ghost Tap's command-execution backend when a probed Termux capability is selected. Ghost Tap dispatches commands and receives results through the existing bridge; Termux remains a separate Android app.",
            area = OperationArea.TERMUX,
            sourceMethods = listOf("TermuxViewModel.checkInstalledNow", "TermuxViewModel.bridgeHealthCheck", "TermuxViewModel.discoverTermux"),
            execute = { context ->
                val termux = context.termux
                if (termux != null) {
                    val check = termux.checkInstalledNow()
                    if (!check.ok) {
                        check
                    } else {
                        val link = termux.bridgeHealthCheck()
                        if (!link.ok) {
                            link
                        } else {
                            // The bridge has now answered a real ping. Start
                            // the capability probe so the planner can use only
                            // tools Termux actually reports as installed.
                            termux.discoverTermux()
                            OpResult(
                                true,
                                "Termux is installed and Ghost Tap's command bridge answered. Capability discovery has started; only tools confirmed by Termux will be offered.",
                                "termux"
                            )
                        }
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
            description = "Checks whether the Termux companion is installed, its command bridge is permitted, and its helper app is available.",
            area = OperationArea.TERMUX,
            sourceMethods = listOf("TermuxViewModel.checkInstalledNow"),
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
            description = "Runs one of the helper scripts in Termux and brings the answer back — one that came with Ghost Tap, or one you added in Termux yourself.",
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
            description = "Asks Termux what scripts you put there yourself and shows them under Your scripts.",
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
                termux.refreshLibrary()
                OpResult(true, "Checking what scripts are in Termux — the list fills in when Termux answers.")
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
                    if [ "${'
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
                val termux = context.termux
                    ?: return@Operation OpResult(false, "Termux tools aren't available right now.")
                val command = """
                    if ! command -v avahi-browse >/dev/null 2>&1; then
                      echo "avahi-browse is not installed in Termux."
                      exit 127
                    fi
                    avahi-browse -art
                """.trimIndent()
                val result = termux.runFreeCommandAndWait(command, timeoutMs = 30000)
                if (!result.ok) {
                    OpResult(false, "Local service discovery did not complete: ${result.summary}", result.data)
                } else {
                    OpResult(
                        true,
                        "Local mDNS browse completed. These are services actually returned by the local discovery tool.",
                        result.data.ifBlank { result.summary }
                    )
                }
            },
            riskLevel = "READ",
            verified = false
        )
    )

}
}analyzers" -eq 0 ]; then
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
                val termux = context.termux
                    ?: return@Operation OpResult(false, "Termux tools aren't available right now.")
                val command = """
                    if ! command -v avahi-browse >/dev/null 2>&1; then
                      echo "avahi-browse is not installed in Termux."
                      exit 127
                    fi
                    avahi-browse -art
                """.trimIndent()
                val result = termux.runFreeCommandAndWait(command, timeoutMs = 30000)
                if (!result.ok) {
                    OpResult(false, "Local service discovery did not complete: ${result.summary}", result.data)
                } else {
                    OpResult(
                        true,
                        "Local mDNS browse completed. These are services actually returned by the local discovery tool.",
                        result.data.ifBlank { result.summary }
                    )
                }
            },
            riskLevel = "READ",
            verified = false
        )
    )

}
