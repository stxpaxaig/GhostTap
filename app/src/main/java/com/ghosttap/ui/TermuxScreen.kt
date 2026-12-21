package com.ghosttap.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.ghosttap.TermuxViewModel
import com.ghosttap.termux.TermuxCapabilityState

/**
 * Dedicated Termux workspace. Termux is an Android app integration,
 * never a BLE target. All connection and execution state comes from
 * the real TermuxViewModel; this screen does not fake readiness.
 */
@Composable
fun TermuxScreen(
    viewModel: TermuxViewModel,
    onBack: () -> Unit,
    onOpenShizuku: () -> Unit
) {
    var command by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        viewModel.checkAgain()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Bg)
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("GHOST TAP / TERMUX WORKSPACE", color = Accent,
            fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.titleMedium)
        Text(
            "Android app-to-app connection. This is separate from Bluetooth and BLE.",
            color = Dim, fontFamily = FontFamily.Monospace,
            style = MaterialTheme.typography.bodySmall
        )

        PanelBox("CONNECTION STATUS") {
            Text(viewModel.statusLine, color = Accent,
                fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
            Text(
                "Termux: " + if (viewModel.termuxInstalled) "installed" else if (viewModel.termuxStateKnown) "not detected" else "checking",
                color = Dim, fontFamily = FontFamily.Monospace
            )
            Text("Run permission: " + if (viewModel.hasRunPermission) "granted" else "not granted",
                color = Dim, fontFamily = FontFamily.Monospace)
            Text("Local bridge: " + if (viewModel.bridgeRunning) "running" else "not running",
                color = Dim, fontFamily = FontFamily.Monospace)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TerminalButton("CHECK / CONNECT") { viewModel.checkAgain() }
                TerminalButton("OPEN TERMUX") { viewModel.openTermux() }
            }
            TerminalButton("TEST LOCAL LISTENER ONLY") {
                viewModel.testBridgeNow()
            }
        }

        PanelBox("LIVE BRIDGE DIAGNOSTICS") {
            Text("A local ping does not prove the Termux host or Android provider is attached.",
                color = Dim, fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.bodySmall)
            Text("LOCAL GHOST TAP LISTENER", color = Accent, fontFamily = FontFamily.Monospace)
            Text(viewModel.localBridgeDiagnostic, color = Dim, fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.bodySmall)
            Text("TERMUX VNIC HOST / AUTHENTICATED STATUS", color = Accent, fontFamily = FontFamily.Monospace)
            Text(viewModel.hostDiagnostic, color = Dim, fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.bodySmall)
            Text("MASTER DIRECTIVE VALIDATION", color = Accent, fontFamily = FontFamily.Monospace)
            Text(viewModel.directiveDiagnostic, color = Dim, fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.bodySmall)
            Text("ANDROID PROVIDER SESSION / HEARTBEAT", color = Accent, fontFamily = FontFamily.Monospace)
            Text(viewModel.providerDiagnostic, color = Dim, fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.bodySmall)
            Text("Last diagnostic: " + viewModel.lastBridgeDiagnosticAt, color = Dim,
                fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
            TerminalButton("RUN FULL BRIDGE CHECK") { viewModel.runFullBridgeCheck() }
        }

        PanelBox("ANDROID SYSTEM ACCESS") {
            Text("Shizuku is a separate, user-authorized Android execution backend. It complements Termux; it does not replace it.",
                color = Dim, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
            TerminalButton("OPEN SHIZUKU BACKEND") { onOpenShizuku() }
        }

        PanelBox("RUN A TERMUX COMMAND") {
            Text(
                "Runs the command directly through Termux's native RUN_COMMAND service and returns stdout, stderr, and the exit code here. No Ghost Tap helper script is needed.",
                color = Dim, fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.bodySmall
            )
            OutlinedTextField(
                value = command,
                onValueChange = { command = it },
                label = { Text("Termux command") },
                modifier = Modifier.fillMaxWidth(),
                minLines = 2
            )
            TerminalButton("RUN COMMAND") {
                if (command.isNotBlank()) {
                    viewModel.runFreeCommand(command.trim())
                }
            }
        }

        PanelBox("LIVE TERMUX INVENTORY / CAPABILITY MAP") {
            Text(viewModel.capabilitySummary(), color = Dim,
                fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
            Text(
                if (viewModel.inventoryVerified) "INVENTORY VERIFIED · ${viewModel.inventoryExecutables.size} EXECUTABLES · ${viewModel.inventoryPackages.size} PACKAGES"
                else "LIVE INVENTORY NOT YET VERIFIED",
                color = Accent, fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.bodySmall
            )
            if (viewModel.inventoryRuntimes.isNotEmpty()) {
                Text("RUNTIMES: " + viewModel.inventoryRuntimes.entries.joinToString(" · ") { "${it.key} ${it.value}" },
                    color = Dim, fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall)
            }
            if (viewModel.inventoryExecutables.isNotEmpty()) {
                Text("DETECTED EXECUTABLES (first 80):", color = Accent, fontFamily = FontFamily.Monospace)
                Text(viewModel.inventoryExecutables.take(80).joinToString("\\n") { "${it.first}  ${it.second}" },
                    color = Dim, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
            }
            if (viewModel.inventoryPackages.isNotEmpty()) {
                Text("INSTALLED PACKAGES (first 80):", color = Accent, fontFamily = FontFamily.Monospace)
                Text(viewModel.inventoryPackages.take(80).joinToString("\\n"),
                    color = Dim, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
            }
            Text(
                "Detected executables and packages are inventory evidence, not proof that their functions, hardware, drivers, Android permissions, or connected devices are operational.",
                color = Dim, fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.bodySmall
            )
            TerminalButton("RUN CAPABILITY PROBE") { viewModel.runProbe() }
            viewModel.capabilities.forEach { capability ->
                val state = when (capability.state) {
                    TermuxCapabilityState.YES -> "TOOLS FOUND"
                    TermuxCapabilityState.NO -> "TOOLS MISSING"
                    TermuxCapabilityState.COULD_NOT_CHECK -> "NOT VERIFIED"
                    TermuxCapabilityState.UNKNOWN -> "NOT CHECKED"
                }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        "${capability.title} · $state",
                        color = if (capability.state == TermuxCapabilityState.YES) Accent else Dim,
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        capability.detail,
                        color = Dim,
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }

        PanelBox("TERMUX SCRIPTS") {
            viewModel.userScripts().forEach { script ->
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(script.title, color = Accent, fontFamily = FontFamily.Monospace)
                    Text(script.detail, color = Dim, fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall)
                    TerminalButton("RUN ${script.title.uppercase()}") {
                        viewModel.runApprovedScript(script.id)
                    }
                }
            }
            TerminalButton("FIND MY TERMUX SCRIPTS") { viewModel.refreshLibrary() }
            viewModel.libraryScripts.forEach { script ->
                TerminalButton("RUN ${script.title.uppercase()}") {
                    viewModel.runApprovedScript(script.id)
                }
            }
        }

        PanelBox("LATEST RESULTS") {
            if (viewModel.runs.isEmpty()) {
                Text("No Termux commands have run in this session yet.",
                    color = Dim, fontFamily = FontFamily.Monospace)
            } else {
                viewModel.runs.take(8).forEach { run ->
                    Text(run.scriptTitle + " · " + run.state.name,
                        color = Accent, fontFamily = FontFamily.Monospace)
                    Text(run.summary, color = Dim, fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall)
                    if (run.stdout.isNotBlank()) {
                        Text(run.stdout.take(2500), color = Dim,
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.bodySmall)
                    }
                    if (run.stderr.isNotBlank()) {
                        Text("ERROR: " + run.stderr.take(1000), color = Dim,
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.bodySmall)
                    }
                    Spacer(Modifier.height(4.dp))
                }
            }
        }

        TerminalButton("BACK") { onBack() }
    }
}
