package com.unravel.lifelab.nativeapp

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.LocalDate

@Composable
fun PersonalOverview(
    db: LifeDatabase,
    openNotes: () -> Unit,
    openTasks: () -> Unit,
    openTodayTasks: () -> Unit,
    openFiles: () -> Unit,
) {
    val notes by remember(db) { db.noteDao().observeAll() }.collectAsStateWithLifecycle(initialValue = null)
    val tasks by remember(db) { db.taskDao().observeAll() }.collectAsStateWithLifecycle(initialValue = null)
    val files by remember(db) { db.storedFileDao().observeAll() }.collectAsStateWithLifecycle(initialValue = null)
    val date = LocalDate.now().toString()
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Overview", style = MaterialTheme.typography.headlineSmall)
        Text("Your workspace", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            MetricCard("Notes", notes?.size, Modifier.weight(1f), openNotes)
            MetricCard("Open tasks", tasks?.count { it.status != StatusLogic.DONE }, Modifier.weight(1f), openTasks)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            MetricCard("Today", tasks?.count { it.plannedDate == date || it.deadlineDate == date }, Modifier.weight(1f), openTodayTasks)
            MetricCard("Files", files?.size, Modifier.weight(1f), openFiles)
        }
        Text("Tasks", style = MaterialTheme.typography.titleMedium)
        val entries = tasks
        if (entries == null) LinearProgressIndicator(Modifier.fillMaxWidth())
        else {
            StatusLogic.STATUSES.forEach { state ->
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    StatusIcon(status = state, iconSize = 20.dp)
                    Text(StatusLogic.label(state), Modifier.weight(1f).padding(start = 12.dp))
                    Text(entries.count { it.status == state }.toString(), style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
}

@Composable
private fun MetricCard(label: String, count: Int?, modifier: Modifier, onClick: () -> Unit) {
    OutlinedCard(onClick = onClick, modifier = modifier) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            Text(count?.toString() ?: "…", style = MaterialTheme.typography.headlineMedium)
        }
    }
}

@Composable
fun PersonalMenu(openFiles: () -> Unit, openLab: () -> Unit, openSettings: () -> Unit, openBackup: () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Menu", style = MaterialTheme.typography.headlineSmall)
        OutlinedCard(onClick = openFiles, modifier = Modifier.fillMaxWidth()) { Text("Files", Modifier.padding(16.dp)) }
        OutlinedCard(onClick = openLab, modifier = Modifier.fillMaxWidth()) { Text("Lab", Modifier.padding(16.dp)) }
        OutlinedCard(onClick = openSettings, modifier = Modifier.fillMaxWidth()) { Text("Settings", Modifier.padding(16.dp)) }
        OutlinedCard(onClick = openBackup, modifier = Modifier.fillMaxWidth()) { Text("Legacy Backup", Modifier.padding(16.dp)) }
        Text("Personal spaces are in development.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
