package com.ghosttap.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.OutlinedTextField
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import com.ghosttap.ShizukuViewModel

@Composable
fun ShizukuScreen(viewModel: ShizukuViewModel, onBack: () -> Unit) {
    var targetPackage by remember { mutableStateOf("") }
    var targetPermission by remember { mutableStateOf("android.permission.CAMERA") }
    var actionRunning by remember { mutableStateOf(false) }
    var actionOutput by remember { mutableStateOf("") }
    var shellCommand by remember { mutableStateOf("") }
    var shellRunning by remember { mutableStateOf(false) }
    var shellOutput by remember { mutableStateOf("") }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    fun perform(action: String) {
        if (targetPackage.isBlank() || actionRunning) return
        actionRunning = true
        actionOutput = "Executing " + action + "…"
        scope.launch {
            val outcome = viewModel.runWriteOperation(action, targetPackage, targetPermission)
            actionOutput = if (outcome.ok) outcome.data.ifBlank { outcome.summary } else "FAILED: " + outcome.summary
            actionRunning = false
        }
    }
    fun runShell() {
        if (shellCommand.isBlank() || shellRunning) return
        shellRunning = true
        shellOutput = "Running under " + viewModel.privilege + "…"
        val command = shellCommand
        scope.launch {
            val outcome = viewModel.runShellCommand(command)
            shellOutput = if (outcome.ok) outcome.data.ifBlank { outcome.summary }
                else "FAILED: " + outcome.summary + "\n" + outcome.data
            shellRunning = false
        }
    }
    LaunchedEffect(Unit) {
        viewModel.refresh()
        viewModel.requestAccessIfNeeded()
    }

    Column(
        modifier = Modifier.fillMaxSize().background(Bg)
            .verticalScroll(rememberScrollState()).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("GHOST TAP / ANDROID PRIVILEGED BACKEND", color = Accent,
            fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.titleMedium)
        Text("Shizuku or Sui can provide an explicitly authorized ADB-shell or root execution identity. This is separate from Termux and does not make every Android operation available.",
            color = Dim, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)

        PanelBox("CONNECTION") {
            Text(viewModel.status, color = Accent, fontFamily = FontFamily.Monospace)
            Text("Shizuku app: " + if (viewModel.managerInstalled) "installed" else "not detected (Sui may still provide the binder)",
                color = Dim, fontFamily = FontFamily.Monospace)
            Text("Binder: " + if (viewModel.binderConnected) "connected" else "not connected",
                color = Dim, fontFamily = FontFamily.Monospace)
            Text("Ghost Tap permission: " + if (viewModel.permissionGranted) "granted" else "not granted",
                color = Dim, fontFamily = FontFamily.Monospace)
            Text("Execution identity: " + viewModel.privilege,
                color = Dim, fontFamily = FontFamily.Monospace)
            Text("Ghost Tap service: " + if (viewModel.serviceConnected) "connected" else "not connected",
                color = Dim, fontFamily = FontFamily.Monospace)
            TerminalButton("CHECK CONNECTION") { viewModel.refresh() }
            TerminalButton("OPEN SHIZUKU / INSTALL GUIDE") { viewModel.openShizuku() }
            TerminalButton("AUTHORIZE GHOST TAP") { viewModel.requestAccess() }
            TerminalButton("CONNECT EXECUTION SERVICE") { viewModel.connect() }
        }

        PanelBox("DEVICE & EXECUTION IDENTITY") {
            Text("Inspections use a fixed catalog. The shell panel accepts only a command you explicitly enter and runs it as the identity shown above.",
                color = Dim, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
            TerminalButton("CHECK EXECUTION IDENTITY") { viewModel.runDiagnostic("identity", "Execution identity") }
            TerminalButton("READ DEVICE INFORMATION") { viewModel.runDiagnostic("device", "Device information") }
            TerminalButton("LIST USER-INSTALLED APPS") { viewModel.runDiagnostic("third_party_apps", "User-installed apps") }
            TerminalButton("READ BATTERY STATE") { viewModel.runDiagnostic("battery", "Battery state") }
            TerminalButton("READ WI-FI STATE") { viewModel.runDiagnostic("wifi_state", "Wi-Fi state") }
            if (viewModel.busy) Text("Running inspection…", color = Accent, fontFamily = FontFamily.Monospace)
            if (viewModel.result.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(viewModel.result, color = Dim, fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall)
            }
        }

        PanelBox("AUTHORIZED SHELL / SYSTEM COMMANDS") {
            Text("Runs the exact command you enter as the Shizuku/Sui identity shown above. A wireless-debugging session normally runs as Android shell (UID 2000), not root. Android permissions and OEM restrictions still apply.",
                color = Dim, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(value = shellCommand, onValueChange = { shellCommand = it },
                modifier = androidx.compose.ui.Modifier.fillMaxWidth(),
                label = { Text("Android shell command") }, minLines = 2, maxLines = 5)
            TerminalButton("RUN SHELL COMMAND") { runShell() }
            if (shellRunning) Text("Executing command…", color = Accent, fontFamily = FontFamily.Monospace)
            if (shellOutput.isNotBlank()) Text(shellOutput, color = Dim, fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.bodySmall)
        }
        PanelBox("AUTHORIZED PACKAGE ACTIONS") {
            Text("These are real write operations executed under the Shizuku/Sui identity. Enter the exact package name. Android may reject actions based on app ownership, target SDK, permission protection level, OEM policy, or shell/root privilege. The result is not treated as verified until the state is checked again.",
                color = Dim, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(value = targetPackage, onValueChange = { targetPackage = it.trim() },
                modifier = androidx.compose.ui.Modifier.fillMaxWidth(), label = { Text("Android package name") }, singleLine = true)
            TerminalButton("FORCE-STOP PACKAGE") { perform("package_force_stop") }
            TerminalButton("ENABLE PACKAGE FOR CURRENT USER") { perform("package_enable") }
            TerminalButton("DISABLE PACKAGE FOR CURRENT USER") { perform("package_disable") }
            Text("Runtime permission actions", color = Accent, fontFamily = FontFamily.Monospace)
            OutlinedTextField(value = targetPermission, onValueChange = { targetPermission = it.trim() },
                modifier = androidx.compose.ui.Modifier.fillMaxWidth(), label = { Text("Permission (android.permission.*)") }, singleLine = true)
            TerminalButton("GRANT RUNTIME PERMISSION") { perform("permission_grant") }
            TerminalButton("REVOKE RUNTIME PERMISSION") { perform("permission_revoke") }
            if (actionRunning) Text("Action running…", color = Accent, fontFamily = FontFamily.Monospace)
            if (actionOutput.isNotBlank()) Text(actionOutput, color = Dim, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
        }
        PanelBox("RADIO, NETWORK & LOCATION") {
            TerminalButton("BLUETOOTH SERVICE") { viewModel.runDiagnostic("bluetooth_state", "Bluetooth service") }
            TerminalButton("WI-FI SERVICE DETAIL") { viewModel.runDiagnostic("wifi_detail", "Wi-Fi service") }
            TerminalButton("CONNECTIVITY & ROUTING") { viewModel.runDiagnostic("connectivity", "Connectivity") }
            TerminalButton("LOCATION SERVICES") { viewModel.runDiagnostic("location", "Location services") }
            TerminalButton("NETWORK STATISTICS") { viewModel.runDiagnostic("netstats", "Network statistics") }
        }
        PanelBox("HARDWARE & POWER") {
            TerminalButton("USB SUBSYSTEM") { viewModel.runDiagnostic("usb", "USB subsystem") }
            TerminalButton("SENSOR INVENTORY") { viewModel.runDiagnostic("sensors", "Sensor service") }
            TerminalButton("POWER MANAGEMENT") { viewModel.runDiagnostic("power", "Power management") }
            TerminalButton("THERMAL STATUS") { viewModel.runDiagnostic("thermal", "Thermal status") }
            TerminalButton("MOUNTED FILESYSTEMS") { viewModel.runDiagnostic("mounts", "Mounted filesystems") }
        }
        PanelBox("ANDROID RUNTIME & PACKAGES") {
            TerminalButton("ALL INSTALLED PACKAGES") { viewModel.runDiagnostic("packages_all", "Installed packages") }
            TerminalButton("PACKAGE FEATURES") { viewModel.runDiagnostic("package_features", "Package features") }
            TerminalButton("SHARED LIBRARIES") { viewModel.runDiagnostic("package_libraries", "Shared libraries") }
            TerminalButton("ACTIVITY SERVICES") { viewModel.runDiagnostic("activity_services", "Activity services") }
            TerminalButton("ACTIVITY PROCESSES") { viewModel.runDiagnostic("activity_processes", "Activity processes") }
            TerminalButton("SCHEDULED JOBS") { viewModel.runDiagnostic("jobs", "Scheduled jobs") }
            TerminalButton("ALARMS") { viewModel.runDiagnostic("alarms", "Alarms") }
            TerminalButton("NOTIFICATIONS") { viewModel.runDiagnostic("notifications", "Notification service") }
            TerminalButton("DEVICE IDLE / DOZE") { viewModel.runDiagnostic("device_idle", "Device idle") }
        }
        PanelBox("LOW-LEVEL SYSTEM") {
            TerminalButton("SYSTEM PROPERTIES") { viewModel.runDiagnostic("properties", "System properties") }
            TerminalButton("KERNEL INFORMATION") { viewModel.runDiagnostic("kernel", "Kernel information") }
            TerminalButton("SELINUX ENFORCEMENT") { viewModel.runDiagnostic("selinux", "SELinux") }
        }
        Text("Privilege is not root by default. A Shizuku session started through wireless debugging normally runs as Android shell (UID 2000); Sui or a root-started Shizuku service may run as UID 0. Availability still depends on Android version and OEM restrictions.",
            color = Dim, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
        TerminalButton("BACK") { onBack() }
    }
}
