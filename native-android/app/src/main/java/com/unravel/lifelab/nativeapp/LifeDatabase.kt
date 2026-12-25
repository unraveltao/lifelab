package com.unravel.lifelab.nativeapp

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Entity(
    tableName = "note_folders",
    indices = [Index("parentId")]
)
data class NoteFolder(
    @PrimaryKey val id: String,
    val name: String,
    val parentId: String? = null
)

@Entity(tableName = "task_lists")
data class TaskList(
    @PrimaryKey val id: String,
    val name: String
)

@Entity(
    tableName = "notes",
    foreignKeys = [
        ForeignKey(
            entity = NoteFolder::class,
            parentColumns = ["id"],
            childColumns = ["folderId"],
            onDelete = ForeignKey.SET_NULL
        )
    ],
    indices = [Index("folderId")]
)
data class Note(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val body: String,
    val starred: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis(),
    val folderId: String? = null
)

@Entity(
    tableName = "tasks",
    foreignKeys = [
        ForeignKey(
            entity = TaskList::class,
            parentColumns = ["id"],
            childColumns = ["listId"],
            onDelete = ForeignKey.SET_NULL
        )
    ],
    indices = [Index("listId")]
)
data class Task(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val summary: String = "",
    val body: String = "",
    val starred: Boolean = false,
    val status: String = StatusLogic.TODO,
    val plannedDate: String? = null,
    val plannedTime: String? = null,
    val deadlineDate: String? = null,
    val deadlineTime: String? = null,
    val listId: String? = null
)

@Entity(
    tableName = "subtasks",
    foreignKeys = [
        ForeignKey(
            entity = Task::class,
            parentColumns = ["id"],
            childColumns = ["taskId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("taskId")]
)
data class Subtask(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val taskId: Long,
    val title: String,
    val done: Boolean = false,
    val position: Int = 0
)

@Dao
interface NoteDao {
    @Query("SELECT * FROM notes ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<Note>>

    @Insert
    suspend fun insert(note: Note): Long

    @Query("UPDATE notes SET title = :title, body = :body, starred = :starred, updatedAt = :updatedAt WHERE id = :id")
    suspend fun updateEditedContent(id: Long, title: String, body: String, starred: Boolean, updatedAt: Long): Int

    @Query("UPDATE notes SET starred = NOT starred, updatedAt = :updatedAt WHERE id = :id")
    suspend fun toggleStar(id: Long, updatedAt: Long): Int

    @Query("UPDATE notes SET folderId = :target WHERE id = :id AND folderId IS :expected AND (:target IS NULL OR EXISTS(SELECT 1 FROM note_folders WHERE id = :target))")
    suspend fun moveCollection(id: Long, expected: String?, target: String?): Int

    @Delete
    suspend fun delete(note: Note)
}

@Dao
interface TaskDao {
    @Query("SELECT * FROM tasks ORDER BY starred DESC, id DESC")
    fun observeAll(): Flow<List<Task>>

    @Insert
    suspend fun insert(task: Task): Long

    @Query("UPDATE tasks SET title = :title, summary = :summary, body = :body, starred = :starred WHERE id = :id")
    suspend fun updateEditedContent(id: Long, title: String, summary: String, body: String, starred: Boolean): Int

    @Query("UPDATE tasks SET starred = NOT starred WHERE id = :id")
    suspend fun toggleStar(id: Long): Int

    @Query("UPDATE tasks SET status = :status WHERE id = :id")
    suspend fun setStatus(id: Long, status: String): Int

    @Query("UPDATE tasks SET listId = :target WHERE id = :id AND listId IS :expected AND (:target IS NULL OR EXISTS(SELECT 1 FROM task_lists WHERE id = :target))")
    suspend fun moveCollection(id: Long, expected: String?, target: String?): Int

    @Delete
    suspend fun delete(task: Task)
}

@Dao
interface SubtaskDao {
    @Query("SELECT * FROM subtasks WHERE taskId = :taskId ORDER BY position ASC, id ASC")
    fun observeForTask(taskId: Long): Flow<List<Subtask>>

    @Query("SELECT * FROM subtasks WHERE taskId = :taskId ORDER BY position ASC, id ASC")
    suspend fun getForTask(taskId: Long): List<Subtask>

    @Query("SELECT * FROM subtasks ORDER BY taskId ASC, position ASC, id ASC")
    fun observeAll(): Flow<List<Subtask>>

    @Insert
    suspend fun insert(subtask: Subtask): Long

    @Insert
    suspend fun insertAll(subtasks: List<Subtask>)

    @Update
    suspend fun update(subtask: Subtask)

    @Delete
    suspend fun delete(subtask: Subtask)

    @Query("DELETE FROM subtasks WHERE taskId = :taskId")
    suspend fun deleteForTask(taskId: Long)
}

@Dao
interface NoteFolderDao {
    @Query("SELECT * FROM note_folders ORDER BY name ASC, id ASC")
    fun observeAll(): Flow<List<NoteFolder>>

    @Query("SELECT EXISTS(SELECT 1 FROM note_folders WHERE id = :id)")
    suspend fun exists(id: String): Boolean

    @Insert
    suspend fun insert(folder: NoteFolder)

    @Update
    suspend fun update(folder: NoteFolder)

    @Delete
    suspend fun delete(folder: NoteFolder)
}

@Dao
interface TaskListDao {
    @Query("SELECT * FROM task_lists ORDER BY name ASC, id ASC")
    fun observeAll(): Flow<List<TaskList>>

    @Insert
    suspend fun insert(list: TaskList)

    @Update
    suspend fun update(list: TaskList)

    @Delete
    suspend fun delete(list: TaskList)
}

@Database(
    entities = [
        Note::class,
        Task::class,
        Subtask::class,
        NoteFolder::class,
        TaskList::class,
        LegacyImport::class,
        LegacyImportChunk::class,
        LegacyIdMap::class,
        StoredFile::class,
        StoredFileChunk::class
    ],
    version = 5,
    exportSchema = false
)
abstract class LifeDatabase : RoomDatabase() {
    abstract fun noteDao(): NoteDao

    abstract fun taskDao(): TaskDao

    abstract fun subtaskDao(): SubtaskDao

    abstract fun noteFolderDao(): NoteFolderDao

    abstract fun taskListDao(): TaskListDao

    abstract fun legacyArchiveDao(): LegacyArchiveDao

    abstract fun storedFileDao(): StoredFileDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `tasks` ADD COLUMN `plannedDate` TEXT")
                db.execSQL("ALTER TABLE `tasks` ADD COLUMN `plannedTime` TEXT")
                db.execSQL("ALTER TABLE `tasks` ADD COLUMN `deadlineDate` TEXT")
                db.execSQL("ALTER TABLE `tasks` ADD COLUMN `deadlineTime` TEXT")
                db.execSQL("UPDATE `tasks` SET `status` = 'in-progress' WHERE `status` = 'doing'")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `subtasks` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`taskId` INTEGER NOT NULL, " +
                        "`title` TEXT NOT NULL, " +
                        "`done` INTEGER NOT NULL, " +
                        "`position` INTEGER NOT NULL, " +
                        "FOREIGN KEY(`taskId`) REFERENCES `tasks`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_subtasks_taskId` ON `subtasks` (`taskId`)"
                )
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `note_folders` (" +
                        "`id` TEXT NOT NULL, " +
                        "`name` TEXT NOT NULL, " +
                        "`parentId` TEXT, " +
                        "PRIMARY KEY(`id`))"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_note_folders_parentId` ON `note_folders` (`parentId`)"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `task_lists` (" +
                        "`id` TEXT NOT NULL, " +
                        "`name` TEXT NOT NULL, " +
                        "PRIMARY KEY(`id`))"
                )
                db.execSQL(
                    "ALTER TABLE `notes` ADD COLUMN `folderId` TEXT DEFAULT NULL REFERENCES `note_folders`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_notes_folderId` ON `notes` (`folderId`)"
                )
                db.execSQL(
                    "ALTER TABLE `tasks` ADD COLUMN `listId` TEXT DEFAULT NULL REFERENCES `task_lists`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_tasks_listId` ON `tasks` (`listId`)"
                )
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `legacy_imports` (" +
                        "`sha256` TEXT NOT NULL, " +
                        "`sourceVersion` INTEGER NOT NULL, " +
                        "`byteCount` INTEGER NOT NULL, " +
                        "`chunkCount` INTEGER NOT NULL, " +
                        "`importedAt` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`sha256`))"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `legacy_import_chunks` (" +
                        "`importSha` TEXT NOT NULL, " +
                        "`chunkIndex` INTEGER NOT NULL, " +
                        "`bytes` BLOB NOT NULL, " +
                        "PRIMARY KEY(`importSha`, `chunkIndex`), " +
                        "FOREIGN KEY(`importSha`) REFERENCES `legacy_imports`(`sha256`) ON UPDATE NO ACTION ON DELETE CASCADE )"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `legacy_id_map` (" +
                        "`importSha` TEXT NOT NULL, " +
                        "`kind` TEXT NOT NULL, " +
                        "`parentLegacyId` TEXT NOT NULL, " +
                        "`legacyId` TEXT NOT NULL, " +
                        "`nativeId` TEXT, " +
                        "PRIMARY KEY(`importSha`, `kind`, `parentLegacyId`, `legacyId`), " +
                        "FOREIGN KEY(`importSha`) REFERENCES `legacy_imports`(`sha256`) ON UPDATE NO ACTION ON DELETE CASCADE )"
                )
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `stored_files` (" +
                        "`id` TEXT NOT NULL, `displayName` TEXT NOT NULL, " +
                        "`mimeType` TEXT NOT NULL, `byteCount` INTEGER NOT NULL, " +
                        "`sha256` TEXT NOT NULL, `chunkCount` INTEGER NOT NULL, " +
                        "`importedAt` INTEGER NOT NULL, PRIMARY KEY(`id`))"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_stored_files_sha256` ON `stored_files` (`sha256`)"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `stored_file_chunks` (" +
                        "`fileId` TEXT NOT NULL, `chunkIndex` INTEGER NOT NULL, `bytes` BLOB NOT NULL, " +
                        "PRIMARY KEY(`fileId`, `chunkIndex`), " +
                        "FOREIGN KEY(`fileId`) REFERENCES `stored_files`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)"
                )
            }
        }

        @Volatile
        private var INSTANCE: LifeDatabase? = null

        fun get(context: Context): LifeDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    LifeDatabase::class.java,
                    "lifelab-native.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
                    .build()
                    .also { INSTANCE = it }
            }
    }
}
