package com.unravel.lifelab.nativeapp

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

private const val KEY_ALL = "all"
private const val KEY_UNCLASSIFIED = "unclassified"
private const val KEY_FAVORITES = "favorites"
private const val KEY_FOLDER_PREFIX = "folder:"

@Composable
fun NotesCollectionScreen(
    dao: NoteDao,
    folderDao: NoteFolderDao,
    selectedKey: String,
    onSelectedKeyChange: (String) -> Unit,
    onOpen: (Note) -> Unit,
) {
    val notesFlow = remember(dao) { dao.observeAll() }
    val foldersFlow: Flow<List<NoteFolder>?> = remember(folderDao) {
        folderDao.observeAll().map<List<NoteFolder>, List<NoteFolder>?> { it }
    }
    val notes by notesFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val foldersState by foldersFlow.collectAsStateWithLifecycle(initialValue = null)
    val foldersLoaded = foldersState != null
    val folders = foldersState.orEmpty()
    val scope = rememberCoroutineScope()

    var errorMessage by remember { mutableStateOf<String?>(null) }
    var isBusy by remember { mutableStateOf(false) }

    var showCreateDialog by remember { mutableStateOf(false) }
    var createName by remember { mutableStateOf("") }
    var createError by remember { mutableStateOf<String?>(null) }

    var renameTarget by remember { mutableStateOf<NoteFolder?>(null) }
    var renameName by remember { mutableStateOf("") }
    var renameError by remember { mutableStateOf<String?>(null) }

    var deleteTarget by remember { mutableStateOf<NoteFolder?>(null) }

    val visibleFolders = folders.filter { it.name.isNotBlank() }
    val selectedFolder = if (selectedKey.startsWith(KEY_FOLDER_PREFIX)) {
        folders.firstOrNull { it.id == selectedKey.removePrefix(KEY_FOLDER_PREFIX) }
    } else {
        null
    }
    val effectiveKey = when {
        selectedKey == KEY_ALL || selectedKey == KEY_UNCLASSIFIED || selectedKey == KEY_FAVORITES -> selectedKey
        selectedFolder != null -> selectedKey
        !foldersLoaded && selectedKey.startsWith(KEY_FOLDER_PREFIX) -> selectedKey
        else -> KEY_ALL
    }
    val isLoadingCollection = !foldersLoaded && effectiveKey.startsWith(KEY_FOLDER_PREFIX)

    LaunchedEffect(effectiveKey, selectedKey) {
        if (effectiveKey != selectedKey) onSelectedKeyChange(effectiveKey)
    }

    val filteredNotes = when {
        isLoadingCollection -> emptyList()
        effectiveKey == KEY_ALL -> CollectionLogic.filterNotes(notes, CollectionLogic.NoteFilter.ALL)
        effectiveKey == KEY_UNCLASSIFIED -> CollectionLogic.filterNotes(notes, CollectionLogic.NoteFilter.UNCLASSIFIED)
        effectiveKey == KEY_FAVORITES -> CollectionLogic.filterNotes(notes, CollectionLogic.NoteFilter.FAVORITES)
        else -> selectedFolder?.let {
            CollectionLogic.filterNotes(notes, CollectionLogic.NoteFilter.CUSTOM, it.id)
        } ?: emptyList()
    }

    val entries = buildList {
        add(
            CollectionDrawerEntry(
                key = KEY_ALL,
                label = "All notes",
                count = CollectionLogic.filterNotes(notes, CollectionLogic.NoteFilter.ALL).size,
            )
        )
        add(
            CollectionDrawerEntry(
                key = KEY_UNCLASSIFIED,
                label = "Unclassified",
                count = CollectionLogic.filterNotes(notes, CollectionLogic.NoteFilter.UNCLASSIFIED).size,
            )
        )
        add(
            CollectionDrawerEntry(
                key = KEY_FAVORITES,
                label = "Favorites",
                count = CollectionLogic.filterNotes(notes, CollectionLogic.NoteFilter.FAVORITES).size,
            )
        )
        visibleFolders.forEach { folder ->
            add(
                CollectionDrawerEntry(
                    key = KEY_FOLDER_PREFIX + folder.id,
                    label = folder.name.trim(),
                    count = CollectionLogic.filterNotes(
                        notes,
                        CollectionLogic.NoteFilter.CUSTOM,
                        folder.id,
                    ).size,
                    custom = true,
                )
            )
        }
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
                dao.update(
                    note.copy(
                        starred = !note.starred,
                        updatedAt = System.currentTimeMillis(),
                    )
                )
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
        entries = entries,
        selectedKey = effectiveKey,
        onSelect = { key -> onSelectedKeyChange(key) },
        onCreate = {
            createName = ""
            createError = null
            showCreateDialog = true
        },
        onRename = { key ->
            val folder = folderFor(key)
            if (folder != null) {
                renameName = folder.name
                renameError = null
                renameTarget = folder
            }
        },
        onDelete = { key ->
            val folder = folderFor(key)
            if (folder != null) {
                val hasChildren = folders.any { it.parentId == folder.id }
                if (hasChildren) {
                    errorMessage = "Cannot delete \"${folder.name}\": it has subfolders. Delete or move them first."
                } else {
                    errorMessage = null
                    deleteTarget = folder
                }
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

            if (filteredNotes.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = when {
                            isLoadingCollection -> "Loading…"
                            effectiveKey == KEY_ALL -> "No notes yet."
                            effectiveKey == KEY_UNCLASSIFIED -> "No unclassified notes."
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
                    items(filteredNotes, key = { it.id }) { note ->
                        NoteRow(
                            note = note,
                            onOpen = { onOpen(note) },
                            onToggleStar = { toggleStar(note) },
                        )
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
                                        folderDao.update(current.copy(name = name))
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

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Delete collection") },
            text = {
                Text(
                    "Delete \"${target.name}\"? Notes in this collection are preserved and become unclassified. No notes will be deleted."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (!isBusy) {
                            val current = folders.firstOrNull { it.id == target.id }
                            if (current == null) {
                                deleteTarget = null
                            } else if (folders.any { it.parentId == current.id }) {
                                deleteTarget = null
                                errorMessage = "Cannot delete \"${current.name}\": it has subfolders. Delete or move them first."
                            } else {
                                isBusy = true
                                errorMessage = null
                                scope.launch {
                                    try {
                                        folderDao.delete(current)
                                        deleteTarget = null
                                        if (effectiveKey == KEY_FOLDER_PREFIX + current.id) {
                                            onSelectedKeyChange(KEY_ALL)
                                        }
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (e: Exception) {
                                        deleteTarget = null
                                        errorMessage = e.message ?: "Could not delete collection"
                                    } finally {
                                        isBusy = false
                                    }
                                }
                            }
                        }
                    },
                    enabled = !isBusy,
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) {
                    Text("Cancel")
                }
            },
        )
    }
}

@Composable
private fun NoteRow(
    note: Note,
    onOpen: () -> Unit,
    onToggleStar: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surface)
            .clickable(onClick = onOpen)
            .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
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
        TextButton(
            onClick = onToggleStar,
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
            modifier = Modifier.semantics {
                contentDescription = if (note.starred) "Unstar note" else "Star note"
            },
        ) {
            Text(if (note.starred) "★" else "☆")
        }
    }
}
