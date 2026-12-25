package com.unravel.lifelab.nativeapp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NoteFolderMoveStateTest {

    @Test
    fun keysDistinguishRootSentinelFromRealIds() {
        assertNotEquals(NoteFolderMoveUi.keyFor(null), NoteFolderMoveUi.keyFor("a"))
        assertNotEquals(NoteFolderMoveUi.keyFor(null), NoteFolderMoveUi.keyFor("root:"))
        assertEquals("root:", NoteFolderMoveUi.keyFor(null))
        assertEquals("folder:root:", NoteFolderMoveUi.keyFor("root:"))
    }

    @Test
    fun blankLabelsUseUnnamedFallback() {
        assertEquals("Unnamed folder", NoteFolderMoveUi.displayLabel(""))
        assertEquals("Unnamed folder", NoteFolderMoveUi.displayLabel("   "))
        assertEquals("A", NoteFolderMoveUi.displayLabel(" A "))
        val tree = NoteFolderTree.build(listOf(NoteFolder("blank", "   ", null)))
        val row = tree.rowFor("blank")!!
        assertEquals("Unnamed folder", NoteFolderMoveUi.displayPath(row))
    }

    @Test
    fun indentationIsBoundedAndNonNegative() {
        assertEquals(0, NoteFolderMoveUi.indentationDp(-3))
        assertEquals(0, NoteFolderMoveUi.indentationDp(0))
        assertEquals(16, NoteFolderMoveUi.indentationDp(1))
        assertEquals(96, NoteFolderMoveUi.indentationDp(100))
        assertEquals(96, NoteFolderMoveUi.indentationDp(Int.MAX_VALUE))
        assertTrue(NoteFolderMoveUi.indentationDp(10) >= NoteFolderMoveUi.indentationDp(5))
    }

    @Test
    fun eligibilityAndConfirmGuardAreStable() {
        val tree = NoteFolderTree.build(
            listOf(NoteFolder("a", "A"), NoteFolder("b", "B"))
        )
        assertTrue(NoteFolderMoveUi.isEligibleDestination(tree, null))
        assertTrue(NoteFolderMoveUi.isEligibleDestination(tree, "b"))
        assertFalse(NoteFolderMoveUi.isEligibleDestination(tree, "missing"))
        assertFalse(NoteFolderMoveUi.isEligibleDestination(null, "b"))
        assertFalse(NoteFolderMoveUi.isEligibleDestination(null, null))
        assertTrue(NoteFolderMoveUi.canConfirm("a", "b", tree, false))
        assertTrue(NoteFolderMoveUi.canConfirm("a", null, tree, false))
        assertFalse(NoteFolderMoveUi.canConfirm(null, null, tree, false))
        assertFalse(NoteFolderMoveUi.canConfirm("a", "a", tree, false))
        assertFalse(NoteFolderMoveUi.canConfirm("a", "missing", tree, false))
        assertFalse(NoteFolderMoveUi.canConfirm("a", "b", tree, true))
        assertFalse(NoteFolderMoveUi.canConfirm("a", "b", null, false))
    }

    @Test
    fun staleSelectionAndPendingCreatedFolderAreDifferent() {
        val tree = NoteFolderTree.build(listOf(NoteFolder("a", "A")))
        assertTrue(NoteFolderMoveUi.shouldShowMissing(tree, "gone", null))
        assertFalse(NoteFolderMoveUi.shouldShowMissing(tree, null, null))
        assertFalse(NoteFolderMoveUi.shouldShowMissing(tree, "new", "new"))
        assertTrue(NoteFolderMoveUi.shouldShowPending(tree, "new"))
        assertFalse(NoteFolderMoveUi.shouldShowPending(tree, null))
    }

    @Test
    fun fallbackDescriptionIncludesPathIdAndCurrentMarker() {
        val tree = NoteFolderTree.build(
            listOf(
                NoteFolder("a", "Parent", null),
                NoteFolder("b", "Child", "missing"),
            )
        )
        val orphan = tree.rowFor("b")!!
        assertTrue(orphan.fallback)
        val description = NoteFolderMoveUi.rowContentDescription(orphan, "b")
        assertTrue(description.contains("Child"))
        assertTrue(description.contains("path Child"))
        assertTrue(description.contains("id b"))
        assertTrue(description.contains("fallback root"))
        assertTrue(description.contains("current folder"))
    }
}
