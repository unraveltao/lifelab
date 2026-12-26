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
import androidx.room.withTransaction
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map

internal data class FinanceLocalEditor(
    val note: Note? = null,
    val task: Task? = null,
    val subtasks: List<Subtask> = emptyList(),
)

internal suspend fun SharedRecordLinks.readEditor(target: RecordId, via: RelatedRecord? = null): FinanceLocalEditor =
    db.withTransaction {
        require(target is RecordId.Note || target is RecordId.Task)
        if (via != null) {
            require(space == LocalWorkspace.id && target.acceptsEditorLink(via.target))
            check(snapshot(target) { it == via.target }.visible.any { it.related == via })
        } else checkNotNull(title(target))
        when (target) {
            is RecordId.Note -> FinanceLocalEditor(note = checkNotNull(db.noteDao().byId(target.id)))
            is RecordId.Task -> FinanceLocalEditor(task = checkNotNull(db.taskDao().byId(target.id)),
                subtasks = db.subtaskDao().getForTask(target.id))
            else -> error("Unsupported editor")
        }
    }

/** Capture one active version per visit. Never rebase a dirty editor on a flow emission. */
@Composable
internal fun loadFinanceEditor(state: FinanceState, page: FinancePage.Local): FinanceLocalEditor? {
    val result by key(page) {
        produceState<Result<FinanceLocalEditor>?>(null, page) {
            value = try {
                // An already visited original remains a valid Back destination after unlink.
                val editor = state.repository.links.readEditor(page.target, page.via.takeUnless { page.opened })
                page.opened = true
                Result.success(editor)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
        }
    }
    val loaded = result?.getOrNull()
    if (loaded == null) {
        BackHandler(onBack = state::back)
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp)) {
            TextButton(onClick = state::back) { Text("Back") }
            if (result == null) LinearProgressIndicator() else Text("This record is unavailable.")
        }
    }
    return loaded
}

private enum class LinkType(val label: String) { FILE("Files"), NOTE("Notes"), TASK("Tasks") }
private data class LinkOption(val id: RecordId, val title: String, val context: String)

private fun LifeDatabase.linkOptions(type: LinkType): Flow<List<LinkOption>> {
    val active = LifecycleState.ACTIVE
    return when (type) {
        LinkType.FILE -> storedFileDao().observeAll().map { files ->
            files.filter { it.id.isNotBlank() }.map { LinkOption(RecordId.File(it.id), it.displayName, "${it.byteCount} bytes · ${it.id}") }
        }
        LinkType.NOTE -> combine(noteDao().observeByLifecycle(active), noteFolderDao().observeByLifecycle(active)) { notes, folders ->
            val eligible = CollectionLogic.eligibleFolders(folders).associateBy { it.id }
            notes.filter { it.id > 0 && it.lifecycleRef().position.isActive() && (it.folderId == null || it.folderId in eligible) }
                .map { LinkOption(RecordId.Note(it.id), it.title.ifBlank { "Untitled" },
                    (eligible[it.folderId]?.name ?: "Inbox") + " · #${it.id}") }
        }
        LinkType.TASK -> combine(taskDao().observeByLifecycle(active), taskListDao().observeByLifecycle(active)) { tasks, lists ->
            val eligible = CollectionLogic.eligibleLists(lists).associateBy { it.id }
            tasks.filter { it.id > 0 && it.lifecycleRef().position.isActive() && (it.listId == null || it.listId in eligible) }
                .map { LinkOption(RecordId.Task(it.id), it.title.ifBlank { "Untitled" },
                    (eligible[it.listId]?.name ?: "Inbox") + " · #${it.id}") }
        }
    }
}

private fun RecordId.label(title: String) = when (this) {
    is RecordId.Note -> "Note · " + title.ifBlank { "Untitled" }
    is RecordId.Task -> "Task · " + title.ifBlank { "Untitled" }
    is RecordId.File -> "File · $title"
    else -> title
}

@Composable
internal fun FinanceLinkPicker(
    db: LifeDatabase,
    existing: Set<RecordId>,
    cancel: () -> Unit,
    select: (RecordId, String) -> Unit,
) {
    var type by remember { mutableStateOf(LinkType.FILE) }
    var search by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = cancel,
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text("Link a record") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FinanceChoices(LinkType.entries, type, { it.label }) { type = it; search = "" }
                OutlinedTextField(search, { search = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Search") })
                FinanceRead(db, type, existing, source = {
                    combine(db.linkOptions(type), snapshotFlow { search.trim() }) { rows, query ->
                        rows.filter { it.id !in existing && (it.title.contains(query, true) || it.context.contains(query, true)) }
                    }
                }) { rows ->
                    if (rows.isEmpty()) FinanceCaption("No matching records available.")
                    LazyColumn(Modifier.heightIn(max = 320.dp)) {
                        items(rows, key = { it.id.orderKey }) { row ->
                            FinanceRow(row.title, row.context) { select(row.id, row.id.label(row.title)) }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = cancel) { Text("Cancel") } },
    )
}

@Composable
internal fun TransactionLinks(state: FinanceState, origin: RecordId.Domain, links: List<FinanceRelation>) {
    var picking by remember { mutableStateOf(false) }
    var remove by remember { mutableStateOf<FinanceRelation?>(null) }
    val repository = state.repository.links
    if (links.isEmpty()) FinanceCaption("No visible links.")
    links.forEach { link ->
        val target = link.related.target
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                FinanceRow(target.label(link.title), "Open record", !state.busy) { state.open(FinancePage.Local(target)) }
            }
            TextButton(onClick = { remove = link }, enabled = !state.busy) { Text("Unlink") }
        }
    }
    OutlinedButton(onClick = { picking = true }, enabled = !state.busy, modifier = Modifier.heightIn(min = 48.dp)) {
        Text("Link a receipt, note or task")
    }
    if (picking) FinanceLinkPicker(state.db, links.map { it.related.target }.toSet(), { picking = false }) { target, _ ->
        picking = false
        state.perform("Could not link. Check that both records are still available.") {
            repository.link(origin, target)
        }
    }
    remove?.let { relation ->
        val target = relation.related.target
        FinanceConfirm("Unlink record?", target.label(relation.title) + " will remain in your workspace.",
            "Unlink", { remove = null }) {
            remove = null
            state.perform("Could not unlink. Check whether the link has changed.") {
                repository.unlink(origin, target, relation.related.linkId)
            }
        }
    }
}

internal fun FinanceState.transactionBacklinks(origin: RecordId) =
    repository.links.observeState(origin) { target ->
        target is RecordId.Domain && target.kind == DomainRecordKind.FINANCE_TRANSACTION
    }.map { it.visible }

@Composable
internal fun FinanceBacklinks(
    state: FinanceState,
    origin: RecordId,
    enabled: Boolean,
    open: (RecordId.Domain) -> Unit,
) {
    FinanceRead(origin, showProgress = false, source = { state.transactionBacklinks(origin) }) { rows ->
        if (rows.isNotEmpty()) {
            FinanceHeading("Linked transactions")
            if (!enabled) FinanceCaption("Save and reopen to follow links.")
            if (origin is RecordId.Note) LinkedMonthSummary(state, rows)
            rows.forEach { row ->
                val target = row.related.target as? RecordId.Domain
                if (target != null) FinanceRow(row.title, "Open transaction", enabled) { open(target) }
            }
        }
    }
}

@Composable
internal fun FinanceFileLinks(
    state: FinanceState,
    file: RecordId.File,
    enabled: Boolean,
    open: (RecordId.Domain) -> Unit,
) {
    var expanded by remember(file) { mutableStateOf(false) }
    TextButton(onClick = { expanded = true }, enabled = enabled) { Text("Links") }
    if (expanded) AlertDialog(onDismissRequest = { expanded = false },
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text("Linked transactions") },
        text = {
            FinanceRead(file, source = { state.repository.links.observe(file) }) { rows ->
                if (rows.isEmpty()) Text("No linked transactions.")
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    items(rows) { row ->
                        val target = row.related.target as? RecordId.Domain
                        if (target != null) FinanceRow(row.title, "Open transaction", enabled) {
                            expanded = false
                            open(target)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { expanded = false }) { Text("Close") } })
}

// Scope the scan to transactions with live edges. Resolve visibility and titles through SharedRecordLinks.
internal fun FinanceState.linkedNotes(limit: Int = Int.MAX_VALUE) = db.invalidationTracker.createFlow(
    "record_edges", "finance_revisions", "notes", "note_folders",
).map {
    db.withTransaction {
        val notes = linkedMapOf<RecordId.Note, String>()
        for (id in db.financeDao().linkedIds(repository.spaceId)) {
            for (relation in repository.links.relatedTo(transactionRef(repository.spaceId, id))) {
                val target = relation.related.target
                if (target is RecordId.Note) notes[target] = relation.title
                if (notes.size >= limit) return@withTransaction notes.toList()
            }
        }
        notes.toList()
    }
}

@Composable
internal fun LinkedNotesPreview(state: FinanceState) {
    FinanceRead(state, source = { state.linkedNotes(limit = 3) }) { notes ->
        notes.forEach { (id, title) ->
            FinanceRow(title.ifBlank { "Untitled" }, "Note #${id.id}") { state.open(FinancePage.Local(id)) }
        }
    }
}

@Composable
internal fun FinanceNotes(state: FinanceState) {
    FinanceRead(state, source = { state.linkedNotes() }) { notes ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp)) {
            if (notes.isEmpty()) item { FinanceCaption("Open a transaction to link a note or write a monthly review.") }
            items(notes, key = { it.first.id }) { (id, title) ->
                FinanceRow(title.ifBlank { "Untitled" }, "Open note #${id.id}") { state.open(FinancePage.Local(id)) }
                HorizontalDivider()
            }
        }
    }
}
