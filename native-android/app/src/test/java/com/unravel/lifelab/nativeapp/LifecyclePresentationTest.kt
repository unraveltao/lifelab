package com.unravel.lifelab.nativeapp

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class LifecyclePresentationTest {
    private val today = "2026-12-25"
    private val task = Task(1, "Keep", starred = true, status = StatusLogic.DONE, plannedDate = today, writeRevision = 7)
    private val note = Note(1, "Keep", "", starred = true, folderId = "f", lifecycleRevision = 4)

    @Test fun noteFiltersNeverLeakInactiveRecordsOrTreatThemAsInbox() {
        val archive = note.copy(id = 2, lifecycle = "archived")
        val trash = note.copy(id = 3, folderId = null, lifecycle = "trash", trashedAt = 5, trashOrigin = "archived")
        val rows = listOf(trash, note, archive)
        for (filter in CollectionLogic.NoteFilter.entries) {
            val expected = when (filter) {
                CollectionLogic.NoteFilter.ARCHIVE -> listOf(archive)
                CollectionLogic.NoteFilter.TRASH -> listOf(trash)
                CollectionLogic.NoteFilter.UNCLASSIFIED -> emptyList()
                else -> listOf(note)
            }
            assertEquals(expected, CollectionLogic.filterNotes(rows, filter, "f"))
        }
    }

    @Test fun taskFiltersPartitionDoneOnlyWithinTheChosenLifecycle() {
        val archive = task.copy(id = 2, lifecycle = "archived")
        val trash = task.copy(id = 3, listId = "l", lifecycle = "trash", trashedAt = 5, trashOrigin = "active")
        val rows = listOf(trash, task, archive)
        for (filter in CollectionLogic.TaskFilter.entries) {
            val expected = when (filter) {
                CollectionLogic.TaskFilter.ARCHIVE -> listOf(archive)
                CollectionLogic.TaskFilter.TRASH -> listOf(trash)
                CollectionLogic.TaskFilter.CUSTOM -> emptyList()
                else -> listOf(task)
            }
            val visible = CollectionLogic.filterTasks(rows, filter, today, "l")
            assertEquals(expected, visible)
            assertEquals(expected, CollectionLogic.partitionTasksByCompletion(visible).completed)
        }
    }

    @Test fun selectionIsScopedToVisibleKeysAndBothRevisions() {
        val first = task.lifecycleRef()
        val second = task.copy(id = 2, listId = "other", status = StatusLogic.TODO).lifecycleRef()
        val selected = RecordSelection.visible("today", listOf(first, second))
        assertTrue(selected.matches("today", listOf(second, first)))
        assertFalse(selected.matches("all", listOf(first, second)))
        assertFalse(selected.matches("today", listOf(first)))
        assertFalse(selected.matches("today", listOf(first, note.copy(id = 2).lifecycleRef())))
        for (changed in listOf(
            task.copy(writeRevision = 8), task.copy(lifecycleRevision = 2), task.copy(listId = "new")
        )) {
            assertFalse(selected.matches("today", listOf(changed.lifecycleRef(), second)))
        }
        assertEquals(listOf(first, second), selected.rows.values.toList())
        val one = checkNotNull(selected.toggle(first))
        assertEquals(setOf(second.key), one.rows.keys)
        assertEquals(selected, one.toggle(first))
        assertNull(one.toggle(second))
        assertEquals(StatusLogic.DONE, task.status)
        assertThrows(IllegalArgumentException::class.java) { selected.toggle(note.lifecycleRef()) }
        assertThrows(IllegalArgumentException::class.java) {
            RecordSelection.visible("all", listOf(first, TaskList("1", "List").lifecycleRef()))
        }
    }

    @Test fun moveDestinationsRequireAnActualActivePathAndAllowMixedParentsToMoveToInbox() {
        val folders = listOf(
            NoteFolder("child", "Child", "root"),
            NoteFolder("root", "Root"),
            NoteFolder("orphan", "Orphan", "absent"),
            NoteFolder("a", "A", "b"),
            NoteFolder("b", "B", "a"),
            NoteFolder("inactive", "Old", lifecycle = "archived"),
            NoteFolder("hidden", "Hidden", "inactive"),
            NoteFolder("invalid", "Invalid", trashedAt = 1),
        )
        val eligible = CollectionLogic.eligibleFolders(folders)
        assertEquals(listOf("child", "root"), eligible.map { it.id })
        val tree = NoteFolderTree.build(eligible)
        assertTrue(NoteFolderMoveUi.canConfirm(null, null, tree, false, mixedParents = true))
        assertFalse(NoteFolderMoveUi.canConfirm(null, null, tree, false))
        assertFalse(NoteFolderMoveUi.canConfirm(null, "hidden", tree, false, mixedParents = true))
        assertFalse(NoteFolderMoveUi.canConfirm(null, "orphan", NoteFolderTree.build(folders), false))
        assertEquals("Inbox", NoteFolderMoveUi.ROOT_LABEL)
    }

    @Test fun aRealInboxFolderAndEqualListIdsCannotAliasVirtualDestinations() {
        val folder = NoteFolder("f", "Inbox")
        val list = TaskList("f", "Inbox")
        val row = checkNotNull(NoteFolderTree.build(listOf(folder)).rowFor("f"))
        assertEquals("Inbox [f]", NoteFolderMoveUi.displayPath(row))
        val model = CollectionDrawerModel.notes(emptyList(), listOf(folder), "folder:f")
        assertEquals("Inbox [f]", model.customEntries.single().label)
        assertEquals("Inbox", model.systemEntries.first().label)
        val foldersOnly = LifecycleDestinations(emptyMap(), folders = listOf(folder))
        assertFalse(foldersOnly.needsFallback(note.lifecycleRef()))
        assertTrue(foldersOnly.needsFallback(task.copy(listId = list.id).lifecycleRef()))
        val listsOnly = LifecycleDestinations(emptyMap(), lists = listOf(list))
        assertTrue(listsOnly.needsFallback(note.lifecycleRef()))
        assertFalse(listsOnly.needsFallback(task.copy(listId = list.id).lifecycleRef()))
    }

    @Test fun activeListPickerAndQuickTaskRejectStaleLists() {
        val lists = listOf(
            TaskList("a", "Same"), TaskList("b", "Same"), TaskList("c", "Inbox"),
            TaskList("d", "Old", lifecycle = "trash", trashedAt = 2, trashOrigin = "active"),
        )
        val moves = taskMoveDestinations(lists)
        assertEquals(listOf(null, "a", "b", "c"), moves.map { it.id })
        assertEquals(4, moves.map { it.label }.distinct().size)
        for (key in listOf("trash", "archive", "list:d")) {
            val draft = QuickTaskLogic.newDraft(key, lists, LocalDate.parse(today))
            assertNull(draft.listId)
            assertEquals("inbox", QuickTaskLogic.selectedKey(key, draft))
            assertThrows(IllegalArgumentException::class.java) {
                QuickTaskLogic.prepareSubmission(draft.copy(listId = "d"), "Title", lists)
            }
        }
    }

    @Test fun ownershipBeatsSharedTimestampsAndMissingParentsRequireFallback() {
        val root = NoteFolder("root", "Root", "missing", "trash", 1, 100, "active").lifecycleRef()
        val child = NoteFolder("f", "Child", "root", "trash", 1, 100, "active").lifecycleRef()
        val member = note.copy(lifecycle = "trash", trashedAt = 100, trashOrigin = "archived").lifecycleRef()
        val trash = trashCollections(listOf(TrashCollection(root, "Same"), TrashCollection(child, "Same")))
        assertEquals("Same [root]", trash.getValue(root.key).label)
        assertEquals("Same [f]", trash.getValue(child.key).label)
        val destinations = LifecycleDestinations(trash)
        assertEquals(root, destinations.restoreRoot(member, root.key)?.ref)
        assertEquals(root, destinations.restoreRoot(child, root.key)?.ref)
        assertNull(destinations.restoreRoot(member, null))
        assertThrows(LifecycleConflict::class.java) { destinations.restoreRoot(child, null) }
        assertThrows(LifecycleConflict::class.java) {
            destinations.restoreRoot(member, LifecycleKey(LifecycleKind.FOLDER, "gone"))
        }
        assertTrue(destinations.needsFallback(root))
        assertTrue(destinations.needsFallback(member))
        assertFalse(destinations.copy(folders = listOf(NoteFolder("missing", "Back"))).needsFallback(root))
        assertFalse(destinations.needsFallback(task.lifecycleRef()))
    }

    @Test fun flatListRestorationAndFallbackReportUseJournalKeys() {
        val root = TaskList("1", "List", "trash", 1, 100, "active").lifecycleRef()
        val member = task.copy(listId = "1", lifecycle = "trash", trashedAt = 100, trashOrigin = "active").lifecycleRef()
        val destinations = LifecycleDestinations(mapOf(root.key to TrashCollection(root, "List")))
        assertEquals(root, destinations.restoreRoot(member, root.key)?.ref)
        assertNull(destinations.restoreRoot(member, null))
        val ordinary = LifecycleReceipt(1, listOf(task.lifecycleRef()), emptySet())
        assertEquals("Restored", ordinary.description("Restored"))
        assertTrue(ordinary.copy(restoredAtTopLevel = setOf(member.key)).description("Restored").contains("1 in Inbox"))
        val archived = task.copy(lifecycle = "archived").lifecycleRef()
        val inArchive = LifecycleReceipt(2, listOf(archived), setOf(archived.key)).description("Restored")
        assertTrue(inArchive.contains("1 in Archive without a collection"))
        assertFalse(inArchive.contains("Inbox"))
        val folder = NoteFolder("f", "Folder").lifecycleRef()
        val fallback = LifecycleReceipt(2, listOf(folder, note.lifecycleRef()), setOf(folder.key))
        assertTrue(fallback.description("Restored").contains("1 at the top level"))
    }

    @Test fun retentionNeverInventsRemainingTimeOrClaimsDeletion() {
        val week = TrashRetention.DAYS_7
        assertEquals("Retention off", retentionLabel(TrashRetention.NEVER, RetentionEstimate(0)))
        assertEquals("No trusted estimate", retentionLabel(week, null))
        assertEquals("2 days until review", retentionLabel(week, RetentionEstimate(2)))
        assertEquals("1 day until review", retentionLabel(week, RetentionEstimate(1)))
        assertEquals("Review due · kept in Trash", retentionLabel(week, RetentionEstimate(0)))
    }
}
