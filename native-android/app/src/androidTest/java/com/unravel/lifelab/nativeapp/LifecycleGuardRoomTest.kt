package com.unravel.lifelab.nativeapp

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LifecycleGuardRoomTest {
    @Test fun removingChildRetainsItsContentAndRejectsStaleParent() = runBlocking<Unit> {
        val db = Room.inMemoryDatabaseBuilder(
            InstrumentationRegistry.getInstrumentation().targetContext, LifeDatabase::class.java
        ).build()
        try {
            val repo = TaskRepository(db)
            val id = repo.saveTask(Task(title = "Checklist"), listOf(
                Subtask(taskId = 0, title = "Record", done = true),
                Subtask(taskId = 0, title = "Visible")
            ))
            val parent = db.taskDao().observeAll().first().single()
            val original = db.subtaskDao().getForTask(id)
            repo.saveTask(parent, original.drop(1))
            assertEquals("Visible", db.subtaskDao().observeAll().first().single().title)
            assertEquals(0, db.subtaskDao().retire(id, original.first().id, 2L))
            try {
                repo.saveTask(parent, original)
                fail("An expired parent revision must not revive a removed child")
            } catch (_: IllegalStateException) { /* Expected revision conflict. */ }
            assertEquals(1, db.subtaskDao().getForTask(id).size)
            db.openHelper.readableDatabase.query(
                "SELECT title, done, removedAt FROM subtasks WHERE id = ? AND taskId = ?",
                arrayOf(original.first().id, id)
            ).use {
                assertTrue(it.moveToFirst())
                assertEquals("Record", it.getString(0))
                assertEquals(1, it.getInt(1))
                assertFalse(it.isNull(2))
            }
        } finally { db.close() }
    }

    @Test fun staleNoteAndInactiveRowsRejectEdits() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(
            InstrumentationRegistry.getInstrumentation().targetContext,
            LifeDatabase::class.java
        ).build()
        try {
            val notes = db.noteDao()
            val id = notes.insert(Note(title = "Synthetic", body = "before", updatedAt = 1L))
            assertEquals(1, notes.updateEditedContent(id, "t2", "b2", false, 2L, 0))
            assertEquals(1, notes.toggleStar(id, 3L, 0, 1))
            assertEquals(1, notes.casLifecycle(id, "active", 0, "trash", 4L, "active", 2))
            val trashed = notes.observeAll().first().single()
            assertEquals(1, trashed.lifecycleRevision)
            assertEquals(0, notes.updateEditedContent(id, "stale", "bad", false, 5L, 0, 2))
            assertEquals(0, notes.updateEditedContent(id, "blocked", "bad", false, 5L, 1, 2))
            assertEquals(0, notes.toggleStar(id, 6L, 1, 2))
            assertEquals(trashed, notes.observeAll().first().single())
            assertEquals(1, notes.casLifecycle(id, "trash", 1, "active", null, null, 2))
            assertEquals(0, notes.updateEditedContent(id, "stale", "bad", false, 7L, 0, 2))
            assertEquals(0, notes.toggleStar(id, 7L, 0, 2))
            val restored = notes.observeAll().first().single()
            assertEquals("b2", restored.body)
            assertTrue(restored.starred)
            assertEquals(2, restored.lifecycleRevision)
            assertEquals(1, notes.updateEditedContent(id, "fresh", "after", false, 8L, 2, 2))

            assertEquals(1, notes.casLifecycle(id, "active", 2, "archived", null, null, 3))
            val archived = notes.observeAll().first().single()
            assertEquals(3, archived.lifecycleRevision)
            assertEquals(0, notes.updateEditedContent(id, "blocked", "bad", true, 9L, 3, 3))
            assertEquals(0, notes.toggleStar(id, 10L, 3, 3))
            assertEquals(archived, notes.observeAll().first().single())

            val active = Note(title = "Synthetic", body = "before", updatedAt = 1L)
            for (invalid in listOf(
                active.copy(lifecycleRevision = -1),
                active.copy(trashedAt = 4L),
                active.copy(trashOrigin = "active")
            )) {
                // A guarded create refuses malformed metadata. Seed the corrupt
                // row directly to exercise the independent update guards.
                val invalidId = notes.insert(active)
                db.openHelper.writableDatabase.execSQL(
                    "UPDATE notes SET lifecycleRevision=?, trashedAt=?, trashOrigin=? WHERE id=?",
                    arrayOf<Any?>(invalid.lifecycleRevision, invalid.trashedAt, invalid.trashOrigin, invalidId)
                )
                val revision = invalid.lifecycleRevision
                assertEquals(0, notes.updateEditedContent(invalidId, "blocked", "bad", true, 11L, revision))
                assertEquals(0, notes.toggleStar(invalidId, 12L, revision))
                assertEquals(invalid.copy(id = invalidId), notes.observeAll().first().single { it.id == invalidId })
            }
        } finally { db.close() }
    }

    @Test fun staleTaskEditorDoesNotRewriteChildrenAfterRestore() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(
            InstrumentationRegistry.getInstrumentation().targetContext,
            LifeDatabase::class.java
        ).build()
        try {
            val repository = TaskRepository(db)
            val tasks = db.taskDao()
            val id = repository.saveTask(Task(title = "Synthetic"), listOf(Subtask(taskId = 0, title = "Keep child")))
            val old = tasks.observeAll().first().single()
            val children = db.subtaskDao().getForTask(id)
            assertEquals(1, tasks.casLifecycle(id, "active", 0, "archived", null, null))
            assertEquals(0, tasks.updateEditedContent(id, "bad", "bad", "bad", false, 1))
            assertEquals(0, tasks.toggleStar(id, 1))
            assertEquals(0, tasks.setStatus(id, StatusLogic.DONE, 1))
            assertEquals(1, tasks.casLifecycle(id, "archived", 1, "active", null, null))
            assertEquals(0, tasks.updateEditedContent(id, "bad", "bad", "bad", false, 0))
            assertEquals(0, tasks.toggleStar(id, 0))
            assertEquals(0, tasks.setStatus(id, StatusLogic.DONE, 0))
            var rejected = false
            try { repository.saveTask(old.copy(title = "Stale"), emptyList()) }
            catch (_: IllegalStateException) { rejected = true }
            assertTrue(rejected)
            assertEquals(children, db.subtaskDao().getForTask(id))
            assertEquals("Synthetic", tasks.observeAll().first().single().title)
            assertEquals(1, tasks.setStatus(id, StatusLogic.DONE, 2))
            assertEquals(1, tasks.toggleStar(id, 2, 1))
            assertEquals(1, tasks.updateEditedContent(id, "fresh", "summary", "body", true, 2, 2))

            val beforeTrash = tasks.observeAll().first().single()
            assertEquals(1, tasks.casLifecycle(id, "active", 2, "trash", 4L, "active", 3))
            assertEquals(0, tasks.updateEditedContent(id, "bad", "bad", "bad", false, 3, 3))
            assertEquals(0, tasks.toggleStar(id, 3, 3))
            assertEquals(0, tasks.setStatus(id, StatusLogic.TODO, 3, 3))
            assertEquals(1, tasks.casLifecycle(id, "trash", 3, "active", null, null, 3))
            val restored = tasks.observeAll().first().single()
            assertEquals(beforeTrash.copy(lifecycleRevision = 4), restored)

            rejected = false
            try { repository.saveTask(beforeTrash.copy(title = "Stale"), emptyList()) }
            catch (_: IllegalStateException) { rejected = true }
            assertTrue(rejected)
            assertEquals(restored, tasks.observeAll().first().single())
            assertEquals(children, db.subtaskDao().getForTask(id))

            val updated = restored.copy(title = "Updated parent", body = "Updated body", starred = false)
            val updatedChild = children.single().copy(title = "Updated child", done = true)
            assertEquals(id, repository.saveTask(updated, listOf(updatedChild)))
            assertEquals(updated.copy(writeRevision = updated.writeRevision + 1), tasks.observeAll().first().single())
            assertEquals(listOf(updatedChild), db.subtaskDao().getForTask(id))
        } finally { db.close() }
    }
}
