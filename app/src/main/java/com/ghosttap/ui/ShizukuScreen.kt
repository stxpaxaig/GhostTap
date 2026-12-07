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
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import com.ghosttap.ShizukuViewModel

@Composable
fun ShizukuScreen(viewModel: ShizukuViewModel, onBack: () -> Unit) {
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

        PanelBox("READ-ONLY DEVICE DIAGNOSTICS") {
            Text("These tests use fixed commands inside a Shizuku UserService. No arbitrary command text is accepted and these checks do not change device settings.",
                color = Dim, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
            TerminalButton("CHECK EXECUTION IDENTITY") { viewModel.runDiagnostic("identity", "Execution identity") }
            TerminalButton("READ DEVICE INFORMATION") { viewModel.runDiagnostic("device", "Device information") }
            TerminalButton("LIST USER-INSTALLED APPS") { viewModel.runDiagnostic("third_party_apps", "User-installed apps") }
            TerminalButton("READ BATTERY STATE") { viewModel.runDiagnostic("battery", "Battery state") }
            TerminalButton("READ WI-FI STATE") { viewModel.runDiagnostic("wifi_state", "Wi-Fi state") }
            if (viewModel.busy) Text("Running diagnostic…", color = Accent, fontFamily = FontFamily.Monospace)
            if (viewModel.result.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(viewModel.result, color = Dim, fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall)
            }
        }

        Text("Privilege is not root by default. A Shizuku session started through wireless debugging normally runs as Android shell (UID 2000); Sui or a root-started Shizuku service may run as UID 0. Availability still depends on Android version and OEM restrictions.",
            color = Dim, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
        TerminalButton("BACK") { onBack() }
    }
}
