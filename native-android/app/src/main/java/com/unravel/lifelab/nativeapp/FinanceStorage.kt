package com.unravel.lifelab.nativeapp

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.TypeConverter
import java.time.LocalDate
import java.util.UUID

/** Calendar days have no time zone. Audit times are separate Unix milliseconds. */
internal class LedgerTypes {
    @TypeConverter fun uuid(value: String?): UUID? = value?.let { UUID.fromString(it) }
    @TypeConverter fun text(value: UUID?): String? = value?.toString()
    @TypeConverter fun date(value: Long): LocalDate = LocalDate.ofEpochDay(value)
    @TypeConverter fun day(value: LocalDate): Long = value.toEpochDay()
}

@Entity(tableName = "finance_accounts", primaryKeys = ["spaceId", "id"])
internal data class FinanceAccountRow(@Embedded val account: FinanceLedger.Account)

@Entity(tableName = "finance_categories", primaryKeys = ["spaceId", "id"])
internal data class FinanceCategoryRow(@Embedded val category: FinanceLedger.Category)

@Entity(tableName = "finance_batches", primaryKeys = ["spaceId", "id"])
internal data class FinanceBatch(
    @Embedded val session: ImportReview.Session,
    val itemCount: Int,
    val committedAt: Long,
    val undoneAt: Long? = null,
)

/** One immutable identity per selected row, including after void or Undo. */
@Entity(
    tableName = "finance_targets", primaryKeys = ["spaceId", "id"],
    indices = [
        Index(value = ["spaceId", "batchId", "rowKey"], unique = true),
        Index(value = ["spaceId", "namespace", "externalId"], unique = true),
    ],
    foreignKeys = [
        ForeignKey(entity = FinanceBatch::class, parentColumns = ["spaceId", "id"], childColumns = ["spaceId", "batchId"]),
    ],
)
internal data class FinanceTarget(
    val spaceId: UUID,
    val id: UUID,
    val batchId: UUID,
    val rowKey: String,
    val namespace: String,
    val externalId: String?,
    val allowRepeat: Boolean,
)

// Revision 1 is the receipt's immutable payload. A transfer has one row per revision.
@Entity(
    tableName = "finance_revisions", primaryKeys = ["spaceId", "id", "revision"],
    indices = [
        Index(value = ["spaceId", "accountId"]), Index(value = ["spaceId", "categoryId"]), Index(value = ["spaceId", "destinationId"]),
    ],
    foreignKeys = [
        ForeignKey(entity = FinanceTarget::class, parentColumns = ["spaceId", "id"], childColumns = ["spaceId", "id"]),
        ForeignKey(entity = FinanceAccountRow::class, parentColumns = ["spaceId", "id"], childColumns = ["spaceId", "accountId"]),
        ForeignKey(entity = FinanceAccountRow::class, parentColumns = ["spaceId", "id"], childColumns = ["spaceId", "destinationId"]),
        ForeignKey(entity = FinanceCategoryRow::class, parentColumns = ["spaceId", "id"], childColumns = ["spaceId", "categoryId"]),
    ],
)
internal data class FinanceRevision(
    @Embedded val entry: FinanceLedger.Entry,
    val memo: String?,
    val revision: Long,
    val voided: Boolean,
    val changedAt: Long,
)

@Entity(
    tableName = "record_edges",
    indices = [
        Index(value = ["spaceId", "firstKey", "secondKey", "live"], unique = true),
        Index(value = ["spaceId", "secondKey"]),
        Index(value = ["spaceId", "transactionId"]),
    ],
    foreignKeys = [
        ForeignKey(entity = FinanceTarget::class, parentColumns = ["spaceId", "id"], childColumns = ["spaceId", "transactionId"]),
    ],
)
internal data class RecordEdge(
    @PrimaryKey val id: UUID,
    val spaceId: UUID,
    val transactionId: UUID?, // Optional foreign key for ledger-dependent Undo.
    val firstKey: String,
    val secondKey: String,
    val createdAt: Long,
    val batchId: UUID?, // Null for a separately requested link.
    // SQLite permits multiple NULLs in a unique index, so every retired edge retains its ID.
    val live: Boolean? = true,
    val unlinkedAt: Long? = null,
)

private const val CURRENT = "SELECT r.* FROM finance_revisions r WHERE r.spaceId=:space AND " +
    "r.revision=(SELECT MAX(v.revision) FROM finance_revisions v WHERE v.spaceId=r.spaceId AND v.id=r.id)"

@Dao
internal interface FinanceDao {
    @Query("SELECT * FROM finance_accounts WHERE spaceId=:space ORDER BY id")
    suspend fun accounts(space: UUID): List<FinanceAccountRow>

    @Query("SELECT * FROM finance_categories WHERE spaceId=:space ORDER BY id")
    suspend fun categories(space: UUID): List<FinanceCategoryRow>

    @Query(CURRENT + " ORDER BY effectiveDate, id")
    suspend fun current(space: UUID): List<FinanceRevision>

    @Query("SELECT * FROM finance_revisions WHERE spaceId=:space AND revision=1")
    suspend fun originals(space: UUID): List<FinanceRevision>

    @Query(CURRENT + " AND r.id=:id")
    suspend fun current(space: UUID, id: UUID): FinanceRevision?

    @Query("SELECT * FROM finance_revisions WHERE spaceId=:space AND id=:id ORDER BY revision")
    suspend fun history(space: UUID, id: UUID): List<FinanceRevision>

    @Query("SELECT * FROM finance_batches WHERE spaceId=:space ORDER BY committedAt, id")
    suspend fun batches(space: UUID): List<FinanceBatch>

    @Query("SELECT * FROM finance_targets WHERE spaceId=:space")
    suspend fun targets(space: UUID): List<FinanceTarget>

    @Insert suspend fun addAccount(row: FinanceAccountRow)
    @Insert suspend fun addCategory(row: FinanceCategoryRow)
    @Insert suspend fun addBatch(row: FinanceBatch)
    @Insert suspend fun addTarget(row: FinanceTarget)
    @Insert suspend fun append(row: FinanceRevision)

    @Query("UPDATE finance_batches SET undoneAt=:time WHERE spaceId=:space AND id=:id AND undoneAt IS NULL")
    suspend fun markUndone(space: UUID, id: UUID, time: Long): Int

    @Query("SELECT title FROM notes WHERE id=:id")
    suspend fun noteTitle(id: Long): String?

    @Query("SELECT title FROM tasks WHERE id=:id")
    suspend fun taskTitle(id: Long): String?

    @Query("SELECT * FROM record_edges WHERE spaceId=:space AND transactionId=:id AND live=1")
    suspend fun outgoing(space: UUID, id: UUID): List<RecordEdge>

    @Query("SELECT firstKey FROM record_edges WHERE spaceId=:space AND live=1 " +
        "UNION SELECT secondKey FROM record_edges WHERE spaceId=:space AND live=1")
    suspend fun liveEndpoints(space: UUID): List<String>

    @Query("SELECT * FROM record_edges WHERE spaceId=:space AND (firstKey=:key OR secondKey=:key) AND live=1 ORDER BY createdAt, id")
    suspend fun connected(space: UUID, key: String): List<RecordEdge>

    @Query("SELECT * FROM record_edges WHERE spaceId=:space AND firstKey=:first AND secondKey=:second AND live=1")
    suspend fun edge(space: UUID, first: String, second: String): RecordEdge?

    @Query("SELECT DISTINCT transactionId FROM record_edges WHERE spaceId=:space AND transactionId IS NOT NULL AND live=1")
    suspend fun linkedIds(space: UUID): List<UUID>

    @Query("SELECT * FROM record_edges WHERE spaceId=:space AND batchId=:batch")
    suspend fun originalEdges(space: UUID, batch: UUID): List<RecordEdge>

    @Insert suspend fun addEdge(row: RecordEdge)

    @Query("UPDATE record_edges SET live=NULL, unlinkedAt=:time WHERE spaceId=:space AND id=:id AND live=1")
    suspend fun retire(space: UUID, id: UUID, time: Long): Int
}
