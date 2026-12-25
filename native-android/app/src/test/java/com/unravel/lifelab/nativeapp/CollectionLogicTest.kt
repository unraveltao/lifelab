package com.unravel.lifelab.nativeapp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CollectionLogicTest {

    private val today = "2026-12-25"

    private val notes = listOf(
        Note(id = 1, title = "Inbox note", body = "", folderId = null),
        Note(id = 2, title = "Work note", body = "", folderId = "work"),
        Note(id = 3, title = "Starred inbox", starred = true, body = "", folderId = null),
        Note(id = 4, title = "Starred work", starred = true, body = "", folderId = "work"),
        Note(id = 5, title = "Personal note", body = "", folderId = "personal")
    )

    private val tasks = listOf(
        Task(id = 1, title = "Inbox task", listId = null),
        Task(id = 2, title = "Work task", listId = "work"),
        Task(id = 3, title = "Starred task", starred = true, listId = "work"),
        Task(id = 4, title = "Planned today", plannedDate = today, listId = "work"),
        Task(id = 5, title = "Deadline today", deadlineDate = today, listId = null),
        Task(id = 6, title = "Done today", status = "done", plannedDate = today, listId = null),
        Task(id = 7, title = "Unrelated", plannedDate = "2026-12-26", deadlineDate = null, listId = "work"),
        Task(id = 8, title = "Null dates", plannedDate = null, deadlineDate = null, listId = null)
    )

    @Test
    fun noteFilterAllPreservesOrder() {
        val result = CollectionLogic.filterNotes(notes, CollectionLogic.NoteFilter.ALL)
        assertEquals(notes, result)
        assertEquals(notes.size, result.size)
    }

    @Test
    fun noteFilterUnclassified() {
        val result = CollectionLogic.filterNotes(notes, CollectionLogic.NoteFilter.UNCLASSIFIED)
        assertEquals(listOf(1L, 3L), result.map { it.id })
    }

    @Test
    fun noteFilterFavorites() {
        val result = CollectionLogic.filterNotes(notes, CollectionLogic.NoteFilter.FAVORITES)
        assertEquals(listOf(3L, 4L), result.map { it.id })
    }

    @Test
    fun noteFilterCustomMatchingFolder() {
        val result = CollectionLogic.filterNotes(notes, CollectionLogic.NoteFilter.CUSTOM, "work")
        assertEquals(listOf(2L, 4L), result.map { it.id })
        assertEquals(2, result.size)
    }

    @Test
    fun noteFilterCustomUnknownFolderIsEmpty() {
        val result = CollectionLogic.filterNotes(notes, CollectionLogic.NoteFilter.CUSTOM, "unknown")
        assertTrue(result.isEmpty())
        assertEquals(0, result.size)
    }

    @Test
    fun noteFilterCustomNullFolderIsEmpty() {
        val result = CollectionLogic.filterNotes(notes, CollectionLogic.NoteFilter.CUSTOM, null)
        assertTrue(result.isEmpty())
        assertEquals(0, result.size)
    }

    @Test
    fun taskFilterAllPreservesOrder() {
        val result = CollectionLogic.filterTasks(tasks, CollectionLogic.TaskFilter.ALL, today)
        assertEquals(tasks, result)
        assertEquals(tasks.size, result.size)
    }

    @Test
    fun taskFilterStarred() {
        val result = CollectionLogic.filterTasks(tasks, CollectionLogic.TaskFilter.STARRED, today)
        assertEquals(listOf(3L), result.map { it.id })
    }

    @Test
    fun taskFilterInbox() {
        val result = CollectionLogic.filterTasks(tasks, CollectionLogic.TaskFilter.INBOX, today)
        assertEquals(listOf(1L, 5L, 6L, 8L), result.map { it.id })
    }

    @Test
    fun taskFilterTodayMatchesPlannedOrDeadline() {
        val result = CollectionLogic.filterTasks(tasks, CollectionLogic.TaskFilter.TODAY, today)
        assertEquals(listOf(4L, 5L, 6L), result.map { it.id })
        assertEquals(3, result.size)
    }

    @Test
    fun taskFilterTodayKeepsCompletedTasks() {
        val result = CollectionLogic.filterTasks(tasks, CollectionLogic.TaskFilter.TODAY, today)
        assertTrue(result.any { it.id == 6L && it.status == "done" })
    }

    @Test
    fun taskFilterTodayExcludesUnrelatedAndNullDates() {
        val result = CollectionLogic.filterTasks(tasks, CollectionLogic.TaskFilter.TODAY, today)
        assertTrue(result.none { it.id == 7L || it.id == 8L })
    }

    @Test
    fun taskFilterCustomMatchingList() {
        val result = CollectionLogic.filterTasks(tasks, CollectionLogic.TaskFilter.CUSTOM, today, "work")
        assertEquals(listOf(2L, 3L, 4L, 7L), result.map { it.id })
        assertEquals(4, result.size)
    }

    @Test
    fun taskFilterCustomUnknownListIsEmpty() {
        val result = CollectionLogic.filterTasks(tasks, CollectionLogic.TaskFilter.CUSTOM, today, "unknown")
        assertTrue(result.isEmpty())
        assertEquals(0, result.size)
    }

    @Test
    fun taskFilterCustomNullListIsEmpty() {
        val result = CollectionLogic.filterTasks(tasks, CollectionLogic.TaskFilter.CUSTOM, today, null)
        assertTrue(result.isEmpty())
        assertEquals(0, result.size)
    }
}
