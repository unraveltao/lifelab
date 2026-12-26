package com.unravel.lifelab.nativeapp

import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LifeDatabaseMigrationTest {
    @Test
    fun migrate1To7PreservesNotesTasksAndMigratesDoing() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dbName = "lifelab-migration-test-${System.nanoTime()}.db"
        var v1Helper: SupportSQLiteOpenHelper? = null
        var roomDb: LifeDatabase? = null
        try {
            val callback = object : SupportSQLiteOpenHelper.Callback(1) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    createV1(db)
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            }

            v1Helper = FrameworkSQLiteOpenHelperFactory().create(
                SupportSQLiteOpenHelper.Configuration.builder(context)
                    .name(dbName)
                    .callback(callback)
                    .build()
            )
            v1Helper.writableDatabase.apply {
                execSQL(
                    "INSERT INTO `notes` (`id`, `title`, `body`, `starred`, `updatedAt`) " +
                        "VALUES (1, 'Keep note', 'Body', 0, 100)"
                )
                execSQL(
                    "INSERT INTO `tasks` (`id`, `title`, `summary`, `body`, `starred`, `status`) " +
                        "VALUES (1, 'Legacy doing', 's', 'b', 0, 'doing')"
                )
                execSQL(
                    "INSERT INTO `tasks` (`id`, `title`, `summary`, `body`, `starred`, `status`) " +
                        "VALUES (2, 'Todo task', '', '', 1, 'todo')"
                )
                close()
            }
            v1Helper.close()
            v1Helper = null

            roomDb = Room.databaseBuilder(context, LifeDatabase::class.java, dbName)
                .addMigrations(
                    LifeDatabase.MIGRATION_1_2,
                    LifeDatabase.MIGRATION_2_3,
                    LifeDatabase.MIGRATION_3_4,
                    LifeDatabase.MIGRATION_4_5,
                    LifeDatabase.MIGRATION_5_6,
                    LifeDatabase.MIGRATION_6_7,
                    LifeDatabase.MIGRATION_7_8,
                    LifeDatabase.MIGRATION_8_9, LifeDatabase.MIGRATION_9_10, LifeDatabase.MIGRATION_10_11, LifeDatabase.MIGRATION_11_12, LifeDatabase.MIGRATION_12_13
                )
                .allowMainThreadQueries()
                .build()
            val db = roomDb.openHelper.writableDatabase
            assertEquals(13, db.version)

            listOf("notes" to 1, "tasks" to 2).forEach { (table, expectedCount) ->
                db.query("SELECT lifecycle, lifecycleRevision, trashedAt, trashOrigin FROM `$table`").use { cursor ->
                    assertEquals(expectedCount, cursor.count)
                    while (cursor.moveToNext()) {
                        assertEquals("active", cursor.getString(0))
                        assertEquals(0, cursor.getInt(1))
                        assertTrue(cursor.isNull(2))
                        assertTrue(cursor.isNull(3))
                    }
                }
            }

            db.query(
                "SELECT `id`, `title`, `body`, `starred`, `updatedAt` " +
                    "FROM `notes` WHERE `id` = 1"
            ).use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(1L, cursor.getLong(0))
                assertEquals("Keep note", cursor.getString(1))
                assertEquals("Body", cursor.getString(2))
                assertEquals(0, cursor.getInt(3))
                assertEquals(100L, cursor.getLong(4))
            }

            db.query(
                "SELECT `id`, `title`, `summary`, `body`, `starred`, `status`, " +
                    "`plannedDate`, `plannedTime`, `deadlineDate`, `deadlineTime` " +
                    "FROM `tasks` WHERE `id` = 1"
            ).use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(1L, cursor.getLong(0))
                assertEquals("Legacy doing", cursor.getString(1))
                assertEquals("s", cursor.getString(2))
                assertEquals("b", cursor.getString(3))
                assertEquals(0, cursor.getInt(4))
                assertEquals("in-progress", cursor.getString(5))
                assertTrue(cursor.isNull(6))
                assertTrue(cursor.isNull(7))
                assertTrue(cursor.isNull(8))
                assertTrue(cursor.isNull(9))
            }

            db.query(
                "SELECT `id`, `title`, `starred`, `status` FROM `tasks` WHERE `id` = 2"
            ).use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(2L, cursor.getLong(0))
                assertEquals("Todo task", cursor.getString(1))
                assertEquals(1, cursor.getInt(2))
                assertEquals("todo", cursor.getString(3))
            }

            db.execSQL(
                "INSERT INTO `subtasks` (`taskId`, `title`, `done`, `position`) " +
                    "VALUES (1, 'Child A', 0, 0)"
            )
            db.execSQL(
                "INSERT INTO `subtasks` (`taskId`, `title`, `done`, `position`) " +
                    "VALUES (2, 'Child B', 1, 0)"
            )
            db.query("SELECT COUNT(*) FROM `subtasks` WHERE `taskId` = 1").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(1, cursor.getInt(0))
            }
            db.query("SELECT COUNT(*) FROM `subtasks` WHERE `taskId` = 2").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(1, cursor.getInt(0))
            }

            db.query("SELECT COUNT(*) FROM `legacy_imports`").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(0, cursor.getInt(0))
            }
            db.query("SELECT COUNT(*) FROM `legacy_import_chunks`").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(0, cursor.getInt(0))
            }
            db.query("SELECT COUNT(*) FROM `legacy_id_map`").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(0, cursor.getInt(0))
            }

            db.execSQL(
                "INSERT INTO `legacy_imports` " +
                    "(`sha256`, `sourceVersion`, `byteCount`, `chunkCount`, `importedAt`) " +
                    "VALUES ('fixture-sha', 1, 1, 1, 1)"
            )
            db.execSQL(
                "INSERT INTO `legacy_import_chunks` (`importSha`, `chunkIndex`, `bytes`) " +
                    "VALUES ('fixture-sha', 0, X'61')"
            )
            db.execSQL(
                "INSERT INTO `legacy_id_map` " +
                    "(`importSha`, `kind`, `parentLegacyId`, `legacyId`, `nativeId`) " +
                    "VALUES ('fixture-sha', 'subtask', 'parent-a', 'child-1', 'native-1')"
            )
            db.execSQL(
                "INSERT INTO `legacy_id_map` " +
                    "(`importSha`, `kind`, `parentLegacyId`, `legacyId`, `nativeId`) " +
                    "VALUES ('fixture-sha', 'subtask', 'parent-b', 'child-1', 'native-2')"
            )
            db.query(
                "SELECT `byteCount`, `chunkCount` FROM `legacy_imports` " +
                    "WHERE `sha256` = 'fixture-sha'"
            ).use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(1L, cursor.getLong(0))
                assertEquals(1, cursor.getInt(1))
            }
            db.query(
                "SELECT `bytes` FROM `legacy_import_chunks` " +
                    "WHERE `importSha` = 'fixture-sha' AND `chunkIndex` = 0"
            ).use { cursor ->
                assertTrue(cursor.moveToFirst())
                val blob = cursor.getBlob(0)
                assertEquals(1, blob.size)
                assertEquals(0x61, blob[0].toInt())
            }
            db.query(
                "SELECT COUNT(*), COUNT(DISTINCT `parentLegacyId`) FROM `legacy_id_map` " +
                    "WHERE `importSha` = 'fixture-sha' AND `kind` = 'subtask' AND `legacyId` = 'child-1'"
            ).use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(2, cursor.getInt(0))
                assertEquals(2, cursor.getInt(1))
            }

            db.execSQL("DELETE FROM `tasks` WHERE `id` = 1")
            db.query("SELECT COUNT(*) FROM `tasks` WHERE `id` = 1").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(0, cursor.getInt(0))
            }
            db.query("SELECT COUNT(*) FROM `subtasks` WHERE `taskId` = 1").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(0, cursor.getInt(0))
            }
            db.query("SELECT COUNT(*) FROM `subtasks` WHERE `taskId` = 2").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(1, cursor.getInt(0))
            }

            var childErrorThrown = false
            db.beginTransaction()
            try {
                db.execSQL(
                    "INSERT INTO `subtasks` (`taskId`, `title`, `done`, `position`) " +
                        "VALUES (2, 'Rollback child', 0, 1)"
                )
                db.execSQL(
                    "INSERT INTO `subtasks` (`taskId`, `title`, `done`, `position`) " +
                        "VALUES (999, 'Foreign child', 0, 2)"
                )
                db.setTransactionSuccessful()
            } catch (e: Exception) {
                childErrorThrown = true
            } finally {
                db.endTransaction()
            }
            assertTrue(childErrorThrown)
            db.query("SELECT COUNT(*) FROM `subtasks` WHERE `taskId` = 2").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(1, cursor.getInt(0))
            }

            db.query("SELECT COUNT(*) FROM `note_folders`").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(0, cursor.getInt(0))
            }
            db.query("SELECT COUNT(*) FROM `task_lists`").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(0, cursor.getInt(0))
            }
            db.query("SELECT `folderId` FROM `notes` WHERE `id` = 1").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertTrue(cursor.isNull(0))
            }
            db.query("SELECT `listId` FROM `tasks` WHERE `id` = 2").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertTrue(cursor.isNull(0))
            }

            db.execSQL(
                "INSERT INTO `note_folders` (`id`, `name`, `parentId`) " +
                    "VALUES ('folder-1', 'Synthetic Folder', NULL)"
            )
            db.execSQL(
                "INSERT INTO `task_lists` (`id`, `name`) VALUES ('list-1', 'Synthetic List')"
            )
            listOf("note_folders", "task_lists").forEach { table ->
                db.query("SELECT lifecycle, lifecycleRevision, trashedAt, trashOrigin FROM `$table`").use { cursor ->
                    assertTrue(cursor.moveToFirst())
                    assertEquals("active", cursor.getString(0))
                    assertEquals(0, cursor.getInt(1))
                    assertTrue(cursor.isNull(2))
                    assertTrue(cursor.isNull(3))
                    assertTrue(!cursor.moveToNext())
                }
            }
            db.execSQL("UPDATE `notes` SET `folderId` = 'folder-1' WHERE `id` = 1")
            db.execSQL("UPDATE `tasks` SET `listId` = 'list-1' WHERE `id` = 2")

            db.query("SELECT `folderId` FROM `notes` WHERE `id` = 1").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("folder-1", cursor.getString(0))
            }
            db.query("SELECT `listId` FROM `tasks` WHERE `id` = 2").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("list-1", cursor.getString(0))
            }

            db.execSQL("DELETE FROM `note_folders` WHERE `id` = 'folder-1'")
            db.execSQL("DELETE FROM `task_lists` WHERE `id` = 'list-1'")

            db.query("SELECT `id`, `folderId` FROM `notes` WHERE `id` = 1").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(1L, cursor.getLong(0))
                assertTrue(cursor.isNull(1))
            }
            db.query("SELECT `id`, `listId` FROM `tasks` WHERE `id` = 2").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(2L, cursor.getLong(0))
                assertTrue(cursor.isNull(1))
            }

            db.query("SELECT COUNT(*) FROM stored_files").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(0, cursor.getInt(0))
            }
            db.query("SELECT COUNT(*) FROM stored_file_chunks").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(0, cursor.getInt(0))
            }
            db.execSQL(
                "INSERT INTO stored_files (id, displayName, mimeType, byteCount, sha256, chunkCount, importedAt) " +
                    "VALUES ('fixture-file', 'fixture.txt', 'text/plain', 2, 'synthetic-sha', 2, 1)"
            )
            db.execSQL("INSERT INTO stored_file_chunks (fileId, chunkIndex, bytes) VALUES ('fixture-file', 1, X'62')")
            db.execSQL("INSERT INTO stored_file_chunks (fileId, chunkIndex, bytes) VALUES ('fixture-file', 0, X'61')")
            db.query("SELECT chunkIndex, bytes FROM stored_file_chunks WHERE fileId = 'fixture-file' ORDER BY chunkIndex").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(0, cursor.getInt(0))
                assertEquals(0x61, cursor.getBlob(1)[0].toInt())
                assertTrue(cursor.moveToNext())
                assertEquals(1, cursor.getInt(0))
                assertEquals(0x62, cursor.getBlob(1)[0].toInt())
                assertTrue(!cursor.moveToNext())
            }
            db.execSQL("DELETE FROM stored_files WHERE id = 'fixture-file'")
            db.query("SELECT COUNT(*) FROM stored_file_chunks WHERE fileId = 'fixture-file'").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(0, cursor.getInt(0))
            }

            db.query("PRAGMA integrity_check").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("ok", cursor.getString(0))
            }
            db.query("PRAGMA foreign_key_check").use { cursor ->
                assertTrue(!cursor.moveToFirst())
            }
        } finally {
            roomDb?.close()
            v1Helper?.close()
            context.deleteDatabase(dbName)
        }
    }

    private fun createV1(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `notes` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`title` TEXT NOT NULL, " +
                "`body` TEXT NOT NULL, " +
                "`starred` INTEGER NOT NULL, " +
                "`updatedAt` INTEGER NOT NULL)"
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `tasks` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`title` TEXT NOT NULL, " +
                "`summary` TEXT NOT NULL, " +
                "`body` TEXT NOT NULL, " +
                "`starred` INTEGER NOT NULL, " +
                "`status` TEXT NOT NULL)"
        )
    }

    @Test fun populatedPreviewAndSchemaSixUpgradePreserveRowsAndJournalAcrossReopen() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        for (version in listOf(5, 6)) {
            val name = "synthetic-lifecycle-$version-${System.nanoTime()}.db"
            val callback = object : SupportSQLiteOpenHelper.Callback(version) {
                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

                override fun onCreate(db: SupportSQLiteDatabase) {
                    createV1(db)
                    LifeDatabase.MIGRATION_1_2.migrate(db)
                    LifeDatabase.MIGRATION_2_3.migrate(db)
                    LifeDatabase.MIGRATION_3_4.migrate(db)
                    LifeDatabase.MIGRATION_4_5.migrate(db)
                    db.execSQL("INSERT INTO note_folders VALUES ('p','Parent',NULL), ('r','Root','p')")
                    db.execSQL("INSERT INTO notes VALUES (41,'Title','Body',1,100,'r')")
                    db.execSQL("INSERT INTO task_lists VALUES ('l','List')")
                    db.execSQL("INSERT INTO tasks VALUES (42,'Task','s','b',0,'done','2026-01-01',NULL,NULL,NULL,'l')")
                    db.execSQL("INSERT INTO subtasks VALUES (43,42,'Child',1,0)")
                    db.execSQL("INSERT INTO stored_files VALUES ('f','File','text/plain',1,'fixture',1,100)")
                    db.execSQL("INSERT INTO stored_file_chunks VALUES ('f',0,X'61')")
                    if (version == 6) {
                        LifeDatabase.MIGRATION_5_6.migrate(db)
                        db.execSQL("UPDATE notes SET lifecycle='archived', lifecycleRevision=3")
                    }
                }
            }
            fun open() = Room.databaseBuilder(context, LifeDatabase::class.java, name)
                .addMigrations(LifeDatabase.MIGRATION_5_6, LifeDatabase.MIGRATION_6_7, LifeDatabase.MIGRATION_7_8, LifeDatabase.MIGRATION_8_9, LifeDatabase.MIGRATION_9_10, LifeDatabase.MIGRATION_10_11, LifeDatabase.MIGRATION_11_12, LifeDatabase.MIGRATION_12_13)
                .build()
            try {
                val config = SupportSQLiteOpenHelper.Configuration.builder(context).name(name).callback(callback).build()
                FrameworkSQLiteOpenHelperFactory().create(config).use { it.writableDatabase }
                val state = if (version == 5) "active" else "archived"
                val revision = if (version == 5) 0 else 3
                val original = Note(41, "Title", "Body", true, 100, "r", state, revision)
                val upgraded = open()
                try {
                    val db = upgraded
                    assertEquals(original, db.noteDao().observeAll().first().single())
                    assertEquals(TrashRetention.NEVER, RetentionRepository(db).observe().first())
                    val repo = LifecycleRepository(db)
                    val root = db.lifecycleDao().folders().single { it.id == "r" }
                    repo.trash(repo.previewTrash(root.lifecycleRef()))
                } finally { upgraded.close() }
                val db = open()
                try {
                    val root = db.noteFolderDao().observeByLifecycle("trash").first().single()
                    LifecycleRepository(db).restoreCollection(root.lifecycleRef())
                    assertEquals(original.copy(lifecycleRevision = revision + 2), db.noteDao().observeAll().first().single())
                    val task = db.taskDao().observeAll().first().single()
                    assertEquals("l", task.listId)
                    assertEquals("done", task.status)
                    assertEquals("2026-01-01", task.plannedDate)
                    assertEquals(0L, task.writeRevision)
                    assertEquals(Subtask(43, 42, "Child", true, 0), db.subtaskDao().getForTask(42).single())
                    assertEquals(97, db.storedFileDao().getChunks("f").single().bytes.single().toInt())
                    db.openHelper.writableDatabase.query("PRAGMA foreign_key_check").use { assertTrue(!it.moveToFirst()) }
                } finally { db.close() }
            } finally {
                context.deleteDatabase(name)
            }
        }
    }
}
