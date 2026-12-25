package com.unravel.lifelab.nativeapp

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickTaskLogicTest {
    private val today = LocalDate.of(2026, 12, 25)
    private val lists = listOf(TaskList("work", "Work"), TaskList("personal", "Personal"))

    @Test fun selectedCollectionIsPreserved() {
        val draft = QuickTaskLogic.newDraft("list:work", lists, today)
        assertEquals("work", draft.listId)
        assertEquals("list:work", QuickTaskLogic.selectedKey("list:work", draft))
        assertEquals(StatusLogic.TODO, draft.status)
        assertEquals(0L, draft.id)
    }

    @Test fun missingOrUnloadedCollectionFallsBackToInboxAtOpening() {
        for (available in listOf(lists, null)) {
            val draft = QuickTaskLogic.newDraft("list:missing", available, today)
            assertNull(draft.listId)
            assertEquals("inbox", QuickTaskLogic.selectedKey("list:missing", draft))
        }
    }

    @Test fun virtualFiltersDoNotBecomeCollectionIds() {
        val starred = QuickTaskLogic.newDraft("starred", lists, today)
        val scheduled = QuickTaskLogic.newDraft("today", lists, today)
        assertTrue(starred.starred)
        assertNull(starred.listId)
        assertFalse(scheduled.starred)
        assertEquals(today.toString(), scheduled.plannedDate)
        assertNull(scheduled.deadlineDate)
        assertNull(scheduled.listId)
    }

    @Test fun submissionTrimsTitleAndKeepsCapturedCollection() {
        val draft = QuickTaskLogic.newDraft("list:work", lists, today)
        val result = QuickTaskLogic.prepareSubmission(draft, "  Record idea  ", lists)
        assertEquals(draft.copy(title = "Record idea"), result)
    }

    @Test fun invalidSubmissionIsRejected() {
        val draft = QuickTaskLogic.newDraft("list:work", lists, today)
        for (attempt in listOf(
            { QuickTaskLogic.prepareSubmission(draft, " ", lists) },
            { QuickTaskLogic.prepareSubmission(draft, "Idea", emptyList()) },
            { QuickTaskLogic.prepareSubmission(draft, "Idea", null) },
            { QuickTaskLogic.prepareSubmission(draft.copy(id = 1), "Idea", lists) }
        )) {
            assertTrue(runCatching { attempt() }.isFailure)
        }
    }
}
