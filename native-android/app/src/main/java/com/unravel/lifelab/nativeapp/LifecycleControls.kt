package com.unravel.lifelab.nativeapp

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun LifecycleConfirmation(actions: LifecycleActions) {
    val request = actions.prompt ?: return
    val title: String
    val message: String
    val confirm: String
    when (request) {
        is LifecyclePrompt.Trash -> {
            val preview = request.preview
            val folder = preview.root.key.kind == LifecycleKind.FOLDER
            val container = if (folder) "folder" else "list"
            val record = if (folder) "note" else "task"
            title = if (folder) "Move folder and contents to Trash?" else "Move list and tasks to Trash?"
            message = buildString {
                appendLine(request.label)
                appendLine()
                appendLine(if (preview.affectedCollections == 1) "1 $container"
                    else "${preview.affectedCollections} ${container}s, including this one")
                appendLine(if (preview.affectedRecords == 1) "1 $record" else "${preview.affectedRecords} ${record}s")
                appendLine("${preview.previouslyArchived} previously archived")
                appendLine("${preview.alreadyTrashed} already in Trash and unchanged")
                appendLine()
                append("Restore this collection to bring its contents back together. Archived items return to Archive.")
            }
            confirm = "Move to Trash"
        }
        is LifecyclePrompt.Restore -> {
            val root = request.root
            title = when {
                root != null -> "Restore the whole collection?"
                request.action == LifecycleAction.UNARCHIVE -> "Unarchive to Inbox?"
                else -> "Restore without the original collection?"
            }
            message = buildString {
                if (root != null) {
                    appendLine(root.label)
                    appendLine("This restores all items moved to Trash together. Earlier Trash stays separate.")
                }
                if (request.fallback) {
                    append("The original location is unavailable. ")
                    append(when {
                        root != null -> "Restore this folder at the top level?"
                        request.refs.singleOrNull()?.position?.state?.trashOrigin == LifecycleState.ARCHIVED ->
                            "Restore at the top level in Archive without a collection?"
                        else -> "Items with unavailable locations will lose that membership and return to Inbox."
                    })
                }
                if (root != null) append("\nArchived items return to Archive.")
            }
            confirm = when {
                request.fallback -> "Allow top-level restore"
                else -> "Restore collection"
            }
        }
    }
    AlertDialog(
        onDismissRequest = actions::dismissPrompt,
        title = { Text(title) },
        text = { Text(message, Modifier.verticalScroll(rememberScrollState())) },
        confirmButton = { TextButton(onClick = { actions.confirm(request) }) { Text(confirm) } },
        dismissButton = { TextButton(onClick = actions::dismissPrompt) { Text("Cancel") } },
    )
}

@Composable
internal fun SelectionControls(
    actions: LifecycleActions,
    filter: String,
    visible: List<LifecycleRef>?,
    destinations: LifecycleDestinations,
) {
    val selection = actions.selection ?: return
    LaunchedEffect(filter, visible, selection, actions.busy) {
        if (visible != null) actions.checkSelection(filter, visible)
    }
    if (visible == null || !selection.matches(filter, visible)) return
    if (actions.moving) SelectionMoveSheet(actions, selection, destinations)
    val refs = selection.rows.values.toList()
    val active = refs.first().position.isActive()
    val enabled = !actions.busy
    Surface(color = MaterialTheme.colorScheme.secondaryContainer) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("${refs.size} selected", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                if (refs.size < visible.size) {
                    TextButton(enabled = enabled, onClick = { actions.selectAll(filter, visible) }) { Text("Select all") }
                } else {
                    TextButton(enabled = enabled, onClick = actions::clearSelection) { Text("Clear all") }
                }
                TextButton(enabled = enabled, onClick = actions::clearSelection) { Text("Cancel") }
            }
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                if (active) {
                    TextButton(enabled = enabled, onClick = { actions.showMove(true) }) { Text("Move") }
                }
                val action = if (active) LifecycleAction.ARCHIVE else LifecycleAction.UNARCHIVE
                TextButton(enabled = enabled, onClick = { actions.change(refs, action, destinations) }) {
                    Text(if (active) "Archive" else "Unarchive")
                }
                TextButton(enabled = enabled, onClick = { actions.change(refs, LifecycleAction.TRASH, destinations) }) {
                    Text("Trash")
                }
            }
        }
    }
}

@Composable
internal fun TrashCollectionRow(
    collection: TrashCollection,
    actions: LifecycleActions,
    destinations: LifecycleDestinations,
) {
    val folder = collection.ref.key.kind == LifecycleKind.FOLDER
    Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceVariant) {
        Row(
            Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            DrawerGlyphIcon(
                glyph = if (folder) DrawerGlyph.FOLDER else DrawerGlyph.LIST,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp),
            )
            Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                Text(collection.label, style = MaterialTheme.typography.titleSmall)
                Text(if (folder) "Folder" else "List", style = MaterialTheme.typography.bodySmall)
            }
            TextButton(
                modifier = Modifier.semantics { contentDescription = "Restore ${collection.label}" },
                enabled = !actions.busy,
                onClick = { actions.change(listOf(collection.ref), LifecycleAction.RESTORE, destinations) },
            ) { Text("Restore") }
        }
    }
}

@Composable
internal fun TrashRetentionSettings(repository: RetentionRepository) {
    val policy by remember(repository) { repository.observe() }.collectAsStateWithLifecycle(initialValue = null)
    val scope = rememberCoroutineScope()
    var pending by remember { mutableStateOf<TrashRetention?>(null) }
    var saving by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }

    fun save(option: TrashRetention, confirmed: Boolean) {
        if (saving) return
        pending = null
        saving = true
        failed = false
        scope.launch {
            try {
                repository.set(option, confirmed = confirmed)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                failed = true
            } finally {
                saving = false
            }
        }
    }

    Text("Trash retention", style = MaterialTheme.typography.titleMedium)
    Text(
        "Review estimates only. Nothing is automatically deleted. The default is Never.",
        style = MaterialTheme.typography.bodyMedium,
    )
    Column(Modifier.selectableGroup()) {
        TrashRetention.entries.forEach { option ->
            val enabled = !saving && policy != null
            Row(
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(
                    selected = option == policy,
                    enabled = enabled,
                    role = Role.RadioButton,
                    onClick = {
                        if (option != policy) {
                            if (option == TrashRetention.NEVER) save(option, false) else pending = option
                        }
                    },
                ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = option == policy, enabled = enabled, onClick = null)
                Text(if (option == TrashRetention.NEVER) "Never" else "${option.days} days")
            }
        }
    }
    if (failed) Text("Could not save the retention setting.", color = MaterialTheme.colorScheme.error)
    pending?.let { option ->
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text("Enable ${option.days}-day review estimates?") },
            text = {
                Text(
                    "This restarts the review period for eligible standalone notes and tasks already in Trash. " +
                        "Collections and their owned contents are excluded. Only trusted time observed by the app counts. " +
                        "Restarting the app or changing the clock may delay estimates. Nothing is deleted, even when due.",
                    Modifier.verticalScroll(rememberScrollState()),
                )
            },
            confirmButton = { TextButton(onClick = { save(option, true) }) { Text("Enable estimates") } },
            dismissButton = { TextButton(onClick = { pending = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun SelectionMoveSheet(
    actions: LifecycleActions,
    selection: RecordSelection,
    destinations: LifecycleDestinations,
) {
    val parents = selection.rows.values.map { it.position.parentId }.distinct()
    val mixed = parents.size > 1
    val current = parents.singleOrNull()
    val cancel = { actions.showMove(false) }
    if (selection.kind == LifecycleKind.NOTE) {
        val tree = remember(destinations.folders) { NoteFolderTree.build(destinations.folders) }
        NoteFolderMoveSheet(
            currentId = current,
            currentLabel = when {
                mixed -> "multiple folders"
                current == null -> "Inbox"
                else -> tree.rowFor(current)?.let { NoteFolderMoveUi.displayPath(it) } ?: "Unavailable folder"
            },
            tree = tree,
            mixedParents = mixed,
            isMoving = actions.busy,
            errorMessage = null,
            onCancel = cancel,
            onMove = { target ->
                if (NoteFolderMoveUi.canConfirm(current, target, tree, actions.busy, mixed)) actions.move(target)
            },
            onCreateFolder = { name, parent -> actions.createFolder(name, parent) },
        )
    } else {
        val targets = taskMoveDestinations(destinations.lists)
        CollectionMoveSheet(
            currentId = current,
            currentLabel = if (mixed) "multiple lists" else
                targets.find { it.id == current }?.label ?: "Unavailable list",
            destinations = targets,
            mixedParents = mixed,
            isMoving = actions.busy,
            errorMessage = null,
            onCancel = cancel,
            onMove = { target ->
                if ((mixed || target != current) && targets.any { it.id == target }) actions.move(target)
            },
        )
    }
}

@Composable
internal fun EditorLifecycleMenu(onChoose: (LifecycleAction) -> Unit) {
    DropdownMenuItem(text = { Text("Archive") }, onClick = { onChoose(LifecycleAction.ARCHIVE) })
    DropdownMenuItem(text = { Text("Move to Trash") }, onClick = { onChoose(LifecycleAction.TRASH) })
}

@Composable
internal fun EditorLifecycleDialog(
    action: LifecycleAction,
    dirty: Boolean,
    saving: Boolean,
    onCancel: () -> Unit,
    onSave: () -> Unit,
    onLifecycle: (LifecycleAction) -> Unit,
) {
    val trash = action == LifecycleAction.TRASH
    val label = if (trash) "Move to Trash" else "Archive"
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(if (dirty) "Save changes first?" else "$label?") },
        text = {
            Text(when {
                dirty -> "Save your edits and reopen this item before choosing $label."
                trash -> "You can restore this item from Trash."
                else -> "This item will keep its collection. You can unarchive it later."
            })
        },
        confirmButton = {
            TextButton(enabled = !saving, onClick = {
                onCancel()
                if (dirty) onSave() else onLifecycle(action)
            }) { Text(if (dirty) "Save" else label) }
        },
        dismissButton = { TextButton(onClick = onCancel) { Text(if (dirty) "Continue editing" else "Cancel") } },
    )
}
