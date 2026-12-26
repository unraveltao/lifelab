package com.unravel.lifelab.nativeapp

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.gson.JsonParser
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LegacyImportRepositoryTest {
    private fun fixtureRaw(): ByteArray {
        val fixtureBytes = InstrumentationRegistry.getInstrumentation().context.assets.open("legacy-fixtures/v2-expected-v3.json").use { it.readBytes() }
        val root = JsonParser.parseString(String(fixtureBytes, Charsets.UTF_8)).asJsonObject
        val task = root.getAsJsonArray("tasks")[0].asJsonObject
        val subtasks = task.getAsJsonArray("subtasks")
        subtasks.add(
            JsonParser.parseString(
                """{"id":"child-1","title":"Synthetic child","done":false}""",
            ),
        )
        return root.toString().toByteArray(Charsets.UTF_8)
    }

    private fun mappingFor(
        mappings: List<LegacyIdMap>,
        kind: String,
        legacyId: String,
        parentLegacyId: String = "",
    ): LegacyIdMap = mappings.single {
        it.kind == kind && it.legacyId == legacyId && it.parentLegacyId == parentLegacyId
    }

    private suspend fun expectImportFailure(
        repo: LegacyImportRepository,
        raw: ByteArray,
        importedAt: Long,
        expected: LegacyImportReason,
    ): LegacyImportException {
        try {
            repo.importBackup(raw, importedAt = importedAt)
        } catch (e: LegacyImportException) {
            assertEquals(expected, e.reason)
            return e
        }
        fail("Expected LegacyImportException with reason $expected")
        throw AssertionError("Expected LegacyImportException with reason $expected")
    }

    private suspend fun assertImportedState(
        db: LifeDatabase,
        sha: String,
        raw: ByteArray,
    ) {
        val archiveDao = db.legacyArchiveDao()
        assertNotNull(archiveDao.getImport(sha))
        assertEquals(1, archiveDao.countImports())
        assertEquals(18L, archiveDao.nativeRecordCount())

        val mappings = archiveDao.getMappings(sha)
        val notes = db.noteDao().observeAll().first()
        val tasks = db.taskDao().observeAll().first()
        val subtasks = db.subtaskDao().observeAll().first()
        val folders = db.noteFolderDao().observeAll().first()
        val lists = db.taskListDao().observeAll().first()

        assertEquals(2, notes.size)
        assertEquals(1, tasks.size)
        assertEquals(1, subtasks.size)
        assertEquals(7, folders.size)
        assertEquals(7, lists.size)

        val medicalNote = notes.single { it.title == "模拟体检" }
        val freeNote = notes.single { it.title == "旧笔记" }
        assertTrue(medicalNote.id > 0L)
        assertTrue(freeNote.id > 0L)

        val medicalNoteMapping = mappingFor(mappings, "note", "legacy-medical")
        val freeNoteMapping = mappingFor(mappings, "note", "legacy-free")
        assertEquals(medicalNote.id.toString(), medicalNoteMapping.nativeId)
        assertEquals(freeNote.id.toString(), freeNoteMapping.nativeId)

        val task = tasks.single()
        assertEquals("模拟任务", task.title)
        assertEquals("all", task.listId)
        assertEquals(StatusLogic.DONE, task.status)
        assertTrue(task.starred)
        assertTrue(task.id > 0L)

        val taskMapping = mappingFor(mappings, "task", "task-1")
        assertEquals(task.id.toString(), taskMapping.nativeId)

        val child = subtasks.single()
        assertEquals("Synthetic child", child.title)
        assertFalse(child.done)
        assertEquals(task.id, child.taskId)
        assertTrue(child.id > 0L)

        val taskChildren = db.subtaskDao().getForTask(task.id)
        assertEquals(1, taskChildren.size)
        assertEquals(child.id, taskChildren.single().id)

        val subtaskMapping = mappingFor(mappings, "subtask", "child-1", "task-1")
        assertEquals(child.id.toString(), subtaskMapping.nativeId)

        val taskNoteMapping = mappingFor(mappings, "task_note", "legacy-free", "task-1")
        assertEquals(freeNote.id.toString(), taskNoteMapping.nativeId)
        assertEquals(freeNoteMapping.nativeId, taskNoteMapping.nativeId)

        val inboxMapping = mappingFor(mappings, "list", "inbox")
        assertNull(inboxMapping.nativeId)

        assertEquals(7, mappings.count { it.kind == "folder" })
        assertEquals(8, mappings.count { it.kind == "list" })
        assertEquals(2, mappings.count { it.kind == "note" })
        assertEquals(1, mappings.count { it.kind == "task" })
        assertEquals(1, mappings.count { it.kind == "subtask" })
        assertEquals(1, mappings.count { it.kind == "task_note" })

        val restored = LegacyImportRepository(db).restoreOriginal(sha)
        assertTrue(raw.contentEquals(restored))
    }

    @Test
    fun realImportMapsIdsRejectsDuplicateAndRestoresOriginalBytes() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val raw = fixtureRaw()
        val db = Room.inMemoryDatabaseBuilder(context, LifeDatabase::class.java).build()
        try {
            runBlocking {
                val repo = LegacyImportRepository(db)
                val result = repo.importBackup(raw, importedAt = 100L)

                assertFalse(result.alreadyImported)
                assertEquals(64, result.sha256.length)
                assertEquals(2, result.noteCount)
                assertEquals(1, result.taskCount)
                assertEquals(1, result.subtaskCount)
                assertImportedState(db, result.sha256, raw)

                val beforeCount = db.legacyArchiveDao().nativeRecordCount()
                val repeated = repo.importBackup(raw, importedAt = 200L)

                assertTrue(repeated.alreadyImported)
                assertEquals(result.sha256, repeated.sha256)
                assertEquals(2, repeated.noteCount)
                assertEquals(1, repeated.taskCount)
                assertEquals(1, repeated.subtaskCount)
                assertEquals(1, db.legacyArchiveDao().countImports())
                assertEquals(beforeCount, db.legacyArchiveDao().nativeRecordCount())
                assertImportedState(db, result.sha256, raw)
            }
        } finally {
            db.close()
        }
    }

    @Test
    fun rejectsDifferentArchiveAndNonEmptyDatabase() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val raw = fixtureRaw()

        val importedDb = Room.inMemoryDatabaseBuilder(context, LifeDatabase::class.java).build()
        try {
            runBlocking {
                val repo = LegacyImportRepository(importedDb)
                val original = repo.importBackup(raw, importedAt = 100L)
                val differentRaw = (String(raw, Charsets.UTF_8) + " \n").toByteArray(Charsets.UTF_8)

                expectImportFailure(
                    repo = repo,
                    raw = differentRaw,
                    importedAt = 200L,
                    expected = LegacyImportReason.DIFFERENT_ARCHIVE,
                )

                assertEquals(1, importedDb.legacyArchiveDao().countImports())
                assertImportedState(importedDb, original.sha256, raw)
            }
        } finally {
            importedDb.close()
        }

        val seededDb = Room.inMemoryDatabaseBuilder(context, LifeDatabase::class.java).build()
        try {
            runBlocking {
                seededDb.noteDao().insert(
                    Note(
                        title = "Synthetic",
                        body = "Seed",
                        updatedAt = 1L,
                    ),
                )
                val repo = LegacyImportRepository(seededDb)

                expectImportFailure(
                    repo = repo,
                    raw = raw,
                    importedAt = 100L,
                    expected = LegacyImportReason.ALREADY_HAS_DATA,
                )

                assertEquals(0, seededDb.legacyArchiveDao().countImports())
                assertEquals(1L, seededDb.legacyArchiveDao().nativeRecordCount())
                assertTrue(seededDb.legacyArchiveDao().getMappings(sha256Of(raw)).isEmpty())

                val notes = seededDb.noteDao().observeAll().first()
                assertEquals(1, notes.size)
                assertEquals("Synthetic", notes.single().title)
                assertEquals("Seed", notes.single().body)
                assertEquals(1L, notes.single().updatedAt)
                assertTrue(seededDb.taskDao().observeAll().first().isEmpty())
                assertTrue(seededDb.subtaskDao().observeAll().first().isEmpty())
                assertTrue(seededDb.noteFolderDao().observeAll().first().isEmpty())
                assertTrue(seededDb.taskListDao().observeAll().first().isEmpty())
            }
        } finally {
            seededDb.close()
        }
    }

    @Test
    fun childFirstImportAndRepeatAfterTrashPreserveLinksAndArchive() = runBlocking {
        val root = JsonParser.parseString(String(fixtureRaw(), Charsets.UTF_8)).asJsonObject
        val folders = root.getAsJsonArray("folders")
        val child = folders.remove(folders.size() - 1)
        val first = folders.set(0, child)
        folders.add(first)
        val raw = root.toString().toByteArray(Charsets.UTF_8)
        val db = Room.inMemoryDatabaseBuilder(
            InstrumentationRegistry.getInstrumentation().targetContext, LifeDatabase::class.java
        ).build()
        try {
            val repo = LegacyImportRepository(db)
            val result = repo.importBackup(raw)
            val original = db.legacyArchiveDao().getMappings(result.sha256)
            val task = db.taskDao().observeAll().first().single()
            val trash = LifecycleRepository(db).change(listOf(task.lifecycleRef()), LifecycleAction.TRASH)
            assertTrue(repo.importBackup(raw).alreadyImported)
            assertTrue(db.taskDao().observeByLifecycle("active").first().isEmpty())
            LifecycleRepository(db).change(trash.changed, LifecycleAction.RESTORE)
            assertEquals(original, db.legacyArchiveDao().getMappings(result.sha256))
            assertImportedState(db, result.sha256, raw)
        } finally { db.close() }
    }

    @Test
    fun trashAloneIsNotAnEmptyWorkspace() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(
            InstrumentationRegistry.getInstrumentation().targetContext, LifeDatabase::class.java
        ).build()
        try {
            db.noteDao().insert(Note(title = "Keep", body = "Synthetic"))
            db.noteDao().delete(db.noteDao().observeAll().first().single())
            expectImportFailure(LegacyImportRepository(db), fixtureRaw(), 123L, LegacyImportReason.ALREADY_HAS_DATA)
            assertEquals("Keep", db.noteDao().observeByLifecycle("trash").first().single().title)
        } finally { db.close() }
    }

    @Test
    fun triggerFailureRollsBackImportAndRetrySucceedsAfterTriggerRemoved() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val raw = fixtureRaw()
        val db = Room.inMemoryDatabaseBuilder(context, LifeDatabase::class.java).build()
        try {
            runBlocking {
                val repo = LegacyImportRepository(db)
                val sqlite = db.openHelper.writableDatabase
                sqlite.execSQL(
                    "CREATE TRIGGER synthetic_fail_tasks " +
                        "BEFORE INSERT ON tasks " +
                        "BEGIN SELECT RAISE(ABORT, 'synthetic failure'); END",
                )

                expectImportFailure(
                    repo = repo,
                    raw = raw,
                    importedAt = 100L,
                    expected = LegacyImportReason.IMPORT_FAILED,
                )

                assertEquals(0, db.legacyArchiveDao().countImports())
                assertEquals(0L, db.legacyArchiveDao().nativeRecordCount())
                assertTrue(db.noteDao().observeAll().first().isEmpty())
                assertTrue(db.taskDao().observeAll().first().isEmpty())
                assertTrue(db.subtaskDao().observeAll().first().isEmpty())
                assertTrue(db.noteFolderDao().observeAll().first().isEmpty())
                assertTrue(db.taskListDao().observeAll().first().isEmpty())

                sqlite.execSQL("DROP TRIGGER synthetic_fail_tasks")

                val retried = repo.importBackup(raw, importedAt = 200L)
                assertFalse(retried.alreadyImported)
                assertEquals(2, retried.noteCount)
                assertEquals(1, retried.taskCount)
                assertEquals(1, retried.subtaskCount)
                assertImportedState(db, retried.sha256, raw)
            }
        } finally {
            db.close()
        }
    }

    @Test
    fun persistedArchiveSurvivesReopenAndRestoresOriginalBytes() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val raw = fixtureRaw()
        val dbName = "lifelab-legacy-import-persist-test-${System.nanoTime()}.db"
        var db: LifeDatabase? = null
        try {
            runBlocking {
                db = Room.databaseBuilder(context, LifeDatabase::class.java, dbName).build()
                val first = LegacyImportRepository(db!!).importBackup(raw, importedAt = 42L)
                assertFalse(first.alreadyImported)
                assertEquals(2, first.noteCount)
                assertEquals(1, first.taskCount)
                assertEquals(1, first.subtaskCount)

                db?.close()
                db = null

                val reopened = Room.databaseBuilder(context, LifeDatabase::class.java, dbName).build()
                db = reopened
                val restored = LegacyImportRepository(reopened).restoreOriginal(first.sha256)
                assertTrue(raw.contentEquals(restored))
                assertImportedState(reopened, first.sha256, raw)
            }
        } finally {
            db?.close()
            context.deleteDatabase(dbName)
        }
    }

    private fun sha256Of(raw: ByteArray): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256").digest(raw)
        return digest.joinToString("") { "%02x".format(it) }
    }
}
