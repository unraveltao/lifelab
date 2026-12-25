package com.unravel.lifelab.nativeapp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NoteFolderTreeTest {

    private fun ids(rows: List<NoteFolderTreeRow>): List<String> = rows.map { it.id }

    private fun normalFolders(): List<NoteFolder> = listOf(
        NoteFolder("a", "A"),
        NoteFolder("b", "B", "a"),
        NoteFolder("c", "C", "b"),
        NoteFolder("d", "D", "a"),
        NoteFolder("e", "E"),
    )

    @Test
    fun normalTreeKeepsOrderDepthAndPaths() {
        val tree = NoteFolderTree.build(normalFolders())

        assertEquals(listOf("a", "b", "c", "d", "e"), ids(tree.allRows))
        assertEquals(listOf(0, 1, 2, 1, 0), tree.allRows.map { it.depth })
        assertEquals(listOf(null, "a", "b", "a", null), tree.allRows.map { it.parentId })
        assertEquals(listOf(true, true, false, false, false), tree.allRows.map { it.hasChildren })
        assertTrue(tree.allRows.none { it.fallback })
        assertEquals(
            listOf("A", "A / B", "A / B / C", "A / D", "E"),
            tree.allRows.map { it.displayPath },
        )
    }

    @Test
    fun collapsedShowsRootsAndExpandedRevealsChildren() {
        val tree = NoteFolderTree.build(normalFolders())

        assertEquals(listOf("a", "e"), ids(tree.visibleRows(emptySet())))
        assertEquals(listOf("a", "b", "d", "e"), ids(tree.visibleRows(setOf("a"))))
        assertEquals(listOf("a", "b", "c", "d", "e"), ids(tree.visibleRows(setOf("a", "b"))))
        assertEquals(tree.allRows, tree.visibleRows(tree.fullyExpandedIds))

        // Expanding a leaf or a hidden descendant reveals nothing; unknown ids are ignored.
        assertEquals(listOf("a", "e"), ids(tree.visibleRows(setOf("c", "d"))))
        assertEquals(listOf("a", "e"), ids(tree.visibleRows(listOf("zzz", "c"))))
        assertEquals(ids(tree.visibleRows(setOf("a"))), ids(tree.visibleRows(listOf("a", "a", "zzz"))))
    }

    @Test
    fun initialExpandedIdsRevealsCurrentAncestorsWithoutPhantomRows() {
        val tree = NoteFolderTree.build(normalFolders())

        assertEquals(setOf("a", "b"), tree.initialExpandedIds("c"))
        assertEquals(setOf("a"), tree.initialExpandedIds("b"))
        assertEquals(emptySet<String>(), tree.initialExpandedIds("a"))
        assertEquals(
            listOf("a", "b", "c", "d", "e"),
            ids(tree.visibleRows(tree.initialExpandedIds("c"))),
        )

        // Current folder no longer exists: nothing expanded, no phantom row.
        assertEquals(emptySet<String>(), tree.initialExpandedIds("missing"))
        assertEquals(emptySet<String>(), tree.initialExpandedIds(null))
        assertEquals(listOf("a", "e"), ids(tree.visibleRows(tree.initialExpandedIds("missing"))))
        assertNull(tree.rowFor("missing"))
        assertEquals("c", tree.rowFor("c")?.id)
        assertTrue(tree.allRows.none { it.id == "missing" })
    }

    @Test
    fun emptyInputProducesNoRows() {
        val tree = NoteFolderTree.build(emptyList())

        assertTrue(tree.allRows.isEmpty())
        assertTrue(tree.visibleRows(setOf("x")).isEmpty())
        assertEquals(emptySet<String>(), tree.initialExpandedIds("x"))
        assertTrue(tree.fullyExpandedIds.isEmpty())
    }

    @Test
    fun duplicateLabelsKeepDistinctIdsAndPaths() {
        val tree = NoteFolderTree.build(
            listOf(
                NoteFolder("1", "Same"),
                NoteFolder("2", "Same"),
                NoteFolder("3", "Same", "1"),
                NoteFolder("4", "Same", "2"),
                NoteFolder("5", "Same", "3"),
            )
        )

        assertEquals(listOf("1", "3", "5", "2", "4"), ids(tree.allRows))
        val paths = tree.allRows.map { it.displayPath }
        assertEquals(paths.size, paths.toSet().size)
        assertTrue(paths.all { it.contains("Same") })
        assertTrue(tree.rowFor("1")!!.displayPath.contains("1"))
        assertTrue(tree.rowFor("2")!!.displayPath.contains("2"))
        assertEquals("Same / Same / Same", tree.rowFor("5")!!.displayPath)
        assertEquals(listOf(0, 1, 2, 0, 1), tree.allRows.map { it.depth })
    }

    @Test
    fun blankLabelsAreNotSkipped() {
        val tree = NoteFolderTree.build(
            listOf(
                NoteFolder("b1", ""),
                NoteFolder("b2", "   ", "b1"),
                NoteFolder("b3", "\t", "b2"),
            )
        )

        assertEquals(listOf("b1", "b2", "b3"), ids(tree.allRows))
        assertEquals(listOf(0, 1, 2), tree.allRows.map { it.depth })
        assertEquals(listOf(true, true, false), tree.allRows.map { it.hasChildren })
    }

    @Test
    fun orphanBecomesFallbackRootAndDuplicateIdIsIgnored() {
        val folders = listOf(
            NoteFolder("x", "X", "missing"),
            NoteFolder("y", "Y", "x"),
            NoteFolder("z", "Z", "missing"),
            NoteFolder("x", "X again", "y"),
        )
        val snapshot = folders.toList()
        val tree = NoteFolderTree.build(folders)

        assertEquals(snapshot, folders)
        assertEquals(listOf("x", "y", "z"), ids(tree.allRows))

        val x = tree.rowFor("x")!!
        assertEquals("X", x.label)
        assertNull(x.parentId)
        assertEquals(0, x.depth)
        assertTrue(x.fallback)
        assertTrue(x.hasChildren)

        val y = tree.rowFor("y")!!
        assertEquals("x", y.parentId)
        assertEquals(1, y.depth)
        assertTrue(y.fallback)
        assertEquals("X / Y", y.displayPath)

        val z = tree.rowFor("z")!!
        assertNull(z.parentId)
        assertEquals(0, z.depth)
        assertTrue(z.fallback)
        assertFalse(z.hasChildren)

        // Orphan descendants stay expandable and selectable.
        assertEquals(listOf("x", "y", "z"), ids(tree.visibleRows(setOf("x"))))
        assertEquals(listOf("x", "z"), ids(tree.visibleRows(emptySet())))
    }

    @Test
    fun selfCycleIsShownOnceAsFallbackRoot() {
        val tree = NoteFolderTree.build(
            listOf(
                NoteFolder("s", "S", "s"),
                NoteFolder("t", "T", "s"),
                NoteFolder("u", "U", "t"),
            )
        )

        assertEquals(listOf("s", "t", "u"), ids(tree.allRows))
        assertEquals(listOf(0, 1, 2), tree.allRows.map { it.depth })
        assertEquals(listOf(null, "s", "t"), tree.allRows.map { it.parentId })
        assertTrue(tree.allRows.all { it.fallback })
        assertEquals(listOf("S", "S / T", "S / T / U"), tree.allRows.map { it.displayPath })
        assertEquals(tree.allRows, tree.visibleRows(setOf("s", "t")))
        assertEquals(setOf("s", "t"), tree.initialExpandedIds("u"))
    }

    @Test
    fun twoNodeCycleWithDescendantsKeepsEveryFolder() {
        val tree = NoteFolderTree.build(
            listOf(
                NoteFolder("root", "Root"),
                NoteFolder("a", "A", "b"),
                NoteFolder("b", "B", "a"),
                NoteFolder("c", "C", "b"),
                NoteFolder("d", "D", "c"),
            )
        )

        assertEquals(listOf("root", "a", "b", "c", "d"), ids(tree.allRows))
        assertEquals(listOf(0, 0, 1, 2, 3), tree.allRows.map { it.depth })
        assertEquals(listOf(null, null, "a", "b", "c"), tree.allRows.map { it.parentId })
        assertEquals(listOf(false, true, true, true, false), tree.allRows.map { it.hasChildren })
        assertEquals(listOf(false, true, true, true, true), tree.allRows.map { it.fallback })
        assertEquals(
            listOf("Root", "A", "A / B", "A / B / C", "A / B / C / D"),
            tree.allRows.map { it.displayPath },
        )

        assertEquals(listOf("root", "a"), ids(tree.visibleRows(emptySet())))
        assertEquals(listOf("root", "a", "b"), ids(tree.visibleRows(setOf("a"))))
        assertEquals(tree.allRows, tree.visibleRows(setOf("a", "b", "c")))
        assertEquals(setOf("a", "b", "c"), tree.initialExpandedIds("d"))
    }

    @Test
    fun fullProjectionCoversEveryIdExactlyOnce() {
        val folders = listOf(
            NoteFolder("r1", "Root"),
            NoteFolder("r2", "Root"),
            NoteFolder("k1", "Kid", "r1"),
            NoteFolder("k2", "Kid", "r2"),
            NoteFolder("o1", "Orphan", "gone"),
            NoteFolder("o2", "OrphanChild", "o1"),
            NoteFolder("s1", "Self", "s1"),
            NoteFolder("c1", "Cyc", "c2"),
            NoteFolder("c2", "Cyc2", "c1"),
            NoteFolder("c3", "CycChild", "c2"),
            NoteFolder("r1", "Root duplicate id", "r2"),
        )
        val snapshot = folders.toList()
        val tree = NoteFolderTree.build(folders)

        val expected = listOf("r1", "k1", "r2", "k2", "o1", "o2", "s1", "c1", "c2", "c3")
        assertEquals(snapshot, folders)
        assertEquals(expected, ids(tree.allRows))
        assertEquals(expected.size, tree.allRows.map { it.id }.toSet().size)
        assertEquals(expected.toSet(), tree.allRows.map { it.id }.toSet())
        assertEquals(tree.allRows, tree.visibleRows(tree.fullyExpandedIds))

        val allIds = expected.toSet()
        assertTrue(tree.allRows.all { it.parentId == null || allIds.contains(it.parentId) })
        val paths = tree.allRows.map { it.displayPath }
        assertEquals(paths.size, paths.toSet().size)
    }

    @Test
    fun fallbackIsDisplayOnlyAndDoesNotChangeStoredFolders() {
        val folders = listOf(
            NoteFolder("o", "Orphan", "gone"),
            NoteFolder("p", "Child", "o"),
        )
        val before = folders.map { it.copy() }
        val tree = NoteFolderTree.build(folders)

        assertEquals(before, folders)
        assertEquals("gone", folders[0].parentId)

        val orphan = tree.rowFor("o")!!
        assertNull(orphan.parentId)
        assertTrue(orphan.fallback)
        assertEquals("Orphan", orphan.displayPath)
        assertEquals("Orphan / Child", tree.rowFor("p")!!.displayPath)
        assertTrue(tree.rowFor("p")!!.fallback)
    }

    @Test
    fun thousandLevelsDoNotOverflowTheStack() {
        val folders = (0 until 1000).map { i ->
            NoteFolder(id = "f$i", name = "F$i", parentId = if (i == 0) null else "f${i - 1}")
        }
        val tree = NoteFolderTree.build(folders)

        assertEquals(1000, tree.allRows.size)
        val last = tree.rowFor("f999")!!
        assertEquals(999, last.depth)
        assertEquals("f998", last.parentId)
        assertEquals(999, tree.initialExpandedIds("f999").size)
        assertEquals(1000, tree.visibleRows(tree.initialExpandedIds("f999")).size)
        assertEquals(1000, tree.visibleRows(tree.fullyExpandedIds).size)
        assertEquals(1000, tree.allRows.map { it.id }.toSet().size)
    }

    @Test
    fun descendantSortedBeforeCycleStaysUnderItsParent() {
        val tree = NoteFolderTree.build(listOf(
            NoteFolder("child", "A child", "b"),
            NoteFolder("a", "B cycle", "b"),
            NoteFolder("b", "C cycle", "a"),
        ))
        assertEquals(listOf("b", "child", "a"), ids(tree.allRows))
        assertEquals("b", tree.rowFor("child")!!.parentId)
        assertEquals(setOf("b"), tree.initialExpandedIds("child"))
        assertEquals(tree.allRows, tree.visibleRows(tree.fullyExpandedIds))
    }

    @Test
    fun literalSuffixCollisionsStillHaveUniqueDisplayPaths() {
        val tree = NoteFolderTree.build(listOf(
            NoteFolder("a", "Same"),
            NoteFolder("b", "Same"),
            NoteFolder("c", "Same [a]"),
            NoteFolder("d", "Same [a] [c:1]"),
        ))
        val paths = tree.allRows.map { it.displayPath }
        assertEquals(4, paths.toSet().size)
        assertEquals(listOf("a", "b", "c", "d"), ids(tree.allRows))
    }
}
