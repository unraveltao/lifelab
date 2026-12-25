package com.unravel.lifelab.nativeapp

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val db = LifeDatabase.get(applicationContext)
        setContent {
            val context = LocalContext.current
            var themeOption by remember { mutableStateOf(LifeThemeStore.load(context)) }
            LifeLabTheme(option = themeOption) {
                LifeLabApp(
                    db = db,
                    themeOption = themeOption,
                    onThemeChange = { option ->
                        themeOption = option
                        LifeThemeStore.save(context, option)
                    }
                )
            }
        }
    }
}

private enum class Tab(val title: String) {
    TODAY("Overview"),
    NOTES("Notes"),
    TASKS("Tasks"),
    EXPERIMENTS("Menu")
}

@Composable
private fun LifeLabApp(
    db: LifeDatabase,
    themeOption: LifeThemeOption,
    onThemeChange: (LifeThemeOption) -> Unit
) {
    var tab by rememberSaveable { mutableStateOf(Tab.TODAY) }
    val noteDao = remember { db.noteDao() }
    val folderDao = remember { db.noteFolderDao() }
    val noteFolders by remember(folderDao) { folderDao.observeAll() }
        .collectAsStateWithLifecycle(initialValue = null)
    var selectedNoteKey by rememberSaveable { mutableStateOf("all") }
    val taskDao = remember { db.taskDao() }
    val subtaskDao = remember { db.subtaskDao() }
    val taskListDao = remember { db.taskListDao() }
    val taskLists by remember(taskListDao) { taskListDao.observeAll() }
        .collectAsStateWithLifecycle(initialValue = null)
    var selectedTaskKey by rememberSaveable { mutableStateOf("all") }
    val taskRepository = remember { TaskRepository(db) }
    val fileRepository = remember { StoredFileRepository(db) }
    var noteEditor by remember { mutableStateOf<Note?>(null) }
    var noteError by remember { mutableStateOf<String?>(null) }
    var noteSaving by remember { mutableStateOf(false) }
    var taskEditor by remember { mutableStateOf<Task?>(null) }
    var taskEditorSubtasks by remember { mutableStateOf<List<Subtask>>(emptyList()) }
    var taskError by remember { mutableStateOf<String?>(null) }
    var taskLoadError by remember { mutableStateOf<String?>(null) }
    var taskLoadErrorTask by remember { mutableStateOf<Task?>(null) }
    var taskLoading by remember { mutableStateOf(false) }
    var taskOpenRequestId by remember { mutableStateOf(0) }
    var taskSaving by remember { mutableStateOf(false) }
    var legacyBackupOpen by rememberSaveable { mutableStateOf(false) }
    var settingsOpen by rememberSaveable { mutableStateOf(false) }
    var legacyBackupFromSettings by rememberSaveable { mutableStateOf(false) }
    var filesOpen by rememberSaveable { mutableStateOf(false) }
    var importOnOpen by rememberSaveable { mutableStateOf(false) }
    var labOpen by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun openTask(task: Task) {
        if (taskLoading) return
        taskError = null
        taskLoadError = null
        taskLoadErrorTask = null
        if (task.id == 0L) {
            taskOpenRequestId++
            taskEditorSubtasks = emptyList()
            taskEditor = task
            return
        }
        taskLoading = true
        val requestId = ++taskOpenRequestId
        scope.launch {
            try {
                val loaded = subtaskDao.getForTask(task.id)
                if (requestId != taskOpenRequestId || tab != Tab.TASKS) return@launch
                taskEditorSubtasks = loaded
                taskEditor = task
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (requestId != taskOpenRequestId || tab != Tab.TASKS) return@launch
                taskLoadErrorTask = task
                taskLoadError = e.message ?: "Could not load subtasks"
            } finally {
                if (requestId == taskOpenRequestId) taskLoading = false
            }
        }
    }

    fun selectTab(entry: Tab) {
        if (entry != Tab.TASKS && tab == Tab.TASKS) {
            taskOpenRequestId++
            taskLoading = false
            taskEditor = null
            taskEditorSubtasks = emptyList()
        }
        tab = entry
    }

    fun quickNote() {
        val key = if (tab == Tab.NOTES) selectedNoteKey else "all"
        val folder = key.takeIf { it.startsWith("folder:") }?.removePrefix("folder:")
        val validFolder = folder?.takeIf { id -> noteFolders?.any { it.id == id } == true }
        if (key != selectedNoteKey || (folder != null && validFolder == null)) selectedNoteKey = "all"
        selectTab(Tab.NOTES)
        noteError = null
        noteSaving = false
        noteEditor = Note(title = "", body = "", starred = key == "favorites", folderId = validFolder)
    }

    fun quickTask() {
        val key = if (tab == Tab.TASKS) selectedTaskKey else "inbox"
        val list = key.takeIf { it.startsWith("list:") }?.removePrefix("list:")
        val validList = list?.takeIf { id -> taskLists?.any { it.id == id } == true }
        if (key != selectedTaskKey || (list != null && validList == null)) selectedTaskKey = "inbox"
        selectTab(Tab.TASKS)
        taskOpenRequestId++
        taskLoading = false
        taskSaving = false
        openTask(Task(
            title = "",
            starred = key == "starred",
            plannedDate = if (key == "today") LocalDate.now().toString() else null,
            listId = validList
        ))
    }

    fun openFiles(import: Boolean) {
        if (taskLoading) {
            taskOpenRequestId++
            taskLoading = false
        }
        importOnOpen = import
        filesOpen = true
    }

    noteEditor?.let { editing ->
        Box(modifier = Modifier.fillMaxSize().safeDrawingPadding()) {
            NoteDetailScreen(
                initial = editing,
                folders = noteFolders,
                errorMessage = noteError,
                isSaving = noteSaving,
                onDismiss = {
                    if (!noteSaving) {
                        noteEditor = null
                        noteError = null
                    }
                },
                onSave = { note ->
                    if (!noteSaving) {
                        noteSaving = true
                        noteError = null
                        scope.launch {
                            try {
                                if (note.id == 0L) noteDao.insert(note) else noteDao.update(note)
                                noteEditor = null
                                noteError = null
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                noteError = e.message ?: "Could not save note"
                            } finally {
                                noteSaving = false
                            }
                        }
                    }
                },
                onDelete = if (editing.id != 0L) {
                    {
                        if (!noteSaving) {
                            noteSaving = true
                            noteError = null
                            scope.launch {
                                try {
                                    noteDao.delete(editing)
                                    noteEditor = null
                                    noteError = null
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    noteError = e.message ?: "Could not delete note"
                                } finally {
                                    noteSaving = false
                                }
                            }
                        }
                    }
                } else null
            )
        }
        return
    }

    taskEditor?.let { editing ->
        TaskEditorDialog(
            initial = editing,
            initialSubtasks = taskEditorSubtasks,
            taskLists = taskLists,
            errorMessage = taskError,
            isSaving = taskSaving,
            onDismiss = {
                if (!taskSaving) {
                    taskEditor = null
                    taskEditorSubtasks = emptyList()
                    taskError = null
                }
            },
            onSave = { task, subtasks ->
                if (!taskSaving) {
                    taskSaving = true
                    taskError = null
                    scope.launch {
                        try {
                            taskRepository.saveTask(task, subtasks)
                            taskEditor = null
                            taskEditorSubtasks = emptyList()
                            taskError = null
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            taskError = e.message ?: "Could not save task"
                        } finally {
                            taskSaving = false
                        }
                    }
                }
            },
            onDelete = if (editing.id != 0L) {
                {
                    if (!taskSaving) {
                        taskSaving = true
                        taskError = null
                        scope.launch {
                            try {
                                taskRepository.deleteTask(editing)
                                taskEditor = null
                                taskEditorSubtasks = emptyList()
                                taskError = null
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                taskError = e.message ?: "Could not delete task"
                            } finally {
                                taskSaving = false
                            }
                        }
                    }
                }
            } else null
        )
        return
    }

    if (legacyBackupOpen) {
        LegacyBackupScreen(
            db = db,
            onDismiss = {
                legacyBackupOpen = false
                settingsOpen = legacyBackupFromSettings
                legacyBackupFromSettings = false
            }
        )
        return
    }

    if (settingsOpen) {
        SettingsScreen(
            themeOption = themeOption,
            onThemeChange = onThemeChange,
            onOpenLegacyBackup = {
                legacyBackupFromSettings = true
                legacyBackupOpen = true
            },
            onBack = { settingsOpen = false }
        )
        return
    }

    if (filesOpen) {
        FilesScreen(
            repository = fileRepository,
            importOnOpen = importOnOpen,
            onImportHandled = { importOnOpen = false },
            onBack = { filesOpen = false; importOnOpen = false }
        )
        return
    }

    if (labOpen) {
        BackHandler { labOpen = false }
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp)) {
            TextButton(onClick = { labOpen = false }) { Text("Back") }
            PendingScreen("Lab", "Experiments are not implemented in this native preview yet.")
        }
        return
    }

    Scaffold(
        bottomBar = {
            LifeBottomBar(
                selected = tab.ordinal,
                onSelect = { selectTab(Tab.entries[it]) },
                onQuickNote = { quickNote() },
                onQuickTask = { quickTask() },
                onImportFile = { openFiles(true) }
            )
        }
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            when (tab) {
                Tab.NOTES -> NotesCollectionScreen(
                    dao = noteDao,
                    folderDao = folderDao,
                    selectedKey = selectedNoteKey,
                    onSelectedKeyChange = { selectedNoteKey = it },
                    onOpen = {
                        noteError = null
                        noteSaving = false
                        noteEditor = it
                    }
                )
                Tab.TASKS -> Column(modifier = Modifier.fillMaxSize()) {
                    taskLoadError?.let { message ->
                        Card(modifier = Modifier.fillMaxWidth().padding(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    message,
                                    color = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(onClick = {
                                    taskLoadErrorTask?.let { openTask(it) }
                                }) { Text("Retry") }
                                TextButton(onClick = {
                                    taskLoadError = null
                                    taskLoadErrorTask = null
                                }) { Text("Dismiss") }
                            }
                        }
                    }
                    Box(modifier = Modifier.weight(1f)) {
                        TasksCollectionScreen(
                            dao = taskDao,
                            subtaskDao = subtaskDao,
                            listDao = taskListDao,
                            selectedKey = selectedTaskKey,
                            onSelectedKeyChange = { selectedTaskKey = it },
                            onOpen = { openTask(it) }
                        )
                    }
                }
                Tab.TODAY -> PersonalOverview(
                    db = db,
                    openNotes = { selectedNoteKey = "all"; selectTab(Tab.NOTES) },
                    openTasks = { selectedTaskKey = "all"; selectTab(Tab.TASKS) },
                    openTodayTasks = { selectedTaskKey = "today"; selectTab(Tab.TASKS) },
                    openFiles = { openFiles(false) }
                )
                Tab.EXPERIMENTS -> PersonalMenu(
                    openFiles = { openFiles(false) },
                    openLab = { labOpen = true },
                    openSettings = { settingsOpen = true },
                    openBackup = { legacyBackupFromSettings = false; legacyBackupOpen = true }
                )
            }
        }
    }
}

@Composable
private fun PendingScreen(title: String, message: String) {
    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(title, style = MaterialTheme.typography.headlineSmall)
        Text(message)
    }
}

@Composable
private fun SettingsScreen(
    themeOption: LifeThemeOption,
    onThemeChange: (LifeThemeOption) -> Unit,
    onOpenLegacyBackup: () -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .padding(16.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text("Settings", style = MaterialTheme.typography.headlineSmall)
        Text("Theme", style = MaterialTheme.typography.titleMedium)
        Column(modifier = Modifier.selectableGroup()) {
            LifeThemeOption.entries.forEach { option ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .selectable(
                            selected = themeOption == option,
                            onClick = { onThemeChange(option) },
                            role = Role.RadioButton
                        ),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(
                        selected = themeOption == option,
                        onClick = null
                    )
                    Text(option.label)
                }
            }
        }
        Button(onClick = onOpenLegacyBackup) {
            Text("Legacy Backup")
        }
        TextButton(onClick = onBack) {
            Text("Back")
        }
    }
}

@Composable
private fun NotesScreen(dao: NoteDao, scope: CoroutineScope, onOpen: (Note) -> Unit) {
    val notesFlow = remember { dao.observeAll() }
    val notes by notesFlow.collectAsStateWithLifecycle(initialValue = emptyList())

    if (notes.isEmpty()) {
        PendingScreen("Notes", "No notes yet. Tap + to add one.")
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item { Text("Notes", style = MaterialTheme.typography.headlineSmall) }
        items(notes, key = { it.id }) { note ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            note.title.ifBlank { "(untitled)" },
                            style = MaterialTheme.typography.titleMedium
                        )
                        TextButton(onClick = {
                            scope.launch {
                                dao.update(
                                    note.copy(
                                        starred = !note.starred,
                                        updatedAt = System.currentTimeMillis()
                                    )
                                )
                            }
                        }) {
                            Text(if (note.starred) "★" else "☆")
                        }
                    }
                    if (note.body.isNotBlank()) Text(note.body)
                    TextButton(onClick = { onOpen(note) }) { Text("Edit") }
                }
            }
        }
    }
}

@Composable
private fun TasksScreen(
    dao: TaskDao,
    subtaskDao: SubtaskDao,
    scope: CoroutineScope,
    onOpen: (Task) -> Unit
) {
    val tasksFlow = remember { dao.observeAll() }
    val tasks by tasksFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val subtasksFlow = remember { subtaskDao.observeAll() }
    val allSubtasks by subtasksFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    var actionError by remember { mutableStateOf<String?>(null) }
    val subtasksByTask = remember(allSubtasks) { allSubtasks.groupBy { it.taskId } }

    if (tasks.isEmpty()) {
        PendingScreen("Tasks", "No tasks yet. Tap + to add one.")
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item { Text("Tasks", style = MaterialTheme.typography.headlineSmall) }
        actionError?.let { message ->
            item { Text(message, color = MaterialTheme.colorScheme.error) }
        }
        items(tasks, key = { it.id }) { task ->
            val subtasks = subtasksByTask[task.id].orEmpty()
            val doneSubtasks = subtasks.count { it.done }
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            task.title.ifBlank { "(untitled)" },
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = {
                            scope.launch {
                                try {
                                    dao.update(task.copy(starred = !task.starred))
                                    actionError = null
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    actionError = e.message ?: "Could not update task"
                                }
                            }
                        }) {
                            Text(if (task.starred) "★" else "☆")
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        StatusSelector(
                            status = task.status,
                            onSelect = { newStatus ->
                                scope.launch {
                                    try {
                                        dao.update(
                                            task.copy(status = StatusLogic.transition(task.status, newStatus))
                                        )
                                        actionError = null
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (e: Exception) {
                                        actionError = e.message ?: "Could not update status"
                                    }
                                }
                            }
                        )
                        if (subtasks.isNotEmpty()) {
                            ProgressRing(done = doneSubtasks, total = subtasks.size)
                        }
                    }
                    if (task.summary.isNotBlank()) {
                        val preview = if (task.summary.length > 80) {
                            task.summary.take(80).trimEnd() + "…"
                        } else {
                            task.summary
                        }
                        Text(preview, style = MaterialTheme.typography.bodySmall)
                    }
                    TextButton(onClick = { onOpen(task) }) { Text("Edit") }
                }
            }
        }
    }
}

@Composable
private fun NoteEditorDialog(
    initial: Note,
    errorMessage: String?,
    isSaving: Boolean,
    onDismiss: () -> Unit,
    onSave: (Note) -> Unit,
    onDelete: (() -> Unit)?
) {
    var title by remember(initial.id) { mutableStateOf(initial.title) }
    var body by remember(initial.id) { mutableStateOf(initial.body) }

    AlertDialog(
        onDismissRequest = { if (!isSaving) onDismiss() },
        title = { Text(if (initial.id == 0L) "New note" else "Edit note") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Title") },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = body,
                    onValueChange = { body = it },
                    label = { Text("Body") },
                    modifier = Modifier.fillMaxWidth()
                )
                if (errorMessage != null) {
                    Text(errorMessage, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        initial.copy(
                            title = title.trim(),
                            body = body,
                            updatedAt = System.currentTimeMillis()
                        )
                    )
                },
                enabled = !isSaving
            ) { Text("Save") }
        },
        dismissButton = {
            Row {
                if (onDelete != null) {
                    TextButton(onClick = onDelete, enabled = !isSaving) { Text("Delete") }
                }
                TextButton(onClick = onDismiss, enabled = !isSaving) { Text("Cancel") }
            }
        }
    )
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun TaskEditorDialog(
    initial: Task,
    initialSubtasks: List<Subtask>,
    taskLists: List<TaskList>?,
    errorMessage: String?,
    isSaving: Boolean,
    onDismiss: () -> Unit,
    onSave: (Task, List<Subtask>) -> Unit,
    onDelete: (() -> Unit)?
) {
    var title by remember(initial.id) { mutableStateOf(initial.title) }
    var summary by remember(initial.id) { mutableStateOf(initial.summary) }
    var body by remember(initial.id) { mutableStateOf(initial.body) }
    var starred by remember(initial.id) { mutableStateOf(initial.starred) }
    var status by remember(initial.id) { mutableStateOf(initial.status) }
    var listId by remember(initial.id) { mutableStateOf(initial.listId) }
    var plannedDate by remember(initial.id) { mutableStateOf(initial.plannedDate.orEmpty()) }
    var plannedTime by remember(initial.id) { mutableStateOf(initial.plannedTime.orEmpty()) }
    var deadlineDate by remember(initial.id) { mutableStateOf(initial.deadlineDate.orEmpty()) }
    var deadlineTime by remember(initial.id) { mutableStateOf(initial.deadlineTime.orEmpty()) }
    var subtasks by remember(initial.id) { mutableStateOf(initialSubtasks) }
    var newSubtask by remember(initial.id) { mutableStateOf("") }
    var localError by remember(initial.id) { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    var confirmLeave by remember { mutableStateOf(false) }
    val titleFocus = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    LaunchedEffect(initial.id) {
        if (initial.id == 0L) {
            titleFocus.requestFocus()
            keyboardController?.show()
        }
    }
    val dirty = title != initial.title ||
        summary != initial.summary ||
        body != initial.body ||
        starred != initial.starred ||
        status != initial.status ||
        listId != initial.listId ||
        plannedDate != initial.plannedDate.orEmpty() ||
        plannedTime != initial.plannedTime.orEmpty() ||
        deadlineDate != initial.deadlineDate.orEmpty() ||
        deadlineTime != initial.deadlineTime.orEmpty() ||
        subtasks != initialSubtasks ||
        newSubtask.isNotBlank()

    fun requestLeave() {
        if (!isSaving) {
            if (dirty) confirmLeave = true else onDismiss()
        }
    }

    fun saveDraft() {
        if (isSaving) return
        if (newSubtask.isNotBlank()) {
            localError = "Add the pending subtask before saving"
            return
        }
        TaskScheduleLogic.validate(plannedDate, plannedTime, deadlineDate, deadlineTime)?.let { localError = it; return }
        val trimmedTitle = title.trim()
        if (trimmedTitle.isEmpty()) {
            localError = "Title is required"
        } else if (subtasks.any { it.title.isBlank() }) {
            localError = "Subtask titles cannot be blank"
        } else if (listId != null && taskLists != null && taskLists.none { it.id == listId }) {
            localError = "Selected list is unavailable. Choose Inbox or another list."
        } else {
            localError = null
            onSave(
                initial.copy(
                    title = trimmedTitle,
                    summary = summary.trim(),
                    body = body,
                    starred = starred,
                    status = status,
                    listId = listId,
                    plannedDate = plannedDate.trim().ifBlank { null },
                    plannedTime = plannedTime.trim().ifBlank { null },
                    deadlineDate = deadlineDate.trim().ifBlank { null },
                    deadlineTime = deadlineTime.trim().ifBlank { null }
                ),
                subtasks.mapIndexed { index, sub ->
                    sub.copy(title = sub.title.trim(), position = index)
                }
            )
        }
    }

    var listMenuExpanded by remember(initial.id) { mutableStateOf(false) }

    fun requestBack() {
        if (isSaving) return
        if (confirmDelete) {
            confirmDelete = false
            return
        }
        if (confirmLeave) {
            confirmLeave = false
            return
        }
        if (listMenuExpanded) {
            listMenuExpanded = false
            return
        }
        if (dirty) saveDraft() else onDismiss()
    }

    BackHandler(enabled = true) {
        requestBack()
    }

    val selectedList = taskLists?.firstOrNull { it.id == listId }
    val missingList = listId != null && taskLists != null && selectedList == null

    TaskDetailLayout(
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { requestBack() }, enabled = !isSaving) { Text("Back") }
                Text(
                    if (initial.id == 0L) "New task" else "Edit task",
                    modifier = Modifier.weight(1f)
                )
                TextButton(
                    onClick = { starred = !starred },
                    enabled = !isSaving
                ) { Text(if (starred) "★" else "☆") }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = {
                        title = it
                        localError = null
                    },
                    label = { Text("Title *") },
                    enabled = !isSaving,
                    modifier = Modifier.fillMaxWidth().focusRequester(titleFocus)
                )
                Box {
                    TextButton(
                        onClick = { listMenuExpanded = true },
                        enabled = taskLists != null && !isSaving
                    ) {
                        Text(
                            when {
                                taskLists == null -> "Collection: Loading…"
                                listId == null -> "Collection: Inbox"
                                selectedList != null -> "Collection: ${selectedList.name}"
                                else -> "Collection: Unavailable list"
                            }
                        )
                    }
                    DropdownMenu(
                        expanded = listMenuExpanded,
                        onDismissRequest = { listMenuExpanded = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("Inbox") },
                            enabled = !isSaving,
                            onClick = {
                                listMenuExpanded = false
                                listId = null
                                localError = null
                            }
                        )
                        taskLists?.forEach { list ->
                            DropdownMenuItem(
                                text = { Text(list.name) },
                                enabled = !isSaving,
                                onClick = {
                                    listMenuExpanded = false
                                    listId = list.id
                                    localError = null
                                }
                            )
                        }
                    }
                }
                if (missingList) {
                    Text(
                        "Selected list is unavailable",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StatusSelector(
                        status = status,
                        onSelect = { if (!isSaving) status = it }
                    )
                    Text(StatusLogic.label(status))
                }
                Row {
                    if (status == StatusLogic.DONE) {
                        TextButton(onClick = { status = StatusLogic.TODO }, enabled = !isSaving) { Text("Reopen") }
                    } else {
                        TextButton(onClick = { status = StatusLogic.DONE }, enabled = !isSaving) { Text("Mark as Done") }
                    }
                }
                OutlinedTextField(
                    value = summary,
                    onValueChange = { summary = it },
                    label = { Text("Summary") },
                    enabled = !isSaving,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = body,
                    onValueChange = { body = it },
                    label = { Text("Body") },
                    enabled = !isSaving,
                    modifier = Modifier.fillMaxWidth()
                )
                Text("Planned (optional)", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = plannedDate,
                        onValueChange = { plannedDate = it },
                        label = { Text("Date") },
                        singleLine = true,
                        enabled = !isSaving,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = plannedTime,
                        onValueChange = { plannedTime = it },
                        label = { Text("Time") },
                        singleLine = true,
                        enabled = !isSaving,
                        modifier = Modifier.weight(1f)
                    )
                }
                Text("Deadline (optional)", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = deadlineDate,
                        onValueChange = { deadlineDate = it },
                        label = { Text("Date") },
                        singleLine = true,
                        enabled = !isSaving,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = deadlineTime,
                        onValueChange = { deadlineTime = it },
                        label = { Text("Time") },
                        singleLine = true,
                        enabled = !isSaving,
                        modifier = Modifier.weight(1f)
                    )
                }
                Text("Subtasks", style = MaterialTheme.typography.labelLarge)
                if (subtasks.isEmpty()) {
                    Text("No subtasks", style = MaterialTheme.typography.bodySmall)
                }
                subtasks.forEachIndexed { index, sub ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Checkbox(
                            checked = sub.done,
                            enabled = !isSaving,
                            onCheckedChange = { checked ->
                                subtasks = subtasks.mapIndexed { i, item ->
                                    if (i == index) item.copy(done = checked) else item
                                }
                            }
                        )
                        OutlinedTextField(
                            value = sub.title,
                            onValueChange = { value ->
                                subtasks = subtasks.mapIndexed { i, item ->
                                    if (i == index) item.copy(title = value) else item
                                }
                            },
                            singleLine = true,
                            enabled = !isSaving,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = {
                                if (index > 0) {
                                    val list = subtasks.toMutableList()
                                    val moved = list.removeAt(index)
                                    list.add(index - 1, moved)
                                    subtasks = list.mapIndexed { i, item -> item.copy(position = i) }
                                }
                            },
                            enabled = index > 0 && !isSaving
                        ) { Text("↑") }
                        TextButton(
                            onClick = {
                                if (index < subtasks.lastIndex) {
                                    val list = subtasks.toMutableList()
                                    val moved = list.removeAt(index)
                                    list.add(index + 1, moved)
                                    subtasks = list.mapIndexed { i, item -> item.copy(position = i) }
                                }
                            },
                            enabled = index < subtasks.lastIndex && !isSaving
                        ) { Text("↓") }
                        TextButton(
                            onClick = {
                                subtasks = subtasks
                                    .filterIndexed { i, _ -> i != index }
                                    .mapIndexed { i, item -> item.copy(position = i) }
                            },
                            enabled = !isSaving
                        ) { Text("✕") }
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = newSubtask,
                        onValueChange = { newSubtask = it },
                        label = { Text("New subtask") },
                        singleLine = true,
                        enabled = !isSaving,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = {
                            val trimmed = newSubtask.trim()
                            if (trimmed.isNotEmpty()) {
                                subtasks = subtasks + Subtask(
                                    taskId = initial.id,
                                    title = trimmed,
                                    done = false,
                                    position = subtasks.size
                                )
                                newSubtask = ""
                            }
                        },
                        enabled = newSubtask.isNotBlank() && !isSaving
                    ) { Text("Add") }
                }
                val message = localError ?: errorMessage
                if (message != null) {
                    Text(message, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { saveDraft() },
                enabled = !isSaving
            ) { Text("Save") }
        },
        dismissButton = {
            Row {
                if (onDelete != null) {
                    TextButton(onClick = { confirmDelete = true }, enabled = !isSaving) { Text("Delete") }
                }
                TextButton(onClick = { requestLeave() }, enabled = !isSaving) { Text("Cancel") }
            }
        }
    )

    if (confirmLeave) {
        AlertDialog(
            onDismissRequest = { confirmLeave = false },
            title = { Text("Discard changes?") },
            text = { Text("You have unsaved changes.") },
            confirmButton = {
                Button(
                    onClick = {
                        confirmLeave = false
                        saveDraft()
                    },
                    enabled = !isSaving
                ) { Text("Save") }
            },
            dismissButton = {
                Row {
                    TextButton(
                        onClick = {
                            confirmLeave = false
                            onDismiss()
                        }
                    ) { Text("Discard") }
                    TextButton(onClick = { confirmLeave = false }) { Text("Continue editing") }
                }
            }
        )
    }

    if (confirmDelete && onDelete != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete task?") },
            text = { Text("This task and its subtasks will be deleted.") },
            confirmButton = {
                Button(
                    onClick = {
                        confirmDelete = false
                        onDelete()
                    },
                    enabled = !isSaving
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("Cancel") }
            }
        )
    }
}
