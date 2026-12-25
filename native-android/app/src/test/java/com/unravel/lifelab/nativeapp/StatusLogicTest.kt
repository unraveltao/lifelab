package com.unravel.lifelab.nativeapp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StatusLogicTest {
    @Test
    fun canonicalStatusesUseLegacyPersistedValues() {
        assertEquals(listOf("todo", "in-progress", "review", "done"), StatusLogic.STATUSES)
        assertEquals("todo", StatusLogic.TODO)
        assertEquals("in-progress", StatusLogic.IN_PROGRESS)
        assertEquals("review", StatusLogic.REVIEW)
        assertEquals("done", StatusLogic.DONE)
    }

    @Test
    fun labelsAreFixedEnglishNames() {
        assertEquals("Todo", StatusLogic.label(StatusLogic.TODO))
        assertEquals("In Progress", StatusLogic.label(StatusLogic.IN_PROGRESS))
        assertEquals("Review", StatusLogic.label(StatusLogic.REVIEW))
        assertEquals("Done", StatusLogic.label(StatusLogic.DONE))
    }

    @Test
    fun legacyDoingMigratesToInProgressAndOtherValuesAreUntouched() {
        assertEquals("in-progress", StatusLogic.migratePersistedStatus("doing"))
        assertEquals("todo", StatusLogic.migratePersistedStatus("todo"))
        assertEquals("review", StatusLogic.migratePersistedStatus("review"))
        assertEquals("done", StatusLogic.migratePersistedStatus("done"))
        assertEquals("custom", StatusLogic.migratePersistedStatus("custom"))
    }

    @Test
    fun allDirectTransitionsAreAllowedIncludingDoneAndReopen() {
        for (from in StatusLogic.STATUSES) {
            for (to in StatusLogic.STATUSES) {
                assertEquals(to, StatusLogic.transition(from, to))
            }
        }
        assertEquals(StatusLogic.DONE, StatusLogic.transition(StatusLogic.TODO, StatusLogic.DONE))
        assertEquals(StatusLogic.TODO, StatusLogic.transition(StatusLogic.DONE, StatusLogic.TODO))
        assertEquals(StatusLogic.REVIEW, StatusLogic.transition(StatusLogic.DONE, StatusLogic.REVIEW))
    }

    @Test
    fun invalidTargetKeepsCurrentStatus() {
        assertEquals(StatusLogic.REVIEW, StatusLogic.transition(StatusLogic.REVIEW, "weird"))
        assertTrue(StatusLogic.isValid(StatusLogic.IN_PROGRESS))
        assertFalse(StatusLogic.isValid("doing"))
        assertFalse(StatusLogic.isValid("weird"))
    }

    @Test
    fun zeroPartialAndFullSubtaskProgress() {
        assertEquals(0f, StatusLogic.progress(0, 0), 0f)
        assertEquals(0f, StatusLogic.progress(0, 3), 0f)
        assertEquals(1f / 3f, StatusLogic.progress(1, 3), 0.0001f)
        assertEquals(0.5f, StatusLogic.progress(1, 2), 0.0001f)
        assertEquals(1f, StatusLogic.progress(3, 3), 0f)
        assertEquals(1f, StatusLogic.progress(4, 3), 0f)
    }

    @Test
    fun progressComesOnlyFromSubtaskDoneFlags() {
        assertEquals(0f, StatusLogic.progressFraction(emptyList()), 0f)
        assertEquals(0f, StatusLogic.progressFraction(listOf(false, false)), 0f)
        assertEquals(0.5f, StatusLogic.progressFraction(listOf(true, false)), 0.0001f)
        assertEquals(1f, StatusLogic.progressFraction(listOf(true, true)), 0f)
        assertNull(StatusLogic.progressLabel(0, 0))
        assertEquals("0/2", StatusLogic.progressLabel(0, 2))
        assertEquals("1/2", StatusLogic.progressLabel(1, 2))
        assertEquals("2/2", StatusLogic.progressLabel(2, 2))
    }

    @Test
    fun completedCountOnlyCountsDoneStatus() {
        assertEquals(
            1,
            StatusLogic.completedCount(
                listOf(StatusLogic.TODO, StatusLogic.DONE, StatusLogic.IN_PROGRESS, StatusLogic.REVIEW)
            )
        )
        assertEquals(0, StatusLogic.completedCount(emptyList()))
    }
}
