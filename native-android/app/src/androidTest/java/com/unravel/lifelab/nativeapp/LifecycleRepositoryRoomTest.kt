package com.unravel.lifelab.nativeapp

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LifecycleRepositoryRoomTest {
    private fun withDb(block: suspend LifeDatabase.() -> Unit) = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(
            InstrumentationRegistry.getInstrumentation().targetContext, LifeDatabase::class.java
        ).build()
        try { db.block() } finally { db.close() }
    }

    private suspend fun conflict(block: suspend () -> Unit) {
        try {
            block()
            fail("Expected the entire command to be rejected")
        } catch (_: LifecycleConflict) {
            // The database assertions after each call verify rollback.
        }
    }

    private suspend fun LifeDatabase.note(id: Long) = checkNotNull(lifecycleDao().note(id))
    private suspend fun LifeDatabase.task(id: Long) = checkNotNull(lifecycleDao().task(id))
    private suspend fun LifeDatabase.folder(id: String) = lifecycleDao().folders().single { it.id == id }.lifecycleRef()

    @Test fun archiveTrashRestoreAndUndoPreserveDoneDatesAndChildren() = withDb {
        val repository = LifecycleRepository(this) { 900L }
        val original = Task(title = "Synthetic", body = "Body", status = StatusLogic.DONE,
            plannedDate = "2026-01-10", deadlineDate = "2026-01-12")
        val id = TaskRepository(this).saveTask(original, listOf(Subtask(taskId = 0, title = "Child", done = true)))
        val children = subtaskDao().getForTask(id)
        val initial = task(id)
        val archive = repository.change(listOf(initial), LifecycleAction.ARCHIVE)
        assertTrue(taskDao().observeByLifecycle("active").first().isEmpty())
        assertEquals(StatusLogic.DONE, taskDao().observeByLifecycle("archived").first().single().status)
        val trash = repository.change(archive.changed, LifecycleAction.TRASH)
        val restored = LifecycleRepository(this).change(trash.changed, LifecycleAction.RESTORE)
        assertEquals("archived", task(id).position.state.lifecycle)
        conflict { repository.undo(trash.eventId) }
        val undone = repository.undo(restored.eventId)
        assertEquals(LifecycleSnapshot("trash", 4, 900L, "archived"), task(id).position.state)
        conflict { repository.undo(restored.eventId) }
        val again = repository.change(undone.changed, LifecycleAction.RESTORE)
        repository.change(again.changed, LifecycleAction.UNARCHIVE)
        assertEquals(original.copy(id = id, lifecycleRevision = 6), taskDao().observeAll().first().single())
        assertEquals(children, subtaskDao().getForTask(id))
        conflict { repository.change(listOf(initial), LifecycleAction.ARCHIVE) }
    }

    @Test fun equalTimestampsNeverConferOwnershipAndTreeUndoIsConditional() = withDb {
        val repo = LifecycleRepository(this) { 42L }
        noteFolderDao().insert(NoteFolder("root", "Root"))
        noteFolderDao().insert(NoteFolder("child", "Child", "root"))
        noteFolderDao().insert(NoteFolder("independent", "Earlier", "child"))
        val keep = noteDao().insert(Note(title = "Earlier note", body = "", folderId = "child"))
        val nested = noteDao().insert(Note(title = "Earlier tree", body = "", folderId = "independent"))
        val archived = noteDao().insert(Note(title = "Archived", body = "file:fixture", folderId = "child"))
        val active = noteDao().insert(Note(title = "Active", body = "text", folderId = "root"))
        storedFileDao().insertFile(StoredFile("fixture", "fixture.txt", "text/plain", 2, "fixture", 1, 1))
        storedFileDao().insertChunks(listOf(StoredFileChunk("fixture", 0, byteArrayOf(11, 22))))
        repo.change(listOf(note(keep)), LifecycleAction.TRASH)
        repo.trash(repo.previewTrash(folder("independent")))
        repo.change(listOf(note(archived)), LifecycleAction.ARCHIVE)
        val independent = listOf(note(keep), note(nested), folder("independent"))
        val preview = repo.previewTrash(folder("root"))
        assertEquals(2, preview.affectedCollections)
        assertEquals(2, preview.affectedRecords)
        assertEquals(3, preview.alreadyTrashed)
        assertEquals(1, preview.previouslyArchived)
        val trash = repo.trash(preview)
        assertEquals(4, lifecycleDao().members(trash.eventId).size)
        assertEquals(preview.root.key, repo.trashOwner(note(archived)))
        assertNull(repo.trashOwner(note(keep)))
        assertEquals(folder("independent").key, repo.trashOwner(note(nested)))
        conflict { repo.restoreCollection(folder("child"), RestoreFallback.ALLOW_TOP_LEVEL) }
        conflict { repo.change(listOf(note(archived)), LifecycleAction.RESTORE, RestoreFallback.ALLOW_TOP_LEVEL) }
        assertEquals(0, noteDao().casLifecycle(active, "trash", 1, "active", null, null))
        val restore = LifecycleRepository(this).restoreCollection(folder("root"))
        assertEquals("archived", note(archived).position.state.lifecycle)
        assertEquals("active", note(active).position.state.lifecycle)
        assertEquals("child", note(archived).position.parentId)
        assertEquals("root", folder("child").position.parentId)
        assertEquals(independent, listOf(note(keep), note(nested), folder("independent")))
        assertEquals("file:fixture", noteDao().observeByLifecycle("archived").first().single().body)
        assertArrayEquals(byteArrayOf(11, 22), storedFileDao().getChunks("fixture").single().bytes)
        conflict { repo.undo(trash.eventId) }
        repo.undo(restore.eventId)
        assertEquals(42L, note(active).position.state.trashedAt)
        repo.restoreCollection(folder("root"))
        repo.restoreCollection(folder("independent"))
        assertEquals("active", note(nested).position.state.lifecycle)
        assertEquals("trash", note(keep).position.state.lifecycle)
        assertTrue(noteDao().observeByLifecycle("active").first().any { it.id == active })
    }

    @Test fun previewDetectsEqualCountSwapsEditsAndNewChildrenAfterRestore() = withDb {
        val repo = LifecycleRepository(this)
        noteFolderDao().insert(NoteFolder("r", "Root"))
        val a = noteDao().insert(Note(title = "First", body = "", folderId = "r"))
        val b = noteDao().insert(Note(title = "Second", body = ""))
        val first = repo.previewTrash(folder("r"))
        repo.move(listOf(note(a)), null)
        repo.move(listOf(note(b)), "r")
        conflict { repo.trash(first) }
        val second = repo.previewTrash(folder("r"))
        assertEquals(1, noteDao().toggleStar(b, 100, 0, 1))
        conflict { repo.trash(second) }
        conflict { noteFolderDao().delete(NoteFolder("r", "Root")) }
        repo.trash(repo.previewTrash(folder("r")))
        val restored = repo.restoreCollection(folder("r"))
        noteFolderDao().insert(NoteFolder("later", "Added", "r"))
        conflict { repo.undo(restored.eventId) }
        assertTrue(folder("r").position.isActive())
        assertTrue(note(b).position.isActive())
    }

    @Test fun separateTreeUsesExplicitFallbackWhenItsParentWasTrashedLater() = withDb {
        val repo = LifecycleRepository(this)
        noteFolderDao().insert(NoteFolder("p", "Parent"))
        noteFolderDao().insert(NoteFolder("r", "Root", "p"))
        val id = noteDao().insert(Note(title = "Record", body = "Keep", folderId = "r"))
        repo.trash(repo.previewTrash(folder("r")))
        repo.trash(repo.previewTrash(folder("p")))
        val root = folder("r")
        conflict { repo.restoreCollection(root) }
        assertEquals(root, folder("r"))
        val receipt = repo.restoreCollection(root, RestoreFallback.ALLOW_TOP_LEVEL)
        assertEquals(setOf(root.key), receipt.restoredAtTopLevel)
        assertNull(folder("r").position.parentId)
        assertEquals("r", note(id).position.parentId)
        assertTrue(note(id).position.isActive())
        conflict { repo.undo(receipt.eventId) }
        repo.restoreCollection(folder("p"))
        assertNull(folder("r").position.parentId)
    }

    @Test fun taskListIsFlatAndIndependentTrashCanRestoreToInboxExplicitly() = withDb {
        val repo = LifecycleRepository(this)
        val list = TaskList("list", "Tasks")
        taskListDao().insert(list)
        val a = taskDao().insert(Task(title = "Earlier", listId = list.id))
        val b = taskDao().insert(Task(title = "Member", listId = list.id))
        val individual = repo.change(listOf(task(a)), LifecycleAction.TRASH)
        repo.trash(repo.previewTrash(list.lifecycleRef()))
        val root = checkNotNull(lifecycleDao().taskList(list.id)).lifecycleRef()
        conflict { taskListDao().update(list.copy(name = "Stale")) }
        conflict { TaskRepository(this).saveTask(Task(title = "Stale", listId = list.id), emptyList()) }
        conflict { repo.change(individual.changed, LifecycleAction.RESTORE) }
        conflict { repo.change(listOf(task(b)), LifecycleAction.RESTORE, RestoreFallback.ALLOW_TOP_LEVEL) }
        val inbox = repo.change(individual.changed, LifecycleAction.RESTORE, RestoreFallback.ALLOW_TOP_LEVEL)
        assertEquals(setOf(task(a).key), inbox.restoredAtTopLevel)
        assertNull(task(a).position.parentId)
        repo.restoreCollection(root)
        assertEquals(list.id, task(b).position.parentId)
        assertTrue(task(b).position.isActive())
    }

    @Test fun invalidAncestorsAndMalformedCreatesAreRejectedAtWriteTime() = withDb {
        val repo = LifecycleRepository(this)
        noteFolderDao().insert(NoteFolder("p", "Parent"))
        noteFolderDao().insert(NoteFolder("c", "Child", "p"))
        val inside = noteDao().insert(Note(title = "Inside", body = "", folderId = "c"))
        val outside = noteDao().insert(Note(title = "Outside", body = ""))
        val selection = listOf(note(outside))
        conflict { noteDao().insert(Note(title = "Bad", body = "", lifecycle = "archived")) }
        conflict { taskDao().insert(Task(title = "Bad", lifecycleRevision = 1)) }
        conflict { taskListDao().insert(TaskList("bad", "Bad", trashedAt = 1)) }
        conflict { repo.move(selection, "missing") }
        for (mutation in listOf(
            "lifecycle='archived'", "lifecycle='active', parentId='missing'", "parentId='c'",
            "parentId=NULL, trashOrigin='active'"
        )) {
            openHelper.writableDatabase.execSQL("UPDATE note_folders SET $mutation WHERE id='p'")
            conflict { noteDao().insert(Note(title = "Bad", body = "", folderId = "c")) }
            conflict { repo.move(selection, "c") }
            conflict { repo.previewTrash(folder("c")) }
            assertEquals(0, noteDao().toggleStar(inside, 99L, 0))
            assertEquals(NoteFolderCreateResult.InvalidParent, createNoteFolder("Bad", "c"))
        }
        assertEquals(2, noteDao().observeAll().first().size)
        assertFalse(legacyArchiveDao().hasLifecycleHistory())
    }

    @Test fun staleMovesAndUndoFailAcrossCoordinatorsAndLifecycleRoundTrips() = withDb {
        val repo = LifecycleRepository(this)
        taskListDao().insert(TaskList("a", "A"))
        val id = taskDao().insert(Task(title = "Task"))
        val coordinator = collectionMoveCoordinator()
        val kind = CollectionRecordKind.TASK
        val moved = coordinator.move(kind, id, null, "a") as CollectionMoveResult.Moved
        val old = task(id)
        repo.move(listOf(old), null)
        repo.move(listOf(task(id)), "a")
        assertFalse(coordinator.undo(moved.token))
        conflict { repo.move(listOf(old), null) }
        val next = coordinator.move(kind, id, "a", null, 0, 3) as CollectionMoveResult.Moved
        val archived = repo.change(listOf(task(id)), LifecycleAction.ARCHIVE)
        repo.undo(archived.eventId)
        assertFalse(coordinator.undo(next.token))
        assertEquals(CollectionMoveResult.Rejected, coordinator.move(kind, id, null, "a", 0, 4))
        assertNull(task(id).position.parentId)
        assertEquals(0, taskDao().setStatus(id, StatusLogic.DONE, 0, 4))
    }

    @Test fun racingBatchesCannotBothCommitOrUndoOverLaterEdits() = withDb {
        val repo = LifecycleRepository(this)
        val a = noteDao().insert(Note(title = "A", body = ""))
        val b = noteDao().insert(Note(title = "B", body = ""))
        val refs = listOf(note(a), note(b))
        conflict { repo.change(emptyList(), LifecycleAction.TRASH) }
        conflict { repo.change(listOf(refs.first(), refs.first()), LifecycleAction.ARCHIVE) }
        val results = coroutineScope {
            listOf(LifecycleAction.ARCHIVE, LifecycleAction.TRASH).map { action ->
                async(Dispatchers.Default) {
                    try { repo.change(refs, action) } catch (_: LifecycleConflict) { null }
                }
            }.awaitAll()
        }
        val winner = results.filterNotNull().single()
        assertEquals(note(a).position.state, note(b).position.state)
        repo.undo(winner.eventId)
        val fresh = listOf(note(a), note(b))
        val archive = repo.change(fresh, LifecycleAction.ARCHIVE)
        val restored = repo.change(archive.changed, LifecycleAction.UNARCHIVE)
        assertEquals(1, noteDao().toggleStar(b, 1, 4))
        conflict { repo.undo(restored.eventId) }
        conflict { repo.change(restored.changed, LifecycleAction.TRASH) }
        assertTrue(note(a).position.isActive())
        assertTrue(note(b).position.isActive())
    }

    @Test fun zeroRowCasOnSecondMemberRollsBackFirstRowAndEvent() = withDb {
        val repo = LifecycleRepository(this)
        val a = taskDao().insert(Task(title = "First"))
        val b = taskDao().insert(Task(title = "Second"))
        val selection = listOf(task(a), task(b))
        openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER ignore_second BEFORE UPDATE ON tasks WHEN OLD.id=$b BEGIN SELECT RAISE(IGNORE); END"
        )
        conflict { repo.change(selection, LifecycleAction.TRASH) }
        assertEquals(selection, listOf(task(a), task(b)))
        assertFalse(legacyArchiveDao().hasLifecycleHistory())
        assertTrue(lifecycleDao().members(1).isEmpty())
    }

    @Test fun incompleteJournalRollsBackTreeRestoreAndLeavesOriginalOwnership() = withDb {
        val repo = LifecycleRepository(this)
        noteFolderDao().insert(NoteFolder("r", "Root"))
        val id = noteDao().insert(Note(title = "Member", body = "Keep", folderId = "r"))
        val trash = repo.trash(repo.previewTrash(folder("r")))
        val root = folder("r")
        val member = note(id)
        openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER skip_member BEFORE INSERT ON lifecycle_members " +
                "WHEN NEW.kind='NOTE' BEGIN SELECT RAISE(IGNORE); END"
        )
        conflict { repo.restoreCollection(root) }
        assertEquals(root, folder("r"))
        assertEquals(member, note(id))
        assertEquals(root.key, repo.trashOwner(member))
        assertNull(lifecycleDao().event(trash.eventId + 1))
        openHelper.writableDatabase.execSQL("DROP TRIGGER skip_member")
        repo.undo(trash.eventId)
        assertTrue(note(id).position.isActive())
    }

    @Test fun batchMoveUndoRejectsAnInactiveAncestorWithoutPartiallyMovingOtherRows() = withDb {
        val repo = LifecycleRepository(this)
        noteFolderDao().insert(NoteFolder("p", "Parent"))
        noteFolderDao().insert(NoteFolder("c", "Child", "p"))
        noteFolderDao().insert(NoteFolder("to", "Destination"))
        val a = noteDao().insert(Note(title = "Inbox", body = ""))
        val b = noteDao().insert(Note(title = "Member", body = "", folderId = "c"))
        val moved = repo.move(listOf(note(a), note(b)), "to")
        val parentTrash = repo.trash(repo.previewTrash(folder("p")))
        conflict { repo.undo(moved.eventId) }
        assertEquals(moved.changed, listOf(note(a), note(b)))
        repo.undo(parentTrash.eventId)
        repo.undo(moved.eventId)
        assertNull(note(a).position.parentId)
        assertEquals("c", note(b).position.parentId)
    }

    @Test fun staleTaskContentCannotReplaceNewChildrenOrMoveAfterStatusChange() = withDb {
        val tasks = TaskRepository(this)
        val id = tasks.saveTask(Task(title = "Initial"), listOf(Subtask(taskId = 0, title = "Keep")))
        val old = taskDao().observeAll().first().single()
        val child = subtaskDao().getForTask(id).single()
        tasks.saveTask(old.copy(title = "New"), listOf(child.copy(done = true)))
        try {
            tasks.saveTask(old, emptyList())
            fail("A stale save must fail before changing children")
        } catch (_: IllegalStateException) { }
        assertEquals(child.copy(done = true), subtaskDao().getForTask(id).single())
        assertEquals("New", taskDao().observeAll().first().single().title)
        taskListDao().insert(TaskList("l", "List"))
        assertEquals(1, taskDao().setStatus(id, StatusLogic.DONE, 0, 1))
        assertEquals(0, taskDao().moveCollection(id, null, "l", 0, 1))
        assertEquals(1, taskDao().moveCollection(id, null, "l", 0, 2))
        assertEquals(StatusLogic.DONE, taskDao().observeAll().first().single().status)
    }

    @Test fun retentionRequiresConfirmationAndIgnoresStaleRefsAndCollectionTrash() = withDb {
        val policy = RetentionRepository(this)
        assertEquals(TrashRetention.NEVER, policy.observe().first())
        try {
            policy.set(TrashRetention.DAYS_30)
            fail("Confirmation is required")
        } catch (_: IllegalArgumentException) { }
        policy.set(TrashRetention.DAYS_7, confirmed = true)
        assertEquals(TrashRetention.DAYS_7, RetentionRepository(this).observe().first())
        val repo = LifecycleRepository(this)
        val id = taskDao().insert(Task(title = "Standalone"))
        val trash = repo.change(listOf(task(id)), LifecycleAction.TRASH)
        val ref = trash.changed.single()
        assertEquals(7, policy.estimate(ref)?.remainingDays)
        val stored = checkNotNull(lifecycleDao().retention())
        assertEquals(stored.enabledAt, stored.anchorWallMillis)
        assertNotNull(stored.anchorElapsedMillis)
        assertEquals(7, RetentionRepository(this).estimate(ref)?.remainingDays)
        assertEquals(stored, lifecycleDao().retention())
        repo.undo(trash.eventId)
        assertNull(policy.estimate(ref))
        noteFolderDao().insert(NoteFolder("r", "Root"))
        val noteId = noteDao().insert(Note(title = "Owned", body = "", folderId = "r"))
        repo.trash(repo.previewTrash(folder("r")))
        assertNull(policy.estimate(note(noteId)))
        policy.set(TrashRetention.NEVER)
        assertNull(lifecycleDao().retention()?.anchorWallMillis)
        assertNull(lifecycleDao().retention()?.anchorElapsedMillis)
        assertEquals(TrashRetention.NEVER, policy.observe().first())
    }
}
