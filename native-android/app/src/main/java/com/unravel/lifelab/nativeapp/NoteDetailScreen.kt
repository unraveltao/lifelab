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
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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

/** The caller can retain a draft in memory without putting a large note in the saved-state Bundle. */
class NoteDetailDraft(initial: Note) {
    internal val title = mutableStateOf(TextFieldValue(initial.title))
    internal val body = mutableStateOf(TextFieldValue(initial.body))
    internal val starred = mutableStateOf(initial.starred)
    internal val folder = mutableStateOf(initial.folderId)
    internal val history = NoteEditHistory(NoteEditResult(initial.body, 0, 0))
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun NoteDetailScreen(
    initial: Note,
    folders: List<NoteFolder>?,
    errorMessage: String?,
    isSaving: Boolean,
    onDismiss: () -> Unit,
    onSave: (Note) -> Unit,
    onLifecycle: ((LifecycleAction) -> Unit)?,
    onRequestMove: (() -> Unit)? = null,
    relatedRecords: (@Composable (canOpen: Boolean) -> Unit)? = null,
    retainedDraft: NoteDetailDraft? = null,
) {
    val isNew = initial.id == 0L
    val draft = retainedDraft ?: remember { NoteDetailDraft(initial) }
    var title by draft.title
    var body by draft.body
    var starred by draft.starred
    var selectedFolderId by draft.folder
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
    var pendingAction by remember { mutableStateOf<LifecycleAction?>(null) }
    var showMoveDirtyDialog by remember { mutableStateOf(false) }
    val history = draft.history
    var canUndo by remember { mutableStateOf(history.canUndo) }
    var canRedo by remember { mutableStateOf(history.canRedo) }
    val refreshHistoryFlags = {
        canUndo = history.canUndo
        canRedo = history.canRedo
    }

    val dirty = title.text != initial.title || body.text != initial.body || starred != initial.starred ||
        selectedFolderId != initial.folderId
    val editable = isNew || editing
    val folderTree = remember(folders) { folders?.let { NoteFolderTree.build(it) } }
    val selectedFolder = folderTree?.rowFor(selectedFolderId)
    val folderError = when {
        !isNew -> null
        selectedFolderId == null -> null
        folders == null -> "Folders are still loading"
        selectedFolder == null -> "Selected folder is unavailable. Choose another folder or Inbox."
        else -> null
    }
    val folderLabel = when {
        selectedFolderId == null -> "Inbox"
        selectedFolder != null -> NoteFolderMoveUi.displayPath(selectedFolder)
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
    val requestMove = {
        if (!isSaving && onRequestMove != null) {
            if (dirty) showMoveDirtyDialog = true else onRequestMove()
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
            IconButton(onClick = handleBack, enabled = !isSaving) {
                Icon(Icons.Default.ArrowBack, contentDescription = "Back")
            }
            Spacer(Modifier.weight(1f))
            IconButton(
                modifier = Modifier.semantics { contentDescription = if (starred) "Unstar" else "Star" },
                onClick = { starred = !starred },
                enabled = !isSaving,
            ) { FavoriteGlyph(starred = starred) }
            if (!isNew && (!editing || onLifecycle != null)) {
                val menuExpanded = remember { mutableStateOf(false) }
                Box {
                    IconButton(onClick = { menuExpanded.value = true }, enabled = !isSaving) {
                        Icon(Icons.Default.MoreVert, contentDescription = "More")
                    }
                    DropdownMenu(
                        expanded = menuExpanded.value,
                        onDismissRequest = { menuExpanded.value = false },
                    ) {
                        if (!editing) {
                            DropdownMenuItem(
                                text = { Text("Edit") },
                                enabled = !isSaving,
                                onClick = {
                                    menuExpanded.value = false
                                    pendingFocus = NoteFocusTarget.Body
                                    pendingFocusShowsKeyboard = true
                                    editing = true
                                },
                            )
                        }
                        if (onLifecycle != null) {
                            EditorLifecycleMenu { action ->
                                menuExpanded.value = false
                                pendingAction = action
                            }
                        }
                    }
                }
            }
            IconButton(
                onClick = { if (dirty) save() else onDismiss() },
                enabled = !isSaving && (!dirty || folderError == null),
            ) {
                Icon(Icons.Default.Check, contentDescription = if (isSaving) "Saving" else "Done")
            }
        }
        Column(
            modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(6.dp),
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
            } else {
                Box(modifier = Modifier.fillMaxWidth()) {
                    if (title.text.isEmpty() && title.composition == null) {
                        Text(
                            text = "Untitled",
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    androidx.compose.foundation.text.BasicTextField(
                        value = title,
                        onValueChange = { title = it },
                        enabled = !isSaving,
                        textStyle = MaterialTheme.typography.headlineSmall.copy(
                            color = MaterialTheme.colorScheme.onSurface,
                        ),
                        cursorBrush = androidx.compose.ui.graphics.SolidColor(MaterialTheme.colorScheme.primary),
                        modifier = Modifier.fillMaxWidth().focusRequester(titleFocusRequester),
                    )
                }
            }
            val visibleBodyCount = remember(body.text) {
                NoteBodyVisibleCount.count(body.text, AndroidNoteGraphemeBoundaryProvider)
            }
            val updatedLabel = if (isNew) {
                "Unsaved"
            } else {
                SimpleDateFormat("MMM d, yyyy · HH:mm", Locale.ENGLISH).format(Date(initial.updatedAt))
            }
            val countUnit = if (visibleBodyCount == 1) "char" else "chars"
            Text(
                text = "$updatedLabel · $visibleBodyCount $countUnit",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.fillMaxWidth(),
            )
            if (isNew) {
                Box {
                    TextButton(
                        onClick = { folderMenuExpanded = true },
                        enabled = !isSaving && folders != null,
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 0.dp, end = 8.dp),
                    ) { Text("Folder: $folderLabel", style = MaterialTheme.typography.bodySmall) }
                    DropdownMenu(
                        expanded = folderMenuExpanded,
                        onDismissRequest = { folderMenuExpanded = false },
                    ) {
                        DropdownMenuItem(
                            text = { Text("Inbox") },
                            enabled = !isSaving,
                            onClick = {
                                folderMenuExpanded = false
                                selectedFolderId = null
                            }
                        )
                        folderTree?.allRows?.forEach { folder ->
                            DropdownMenuItem(
                                text = { Text(NoteFolderMoveUi.displayPath(folder)) },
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
                TextButton(
                    onClick = requestMove,
                    enabled = !isSaving && onRequestMove != null && folders != null,
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 0.dp, end = 8.dp),
                ) {
                    Text("Folder: $folderLabel", style = MaterialTheme.typography.bodySmall)
                }
            }
            androidx.compose.material3.HorizontalDivider()
            if (!editable) {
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
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .padding(vertical = 8.dp),
                ) {
                    if (body.text.isEmpty() && body.composition == null) {
                        Text(
                            text = "Write something...",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    androidx.compose.foundation.text.BasicTextField(
                        value = body,
                        onValueChange = { value ->
                            body = value
                            history.commit(
                                NoteEditResult(value.text, value.selection.start, value.selection.end),
                                composing = value.composition != null,
                            )
                            refreshHistoryFlags()
                        },
                        enabled = !isSaving,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(
                            color = MaterialTheme.colorScheme.onSurface,
                        ),
                        cursorBrush = androidx.compose.ui.graphics.SolidColor(MaterialTheme.colorScheme.primary),
                        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp).focusRequester(bodyFocusRequester),
                    )
                }
            }
            relatedRecords?.invoke(!dirty && !isSaving)
            errorMessage?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
        if (editable) {
            androidx.compose.material3.Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = androidx.compose.foundation.shape.RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surface,
                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                tonalElevation = 0.dp,
                shadowElevation = 1.dp,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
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
                    val start = body.selection.start
                    val end = body.selection.end
                    val target = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                    TextButton(
                        modifier = target,
                        onClick = { applyEdit(NoteTextEdit.wrap(body.text, start, end, "**")) },
                        enabled = !isSaving && body.composition == null,
                    ) { Text("B") }
                    TextButton(
                        modifier = target,
                        onClick = { applyEdit(NoteTextEdit.wrap(body.text, start, end, "*")) },
                        enabled = !isSaving && body.composition == null,
                    ) { Text("I") }
                    TextButton(
                        modifier = target,
                        onClick = { applyEdit(NoteTextEdit.prefixLines(body.text, start, end, "# ")) },
                        enabled = !isSaving && body.composition == null,
                    ) { Text("H1") }
                    TextButton(
                        modifier = target,
                        onClick = { applyEdit(NoteTextEdit.prefixLines(body.text, start, end, "## ")) },
                        enabled = !isSaving && body.composition == null,
                    ) { Text("H2") }
                    TextButton(
                        modifier = target,
                        onClick = { applyEdit(NoteTextEdit.prefixLines(body.text, start, end, "- ")) },
                        enabled = !isSaving && body.composition == null,
                    ) { Text("List") }
                    TextButton(
                        modifier = target,
                        onClick = { applyEdit(NoteTextEdit.prefixLines(body.text, start, end, "> ")) },
                        enabled = !isSaving && body.composition == null,
                    ) { Text("Quote") }
                    TextButton(
                        modifier = target,
                        onClick = { applyEdit(NoteTextEdit.prefixLines(body.text, start, end, "- [ ] ")) },
                        enabled = !isSaving && body.composition == null,
                    ) { Text("Check") }
                }
            }
        }
    }

    if (showMoveDirtyDialog) {
        AlertDialog(
            onDismissRequest = { showMoveDirtyDialog = false },
            title = { Text("Save before moving?") },
            text = { Text("Save this note, then reopen it to move. Your edits will not be discarded.") },
            confirmButton = {
                TextButton(onClick = { showMoveDirtyDialog = false; save() }, enabled = !isSaving) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showMoveDirtyDialog = false }) { Text("Continue editing") } }
        )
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
    pendingAction?.let { action ->
        if (onLifecycle != null) {
            EditorLifecycleDialog(
                action, dirty, isSaving,
                onCancel = { pendingAction = null },
                onSave = save,
                onLifecycle = onLifecycle,
            )
        }
    }
}
