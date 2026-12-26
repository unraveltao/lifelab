package com.unravel.lifelab.nativeapp

import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import java.time.LocalDate
import java.util.UUID

@Entity(
    tableName = "lab_experiments",
    primaryKeys = ["spaceId", "id", "revision"],
    indices = [
        Index(value = ["spaceId", "updatedAt"]),
        Index(value = ["spaceId", "metricId", "metricVersion"]),
        Index(value = ["noteId"]),
    ],
    foreignKeys = [
        ForeignKey(
            entity = MetricVersion::class,
            parentColumns = ["spaceId", "id", "version"],
            childColumns = ["spaceId", "metricId", "metricVersion"],
        ),
    ],
)
internal data class LabExperimentRow(
    val spaceId: UUID,
    val id: UUID,
    val revision: Long,
    val question: String?,
    val designKind: String,
    val conditionAId: UUID,
    val conditionAName: String,
    val conditionBId: UUID?,
    val conditionBName: String?,
    val metricId: UUID,
    val metricVersion: Int,
    val status: String,
    val finishedOn: Long?,
    val noteId: Long?,
    val finishRequestId: UUID?,
    val createdAt: Long,
    val updatedAt: Long,
)

@Entity(
    tableName = "lab_sessions",
    primaryKeys = ["spaceId", "id", "revision"],
    indices = [
        Index(value = ["spaceId", "experimentId"]),
        Index(value = ["spaceId", "snapshotMetricId", "snapshotVersion"]),
    ],
    foreignKeys = [
        ForeignKey(
            entity = MetricVersion::class,
            parentColumns = ["spaceId", "id", "version"],
            childColumns = ["spaceId", "snapshotMetricId", "snapshotVersion"],
        ),
    ],
)
internal data class LabSessionRow(
    val spaceId: UUID,
    val id: UUID,
    val experimentId: UUID,
    val revision: Long,
    val observedOn: LocalDate,
    val conditionId: UUID?,
    val source: String,
    val notes: String?,
    val snapshotMetricId: UUID,
    val snapshotVersion: Int,
    val observationId: UUID?,
    val valueText: String?,
)

@Dao
internal interface LabDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertExperiment(row: LabExperimentRow): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertSession(row: LabSessionRow): Long

    @Query("SELECT * FROM lab_experiments WHERE spaceId=:space AND id=:id ORDER BY revision DESC LIMIT 1")
    suspend fun latestExperiment(space: UUID, id: UUID): LabExperimentRow?

    @Query("SELECT e.* FROM lab_experiments e WHERE e.spaceId=:space AND e.revision=(SELECT MAX(v.revision) FROM lab_experiments v WHERE v.spaceId=e.spaceId AND v.id=e.id) ORDER BY e.updatedAt DESC, e.id")
    suspend fun experiments(space: UUID): List<LabExperimentRow>

    @Query("SELECT * FROM lab_sessions WHERE spaceId=:space AND id=:id ORDER BY revision DESC LIMIT 1")
    suspend fun latestSession(space: UUID, id: UUID): LabSessionRow?

    @Query("SELECT * FROM lab_sessions WHERE spaceId=:space AND experimentId=:experiment ORDER BY observedOn, id, revision")
    suspend fun sessions(space: UUID, experiment: UUID): List<LabSessionRow>
}

internal object LabMigration11To12 : Migration(11, 12) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `lab_experiments` (" +
                "`spaceId` TEXT NOT NULL, `id` TEXT NOT NULL, `revision` INTEGER NOT NULL, " +
                "`question` TEXT, `designKind` TEXT NOT NULL, `conditionAId` TEXT NOT NULL, " +
                "`conditionAName` TEXT NOT NULL, `conditionBId` TEXT, `conditionBName` TEXT, " +
                "`metricId` TEXT NOT NULL, `metricVersion` INTEGER NOT NULL, `status` TEXT NOT NULL, " +
                "`finishedOn` INTEGER, `noteId` INTEGER, `finishRequestId` TEXT, " +
                "`createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, " +
                "PRIMARY KEY(`spaceId`, `id`, `revision`), " +
                "FOREIGN KEY(`spaceId`, `metricId`, `metricVersion`) REFERENCES `metric_versions`(`spaceId`, `id`, `version`) ON UPDATE NO ACTION ON DELETE NO ACTION)"
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_lab_experiments_spaceId_updatedAt` ON `lab_experiments` (`spaceId`, `updatedAt`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_lab_experiments_spaceId_metricId_metricVersion` ON `lab_experiments` (`spaceId`, `metricId`, `metricVersion`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_lab_experiments_noteId` ON `lab_experiments` (`noteId`)")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `lab_sessions` (" +
                "`spaceId` TEXT NOT NULL, `id` TEXT NOT NULL, `experimentId` TEXT NOT NULL, " +
                "`revision` INTEGER NOT NULL, `observedOn` INTEGER NOT NULL, `conditionId` TEXT, " +
                "`source` TEXT NOT NULL, `notes` TEXT, `snapshotMetricId` TEXT NOT NULL, " +
                "`snapshotVersion` INTEGER NOT NULL, `observationId` TEXT, `valueText` TEXT, " +
                "PRIMARY KEY(`spaceId`, `id`, `revision`), " +
                "FOREIGN KEY(`spaceId`, `snapshotMetricId`, `snapshotVersion`) REFERENCES `metric_versions`(`spaceId`, `id`, `version`) ON UPDATE NO ACTION ON DELETE NO ACTION)"
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_lab_sessions_spaceId_experimentId` ON `lab_sessions` (`spaceId`, `experimentId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_lab_sessions_spaceId_snapshotMetricId_snapshotVersion` ON `lab_sessions` (`spaceId`, `snapshotMetricId`, `snapshotVersion`)")
    }
}
