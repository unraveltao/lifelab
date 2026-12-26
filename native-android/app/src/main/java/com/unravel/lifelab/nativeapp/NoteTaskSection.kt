package com.unravel.lifelab.nativeapp

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun NoteTaskSection(
    links: NoteTaskLinks, origin: LifecycleRef, enabled: Boolean, open: (RelatedRecord) -> Unit,
) {
    val note = origin.key.kind == LifecycleKind.NOTE
    val label = if (note) "Link tasks" else "Link notes"
    var picking by remember(origin) { mutableStateOf(false) }
    var removing by remember(origin) { mutableStateOf<NoteTaskLink?>(null) }
    var busy by remember(origin) { mutableStateOf(false) }
    var error by remember(origin) { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val available = enabled && !busy
    fun change(operation: suspend () -> Unit) {
        if (busy || !enabled) return
        busy = true
        error = null
        scope.launch {
            try {
                operation()
                picking = false
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                error = "The record or link changed or is unavailable. Reopen it and try again."
            } finally {
                busy = false
            }
        }
    }

    FinanceRead(links, origin, showProgress = false, source = { links.observe(origin) }) { snapshot ->
        Column(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (snapshot.links.isNotEmpty()) {
                    FinanceHeading(if (note) "Linked tasks" else "Linked notes")
                    Spacer(Modifier.weight(1f))
                }
                TextButton(onClick = { error = null; picking = true },
                    enabled = available && snapshot.canLink, modifier = Modifier.heightIn(min = 48.dp)) { Text(label) }
            }
            if (!enabled) FinanceCaption("Save and reopen to manage links.")
            else if (!snapshot.canLink) FinanceCaption("Link changes unavailable. Reopen this record to refresh.")
            if (!picking) error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            var completed = false
            for (link in snapshot.links) {
                val row = link.row
                if (!completed && row.taskStatus == StatusLogic.DONE) {
                    HorizontalDivider()
                    FinanceHeading("Completed")
                    completed = true
                }
                key(link.id) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) {
                            PersonalRow(row.title, row.caption, row.taskStatus, available) {
                                open(RelatedRecord(link.id, row.target))
                            }
                        }
                        TextButton(onClick = { removing = link }, enabled = available && link.canUnlink,
                            modifier = Modifier.heightIn(min = 48.dp)) { Text("Unlink") }
                    }
                }
            }
        }
        if (available) removing?.let { expected ->
            if (expected in snapshot.links) {
                FinanceConfirm("Unlink record?", "${expected.row.title} will remain in your workspace.",
                    "Unlink", { removing = null }) {
                    removing = null
                    change { links.unlink(origin, expected, approved = true) }
                }
            } else LaunchedEffect(expected) {
                removing = null
                error = "This link changed or is no longer available."
            }
        }
    }

    if (enabled && picking) {
        var query by remember { mutableStateOf("") }
        var selected by remember { mutableStateOf(emptyMap<RecordId, ActivityRow>()) }
        val cancel: () -> Unit = { if (!busy) { picking = false; error = null } }
        Dialog(onDismissRequest = cancel, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Surface(Modifier.fillMaxSize()) {
                Column(Modifier.safeDrawingPadding().imePadding()) {
                    Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                        TextButton(onClick = cancel, enabled = !busy) { Text("Cancel") }
                    }
                    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    error?.let { Text(it, Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.error) }
                    FinanceRead(links, origin, source = { links.choices(origin) }) { choices ->
                        RecordPicker(choices, query, { query = it }, selected, { selected = it; error = null },
                            busy, if (note) "this note" else "this task",
                            onStale = { error = "Selection changed. Choose again." }) { rows ->
                            change { links.linkSelection(origin, rows, approved = true) }
                        }
                    }
                }
            }
        }
    } else if (busy) {
        Dialog(onDismissRequest = {}) { CircularProgressIndicator() }
    }
}
