package com.unravel.lifelab.nativeapp

import org.junit.Assert.*
import org.junit.Test

class LifecycleMembershipTest {
    @Test fun deepSubtreeUsesOnlyStoredLinksAndIgnoresUnrelatedCycles() {
        val chain = List(5_000) { index ->
            NoteFolder(index.toString(), "Duplicate", if (index == 0) null else (index - 1).toString())
        }
        val malformed = listOf(NoteFolder("x", "X", "y"), NoteFolder("y", "Y", "x"))
        val folders = chain.reversed() + malformed
        assertEquals(chain.drop(1), parentFirstFolders(folders, "1"))
        assertThrows(LifecycleConflict::class.java) { parentFirstFolders(folders, "x") }
        assertThrows(LifecycleConflict::class.java) { parentFirstFolders(folders) }
    }

    @Test fun importOrderChecksReachabilityAndDuplicates() {
        val root = NoteFolder("r", "Root")
        val child = NoteFolder("c", "Child", "r")
        val nested = NoteFolder("n", "Nested", "c")
        assertEquals(listOf(root, child, nested), parentFirstFolders(listOf(nested, child, root)))
        assertThrows(LifecycleConflict::class.java) { parentFirstFolders(listOf(child)) }
        assertThrows(LifecycleConflict::class.java) { parentFirstFolders(listOf(root, child, child)) }
        assertThrows(LifecycleConflict::class.java) { parentFirstFolders(listOf(root), "absent") }
    }

    @Test fun previewCountsDistinguishStableKeysAndExcludePriorTrash() {
        val root = NoteFolder("1", "Root").lifecycleRef()
        val note = Note(1, "Note", "Body", folderId = "1", lifecycle = "archived").lifecycleRef()
        val old = Note(2, "Other", "", folderId = "1", lifecycle = "trash", trashedAt = 1, trashOrigin = "active")
        val rows = listOf(root, note, old.lifecycleRef()).associate { it.key to it.position }
        val preview = TrashPreview(root, rows, emptyList())
        assertEquals(1, preview.affectedCollections)
        assertEquals(1, preview.affectedRecords)
        assertEquals(1, preview.previouslyArchived)
        assertEquals(1, preview.alreadyTrashed)
        assertNotEquals(note.key, Task(1, "Task").lifecycleRef().key)
    }
}
