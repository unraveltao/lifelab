package com.unravel.lifelab.nativeapp

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

private const val NOTE_REF = "SELECT 'NOTE' AS kind, CAST(id AS TEXT) AS itemId, folderId AS parentId, " +
    "lifecycle, lifecycleRevision, trashedAt, trashOrigin, writeRevision FROM notes "
private const val TASK_REF = "SELECT 'TASK' AS kind, CAST(id AS TEXT) AS itemId, listId AS parentId, " +
    "lifecycle, lifecycleRevision, trashedAt, trashOrigin, writeRevision FROM tasks "

private const val SET_STATE = "lifecycle=:state, lifecycleRevision=:revision, trashedAt=:at, trashOrigin=:origin "
private const val EXPECT_STATE = "WHERE id=:id AND lifecycle=:expectedState AND lifecycleRevision=:expectedRevision " +
    "AND trashedAt IS :expectedAt AND trashOrigin IS :expectedOrigin "
private const val EXPECT_RECORD = EXPECT_STATE + "AND writeRevision=:expectedWrite "

/** Low-level journal and CAS operations. LifecycleRepository owns the enclosing transaction. */
@Dao
interface LifecycleDao {
    @Query(NOTE_REF + "WHERE id=:id")
    suspend fun note(id: Long): LifecycleRef?

    @Query(TASK_REF + "WHERE id=:id")
    suspend fun task(id: Long): LifecycleRef?

    @Query(NOTE_REF + "WHERE folderId IN (:folders)")
    suspend fun notesIn(folders: List<String>): List<LifecycleRef>

    @Query(TASK_REF + "WHERE listId=:listId")
    suspend fun tasksIn(listId: String): List<LifecycleRef>

    @Query("SELECT * FROM note_folders")
    suspend fun folders(): List<NoteFolder>

    @Query("SELECT * FROM note_folders WHERE id=:id")
    suspend fun folder(id: String): NoteFolder?

    @Query("SELECT * FROM task_lists WHERE id=:id")
    suspend fun taskList(id: String): TaskList?

    @Query("UPDATE notes SET folderId=:parent, writeRevision=:write, " + SET_STATE +
        EXPECT_RECORD + "AND folderId IS :expectedParent")
    suspend fun changeNote(
        id: Long, expectedState: String, expectedRevision: Int, expectedAt: Long?, expectedOrigin: String?,
        expectedParent: String?, expectedWrite: Long, state: String, revision: Int, at: Long?, origin: String?,
        parent: String?, write: Long,
    ): Int

    @Query("UPDATE tasks SET listId=:parent, writeRevision=:write, " + SET_STATE +
        EXPECT_RECORD + "AND listId IS :expectedParent")
    suspend fun changeTask(
        id: Long, expectedState: String, expectedRevision: Int, expectedAt: Long?, expectedOrigin: String?,
        expectedParent: String?, expectedWrite: Long, state: String, revision: Int, at: Long?, origin: String?,
        parent: String?, write: Long,
    ): Int

    @Query("UPDATE note_folders SET parentId=:parent, " + SET_STATE + EXPECT_STATE + "AND parentId IS :expectedParent")
    suspend fun changeFolder(
        id: String, expectedState: String, expectedRevision: Int, expectedAt: Long?, expectedOrigin: String?,
        expectedParent: String?, state: String, revision: Int, at: Long?, origin: String?, parent: String?,
    ): Int

    @Query("UPDATE task_lists SET " + SET_STATE + EXPECT_STATE)
    suspend fun changeList(
        id: String, expectedState: String, expectedRevision: Int, expectedAt: Long?, expectedOrigin: String?,
        state: String, revision: Int, at: Long?, origin: String?,
    ): Int

    @Insert
    suspend fun insertEvent(event: LifecycleEvent): Long

    @Insert
    suspend fun insertMembers(members: List<LifecycleMember>)

    @Query("SELECT * FROM lifecycle_events WHERE eventId=:id")
    suspend fun event(id: Long): LifecycleEvent?

    @Query("SELECT * FROM lifecycle_members WHERE eventId=:id")
    suspend fun members(id: Long): List<LifecycleMember>

    @Query("SELECT COUNT(*) FROM lifecycle_members WHERE eventId=:id")
    suspend fun memberCount(id: Long): Int

    @Query("SELECT * FROM lifecycle_members WHERE kind=:kind AND itemId=:id ORDER BY eventId DESC LIMIT 1")
    suspend fun latest(kind: LifecycleKind, id: String): LifecycleMember?

    @Query("SELECT * FROM trash_retention WHERE id=1")
    suspend fun retention(): RetentionSetting?

    @Query("SELECT * FROM trash_retention WHERE id=1")
    fun observeRetention(): Flow<RetentionSetting?>

    @Upsert
    suspend fun saveRetention(setting: RetentionSetting)
}
