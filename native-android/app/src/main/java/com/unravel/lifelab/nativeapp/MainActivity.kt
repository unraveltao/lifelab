package com.unravel.lifelab.nativeapp

import android.os.Bundle
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Snackbar
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.material3.IconButton
import androidx.compose.material3.Icon
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.ui.text.style.TextDecoration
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

private data class CollectionMoveRequest(val kind: CollectionRecordKind, val recordId: Long, val expected: String?)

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
    val moveCoordinator = remember(db) { db.collectionMoveCoordinator() }
    val moveSnackbar = remember { SnackbarHostState() }
    var moveRequest by remember { mutableStateOf<CollectionMoveRequest?>(null) }
    var moveBusy by remember { mutableStateOf(false) }
    var moveError by remember { mutableStateOf<String?>(null) }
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
    var quickTaskDraft by remember { mutableStateOf<Task?>(null) }
    var quickTaskSaving by remember { mutableStateOf(false) }
    var quickTaskError by remember { mutableStateOf<String?>(null) }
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
        if (quickTaskDraft != null || quickTaskSaving) return
        val key = if (tab == Tab.TASKS) selectedTaskKey else "inbox"
        val draft = QuickTaskLogic.newDraft(key, taskLists, LocalDate.now())
        selectedTaskKey = QuickTaskLogic.selectedKey(key, draft)
        selectTab(Tab.TASKS)
        taskOpenRequestId++
        taskLoading = false
        taskLoadError = null
        taskLoadErrorTask = null
        quickTaskError = null
        quickTaskDraft = draft
    }

    fun openFiles(import: Boolean) {
        if (taskLoading) {
            taskOpenRequestId++
            taskLoading = false
        }
        importOnOpen = import
        filesOpen = true
    }

    fun openCollectionMove(kind: CollectionRecordKind, id: Long, expected: String?) {
        if (id <= 0L || moveBusy || moveRequest != null) return
        moveError = null
        moveRequest = CollectionMoveRequest(kind, id, expected)
    }

    fun navigateAfterMove(kind: CollectionRecordKind, target: String?) {
        when (kind) {
            CollectionRecordKind.NOTE -> {
                noteEditor = null
                noteError = null
                selectedNoteKey = target?.let { "folder:$it" } ?: "unclassified"
                selectTab(Tab.NOTES)
            }
            CollectionRecordKind.TASK -> {
                taskEditor = null
                taskEditorSubtasks = emptyList()
                taskError = null
                selectedTaskKey = target?.let { "list:$it" } ?: "inbox"
                selectTab(Tab.TASKS)
            }
        }
    }

    fun showMoveUndo(token: CollectionMoveToken) {
        moveSnackbar.currentSnackbarData?.dismiss()
        scope.launch {
            if (moveSnackbar.showSnackbar("Moved to collection", actionLabel = "Undo", duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed) {
                val undone = try {
                    moveCoordinator.undo(token)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    false
                }
                if (undone) {
                    if (token.kind == CollectionRecordKind.NOTE && tab == Tab.NOTES &&
                        selectedNoteKey == (token.to?.let { "folder:$it" } ?: "unclassified") && noteEditor == null) {
                        selectedNoteKey = token.from?.let { "folder:$it" } ?: "unclassified"
                    }
                    if (token.kind == CollectionRecordKind.TASK && tab == Tab.TASKS &&
                        selectedTaskKey == (token.to?.let { "list:$it" } ?: "inbox") && taskEditor == null) {
                        selectedTaskKey = token.from?.let { "list:$it" } ?: "inbox"
                    }
                }
                moveSnackbar.showSnackbar(if (undone) "Move undone" else "Cannot undo: collection or record changed.")
            }
        }
    }

    val moveOverlay: @Composable () -> Unit = {
        moveRequest?.let { request ->
            val cancelMove: () -> Unit = {
                if (!moveBusy && moveRequest === request) {
                    moveRequest = null
                    moveError = null
                }
            }
            val confirmMove: (String?, Boolean) -> Unit = { target, valid ->
                if (!moveBusy && moveRequest === request && target != request.expected && valid) {
                    moveBusy = true
                    moveError = null
                    scope.launch {
                        try {
                            when (val result = moveCoordinator.move(request.kind, request.recordId, request.expected, target)) {
                                is CollectionMoveResult.Moved -> {
                                    moveRequest = null
                                    navigateAfterMove(request.kind, target)
                                    showMoveUndo(result.token)
                                }
                                CollectionMoveResult.Unchanged -> moveRequest = null
                                CollectionMoveResult.Rejected -> moveError = "Collection or record changed. Cancel and reopen it."
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            moveError = "Could not move. No success was confirmed."
                        } finally {
                            moveBusy = false
                        }
                    }
                }
            }
            when (request.kind) {
                CollectionRecordKind.NOTE -> {
                    val tree = noteFolders?.let { NoteFolderTree.build(it) }
                    val currentLabel = when {
                        request.expected == null -> "Unclassified"
                        tree == null -> "Loading"
                        else -> tree.rowFor(request.expected)?.let { NoteFolderMoveUi.displayPath(it) }
                            ?: "Unavailable collection"
                    }
                    NoteFolderMoveSheet(
                        currentId = request.expected,
                        currentLabel = currentLabel,
                        tree = tree,
                        isMoving = moveBusy,
                        errorMessage = moveError,
                        onCancel = cancelMove,
                        onMove = { target ->
                            confirmMove(target, NoteFolderMoveUi.canConfirm(request.expected, target, tree, moveBusy))
                        },
                        onCreateFolder = { name, parentId -> db.createNoteFolder(name, parentId) },
                    )
                }
                CollectionRecordKind.TASK -> {
                    val destinations = taskLists?.let { lists ->
                        listOf(MoveDestination(null, "Inbox")) + lists.map { MoveDestination(it.id, it.name) }
                    }
                    val currentLabel = destinations?.firstOrNull { it.id == request.expected }?.label
                        ?: if (destinations == null) "Loading" else "Unavailable collection"
                    CollectionMoveSheet(
                        currentId = request.expected,
                        currentLabel = currentLabel,
                        destinations = destinations,
                        isMoving = moveBusy,
                        errorMessage = moveError,
                        onCancel = cancelMove,
                        onMove = { target ->
                            confirmMove(target, destinations?.any { it.id == target } == true)
                        }
                    )
                }
            }
        }
    }

    noteEditor?.let { editing ->
        Box(modifier = Modifier.fillMaxSize().safeDrawingPadding()) {
            NoteDetailScreen(
                initial = editing,
                folders = noteFolders,
                errorMessage = noteError,
                isSaving = noteSaving || moveBusy,
                onRequestMove = if (editing.id != 0L) ({ openCollectionMove(CollectionRecordKind.NOTE, editing.id, editing.folderId) }) else null,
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
                                if (note.id == 0L) {
                                    noteDao.insert(note)
                                } else {
                                    check(noteDao.updateEditedContent(note.id, note.title, note.body, note.starred, note.updatedAt) == 1) { "Note is unavailable." }
                                }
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
            moveOverlay()
        }
        return
    }

    taskEditor?.let { editing ->
        TaskEditorDialog(
            initial = editing,
            initialSubtasks = taskEditorSubtasks,
            taskLists = taskLists,
            errorMessage = taskError,
            isSaving = taskSaving || moveBusy,
            onRequestMove = if (editing.id != 0L) ({ openCollectionMove(CollectionRecordKind.TASK, editing.id, editing.listId) }) else null,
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
        moveOverlay()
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
        snackbarHost = {
            SnackbarHost(moveSnackbar) { data ->
                Snackbar(
                    action = {
                        if (data.visuals.actionLabel != null) {
                            IconButton(onClick = { data.performAction() }) {
                                Icon(Icons.Filled.ArrowBack, contentDescription = "Undo move")
                            }
                        }
                    }
                ) { Text(data.visuals.message) }
            }
        },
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
    quickTaskDraft?.let { draft ->
        val collectionLabel = draft.listId?.let { id ->
            taskLists?.firstOrNull { it.id == id }?.name ?: "Unavailable collection"
        } ?: "Inbox"
        QuickTaskSheet(
            collectionLabel = collectionLabel,
            isSaving = quickTaskSaving,
            errorMessage = quickTaskError,
            onDismiss = {
                if (!quickTaskSaving && quickTaskDraft === draft) {
                    quickTaskDraft = null
                    quickTaskError = null
                }
            },
            onSubmit = submit@{ rawTitle ->
                if (quickTaskSaving || quickTaskDraft !== draft) return@submit
                val task = try {
                    QuickTaskLogic.prepareSubmission(draft, rawTitle, taskLists)
                } catch (e: IllegalArgumentException) {
                    quickTaskError = e.message ?: "Could not add task."
                    return@submit
                }
                quickTaskSaving = true
                quickTaskError = null
                scope.launch {
                    try {
                        taskRepository.saveTask(task, emptyList())
                        quickTaskDraft = null
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        quickTaskError = "Could not save. Check the collection and try again."
                    } finally {
                        quickTaskSaving = false
                    }
                }
            }
        )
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
                                check(dao.toggleStar(note.id, System.currentTimeMillis()) == 1) { "Note is unavailable." }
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
                                    check(dao.toggleStar(task.id) == 1) { "Task is unavailable." }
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
                                        check(dao.setStatus(task.id, StatusLogic.transition(task.status, newStatus)) == 1) { "Task is unavailable." }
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
    onDelete: (() -> Unit)?,
    onRequestMove: (() -> Unit)? = null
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
    var confirmMoveDirty by remember { mutableStateOf(false) }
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
        } else if (initial.id == 0L && listId != null && taskLists != null && taskLists.none { it.id == listId }) {
            localError = "Selected list is unavailable. Choose Inbox or another list."
        } else {
            localError = null
            onSave(
                initial.copy(
                    title = trimmedTitle,
                    summary = summary,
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
            var menuExpanded by remember { mutableStateOf(false) }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { requestBack() }, enabled = !isSaving) {
                    Icon(Icons.Filled.ArrowBack, contentDescription = "Back")
                }
                Spacer(Modifier.weight(1f))
                IconButton(
                    onClick = { starred = !starred },
                    enabled = !isSaving,
                    modifier = Modifier.semantics {
                        contentDescription = if (starred) "Unstar" else "Star"
                    }
                ) { FavoriteGlyph(starred = starred) }
                Box {
                    IconButton(onClick = { menuExpanded = true }, enabled = !isSaving) {
                        Icon(Icons.Filled.MoreVert, contentDescription = "More options")
                    }
                    DropdownMenu(
                        expanded = menuExpanded && !isSaving,
                        onDismissRequest = { menuExpanded = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("Cancel edits") },
                            enabled = !isSaving,
                            onClick = {
                                menuExpanded = false
                                requestLeave()
                            }
                        )
                        if (onDelete != null) {
                            DropdownMenuItem(
                                text = { Text("Delete") },
                                enabled = !isSaving,
                                onClick = {
                                    menuExpanded = false
                                    confirmDelete = true
                                }
                            )
                        }
                    }
                }
                IconButton(
                    onClick = {
                        if (dirty || initial.id == 0L) saveDraft() else onDismiss()
                    },
                    enabled = !isSaving
                ) {
                    Icon(Icons.Filled.Check, contentDescription = "Save")
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                androidx.compose.foundation.text.BasicTextField(
                    value = title,
                    onValueChange = {
                        title = it
                        localError = null
                    },
                    enabled = !isSaving,
                    textStyle = MaterialTheme.typography.headlineSmall.copy(color = MaterialTheme.colorScheme.onSurface),
                    cursorBrush = androidx.compose.ui.graphics.SolidColor(MaterialTheme.colorScheme.primary),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).focusRequester(titleFocus),
                    decorationBox = { innerTextField ->
                        Box {
                            if (title.isEmpty()) {
                                Text(
                                    text = "Untitled",
                                    style = MaterialTheme.typography.headlineSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            innerTextField()
                        }
                    }
                )
                Box {
                    TextButton(
                        onClick = {
                            if (initial.id == 0L) listMenuExpanded = true
                            else if (dirty) confirmMoveDirty = true
                            else onRequestMove?.invoke()
                        },
                        enabled = taskLists != null && !isSaving && (initial.id == 0L || onRequestMove != null)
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
                        expanded = initial.id == 0L && listMenuExpanded,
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
                val descriptionUsesSummary = remember(initial.id) { initial.body.isEmpty() && initial.summary.isNotEmpty() }
                val hasSeparateSummary = remember(initial.id) { initial.body.isNotEmpty() && initial.summary.isNotEmpty() }
                val showExistingSummary = remember(initial.id) { mutableStateOf(false) }
                val description = if (descriptionUsesSummary) summary else body

                androidx.compose.material3.HorizontalDivider()

                androidx.compose.foundation.text.BasicTextField(
                    value = description,
                    onValueChange = { updated -> if (descriptionUsesSummary) summary = updated else body = updated },
                    enabled = !isSaving,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                    cursorBrush = androidx.compose.ui.graphics.SolidColor(MaterialTheme.colorScheme.primary),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp),
                    decorationBox = { innerTextField ->
                        Box {
                            if (description.isEmpty()) {
                                Text(
                                    text = "Add a description",
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            innerTextField()
                        }
                    }
                )

                if (hasSeparateSummary) {
                    TextButton(onClick = { showExistingSummary.value = !showExistingSummary.value }, enabled = !isSaving) {
                        Text(if (showExistingSummary.value) "Hide existing summary" else "Show existing summary")
                    }
                    if (showExistingSummary.value) {
                        androidx.compose.foundation.text.BasicTextField(
                            value = summary,
                            onValueChange = { summary = it },
                            enabled = !isSaving,
                            textStyle = MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant),
                            cursorBrush = androidx.compose.ui.graphics.SolidColor(MaterialTheme.colorScheme.primary),
                            modifier = Modifier.fillMaxWidth(),
                            decorationBox = { innerTextField ->
                                Box {
                                    if (summary.isEmpty()) {
                                        Text(
                                            text = "Existing summary",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    innerTextField()
                                }
                            }
                        )
                    }
                }
                Text(
                    "Subtasks ${subtasks.count { it.done }}/${subtasks.size}",
                    style = MaterialTheme.typography.labelLarge
                )
                var openMenuIndex by remember(initial.id) { mutableStateOf<Int?>(null) }
                var addingSubtask by remember(initial.id) { mutableStateOf(false) }
                if (subtasks.isEmpty()) {
                    Text("No subtasks", style = MaterialTheme.typography.bodySmall)
                }
                subtasks.forEachIndexed { index, sub ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        RoundSubtaskCheckbox(
                            checked = sub.done,
                            enabled = !isSaving,
                            label = "Subtask: ${sub.title}",
                            onCheckedChange = { checked ->
                                subtasks = SubtaskEditLogic.setDone(subtasks, index, checked)
                            }
                        )
                        androidx.compose.foundation.text.BasicTextField(
                            value = sub.title,
                            onValueChange = { value ->
                                subtasks = subtasks.mapIndexed { i, item ->
                                    if (i == index) item.copy(title = value) else item
                                }
                            },
                            singleLine = true,
                            enabled = !isSaving,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(
                                color = when {
                                    isSaving -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
                                    sub.done -> MaterialTheme.colorScheme.onSurfaceVariant
                                    else -> MaterialTheme.colorScheme.onSurface
                                },
                                textDecoration = if (sub.done) TextDecoration.LineThrough else null
                            ),
                            cursorBrush = androidx.compose.ui.graphics.SolidColor(
                                MaterialTheme.colorScheme.primary
                            ),
                            modifier = Modifier.weight(1f)
                        )
                        Box {
                            IconButton(
                                onClick = {
                                    openMenuIndex = if (openMenuIndex == index) null else index
                                },
                                enabled = !isSaving
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.MoreVert,
                                    contentDescription = "Subtask actions: ${sub.title}"
                                )
                            }
                            DropdownMenu(
                                expanded = openMenuIndex == index && !isSaving,
                                onDismissRequest = { openMenuIndex = null }
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Move up") },
                                    onClick = {
                                        openMenuIndex = null
                                        subtasks = SubtaskEditLogic.moveUp(subtasks, index)
                                    },
                                    enabled = index > 0 && !isSaving
                                )
                                DropdownMenuItem(
                                    text = { Text("Move down") },
                                    onClick = {
                                        openMenuIndex = null
                                        subtasks = SubtaskEditLogic.moveDown(subtasks, index)
                                    },
                                    enabled = index < subtasks.lastIndex && !isSaving
                                )
                                DropdownMenuItem(
                                    text = { Text("Remove") },
                                    onClick = {
                                        openMenuIndex = null
                                        subtasks = SubtaskEditLogic.remove(subtasks, index)
                                    },
                                    enabled = !isSaving
                                )
                            }
                        }
                    }
                }
                if (addingSubtask) {
                    val subtaskFocus = remember { FocusRequester() }
                    LaunchedEffect(Unit) { subtaskFocus.requestFocus(); keyboardController?.show() }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        androidx.compose.foundation.text.BasicTextField(
                            value = newSubtask,
                            onValueChange = { newSubtask = it },
                            singleLine = true,
                            enabled = !isSaving,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(
                                color = MaterialTheme.colorScheme.onSurface
                            ),
                            cursorBrush = androidx.compose.ui.graphics.SolidColor(
                                MaterialTheme.colorScheme.primary
                            ),
                            decorationBox = { innerTextField ->
                                Box {
                                    if (newSubtask.isEmpty()) {
                                        Text(
                                            text = "Subtask title",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurface.copy(
                                                alpha = 0.6f
                                            )
                                        )
                                    }
                                    innerTextField()
                                }
                            },
                            modifier = Modifier.weight(1f).focusRequester(subtaskFocus)
                        )
                        TextButton(
                            onClick = {
                                if (newSubtask.isNotBlank()) {
                                    subtasks = SubtaskEditLogic.add(subtasks, initial.id, newSubtask)
                                    newSubtask = ""
                                }
                            },
                            enabled = newSubtask.isNotBlank() && !isSaving
                        ) { Text("Add") }
                        TextButton(
                            onClick = {
                                newSubtask = ""
                                addingSubtask = false
                            },
                            enabled = !isSaving
                        ) { Text("Cancel") }
                    }
                } else {
                    TextButton(
                        onClick = { addingSubtask = true },
                        enabled = !isSaving
                    ) { Text("+ Add subtask") }
                }
                val message = localError ?: errorMessage
                if (message != null) {
                    Text(message, color = MaterialTheme.colorScheme.error)
                }
            }
        },
    )

    if (confirmMoveDirty) {
        AlertDialog(
            onDismissRequest = { confirmMoveDirty = false },
            title = { Text("Save before moving?") },
            text = { Text("Save this task, then reopen it to move. Your edits will not be discarded.") },
            confirmButton = {
                TextButton(onClick = { confirmMoveDirty = false; saveDraft() }, enabled = !isSaving) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { confirmMoveDirty = false }) { Text("Continue editing") } }
        )
    }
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
