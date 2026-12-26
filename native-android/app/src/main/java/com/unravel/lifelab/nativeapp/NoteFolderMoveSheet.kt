package com.unravel.lifelab.nativeapp

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val SAFE_MOVE_ERROR = "Couldn't complete the move. Try again."
private const val SAFE_CREATE_ERROR = "Couldn't create the folder. Try again."
private val NoteMoveRowShape = RoundedCornerShape(12.dp)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NoteFolderMoveSheet(
    currentId: String?,
    currentLabel: String,
    tree: NoteFolderTree?,
    isMoving: Boolean,
    errorMessage: String?,
    onCancel: () -> Unit,
    onMove: (String?) -> Unit,
    onCreateFolder: suspend (name: String, parentId: String?) -> NoteFolderCreateResult,
    mixedParents: Boolean = false,
) {
    val scope = rememberCoroutineScope()
    var isCreating by remember { mutableStateOf(false) }
    val busy = isMoving || isCreating
    val latestBusy by rememberUpdatedState(busy)
    val latestOnCancel by rememberUpdatedState(onCancel)
    val latestOnMove by rememberUpdatedState(onMove)
    val latestOnCreateFolder by rememberUpdatedState(onCreateFolder)
    val latestTree by rememberUpdatedState(tree)

    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { !latestBusy },
    )

    var picked by rememberSaveable(currentId, mixedParents) { mutableStateOf(!mixedParents) }
    var selectedId by rememberSaveable(currentId, mixedParents) { mutableStateOf(currentId) }
    var expandedIds by remember(currentId) { mutableStateOf(emptySet<String>()) }
    var expansionInitialized by remember(currentId) { mutableStateOf(false) }

    var createDialogOpen by rememberSaveable(currentId) { mutableStateOf(false) }
    var createParentId by rememberSaveable(currentId) { mutableStateOf<String?>(null) }
    var createParentPath by rememberSaveable(currentId) { mutableStateOf<String?>(null) }
    var createError by remember { mutableStateOf<String?>(null) }
    var pendingCreatedId by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(tree, currentId, expansionInitialized) {
        if (!expansionInitialized && tree != null) {
            expandedIds = tree.initialExpandedIds(currentId) + tree.initialExpandedIds(selectedId)
            expansionInitialized = true
        }
    }

    LaunchedEffect(tree, pendingCreatedId) {
        val id = pendingCreatedId
        if (id != null && tree?.rowFor(id) != null) {
            expandedIds = expandedIds + tree.initialExpandedIds(id)
            pendingCreatedId = null
        }
    }
    LaunchedEffect(pendingCreatedId) {
        val id = pendingCreatedId ?: return@LaunchedEffect
        delay(2500)
        if (pendingCreatedId == id && latestTree?.rowFor(id) == null) {
            pendingCreatedId = null
        }
    }

    val safeCurrentLabel = currentLabel.trim().ifEmpty { "this folder" }
    val safeError = errorMessage?.trim()?.ifEmpty { SAFE_MOVE_ERROR }
    val canConfirm = picked && NoteFolderMoveUi.canConfirm(currentId, selectedId, tree, busy, mixedParents)
    val showMissing = NoteFolderMoveUi.shouldShowMissing(tree, selectedId, pendingCreatedId)
    val showPending = NoteFolderMoveUi.shouldShowPending(tree, pendingCreatedId)
    val visibleRows = remember(tree, expandedIds) {
        tree?.visibleRows(expandedIds).orEmpty()
    }
    val duplicateLabels = remember(tree) {
        tree?.allRows.orEmpty()
            .groupingBy { NoteFolderMoveUi.displayLabel(it.label) }
            .eachCount()
            .filterValues { it > 1 }
            .keys
    }

    ModalBottomSheet(
        onDismissRequest = { if (!latestBusy) latestOnCancel() },
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 8.dp, end = 8.dp, bottom = 12.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = { if (!busy) latestOnCancel() },
                    enabled = !busy,
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.ArrowBack,
                        contentDescription = "Cancel move",
                    )
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 4.dp),
                ) {
                    Text(
                        text = "Move to folder",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "Currently in $safeCurrentLabel",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(
                    onClick = { if (canConfirm) latestOnMove(selectedId) },
                    enabled = canConfirm,
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Send,
                        contentDescription = "Move to selected folder",
                    )
                }
            }

            if (isMoving) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Moving…",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (safeError != null) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                    shape = NoteMoveRowShape,
                    color = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                ) {
                    Text(
                        text = safeError,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (showMissing) {
                Text(
                    text = "The selected destination is no longer available.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                )
            } else if (showPending) {
                Text(
                    text = "Waiting for the new folder…",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                )
            }

            if (tree == null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 72.dp)
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = "Loading destinations…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                        .selectableGroup(),
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
                ) {
                    item(key = NoteFolderMoveUi.keyFor(null)) {
                        NoteFolderDestinationRow(
                            label = NoteFolderMoveUi.ROOT_LABEL,
                            path = null,
                            depth = 0,
                            hasChildren = false,
                            expanded = false,
                            fallback = false,
                            isSelected = picked && selectedId == null,
                            enabled = !busy,
                            description = "Inbox, root destination",
                            onSelect = { if (!busy) { picked = true; selectedId = null; pendingCreatedId = null } },
                            onToggle = null,
                        )
                    }
                    items(
                        items = visibleRows,
                        key = { row -> NoteFolderMoveUi.keyFor(row.id) },
                    ) { row ->
                        val displayLabel = NoteFolderMoveUi.displayLabel(row.label)
                        val displayPath = NoteFolderMoveUi.displayPath(row)
                        val showPath = displayLabel == NoteFolderMoveUi.ROOT_LABEL || duplicateLabels.contains(displayLabel)
                        val expanded = expandedIds.contains(row.id)
                        NoteFolderDestinationRow(
                            label = displayLabel,
                            path = if (showPath) displayPath else null,
                            depth = row.depth,
                            hasChildren = row.hasChildren,
                            expanded = expanded,
                            fallback = row.fallback && row.parentId == null,
                            isSelected = selectedId == row.id,
                            enabled = !busy,
                            description = NoteFolderMoveUi.rowContentDescription(row, currentId),
                            onSelect = { if (!busy) { picked = true; selectedId = row.id; pendingCreatedId = null } },
                            onToggle = if (row.hasChildren) {
                                {
                                    if (!busy) {
                                        expandedIds = if (expanded) {
                                            expandedIds - row.id
                                        } else {
                                            expandedIds + row.id
                                        }
                                    }
                                }
                            } else null,
                        )
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(
                    onClick = {
                        if (!busy && pendingCreatedId == null && NoteFolderMoveUi.isEligibleDestination(tree, selectedId)) {
                            val selectedRow = tree?.rowFor(selectedId)
                            createParentId = selectedRow?.id
                            createParentPath = selectedRow?.let { NoteFolderMoveUi.displayPath(it) }
                            createError = null
                            createDialogOpen = true
                        }
                    },
                    enabled = !busy && pendingCreatedId == null && NoteFolderMoveUi.isEligibleDestination(tree, selectedId),
                ) {
                    Text("New folder")
                }
            }
        }
    }

    if (createDialogOpen) {
        NoteFolderCreateDialog(
            initialParentId = createParentId,
            initialParentPath = createParentPath,
            busy = isCreating,
            errorMessage = createError,
            onCancel = {
                if (!isCreating) {
                    createDialogOpen = false
                    createError = null
                }
            },
            onConfirm = create@{ name, parentId ->
                if (isCreating) return@create
                val trimmed = name.trim()
                if (trimmed.isEmpty()) {
                    createError = "Enter a folder name."
                    return@create
                }
                isCreating = true
                createError = null
                scope.launch {
                    try {
                        when (val result = latestOnCreateFolder(trimmed, parentId)) {
                            is NoteFolderCreateResult.Created -> {
                                picked = true
                                selectedId = result.folder.id
                                val parent = result.folder.parentId
                                if (parent != null) expandedIds = expandedIds + parent
                                pendingCreatedId = result.folder.id
                                createDialogOpen = false
                                createError = null
                            }
                            NoteFolderCreateResult.BlankName -> {
                                createError = "Enter a folder name."
                            }
                            NoteFolderCreateResult.InvalidParent -> {
                                createError = "That parent folder is no longer available. Choose another parent."
                            }
                            NoteFolderCreateResult.Failed -> {
                                createError = SAFE_CREATE_ERROR
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        createError = SAFE_CREATE_ERROR
                    } finally {
                        isCreating = false
                    }
                }
            },
        )
    }
}

@Composable
private fun NoteFolderDestinationRow(
    label: String,
    path: String?,
    depth: Int,
    hasChildren: Boolean,
    expanded: Boolean,
    fallback: Boolean,
    isSelected: Boolean,
    enabled: Boolean,
    description: String,
    onSelect: () -> Unit,
    onToggle: (() -> Unit)?,
) {
    val onSurface = MaterialTheme.colorScheme.onSurface
    val onSurfaceVariant = MaterialTheme.colorScheme.onSurfaceVariant
    val selectedBackground = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
    val textColor = if (enabled) onSurface else onSurface.copy(alpha = 0.38f)
    val iconTint = if (enabled) onSurfaceVariant else onSurfaceVariant.copy(alpha = 0.38f)
    val leafTint = onSurfaceVariant.copy(alpha = if (enabled) 0.32f else 0.18f)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Spacer(modifier = Modifier.width(NoteFolderMoveUi.indentationDp(depth).dp))
        if (hasChildren && onToggle != null) {
            IconButton(
                onClick = onToggle,
                enabled = enabled,
                modifier = Modifier.size(48.dp).semantics {
                    contentDescription = if (expanded) "Collapse $label" else "Expand $label"
                },
            ) {
                DisclosureChevron(expanded = expanded, tint = iconTint)
            }
        } else {
            Box(
                modifier = Modifier.size(48.dp),
                contentAlignment = Alignment.Center,
            ) {
                DisclosureChevron(expanded = false, tint = leafTint)
            }
        }
        Row(
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .clip(NoteMoveRowShape)
                .selectable(
                    selected = isSelected,
                    enabled = enabled,
                    role = Role.RadioButton,
                    onClick = onSelect,
                )
                .semantics(mergeDescendants = true) {
                    contentDescription = description
                }
                .background(if (isSelected) selectedBackground else Color.Transparent)
                .padding(end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioButton(
                selected = isSelected,
                onClick = null,
                enabled = enabled,
            )
            Spacer(modifier = Modifier.width(8.dp))
            FolderLineIcon(
                modifier = Modifier.size(20.dp),
                tint = iconTint,
            )
            Spacer(modifier = Modifier.width(8.dp))
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(vertical = 4.dp),
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyLarge,
                    color = textColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (path != null) {
                    Text(
                        text = path,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (enabled) onSurfaceVariant else onSurfaceVariant.copy(alpha = 0.38f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (fallback) {
                    Text(
                        text = "Fallback root",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.tertiary,
                    )
                }
            }
        }
    }
}

@Composable
private fun DisclosureChevron(
    expanded: Boolean,
    tint: Color,
) {
    Canvas(modifier = Modifier.size(20.dp)) {
        val stroke = Stroke(
            width = 2.dp.toPx(),
            cap = StrokeCap.Round,
            join = StrokeJoin.Round,
        )
        val path = Path()
        if (expanded) {
            path.moveTo(size.width * 0.24f, size.height * 0.38f)
            path.lineTo(size.width * 0.50f, size.height * 0.68f)
            path.lineTo(size.width * 0.76f, size.height * 0.38f)
        } else {
            path.moveTo(size.width * 0.36f, size.height * 0.24f)
            path.lineTo(size.width * 0.68f, size.height * 0.50f)
            path.lineTo(size.width * 0.36f, size.height * 0.76f)
        }
        drawPath(path = path, color = tint, style = stroke)
    }
}

@Composable
private fun FolderLineIcon(
    modifier: Modifier,
    tint: Color,
) {
    Canvas(modifier = modifier) {
        val stroke = Stroke(
            width = 1.6.dp.toPx(),
            cap = StrokeCap.Round,
            join = StrokeJoin.Round,
        )
        val path = Path().apply {
            moveTo(size.width * 0.08f, size.height * 0.32f)
            lineTo(size.width * 0.14f, size.height * 0.22f)
            lineTo(size.width * 0.38f, size.height * 0.22f)
            lineTo(size.width * 0.48f, size.height * 0.34f)
            lineTo(size.width * 0.92f, size.height * 0.34f)
            lineTo(size.width * 0.92f, size.height * 0.80f)
            lineTo(size.width * 0.08f, size.height * 0.80f)
            close()
        }
        drawPath(path = path, color = tint, style = stroke)
    }
}

@Composable
private fun NoteFolderCreateDialog(
    initialParentId: String?,
    initialParentPath: String?,
    busy: Boolean,
    errorMessage: String?,
    onCancel: () -> Unit,
    onConfirm: (String, String?) -> Unit,
) {
    var name by rememberSaveable { mutableStateOf("") }
    var createAtRoot by rememberSaveable { mutableStateOf(initialParentId == null) }
    val safeError = errorMessage?.trim()?.ifEmpty { SAFE_CREATE_ERROR }
    val trimmed = name.trim()
    val parentId = if (initialParentId == null || createAtRoot) null else initialParentId
    val parentContext = when {
        initialParentId == null || createAtRoot -> "Create at root (Inbox)"
        else -> "Inside ${initialParentPath ?: initialParentId}"
    }
    val canCreate = !busy && trimmed.isNotEmpty()

    AlertDialog(
        onDismissRequest = { if (!busy) onCancel() },
        title = { Text("New folder") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Parent: $parentContext",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (initialParentId != null) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectableGroup(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clip(NoteMoveRowShape)
                                .selectable(
                                    selected = !createAtRoot,
                                    enabled = !busy,
                                    role = Role.RadioButton,
                                    onClick = { if (!busy) createAtRoot = false },
                                ),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = !createAtRoot,
                                onClick = null,
                                enabled = !busy,
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Inside selected folder")
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clip(NoteMoveRowShape)
                                .selectable(
                                    selected = createAtRoot,
                                    enabled = !busy,
                                    role = Role.RadioButton,
                                    onClick = { if (!busy) createAtRoot = true },
                                ),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = createAtRoot,
                                onClick = null,
                                enabled = !busy,
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Create at root (Inbox)")
                        }
                    }
                }
                OutlinedTextField(
                    value = name,
                    onValueChange = { if (!busy) name = it },
                    enabled = !busy,
                    label = { Text("Folder name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (busy) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Creating folder…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (safeError != null) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = NoteMoveRowShape,
                        color = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    ) {
                        Text(
                            text = safeError,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { if (canCreate) onConfirm(trimmed, parentId) },
                enabled = canCreate,
            ) {
                Text("Create")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onCancel,
                enabled = !busy,
            ) {
                Text("Cancel")
            }
        },
    )
}
