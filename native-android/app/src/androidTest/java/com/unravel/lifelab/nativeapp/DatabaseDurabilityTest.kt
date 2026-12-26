package com.unravel.lifelab.nativeapp

import androidx.room.withTransaction
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class DatabaseDurabilityTest {
    @Test fun productionWriterSynchronizesEachCommitAcrossReopens() = runBlocking<Unit> {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "synthetic-durability-" + UUID.randomUUID() + ".db"
        try {
            repeat(2) { pass ->
                val db = LifeDatabase.openFile(context, name)
                try {
                    db.withTransaction {
                        val writer = db.openHelper.writableDatabase
                        assertTrue(writer.inTransaction())
                        writer.query("PRAGMA synchronous").use { cursor ->
                            assertTrue(cursor.moveToFirst())
                            assertEquals(3, cursor.getInt(0))
                        }
                        if (pass == 0) db.noteDao().insert(Note(title = "Committed", body = "Stored"))
                        writer.query("SELECT title,body FROM notes").use { cursor ->
                            assertTrue(cursor.moveToFirst())
                            assertEquals("Committed", cursor.getString(0))
                            assertEquals("Stored", cursor.getString(1))
                        }
                    }
                } finally {
                    db.close()
                }
            }
        } finally {
            context.deleteDatabase(name)
        }
    }
}
