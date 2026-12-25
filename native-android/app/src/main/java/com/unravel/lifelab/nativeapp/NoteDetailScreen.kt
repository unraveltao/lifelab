package com.unravel.lifelab.nativeapp

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class NoteFocusTarget { Title, Body }

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun NoteDetailScreen(
    initial: Note,
    folders: List<NoteFolder>?,
    errorMessage: String?,
    isSaving: Boolean,
    onDismiss: () -> Unit,
    onSave: (Note) -> Unit,
    onDelete: (() -> Unit)?,
) {
    val isNew = initial.id == 0L
    var title by remember { mutableStateOf(TextFieldValue(initial.title)) }
    var body by remember { mutableStateOf(TextFieldValue(initial.body)) }
    var starred by remember { mutableStateOf(initial.starred) }
    var selectedFolderId by remember { mutableStateOf(initial.folderId) }
    var folderMenuExpanded by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(isNew) }
    val titleFocusRequester = remember { FocusRequester() }
    val bodyFocusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    var pendingFocus by remember {
        mutableStateOf<NoteFocusTarget?>(if (isNew) NoteFocusTarget.Title else null)
    }
    var pendingFocusShowsKeyboard by remember { mutableStateOf(false) }
    var showDirtyDialog by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }
    val history = remember { NoteEditHistory(NoteEditResult(initial.body, 0, 0)) }
    var canUndo by remember { mutableStateOf(history.canUndo) }
    var canRedo by remember { mutableStateOf(history.canRedo) }
    val refreshHistoryFlags = {
        canUndo = history.canUndo
        canRedo = history.canRedo
    }

    val dirty = title.text != initial.title || body.text != initial.body || starred != initial.starred ||
        selectedFolderId != initial.folderId
    val editable = isNew || editing
    val selectedFolder = folders?.firstOrNull { it.id == selectedFolderId }
    val folderError = when {
        selectedFolderId == null -> null
        folders == null -> "Folders are still loading"
        selectedFolder == null -> "Selected folder is unavailable. Choose another folder or Unclassified."
        else -> null
    }
    val folderLabel = when {
        selectedFolderId == null -> "Unclassified"
        selectedFolder != null -> selectedFolder.name
        folders == null -> "Loading…"
        else -> "Unavailable"
    }
    val save = {
        if (folderError == null) {
            onSave(
                initial.copy(
                    title = title.text,
                    body = body.text,
                    starred = starred,
                    updatedAt = System.currentTimeMillis(),
                    folderId = selectedFolderId,
                )
            )
        }
    }
    val handleBack = {
        if (!isSaving) {
            if (dirty) showDirtyDialog = true else onDismiss()
        }
    }
    val applyEdit: (NoteEditResult) -> Unit = { result ->
        if (!isSaving && body.composition == null) {
            body = TextFieldValue(result.text, TextRange(result.selectionStart, result.selectionEnd))
            history.commit(result)
            refreshHistoryFlags()
        }
    }
    BackHandler { handleBack() }

    LaunchedEffect(editable, pendingFocus) {
        val target = pendingFocus ?: return@LaunchedEffect
        if (!editable) return@LaunchedEffect
        when (target) {
            NoteFocusTarget.Title -> titleFocusRequester.requestFocus()
            NoteFocusTarget.Body -> bodyFocusRequester.requestFocus()
        }
        if (pendingFocusShowsKeyboard) {
            keyboardController?.show()
        }
        pendingFocus = null
        pendingFocusShowsKeyboard = false
    }

    Column(
        modifier = Modifier.fillMaxSize().imePadding().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            TextButton(onClick = handleBack, enabled = !isSaving) { Text("Back") }
            Spacer(Modifier.weight(1f))
            if (!isNew && !editing) {
                TextButton(
                    onClick = {
                        pendingFocus = NoteFocusTarget.Body
                        pendingFocusShowsKeyboard = true
                        editing = true
                    },
                    enabled = !isSaving,
                ) { Text("Edit") }
            }
            if (editable) {
                IconButton(
                    modifier = Modifier.semantics { contentDescription = "Undo" },
                    onClick = {
                        if (!isSaving && body.composition == null && history.canUndo) {
                            val result = history.undo()
                            body = TextFieldValue(result.text, TextRange(result.selectionStart, result.selectionEnd))
                            refreshHistoryFlags()
                        }
                    },
                    enabled = canUndo && !isSaving && body.composition == null,
                ) { Text("↶", style = MaterialTheme.typography.titleLarge) }
                IconButton(
                    modifier = Modifier.semantics { contentDescription = "Redo" },
                    onClick = {
                        if (!isSaving && body.composition == null && history.canRedo) {
                            val result = history.redo()
                            body = TextFieldValue(result.text, TextRange(result.selectionStart, result.selectionEnd))
                            refreshHistoryFlags()
                        }
                    },
                    enabled = canRedo && !isSaving && body.composition == null,
                ) { Text("↷", style = MaterialTheme.typography.titleLarge) }
            }
            IconButton(onClick = { starred = !starred }, enabled = !isSaving) {
                Icon(
                    Icons.Default.Star,
                    contentDescription = if (starred) "Unstar" else "Star",
                    tint = if (starred) MaterialTheme.colorScheme.primary else Color.Gray,
                )
            }
            Button(onClick = { if (dirty) save() else onDismiss() }, enabled = !isSaving && (!dirty || folderError == null)) {
                Text(if (isSaving) "Saving..." else "Done")
            }
        }
        Column(
            modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (!editable) {
                Text(
                    initial.title.ifBlank { "Untitled" },
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.fillMaxWidth().clickable(enabled = !isSaving) {
                        pendingFocus = NoteFocusTarget.Title
                        pendingFocusShowsKeyboard = true
                        editing = true
                    },
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .clickable(enabled = !isSaving) {
                            pendingFocus = NoteFocusTarget.Body
                            pendingFocusShowsKeyboard = true
                            editing = true
                        }
                        .padding(vertical = 8.dp),
                ) {
                    Text(
                        text = initial.body.ifBlank { "Add body…" },
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (initial.body.isBlank()) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            Color.Unspecified
                        },
                    )
                }
            } else {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Title") },
                    enabled = !isSaving,
                    modifier = Modifier.fillMaxWidth().focusRequester(titleFocusRequester),
                )
                OutlinedTextField(
                    value = body,
                    onValueChange = { value ->
                        body = value
                        history.commit(
                            NoteEditResult(value.text, value.selection.start, value.selection.end),
                            composing = value.composition != null,
                        )
                        refreshHistoryFlags()
                    },
                    label = { Text("Body") },
                    enabled = !isSaving,
                    modifier = Modifier.fillMaxWidth().focusRequester(bodyFocusRequester),
                )
            }
            val date = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(initial.updatedAt))
            if (editable) {
                Box {
                    TextButton(
                        onClick = { folderMenuExpanded = true },
                        enabled = !isSaving && folders != null,
                    ) { Text("Folder: $folderLabel") }
                    DropdownMenu(
                        expanded = folderMenuExpanded,
                        onDismissRequest = { folderMenuExpanded = false },
                    ) {
                        DropdownMenuItem(
                            text = { Text("Unclassified") },
                            enabled = !isSaving,
                            onClick = {
                                folderMenuExpanded = false
                                selectedFolderId = null
                            }
                        )
                        folders?.forEach { folder ->
                            DropdownMenuItem(
                                text = { Text(folder.name) },
                                enabled = !isSaving,
                                onClick = {
                                    folderMenuExpanded = false
                                    selectedFolderId = folder.id
                                }
                            )
                        }
                    }
                }
                if (folderError != null) {
                    Text(folderError, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            } else {
                Text("Folder: $folderLabel", style = MaterialTheme.typography.bodySmall)
            }
            Text("$date  •  ${body.text.length} chars", style = MaterialTheme.typography.bodySmall)
            errorMessage?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (onDelete != null && !isNew) {
                TextButton(onClick = { showDeleteDialog = true }, enabled = !isSaving) { Text("Delete") }
            }
        }
        if (editable) {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val start = body.selection.start
                val end = body.selection.end
                TextButton(
                    onClick = { applyEdit(NoteTextEdit.wrap(body.text, start, end, "**")) },
                    enabled = !isSaving && body.composition == null,
                ) { Text("B") }
                TextButton(
                    onClick = { applyEdit(NoteTextEdit.wrap(body.text, start, end, "*")) },
                    enabled = !isSaving && body.composition == null,
                ) { Text("I") }
                TextButton(
                    onClick = { applyEdit(NoteTextEdit.prefixLines(body.text, start, end, "# ")) },
                    enabled = !isSaving && body.composition == null,
                ) { Text("H1") }
                TextButton(
                    onClick = { applyEdit(NoteTextEdit.prefixLines(body.text, start, end, "## ")) },
                    enabled = !isSaving && body.composition == null,
                ) { Text("H2") }
                TextButton(
                    onClick = { applyEdit(NoteTextEdit.prefixLines(body.text, start, end, "- ")) },
                    enabled = !isSaving && body.composition == null,
                ) { Text("List") }
                TextButton(
                    onClick = { applyEdit(NoteTextEdit.prefixLines(body.text, start, end, "> ")) },
                    enabled = !isSaving && body.composition == null,
                ) { Text("Quote") }
                TextButton(
                    onClick = { applyEdit(NoteTextEdit.prefixLines(body.text, start, end, "- [ ] ")) },
                    enabled = !isSaving && body.composition == null,
                ) { Text("Check") }
            }
        }
    }

    if (showDirtyDialog) {
        AlertDialog(
            onDismissRequest = { showDirtyDialog = false },
            title = { Text("Unsaved changes") },
            text = { Text("Save your changes before leaving?") },
            confirmButton = {
                TextButton(onClick = { showDirtyDialog = false; save() }, enabled = !isSaving && folderError == null) { Text("Save") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { showDirtyDialog = false }) { Text("Continue") }
                    TextButton(onClick = { showDirtyDialog = false; onDismiss() }, enabled = !isSaving) { Text("Discard") }
                }
            },
        )
    }
    if (showDeleteDialog && onDelete != null) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            title = { Text("Delete note?") },
            text = { Text("This cannot be undone.") },
            confirmButton = {
                TextButton(onClick = { showDeleteDialog = false; onDelete() }, enabled = !isSaving) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDialog = false }) { Text("Cancel") }
            },
        )
    }
}
