package com.unravel.lifelab.nativeapp

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query

@Entity(tableName = "legacy_imports")
data class LegacyImport(
    @PrimaryKey val sha256: String,
    val sourceVersion: Int,
    val byteCount: Long,
    val chunkCount: Int,
    val importedAt: Long
)

@Entity(
    tableName = "legacy_import_chunks",
    primaryKeys = ["importSha", "chunkIndex"],
    foreignKeys = [
        ForeignKey(
            entity = LegacyImport::class,
            parentColumns = ["sha256"],
            childColumns = ["importSha"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class LegacyImportChunk(
    val importSha: String,
    val chunkIndex: Int,
    val bytes: ByteArray
)

@Entity(
    tableName = "legacy_id_map",
    primaryKeys = ["importSha", "kind", "parentLegacyId", "legacyId"],
    foreignKeys = [
        ForeignKey(
            entity = LegacyImport::class,
            parentColumns = ["sha256"],
            childColumns = ["importSha"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class LegacyIdMap(
    val importSha: String,
    val kind: String,
    val parentLegacyId: String,
    val legacyId: String,
    val nativeId: String?
)

@Dao
interface LegacyArchiveDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertImport(entry: LegacyImport)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertChunks(chunks: List<LegacyImportChunk>)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertMappings(mappings: List<LegacyIdMap>)

    @Query("SELECT * FROM legacy_imports WHERE sha256 = :sha")
    suspend fun getImport(sha: String): LegacyImport?

    @Query("SELECT * FROM legacy_imports ORDER BY importedAt DESC LIMIT 1")
    suspend fun getLatestImport(): LegacyImport?

    @Query("SELECT COUNT(*) FROM legacy_imports")
    suspend fun countImports(): Int

    @Query("SELECT * FROM legacy_import_chunks WHERE importSha = :sha ORDER BY chunkIndex ASC")
    suspend fun getChunks(sha: String): List<LegacyImportChunk>

    @Query("SELECT * FROM legacy_id_map WHERE importSha = :sha ORDER BY kind ASC, parentLegacyId ASC, legacyId ASC")
    suspend fun getMappings(sha: String): List<LegacyIdMap>

    @Query(
        "SELECT " +
            "(SELECT COUNT(*) FROM notes) + " +
            "(SELECT COUNT(*) FROM tasks) + " +
            "(SELECT COUNT(*) FROM subtasks) + " +
            "(SELECT COUNT(*) FROM note_folders) + " +
            "(SELECT COUNT(*) FROM task_lists) + " +
            "(SELECT COUNT(*) FROM stored_files) + " +
            "(SELECT COUNT(*) FROM finance_accounts) + " +
            "(SELECT COUNT(*) FROM finance_categories) + " +
            "(SELECT COUNT(*) FROM finance_batches) + " +
            "(SELECT COUNT(*) FROM finance_targets) + " +
            "(SELECT COUNT(*) FROM finance_revisions) + " +
            "(SELECT COUNT(*) FROM record_edges) + " +
            "(SELECT COUNT(*) FROM metric_versions) + " +
            "(SELECT COUNT(*) FROM metric_display) + " +
            "(SELECT COUNT(*) FROM metric_readings) + " +
            "(SELECT COUNT(*) FROM personal_batches) + " +
            "(SELECT COUNT(*) FROM personal_targets) + " +
            "(SELECT COUNT(*) FROM personal_revisions)"
    )
    suspend fun nativeRecordCount(): Long

    @Query("SELECT EXISTS(SELECT 1 FROM lifecycle_events)")
    suspend fun hasLifecycleHistory(): Boolean
}
