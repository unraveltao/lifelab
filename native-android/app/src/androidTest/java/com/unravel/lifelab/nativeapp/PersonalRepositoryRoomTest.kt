package com.unravel.lifelab.nativeapp

import android.database.sqlite.SQLiteConstraintException
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.unravel.lifelab.nativeapp.ImportReview.Draft
import com.unravel.lifelab.nativeapp.ImportReview.Session
import com.unravel.lifelab.nativeapp.ImportReview.Source
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.math.BigDecimal
import java.time.LocalDate
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class PersonalRepositoryRoomTest {
    private fun id(n: Long) = UUID(0, n)
    private val day = LocalDate.of(2026, 12, 1)
    private val episode = PersonalEntry(id(1), SymptomEpisode("mild headache"), "  original ")
    private val update = PersonalEntry(id(2), SymptomUpdate(episode.id, "eased afternoon"), "original")
    private val session = Session(id(3), PersonalSpace.HEALTH.id, "HEALTH", Source.STRUCTURED, "fixture")
    private val rows = listOf(Draft("b", PersonalDraft(episode), "001"), Draft("a", PersonalDraft(update), "002"),
        Draft("c", PersonalDraft(null), "003"))
    private val picked = setOf("a", "b")
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    private inner class Store {
        val name = "synthetic-personal-" + UUID.randomUUID() + ".db"
        fun open() = Room.databaseBuilder(context, LifeDatabase::class.java, name)
            .addMigrations(LifeDatabase.MIGRATION_8_9, LifeDatabase.MIGRATION_9_10, LifeDatabase.MIGRATION_10_11, LifeDatabase.MIGRATION_11_12, LifeDatabase.MIGRATION_12_13).build()
        var db = open()
        val health get() = PersonalRepository(db, PersonalSpace.HEALTH)
        val mental get() = PersonalRepository(db, PersonalSpace.MENTAL)

        fun reopen() {
            db.close()
            db = open()
        }
    }

    private fun onDisk(test: suspend Store.() -> Unit) = runBlocking<Unit> {
        val store = Store()
        try {
            store.test()
            store.db.openHelper.writableDatabase.query("PRAGMA foreign_key_check").use { assertFalse(it.moveToFirst()) }
        } finally {
            store.db.close()
            context.deleteDatabase(store.name)
        }
    }

    private suspend inline fun <reified T : Throwable> rejects(block: () -> Unit) {
        val error = runCatching { block() }.exceptionOrNull()
        assertTrue("Expected " + T::class.java.simpleName + ", got " + error, error is T)
    }

    @Test fun onlySelectedFactsReplayAndUndoTogetherAfterReopen() = onDisk {
        val preview = health.review(session, rows)
        assertNotNull(preview.rows.last().error)
        assertNull(health.commit(preview, picked, false))
        rejects<IllegalArgumentException> { health.commit(preview, setOf("a"), true) }
        rejects<IllegalArgumentException> { health.commit(preview, picked + "c", true) }
        assertEquals(0L, db.legacyArchiveDao().nativeRecordCount())
        val receipt = requireNotNull(health.commit(preview, picked, true))
        reopen()
        assertEquals(setOf(episode, update), health.observe().first().map { it.entry }.toSet())
        assertEquals(update, health.updates(episode.id).first().single().entry)
        assertEquals(PersonalProvenance(session, "a", "002"), health.provenance(update.ref))
        assertNull(mental.provenance(update.ref))
        assertEquals(receipt, health.commit(health.review(session, rows.reversed()), picked, true))
        rejects<IllegalArgumentException> { health.commit(preview, setOf("b"), true) }
        rejects<IllegalArgumentException> { mental.commit(preview, picked, true) }
        val altered = rows.first().copy(payload = PersonalDraft(episode.copy(source = "different")))
        rejects<IllegalArgumentException> { health.commit(health.review(session, rows.drop(1) + altered), picked, true) }
        val reversed = health.undo(receipt)
        reopen()
        assertEquals(reversed, health.receipt(session.id))
        assertTrue(health.snapshot().isEmpty())
        assertEquals(2, db.personalDao().originals(session.spaceId).size)
        assertTrue(db.legacyArchiveDao().nativeRecordCount() > 0L)
        rejects<IllegalArgumentException> { health.commit(preview, picked, true) }
        rejects<IllegalArgumentException> { health.undo(receipt) }
        val reuse = listOf(Draft("x", PersonalDraft(episode.copy(id = id(10))), "001"), Draft("y", PersonalDraft(update)))
        assertTrue(health.review(session.copy(id = id(9)), reuse).rows.all { it.error != null })
    }

    @Test fun existingDependencyCannotChangeOrDisappearUnderAnUpdate() = onDisk {
        val saved = requireNotNull(health.create(episode, true, id(11)))
        val one = listOf(rows[1])
        val stale = health.review(session, one)
        val edited = health.edit(episode.copy(context = " user edit "), saved.revision)
        rejects<IllegalArgumentException> { health.edit(episode, 1) }
        rejects<IllegalArgumentException> { health.commit(stale, setOf("a"), true) }
        assertNull(health.receipt(session.id))
        val added = requireNotNull(health.create(update, true))
        rejects<IllegalArgumentException> { health.edit(update.copy(detail = SymptomUpdate(id(99), "other")), added.revision) }
        rejects<IllegalArgumentException> { health.undo(requireNotNull(health.receipt(id(11)))) }
        val trashed = health.change(episode.ref, edited.revision, LifecycleAction.TRASH)
        assertTrue(health.snapshot().isEmpty())
        assertEquals(trashed, health.snapshot(LifecycleState.TRASH).single())
        health.change(episode.ref, trashed.revision, LifecycleAction.RESTORE)
        reopen()
        assertEquals(added, health.updates(episode.id).first().single())
        assertEquals(saved.createdAt, health.snapshot().single { it.entry.id == episode.id }.createdAt)
    }

    @Test fun customLabelsZeroAndOptionalEventStayScopedAndVersioned() = onDisk {
        val event = PersonalEntry(id(1), Event("  Event\n"), "original", ObservedTime(day, "14:00:00", "UTC"))
        val labels = EmotionLabels(listOf(EmotionLabel(id(6), " A "), EmotionLabel(id(7), "B, C")))
        val scale = EmotionScale(id(8), 1, "Custom", BigDecimal.ZERO, BigDecimal.TEN)
        val detail = EmotionObservation(labels, event.id, EmotionIntensity(BigDecimal("0.00"), scale))
        val emotion = PersonalEntry(id(9), detail, "user", ObservedTime(day), " context ")
        health.create(episode, true)
        mental.create(event, true)
        val saved = requireNotNull(mental.create(emotion, true))
        val changed = detail.copy(intensity = EmotionIntensity(BigDecimal.ONE, scale.copy(maximum = BigDecimal.ONE)))
        rejects<IllegalArgumentException> { mental.edit(emotion.copy(detail = changed), saved.revision) }
        rejects<IllegalArgumentException> { health.create(event, true) }
        reopen()
        assertEquals(setOf(event, emotion), mental.snapshot().map { it.entry }.toSet())
        assertEquals(episode, health.snapshot().single().entry)
        val edge = mental.links.link(event.ref, emotion.ref)
        assertEquals(edge, mental.links.relatedTo(emotion.ref).single().related.linkId)
        assertEquals("  Event\n", mental.links.relatedTo(emotion.ref).single().title)
        val restricted = PersonalRepository(db, PersonalSpace.MENTAL) { _, ref ->
            if (ref == event.ref) LinkAccess.DENIED else LinkAccess.LINKABLE
        }
        assertTrue(restricted.snapshot().isEmpty())
        assertTrue(restricted.links.relatedTo(emotion.ref).isEmpty())
        rejects<SecurityException> { restricted.edit(emotion, saved.revision) }
        rejects<IllegalArgumentException> { health.links.link(episode.ref, event.ref) }
        rejects<IllegalArgumentException> { mental.links.link(event.ref, transactionRef(mental.space.id, id(12))) }
    }

    @Test fun linkedCreationPreservesPlacementAndExistingTaskAndFollowsLiveTitles() = onDisk {
        db.noteFolderDao().insert(NoteFolder("root", "Root"))
        db.noteFolderDao().insert(NoteFolder("child", "Child", "root"))
        db.taskListDao().insert(TaskList("list", "List"))
        val note = Note(title = "Page", body = " exact body ", folderId = "child", updatedAt = 42)
        val task = Task(title = " Task ", starred = true, listId = "list", status = StatusLogic.DONE,
            deadlineDate = "2026-12-27")
        val child = Subtask(taskId = 0, title = "Check", done = true)
        health.create(episode, true)
        assertNull(health.createLinkedNote(episode.ref, note, false))
        val denied = PersonalRepository(db, health.space) { _, ref ->
            if (ref is RecordId.Task) LinkAccess.READ_ONLY else LinkAccess.LINKABLE
        }
        rejects<SecurityException> { denied.createLinkedTask(episode.ref, task, true, listOf(child)) }
        rejects<LifecycleConflict> { health.createLinkedNote(episode.ref, note.copy(folderId = "missing"), true) }
        assertTrue(db.noteDao().observeAll().first().isEmpty())
        assertTrue(db.taskDao().observeAll().first().isEmpty())
        assertTrue(db.subtaskDao().observeAll().first().isEmpty())
        val page = requireNotNull(health.createLinkedNote(episode.ref, note, true)).target as RecordId.Note
        val action = requireNotNull(health.createLinkedTask(health.space.ref, task, true, listOf(child))).target as RecordId.Task
        val pair = health.links.link(page, action)
        assertEquals(pair, health.links.link(action, page))
        assertEquals(1, db.noteDao().moveCollection(page.id, "child", "root"))
        val moved = db.noteDao().observeAll().first().single()
        assertEquals("root", moved.folderId)
        assertEquals(note.body, moved.body)
        assertEquals(1, db.noteDao().updateEditedContent(page.id, "New", moved.body, false, 43,
            moved.lifecycleRevision, moved.writeRevision))
        reopen()
        assertEquals("New", health.links.observe(episode.ref).first().single().title)
        assertEquals(setOf(health.space.ref, page), health.links.relatedTo(action).map { it.related.target }.toSet())
        assertEquals(task.copy(id = action.id), db.taskDao().observeAll().first().single())
        assertTrue(db.subtaskDao().getForTask(action.id).single().done)
        val active = db.noteDao().observeAll().first().single()
        LifecycleRepository(db).change(listOf(active.lifecycleRef()), LifecycleAction.ARCHIVE)
        assertTrue(health.links.relatedTo(episode.ref).isEmpty())
        assertEquals(1, health.links.observeState(episode.ref).first().unavailableCount)
        assertTrue(health.links.relatedTo(page).isEmpty())
        val archived = db.noteDao().observeAll().first().single()
        LifecycleRepository(db).change(listOf(archived.lifecycleRef()), LifecycleAction.UNARCHIVE)
        assertEquals("New", health.links.relatedTo(episode.ref).single().title)
    }

    @Test fun reviewedLinksAndFilesRecheckPermissionsAndNeverCreateFinanceDependencies() = onDisk {
        val file = RecordId.File("00:a/B")
        val note = RecordId.Note(db.noteDao().insert(Note(title = "Page", body = "keep")))
        db.storedFileDao().insertFile(StoredFile(file.id, "Private", "text/plain", 1, "fixture", 1, 42))
        db.storedFileDao().insertChunks(listOf(StoredFileChunk(file.id, 0, byteArrayOf(42))))
        val visit = PersonalEntry(id(4), Visit(note = " user note "), "document", ObservedTime(day))
        val log = PersonalEntry(id(5), MedicationLog("Name", "0.500", "u", MedicationStatus.UNKNOWN, visit.id), "original")
        val drafts = listOf(Draft("b", PersonalDraft(visit, setOf(note, file))), Draft("a", PersonalDraft(log)))
        var access = LinkAccess.LINKABLE
        fun owner() = PersonalRepository(db, health.space) { _, ref -> if (ref == file) access else LinkAccess.LINKABLE }
        val preview = owner().review(session, drafts)
        access = LinkAccess.DENIED
        rejects<SecurityException> { owner().commit(preview, picked, true) }
        assertNull(health.receipt(session.id))
        access = LinkAccess.LINKABLE
        val receipt = requireNotNull(owner().commit(preview, picked, true))
        reopen()
        assertEquals(receipt, owner().commit(preview, picked, true))
        assertEquals(setOf(visit, log), health.snapshot().map { it.entry }.toSet())
        assertEquals(setOf(note), health.links.relatedTo(visit.ref).map { it.related.target }.toSet())
        assertEquals(0, health.links.observeState(visit.ref).first().unavailableCount)
        assertTrue(health.links.relatedTo(file).isEmpty())
        assertTrue(db.financeDao().linkedIds(session.spaceId).isEmpty())
        assertEquals("Private", owner().links.relatedTo(visit.ref).single { it.related.target == file }.title)
        rejects<SecurityException> { health.undo(receipt) }
        owner().undo(receipt)
        assertTrue(owner().links.relatedTo(file).isEmpty())
        assertEquals(42, db.storedFileDao().getChunks(file.id).single().bytes.single().toInt())
        assertEquals("keep", db.noteDao().observeAll().first().single().body)
    }

    @Test fun metricAndEntryCommitOrReverseTogetherWithoutReinterpretingValues() = onDisk {
        val definition = MetricDefinition(id(30), health.space.id, "Custom", MetricSpec.Numeric("u"))
        health.metrics.saveDefinition(definition)
        assertTrue(mental.metrics.snapshot().definitions.isEmpty())
        val value = MetricValue.Numeric(BigDecimal("0.00"), "u")
        val reading = requireNotNull(definition.observe(id(31), 1, value, day, "explicit"))
        val drafts = listOf(rows.first(), Draft("a", PersonalDraft(PersonalMeasurement.from(reading))))
        val preview = health.review(session, drafts)
        val receipt = requireNotNull(health.commit(preview, picked, true))
        val revised = definition.revise(MetricSpec.Numeric("other"))
        health.metrics.saveDefinition(revised, definition)
        reopen()
        val old = health.metrics.observe().first().observations.single()
        assertEquals(value, old.value)
        assertEquals(definition.spec, old.definition.spec)
        assertEquals(1, old.definition.version)
        val hidden = PersonalRepository(db, health.space) { _, ref ->
            if (ref == health.space.domain(DomainRecordKind.METRIC_DEFINITION, definition.id)) LinkAccess.DENIED
            else LinkAccess.LINKABLE
        }
        assertTrue(hidden.metrics.snapshot().observations.isEmpty())
        assertNull(hidden.receipt(session.id))
        assertNull(hidden.provenance(PersonalMeasurement.from(old).ref))
        val link = health.links.link(episode.ref, PersonalMeasurement.from(old).ref)
        rejects<IllegalArgumentException> { health.undo(receipt) }
        health.links.unlink(episode.ref, PersonalMeasurement.from(old).ref, link)
        health.undo(receipt)
        reopen()
        assertTrue(health.metrics.snapshot().observations.isEmpty())
        assertTrue(health.snapshot().isEmpty())
        assertEquals("0.00", db.metricDao().allReadings(session.spaceId).single().firstValue)
        assertEquals(2, health.metrics.snapshot().definitions.single().version)
    }

    @Test fun staleMetricSpecAndLateDuplicatesRejectBeforeAnyReceiptSurvives() = onDisk {
        val definition = MetricDefinition(id(41), health.space.id, "User unit", MetricSpec.Numeric("a"))
        health.metrics.saveDefinition(definition)
        val observation = requireNotNull(definition.observe(id(42), 1, MetricValue.Numeric(BigDecimal.ONE, "a"), day, "user"))
        val batch = listOf(rows.first(), Draft("z", PersonalDraft(PersonalMeasurement.from(observation))))
        val denied = PersonalRepository(db, health.space) { _, ref ->
            if (ref == health.space.domain(DomainRecordKind.METRIC_DEFINITION, definition.id)) LinkAccess.DENIED
            else LinkAccess.LINKABLE
        }
        assertNotNull(denied.review(session, batch).rows.last().error)
        val preview = health.review(session, batch)
        health.metrics.saveDefinition(definition.revise(MetricSpec.Numeric("b")), definition)
        rejects<IllegalArgumentException> { health.commit(preview, setOf("b", "z"), true) }
        assertNull(health.receipt(session.id))
        assertTrue(health.snapshot().isEmpty())
        assertTrue(health.metrics.snapshot().observations.isEmpty())
        val late = health.review(session, rows)
        health.create(episode.copy(id = id(43)), true)
        rejects<IllegalArgumentException> { health.commit(late, picked, true) }
        val fresh = health.review(session, rows)
        assertTrue(fresh.rows.first().possibleDuplicate)
        health.commit(fresh, picked, true, setOf("b"))
        assertEquals(3, health.snapshot().size)
    }

    @Test fun directReadingsParticipateInFileReviewAndSurviveBatchUndo() = onDisk {
        val definition = MetricDefinition(id(50), health.space.id, "Fixture", MetricSpec.Numeric("u"))
        health.metrics.saveDefinition(definition)
        val value = MetricValue.Numeric(BigDecimal("0.00"), "u")
        val table = ReviewFiles.parse("source,value,unit\n001,0.00,u\n002,72,".toByteArray(), Source.CSV).single()
        suspend fun review() = health.reviewTable(id(51), "fixture", table, 0) { fields ->
            val number = MetricValue.Numeric(fields.getValue("value").toBigDecimal(), fields.getValue("unit"))
            PersonalMeasurement.from(requireNotNull(definition.observe(id(52), 1, number, day, "fixture")))
        }
        val late = review()
        assertNotNull(late.rows.last().error)
        health.metrics.record(definition.observe(id(53), 1, value, day, "fixture"))
        rejects<IllegalArgumentException> { health.commit(late, setOf("1"), true) }
        val fresh = review()
        assertTrue(fresh.rows.first().possibleDuplicate)
        val receipt = requireNotNull(health.commit(fresh, setOf("1"), true, setOf("1")))
        assertEquals(table.digest, receipt.session.fileHash)
        reopen()
        assertEquals(2, health.metrics.snapshot().observations.size)
        health.undo(receipt)
        assertEquals(id(53), health.metrics.snapshot().observations.single().id)
    }

    @Test fun failedWritesAndLateDependentsProtectTheWholeBatch() = onDisk {
        val preview = health.review(session, rows)
        db.openHelper.writableDatabase.execSQL("""CREATE TRIGGER fail_personal BEFORE INSERT ON personal_revisions
            WHEN NEW.kind='SYMPTOM_EPISODE' BEGIN SELECT RAISE(ABORT, 'fixture'); END""")
        rejects<SQLiteConstraintException> { health.commit(preview, picked, true) }
        assertEquals(0L, db.legacyArchiveDao().nativeRecordCount())
        assertNull(health.receipt(session.id))
        db.openHelper.writableDatabase.execSQL("DROP TRIGGER fail_personal")
        val receipt = requireNotNull(health.commit(preview, setOf("b"), true))
        health.create(update, true)
        rejects<IllegalArgumentException> { health.undo(receipt) }
        assertEquals(2, health.snapshot().size)
    }
}
