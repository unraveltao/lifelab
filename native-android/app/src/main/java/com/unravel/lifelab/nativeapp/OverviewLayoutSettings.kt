package com.unravel.lifelab.nativeapp

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
internal fun OverviewLayoutSettingsSection(
    draft: OverviewLayoutDraft,
    onChange: (OverviewLayoutDraft) -> Unit,
    onSave: () -> Unit,
    onCancel: () -> Unit,
) {
    Text("Overview layout", style = MaterialTheme.typography.titleMedium)
    draft.current.order.forEachIndexed { index, module ->
        val order = draft.current.order
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Checkbox(
                checked = draft.current.isVisible(module),
                onCheckedChange = { onChange(draft.setVisible(module, it)) },
            )
            Text(overviewModuleLabel(module), Modifier.weight(1f))
            TextButton(
                onClick = {
                    if (index > 0) {
                        val next = order.toMutableList()
                        val item = next.removeAt(index)
                        next.add(index - 1, item)
                        onChange(draft.reorder(next))
                    }
                },
                enabled = index > 0,
            ) { Text("Up") }
            TextButton(
                onClick = {
                    if (index < order.lastIndex) {
                        val next = order.toMutableList()
                        val item = next.removeAt(index)
                        next.add(index + 1, item)
                        onChange(draft.reorder(next))
                    }
                },
                enabled = index < order.lastIndex,
            ) { Text("Down") }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = onSave, enabled = draft.dirty) { Text("Save layout") }
        TextButton(onClick = onCancel, enabled = draft.dirty) { Text("Cancel") }
        TextButton(onClick = { onChange(draft.reset()) }) { Text("Reset defaults") }
    }
    Text(
        "Reset updates the draft; Save commits. Cancel discards unsaved layout changes.",
        style = MaterialTheme.typography.bodySmall,
    )
}

private fun overviewModuleLabel(module: OverviewModule): String = when (module) {
    OverviewModule.Notes -> "Notes"
    OverviewModule.OpenTasks -> "Open tasks"
    OverviewModule.Today -> "Today"
    OverviewModule.Files -> "Files"
    OverviewModule.PinnedReadings -> "Pinned readings"
    OverviewModule.TaskStatus -> "Task status"
}
