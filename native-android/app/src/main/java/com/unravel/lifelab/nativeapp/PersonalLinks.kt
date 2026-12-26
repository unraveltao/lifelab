package com.unravel.lifelab.nativeapp

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.room.withTransaction
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map

// Capture a clean editor once per visit. Never refresh its revision under a dirty draft.
@Composable
internal fun loadPersonalEditor(state: PersonalState, page: PersonalPage.Local): FinanceLocalEditor? {
    val load by key(page) {
        produceState<Result<FinanceLocalEditor>?>(null, page) {
            value = try {
                Result.success(state.repository(page.space).links.readEditor(page.target))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
        }
    }
    val editor = load?.getOrNull()
    if (editor == null) {
        BackHandler(onBack = state::back)
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp)) {
            TextButton(state::back) { Text("Back") }
            if (load == null) LinearProgressIndicator() else Text("This record is unavailable.")
        }
    }
    return editor
}

@Composable
internal fun PersonalBacklinks(
    state: PersonalState, origin: RecordId, enabled: Boolean, open: (PersonalSpace, RecordId) -> Unit,
) {
    PersonalSpace.entries.forEach { space ->
        FinanceRead(origin, space, showProgress = false, source = { state.repository(space).links.observe(origin) }) { rows ->
            val visible = rows.filter { space.accepts(it.related.target) }
            if (visible.isNotEmpty()) {
                FinanceHeading("Linked · ${space.title}")
                if (!enabled) FinanceCaption("Save and reopen to follow links.")
                visible.forEach { link ->
                    val target = link.related.target
                    val caption = (target as? RecordId.Domain)?.kind?.personalLabel() ?: "Open space"
                    PersonalRow(link.title, caption, enabled = enabled) { open(space, target) }
                }
            }
        }
    }
}

internal fun personalNotes(notes: List<Note>, folders: List<NoteFolder>): List<ActivityRow> {
    val tree = NoteFolderTree.build(CollectionLogic.eligibleFolders(folders))
    return notes.mapNotNull { note ->
        if (note.id <= 0 || !note.lifecycleRef().position.isActive()) return@mapNotNull null
        val folder = if (note.folderId == null) "Inbox" else
            tree.rowFor(note.folderId)?.let { NoteFolderMoveUi.displayPath(it) } ?: return@mapNotNull null
        ActivityRow(RecordId.Note(note.id), note.title.ifBlank { "Untitled" },
            "Note · $folder · #${note.id}\nUpdated ${recordedTimestamp(note.updatedAt)}", "Note",
            ActivityGroup.NOTES, timestamp = note.updatedAt, search = note.body, revision = note.lifecycleRef())
    }
}

internal fun personalTasks(tasks: List<Task>, lists: List<TaskList>): List<ActivityRow> {
    val destinations = taskMoveDestinations(lists).associate { it.id to it.label }
    val rows = CollectionLogic.partitionTasksByCompletion(tasks)
    return (rows.open + rows.completed).mapNotNull { task ->
        if (task.id <= 0 || !task.lifecycleRef().position.isActive()) return@mapNotNull null
        val list = destinations[task.listId] ?: return@mapNotNull null
        ActivityRow(RecordId.Task(task.id), task.title.ifBlank { "Untitled" },
            "Task · $list · #${task.id} · ${StatusLogic.label(task.status)}", "Task",
            ActivityGroup.TASKS, search = task.summary + "\n" + task.body, taskStatus = task.status, revision = task.lifecycleRef())
    }
}

private fun LifeDatabase.options(type: PickType): Flow<List<ActivityRow>> {
    val active = LifecycleState.ACTIVE
    return when (type) {
        PickType.NOTES -> combine(noteDao().observeByLifecycle(active), noteFolderDao().observeByLifecycle(active)) {
            notes, folders -> personalNotes(notes, folders)
        }
        PickType.TASKS -> combine(taskDao().observeByLifecycle(active), taskListDao().observeByLifecycle(active)) {
            tasks, lists -> personalTasks(tasks, lists)
        }
        // Only the explicit local file picker enumerates workspace file metadata.
        PickType.FILES -> storedFileDao().observeAll().map { files ->
            files.filter { it.id.isNotBlank() }.map { file ->
                ActivityRow(RecordId.File(file.id), file.displayName,
                    "${file.byteCount} bytes · Imported ${recordedTimestamp(file.importedAt)} · ${file.id}",
                    "File", ActivityGroup.FILES, file = file)
            }
        }
    }
}

// The shared graph resolves both directions and checks the current parent and collection.
// No file metadata or file grant is needed to discover related notes and tasks.
internal fun PersonalState.relatedActivity(space: PersonalSpace): Flow<List<ActivityRow>> {
    val changes = db.invalidationTracker.createFlow("record_edges", "personal_revisions", "personal_batches",
        "metric_display", "metric_readings")
    val graph = repository(space).links
    return combine(db.options(PickType.NOTES), db.options(PickType.TASKS), changes) { notes, tasks, _ ->
        db.withTransaction {
            val candidates = db.financeDao().liveEndpoints(space.id).toHashSet()
            (notes + tasks).filter { row ->
                row.target.orderKey in candidates &&
                    graph.relatedTo(row.target).any { space.accepts(it.related.target) }
            }
        }
    }
}

internal fun PersonalState.timeline(
    space: PersonalSpace, section: RecordSection, lifecycle: String,
): Flow<List<ActivityRow>> {
    val repo = repository(space)
    val kinds = section.kinds(space)
    val entries = repo.observe(lifecycle).map { rows ->
        rows.filter { it.entry.detail.kind in kinds }.map { it.activity() }
    }
    if (section != RecordSection.ALL || lifecycle != LifecycleState.ACTIVE) return entries.map { it.inTimelineOrder() }
    return combine(entries, repo.metrics.observe(), relatedActivity(space)) { records, metrics, related ->
        val active = metrics.definitions.filterNot { it.archived }.mapTo(hashSetOf()) { it.id }
        val readings = metrics.observations.filter { it.definition.id in active }.map { it.activity() }
        (records + readings + related).inTimelineOrder()
    }
}

@Composable
internal fun RelatedSummary(state: PersonalState, space: PersonalSpace, origin: RecordId) {
    HorizontalDivider()
    PersonalRow("Related records", "Create or link a note or task, or link a file") {
        state.open(PersonalPage.Links(space, origin))
    }
    val grants = state.files(origin)
    FinanceRead(origin, grants, source = { state.visibleLinks(space, origin, grants) }) { snapshot ->
        snapshot.visible.take(3).forEach { link -> LinkedItem(state, space, origin, link) }
        if (snapshot.unavailableCount > 0) FinanceCaption("Some linked records are currently unavailable.")
    }
}

private fun RecordId.linkLabel(): String = when (this) {
    is RecordId.Note -> "Note #$id"
    is RecordId.Task -> "Task #$id"
    is RecordId.File -> "Local file"
    is RecordId.Domain -> kind.personalLabel()
    is RecordId.Space -> "Space"
}

private fun PersonalState.visibleLinks(space: PersonalSpace, origin: RecordId, files: Map<RecordId.File, java.util.UUID>):
    Flow<LinkSnapshot> {
    val graph = if (files.isEmpty()) repository(space).links else
        PersonalRepository(db, space, space.filePermission(origin, files.keys)).links
    return graph.observeState(origin).map { snapshot ->
        snapshot.copy(visible = snapshot.visible.filter { link ->
            val file = link.related.target as? RecordId.File
            file == null || files[file] == link.related.linkId
        })
    }
}

@Composable
private fun LinkedItem(state: PersonalState, space: PersonalSpace, origin: RecordId, link: LinkedRecord) {
    val target = link.related.target
    PersonalRow(link.title.ifBlank { "Untitled" }, target.linkLabel(), enabled = !state.busy) {
        if (target is RecordId.File) state.open(PersonalPage.File(space, origin, target, link.related.linkId))
        else state.follow(space, target)
    }
}

@Composable
internal fun PersonalLinks(state: PersonalState, page: PersonalPage.Links) {
    val space = page.space
    val origin = page.origin
    val granted = state.files(origin)
    var remove by remember { mutableStateOf<LinkedRecord?>(null) }
    val enabled = !state.busy
    FinanceRead(page, granted, source = { state.visibleLinks(space, origin, granted) }) { snapshot ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp)) {
            item {
                FinanceCaption(if (origin is RecordId.Space) "Linked directly to ${space.title}" else
                    "Linked to this record in ${space.title}")
                PersonalRow("New linked note", enabled = enabled) { state.open(PersonalPage.Write(space, origin, false)) }
                PersonalRow("New linked task", enabled = enabled) { state.open(PersonalPage.Write(space, origin, true)) }
                HorizontalDivider()
                FinanceHeading("Link existing")
                PickType.entries.forEach { type ->
                    PersonalRow(type.title, enabled = enabled) { state.open(PersonalPage.Pick(space, origin, type)) }
                }
                FinanceCaption("File access lasts for this session. Choose the same file again to view an existing link.")
                HorizontalDivider()
                FinanceHeading("Linked here")
                if (snapshot.visible.isEmpty()) FinanceCaption("No visible links.")
                if (snapshot.unavailableCount > 0) FinanceCaption("Some records are currently unavailable.")
            }
            items(snapshot.visible, key = { it.related.linkId }) { link ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { LinkedItem(state, space, origin, link) }
                    TextButton({ remove = link }, enabled = enabled) { Text("Unlink") }
                }
            }
        }
    }
    remove?.let { link ->
        FinanceConfirm("Unlink record?", "${link.title.ifBlank { "Untitled" }} will remain in your workspace.",
            "Unlink", { remove = null }) {
            remove = null
            state.unlink(space, origin, link.related)
        }
    }
}

@Composable
internal fun PersonalFile(state: PersonalState, page: PersonalPage.File) {
    val grants = state.files(page.origin)
    BackHandler(onBack = state::back)
    FinanceRead(page, grants, source = { state.visibleLinks(page.space, page.origin, grants) }) { snapshot ->
        if (snapshot.visible.any { it.related == RelatedRecord(page.edge, page.file) }) {
            FilesScreen(remember(state.db) { StoredFileRepository(state.db) }, importOnOpen = false,
                onImportHandled = {}, onBack = state::back, focusId = page.file.id)
        } else Column(Modifier.safeDrawingPadding().padding(16.dp)) {
            TextButton(state::back) { Text("Back") }
            Text("File unavailable.")
        }
    }
}

/** A stale record cancels the whole selection. The original folder, list and status never change. */
internal suspend fun LifeDatabase.linkSelection(
    space: PersonalSpace, origin: RecordId, type: PickType, rows: List<ActivityRow>,
) = withTransaction {
    require(space.accepts(origin) && rows.isNotEmpty() && rows.distinctBy { it.target }.size == rows.size)
    val guard = CollectionGuard(lifecycleDao())
    val links = PersonalRepository(this@linkSelection, space).links
    for (row in rows) {
        val target = row.target
        val expected = when {
            target is RecordId.Note && type == PickType.NOTES -> LifecycleKey(LifecycleKind.NOTE, target.id.toString())
            target is RecordId.Task && type == PickType.TASKS -> LifecycleKey(LifecycleKind.TASK, target.id.toString())
            else -> throw IllegalArgumentException("Unsupported selection")
        }
        val ref = requireNotNull(row.revision)
        require(ref.key == expected)
        guard.checkCurrent(ref)
        links.link(origin, target)
    }
}

@Composable
internal fun PersonalPicker(state: PersonalState, page: PersonalPage.Pick) {
    val granted = state.files(page.origin)
    FinanceRead(page, granted, source = {
        combine(state.db.options(page.type), state.visibleLinks(page.space, page.origin, granted)) { choices, links ->
            val linked = links.visible.mapTo(hashSetOf()) { it.related.target }
            choices.filterNot { it.target in linked }
        }
    }) { choices ->
        RecordPicker(choices, page.query, { page.query = it }, page.selected, { page.selected = it },
            state.busy, page.space.title, file = page.type == PickType.FILES,
            onStale = { state.error = "Selection changed. Choose again." }) { rows ->
            state.link(page, rows)
        }
    }
}

@Composable
internal fun RecordPicker(
    choices: List<ActivityRow>, query: String, onQuery: (String) -> Unit,
    selected: Map<RecordId, ActivityRow>, onSelection: (Map<RecordId, ActivityRow>) -> Unit,
    busy: Boolean, destination: String, file: Boolean = false,
    onStale: () -> Unit, onLink: (List<ActivityRow>) -> Unit,
) {
    var confirming by remember { mutableStateOf<List<ActivityRow>?>(null) }
    val visible = remember(choices, query) { choices.filter { it.matches(null, query) } }
    val (completed, active) = visible.partition { it.taskStatus == StatusLogic.DONE }
    val stale = selected.values.any { it !in choices }
    fun toggle(row: ActivityRow) {
        if (file) confirming = listOf(row)
        else onSelection(if (row.target in selected) selected - row.target else selected + (row.target to row))
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        OutlinedTextField(query, onQuery, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Search") })
        if (file) FinanceCaption("Choose one file from Files. Only a confirmed selection can be linked.")
        else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${selected.size} selected", Modifier.weight(1f))
                TextButton({ onSelection(emptyMap()) }, enabled = !busy && selected.isNotEmpty()) { Text("Clear") }
                Button({ confirming = selected.values.toList() },
                    enabled = !busy && selected.isNotEmpty() && !stale) { Text("Link selected") }
            }
            if (stale) Text("Selection changed. Clear and choose again.", color = MaterialTheme.colorScheme.error)
        }
        LazyColumn(Modifier.weight(1f)) {
            if (visible.isEmpty()) item { FinanceCaption("No matching records available.") }
            items(active, key = { it.target.orderKey }) { row ->
                PickRow(row, !busy, if (file) null else row.target in selected) { toggle(row) }
            }
            if (completed.isNotEmpty()) {
                item { HorizontalDivider(); FinanceHeading("Completed") }
                items(completed, key = { it.target.orderKey }) { row ->
                    PickRow(row, !busy, row.target in selected) { toggle(row) }
                }
            }
        }
    }
    confirming?.let { rows ->
        if (rows.any { it !in choices }) {
            LaunchedEffect(rows) {
                confirming = null
                onStale()
            }
            return@let
        }
        val detail = if (file) "Allow only this file for this link in $destination for the current session?"
            else "The originals stay in their collections. Their status will not change."
        val examples = rows.take(5).joinToString("\n") { it.title.take(80) }
        val summary = if (file) "${rows.single().title}\n${rows.single().caption}" else
            examples + if (rows.size > 5) "\n… and ${rows.size - 5} more" else ""
        FinanceConfirm(if (file) "Allow and link file?" else "Link ${rows.size} to $destination?",
            "$summary\n\n$detail", if (file) "Allow and link" else "Link", { confirming = null }) {
            confirming = null
            if (!busy && rows.all { it in choices }) onLink(rows) else onStale()
        }
    }
}

@Composable
private fun PickRow(row: ActivityRow, enabled: Boolean, selected: Boolean?, pick: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) { PersonalRow(row.title, row.caption, row.taskStatus, enabled, pick) }
        if (selected != null) Checkbox(selected, { pick() }, enabled = enabled,
            modifier = Modifier.size(48.dp).semantics { contentDescription = "Select ${row.title}" })
    }
}
