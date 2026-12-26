package com.unravel.lifelab.nativeapp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CollectionDrawerModelTest {
    private val today = "2026-12-25"

    private fun note(
        id: Long,
        folderId: String? = null,
        starred: Boolean = false,
    ): Note = Note(
        id = id,
        title = "Note $id",
        body = "",
        starred = starred,
        updatedAt = 0L,
        folderId = folderId,
    )

    private fun task(
        id: Long,
        listId: String? = null,
        starred: Boolean = false,
        plannedDate: String? = null,
        deadlineDate: String? = null,
    ): Task = Task(
        id = id,
        title = "Task $id",
        starred = starred,
        status = StatusLogic.TODO,
        plannedDate = plannedDate,
        deadlineDate = deadlineDate,
        listId = listId,
    )

    private fun folder(id: String, name: String, parentId: String? = null) =
        NoteFolder(id = id, name = name, parentId = parentId)

    private fun list(id: String, name: String) = TaskList(id = id, name = name)

    @Test
    fun systemEntriesUseFixedOrderStableKeysAndEnabledDestinations() {
        val noteModel = CollectionDrawerModel.notes(emptyList(), emptyList(), null)
        assertEquals(
            listOf("unclassified", "archive", "trash"),
            noteModel.systemEntries.map { it.key },
        )
        assertEquals(
            listOf(DrawerGlyph.INBOX, DrawerGlyph.ARCHIVE, DrawerGlyph.TRASH),
            noteModel.systemEntries.map { it.glyph },
        )

        val taskModel = CollectionDrawerModel.tasks(emptyList(), emptyList(), today, null)
        assertEquals(
            listOf("inbox", "archive", "trash"),
            taskModel.systemEntries.map { it.key },
        )
        assertEquals(
            listOf(DrawerGlyph.INBOX, DrawerGlyph.ARCHIVE, DrawerGlyph.TRASH),
            taskModel.systemEntries.map { it.glyph },
        )

        for (model in listOf(noteModel, taskModel)) {
            val inbox = model.systemEntries[0]
            val archive = model.systemEntries[1]
            val trash = model.systemEntries[2]
            assertTrue(inbox.enabled)
            assertEquals(0, inbox.count)
            assertNull(inbox.unavailableReason)
            assertEquals("0 notes".takeIf { model === noteModel } ?: "0 tasks", inbox.countDescription)
            for (entry in listOf(archive, trash)) {
                assertTrue(entry.enabled)
                assertEquals(0, entry.count)
                assertEquals(inbox.countDescription, entry.countDescription)
                assertNull(entry.unavailableReason)
                assertNotNull(entry.accessibilityLabel)
                assertEquals(entry.label, entry.accessibilityLabel)
            }
        }
    }

    @Test
    fun noteEligibilityAndActualCounts() {
        val folders = listOf(
            folder("f1", "Projects"),
            folder("f2", "Alpha", "f1"),
        )
        val notes = listOf(
            note(1, folderId = null),
            note(2, folderId = "f1", starred = true),
            note(3, folderId = "f2"),
            note(4, folderId = "f2", starred = true),
        )
        val model = CollectionDrawerModel.notes(notes, folders, null, setOf("f1"))

        assertEquals(1, model.systemEntries[0].count)
        assertEquals("Inbox", model.systemEntries[0].label)
        assertEquals(listOf("folder:f1", "folder:f2"), model.customEntries.map { it.key })
        assertEquals(listOf(1, 2), model.customEntries.map { it.count })

        val f1 = model.customEntries[0]
        assertEquals("Projects", f1.label)
        assertTrue(f1.custom)
        assertTrue(f1.enabled)
        assertTrue(f1.treeItem)
        assertEquals(0, f1.depth)
        assertTrue(f1.hasChildren)
        assertTrue(f1.expanded)
        assertEquals(DrawerGlyph.FOLDER, f1.glyph)

        val f2 = model.customEntries[1]
        assertEquals("Alpha", f2.label)
        assertEquals(1, f2.depth)
        assertFalse(f2.hasChildren)
        assertFalse(f2.expanded)
        assertEquals("2 notes", f2.countDescription)

        assertEquals(listOf(4, 2), model.filters.map { it.count })
        assertTrue(model.customEntries.none { it.key == "folder:null" })
    }

    @Test
    fun noteNestedCollapsedAndRevealedRows() {
        val folders = listOf(
            folder("root", "Root"),
            folder("child", "Child", "root"),
            folder("grand", "Grand", "child"),
        )
        val collapsed = CollectionDrawerModel.notes(emptyList(), folders, null, emptySet())
        assertEquals(listOf("folder:root"), collapsed.customEntries.map { it.key })
        assertFalse(collapsed.customEntries[0].expanded)

        val revealed = CollectionDrawerModel.notes(emptyList(), folders, null, setOf("root", "child"))
        assertEquals(
            listOf("folder:root", "folder:child", "folder:grand"),
            revealed.customEntries.map { it.key },
        )
        assertEquals(listOf(0, 1, 2), revealed.customEntries.map { it.depth })
        assertTrue(revealed.customEntries[0].expanded)
        assertTrue(revealed.customEntries[1].expanded)
        assertFalse(revealed.customEntries[2].expanded)
    }

    @Test
    fun noteFiltersUseActualCountsAndSelection() {
        val notes = listOf(
            note(1, starred = false),
            note(2, starred = true),
            note(3, starred = true),
        )
        val allSelected = CollectionDrawerModel.notes(
            notes,
            emptyList(),
            CollectionDrawerModel.FILTER_ALL_NOTES_KEY,
        )
        assertEquals(listOf("all", "favorites"), allSelected.filters.map { it.key })
        assertEquals(listOf("All notes", "Favorites"), allSelected.filters.map { it.label })
        assertEquals(listOf(3, 2), allSelected.filters.map { it.count })
        assertEquals(listOf(true, false), allSelected.filters.map { it.selected })

        val favoritesSelected = CollectionDrawerModel.notes(
            notes,
            emptyList(),
            CollectionDrawerModel.FILTER_FAVORITES_KEY,
        )
        assertEquals(listOf(false, true), favoritesSelected.filters.map { it.selected })

        val inboxSelected = CollectionDrawerModel.notes(
            notes,
            emptyList(),
            CollectionDrawerModel.NOTE_INBOX_KEY,
        )
        assertEquals(listOf(false, false), inboxSelected.filters.map { it.selected })
        assertEquals(3, inboxSelected.systemEntries[0].count)
    }

    @Test
    fun taskFiltersUseActualCountsAndSelection() {
        val tasks = listOf(
            task(1, plannedDate = today),
            task(2, starred = true),
            task(3, starred = true, deadlineDate = today),
            task(4, plannedDate = "2026-12-24"),
        )
        val model = CollectionDrawerModel.tasks(
            tasks,
            emptyList(),
            today,
            CollectionDrawerModel.FILTER_STARRED_KEY,
        )
        assertEquals(
            listOf("all", "starred", "today"),
            model.filters.map { it.key },
        )
        assertEquals(listOf("All tasks", "Starred", "Today"), model.filters.map { it.label })
        assertEquals(listOf(4, 2, 2), model.filters.map { it.count })
        assertEquals(listOf(false, true, false), model.filters.map { it.selected })
        assertEquals(4, model.systemEntries[0].count)
    }

    @Test
    fun flatTaskListsUseListKeysCountsAndNoNestedRows() {
        val lists = listOf(
            list("l1", "Work"),
            list("l2", "Home"),
            list("l1", "Duplicate"),
        )
        val tasks = listOf(
            task(1),
            task(2, listId = "l1"),
            task(3, listId = "l1"),
            task(4, listId = "l2"),
        )
        val model = CollectionDrawerModel.tasks(tasks, lists, today, null)

        assertEquals(1, model.systemEntries[0].count)
        assertEquals(listOf("list:l1", "list:l2"), model.customEntries.map { it.key })
        assertEquals(listOf("Work", "Home"), model.customEntries.map { it.label })
        assertEquals(listOf(2, 1), model.customEntries.map { it.count })
        assertEquals(4, model.filters.first().count)
        for (entry in model.customEntries) {
            assertTrue(entry.custom)
            assertTrue(entry.enabled)
            assertFalse(entry.treeItem)
            assertEquals(0, entry.depth)
            assertFalse(entry.hasChildren)
            assertFalse(entry.expanded)
            assertEquals(DrawerGlyph.LIST, entry.glyph)
            assertNull(entry.unavailableReason)
        }
        assertEquals(2, model.customEntries.size)
    }

    @Test
    fun blankOrphanCycleAndDuplicateFoldersArePreservedWithoutMutation() {
        val folders = listOf(
            folder("root", "Root"),
            folder("orphan", "Orphan", "missing-parent"),
            folder("self", "Self", "self"),
            folder("cycleA", "Cycle A", "cycleB"),
            folder("cycleB", "Cycle B", "cycleA"),
            folder("blank", "   "),
            folder("blank2", " "),
            folder("dup1", "Same"),
            folder("dup2", "Same"),
        )
        val notes = listOf(
            note(1, folderId = "orphan"),
            note(2, folderId = "self"),
            note(3, folderId = "cycleA"),
            note(4, folderId = "blank"),
            note(5, folderId = "dup1"),
            note(6, folderId = "dup2", starred = true),
        )
        val foldersBefore = folders.toList()
        val notesBefore = notes.toList()
        val expandedIds = folders.map { it.id }.toSet()
        val model = CollectionDrawerModel.notes(notes, folders, null, expandedIds)

        assertEquals(
            folders.map { "folder:${it.id}" }.toSet(),
            model.customEntries.map { it.key }.toSet(),
        )
        assertEquals(folders.size, model.customEntries.size)
        assertEquals(folders.size, model.customEntries.map { it.key }.toSet().size)

        val counts = model.customEntries.associate { it.key.removePrefix("folder:") to it.count }
        assertEquals(1, counts["orphan"])
        assertEquals(1, counts["self"])
        assertEquals(1, counts["cycleA"])
        assertEquals(0, counts["cycleB"])
        assertEquals(1, counts["blank"])
        assertEquals(0, counts["blank2"])
        assertEquals(1, counts["dup1"])
        assertEquals(1, counts["dup2"])

        val blankEntry = model.customEntries.first { it.key == "folder:blank" }
        assertEquals("Unnamed folder [blank]", blankEntry.label)
        val orphanEntry = model.customEntries.first { it.key == "folder:orphan" }
        assertEquals("Orphan", orphanEntry.label)
        assertTrue(orphanEntry.accessibilityLabel!!.contains("fallback root"))

        val dupLabels = model.customEntries
            .filter { it.key == "folder:dup1" || it.key == "folder:dup2" }
            .map { it.label }
        assertEquals(2, dupLabels.toSet().size)
        assertTrue(dupLabels.any { it.contains("dup1") })
        assertTrue(dupLabels.any { it.contains("dup2") })

        assertEquals(foldersBefore, folders)
        assertEquals(notesBefore, notes)
        assertEquals(0, model.systemEntries[0].count)
        assertEquals(0, model.systemEntries[1].count)
        assertEquals(0, model.systemEntries[2].count)
        assertTrue(model.customEntries.first { it.key == "folder:blank2" }.label.contains("blank2"))
    }

    @Test
    fun expandedNoteIdsRevealsSelectedAncestorsAndRemovesStaleExpansions() {
        val folders = listOf(
            folder("p", "Parent"),
            folder("c", "Child", "p"),
            folder("g", "Grand", "c"),
            folder("leaf", "Leaf"),
            folder("branch", "Branch"),
            folder("branchChild", "Branch Child", "branch"),
        )

        val expanded = CollectionDrawerModel.expandedNoteIds(
            folders = folders,
            selectedKey = "folder:g",
            existingExpandedIds = listOf("branch", "leaf", "ghost"),
        )
        assertEquals(setOf("p", "c", "branch"), expanded)
        assertFalse(expanded.contains("leaf"))
        assertFalse(expanded.contains("ghost"))
        assertFalse(expanded.contains("g"))

        val model = CollectionDrawerModel.notes(
            notes = emptyList(),
            folders = folders,
            selectedKey = "folder:g",
            expandedIds = expanded,
        )
        assertEquals(
            listOf("folder:p", "folder:c", "folder:g", "folder:leaf", "folder:branch", "folder:branchChild"),
            model.customEntries.map { it.key },
        )
    }

    @Test
    fun explicitCollapseIsPermittedLater() {
        val folders = listOf(
            folder("p", "Parent"),
            folder("c", "Child", "p"),
            folder("branch", "Branch"),
            folder("branchChild", "Branch Child", "branch"),
        )
        val initiallyExpanded = CollectionDrawerModel.expandedNoteIds(
            folders,
            "folder:c",
            setOf("branch"),
        )
        assertEquals(setOf("p", "branch"), initiallyExpanded)

        val afterCollapse = CollectionDrawerModel.expandedNoteIds(
            folders,
            "folder:c",
            emptySet(),
        )
        assertEquals(setOf("p"), afterCollapse)
        assertFalse(afterCollapse.contains("branch"))
    }

    @Test
    fun selectedKeysRemainStableAndUnchanged() {
        assertEquals("unclassified", CollectionDrawerModel.NOTE_INBOX_KEY)
        assertEquals("inbox", CollectionDrawerModel.TASK_INBOX_KEY)
        val model = CollectionDrawerModel.notes(listOf(note(1, starred = true)), emptyList(), "folder:missing")
        assertEquals(listOf(false, false), model.filters.map { it.selected })
        assertEquals("missing", CollectionDrawerModel.folderIdFromKey("folder:missing"))
        assertNull(CollectionDrawerModel.folderIdFromKey("unclassified"))
        assertNull(CollectionDrawerModel.folderIdFromKey("folder:"))
        assertEquals(listOf("all", "favorites"), model.filters.map { it.key })
        assertEquals(listOf("all", "starred", "today"), CollectionDrawerModel.tasks(emptyList(), emptyList(), today, "all").filters.map { it.key })
    }

    @Test
    fun archiveAndTrashCountTheirOwnRowsAndStayOutOfActiveCounts() {
        val notes = listOf(
            note(1, "a", starred = true),
            note(2, "a", starred = true).copy(lifecycle = "archived"),
            note(3, starred = true).copy(lifecycle = "trash", trashedAt = 42L, trashOrigin = "active"),
        )
        val folders = listOf(
            folder("a", "Active"),
            folder("b", "Old").copy(lifecycle = "trash", trashedAt = 42L, trashOrigin = "active"),
        )
        val model = CollectionDrawerModel.notes(notes, folders, "trash")
        assertEquals(listOf(0, 1, 2), model.systemEntries.map { it.count })
        assertEquals("1 note, 1 folder", model.systemEntries.last().countDescription)
        assertEquals(listOf("folder:a"), model.customEntries.map { it.key })
        assertEquals(1, model.customEntries.single().count)
        assertEquals(listOf(1, 1), model.filters.map { it.count })
        assertTrue(model.filters.none { it.selected })

        val tasks = listOf(
            task(1, starred = true, plannedDate = today).copy(status = StatusLogic.DONE),
            task(2, "a", true, plannedDate = today).copy(lifecycle = "archived"),
            task(3, "a", true, deadlineDate = today).copy(lifecycle = "trash", trashedAt = 42L, trashOrigin = "archived"),
        )
        val lists = listOf(
            list("a", "Active"),
            list("b", "Old").copy(lifecycle = "trash", trashedAt = 42L, trashOrigin = "active"),
        )
        val tasksModel = CollectionDrawerModel.tasks(tasks, lists, today, "archive")
        assertEquals(listOf(1, 1, 2), tasksModel.systemEntries.map { it.count })
        assertEquals("1 task, 1 list", tasksModel.systemEntries.last().countDescription)
        assertEquals(listOf("list:a"), tasksModel.customEntries.map { it.key })
        assertEquals(0, tasksModel.customEntries.single().count)
        assertEquals(listOf(1, 1, 1), tasksModel.filters.map { it.count })
        assertTrue(tasksModel.filters.none { it.selected })
    }
}
