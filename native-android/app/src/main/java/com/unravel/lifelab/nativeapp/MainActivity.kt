package com.unravel.lifelab.nativeapp

import android.os.Bundle
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SnackbarHost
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
import androidx.activity.compose.LocalActivity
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
import androidx.compose.foundation.background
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.style.TextDecoration
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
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
            var settings by remember { mutableStateOf(LifeThemeStore.loadSettings(context)) }
            LifeLabTheme(settings = settings) {
                LifeLabApp(
                    db = db,
                    settings = settings,
                    onSettingsChange = { updated ->
                        settings = updated
                        LifeThemeStore.save(context, updated)
                    }
                )
            }
        }
    }
}

private data class CollectionMoveRequest(
    val kind: CollectionRecordKind,
    val recordId: Long,
    val expected: String?,
    val revision: Int,
    val writeRevision: Long,
)

private enum class Tab(val title: String) {
    TODAY("Overview"),
    NOTES("Notes"),
    TASKS("Tasks"),
    EXPERIMENTS("Menu")
}

@Composable
private fun LifeLabApp(
    db: LifeDatabase,
    settings: TraceSettings,
    onSettingsChange: (TraceSettings) -> Unit
) {
    var tab by rememberSaveable { mutableStateOf(Tab.TODAY) }
    val activity = LocalActivity.current as ComponentActivity
    val actions = remember(activity, db) {
        val factory = viewModelFactory { initializer { LifecycleActions(db) } }
        ViewModelProvider(activity, factory)[LifecycleActions::class.java]
    }
    val finance = remember(activity, db) {
        val factory = viewModelFactory { initializer { FinanceState(db) } }
        ViewModelProvider(activity, factory)[FinanceState::class.java]
    }
    val personal = remember(activity, db) {
        val factory = viewModelFactory { initializer { PersonalState(db) } }
        ViewModelProvider(activity, factory)[PersonalState::class.java]
    }
    val noteDao = remember { db.noteDao() }
    val folderDao = remember { db.noteFolderDao() }
    val activeFolders by remember(folderDao) { folderDao.observeByLifecycle(LifecycleState.ACTIVE) }
        .collectAsStateWithLifecycle(initialValue = null)
    val noteFolders = remember(activeFolders) { activeFolders?.let(CollectionLogic::eligibleFolders) }
    var selectedNoteKey by rememberSaveable { mutableStateOf("all") }
    val taskDao = remember { db.taskDao() }
    val subtaskDao = remember { db.subtaskDao() }
    val taskListDao = remember { db.taskListDao() }
    val activeLists by remember(taskListDao) { taskListDao.observeByLifecycle(LifecycleState.ACTIVE) }
        .collectAsStateWithLifecycle(initialValue = null)
    val taskLists = remember(activeLists) { activeLists?.let(CollectionLogic::eligibleLists) }
    var selectedTaskKey by rememberSaveable { mutableStateOf("all") }
    val taskRepository = remember { TaskRepository(db) }
    val moveCoordinator = remember(db) { db.collectionMoveCoordinator() }
    val moveSnackbar = actions.snackbar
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
    var calendarOpen by rememberSaveable { mutableStateOf(false) }
    var fitnessOpen by rememberSaveable { mutableStateOf(false) }
    var insightsOpen by rememberSaveable { mutableStateOf(false) }
    var activityFileFocus by remember { mutableStateOf<String?>(null) }
    var activityDate by rememberSaveable { mutableStateOf(LocalDate.now().toString()) }
    var activityKind by rememberSaveable { mutableStateOf(ACTIVITY_KIND_ALL) }
    var calendarPeriod by rememberSaveable { mutableStateOf(ActivityPeriod.MONTH.key) }
    var includeArchived by rememberSaveable { mutableStateOf(false) }
    val overviewScroll = rememberScrollState()
    var overviewReturnScroll by rememberSaveable { mutableStateOf(0) }
    var restoreOverviewScroll by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val overviewLayoutStore = remember(context) { OverviewLayoutStore(context) }
    var overviewLayout by remember { mutableStateOf(overviewLayoutStore.load()) }
    var overviewLayoutDraft by remember { mutableStateOf(OverviewLayoutDraft(overviewLayout, overviewLayout)) }
    val activityData = rememberActivityData(db, finance.repository, personal, includeArchived)
    val scope = rememberCoroutineScope()

    fun openSettings() {
        overviewLayoutDraft = OverviewLayoutDraft(overviewLayout, overviewLayout)
        settingsOpen = true
    }

    fun saveOverviewLayout() {
        val next = overviewLayoutDraft.save()
        if (overviewLayoutStore.save(next)) {
            overviewLayout = next
            overviewLayoutDraft = OverviewLayoutDraft(next, next)
        }
    }

    fun cancelOverviewLayout() {
        overviewLayoutDraft = OverviewLayoutDraft(overviewLayout, overviewLayout)
    }

    fun openTask(task: Task) {
        if (taskLoading || actions.selection != null || actions.busy) return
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
                if (actions.selection != null || actions.busy) return@launch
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
        personal.exit()
        finance.exit()
        actions.clearSelection()
        if (entry != Tab.TASKS && tab == Tab.TASKS) {
            taskOpenRequestId++
            taskLoading = false
            taskEditor = null
            taskEditorSubtasks = emptyList()
        }
        tab = entry
    }

    fun quickNote() {
        val key = when {
            tab != Tab.NOTES -> "all"
            selectedNoteKey == CollectionDrawerModel.ARCHIVE_KEY || selectedNoteKey == CollectionDrawerModel.TRASH_KEY ->
                CollectionDrawerModel.NOTE_INBOX_KEY
            else -> selectedNoteKey
        }
        val folder = key.takeIf { it.startsWith("folder:") }?.removePrefix("folder:")
        val validFolder = folder?.takeIf { id -> noteFolders?.any { it.id == id } == true }
        selectedNoteKey = if (folder != null && validFolder == null) "all" else key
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
        actions.clearSelection()
        if (taskLoading) {
            taskOpenRequestId++
            taskLoading = false
        }
        activityFileFocus = null
        importOnOpen = import
        filesOpen = true
    }

    fun openActivityRecord(id: RecordId) {
        scope.launch {
            try {
                when (id) {
                    is RecordId.Note -> {
                        val note = noteDao.byId(id.id) ?: return@launch
                        if (note.lifecycle != LifecycleState.ACTIVE || finance.repository.links.title(id) == null) return@launch
                        calendarOpen = false
                        selectedNoteKey = "all"
                        selectTab(Tab.NOTES)
                        noteError = null
                        noteSaving = false
                        noteEditor = note
                    }
                    is RecordId.Task -> {
                        val task = taskDao.byId(id.id) ?: return@launch
                        if (task.lifecycle != LifecycleState.ACTIVE || finance.repository.links.title(id) == null) return@launch
                        calendarOpen = false
                        selectedTaskKey = "all"
                        selectTab(Tab.TASKS)
                        openTask(task)
                    }
                    is RecordId.File -> {
                        if (finance.repository.links.title(id) == null) return@launch
                        calendarOpen = false
                        openFiles(false)
                        activityFileFocus = id.id
                    }
                    is RecordId.Domain -> when (id.kind) {
                        DomainRecordKind.FINANCE_TRANSACTION -> {
                            if (finance.repository.links.title(id) == null) return@launch
                            calendarOpen = false
                            finance.open(FinancePage.Detail(id.id))
                        }
                        else -> {
                            val space = PersonalSpace.entries.singleOrNull { it.id == id.spaceId } ?: return@launch
                            if (personal.repository(space).links.title(id) == null) return@launch
                            calendarOpen = false
                            if (id.kind == DomainRecordKind.METRIC_OBSERVATION) personal.open(PersonalPage.Metrics(space))
                            else personal.open(PersonalPage.Detail(space, id))
                        }
                    }
                    is RecordId.Space -> Unit
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
    }

    fun openCollectionMove(kind: CollectionRecordKind, id: Long, expected: String?, revision: Int, write: Long) {
        if (id <= 0L || moveBusy || moveRequest != null) return
        moveError = null
        moveRequest = CollectionMoveRequest(kind, id, expected, revision, write)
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

    fun showMoveUndo(token: CollectionMoveToken, fromLink: Boolean) {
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
                if (undone && !fromLink) {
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

    val personalPage = personal.page
    val page = finance.page.takeUnless { personalPage != null && it === personal.returnTo }
    val personalLocal = if (page == null) personalPage as? PersonalPage.Local else null
    val local = page as? FinancePage.Local

    val moveOverlay: @Composable () -> Unit = {
        if ((local != null || personalLocal != null) && moveSnackbar.currentSnackbarData != null) {
            Box(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.BottomCenter) {
                SnackbarHost(moveSnackbar)
            }
        }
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
                            when (val result = moveCoordinator.move(
                                request.kind, request.recordId, request.expected, target, request.revision, request.writeRevision
                            )) {
                                is CollectionMoveResult.Moved -> {
                                    moveRequest = null
                                    val fromLink = local?.via != null
                                    if (fromLink) finance.back() else navigateAfterMove(request.kind, target)
                                    showMoveUndo(result.token, fromLink)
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
                        request.expected == null -> "Inbox"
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
                        taskMoveDestinations(lists)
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

    val writing = if (page == null) personalPage as? PersonalPage.Write else null
    if (page is FinancePage.MonthlyNote) {
        FinanceMonthlyNote(finance, page, noteFolders)
        return
    }
    val linkedFile = local?.target as? RecordId.File
    val linked = if (local != null && linkedFile == null) {
        loadFinanceEditor(finance, local) ?: return
    } else if (personalLocal != null) {
        loadPersonalEditor(personal, personalLocal) ?: return
    } else null

    fun closeLinked() {
        when {
            local != null && finance.page == local -> finance.back()
            personalLocal != null || writing != null -> personal.back()
        }
    }

    fun canFollow() = !noteSaving && !taskSaving && !moveBusy && moveRequest == null && !finance.busy && !personal.busy

    // Only leave a clean editor. On return, reload the original and its current revision.
    fun leaveCleanEditor() {
        noteEditor = null
        taskEditor = null
        taskEditorSubtasks = emptyList()
        noteError = null
        taskError = null
    }

    fun followTransaction(origin: RecordId, target: RecordId.Domain) {
        if (!canFollow()) return
        if (origin !is RecordId.File) {
            leaveCleanEditor()
            if (local == null && personalLocal == null) finance.open(FinancePage.Local(origin))
        }
        finance.open(FinancePage.Detail(target.id))
    }

    val editorLinks: @Composable (LifecycleRef, Boolean) -> Unit = { ref, clean ->
        if (ref.position.isActive()) {
            val origin = ref.editorId()
            val enabled = clean && canFollow()
            NoteTaskSection(finance.noteTasks, ref, enabled) { edge ->
                if (clean && canFollow()) {
                    leaveCleanEditor()
                    finance.followEditor(origin, edge, fromCollection = local == null && personalLocal == null)
                }
            }
            FinanceBacklinks(finance, origin, enabled) { if (clean) followTransaction(origin, it) }
            PersonalBacklinks(personal, origin, enabled) { space, target ->
                if (clean && canFollow()) {
                    leaveCleanEditor()
                    personal.backlink(space, origin, target, local)
                }
            }
        }
    }

    (writing?.note ?: linked?.note ?: noteEditor)?.let { editing ->
        Box(modifier = Modifier.fillMaxSize().safeDrawingPadding()) {
            NoteDetailScreen(
                initial = editing,
                folders = noteFolders,
                errorMessage = if (writing != null) personal.error else noteError,
                isSaving = noteSaving || moveBusy || personal.busy,
                retainedDraft = writing?.draft,
                relatedRecords = { enabled ->
                    if (editing.id > 0L) editorLinks(editing.lifecycleRef(), enabled)
                },
                onRequestMove = if (editing.id != 0L) ({ openCollectionMove(CollectionRecordKind.NOTE, editing.id, editing.folderId, editing.lifecycleRevision, editing.writeRevision) }) else null,
                onDismiss = {
                    if (!noteSaving) {
                        noteEditor = null
                        noteError = null
                        closeLinked()
                    }
                },
                onSave = { note ->
                    if (writing != null) personal.saveLinked(writing, note = note)
                    else if (!noteSaving) {
                        noteSaving = true
                        noteError = null
                        scope.launch {
                            try {
                                if (note.id == 0L) {
                                    noteDao.insert(note)
                                } else {
                                    check(noteDao.updateEditedContent(note.id, note.title, note.body, note.starred, note.updatedAt, note.lifecycleRevision, note.writeRevision) == 1) { "Note is unavailable." }
                                }
                                noteEditor = null
                                noteError = null
                                closeLinked()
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
                onLifecycle = if (editing.id != 0L) {
                    { action ->
                        if (!noteSaving) {
                            noteSaving = true
                            noteError = null
                            scope.launch {
                                try {
                                    actions.changeFromEditor(editing.lifecycleRef(), action)
                                    noteEditor = null
                                    noteError = null
                                    closeLinked()
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    noteError = e.message ?: "Could not change note"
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

    (writing?.taskDraft ?: linked?.task ?: taskEditor)?.let { editing ->
        TaskEditorDialog(
            initial = editing,
            initialSubtasks = if (writing != null) emptyList() else linked?.subtasks ?: taskEditorSubtasks,
            taskLists = taskLists,
            errorMessage = if (writing != null) personal.error else taskError,
            isSaving = taskSaving || moveBusy || personal.busy,
            newLinkedTask = writing != null,
            relatedRecords = { enabled ->
                if (editing.id > 0L) editorLinks(editing.lifecycleRef(), enabled)
            },
            onRequestMove = if (editing.id != 0L) ({ openCollectionMove(CollectionRecordKind.TASK, editing.id, editing.listId, editing.lifecycleRevision, editing.writeRevision) }) else null,
            onDismiss = {
                if (!taskSaving) {
                    taskEditor = null
                    taskEditorSubtasks = emptyList()
                    taskError = null
                    closeLinked()
                }
            },
            onSave = { task, subtasks ->
                if (writing != null) personal.saveLinked(writing, task = task, children = subtasks)
                else if (!taskSaving) {
                    taskSaving = true
                    taskError = null
                    scope.launch {
                        try {
                            taskRepository.saveTask(task, subtasks)
                            taskEditor = null
                            taskEditorSubtasks = emptyList()
                            taskError = null
                            closeLinked()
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
            onLifecycle = if (editing.id != 0L) {
                { action ->
                    if (!taskSaving) {
                        taskSaving = true
                        taskError = null
                        scope.launch {
                            try {
                                actions.changeFromEditor(editing.lifecycleRef(), action)
                                taskEditor = null
                                taskEditorSubtasks = emptyList()
                                taskError = null
                                closeLinked()
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                taskError = e.message ?: "Could not change task"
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
            retention = actions.retention,
            settings = settings,
            onSettingsChange = onSettingsChange,
            overviewLayout = overviewLayoutDraft,
            onOverviewLayoutChange = { overviewLayoutDraft = it },
            onOverviewLayoutSave = { saveOverviewLayout() },
            onOverviewLayoutCancel = { cancelOverviewLayout() },
            onOpenLegacyBackup = {
                legacyBackupFromSettings = true
                legacyBackupOpen = true
            },
            onBack = {
                cancelOverviewLayout()
                settingsOpen = false
            }
        )
        return
    }

    if (calendarOpen) {
        CalendarActivityScreen(
            data = activityData,
            date = runCatching { LocalDate.parse(activityDate) }.getOrDefault(LocalDate.now()),
            onDateChange = { activityDate = it.toString() },
            kind = activityKind,
            onKindChange = { activityKind = it },
            period = calendarPeriod,
            onPeriodChange = { calendarPeriod = it },
            includeArchived = includeArchived,
            onIncludeArchivedChange = { includeArchived = it },
            onOpenRecord = { openActivityRecord(it) },
            onBack = {
                calendarOpen = false
                if (tab == Tab.TODAY) restoreOverviewScroll = true
            }
        )
        return
    }

    if (fitnessOpen) {
        FitnessScreen(db = db, onBack = { fitnessOpen = false })
        return
    }

    if (insightsOpen) {
        InsightsScreen(
            db = db,
            personal = personal,
            onBack = { insightsOpen = false },
            onOpenRecord = { insightsOpen = false; openActivityRecord(it) }
        )
        return
    }

    if (linkedFile != null || (filesOpen && page == null && personalPage == null)) {
        FilesScreen(
            repository = fileRepository,
            focusId = linkedFile?.id ?: activityFileFocus,
            relatedRecords = { file, enabled ->
                val origin = RecordId.File(file.id)
                FinanceFileLinks(finance, origin, enabled) { followTransaction(origin, it) }
            },
            importOnOpen = linkedFile == null && importOnOpen,
            onImportHandled = { importOnOpen = false },
            onBack = {
                if (linkedFile != null) closeLinked()
                else {
                    filesOpen = false
                    activityFileFocus = null
                    importOnOpen = false
                }
            }
        )
        return
    }

    if (labOpen) {
        BackHandler { labOpen = false }
        LabScreen(
            db = db,
            spaceId = LAB_SPACE_ID,
            onBack = { labOpen = false },
            onOpenNote = { noteId ->
                scope.launch {
                    val note = noteDao.byId(noteId)
                    if (note != null && note.lifecycle == LifecycleState.ACTIVE && finance.repository.links.title(RecordId.Note(noteId)) != null) {
                        labOpen = false
                        openActivityRecord(RecordId.Note(noteId))
                    }
                }
            }
        )
        return
    }

    val bottomBar: @Composable (FinanceLedger.Account?) -> Unit = { account ->
        LifeBottomBar(
            selected = if (page == null && personalPage is PersonalPage.Home) Tab.EXPERIMENTS.ordinal else tab.ordinal,
            personalActions = if (page == null && personalPage is PersonalPage.Home)
                personal.quickActions(personalPage.space) else emptyList(),
            onSelect = { selectTab(Tab.entries[it]) },
            onQuickNote = { quickNote() },
            onQuickTask = { quickTask() },
            onImportFile = { personal.exit(); finance.exit(); openFiles(true) },
            onAddTransaction = if (page?.root == true) {
                { finance.open(FinancePage.Editor(null, account)) }
            } else null,
        )
    }
    if (page != null) {
        FinanceScreen(finance, page, bottomBar)
        return
    }

    if (personalPage != null) {
        PersonalScreen(personal, personalPage, bottomBar = { bottomBar(null) }) { repo, close ->
            PersonalFileImportScreen(repo, close)
        }
        return
    }

    BackHandler(enabled = actions.selection != null) {
        if (!actions.busy) actions.clearSelection()
    }
    Scaffold(
        snackbarHost = { SnackbarHost(actions.snackbar) },
        bottomBar = { bottomBar(null) },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            when (tab) {
                Tab.NOTES -> NotesCollectionScreen(
                    actions = actions,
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
                            actions = actions,
                            dao = taskDao,
                            subtaskDao = subtaskDao,
                            listDao = taskListDao,
                            selectedKey = selectedTaskKey,
                            onSelectedKeyChange = {
                                taskOpenRequestId++
                                taskLoading = false
                                taskLoadError = null
                                taskLoadErrorTask = null
                                selectedTaskKey = it
                            },
                            onOpen = { openTask(it) }
                        )
                    }
                }
                Tab.TODAY -> PersonalOverview(
                    db = db,
                    pinnedReadings = { PinnedReadings(finance.metrics) },
                    openNotes = { selectedNoteKey = "all"; selectTab(Tab.NOTES) },
                    openTasks = { selectedTaskKey = "all"; selectTab(Tab.TASKS) },
                    openTodayTasks = { selectedTaskKey = "today"; selectTab(Tab.TASKS) },
                    openFiles = { openFiles(false) },
                    activityData = activityData,
                    selectedDate = runCatching { LocalDate.parse(activityDate) }.getOrDefault(LocalDate.now()),
                    onSelectedDate = { activityDate = it.toString() },
                    onOpenCalendar = { date ->
                        overviewReturnScroll = overviewScroll.value
                        activityDate = date.toString()
                        calendarPeriod = ActivityPeriod.DAY.key
                        calendarOpen = true
                    },
                    activityKind = activityKind,
                    onActivityKindChange = { activityKind = it },
                    includeArchived = includeArchived,
                    onIncludeArchivedChange = { includeArchived = it },
                    onOpenRecord = { openActivityRecord(it) },
                    layout = overviewLayout,
                    onOpenSettings = { openSettings() },
                    scrollState = overviewScroll,
                    restoreScrollPosition = overviewReturnScroll.takeIf { restoreOverviewScroll },
                    onScrollRestored = { restoreOverviewScroll = false }
                )
                Tab.EXPERIMENTS -> PersonalMenu(
                    openFinance = { finance.open(FinancePage.Overview) },
                    openPersonal = { personal.open(PersonalPage.Home(it)) },
                    openFiles = { openFiles(false) },
                    openLab = { labOpen = true },
                    openSettings = { openSettings() },
                    openCalendar = { calendarOpen = true },
                    openFitness = { fitnessOpen = true },
                    openInsights = { insightsOpen = true },
                    openBackup = { legacyBackupFromSettings = false; legacyBackupOpen = true }
                )
            }
        }
    }
    LifecycleConfirmation(actions)
    quickTaskDraft?.let { draft ->
        val collectionLabel = draft.listId?.let { id ->
            taskLists?.let { taskMoveDestinations(it) }?.firstOrNull { it.id == id }?.label ?: "Unavailable collection"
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
    retention: RetentionRepository,
    settings: TraceSettings,
    onSettingsChange: (TraceSettings) -> Unit,
    overviewLayout: OverviewLayoutDraft,
    onOverviewLayoutChange: (OverviewLayoutDraft) -> Unit,
    onOverviewLayoutSave: () -> Unit,
    onOverviewLayoutCancel: () -> Unit,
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
        Text("Display mode", style = MaterialTheme.typography.titleMedium)
        Column(modifier = Modifier.selectableGroup()) {
            DisplayMode.values().forEach { mode ->
                val label = TraceLocalization.label(
                    TraceLocalization.displayModeSemanticKey(mode)
                ) ?: mode.stableKey
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .selectable(
                            selected = settings.displayMode == mode,
                            onClick = { onSettingsChange(settings.copy(displayMode = mode)) },
                            role = Role.RadioButton
                        ),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(
                        selected = settings.displayMode == mode,
                        onClick = null
                    )
                    Text(label)
                }
            }
        }
        Text("Accent palette", style = MaterialTheme.typography.titleMedium)
        Column(modifier = Modifier.selectableGroup()) {
            AccentPalette.values().forEach { palette ->
                val label = TraceLocalization.label(
                    TraceLocalization.accentPaletteSemanticKey(palette)
                ) ?: palette.stableKey
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .selectable(
                            selected = settings.accentPalette == palette,
                            onClick = { onSettingsChange(settings.copy(accentPalette = palette)) },
                            role = Role.RadioButton
                        ),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(
                        selected = settings.accentPalette == palette,
                        onClick = null
                    )
                    Column(
                        modifier = Modifier
                            .padding(start = 8.dp)
                            .fillMaxWidth()
                    ) {
                        Text(label)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            palette.tokens.forEach { token ->
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 12.dp)
                                        .background(swatchColor(token))
                                )
                            }
                        }
                    }
                }
            }
        }
        Text("Language", style = MaterialTheme.typography.titleMedium)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RadioButton(
                selected = true,
                onClick = null
            )
            Text(TraceLocalization.label("settings.language.english") ?: "English")
        }
        Text("System default uses English", style = MaterialTheme.typography.bodyMedium)
        OverviewLayoutSettingsSection(
            draft = overviewLayout,
            onChange = onOverviewLayoutChange,
            onSave = onOverviewLayoutSave,
            onCancel = onOverviewLayoutCancel,
        )
        TrashRetentionSettings(retention)
        Button(onClick = onOpenLegacyBackup) {
            Text("Legacy Backup")
        }
        TextButton(onClick = onBack) {
            Text("Back")
        }
    }
}

private fun swatchColor(hex: String): Color = Color(("FF$hex").toLong(16).toInt())

@Composable
private fun NotesScreen(dao: NoteDao, scope: CoroutineScope, onOpen: (Note) -> Unit) {
    val notesFlow = remember { dao.observeByLifecycle(LifecycleState.ACTIVE) }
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
                                check(dao.toggleStar(note.id, System.currentTimeMillis(), note.lifecycleRevision, note.writeRevision) == 1) { "Note is unavailable." }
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
    val tasksFlow = remember { dao.observeByLifecycle(LifecycleState.ACTIVE) }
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
                                    check(dao.toggleStar(task.id, task.lifecycleRevision, task.writeRevision) == 1) { "Task is unavailable." }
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
                                        check(dao.setStatus(task.id, StatusLogic.transition(task.status, newStatus), task.lifecycleRevision, task.writeRevision) == 1) { "Task is unavailable." }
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
    onLifecycle: ((LifecycleAction) -> Unit)?,
    onRequestMove: (() -> Unit)? = null,
    relatedRecords: (@Composable (canOpen: Boolean) -> Unit)? = null,
    newLinkedTask: Boolean = false,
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
    var pendingAction by remember { mutableStateOf<LifecycleAction?>(null) }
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
                    title = if (newLinkedTask) title else trimmedTitle,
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
                    sub.copy(title = if (newLinkedTask) sub.title else sub.title.trim(), position = index)
                }
            )
        }
    }

    var listMenuExpanded by remember(initial.id) { mutableStateOf(false) }

    fun requestBack() {
        if (isSaving) return
        if (pendingAction != null) {
            pendingAction = null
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

    val listTargets = remember(taskLists) { taskLists?.let { taskMoveDestinations(it) } }
    val selectedList = listTargets?.firstOrNull { it.id == listId }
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
                        if (onLifecycle != null) {
                            EditorLifecycleMenu { action ->
                                menuExpanded = false
                                pendingAction = action
                            }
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
                                selectedList != null -> "Collection: ${selectedList.label}"
                                else -> "Collection: Unavailable list"
                            }
                        )
                    }
                    DropdownMenu(
                        expanded = initial.id == 0L && listMenuExpanded,
                        onDismissRequest = { listMenuExpanded = false }
                    ) {
                        listTargets?.forEach { list ->
                            DropdownMenuItem(
                                text = { Text(list.label) },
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
                if (newLinkedTask) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (isSaving) StatusIcon(status)
                        else StatusSelector(status, onSelect = { status = StatusLogic.transition(status, it) })
                        Text(StatusLogic.label(status))
                    }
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
                relatedRecords?.invoke(!dirty && !isSaving)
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
                                    subtasks = if (newLinkedTask) {
                                        subtasks + Subtask(taskId = initial.id, title = newSubtask, done = false, position = subtasks.size)
                                    } else SubtaskEditLogic.add(subtasks, initial.id, newSubtask)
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

    pendingAction?.let { action ->
        if (onLifecycle != null) {
            EditorLifecycleDialog(
                action, dirty, isSaving,
                onCancel = { pendingAction = null },
                onSave = { saveDraft() },
                onLifecycle = onLifecycle,
            )
        }
    }
}
