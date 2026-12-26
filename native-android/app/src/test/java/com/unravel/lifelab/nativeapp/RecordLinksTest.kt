package com.unravel.lifelab.nativeapp

import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class RecordLinksTest {
    @Test fun taggedEndpointKeysAreReversibleAndCanonical() {
        val scope = java.util.UUID(0, 42)
        val endpoints = listOf(RecordId.Note(1), RecordId.Task(1), RecordId.Space(scope),
            RecordId.File("001:Note/例:007"), RecordId.File("file:007")) +
            DomainRecordKind.entries.map { RecordId.Domain(it, scope, scope) }
        org.junit.Assert.assertEquals(endpoints, endpoints.map { parseRecordId(it.orderKey) })
        org.junit.Assert.assertEquals(endpoints.size, endpoints.map { it.orderKey }.toSet().size)
        listOf("note:001", "task:0", "file:", "domain:xyz", "note", "file").forEach {
            org.junit.Assert.assertThrows(IllegalArgumentException::class.java) { parseRecordId(it) }
        }
    }

    private val note = RecordId.Note(7L)
    private val task = RecordId.Task(7L)
    private val file = RecordId.File("7")
    private val space = UUID(0L, 1L)
    private val tx = RecordId.Domain(DomainRecordKind.FINANCE_TRANSACTION, space, UUID(0L, 7L))
    private val link1 = UUID(1L, 1L)
    private val link2 = UUID(1L, 2L)
    private val access: (RecordId) -> LinkAccess = { LinkAccess.LINKABLE }

    @Test fun originalEditorLinksAreStrictlyOppositeTypedRecordsEvenAtTheSameNumericId() {
        val endpoints = listOf(note, task, file, tx, RecordId.Space(space), RecordId.Note(9), RecordId.Task(9))
        for (source in endpoints) {
            for (target in endpoints) {
                val allowed = setOf(source::class, target::class) == setOf(RecordId.Note::class, RecordId.Task::class)
                assertEquals(allowed, source.acceptsEditorLink(target))
            }
        }
        assertEquals(note, Note(7, "Page", "").lifecycleRef().editorId())
        assertEquals(task, Task(7, "Item").lifecycleRef().editorId())
        val invalid = IllegalArgumentException::class.java
        assertThrows(invalid) { Note(title = "", body = "").lifecycleRef().editorId() }
        assertThrows(invalid) { Task(title = "").lifecycleRef().editorId() }
        assertThrows(invalid) { NoteFolder("7", "Folder").lifecycleRef().editorId() }
        assertThrows(invalid) { TaskList("7", "List").lifecycleRef().editorId() }
    }

    @Test fun rejectsUnassignedLocalIdsAndBlankFileIds() {
        for (id in listOf(0L, -1L, Long.MIN_VALUE)) {
            assertThrows(IllegalArgumentException::class.java) { RecordId.Note(id) }
            assertThrows(IllegalArgumentException::class.java) { RecordId.Task(id) }
        }
        for (id in listOf("", " \t\n")) {
            assertThrows(IllegalArgumentException::class.java) { RecordId.File(id) }
        }
    }

    @Test fun canonicalPairIsIndependentOfSelectionOrderAndUsesTypedIds() {
        val ids = listOf(
            note, task, file, tx, RecordId.Space(space),
            tx.copy(spaceId = UUID(0L, 2L)),
            tx.copy(kind = DomainRecordKind.METRIC_OBSERVATION),
            tx.copy(id = UUID(0L, 8L)), RecordId.Note(Long.MAX_VALUE),
            RecordId.File("07"), RecordId.File("A:b"), RecordId.File("a:b")
        )
        val keys = mutableSetOf<RecordLinkKey>()
        for ((i, a) in ids.withIndex()) {
            for (b in ids.drop(i + 1)) {
                val key = RecordLinkKey.of(a, b)
                assertEquals(key, RecordLinkKey.of(b, a))
                assertTrue(keys.add(key))
            }
        }
        assertEquals(ids.size * (ids.size - 1) / 2, keys.size)
    }

    @Test fun noSelfLinkEvenWhenInstancesDiffer() {
        assertThrows(IllegalArgumentException::class.java) {
            RecordLinks().link(note, RecordId.Note(7L), link1, access)
        }
        assertThrows(IllegalArgumentException::class.java) {
            RecordLinkKey.of(tx, tx.copy())
        }
    }

    @Test fun reverseRetryPreservesOriginalLinkAndResolvesTargetKindAtReadTime() {
        val empty = RecordLinks()
        val first = empty.link(note, task, link1, access)
        val retry = first.link(task, note, link2, access)
        assertTrue(empty.relatedTo(task, access).isEmpty())
        assertSame(first, retry)
        assertEquals(listOf(RelatedRecord(link1, task)), retry.relatedTo(note, access))
        assertEquals(listOf(RelatedRecord(link1, note)), retry.relatedTo(task, access))
        assertEquals(RelatedKind.RELATED_TASK, retry.relatedTo(note, access).single().relation)
        assertEquals(RelatedKind.RELATED_NOTE, retry.relatedTo(task, access).single().relation)
    }

    @Test fun oneFileCanBeLinkedFromSeveralSpacesWithoutConflatingDomainIds() {
        val tx2 = tx.copy(spaceId = UUID(0L, 2L))
        val links = RecordLinks().link(file, tx, link1, access).link(tx2, file, link2, access)
        assertEquals(setOf(tx, tx2), links.relatedTo(file, access).map { it.target }.toSet())
        assertEquals(RelatedKind.RELATED_RECORD, links.relatedTo(file, access).first().relation)
        assertEquals(RelatedKind.RELATED_FILE, links.relatedTo(tx, access).single().relation)
        val remaining = links.unlink(tx, file, link1, access)
        assertTrue(remaining.relatedTo(tx, access).isEmpty())
        assertEquals(listOf(RelatedRecord(link2, tx2)), remaining.relatedTo(file, access))
        assertEquals(2, links.relatedTo(file, access).size)
        assertSame(remaining, remaining.unlink(file, tx, link1, access))
    }

    @Test fun unavailableDeniedOrReadOnlyAtEitherEndpointBlocksMutation() {
        val existing = RecordLinks().link(note, task, link1, access)
        for (blocked in listOf(note, task)) {
            for (state in listOf(LinkAccess.UNAVAILABLE, LinkAccess.DENIED, LinkAccess.READ_ONLY)) {
                val now: (RecordId) -> LinkAccess = { if (it == blocked) state else LinkAccess.LINKABLE }
                assertThrows(SecurityException::class.java) {
                    RecordLinks().link(note, task, link1, now)
                }
                assertThrows(SecurityException::class.java) {
                    existing.link(task, note, link2, now)
                }
                assertThrows(SecurityException::class.java) {
                    existing.unlink(note, task, link1, now)
                }
            }
        }
        assertEquals(listOf(RelatedRecord(link1, task)), existing.relatedTo(note, access))
    }

    @Test fun readsRecheckBothEndsAndNeverExposeUnavailableOrDeniedIds() {
        val links = RecordLinks().link(note, task, link1, access).link(note, file, link2, access)
        for (hidden in listOf(LinkAccess.DENIED, LinkAccess.UNAVAILABLE)) {
            val now: (RecordId) -> LinkAccess = { if (it == task) hidden else LinkAccess.READ_ONLY }
            assertTrue(links.relatedTo(task, now).isEmpty())
            assertEquals(listOf(RelatedRecord(link2, file)), links.relatedTo(note, now))
        }
        assertEquals(2, links.relatedTo(note, access).size)
    }

    @Test fun staleUnlinkCannotRemoveReplacementAndIdsCannotBeRecycled() {
        val first = RecordLinks().link(note, task, link1, access)
        assertThrows(IllegalArgumentException::class.java) { first.link(note, file, link1, access) }
        val cleared = first.unlink(task, note, link1, access)
        assertThrows(IllegalArgumentException::class.java) { cleared.link(note, task, link1, access) }
        val replacement = cleared.link(note, task, link2, access)
        assertThrows(IllegalStateException::class.java) {
            replacement.unlink(task, note, link1, access)
        }
        assertNotEquals(first.relatedTo(task, access), replacement.relatedTo(task, access))
        assertEquals(listOf(RelatedRecord(link2, note)), replacement.relatedTo(task, access))
    }

    @Test fun olderIdCannotReturnAfterMultipleDetachments() {
        val detached = RecordLinks().link(note, task, link1, access)
            .unlink(note, task, link1, access)
            .link(task, note, link2, access)
            .unlink(task, note, link2, access)
        assertThrows(IllegalArgumentException::class.java) { detached.link(note, task, link1, access) }
        assertThrows(IllegalArgumentException::class.java) { detached.link(task, file, link1, access) }
    }
}
