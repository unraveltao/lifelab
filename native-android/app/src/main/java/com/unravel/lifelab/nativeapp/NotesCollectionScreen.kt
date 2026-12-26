package com.unravel.lifelab.nativeapp

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private const val KEY_ALL = "all"
private const val KEY_UNCLASSIFIED = "unclassified"
private const val KEY_FAVORITES = "favorites"
private const val KEY_FOLDER_PREFIX = "folder:"

@Composable
internal fun NotesCollectionScreen(
    actions: LifecycleActions,
    dao: NoteDao,
    folderDao: NoteFolderDao,
    selectedKey: String,
    onSelectedKeyChange: (String) -> Unit,
    onOpen: (Note) -> Unit,
) {
    val records = lifecycleRows(dao, dao::observeByLifecycle)
    val notes = records.orEmpty()
    val foldersState = collectionRows(folderDao, folderDao::observeByLifecycle)
    val foldersLoaded = foldersState != null
    val folders = remember(foldersState) { foldersState.orEmpty().filter { it.lifecycle == LifecycleState.ACTIVE } }
    val destinations = remember(foldersState) {
        val trash = foldersState.orEmpty().filter { it.lifecycle == LifecycleState.TRASH }
        LifecycleDestinations(
            trash = trashCollections(trash.map { TrashCollection(it.lifecycleRef(), it.name) }),
            folders = CollectionLogic.eligibleFolders(folders),
        )
    }
    val scope = rememberCoroutineScope()

    var errorMessage by remember { mutableStateOf<String?>(null) }
    var isBusy by remember { mutableStateOf(false) }

    var showCreateDialog by remember { mutableStateOf(false) }
    var createName by remember { mutableStateOf("") }
    var createError by remember { mutableStateOf<String?>(null) }

    var renameTarget by remember { mutableStateOf<NoteFolder?>(null) }
    var renameName by remember { mutableStateOf("") }
    var renameError by remember { mutableStateOf<String?>(null) }

    val selectedFolder = if (selectedKey.startsWith(KEY_FOLDER_PREFIX)) {
        folders.firstOrNull { it.id == selectedKey.removePrefix(KEY_FOLDER_PREFIX) }
    } else {
        null
    }
    val effectiveKey = when {
        selectedKey == CollectionDrawerModel.ARCHIVE_KEY || selectedKey == CollectionDrawerModel.TRASH_KEY -> selectedKey
        selectedKey == KEY_ALL || selectedKey == KEY_UNCLASSIFIED || selectedKey == KEY_FAVORITES -> selectedKey
        selectedFolder != null -> selectedKey
        !foldersLoaded && selectedKey.startsWith(KEY_FOLDER_PREFIX) -> selectedKey
        else -> KEY_ALL
    }
    val isLoadingCollection = records == null || !foldersLoaded
    val showingTrash = effectiveKey == CollectionDrawerModel.TRASH_KEY
    val trashedCollections = if (showingTrash && !isLoadingCollection) destinations.trash.values.toList() else emptyList()

    LaunchedEffect(effectiveKey, selectedKey) {
        if (effectiveKey != selectedKey) {
            actions.clearSelection()
            onSelectedKeyChange(effectiveKey)
        }
    }

    val filter = when (effectiveKey) {
        KEY_ALL -> CollectionLogic.NoteFilter.ALL
        KEY_UNCLASSIFIED -> CollectionLogic.NoteFilter.UNCLASSIFIED
        KEY_FAVORITES -> CollectionLogic.NoteFilter.FAVORITES
        CollectionDrawerModel.ARCHIVE_KEY -> CollectionLogic.NoteFilter.ARCHIVE
        CollectionDrawerModel.TRASH_KEY -> CollectionLogic.NoteFilter.TRASH
        else -> CollectionLogic.NoteFilter.CUSTOM
    }
    val filteredNotes = remember(notes, effectiveKey, isLoadingCollection) {
        if (isLoadingCollection) emptyList() else CollectionLogic.filterNotes(notes, filter, selectedFolder?.id)
    }

    var expandedIds by remember { mutableStateOf(emptySet<String>()) }
    var drawerOpenRevision by remember { mutableStateOf(0) }

    LaunchedEffect(foldersState, effectiveKey, drawerOpenRevision) {
        if (foldersLoaded) {
            val revealed = CollectionDrawerModel.expandedNoteIds(folders, effectiveKey, expandedIds)
            if (revealed != expandedIds) expandedIds = revealed
        }
    }
    val model = remember(notes, foldersState, effectiveKey, expandedIds) {
        CollectionDrawerModel.notes(notes, foldersState.orEmpty(), effectiveKey, expandedIds)
    }

    fun folderFor(key: String): NoteFolder? {
        if (!key.startsWith(KEY_FOLDER_PREFIX)) return null
        val id = key.removePrefix(KEY_FOLDER_PREFIX)
        return folders.firstOrNull { it.id == id }
    }

    fun toggleStar(note: Note) {
        if (isBusy) return
        isBusy = true
        errorMessage = null
        scope.launch {
            try {
                check(dao.toggleStar(note.id, System.currentTimeMillis(), note.lifecycleRevision, note.writeRevision) == 1) { "Note is unavailable." }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                errorMessage = e.message ?: "Could not update note"
            } finally {
                isBusy = false
            }
        }
    }

    CollectionDrawer(
        title = "Notes",
        model = model,
        onToggleExpand = { key ->
            CollectionDrawerModel.folderIdFromKey(key)?.let { id ->
                val canExpand = NoteFolderTree.build(folders).rowFor(id)?.hasChildren == true
                if (canExpand) expandedIds = if (id in expandedIds) expandedIds - id else expandedIds + id
            }
        },
        onDrawerOpened = { drawerOpenRevision++ },
        selectedKey = effectiveKey,
        onSelect = { key ->
            actions.clearSelection()
            onSelectedKeyChange(key)
        },
        onCreate = {
            actions.clearSelection()
            createName = ""
            createError = null
            showCreateDialog = true
        },
        onRename = { key ->
            actions.clearSelection()
            val folder = folderFor(key)
            if (folder != null) {
                renameName = folder.name
                renameError = null
                renameTarget = folder
            }
        },
        onTrash = { key ->
            actions.clearSelection()
            folderFor(key)?.let { target ->
                val label = model.customEntries.find { it.key == key }?.label ?: target.name
                actions.preview(target.lifecycleRef(), label)
            }
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
        ) {
            errorMessage?.let { message ->
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = message,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { errorMessage = null }) {
                            Text("Dismiss")
                        }
                    }
                }
            }

            val visible = remember(filteredNotes, isLoadingCollection, actions.selection != null) {
                if (isLoadingCollection || actions.selection == null) null else filteredNotes.map { it.lifecycleRef() }
            }
            SelectionControls(actions, effectiveKey, visible, destinations)
            if (filteredNotes.isEmpty() && trashedCollections.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = when {
                            isLoadingCollection -> "Loading…"
                            showingTrash -> "Trash is empty."
                            effectiveKey == CollectionDrawerModel.ARCHIVE_KEY -> "Archive is empty."
                            effectiveKey == KEY_ALL -> "No notes yet."
                            effectiveKey == KEY_UNCLASSIFIED -> "Inbox is empty."
                            effectiveKey == KEY_FAVORITES -> "No favorite notes yet."
                            else -> "No notes in this collection."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    items(trashedCollections, key = { "collection:${it.ref.key.itemId}" }) {
                        TrashCollectionRow(it, actions, destinations)
                    }
                    items(filteredNotes, key = { it.id }) { note ->
                        LifecycleRecordRow(
                            ref = note.lifecycleRef(),
                            title = note.title.ifBlank { "(untitled)" },
                            filter = effectiveKey,
                            actions = actions,
                            destinations = destinations,
                            enabled = !isBusy,
                            onOpen = { onOpen(note) },
                            preview = { Text(note.body) },
                        ) { editable ->
                            NoteRow(note, editable, enabled = !isBusy && !actions.busy, onToggleStar = { toggleStar(note) })
                        }
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            title = { Text("New collection") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = createName,
                        onValueChange = {
                            createName = it
                            createError = null
                        },
                        label = { Text("Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    createError?.let { message ->
                        Text(
                            text = message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val name = createName.trim()
                        if (name.isBlank()) {
                            createError = "Name cannot be blank"
                        } else if (!foldersLoaded) {
                            createError = "Collections are still loading"
                        } else if (!isBusy) {
                            isBusy = true
                            createError = null
                            errorMessage = null
                            scope.launch {
                                try {
                                    folderDao.insert(
                                        NoteFolder(
                                            id = UUID.randomUUID().toString(),
                                            name = name,
                                            parentId = null,
                                        )
                                    )
                                    showCreateDialog = false
                                    createName = ""
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    createError = e.message ?: "Could not create collection"
                                } finally {
                                    isBusy = false
                                }
                            }
                        }
                    },
                    enabled = !isBusy,
                ) {
                    Text("Create")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateDialog = false }) {
                    Text("Cancel")
                }
            },
        )
    }

    renameTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Rename collection") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = renameName,
                        onValueChange = {
                            renameName = it
                            renameError = null
                        },
                        label = { Text("Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    renameError?.let { message ->
                        Text(
                            text = message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val name = renameName.trim()
                        if (name.isBlank()) {
                            renameError = "Name cannot be blank"
                        } else if (!isBusy) {
                            isBusy = true
                            renameError = null
                            errorMessage = null
                            scope.launch {
                                try {
                                    val current = folders.firstOrNull { it.id == target.id }
                                    if (current == null) {
                                        renameTarget = null
                                    } else {
                                        folderDao.update(target.copy(name = name))
                                        renameTarget = null
                                        renameName = ""
                                    }
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    renameError = e.message ?: "Could not rename collection"
                                } finally {
                                    isBusy = false
                                }
                            }
                        }
                    },
                    enabled = !isBusy,
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) {
                    Text("Cancel")
                }
            },
        )
    }
}

@Composable
private fun RowScope.NoteRow(
    note: Note,
    editable: Boolean,
    enabled: Boolean,
    onToggleStar: () -> Unit,
) {
    Column(modifier = Modifier.weight(1f).padding(start = 8.dp)) {
        Text(
            text = note.title.ifBlank { "(untitled)" },
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (note.body.isNotBlank()) {
            Text(
                text = note.body,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
    if (editable) TextButton(
        onClick = onToggleStar,
        enabled = enabled,
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
        modifier = Modifier.size(48.dp).semantics {
            contentDescription = if (note.starred) "Unstar note" else "Star note"
        },
    ) {
        FavoriteGlyph(starred = note.starred)
    }
}
