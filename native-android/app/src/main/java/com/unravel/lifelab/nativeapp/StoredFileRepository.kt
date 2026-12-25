package com.unravel.lifelab.nativeapp

import androidx.room.withTransaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.InputStream

class StoredFileRepository(private val db: LifeDatabase) {
    private val dao = db.storedFileDao()

    fun observeAll() = dao.observeAll()

    // Caller owns the input stream. No path or URI is persisted.
    suspend fun importFile(
        input: InputStream,
        displayName: String,
        mimeType: String,
        importedAt: Long = System.currentTimeMillis(),
    ): StoredFile = withContext(Dispatchers.IO) {
        val prepared = StoredFileCodec.prepare(input, displayName, mimeType, importedAt) {
            ensureActive()
        }
        ensureActive()
        db.withTransaction {
            dao.insertFile(prepared.entry)
            if (prepared.chunks.isNotEmpty()) dao.insertChunks(prepared.chunks)
        }
        prepared.entry
    }

    // Consistent snapshot, then verify the entire content before any export.
    suspend fun readVerified(id: String): Pair<StoredFile, ByteArray> = withContext(Dispatchers.IO) {
        val (entry, chunks) = db.withTransaction {
            val entry = dao.getFile(id) ?: throw IllegalArgumentException("File unavailable")
            entry to dao.getChunks(id)
        }
        ensureActive()
        val bytes = StoredFileCodec.restore(entry, chunks)
        ensureActive()
        entry to bytes
    }
}
