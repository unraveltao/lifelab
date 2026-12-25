package com.unravel.lifelab.nativeapp

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class CollectionMoveCoordinatorTest {
    private val note = CollectionRecordKind.NOTE
    private val task = CollectionRecordKind.TASK

    private class Fixture {
        val valid = mutableSetOf("a", "b", "c")
        val owners = mutableMapOf<Pair<CollectionRecordKind, Long>, String?>(
            (CollectionRecordKind.NOTE to 1L) to "a",
            (CollectionRecordKind.TASK to 1L) to "a",
            (CollectionRecordKind.TASK to 2L) to null,
        )
        var writes = 0
        val coordinator = CollectionMoveCoordinator { kind, id, expected, target ->
            val key = kind to id
            if (!owners.containsKey(key) || owners[key] != expected || (target != null && target !in valid)) {
                0
            } else {
                owners[key] = target
                writes++
                1
            }
        }
    }

    @Test fun moveAndUndoAreOneTime() = runBlocking {
        val f = Fixture()
        val result = f.coordinator.move(note, 1, "a", "b") as CollectionMoveResult.Moved
        assertEquals("b", f.owners[note to 1L])
        assertTrue(f.coordinator.undo(result.token))
        assertEquals("a", f.owners[note to 1L])
        assertFalse(f.coordinator.undo(result.token))
        assertEquals(2, f.writes)
    }

    @Test fun nullMembershipCanMoveAndUndo() = runBlocking {
        val f = Fixture()
        val token = (f.coordinator.move(task, 2, null, "b") as CollectionMoveResult.Moved).token
        assertEquals("b", f.owners[task to 2L])
        assertTrue(f.coordinator.undo(token))
        assertNull(f.owners[task to 2L])
    }

    @Test fun unchangedAndInvalidRequestsDoNotWrite() = runBlocking {
        val f = Fixture()
        assertEquals(CollectionMoveResult.Unchanged, f.coordinator.move(note, 1, "a", "a"))
        assertEquals(CollectionMoveResult.Rejected, f.coordinator.move(note, 1, "a", "missing"))
        assertEquals(CollectionMoveResult.Rejected, f.coordinator.move(note, 1, "c", "b"))
        assertEquals(CollectionMoveResult.Rejected, f.coordinator.move(note, 999, "a", "b"))
        assertEquals(CollectionMoveResult.Rejected, f.coordinator.move(note, 0, "a", "b"))
        assertEquals(0, f.writes)
    }

    @Test fun olderTokenCannotUndoAfterAba() = runBlocking {
        val f = Fixture()
        val first = (f.coordinator.move(task, 1, "a", "b") as CollectionMoveResult.Moved).token
        f.coordinator.move(task, 1, "b", "c")
        val latest = (f.coordinator.move(task, 1, "c", "b") as CollectionMoveResult.Moved).token
        assertFalse(f.coordinator.undo(first))
        assertEquals("b", f.owners[task to 1L])
        assertTrue(f.coordinator.undo(latest))
        assertEquals("c", f.owners[task to 1L])
    }

    @Test fun deletedPriorCollectionRejectsUndo() = runBlocking {
        val f = Fixture()
        val token = (f.coordinator.move(note, 1, "a", "b") as CollectionMoveResult.Moved).token
        f.valid.remove("a")
        assertFalse(f.coordinator.undo(token))
        assertEquals("b", f.owners[note to 1L])
        assertEquals(1, f.writes)
    }

    @Test fun changedCurrentMembershipRejectsUndo() = runBlocking {
        val f = Fixture()
        val token = (f.coordinator.move(note, 1, "a", "b") as CollectionMoveResult.Moved).token
        f.owners[note to 1L] = "c"
        assertFalse(f.coordinator.undo(token))
        assertEquals("c", f.owners[note to 1L])
    }

    @Test fun noteAndTaskSameIdHaveIndependentTokens() = runBlocking {
        val f = Fixture()
        val n = (f.coordinator.move(note, 1, "a", "b") as CollectionMoveResult.Moved).token
        val t = (f.coordinator.move(task, 1, "a", "c") as CollectionMoveResult.Moved).token
        assertTrue(f.coordinator.undo(n))
        assertTrue(f.coordinator.undo(t))
        assertEquals("a", f.owners[note to 1L])
        assertEquals("a", f.owners[task to 1L])
    }

    @Test fun simultaneousMovesWithSameExpectedOwnerOnlyOneSucceeds() = runBlocking {
        val f = Fixture()
        val results = listOf(
            async { f.coordinator.move(task, 1, "a", "b") },
            async { f.coordinator.move(task, 1, "a", "c") }
        ).awaitAll()
        assertEquals(1, results.count { it is CollectionMoveResult.Moved })
        assertEquals(1, results.count { it == CollectionMoveResult.Rejected })
        assertEquals(1, f.writes)
    }

    @Test fun recreatedCoordinatorDoesNotAcceptOldToken() = runBlocking {
        val f = Fixture()
        val token = (f.coordinator.move(note, 1, "a", "b") as CollectionMoveResult.Moved).token
        val fresh = CollectionMoveCoordinator { _, _, _, _ -> error("must not write") }
        assertFalse(fresh.undo(token))
    }
}
