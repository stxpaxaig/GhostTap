package com.ghosttap.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

data class CommandQueueItem(val id: String, val request: String, val status: String)

@Composable
fun TaskQueuePanel(tasks: List<CommandQueueItem>, activeTaskId: String?, onCancelActive: () -> Unit, onCancelQueued: (String) -> Unit, modifier: Modifier = Modifier) {
    if (tasks.isEmpty()) return
    Card(modifier = modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = Color(0xFF101A17))) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text("TASK MANAGER · " + tasks.count { it.status == "QUEUED" } + " QUEUED", color = Color(0xFF7AFFC4), style = MaterialTheme.typography.labelMedium)
            tasks.takeLast(8).forEach { task ->
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Column(modifier = Modifier.weight(1f)) {
                        val statusColor = when (task.status) {
                            "RUNNING" -> Color(0xFF7AFFC4)
                            "PARTIAL" -> Color(0xFFFFC078)
                            "FAILED", "CANCELLED" -> Color(0xFFFF8A80)
                            else -> Color(0xFFB6C8BF)
                        }
                        Text(task.status, color = statusColor, style = MaterialTheme.typography.labelSmall)
                        Text(task.request.take(100), color = Color.White, style = MaterialTheme.typography.bodySmall)
                    }
                    when {
                        task.id == activeTaskId -> TextButton(onClick = onCancelActive) { Text("CANCEL") }
                        task.status == "QUEUED" -> TextButton(onClick = { onCancelQueued(task.id) }) { Text("REMOVE") }
                    }
                }
            }
        }
    }
}
