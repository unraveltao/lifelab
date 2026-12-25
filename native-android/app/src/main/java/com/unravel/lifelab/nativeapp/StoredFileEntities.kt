package com.unravel.lifelab.nativeapp

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Entity(
    tableName = "stored_files",
    indices = [Index("sha256")]
)
data class StoredFile(
    @PrimaryKey val id: String,
    val displayName: String,
    val mimeType: String,
    val byteCount: Long,
    val sha256: String,
    val chunkCount: Int,
    val importedAt: Long
)

@Entity(
    tableName = "stored_file_chunks",
    primaryKeys = ["fileId", "chunkIndex"],
    foreignKeys = [
        ForeignKey(
            entity = StoredFile::class,
            parentColumns = ["id"],
            childColumns = ["fileId"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class StoredFileChunk(
    val fileId: String,
    val chunkIndex: Int,
    val bytes: ByteArray
)

@Dao
interface StoredFileDao {
    @Query("SELECT * FROM stored_files ORDER BY importedAt DESC, id")
    fun observeAll(): Flow<List<StoredFile>>

    @Query("SELECT * FROM stored_files WHERE id = :id LIMIT 1")
    suspend fun getFile(id: String): StoredFile?

    @Query("SELECT * FROM stored_file_chunks WHERE fileId = :fileId ORDER BY chunkIndex")
    suspend fun getChunks(fileId: String): List<StoredFileChunk>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertFile(file: StoredFile)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertChunks(chunks: List<StoredFileChunk>)
}
