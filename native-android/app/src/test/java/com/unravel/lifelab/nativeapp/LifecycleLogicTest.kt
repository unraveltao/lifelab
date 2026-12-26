package com.unravel.lifelab.nativeapp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LifecycleLogicTest {
    private fun snap(state: String, rev: Int = 0, at: Long? = null, origin: String? = null) =
        LifecycleSnapshot.validated(state, rev, at, origin)!!

    private fun apply(s: LifecycleSnapshot, a: LifecycleAction, now: Long? = null) =
        LifecycleLogic.apply(s, a, now)

    @Test
    fun validTransitionsFromActiveAndArchived() {
        val active = snap("active")
        val archived = apply(active, LifecycleAction.ARCHIVE)!!
        assertEquals("archived", archived.lifecycle)
        assertEquals(1, archived.lifecycleRevision)
        assertNull(archived.trashedAt)
        assertNull(archived.trashOrigin)

        val activeAgain = apply(archived, LifecycleAction.UNARCHIVE)!!
        assertEquals("active", activeAgain.lifecycle)
        assertEquals(2, activeAgain.lifecycleRevision)

        val trashed = apply(active, LifecycleAction.TRASH, 123L)!!
        assertEquals("trash", trashed.lifecycle)
        assertEquals("active", trashed.trashOrigin)
        assertEquals(123L, trashed.trashedAt)

        val restored = apply(trashed, LifecycleAction.RESTORE)!!
        assertEquals("active", restored.lifecycle)
        assertEquals(2, restored.lifecycleRevision)
        assertNull(restored.trashedAt)
        assertNull(restored.trashOrigin)
    }

    @Test
    fun restorePreservesArchive() {
        val archived = snap("archived", 4)
        val trashed = apply(archived, LifecycleAction.TRASH, 99L)!!
        assertEquals("trash", trashed.lifecycle)
        assertEquals("archived", trashed.trashOrigin)
        assertEquals(5, trashed.lifecycleRevision)

        val restored = apply(trashed, LifecycleAction.RESTORE)!!
        assertEquals("archived", restored.lifecycle)
        assertEquals(6, restored.lifecycleRevision)
        assertNull(restored.trashedAt)
        assertNull(restored.trashOrigin)
    }

    @Test
    fun invalidAndRepeatedActionsReturnNull() {
        val active = snap("active")
        val archived = snap("archived")
        val trash = snap("trash", 2, 10L, "archived")
        assertNull(apply(archived, LifecycleAction.ARCHIVE))
        assertNull(apply(active, LifecycleAction.UNARCHIVE))
        assertNull(apply(trash, LifecycleAction.ARCHIVE))
        assertNull(apply(trash, LifecycleAction.UNARCHIVE))
        assertNull(apply(trash, LifecycleAction.TRASH, 11L))
        assertNull(apply(active, LifecycleAction.RESTORE))
        assertNull(apply(archived, LifecycleAction.RESTORE))

        val trashed = apply(active, LifecycleAction.TRASH, 10L)!!
        assertNull(apply(trashed, LifecycleAction.TRASH, 11L))
        assertNull(apply(trashed, LifecycleAction.ARCHIVE))
        assertNull(apply(trashed, LifecycleAction.UNARCHIVE))
    }

    @Test
    fun corruptMetadataAndStateAreRejected() {
        assertNull(LifecycleSnapshot.validated("bogus", 0, null, null))
        assertNull(LifecycleSnapshot.validated("", 0, null, null))
        assertNull(LifecycleSnapshot.validated("active", -1, null, null))
        assertNull(LifecycleSnapshot.validated("active", 0, 1L, null))
        assertNull(LifecycleSnapshot.validated("active", 0, null, "active"))
        assertNull(LifecycleSnapshot.validated("archived", 0, 5L, "active"))
        assertNull(LifecycleSnapshot.validated("trash", 0, null, "active"))
        assertNull(LifecycleSnapshot.validated("trash", 0, 5L, null))
        assertNull(LifecycleSnapshot.validated("trash", 0, 5L, "trash"))
        assertNull(LifecycleSnapshot.validated("trash", 0, 5L, "bogus"))
        assertNull(apply(LifecycleSnapshot("active", 0, 5L, null), LifecycleAction.ARCHIVE))
        assertNull(apply(LifecycleSnapshot("trash", 0, 5L, "trash"), LifecycleAction.RESTORE))
    }

    @Test
    fun trashRequiresPositiveTimestamp() {
        val active = snap("active")
        val archived = snap("archived")
        assertNull(apply(active, LifecycleAction.TRASH))
        assertNull(apply(active, LifecycleAction.TRASH, 0L))
        assertNull(apply(active, LifecycleAction.TRASH, -1L))
        assertNull(apply(archived, LifecycleAction.TRASH, 0L))
        assertNull(apply(archived, LifecycleAction.TRASH, -50L))
        assertNull(LifecycleSnapshot.validated("trash", 0, 0L, "active"))
        assertNull(LifecycleSnapshot.validated("trash", 0, -5L, "archived"))
    }

    @Test
    fun revisionOverflowIsRejected() {
        val maxActive = snap("active", Int.MAX_VALUE)
        assertNull(apply(maxActive, LifecycleAction.ARCHIVE))
        assertNull(apply(maxActive, LifecycleAction.TRASH, 1L))

        val maxArchived = snap("archived", Int.MAX_VALUE)
        assertNull(apply(maxArchived, LifecycleAction.UNARCHIVE))
        assertNull(apply(maxArchived, LifecycleAction.TRASH, 1L))

        val maxTrash = snap("trash", Int.MAX_VALUE, 1L, "active")
        assertNull(apply(maxTrash, LifecycleAction.RESTORE))

        val near = snap("active", Int.MAX_VALUE - 1)
        assertEquals(Int.MAX_VALUE, apply(near, LifecycleAction.ARCHIVE)!!.lifecycleRevision)
    }
}
