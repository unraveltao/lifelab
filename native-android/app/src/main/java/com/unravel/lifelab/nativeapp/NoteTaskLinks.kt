package com.unravel.lifelab.nativeapp

import androidx.room.withTransaction
import java.util.UUID
import kotlinx.coroutines.flow.map

internal fun LifecycleRef.editorId(): RecordId {
    val id = key.itemId.toLong()
    require(id.toString() == key.itemId)
    return when (key.kind) {
        LifecycleKind.NOTE -> RecordId.Note(id)
        LifecycleKind.TASK -> RecordId.Task(id)
        else -> throw IllegalArgumentException("Expected a saved note or task")
    }
}

internal fun RecordId.acceptsEditorLink(target: RecordId) =
    this is RecordId.Note && target is RecordId.Task || this is RecordId.Task && target is RecordId.Note

internal data class NoteTaskLink(val id: UUID, val row: ActivityRow, val canUnlink: Boolean)
internal data class NoteTaskSnapshot(val links: List<NoteTaskLink>, val canLink: Boolean)

/** A view of the existing workspace graph, independent of the route used to reach the editor. */
internal class NoteTaskLinks(private val graph: SharedRecordLinks) {
    init { require(graph.space == LocalWorkspace.id) }

    private val db = graph.db
    private fun changes() = db.invalidationTracker.createFlow(
        "record_edges", "notes", "tasks", "note_folders", "task_lists",
    )

    private suspend fun writable(origin: LifecycleRef): Boolean =
        graph.title(origin.editorId(), write = true) != null &&
            CollectionGuard(db.lifecycleDao()).find(origin.key) == origin

    // Load just the linked originals in an editor. Only the picker enumerates all candidates.
    private suspend fun rows(origin: RecordId, targets: Collection<RecordId>?): List<ActivityRow> =
        when (origin) {
            is RecordId.Note -> {
                val tasks = targets?.mapNotNull { db.taskDao().byId((it as RecordId.Task).id) }
                    ?: db.taskDao().activeForLinks()
                personalTasks(tasks, db.taskListDao().activeForLinks())
            }
            is RecordId.Task -> {
                val notes = targets?.mapNotNull { db.noteDao().byId((it as RecordId.Note).id) }
                    ?: db.noteDao().activeForLinks()
                personalNotes(notes, db.lifecycleDao().folders())
            }
            else -> throw IllegalArgumentException("Expected a note or task")
        }

    fun observe(origin: LifecycleRef) = changes().map {
        db.withTransaction {
            val source = origin.editorId()
            val edges = graph.snapshot(source, source::acceptsEditorLink).visible
                .associate { it.related.target to it.related.linkId }
            val canLink = writable(origin)
            val linked = if (edges.isEmpty()) emptyList() else rows(source, edges.keys).map { row ->
                NoteTaskLink(edges.getValue(row.target), row, canLink && graph.access(row.target) == LinkAccess.LINKABLE)
            }
            NoteTaskSnapshot(linked, canLink)
        }
    }

    fun choices(origin: LifecycleRef) = changes().map {
        db.withTransaction {
            if (!writable(origin)) return@withTransaction emptyList<ActivityRow>()
            val source = origin.editorId()
            val linked = graph.snapshot(source, source::acceptsEditorLink).visible.mapTo(hashSetOf()) { it.related.target }
            rows(source, null).filter { it.target !in linked && graph.access(it.target) == LinkAccess.LINKABLE }
        }
    }

    private suspend fun checkSelection(origin: LifecycleRef, selected: List<ActivityRow>): RecordId {
        val source = origin.editorId()
        val targets = selected.map { it.target }
        require(selected.isNotEmpty() && targets.distinct().size == selected.size)
        val collections = CollectionGuard(db.lifecycleDao())
        collections.checkCurrent(origin)
        for (row in selected) {
            val ref = requireNotNull(row.revision)
            require(source.acceptsEditorLink(row.target) && ref.editorId() == row.target)
            collections.checkCurrent(ref)
        }
        // Collection renames can change the displayed path without editing the child.
        val current = rows(source, targets).associateBy { it.target }
        guard(selected.all { current[it.target] == it })
        return source
    }

    suspend fun linkSelection(origin: LifecycleRef, rows: List<ActivityRow>, approved: Boolean) {
        if (!approved) return
        val selected = rows.toList()
        db.withTransaction {
            val source = checkSelection(origin, selected)
            for (row in selected) graph.link(source, row.target)
        }
    }

    suspend fun unlink(origin: LifecycleRef, link: NoteTaskLink, approved: Boolean) {
        if (!approved) return
        db.withTransaction {
            val source = checkSelection(origin, listOf(link.row))
            graph.unlink(source, link.row.target, link.id)
        }
    }
}
