package com.unravel.lifelab.nativeapp

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.withTransaction
import kotlinx.coroutines.flow.Flow

private const val ACTIVE_ROW = "lifecycle='active' AND lifecycleRevision>=0 AND trashedAt IS NULL AND trashOrigin IS NULL"
private const val EDIT = "writeRevision=writeRevision+1 WHERE id=:id AND lifecycleRevision=:revision " +
    "AND writeRevision=:write AND writeRevision>=0 AND writeRevision<9223372036854775807 AND " + ACTIVE_ROW

private suspend fun LifeDatabase.edit(
    kind: LifecycleKind, id: Long, revision: Int, write: Long, update: suspend () -> Int,
): Int = withTransaction {
    val collections = CollectionGuard(lifecycleDao())
    val current = collections.find(LifecycleKey(kind, id.toString()))?.position ?: return@withTransaction 0
    if (!current.isActive() || current.state.lifecycleRevision != revision || current.writeRevision != write ||
        !collections.eligible(kind, current.parentId)) return@withTransaction 0
    update()
}

private suspend fun LifeDatabase.checkNew(ref: LifecycleRef) {
    val position = ref.position
    guard(position.isActive() && position.state.lifecycleRevision == 0 && position.writeRevision == 0L)
    guard(CollectionGuard(lifecycleDao()).eligible(ref.key.kind, position.parentId), "Collection is unavailable.")
}

// Compatibility for schema 6 callers. They must use the same journal and ownership checks.
private suspend fun LifeDatabase.casRecord(
    kind: LifecycleKind, id: Long, expectedState: String, expectedRevision: Int,
    newState: String, at: Long?, origin: String?, expectedWriteRevision: Long,
): Int {
    val ref = CollectionGuard(lifecycleDao()).find(LifecycleKey(kind, id.toString())) ?: return 0
    val current = ref.position.state
    if (current.lifecycle != expectedState || current.lifecycleRevision != expectedRevision ||
        ref.position.writeRevision != expectedWriteRevision) return 0
    val action = LifecycleAction.entries.singleOrNull {
        val next = LifecycleLogic.apply(current, it, at)
        next != null && next.lifecycle == newState && next.trashedAt == at && next.trashOrigin == origin
    } ?: return 0
    return try {
        LifecycleRepository(this) { at ?: System.currentTimeMillis() }.change(listOf(ref), action)
        1
    } catch (_: LifecycleConflict) {
        0
    }
}

@Dao
abstract class NoteDao(private val db: LifeDatabase) {
    @Query("SELECT * FROM notes WHERE id=:id")
    abstract suspend fun byId(id: Long): Note?

    @Query("SELECT * FROM notes WHERE lifecycle='active' ORDER BY updatedAt DESC")
    abstract suspend fun activeForLinks(): List<Note>

    @Query("SELECT * FROM notes ORDER BY updatedAt DESC")
    abstract fun observeAll(): Flow<List<Note>>

    @Query("SELECT * FROM notes WHERE lifecycle=:state ORDER BY updatedAt DESC")
    abstract fun observeByLifecycle(state: String): Flow<List<Note>>

    @Insert
    protected abstract suspend fun insertNew(note: Note): Long

    suspend fun insert(note: Note): Long = db.withTransaction {
        guard(note.id == 0L)
        db.checkNew(note.lifecycleRef())
        insertNew(note).also { guard(it > 0) }
    }

    @Query("UPDATE notes SET title=:title, body=:body, starred=:starred, updatedAt=:updatedAt, " + EDIT)
    protected abstract suspend fun editContent(
        id: Long, title: String, body: String, starred: Boolean, updatedAt: Long, revision: Int, write: Long,
    ): Int

    suspend fun updateEditedContent(
        id: Long, title: String, body: String, starred: Boolean, updatedAt: Long,
        expectedRevision: Int, expectedWriteRevision: Long = 0,
    ): Int = db.edit(LifecycleKind.NOTE, id, expectedRevision, expectedWriteRevision) {
        editContent(id, title, body, starred, updatedAt, expectedRevision, expectedWriteRevision)
    }

    @Query("UPDATE notes SET starred=NOT starred, updatedAt=:updatedAt, " + EDIT)
    protected abstract suspend fun star(id: Long, updatedAt: Long, revision: Int, write: Long): Int

    suspend fun toggleStar(id: Long, updatedAt: Long, expectedRevision: Int, expectedWriteRevision: Long = 0): Int =
        db.edit(LifecycleKind.NOTE, id, expectedRevision, expectedWriteRevision) {
            star(id, updatedAt, expectedRevision, expectedWriteRevision)
        }

    suspend fun casLifecycle(
        id: Long, expectedState: String, expectedRevision: Int, newState: String, trashedAt: Long?, trashOrigin: String?,
        expectedWriteRevision: Long = 0,
    ) = db.casRecord(LifecycleKind.NOTE, id, expectedState, expectedRevision, newState, trashedAt, trashOrigin, expectedWriteRevision)

    suspend fun moveCollection(
        id: Long, expected: String?, target: String?, expectedRevision: Int = 0, expectedWriteRevision: Long = 0,
    ): Int = if (LifecycleRepository(db).moveActive(
        LifecycleKind.NOTE, id, expected, target, expectedRevision, expectedWriteRevision
    ) != null) 1 else 0

    suspend fun delete(note: Note) {
        LifecycleRepository(db).change(listOf(note.lifecycleRef()), LifecycleAction.TRASH)
    }
}

@Dao
abstract class TaskDao(private val db: LifeDatabase) {
    @Query("SELECT * FROM tasks WHERE id=:id")
    abstract suspend fun byId(id: Long): Task?

    @Query("SELECT * FROM tasks WHERE lifecycle='active' ORDER BY starred DESC, id DESC")
    abstract suspend fun activeForLinks(): List<Task>

    @Query("SELECT * FROM tasks ORDER BY starred DESC, id DESC")
    abstract fun observeAll(): Flow<List<Task>>

    @Query("SELECT * FROM tasks WHERE lifecycle=:state ORDER BY starred DESC, id DESC")
    abstract fun observeByLifecycle(state: String): Flow<List<Task>>

    @Insert
    protected abstract suspend fun insertNew(task: Task): Long

    suspend fun insert(task: Task): Long = db.withTransaction {
        guard(task.id == 0L)
        db.checkNew(task.lifecycleRef())
        insertNew(task).also { guard(it > 0) }
    }

    @Query("UPDATE tasks SET title=:title, summary=:summary, body=:body, starred=:starred, " + EDIT)
    protected abstract suspend fun editContent(
        id: Long, title: String, summary: String, body: String, starred: Boolean, revision: Int, write: Long,
    ): Int

    suspend fun updateEditedContent(
        id: Long, title: String, summary: String, body: String, starred: Boolean,
        expectedRevision: Int, expectedWriteRevision: Long = 0,
    ): Int = db.edit(LifecycleKind.TASK, id, expectedRevision, expectedWriteRevision) {
        editContent(id, title, summary, body, starred, expectedRevision, expectedWriteRevision)
    }

    @Query("UPDATE tasks SET starred=NOT starred, " + EDIT)
    protected abstract suspend fun star(id: Long, revision: Int, write: Long): Int

    suspend fun toggleStar(id: Long, expectedRevision: Int, expectedWriteRevision: Long = 0): Int =
        db.edit(LifecycleKind.TASK, id, expectedRevision, expectedWriteRevision) {
            star(id, expectedRevision, expectedWriteRevision)
        }

    @Query("UPDATE tasks SET status=:status, " + EDIT)
    protected abstract suspend fun writeStatus(id: Long, status: String, revision: Int, write: Long): Int

    suspend fun setStatus(id: Long, status: String, expectedRevision: Int, expectedWriteRevision: Long = 0): Int =
        db.edit(LifecycleKind.TASK, id, expectedRevision, expectedWriteRevision) {
            writeStatus(id, status, expectedRevision, expectedWriteRevision)
        }

    suspend fun casLifecycle(
        id: Long, expectedState: String, expectedRevision: Int, newState: String, trashedAt: Long?, trashOrigin: String?,
        expectedWriteRevision: Long = 0,
    ) = db.casRecord(LifecycleKind.TASK, id, expectedState, expectedRevision, newState, trashedAt, trashOrigin, expectedWriteRevision)

    suspend fun moveCollection(
        id: Long, expected: String?, target: String?, expectedRevision: Int = 0, expectedWriteRevision: Long = 0,
    ): Int = if (LifecycleRepository(db).moveActive(
        LifecycleKind.TASK, id, expected, target, expectedRevision, expectedWriteRevision
    ) != null) 1 else 0

    suspend fun delete(task: Task) {
        LifecycleRepository(db).change(listOf(task.lifecycleRef()), LifecycleAction.TRASH)
    }
}

private const val RENAME = " SET name=:name, lifecycleRevision=lifecycleRevision+1 " +
    "WHERE id=:id AND lifecycleRevision=:revision AND lifecycleRevision<2147483647 AND " + ACTIVE_ROW

@Dao
abstract class NoteFolderDao(private val db: LifeDatabase) {
    @Query("SELECT * FROM note_folders ORDER BY name ASC, id ASC")
    abstract fun observeAll(): Flow<List<NoteFolder>>

    @Query("SELECT * FROM note_folders WHERE lifecycle=:state ORDER BY name ASC, id ASC")
    abstract fun observeByLifecycle(state: String): Flow<List<NoteFolder>>

    @Query("SELECT EXISTS(SELECT 1 FROM note_folders WHERE id = :id)")
    abstract suspend fun exists(id: String): Boolean

    @Insert
    protected abstract suspend fun insertNew(folder: NoteFolder): Long

    suspend fun insert(folder: NoteFolder) = db.withTransaction {
        guard(folder.id.isNotBlank() && folder.name.isNotBlank())
        db.checkNew(folder.lifecycleRef())
        guard(insertNew(folder) > 0)
    }

    @Query("UPDATE note_folders" + RENAME + " AND parentId IS :parent")
    protected abstract suspend fun rename(id: String, name: String, revision: Int, parent: String?): Int

    suspend fun update(folder: NoteFolder) = db.withTransaction {
        guard(folder.name.isNotBlank() && folder.lifecycleRef().position.isActive())
        guard(CollectionGuard(db.lifecycleDao()).eligible(LifecycleKind.FOLDER, folder.parentId))
        guard(rename(folder.id, folder.name, folder.lifecycleRevision, folder.parentId) == 1)
    }

    suspend fun delete(folder: NoteFolder) = LifecycleRepository(db).trashEmpty(folder.lifecycleRef())
}

@Dao
abstract class TaskListDao(private val db: LifeDatabase) {
    @Query("SELECT * FROM task_lists WHERE lifecycle='active' ORDER BY name ASC, id ASC")
    abstract suspend fun activeForLinks(): List<TaskList>

    @Query("SELECT * FROM task_lists ORDER BY name ASC, id ASC")
    abstract fun observeAll(): Flow<List<TaskList>>

    @Query("SELECT * FROM task_lists WHERE lifecycle=:state ORDER BY name ASC, id ASC")
    abstract fun observeByLifecycle(state: String): Flow<List<TaskList>>

    @Insert
    protected abstract suspend fun insertNew(list: TaskList): Long

    suspend fun insert(list: TaskList) = db.withTransaction {
        guard(list.id.isNotBlank() && list.name.isNotBlank())
        db.checkNew(list.lifecycleRef())
        guard(insertNew(list) > 0)
    }

    @Query("UPDATE task_lists" + RENAME)
    protected abstract suspend fun rename(id: String, name: String, revision: Int): Int

    suspend fun update(list: TaskList) {
        guard(list.name.isNotBlank() && list.lifecycleRef().position.isActive())
        guard(rename(list.id, list.name, list.lifecycleRevision) == 1)
    }

    suspend fun delete(list: TaskList) = LifecycleRepository(db).trashEmpty(list.lifecycleRef())
}
