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
class CollectionMoveRoomTest {
    @Test fun moveAndUndoKeepRealRoomRecordsAndChildren() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(
            InstrumentationRegistry.getInstrumentation().targetContext,
            LifeDatabase::class.java
        ).build()
        try {
            db.noteFolderDao().insert(NoteFolder("a", "A"))
            db.noteFolderDao().insert(NoteFolder("b", "B"))
            db.taskListDao().insert(TaskList("a", "A"))
            db.taskListDao().insert(TaskList("b", "B"))
            val noteId = db.noteDao().insert(Note(title = "Synthetic", body = "before", starred = true, updatedAt = 123L, folderId = "a"))
            val repository = TaskRepository(db)
            val taskId = repository.saveTask(
                Task(title = "Synthetic", summary = "summary", body = "before", starred = true,
                    status = StatusLogic.REVIEW, plannedDate = "2026-12-25", deadlineDate = "2026-12-30", listId = "a"),
                listOf(Subtask(taskId = 0, title = "First", done = true, position = 0),
                    Subtask(taskId = 0, title = "Second", done = false, position = 1))
            )
            val note = db.noteDao().observeAll().first().single()
            val task = db.taskDao().observeAll().first().single()
            val children = db.subtaskDao().getForTask(taskId)
            val coordinator = db.collectionMoveCoordinator()
            val n = (coordinator.move(CollectionRecordKind.NOTE, noteId, "a", "b") as CollectionMoveResult.Moved).token
            val t = (coordinator.move(CollectionRecordKind.TASK, taskId, "a", "b") as CollectionMoveResult.Moved).token
            assertEquals(note.copy(folderId = "b", writeRevision = 1), db.noteDao().observeAll().first().single())
            assertEquals(task.copy(listId = "b", writeRevision = 1), db.taskDao().observeAll().first().single())
            assertEquals(children, db.subtaskDao().getForTask(taskId))

            assertEquals(1, db.noteDao().updateEditedContent(noteId, "Edited", "after", false, 456L, expectedRevision = 0, expectedWriteRevision = 1))
            assertEquals(1, db.taskDao().setStatus(taskId, StatusLogic.DONE, expectedRevision = 0, expectedWriteRevision = 1))
            val current = db.taskDao().observeAll().first().single()
            repository.saveTask(current.copy(title = "Edited", body = "after"), children)
            assertEquals("b", db.taskDao().observeAll().first().single().listId)
            assertEquals(StatusLogic.DONE, db.taskDao().observeAll().first().single().status)
            assertTrue(coordinator.undo(n))
            assertTrue(coordinator.undo(t))
            assertEquals(note.copy(title = "Edited", body = "after", starred = false, updatedAt = 456L, writeRevision = 3),
                db.noteDao().observeAll().first().single())
            assertEquals(task.copy(title = "Edited", body = "after", status = StatusLogic.DONE, writeRevision = 4),
                db.taskDao().observeAll().first().single())
            assertEquals(children, db.subtaskDao().getForTask(taskId))
            assertFalse(coordinator.undo(t))
        } finally {
            db.close()
        }
    }

    @Test fun realRoomRejectsMissingTargetAndStaleMembership() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(
            InstrumentationRegistry.getInstrumentation().targetContext, LifeDatabase::class.java
        ).build()
        try {
            db.taskListDao().insert(TaskList("a", "A"))
            val id = db.taskDao().insert(Task(title = "Synthetic", listId = "a"))
            val coordinator = db.collectionMoveCoordinator()
            assertEquals(CollectionMoveResult.Rejected, coordinator.move(CollectionRecordKind.TASK, id, "a", "missing"))
            assertEquals(CollectionMoveResult.Rejected, coordinator.move(CollectionRecordKind.TASK, id, "wrong", null))
            val moved = (coordinator.move(CollectionRecordKind.TASK, id, "a", null) as CollectionMoveResult.Moved).token
            db.taskListDao().delete(TaskList("a", "A"))
            assertFalse(coordinator.undo(moved))
            assertNull(db.taskDao().observeAll().first().single().listId)
        } finally {
            db.close()
        }
    }
}
