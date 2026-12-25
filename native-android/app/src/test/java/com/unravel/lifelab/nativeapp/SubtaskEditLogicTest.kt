package com.unravel.lifelab.nativeapp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class SubtaskEditLogicTest {
    private fun sample(): List<Subtask> = listOf(
        Subtask(id = 11L, taskId = 7L, title = "A", done = false, position = 0),
        Subtask(id = 12L, taskId = 7L, title = "B", done = true, position = 1),
        Subtask(id = 13L, taskId = 7L, title = "C", done = false, position = 2)
    )

    @Test
    fun setDoneAndUncheckAreReversibleAndPreserveIdsAndPositions() {
        val original = sample()
        val checked = SubtaskEditLogic.setDone(original, 0, true)
        assertEquals(true, checked[0].done)
        assertEquals(listOf(11L, 12L, 13L), checked.map { it.id })
        assertEquals(listOf(0, 1, 2), checked.map { it.position })

        val unchecked = SubtaskEditLogic.setDone(checked, 0, false)
        assertEquals(original, unchecked)
    }

    @Test
    fun setDoneWithInvalidIndexReturnsSameList() {
        val original = sample()
        assertSame(original, SubtaskEditLogic.setDone(original, -1, true))
        assertSame(original, SubtaskEditLogic.setDone(original, 3, true))
    }

    @Test
    fun moveUpAndDownPreserveChildIdsAndReindexPositions() {
        val original = sample()
        val movedUp = SubtaskEditLogic.moveUp(original, 2)
        assertEquals(listOf(11L, 13L, 12L), movedUp.map { it.id })
        assertEquals(listOf(0, 1, 2), movedUp.map { it.position })

        val movedDown = SubtaskEditLogic.moveDown(original, 0)
        assertEquals(listOf(12L, 11L, 13L), movedDown.map { it.id })
        assertEquals(listOf(0, 1, 2), movedDown.map { it.position })
    }

    @Test
    fun moveAtBoundaryReturnsSameList() {
        val original = sample()
        assertSame(original, SubtaskEditLogic.moveUp(original, 0))
        assertSame(original, SubtaskEditLogic.moveDown(original, 2))
    }

    @Test
    fun removeDropsOnlyRequestedSubtaskAndReindexesPositions() {
        val original = sample()
        val removed = SubtaskEditLogic.remove(original, 1)
        assertEquals(listOf(11L, 13L), removed.map { it.id })
        assertEquals(listOf(0, 1), removed.map { it.position })
        assertEquals(listOf("A", "C"), removed.map { it.title })
    }

    @Test
    fun removeWithInvalidIndexReturnsSameList() {
        val original = sample()
        assertSame(original, SubtaskEditLogic.remove(original, 5))
    }

    @Test
    fun addTrimsAppendsAndPreservesExistingIds() {
        val original = sample()
        val added = SubtaskEditLogic.add(original, 7L, "  D  ")
        assertEquals(listOf(11L, 12L, 13L, 0L), added.map { it.id })
        assertEquals(listOf(0, 1, 2, 3), added.map { it.position })
        assertEquals("D", added.last().title)
        assertEquals(7L, added.last().taskId)
        assertEquals(false, added.last().done)
        assertEquals(original, added.take(3))
    }

    @Test
    fun addBlankTitleIsNoOp() {
        val original = sample()
        assertSame(original, SubtaskEditLogic.add(original, 7L, "   "))
    }
}
