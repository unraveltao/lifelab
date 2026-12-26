package com.unravel.lifelab.nativeapp

/** Keep the versions that were selected, even if Room reorders or replaces the rows. */
internal data class RecordSelection(
    val filter: String,
    val kind: LifecycleKind,
    val rows: Map<LifecycleKey, LifecycleRef>,
) {
    fun toggle(ref: LifecycleRef): RecordSelection? {
        require(ref.key.kind == kind && !ref.key.isCollection)
        val next = if (ref.key in rows) rows - ref.key else rows + (ref.key to ref)
        return if (next.isEmpty()) null else copy(rows = next)
    }

    fun matches(filter: String, visible: List<LifecycleRef>): Boolean {
        if (filter != this.filter || visible.size < rows.size) return false
        return visible.count { rows[it.key] == it } == rows.size
    }

    companion object {
        fun visible(filter: String, refs: List<LifecycleRef>): RecordSelection {
            val kind = refs.first().key.kind
            require(refs.all { it.key.kind == kind && !it.key.isCollection })
            return RecordSelection(filter, kind, refs.associateBy { it.key })
        }
    }
}

internal data class TrashCollection(val ref: LifecycleRef, val label: String)

internal data class LifecycleDestinations(
    val trash: Map<LifecycleKey, TrashCollection>,
    val folders: List<NoteFolder> = emptyList(),
    val lists: List<TaskList> = emptyList(),
) {
    private val folderIds = folders.mapTo(hashSetOf()) { it.id }
    private val listIds = lists.mapTo(hashSetOf()) { it.id }

    fun needsFallback(ref: LifecycleRef): Boolean {
        val parent = ref.position.parentId ?: return false
        return when (ref.key.kind) {
            LifecycleKind.TASK -> parent !in listIds
            LifecycleKind.NOTE, LifecycleKind.FOLDER -> parent !in folderIds
            LifecycleKind.LIST -> true
        }
    }

    // Only the journal can identify the root. A prior, independent Trash may share the same parent.
    fun restoreRoot(member: LifecycleRef, owner: LifecycleKey?): TrashCollection? {
        if (owner == null && !member.key.isCollection) return null
        val expected = when (member.key.kind) {
            LifecycleKind.NOTE, LifecycleKind.FOLDER -> LifecycleKind.FOLDER
            LifecycleKind.TASK, LifecycleKind.LIST -> LifecycleKind.LIST
        }
        if (owner == null) throw LifecycleConflict("Missing collection history.")
        val root = trash[owner] ?: throw LifecycleConflict("The owning collection is unavailable.")
        guard(root.ref.key == owner && owner.kind == expected &&
            root.ref.position.state.lifecycle == LifecycleState.TRASH)
        if (member.key == owner) guard(root.ref == member)
        return root
    }
}

internal fun LifecycleReceipt.description(verb: String): String {
    val count = changed.size
    val result = if (count == 1) verb else "$verb · $count items"
    if (restoredAtTopLevel.isEmpty()) return result
    val where = when {
        restoredAtTopLevel.any { it.isCollection } -> "at the top level"
        changed.any { it.key in restoredAtTopLevel && it.position.state.lifecycle == LifecycleState.ARCHIVED } ->
            "in Archive without a collection"
        else -> "in Inbox"
    }
    return "$result · ${restoredAtTopLevel.size} $where"
}

internal fun retentionLabel(policy: TrashRetention, estimate: RetentionEstimate?): String = when {
    policy == TrashRetention.NEVER -> "Retention off"
    estimate == null -> "No trusted estimate"
    estimate.due -> "Review due · kept in Trash"
    estimate.remainingDays == 1 -> "1 day until review"
    else -> "${estimate.remainingDays} days until review"
}

internal fun trashCollections(rows: List<TrashCollection>): Map<LifecycleKey, TrashCollection> {
    val duplicates = rows.groupingBy { it.label }.eachCount()
    return rows.associate { row ->
        val label = row.label
        val displayed = if (label.isBlank() || duplicates.getValue(label) > 1) {
            row.copy(label = "$label [${row.ref.key.itemId}]")
        } else row
        row.ref.key to displayed
    }
}

internal fun taskMoveDestinations(lists: List<TaskList>): List<MoveDestination> {
    val active = CollectionLogic.eligibleLists(lists)
    val counts = active.groupingBy { it.name }.eachCount()
    return listOf(MoveDestination(null, "Inbox")) + active.map { list ->
        val label = if (list.name.isBlank() || list.name == "Inbox" || counts.getValue(list.name) > 1)
            "${list.name} [${list.id}]" else list.name
        MoveDestination(list.id, label)
    }
}
