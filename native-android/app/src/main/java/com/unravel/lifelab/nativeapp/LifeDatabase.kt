package com.unravel.lifelab.nativeapp

import android.content.Context
import android.os.Build
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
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
    val parentId: String? = null,
    @ColumnInfo(name = "lifecycle", defaultValue = "'active'")
    val lifecycle: String = "active",
    @ColumnInfo(name = "lifecycleRevision", defaultValue = "0")
    val lifecycleRevision: Int = 0,
    @ColumnInfo(name = "trashedAt")
    val trashedAt: Long? = null,
    @ColumnInfo(name = "trashOrigin")
    val trashOrigin: String? = null
)

@Entity(tableName = "task_lists")
data class TaskList(
    @PrimaryKey val id: String,
    val name: String,
    @ColumnInfo(name = "lifecycle", defaultValue = "'active'")
    val lifecycle: String = "active",
    @ColumnInfo(name = "lifecycleRevision", defaultValue = "0")
    val lifecycleRevision: Int = 0,
    @ColumnInfo(name = "trashedAt")
    val trashedAt: Long? = null,
    @ColumnInfo(name = "trashOrigin")
    val trashOrigin: String? = null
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
    val folderId: String? = null,
    @ColumnInfo(name = "lifecycle", defaultValue = "'active'")
    val lifecycle: String = "active",
    @ColumnInfo(name = "lifecycleRevision", defaultValue = "0")
    val lifecycleRevision: Int = 0,
    @ColumnInfo(name = "trashedAt")
    val trashedAt: Long? = null,
    @ColumnInfo(name = "trashOrigin")
    val trashOrigin: String? = null,
    @ColumnInfo(defaultValue = "0")
    val writeRevision: Long = 0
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
    val listId: String? = null,
    @ColumnInfo(name = "lifecycle", defaultValue = "'active'")
    val lifecycle: String = "active",
    @ColumnInfo(name = "lifecycleRevision", defaultValue = "0")
    val lifecycleRevision: Int = 0,
    @ColumnInfo(name = "trashedAt")
    val trashedAt: Long? = null,
    @ColumnInfo(name = "trashOrigin")
    val trashOrigin: String? = null,
    @ColumnInfo(defaultValue = "0")
    val writeRevision: Long = 0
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
    val position: Int = 0,
    val removedAt: Long? = null
)

@Dao
interface SubtaskDao {
    @Query("SELECT * FROM subtasks WHERE taskId = :taskId AND removedAt IS NULL ORDER BY position ASC, id ASC")
    fun observeForTask(taskId: Long): Flow<List<Subtask>>

    @Query("SELECT * FROM subtasks WHERE taskId = :taskId AND removedAt IS NULL ORDER BY position ASC, id ASC")
    suspend fun getForTask(taskId: Long): List<Subtask>

    @Query("SELECT * FROM subtasks WHERE removedAt IS NULL ORDER BY taskId ASC, position ASC, id ASC")
    fun observeAll(): Flow<List<Subtask>>

    @Insert
    suspend fun insert(subtask: Subtask): Long

    @Update
    suspend fun update(subtask: Subtask): Int

    @Query("UPDATE subtasks SET removedAt = :removedAt WHERE taskId = :taskId AND id = :id AND removedAt IS NULL")
    suspend fun retire(taskId: Long, id: Long, removedAt: Long): Int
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
        StoredFileChunk::class,
        LifecycleEvent::class,
        LifecycleMember::class,
        RetentionSetting::class,
        FinanceAccountRow::class,
        FinanceCategoryRow::class,
        FinanceBatch::class,
        FinanceTarget::class,
        FinanceRevision::class,
        RecordEdge::class,
        MetricVersion::class,
        MetricDisplay::class,
        MetricReading::class,
        PersonalBatch::class,
        PersonalTarget::class,
        PersonalRevision::class,
        FitnessExerciseRow::class,
        FitnessPlanRow::class,
        FitnessPlanExerciseRow::class,
        FitnessSessionRow::class,
        FitnessSessionSnapshotRow::class,
        LabExperimentRow::class,
        LabSessionRow::class,
        InsightsNoteReceipt::class
    ],
    version = 13,
    exportSchema = false
)
@TypeConverters(LedgerTypes::class)
abstract class LifeDatabase : RoomDatabase() {
    internal abstract fun financeDao(): FinanceDao

    internal abstract fun metricDao(): MetricDao

    internal abstract fun personalDao(): PersonalDao

    internal abstract fun fitnessDao(): FitnessDao

    internal abstract fun labDao(): LabDao

    internal abstract fun insightsDao(): InsightsNoteReceiptDao

    abstract fun lifecycleDao(): LifecycleDao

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

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                listOf("notes", "tasks", "note_folders", "task_lists").forEach { table ->
                    db.execSQL("ALTER TABLE `$table` ADD COLUMN `lifecycle` TEXT NOT NULL DEFAULT 'active'")
                    db.execSQL("ALTER TABLE `$table` ADD COLUMN `lifecycleRevision` INTEGER NOT NULL DEFAULT 0")
                    db.execSQL("ALTER TABLE `$table` ADD COLUMN `trashedAt` INTEGER")
                    db.execSQL("ALTER TABLE `$table` ADD COLUMN `trashOrigin` TEXT")
                }
            }
        }

        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE notes ADD COLUMN writeRevision INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE tasks ADD COLUMN writeRevision INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    "CREATE TABLE lifecycle_events (" +
                        "eventId INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, action TEXT NOT NULL, " +
                        "occurredAt INTEGER NOT NULL, root_kind TEXT, root_itemId TEXT, " +
                        "memberCount INTEGER NOT NULL, undoOf INTEGER)"
                )
                db.execSQL(
                    "CREATE TABLE lifecycle_members (" +
                        "eventId INTEGER NOT NULL, kind TEXT NOT NULL, itemId TEXT NOT NULL, " +
                        "old_lifecycle TEXT NOT NULL, old_lifecycleRevision INTEGER NOT NULL, " +
                        "old_trashedAt INTEGER, old_trashOrigin TEXT, old_parentId TEXT, old_writeRevision INTEGER NOT NULL, " +
                        "new_lifecycle TEXT NOT NULL, new_lifecycleRevision INTEGER NOT NULL, " +
                        "new_trashedAt INTEGER, new_trashOrigin TEXT, new_parentId TEXT, new_writeRevision INTEGER NOT NULL, " +
                        "PRIMARY KEY(eventId, kind, itemId), " +
                        "FOREIGN KEY(eventId) REFERENCES lifecycle_events(eventId) ON UPDATE NO ACTION ON DELETE NO ACTION)"
                )
                db.execSQL(
                    "CREATE INDEX index_lifecycle_members_kind_itemId_eventId " +
                        "ON lifecycle_members(kind, itemId, eventId)"
                )
                db.execSQL(
                    "CREATE TABLE trash_retention (" +
                        "id INTEGER NOT NULL PRIMARY KEY, days INTEGER NOT NULL, enabledAt INTEGER NOT NULL)"
                )
            }
        }

        val MIGRATION_7_8: Migration = FinanceMigration7To8
        val MIGRATION_8_9: Migration = Migration8To9
        val MIGRATION_9_10: Migration = Migration9To10
        val MIGRATION_10_11: Migration = FitnessMigration10To11
        val MIGRATION_11_12: Migration = LabMigration11To12
        val MIGRATION_12_13: Migration = InsightsMigration12To13

        @Volatile
        private var INSTANCE: LifeDatabase? = null

        private object DurableWrites : RoomDatabase.Callback() {
            override fun onOpen(db: SupportSQLiteDatabase) {
                // Acknowledged ledger and lifecycle commits must survive abrupt device shutdown.
                // EXTRA includes FULL WAL sync and protects directory changes in rollback mode.
                val sync = "PRAGMA synchronous = EXTRA"
                if (db.isExecPerConnectionSQLSupported) {
                    db.execPerConnectionSQL(sync, null)
                } else {
                    // The older framework uses one connection with TRUNCATE below.
                    db.execSQL(sync)
                }
            }
        }

        internal fun openFile(context: Context, name: String): LifeDatabase {
            val builder = Room.databaseBuilder(context.applicationContext, LifeDatabase::class.java, name)
                .addMigrations(
                    MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5,
                    MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11,
                    MIGRATION_11_12, MIGRATION_12_13,
                )
                .addCallback(DurableWrites)
            if (Build.VERSION.SDK_INT < 30) builder.setJournalMode(JournalMode.TRUNCATE)
            return builder.build()
        }

        fun get(context: Context): LifeDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: openFile(context, "lifelab-native.db").also { INSTANCE = it }
            }
    }
}
