package com.unravel.lifelab.nativeapp

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import java.io.ByteArrayInputStream
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StoredFileRepositoryTest {
    @Test fun importedFileRoundTripsAndCountsAsExistingData() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, LifeDatabase::class.java).build()
        try {
            val repo = StoredFileRepository(db)
            val original = ByteArray(StoredFileCodec.CHUNK_BYTES + 7) { (it % 251).toByte() }
            val entry = ByteArrayInputStream(original).use { repo.importFile(it, "fixture.bin", "application/octet-stream", 1) }
            val (stored, actual) = repo.readVerified(entry.id)
            assertEquals(entry, stored)
            assertArrayEquals(original, actual)
            assertEquals(1L, db.legacyArchiveDao().nativeRecordCount())
        } finally {
            db.close()
        }
    }

    @Test fun missingOrCorruptFileCannotExport() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, LifeDatabase::class.java).build()
        try {
            val dao = db.storedFileDao()
            dao.insertFile(StoredFile("fixture", "bad.txt", "text/plain", 2, "invalid", 1, 1))
            dao.insertChunks(listOf(StoredFileChunk("fixture", 0, byteArrayOf(1, 2))))
            val repo = StoredFileRepository(db)
            var rejected = false
            try { repo.readVerified("fixture") } catch (_: IllegalArgumentException) { rejected = true }
            assertTrue(rejected)
            rejected = false
            try { repo.readVerified("missing") } catch (_: IllegalArgumentException) { rejected = true }
            assertTrue(rejected)
        } finally {
            db.close()
        }
    }
}
