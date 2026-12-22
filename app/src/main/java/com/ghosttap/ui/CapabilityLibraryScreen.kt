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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.ghosttap.core.BuiltInCapabilityDomains
import com.ghosttap.core.CapabilityDomain

@Composable
fun CapabilityLibraryScreen(
    onBack: () -> Unit,
    onOpenRoute: (String) -> Unit
) {
    val domains = remember { BuiltInCapabilityDomains.createRegistry().all() }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Bg)
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("GHOST TAP / CAPABILITY LIBRARY", color = Accent, fontFamily = FontFamily.Monospace,
            style = MaterialTheme.typography.titleMedium)
        Text(
            "A growing inventory of hardware families, protocols, transports, and software workspaces. Availability is reported separately from implementation evidence.",
            color = Dim, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall
        )
        Text("${domains.size} capability domains registered", color = Accent, fontFamily = FontFamily.Monospace)
        domains.forEach { domain ->
            CapabilityDomainCard(domain = domain, onOpenRoute = onOpenRoute)
        }
        Spacer(Modifier.height(8.dp))
        TerminalButton("BACK") { onBack() }
    }
}

@Composable
private fun CapabilityDomainCard(
    domain: CapabilityDomain,
    onOpenRoute: (String) -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = Color(0xFF101010),
        shape = RoundedCornerShape(8.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, Accent.copy(alpha = 0.28f))
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(domain.title, color = Accent, fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.titleSmall)
            Text(domain.description, color = Dim, fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(domain.availability.name.replace('_', ' '), color = Color(0xFFFFD27D),
                    fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelSmall)
                Text("·", color = Dim)
                Text(domain.evidence.name.replace('_', ' '), color = Dim,
                    fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelSmall)
            }
            if (domain.requiredHardware.isNotEmpty()) {
                Text("HARDWARE: " + domain.requiredHardware.joinToString(", "),
                    color = Dim, fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.labelSmall)
            }
            if (domain.supportedProtocols.isNotEmpty()) {
                Text("PROTOCOLS: " + domain.supportedProtocols.joinToString(", "),
                    color = Dim, fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.labelSmall)
            }
            domain.workspaceRoute?.let { route ->
                TerminalButton("OPEN WORKSPACE") { onOpenRoute(route) }
            }
        }
    }
}
