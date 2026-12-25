package com.unravel.lifelab.nativeapp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NoteEditHistoryTest {

    @Test
    fun initialStateIsNoOp() {
        val initial = NoteEditResult("hello", 2, 4)
        val history = NoteEditHistory(initial)

        assertEquals(initial, history.current)
        assertFalse(history.canUndo)
        assertFalse(history.canRedo)
        assertEquals(initial, history.undo())
        assertEquals(initial, history.redo())
        assertEquals(initial, history.current)
    }

    @Test
    fun undoAndRedoPreserveTextAndSelection() {
        val initial = NoteEditResult("abc", 1, 1)
        val next = NoteEditResult("abcd", 2, 3)
        val history = NoteEditHistory(initial)

        history.commit(next)
        assertTrue(history.canUndo)

        assertEquals(initial, history.undo())
        assertEquals(initial, history.current)
        assertFalse(history.canUndo)
        assertTrue(history.canRedo)

        assertEquals(next, history.redo())
        assertEquals(next, history.current)
        assertTrue(history.canUndo)
        assertFalse(history.canRedo)
    }

    @Test
    fun composingIntermediateIgnoredThenCommittedInputIsOneUndo() {
        val initial = NoteEditResult("", 0, 0)
        val intermediate = NoteEditResult("h", 1, 1)
        val committed = NoteEditResult("hello", 5, 5)
        val history = NoteEditHistory(initial)

        history.commit(intermediate, composing = true)

        assertEquals(initial, history.current)
        assertFalse(history.canUndo)
        assertFalse(history.canRedo)

        history.commit(committed)

        assertEquals(committed, history.current)
        assertEquals(initial, history.undo())
        assertFalse(history.canUndo)
    }

    @Test
    fun selectionOnlyChangeDoesNotCreateHistoryOrClearRedo() {
        val initial = NoteEditResult("abc", 0, 0)
        val edited = NoteEditResult("abcd", 4, 4)
        val movedCaret = NoteEditResult("abc", 1, 2)
        val history = NoteEditHistory(initial)

        history.commit(edited)
        assertEquals(initial, history.undo())
        assertTrue(history.canRedo)

        history.commit(movedCaret)

        assertEquals(movedCaret, history.current)
        assertFalse(history.canUndo)
        assertTrue(history.canRedo)
        assertEquals(edited, history.redo())
    }

    @Test
    fun divergentCommitResetsRedo() {
        val initial = NoteEditResult("a", 0, 0)
        val first = NoteEditResult("ab", 2, 2)
        val divergent = NoteEditResult("ac", 2, 2)
        val history = NoteEditHistory(initial)

        history.commit(first)
        assertEquals(initial, history.undo())
        assertTrue(history.canRedo)

        history.commit(divergent)

        assertEquals(divergent, history.current)
        assertFalse(history.canRedo)
        assertEquals(divergent, history.redo())
        assertEquals(initial, history.undo())
        assertEquals(initial, history.current)
    }

    @Test
    fun historyIsBoundedByLimit() {
        val initial = NoteEditResult("0", 0, 0)
        val one = NoteEditResult("1", 1, 1)
        val two = NoteEditResult("2", 2, 2)
        val three = NoteEditResult("3", 3, 3)
        val history = NoteEditHistory(initial, limit = 2)

        history.commit(one)
        history.commit(two)
        history.commit(three)

        assertEquals(two, history.undo())
        assertEquals(one, history.undo())
        assertFalse(history.canUndo)
        assertEquals(one, history.undo())

        assertEquals(two, history.redo())
        assertEquals(three, history.redo())
        assertFalse(history.canRedo)
        assertEquals(three, history.redo())
    }

    @Test
    fun fiftyThousandCharactersAreReturnedExactly() {
        val largeText = buildString(50_000) {
            repeat(50_000) { index ->
                append(('a'.code + (index % 26)).toChar())
            }
        }
        val initial = NoteEditResult("", 0, 0)
        val large = NoteEditResult(largeText, 50_000, 50_000)
        val history = NoteEditHistory(initial)

        history.commit(large)

        assertEquals(50_000, history.current.text.length)
        assertEquals(large, history.current)
        assertEquals(initial, history.undo())
        assertEquals(large, history.redo())
        assertEquals(largeText, history.current.text)
    }
}
