package com.unravel.lifelab.nativeapp

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NoteTaskLinksRoomTest {
    private val workspace = LocalWorkspace.id

    private fun inMemory(test: suspend LifeDatabase.() -> Unit) = runBlocking<Unit> {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, LifeDatabase::class.java).build()
        try { db.test() } finally { db.close() }
    }

    private suspend inline fun <reified T : Throwable> rejects(block: () -> Unit) {
        val error = runCatching { block() }.exceptionOrNull()
        assertTrue("Expected ${T::class.java.simpleName}, got $error", error is T)
    }

    private suspend fun LifeDatabase.note(title: String, folder: String? = null): Note {
        val row = Note(title = title, body = " exact body\n", starred = true, updatedAt = 1234, folderId = folder)
        return row.copy(id = noteDao().insert(row))
    }

    private suspend fun LifeDatabase.task(title: String, list: String? = null, status: String = StatusLogic.REVIEW): Task {
        val row = Task(title = title, summary = "summary", body = "description", starred = true, listId = list,
            status = status, plannedDate = "2026-10-12", plannedTime = "10:20", deadlineDate = "2026-12-01",
            deadlineTime = "17:55")
        return row.copy(id = taskDao().insert(row))
    }

    @Test fun symmetricMultiselectUsesOneEdgePerPairAndPreservesBothOriginalsAndChecklist() = inMemory {
        val state = FinanceState(this)
        val links = state.noteTasks
        noteFolderDao().insert(NoteFolder("root", "Root"))
        noteFolderDao().insert(NoteFolder("leaf", "Leaf", "root"))
        taskListDao().insert(TaskList("work", "Work"))
        val note = note("  Page  ", "leaf")
        val another = note("Another")
        val open = task("  Open  ", "work")
        val done = task("Finished", "work", StatusLogic.DONE)
        subtaskDao().insert(Subtask(taskId = done.id, title = "Keep", done = false))
        subtaskDao().insert(Subtask(taskId = done.id, title = "Checked", done = true, position = 1))
        val before = subtaskDao().getForTask(done.id)
        val origin = note.lifecycleRef()
        val reverse = done.lifecycleRef()
        val tasks = links.choices(origin).first()
        val notes = links.choices(reverse).first()
        assertEquals(listOf(RecordId.Task(open.id), RecordId.Task(done.id)), tasks.map { it.target })
        assertTrue(tasks.last().matches(null, "WORK"))
        assertTrue(notes.single { it.target == origin.editorId() }.matches(null, "Root / Leaf"))
        links.linkSelection(origin, tasks, approved = false)
        assertTrue(financeDao().liveEndpoints(workspace).isEmpty())
        links.linkSelection(origin, tasks, approved = true)
        val first = links.observe(origin).first().links
        assertEquals(tasks, first.map { it.row })
        links.linkSelection(reverse, notes, approved = true)
        links.linkSelection(origin, tasks.reversed(), approved = true)
        assertEquals(first, links.observe(origin).first().links)
        val inverse = links.observe(reverse).first().links
        assertEquals(notes.toSet(), inverse.map { it.row }.toSet())
        val back = inverse.single { it.row.target == origin.editorId() }
        assertEquals(first.last().id, back.id)
        assertTrue(links.choices(origin).first().isEmpty())
        assertTrue(links.choices(reverse).first().isEmpty())
        val edge = financeDao().connected(workspace, origin.editorId().orderKey).single { it.id == back.id }
        assertEquals(origin.editorId().orderKey, edge.firstKey)
        assertEquals(reverse.editorId().orderKey, edge.secondKey)
        assertNull(edge.transactionId)
        assertNull(edge.batchId)
        val editor = state.repository.links.readEditor(reverse.editorId(), RelatedRecord(back.id, origin.editorId()))
        assertEquals(done, editor.task)
        assertEquals(before, editor.subtasks)
        assertEquals(note, state.repository.links.readEditor(origin.editorId(), RelatedRecord(back.id, reverse.editorId())).note)
        links.unlink(reverse, back, approved = false)
        assertEquals(inverse, links.observe(reverse).first().links)
        links.unlink(reverse, back, approved = true)
        assertEquals(listOf(first.first()), links.observe(origin).first().links)
        assertEquals(another.lifecycleRef().editorId(), links.observe(reverse).first().links.single().row.target)
        links.linkSelection(reverse, listOf(back.row), approved = true)
        val replacement = links.observe(origin).first().links.last()
        assertNotEquals(back.id, replacement.id)
        rejects<IllegalStateException> { links.unlink(origin, first.last(), approved = true) }
        rejects<IllegalStateException> {
            state.repository.links.readEditor(reverse.editorId(), RelatedRecord(back.id, origin.editorId()))
        }
        assertEquals(replacement, links.observe(origin).first().links.last())
        links.unlink(origin, replacement, approved = true)
        assertEquals(setOf(note, another), noteDao().observeAll().first().toSet())
        assertEquals(setOf(open, done), taskDao().observeAll().first().toSet())
        assertEquals(before, subtaskDao().getForTask(done.id))
    }

    @Test fun staleSourceLateSelectionAndChangedListRejectTheWholeBatch() = inMemory {
        val links = FinanceState(this).noteTasks
        val origin = note("Original").lifecycleRef()
        val list = TaskList("list", "List")
        taskListDao().insert(list)
        val last = task("Last", list.id)
        task("First")
        val choices = links.choices(origin).first()
        assertEquals(RecordId.Task(last.id), choices.last().target)
        assertEquals(1, taskDao().setStatus(last.id, StatusLogic.DONE, 0))
        rejects<LifecycleConflict> { links.linkSelection(origin, choices, true) }
        val current = links.choices(origin).first()
        taskListDao().update(list.copy(name = "Changed"))
        rejects<LifecycleConflict> { links.linkSelection(origin, current, true) }
        val fresh = links.choices(origin).first()
        val id = (origin.editorId() as RecordId.Note).id
        assertEquals(1, noteDao().toggleStar(id, 2000, 0))
        rejects<LifecycleConflict> { links.linkSelection(origin, fresh, true) }
        assertTrue(links.choices(origin).first().isEmpty())
        assertTrue(financeDao().liveEndpoints(workspace).isEmpty())
        val latest = checkNotNull(noteDao().byId(id)).lifecycleRef()
        links.linkSelection(latest, fresh, true)
        val linked = links.observe(latest).first().links.last()
        assertEquals(1, taskDao().toggleStar(last.id, 0, 1))
        rejects<LifecycleConflict> { links.unlink(latest, linked, true) }
        val reverse = checkNotNull(taskDao().byId(last.id)).lifecycleRef()
        val inverse = links.observe(reverse).first().links.single()
        val lifecycle = LifecycleRepository(this)
        val archived = lifecycle.change(listOf(reverse), LifecycleAction.ARCHIVE).changed.single()
        assertEquals(1, links.observe(latest).first().links.size)
        lifecycle.change(listOf(archived), LifecycleAction.UNARCHIVE)
        rejects<LifecycleConflict> { links.unlink(reverse, inverse, true) }
        assertEquals(linked.id, links.observe(latest).first().links.last().id)
    }

    @Test fun deniedSecondTargetRollsBackEarlierInsertAndAccessIsCheckedInBothDirections() = inMemory {
        val note = note("Page").lifecycleRef()
        val last = task("Last").lifecycleRef()
        task("First")
        val access = mutableMapOf<RecordId, LinkAccess>()
        val graph = SharedRecordLinks(this, workspace) { _, id -> access[id] ?: LinkAccess.LINKABLE }
        val links = NoteTaskLinks(graph)
        val choices = links.choices(note).first()
        assertEquals(last.editorId(), choices.last().target)
        access[last.editorId()] = LinkAccess.DENIED
        assertEquals(choices.take(1), links.choices(note).first())
        rejects<SecurityException> { links.linkSelection(note, choices, true) }
        assertTrue(financeDao().liveEndpoints(workspace).isEmpty())
        access.clear()
        links.linkSelection(note, choices, true)
        val expected = links.observe(last).first().links.single()
        for (blocked in listOf(note, last)) {
            access[blocked.editorId()] = LinkAccess.DENIED
            assertTrue(links.observe(note).first().links.none { it.id == expected.id })
            assertTrue(links.observe(last).first().links.isEmpty())
            assertTrue(links.choices(blocked).first().isEmpty())
            rejects<IllegalStateException> { graph.readEditor(note.editorId(), RelatedRecord(expected.id, last.editorId())) }
            rejects<SecurityException> { links.unlink(last, expected, true) }
            access[blocked.editorId()] = LinkAccess.READ_ONLY
            assertFalse(links.observe(last).first().links.single().canUnlink)
            rejects<SecurityException> { links.linkSelection(note, choices, true) }
            rejects<SecurityException> { links.unlink(last, expected, true) }
            access.clear()
            assertEquals(expected, links.observe(last).first().links.single())
        }
    }

    @Test fun inactiveGrandparentOrListHidesTheEdgeUntilRestored() = inMemory {
        val state = FinanceState(this)
        val links = state.noteTasks
        noteFolderDao().insert(NoteFolder("root", "Root"))
        noteFolderDao().insert(NoteFolder("child", "Leaf", "root"))
        taskListDao().insert(TaskList("list", "List"))
        val note = note("Page", "child").lifecycleRef()
        val task = task("Item", "list").lifecycleRef()
        val selected = links.choices(task).first()
        links.linkSelection(task, selected, true)
        val edge = links.observe(task).first().links.single()
        val active = LifecycleState.ACTIVE
        val archived = LifecycleState.ARCHIVED
        for (folder in listOf(true, false)) {
            suspend fun parent(before: String, revision: Int, after: String) {
                val count = if (folder) lifecycleDao().changeFolder("root", before, revision, null, null,
                    null, after, revision + 1, null, null, null)
                else lifecycleDao().changeList("list", before, revision, null, null, after, revision + 1, null, null)
                assertEquals(1, count)
            }
            parent(active, 0, archived)
            assertTrue(links.observe(note).first().links.isEmpty())
            assertTrue(links.observe(task).first().links.isEmpty())
            assertTrue(links.choices(task).first().isEmpty())
            assertTrue(links.choices(note).first().isEmpty())
            rejects<IllegalStateException> { state.repository.links.readEditor(note.editorId(), RelatedRecord(edge.id, task.editorId())) }
            if (folder) {
                rejects<LifecycleConflict> { links.linkSelection(task, selected, true) }
                rejects<LifecycleConflict> { links.unlink(task, edge, true) }
            } else {
                rejects<SecurityException> { links.linkSelection(task, selected, true) }
                rejects<SecurityException> { links.unlink(task, edge, true) }
            }
            parent(archived, 1, active)
            assertEquals(edge, links.observe(task).first().links.single())
            assertEquals(edge.id, links.observe(note).first().links.single().id)
        }
    }

    @Test fun moveUndoAndTrashRestoreRefreshThePathWithoutReplacingTheEdge() = inMemory {
        val links = FinanceState(this).noteTasks
        noteFolderDao().insert(NoteFolder("folder", "New folder"))
        val page = note("Page")
        val item = task("Item").lifecycleRef()
        links.linkSelection(item, links.choices(item).first(), true)
        val original = links.observe(item).first().links.single()
        val moves = collectionMoveCoordinator()
        val move = moves.move(CollectionRecordKind.NOTE, page.id, null, "folder") as CollectionMoveResult.Moved
        val moved = links.observe(item).first().links.single()
        assertTrue(moved.row.caption.contains("New folder"))
        assertEquals(original.id, moved.id)
        rejects<LifecycleConflict> { links.unlink(item, original, true) }
        assertTrue(moves.undo(move.token))
        val restored = links.observe(item).first().links.single()
        assertEquals(original.row.caption, restored.row.caption)
        assertEquals(original.id, restored.id)
        rejects<LifecycleConflict> { links.unlink(item, original, true) }
        val lifecycle = LifecycleRepository(this)
        val trash = lifecycle.change(listOf(checkNotNull(restored.row.revision)), LifecycleAction.TRASH)
        assertTrue(links.observe(item).first().links.isEmpty())
        assertTrue(links.observe(trash.changed.single()).first().links.isEmpty())
        val active = lifecycle.change(trash.changed, LifecycleAction.RESTORE).changed.single()
        assertEquals(original.id, links.observe(active).first().links.single().id)
        assertEquals(original.id, links.observe(item).first().links.single().id)
    }

    @Test fun localEdgesDoNotGrantMembershipOrAttachToFinanceBatches() = inMemory {
        val state = FinanceState(this)
        val repo = state.repository
        val links = state.noteTasks
        val personal = PersonalState(this)
        val health = PersonalSpace.HEALTH
        val mental = PersonalSpace.MENTAL
        val note = note("Local").lifecycleRef()
        val task = task("Local").lifecycleRef()
        val healthGraph = personal.repository(health).links
        val mentalGraph = personal.repository(mental).links
        val healthEdge = healthGraph.link(health.ref, note.editorId())
        val mentalEdge = mentalGraph.link(mental.ref, task.editorId())
        val day = LocalDate.of(2026, 12, 1)
        val cash = FinanceLedger.Account(UUID.randomUUID(), workspace, "Cash", "CNY", 1000, day)
        val kind = FinanceLedger.Kind.EXPENSE
        val category = FinanceLedger.Category(UUID.randomUUID(), workspace, "Food", kind)
        repo.addAccount(cash)
        repo.addCategory(category)
        val posting = FinanceDraft(UUID.randomUUID(), kind, "0.50", "CNY", day.toString(), cash.id, category.id)
        val preview = repo.reviewManual(UUID.randomUUID(), posting, FinanceDetails(links = setOf(note.editorId())))
        val receipt = requireNotNull(repo.commitManual(preview, true))
        val finance = transactionRef(workspace, posting.id)
        val before = repo.links.relatedTo(finance)
        val history = repo.history(posting.id)
        val selected = links.choices(note).first().single()
        rejects<IllegalArgumentException> { NoteTaskLinks(healthGraph) }
        rejects<IllegalArgumentException> { links.linkSelection(note, listOf(selected, selected), true) }
        rejects<IllegalArgumentException> { links.linkSelection(note, listOf(selected.copy(revision = note)), true) }
        for (wrong in listOf(note.editorId(), health.ref, finance, RecordId.File("opaque"))) {
            rejects<IllegalArgumentException> { links.linkSelection(note, listOf(selected.copy(target = wrong)), true) }
        }
        assertTrue(links.observe(note).first().links.isEmpty())
        links.linkSelection(note, listOf(selected), true)
        val local = links.observe(note).first().links.single()
        assertEquals(task.editorId(), local.row.target)
        assertEquals(note.editorId(), personal.relatedActivity(health).first().single().target)
        assertEquals(task.editorId(), personal.relatedActivity(mental).first().single().target)
        assertEquals(healthEdge, healthGraph.relatedTo(note.editorId()).single().related.linkId)
        assertEquals(mentalEdge, mentalGraph.relatedTo(task.editorId()).single().related.linkId)
        assertTrue(healthGraph.relatedTo(task.editorId()).isEmpty())
        assertTrue(mentalGraph.relatedTo(note.editorId()).isEmpty())
        assertTrue(personal.files(note.editorId()).isEmpty())
        assertTrue(personal.files(task.editorId()).isEmpty())
        assertEquals(finance, state.transactionBacklinks(note.editorId()).first().single().related.target)
        assertTrue(state.transactionBacklinks(task.editorId()).first().isEmpty())
        assertEquals(before, repo.links.relatedTo(finance))
        assertEquals(history, repo.history(posting.id))
        assertEquals(receipt, repo.receipt(receipt.session.id))
        assertEquals(listOf(note.editorId()), state.linkedNotes().first().map { it.first })
        links.unlink(note, local, true)
        assertEquals(before, repo.links.relatedTo(finance))
        assertEquals(finance, repo.links.relatedTo(note.editorId()).single().related.target)
        assertTrue(repo.links.relatedTo(task.editorId()).isEmpty())
    }

    @Test fun repeatedVisitsResumePersonalAndFinanceBranchesAndReadFreshOriginals() = inMemory {
        val state = FinanceState(this)
        val personal = PersonalState(this)
        val health = PersonalSpace.HEALTH
        val mental = PersonalSpace.MENTAL
        val note = note("Page")
        val task = task("Item")
        val a = RecordId.Note(note.id)
        val b = RecordId.Task(task.id)
        val edge = state.repository.links.link(a, b)
        state.followEditor(a, RelatedRecord(edge, b), fromCollection = true)
        val first = state.page as FinancePage.Local
        assertEquals(b, first.target)
        assertEquals(RelatedRecord(edge, a), first.via)
        assertEquals(a, (state.parent as FinancePage.Local).target)
        val detail = FinancePage.Detail(UUID.randomUUID())
        state.open(detail)
        val again = FinancePage.Local(a)
        state.open(again)
        personal.backlink(health, a, health.ref, again)
        val home = personal.page
        personal.follow(health, b)
        val source = personal.page
        assertSame(again, personal.returnTo)
        state.followEditor(b, RelatedRecord(edge, a), fromCollection = false)
        val nested = state.page as FinancePage.Local
        assertNotSame(again, nested)
        assertEquals(note, state.repository.links.readEditor(nested.target, nested.via).note)
        personal.backlink(mental, a, mental.ref, nested)
        assertSame(nested, personal.returnTo)
        personal.back()
        assertSame(source, personal.page)
        assertSame(again, personal.returnTo)
        state.open(FinancePage.Detail(detail.id))
        state.back()
        assertSame(nested, state.page)
        assertEquals(1, noteDao().updateEditedContent(note.id, "Edited", note.body, note.starred, 9999, 0))
        state.back()
        assertSame(again, state.page)
        assertSame(state.page, personal.returnTo)
        personal.back()
        assertSame(home, personal.page)
        personal.back()
        assertNull(personal.returnTo)
        assertEquals("Edited", state.repository.links.readEditor(again.target).note?.title)
        state.back()
        assertSame(detail, state.page)
        state.back()
        assertSame(first, state.page)
        state.back()
        assertEquals(a, (state.page as FinancePage.Local).target)
        state.back()
        assertNull(state.page)
    }
}
