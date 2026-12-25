package com.unravel.lifelab.nativeapp

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

private const val TASK_KEY_ALL = "all"
private const val TASK_KEY_STARRED = "starred"
private const val TASK_KEY_TODAY = "today"
private const val TASK_KEY_INBOX = "inbox"
private const val TASK_KEY_LIST_PREFIX = "list:"

@Composable
fun TasksCollectionScreen(
    dao: TaskDao,
    subtaskDao: SubtaskDao,
    listDao: TaskListDao,
    selectedKey: String,
    onSelectedKeyChange: (String) -> Unit,
    onOpen: (Task) -> Unit,
) {
    val tasksFlow = remember(dao) { dao.observeAll() }
    val listsFlow: Flow<List<TaskList>?> = remember(listDao) {
        listDao.observeAll().map<List<TaskList>, List<TaskList>?> { it }
    }
    val subtasksFlow = remember(subtaskDao) { subtaskDao.observeAll() }
    val tasks by tasksFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val listsState by listsFlow.collectAsStateWithLifecycle(initialValue = null)
    val subtasks by subtasksFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val listsLoaded = listsState != null
    val lists = listsState.orEmpty()
    val today = remember { LocalDate.now().toString() }
    val scope = rememberCoroutineScope()

    var errorMessage by remember { mutableStateOf<String?>(null) }
    var isBusy by remember { mutableStateOf(false) }
    var updatingTaskIds by remember { mutableStateOf(emptySet<Long>()) }

    var showCreateDialog by remember { mutableStateOf(false) }
    var createName by remember { mutableStateOf("") }
    var createError by remember { mutableStateOf<String?>(null) }

    var renameTarget by remember { mutableStateOf<TaskList?>(null) }
    var renameName by remember { mutableStateOf("") }
    var renameError by remember { mutableStateOf<String?>(null) }

    var deleteTarget by remember { mutableStateOf<TaskList?>(null) }

    val visibleLists = lists.filter { it.name.isNotBlank() }
    val selectedList = if (selectedKey.startsWith(TASK_KEY_LIST_PREFIX)) {
        lists.firstOrNull { it.id == selectedKey.removePrefix(TASK_KEY_LIST_PREFIX) }
    } else {
        null
    }
    val effectiveKey = when {
        selectedKey == TASK_KEY_ALL ||
            selectedKey == TASK_KEY_STARRED ||
            selectedKey == TASK_KEY_TODAY ||
            selectedKey == TASK_KEY_INBOX -> selectedKey

        selectedList != null -> selectedKey
        !listsLoaded && selectedKey.startsWith(TASK_KEY_LIST_PREFIX) -> selectedKey
        else -> TASK_KEY_ALL
    }
    val isLoadingCollection = !listsLoaded && effectiveKey.startsWith(TASK_KEY_LIST_PREFIX)

    LaunchedEffect(effectiveKey, selectedKey) {
        if (effectiveKey != selectedKey) onSelectedKeyChange(effectiveKey)
    }

    val filteredTasks = when {
        isLoadingCollection -> emptyList()
        effectiveKey == TASK_KEY_ALL -> CollectionLogic.filterTasks(
            tasks,
            CollectionLogic.TaskFilter.ALL,
            today,
        )

        effectiveKey == TASK_KEY_STARRED -> CollectionLogic.filterTasks(
            tasks,
            CollectionLogic.TaskFilter.STARRED,
            today,
        )

        effectiveKey == TASK_KEY_TODAY -> CollectionLogic.filterTasks(
            tasks,
            CollectionLogic.TaskFilter.TODAY,
            today,
        )

        effectiveKey == TASK_KEY_INBOX -> CollectionLogic.filterTasks(
            tasks,
            CollectionLogic.TaskFilter.INBOX,
            today,
        )

        else -> selectedList?.let {
            CollectionLogic.filterTasks(
                tasks,
                CollectionLogic.TaskFilter.CUSTOM,
                today,
                it.id,
            )
        } ?: emptyList()
    }

    val taskSections = CollectionLogic.partitionTasksByCompletion(filteredTasks)

    val subtaskCounts = remember(subtasks) {
        subtasks.groupBy { it.taskId }.mapValues { (_, items) ->
            items.count { it.done } to items.size
        }
    }

    val entries = buildList {
        add(
            CollectionDrawerEntry(
                key = TASK_KEY_ALL,
                label = "All tasks",
                count = CollectionLogic.filterTasks(tasks, CollectionLogic.TaskFilter.ALL, today).size,
            )
        )
        add(
            CollectionDrawerEntry(
                key = TASK_KEY_STARRED,
                label = "Starred",
                count = CollectionLogic.filterTasks(tasks, CollectionLogic.TaskFilter.STARRED, today).size,
            )
        )
        add(
            CollectionDrawerEntry(
                key = TASK_KEY_TODAY,
                label = "Today",
                count = CollectionLogic.filterTasks(tasks, CollectionLogic.TaskFilter.TODAY, today).size,
            )
        )
        add(
            CollectionDrawerEntry(
                key = TASK_KEY_INBOX,
                label = "Inbox",
                count = CollectionLogic.filterTasks(tasks, CollectionLogic.TaskFilter.INBOX, today).size,
            )
        )
        visibleLists.forEach { list ->
            add(
                CollectionDrawerEntry(
                    key = TASK_KEY_LIST_PREFIX + list.id,
                    label = list.name.trim(),
                    count = CollectionLogic.filterTasks(
                        tasks,
                        CollectionLogic.TaskFilter.CUSTOM,
                        today,
                        list.id,
                    ).size,
                    custom = true,
                )
            )
        }
    }

    fun listFor(key: String): TaskList? {
        if (!key.startsWith(TASK_KEY_LIST_PREFIX)) return null
        val id = key.removePrefix(TASK_KEY_LIST_PREFIX)
        return lists.firstOrNull { it.id == id }
    }

    fun updateTask(task: Task, mutate: suspend () -> Int) {
        if (task.id in updatingTaskIds) return
        updatingTaskIds = updatingTaskIds + task.id
        errorMessage = null
        scope.launch {
            try {
                check(mutate() == 1) { "Task is unavailable." }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                errorMessage = e.message ?: "Could not update task"
            } finally {
                updatingTaskIds = updatingTaskIds - task.id
            }
        }
    }

    CollectionDrawer(
        title = "Tasks",
        entries = entries,
        selectedKey = effectiveKey,
        onSelect = { key -> onSelectedKeyChange(key) },
        onCreate = {
            createName = ""
            createError = null
            showCreateDialog = true
        },
        onRename = { key ->
            val list = listFor(key)
            if (list != null) {
                renameName = list.name
                renameError = null
                renameTarget = list
            }
        },
        onDelete = { key ->
            val list = listFor(key)
            if (list != null) {
                errorMessage = null
                deleteTarget = list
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

            if (filteredTasks.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = when {
                            isLoadingCollection -> "Loading…"
                            effectiveKey == TASK_KEY_ALL -> "No tasks yet."
                            effectiveKey == TASK_KEY_STARRED -> "No starred tasks yet."
                            effectiveKey == TASK_KEY_TODAY -> "Nothing planned or due today."
                            effectiveKey == TASK_KEY_INBOX -> "Inbox is empty."
                            else -> "No tasks in this list."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                val taskRowContent: @Composable (Task) -> Unit = { task ->
                    val counts = subtaskCounts[task.id]
                    TaskRow(
                        task = task,
                        completed = task.status == StatusLogic.DONE,
                        subtaskDone = counts?.first ?: 0,
                        subtaskTotal = counts?.second ?: 0,
                        enabled = task.id !in updatingTaskIds,
                        onOpen = { onOpen(task) },
                        onStatusSelect = { newStatus ->
                            updateTask(task) { dao.setStatus(task.id, newStatus) }
                        },
                        onToggleStar = {
                            updateTask(task) { dao.toggleStar(task.id) }
                        },
                    )
                }
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (taskSections.open.isNotEmpty()) {
                        items(taskSections.open, key = { it.id }) { task ->
                            taskRowContent(task)
                        }
                    }
                    if (taskSections.open.isNotEmpty() && taskSections.completed.isNotEmpty()) {
                        item(key = "task-completed-divider") {
                            HorizontalDivider(
                                modifier = Modifier.padding(vertical = 2.dp),
                                thickness = 1.dp,
                                color = MaterialTheme.colorScheme.outlineVariant,
                            )
                        }
                    }
                    if (taskSections.completed.isNotEmpty()) {
                        item(key = "task-completed-heading") {
                            Text(
                                text = "Completed (${taskSections.completed.size})",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(start = 4.dp, top = 4.dp, bottom = 2.dp),
                            )
                        }
                        items(taskSections.completed, key = { it.id }) { task ->
                            taskRowContent(task)
                        }
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            title = { Text("New list") },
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
                        } else if (!listsLoaded) {
                            createError = "Lists are still loading"
                        } else if (!isBusy) {
                            isBusy = true
                            createError = null
                            errorMessage = null
                            scope.launch {
                                try {
                                    listDao.insert(
                                        TaskList(
                                            id = UUID.randomUUID().toString(),
                                            name = name,
                                        )
                                    )
                                    showCreateDialog = false
                                    createName = ""
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    createError = e.message ?: "Could not create list"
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
            title = { Text("Rename list") },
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
                                    val current = lists.firstOrNull { it.id == target.id }
                                    if (current == null) {
                                        renameTarget = null
                                    } else {
                                        listDao.update(current.copy(name = name))
                                        renameTarget = null
                                        renameName = ""
                                    }
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    renameError = e.message ?: "Could not rename list"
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
            title = { Text("Delete list") },
            text = {
                Text(
                    "Delete \"${target.name}\"? Tasks in this list are kept and move to Inbox. No tasks or subtasks will be deleted."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (!isBusy) {
                            val current = lists.firstOrNull { it.id == target.id }
                            if (current == null) {
                                deleteTarget = null
                            } else {
                                isBusy = true
                                errorMessage = null
                                scope.launch {
                                    try {
                                        listDao.delete(current)
                                        deleteTarget = null
                                        if (effectiveKey == TASK_KEY_LIST_PREFIX + current.id) {
                                            onSelectedKeyChange(TASK_KEY_ALL)
                                        }
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (e: Exception) {
                                        deleteTarget = null
                                        errorMessage = e.message ?: "Could not delete list"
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
private fun TaskRow(
    task: Task,
    completed: Boolean,
    subtaskDone: Int,
    subtaskTotal: Int,
    enabled: Boolean,
    onOpen: () -> Unit,
    onStatusSelect: (String) -> Unit,
    onToggleStar: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surface)
            .clickable(onClick = onOpen)
            .padding(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        StatusSelector(
            status = task.status,
            onSelect = { status ->
                if (enabled) onStatusSelect(status)
            },
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = task.title.ifBlank { "(untitled)" },
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                textDecoration = if (completed) TextDecoration.LineThrough else null,
                color = if (completed) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (task.summary.isNotBlank()) {
                Text(
                    text = task.summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (subtaskTotal > 0) {
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.semantics {
                    contentDescription = "Subtasks: $subtaskDone of $subtaskTotal done"
                },
            ) {
                Text(
                    text = "$subtaskDone/$subtaskTotal",
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                )
            }
        }
        TextButton(
            onClick = onToggleStar,
            enabled = enabled,
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
            modifier = Modifier.size(48.dp).semantics {
                contentDescription = if (task.starred) "Unstar task" else "Star task"
            },
        ) {
            FavoriteGlyph(starred = task.starred)
        }
    }
}
