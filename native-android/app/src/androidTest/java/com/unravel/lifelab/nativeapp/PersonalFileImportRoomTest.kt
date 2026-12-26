package com.unravel.lifelab.nativeapp

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class PersonalFileImportRoomTest {
    @Test fun draftDependencySelectionReceiptAndUndoUseTheActualPersonalMapper() = runBlocking<Unit> {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, LifeDatabase::class.java).build()
        try {
            val space = PersonalSpace.HEALTH
            val repo = PersonalRepository(db, space)
            val file = """
                Type,Source ID,Parent ID,Text,Value
                SYMPTOM_UPDATE,follow,first,Eased in the afternoon,
                SYMPTOM_EPISODE,first,,Mild headache,
                METRIC,reading,,,72
            """.trimIndent().toByteArray()
            val table = ReviewFiles.parse(file, ImportReview.Source.CSV).single()
            val rows = table.mappedPersonalRows(table.headers.map(PersonalColumn::match))
            val mapped = PersonalFileMapper(space, table.source, ReviewDate.ISO, false, emptyList()).prepare(rows)
            val session = ImportReview.Session(UUID.randomUUID(), space.id, space.name, table.source, "test", table.digest)
            val preview = repo.review(session, mapped.drafts)
            assertNotNull(preview.rows.last().error)
            assertNull(repo.commit(preview, setOf("1", "2"), false))
            assertTrue(repo.snapshot().isEmpty())
            try {
                repo.commit(preview, setOf("1"), true)
                fail("A dependent update alone cannot be committed")
            } catch (_: IllegalArgumentException) { }
            assertTrue(repo.snapshot().isEmpty())
            val receipt = checkNotNull(repo.commit(preview, setOf("1", "2"), true))
            val current = repo.snapshot().associateBy { it.entry.id }
            assertEquals(setOf(rows[0].id, rows[1].id), current.keys)
            assertEquals(rows[1].id, (current.getValue(rows[0].id).entry.detail as SymptomUpdate).episodeId)
            assertTrue(current.values.all { it.entry.observed == null })
            assertEquals(receipt, repo.commit(preview, setOf("1", "2"), true))
            assertTrue(repo.review(session.copy(id = UUID.randomUUID()), mapped.drafts).rows.all { it.error != null })
            assertNotNull(repo.undo(receipt).undoneAt)
            assertTrue(repo.snapshot().isEmpty())
            assertEquals(2, db.personalDao().originals(space.id).size)
            assertNotNull(repo.receipt(receipt.session.id)?.undoneAt)
        } finally {
            db.close()
        }
    }
}
