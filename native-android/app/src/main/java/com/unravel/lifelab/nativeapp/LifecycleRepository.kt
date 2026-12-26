package com.unravel.lifelab.nativeapp

import androidx.room.withTransaction

/**
 * Each command commits one immutable journal entry and all its row changes together.
 * A conflict throws out of withTransaction, including a zero-row CAS late in a batch.
 */
class LifecycleRepository(
    private val db: LifeDatabase,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val dao = db.lifecycleDao()

    /** For a Trash row, identify its owning folder/list. Null denotes standalone trash. */
    suspend fun trashOwner(ref: LifecycleRef): LifecycleKey? = db.withTransaction {
        CollectionGuard(dao).checkCurrent(ref)
        guard(ref.position.state.lifecycle == LifecycleState.TRASH)
        ownerOf(ref)
    }

    private suspend fun ownerOf(ref: LifecycleRef): LifecycleKey? {
        // Schema 6 had no journal. Never infer a tree from a coincident timestamp.
        val member = latest(ref.key) ?: return null
        guard(member.after == ref.position)
        return event(member.eventId).root
    }

    suspend fun change(
        selected: List<LifecycleRef>,
        action: LifecycleAction,
        fallback: RestoreFallback = RestoreFallback.REQUIRE_ORIGINAL,
    ): LifecycleReceipt {
        val selection = records(selected)
        return db.withTransaction {
            val collections = CollectionGuard(dao)
            val now = clock()
            val changes = selection.map { ref ->
                collections.checkCurrent(ref)
                if (action == LifecycleAction.RESTORE) {
                    guard(ownerOf(ref) == null, "Restore the owning collection instead.")
                }
                val restoring = action == LifecycleAction.RESTORE || action == LifecycleAction.UNARCHIVE
                val parent = collections.destination(ref, if (restoring) fallback else RestoreFallback.REQUIRE_ORIGINAL)
                transition(ref, action, now, parent)
            }
            commit(action.name, now, changes)
        }
    }

    suspend fun move(selected: List<LifecycleRef>, target: String?): LifecycleReceipt {
        val selection = records(selected)
        return db.withTransaction {
            val collections = CollectionGuard(dao)
            guard(collections.eligible(selection.first().key.kind, target), "Destination is unavailable.")
            val changes = selection.mapNotNull { ref ->
                collections.checkCurrent(ref)
                val current = ref.position
                guard(current.isActive() && collections.eligible(ref.key.kind, current.parentId))
                if (current.parentId == target) null else moveChange(ref, target)
            }
            commit(MOVE, clock(), changes)
        }
    }

    suspend fun previewTrash(root: LifecycleRef): TrashPreview =
        db.withTransaction { CollectionGuard(dao).preview(root) }

    suspend fun trash(preview: TrashPreview): LifecycleReceipt = db.withTransaction {
        val current = CollectionGuard(dao).preview(preview.root)
        guard(current.members == preview.members && current.ancestors == preview.ancestors,
            "The collection changed. Preview it again.")
        val now = clock()
        val changes = current.members.mapNotNull { (key, position) ->
            if (position.state.lifecycle == LifecycleState.TRASH) null
            else transition(LifecycleRef(key, position), LifecycleAction.TRASH, now)
        }
        commit(LifecycleAction.TRASH.name, now, changes, current.root.key)
    }

    // The old dialogs cannot confirm a subtree. Never silently include unseen rows.
    internal suspend fun trashEmpty(root: LifecycleRef) {
        val preview = previewTrash(root)
        guard(preview.members.size == 1, "Preview the collection and its contents before moving it to Trash.")
        trash(preview)
    }

    suspend fun restoreCollection(
        root: LifecycleRef,
        fallback: RestoreFallback = RestoreFallback.REQUIRE_ORIGINAL,
    ): LifecycleReceipt = db.withTransaction {
        val collections = CollectionGuard(dao)
        collections.checkCurrent(root)
        guard(root.key.isCollection && root.position.state.lifecycle == LifecycleState.TRASH)
        val owner = latest(root.key) ?: throw LifecycleConflict("Missing collection history.")
        val event = event(owner.eventId)
        guard(event.root == root.key, "Restore the owning collection instead.")
        val members = members(event)
        collections.checkScope(root, members)
        val parent = collections.destination(root, fallback)
        val now = clock()
        val changes = members.map { member ->
            val ref = LifecycleRef(member.key, member.after)
            transition(ref, LifecycleAction.RESTORE, now, if (ref.key == root.key) parent else ref.position.parentId)
        }
        commit(LifecycleAction.RESTORE.name, now, changes, root.key)
    }

    suspend fun undo(eventId: Long): LifecycleReceipt = db.withTransaction {
        val event = event(eventId)
        guard(event.undoOf == null, "Undo cannot be replayed.")
        val members = members(event)
        val collections = CollectionGuard(dao)
        val root = event.root
        if (root != null) {
            val row = members.singleOrNull { it.key == root } ?: throw LifecycleConflict("Missing collection root.")
            collections.checkScope(LifecycleRef(root, row.after), members)
        }
        val changes = members.map { member ->
            val key = member.key
            val ref = collections.find(key) ?: throw LifecycleConflict("Record is unavailable.")
            val current = ref.position
            guard(current.validated() && latest(key) == member)
            if (root == null || root == key) {
                guard(collections.eligible(key.kind, member.before.parentId))
            }
            if (event.action == MOVE) {
                // Text and status edits are independent. A subsequent move, even A→B→A,
                // has a different journal entry and invalidates this token.
                guard(current.isActive() && current.state == member.after.state &&
                    current.parentId == member.after.parentId && current.writeRevision >= member.after.writeRevision &&
                    collections.eligible(key.kind, current.parentId))
                moveChange(ref, member.before.parentId)
            } else {
                guard(current == member.after && current.state.lifecycleRevision < Int.MAX_VALUE)
                val prior = member.before.state.copy(lifecycleRevision = current.state.lifecycleRevision + 1)
                val next = current.copy(state = prior, parentId = member.before.parentId)
                guard(next.validated())
                Change(ref, next)
            }
        }
        commit("UNDO", clock(), changes, root, eventId)
    }

    private suspend fun CollectionGuard.checkScope(root: LifecycleRef, members: List<LifecycleMember>) {
        checkCurrent(root)
        val rows = scope(root)
        val owned = members.associate { it.key to it.after }
        for (member in members) {
            guard(rows[member.key] == member.after && latest(member.key) == member)
        }
        // Independent trash may still be present or may have been restored elsewhere.
        // A newly added live child must never be captured by Undo of a restore.
        guard(rows.all { (key, value) -> key in owned || value.state.lifecycle == LifecycleState.TRASH })
    }

    private suspend fun CollectionGuard.destination(ref: LifecycleRef, fallback: RestoreFallback): String? {
        if (eligible(ref.key.kind, ref.position.parentId)) return ref.position.parentId
        guard(fallback == RestoreFallback.ALLOW_TOP_LEVEL,
            "Original collection is unavailable. Confirm a top-level restore.")
        return null
    }

    private fun records(selected: List<LifecycleRef>): List<LifecycleRef> {
        val copy = selected.toList()
        guard(copy.isNotEmpty() && !copy.first().key.isCollection &&
            copy.all { it.key.kind == copy.first().key.kind } && copy.distinctBy { it.key }.size == copy.size,
            "Select distinct records of one kind.")
        return copy
    }

    private data class Change(val ref: LifecycleRef, val after: LifecyclePosition)

    private fun moveChange(ref: LifecycleRef, target: String?): Change {
        val position = ref.position
        guard(position.writeRevision < Long.MAX_VALUE)
        return Change(ref, position.copy(parentId = target, writeRevision = position.writeRevision + 1))
    }

    private fun transition(
        ref: LifecycleRef,
        action: LifecycleAction,
        now: Long,
        parent: String? = ref.position.parentId,
    ): Change {
        val next = LifecycleLogic.apply(ref.position.state, action, now)
            ?: throw LifecycleConflict("Invalid lifecycle transition.")
        return Change(ref, ref.position.copy(state = next, parentId = parent))
    }

    private suspend fun latest(key: LifecycleKey) = dao.latest(key.kind, key.itemId)

    private suspend fun event(id: Long) = dao.event(id) ?: throw LifecycleConflict("Event is unavailable.")

    private suspend fun members(event: LifecycleEvent): List<LifecycleMember> {
        val members = dao.members(event.eventId)
        guard(members.isNotEmpty() && members.size == event.memberCount, "Incomplete event.")
        return members
    }

    private suspend fun commit(
        action: String,
        now: Long,
        changes: List<Change>,
        root: LifecycleKey? = null,
        undoOf: Long? = null,
    ): LifecycleReceipt {
        guard(now > 0 && changes.isNotEmpty(), "No eligible change.")
        val eventId = dao.insertEvent(LifecycleEvent(
            action = action, occurredAt = now, root = root, memberCount = changes.size, undoOf = undoOf
        ))
        guard(eventId > 0, "Could not record the lifecycle event.")
        val members = changes.map { (ref, after) ->
            val member = LifecycleMember(eventId, ref.key, ref.position, after)
            guard(applyMember(member) == 1)
            member
        }
        dao.insertMembers(members)
        guard(dao.memberCount(eventId) == members.size, "Incomplete lifecycle event.")
        val fallback = if (action == LifecycleAction.RESTORE.name || action == LifecycleAction.UNARCHIVE.name) {
            members.filter { it.before.parentId != it.after.parentId }.map { it.key }.toSet()
        } else emptySet()
        return LifecycleReceipt(eventId, members.map { LifecycleRef(it.key, it.after) }, fallback)
    }

    private suspend fun applyMember(member: LifecycleMember): Int {
        val id = member.key.itemId
        val before = member.before
        val after = member.after
        val old = before.state
        val next = after.state
        return when (member.key.kind) {
            LifecycleKind.NOTE -> dao.changeNote(
                id.toLong(), old.lifecycle, old.lifecycleRevision, old.trashedAt, old.trashOrigin,
                before.parentId, before.writeRevision, next.lifecycle, next.lifecycleRevision, next.trashedAt,
                next.trashOrigin, after.parentId, after.writeRevision
            )
            LifecycleKind.TASK -> dao.changeTask(
                id.toLong(), old.lifecycle, old.lifecycleRevision, old.trashedAt, old.trashOrigin,
                before.parentId, before.writeRevision, next.lifecycle, next.lifecycleRevision, next.trashedAt,
                next.trashOrigin, after.parentId, after.writeRevision
            )
            LifecycleKind.FOLDER -> dao.changeFolder(
                id, old.lifecycle, old.lifecycleRevision, old.trashedAt, old.trashOrigin, before.parentId,
                next.lifecycle, next.lifecycleRevision, next.trashedAt, next.trashOrigin, after.parentId
            )
            LifecycleKind.LIST -> dao.changeList(
                id, old.lifecycle, old.lifecycleRevision, old.trashedAt, old.trashOrigin,
                next.lifecycle, next.lifecycleRevision, next.trashedAt, next.trashOrigin
            )
        }
    }

    private companion object { const val MOVE = "MOVE" }
}
