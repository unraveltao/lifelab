package com.unravel.lifelab.nativeapp

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PersonalUiRoomTest {
    private val health = PersonalSpace.HEALTH
    private val mental = PersonalSpace.MENTAL

    private fun inMemory(block: suspend PersonalState.() -> Unit) = runBlocking<Unit> {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, LifeDatabase::class.java).build()
        try {
            withContext(Dispatchers.Main) { PersonalState(db).block() }
        } finally {
            db.close()
        }
    }

    private suspend fun PersonalState.idle() {
        withTimeout(10000) { while (busy) delay(10) }
    }

    @Test fun staleEditRetainsDraftAndDoesNotOverwriteAnotherRevision() = inMemory {
        val repo = repository(health)
        open(PersonalPage.Home(health))
        val create = PersonalPage.Edit(health, DomainRecordKind.SYMPTOM_EPISODE)
        open(create)
        create.fields = EntryFields(wording = "  original ")
        save(create)
        idle()
        assertNull(error)
        val saved = repo.snapshot().single()
        assertEquals(saved.entry.ref, (page as PersonalPage.Detail).ref)
        val edit = PersonalPage.Edit(health, saved.entry.detail.kind, saved)
        open(edit)
        edit.fields = edit.fields.copy(context = " unsaved draft ")
        val other = repo.edit(saved.entry.copy(context = "second revision"), saved.revision)
        save(edit)
        idle()
        assertSame(edit, page)
        assertNotNull(error)
        assertEquals(" unsaved draft ", edit.fields.context)
        assertEquals(other, repo.snapshot().single())
        back()
        change(other, LifecycleAction.ARCHIVE)
        idle()
        assertEquals(other.entry, repo.snapshot(LifecycleState.ARCHIVED).single().entry)
        assertTrue(repo.snapshot().isEmpty())
    }

    @Test fun updateRequiresTheDisplayedEpisodeRevision() = inMemory {
        val repo = repository(health)
        val form = PersonalPage.Edit(health, DomainRecordKind.SYMPTOM_EPISODE)
        open(form)
        form.fields = EntryFields(wording = "Episode")
        save(form)
        idle()
        val episode = repo.snapshot().single()
        val update = PersonalPage.Edit(health, DomainRecordKind.SYMPTOM_UPDATE, originalParent = episode)
        open(update)
        update.fields = EntryFields(wording = "Change", observed = ObservationFields("2024-02-29"))
        repo.edit(episode.entry.copy(context = "Changed"), episode.revision)
        save(update)
        idle()
        assertSame(update, page)
        assertNotNull(error)
        assertEquals("Change", update.fields.wording)
        assertTrue(repo.updates(episode.entry.id).first().isEmpty())
    }

    @Test fun inverseNavigationReturnsToTheCorrectCanonicalEditor() = inMemory {
        val origin = RecordId.Note(12)
        val home = PersonalPage.Home(health)
        open(home)
        follow(health, origin)
        val local = page
        backlink(mental, origin, mental.ref, null)
        assertEquals(mental, page?.space)
        val financeLocal = FinancePage.Local(RecordId.Task(20))
        backlink(health, financeLocal.target, health.ref, financeLocal)
        assertSame(financeLocal, returnTo)
        back()
        assertNull(returnTo)
        assertEquals(mental, page?.space)
        back()
        assertSame(local, page)
        back()
        assertSame(home, page)
    }

    @Test fun repeatedEntryRequiresSeparateConfirmationAndDoesNotUseCurrentDate() = inMemory {
        val fields = EntryFields(wording = "event")
        repeat(2) { index ->
            val form = PersonalPage.Edit(mental, DomainRecordKind.EVENT)
            open(form)
            form.fields = fields
            save(form)
            idle()
            assertNull(error)
            if (index == 1) {
                assertSame(form, page)
                assertEquals(1, repository(mental).snapshot().size)
                save(form, requireNotNull(form.repeat))
                idle()
            }
        }
        val rows = repository(mental).snapshot()
        assertEquals(2, rows.map { it.entry.id }.distinct().size)
        assertTrue(rows.all { it.entry.observed == null })
    }

    @Test fun canonicalLinksAndReadingsAppearOnlyInTheirOwnTimeline() = inMemory {
        val repo = repository(mental)
        open(PersonalPage.Home(mental))
        val write = PersonalPage.Write(mental, mental.ref, false)
        open(write)
        saveLinked(write, note = Note(title = "Page", body = "exact words"))
        idle()
        val task = PersonalPage.Write(mental, mental.ref, true)
        open(task)
        saveLinked(task, task = Task(title = "Task", status = StatusLogic.DONE))
        idle()
        val form = PersonalPage.Define(mental)
        open(form)
        form.fields = DefinitionFields("Count", unitless = true)
        define(form, 0)
        idle()
        val metric = repo.metrics.snapshot().definitions.single()
        val reading = PersonalPage.Read(mental, metric)
        open(reading)
        reading.fields = ReadingFields("2024-02-29", "source", "0")
        record(reading)
        idle()
        assertNull(error)
        val rows = timeline(mental, RecordSection.ALL, LifecycleState.ACTIVE).first()
        assertEquals(listOf("Reading", "Note", "Task"), rows.map { it.type })
        assertEquals(StatusLogic.DONE, rows.last().taskStatus)
        assertTrue(rows[1].matches(null, "exact words"))
        assertEquals(mental.ref, repo.links.relatedTo(rows[1].target).single().related.target)
        assertTrue(timeline(health, RecordSection.ALL, LifecycleState.ACTIVE).first().isEmpty())
    }

    @Test fun changedPickerRevisionRejectsLinkWithoutChangingTheOriginal() = inMemory {
        val note = Note(title = "before", body = "body")
        val noteId = db.noteDao().insert(note)
        val choice = personalNotes(listOf(note.copy(id = noteId)), emptyList()).single()
        val picker = PersonalPage.Pick(health, health.ref, PickType.NOTES)
        open(picker)
        assertEquals(1, db.noteDao().updateEditedContent(noteId, "after", note.body, false, 100, 0, 0L))
        link(picker, listOf(choice))
        idle()
        assertSame(picker, page)
        assertNotNull(error)
        assertTrue(repository(health).links.relatedTo(health.ref).isEmpty())
        assertEquals("after", db.noteDao().observeAll().first().single().title)
    }

    @Test fun selectingActiveAndCompletedTasksPreservesOriginalsAndLinksEachOnce() = inMemory {
        val a = db.taskDao().insert(Task(title = "Open"))
        val b = db.taskDao().insert(Task(title = "Finished", status = StatusLogic.DONE))
        db.subtaskDao().insert(Subtask(taskId = b, title = "Kept", done = true))
        val before = db.taskDao().observeAll().first()
        val children = db.subtaskDao().getForTask(b)
        val choices = personalTasks(before, emptyList())
        assertEquals(listOf(RecordId.Task(a), RecordId.Task(b)), choices.map { it.target })
        val picker = PersonalPage.Pick(health, health.ref, PickType.TASKS)
        open(picker)
        link(picker, choices)
        idle()
        assertNull(error)
        val graph = repository(health).links
        val edges = graph.relatedTo(health.ref)
        assertEquals(choices.map { it.target }.toSet(), edges.map { it.related.target }.toSet())
        db.linkSelection(health, health.ref, PickType.TASKS, choices)
        assertEquals(edges, graph.relatedTo(health.ref))
        assertEquals(before, db.taskDao().observeAll().first())
        assertEquals(children, db.subtaskDao().getForTask(b))
        assertTrue(repository(mental).links.relatedTo(mental.ref).isEmpty())
    }

    @Test fun staleSecondNoteRollsBackPreviousLinkAndRetainsTheSelection() = inMemory {
        val notes = listOf("One", "Two").map { title ->
            val note = Note(title = title, body = "Original")
            note.copy(id = db.noteDao().insert(note))
        }
        val choices = personalNotes(notes, emptyList())
        val picker = PersonalPage.Pick(mental, mental.ref, PickType.NOTES)
        picker.selected = choices.associateBy { it.target }
        open(picker)
        assertEquals(1, db.noteDao().updateEditedContent(notes.last().id, "Changed", "Original", false, 150, 0, 0L))
        link(picker, choices)
        idle()
        assertSame(picker, page)
        assertNotNull(error)
        assertEquals(choices, picker.selected.values.toList())
        val graph = repository(mental).links
        assertTrue(graph.relatedTo(mental.ref).isEmpty())
        assertTrue(graph.relatedTo(choices.first().target).isEmpty())
        val current = personalNotes(db.noteDao().observeAll().first(), emptyList())
        db.linkSelection(mental, mental.ref, PickType.NOTES, current)
        assertEquals(2, graph.relatedTo(mental.ref).size)
        assertEquals(setOf("One", "Changed"), db.noteDao().observeAll().first().map { it.title }.toSet())
    }

    @Test fun fileSelectionGrantsOneEdgeAndUnlinkKeepsTheOriginal() = inMemory {
        val first = RecordId.File("00:abc")
        val second = RecordId.File("00:ABC")
        for (file in listOf(first, second)) {
            db.storedFileDao().insertFile(StoredFile(file.id, "Synthetic", "text/plain", 1, "fixture", 1, 42))
        }
        val picker = PersonalPage.Pick(health, health.ref, PickType.FILES)
        open(picker)
        val file = requireNotNull(db.storedFileDao().getFile(first.id))
        link(picker, listOf(ActivityRow(first, file.displayName, "", "File", ActivityGroup.FILES, file = file)))
        idle()
        assertNull(error)
        val grant = files(health.ref)
        assertEquals(setOf(first), grant.keys)
        assertTrue(files(mental.ref).isEmpty())
        val authorized = PersonalRepository(db, health, health.filePermission(health.ref, grant.keys))
        assertNull(authorized.links.title(second))
        assertTrue(repository(health).links.relatedTo(health.ref).isEmpty())
        val edge = authorized.links.relatedTo(health.ref).single().related
        assertEquals(grant[first], edge.linkId)
        unlink(health, health.ref, edge)
        idle()
        assertTrue(files(health.ref).isEmpty())
        assertTrue(authorized.links.relatedTo(health.ref).isEmpty())
        assertNotNull(db.storedFileDao().getFile(first.id))
    }

    @Test fun pinOrderIsAtomicAndHiddenMetricsDoNotEnterTheActiveTimeline() = inMemory {
        val repo = repository(health).metrics
        val first = MetricDefinition(java.util.UUID(17, 2), health.id, "First", MetricSpec.Minutes, pinOrder = 0)
        val second = MetricDefinition(java.util.UUID(17, 1), health.id, "Second", MetricSpec.Text, pinOrder = 1)
        repo.saveDefinition(first)
        repo.saveDefinition(second)
        repo.record(MetricObservation(java.util.UUID(18, 1), first, MetricValue.Minutes(0),
            java.time.LocalDate.of(2024, 2, 29), "Manual"))
        val start = repo.snapshot()
        repo.movePin(start.definitions, first.id, 1)
        val ordered = repo.snapshot().definitions
        assertEquals(listOf(second.id, first.id), ordered.map { it.id })
        try {
            repo.movePin(start.definitions, first.id, 1)
            fail("A stale pin order must be rejected")
        } catch (_: IllegalArgumentException) {
            assertEquals(listOf(second.id, first.id), repo.snapshot().definitions.map { it.id })
        }
        val old = ordered.last()
        val styled = old.display("Renamed", old.pinOrder, MetricIcon.SLEEP, MetricOverview.COUNT)
        repo.saveDefinition(styled, old)
        assertEquals(MetricIcon.SLEEP, repo.snapshot().definitions.last().icon)
        assertEquals(MetricOverview.COUNT, repo.snapshot().definitions.last().overview)
        assertEquals(MetricValue.Minutes(0), repo.snapshot().observations.single().value)
        val active = timeline(health, RecordSection.ALL, LifecycleState.ACTIVE)
        assertEquals("Reading", active.first().single().type)
        repo.saveDefinition(styled.archive(true), styled)
        assertTrue(active.first().isEmpty())
        assertEquals(1, repo.snapshot().observations.size)
        repo.saveDefinition(styled, styled.archive(true))
        assertEquals("Reading", active.first().single().type)
    }

    @Test fun metricUnitChangeNeedsSeparateConfirmationAndPreservesTheOriginalReading() = inMemory {
        val repo = repository(mental).metrics
        val original = MetricDefinition(java.util.UUID(19, 1), mental.id, "Timer", MetricSpec.Minutes)
        repo.saveDefinition(original)
        repo.record(MetricObservation(java.util.UUID(19, 2), original, MetricValue.Minutes(12),
            java.time.LocalDate.of(2026, 12, 26), "Manual"))
        val edit = PersonalPage.Define(mental, original)
        open(edit)
        edit.fields = edit.fields.copy(type = MetricType.NUMBER, unit = "h")
        define(edit, 0)
        idle()
        assertEquals(1, repo.snapshot().definitions.single().version)
        assertSame(edit, page)
        define(edit, 0, checkNotNull(edit.pending))
        idle()
        assertNull(error)
        val after = repo.snapshot()
        assertEquals(2, after.definitions.single().version)
        assertEquals(MetricSpec.Numeric("h"), after.definitions.single().spec)
        assertEquals(MetricValue.Minutes(12), after.observations.single().value)
        assertEquals(1, after.observations.single().definition.version)
    }
}
