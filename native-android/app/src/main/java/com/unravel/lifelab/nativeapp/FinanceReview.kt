package com.unravel.lifelab.nativeapp

import com.unravel.lifelab.nativeapp.FinanceLedger.Entry
import com.unravel.lifelab.nativeapp.ImportReview.Commit
import com.unravel.lifelab.nativeapp.ImportReview.Item
import com.unravel.lifelab.nativeapp.ImportReview.Receipt
import java.time.LocalDate
import java.util.Collections
import java.util.UUID

internal data class FinanceDetails(val memo: String? = null, val links: Set<RecordId> = emptySet())

internal class FinancePreview(
    val preview: ImportReview.Preview<Entry>,
    details: Map<String, FinanceDetails>,
) {
    val details: Map<String, FinanceDetails> = Collections.unmodifiableMap(details.mapValues { (_, value) ->
        value.copy(links = Collections.unmodifiableSet(LinkedHashSet(value.links)))
    })

    init {
        require(preview.rows.map { it.key }.toSet().containsAll(details.keys))
    }
}

internal data class FinanceReceipt(
    val command: Commit<Entry>,
    val revisions: Map<UUID, Long>,
    val committedAt: Long,
    val undoneAt: Long?,
) {
    val session get() = command.session
}

internal class FinanceSnapshot(
    val spaceId: UUID,
    val accounts: List<FinanceLedger.Account>,
    val categories: List<FinanceLedger.Category>,
    val current: List<FinanceRevision>,
) {
    val ledger = FinanceLedger(spaceId, accounts, categories)
    val posted = current.filterNot { it.voided }.map { it.entry }

    fun overview(start: LocalDate, endExclusive: LocalDate) = ledger.overview(posted, start, endExclusive)

    fun project(remove: Set<UUID> = emptySet(), add: List<Entry> = emptyList()) {
        // MAX is reserved as the exclusive cutoff so even the last posting is settled.
        require(accounts.none { it.openingAsOf == LocalDate.MAX })
        val projected = posted.filterNot { it.id in remove } + add
        require(projected.none { it.effectiveDate == LocalDate.MAX })
        ledger.overview(projected, LocalDate.MIN, LocalDate.MAX)
    }
}

/** Immutable receipt payloads for replay/Undo, current values for duplicate comparison. */
internal class FinanceJournal(
    batches: List<FinanceBatch>,
    targets: List<FinanceTarget>,
    originals: List<FinanceRevision>,
    current: List<FinanceRevision>,
) {
    private val first = originals.associateBy { it.entry.id }
    private val latest = current.associateBy { it.entry.id }
    private val byBatch = targets.groupBy { it.batchId }
    private val batchesById = batches.associateBy { it.session.id }
    val receipts = batches.associate { batch ->
        val session = batch.session
        val items = byBatch.getValue(session.id).sortedBy { it.rowKey }.map { target ->
            val row = first.getValue(target.id)
            check(target.namespace == session.namespace && row.entry.spaceId == session.spaceId)
            check(row.revision == 1L && !row.voided && row.changedAt == batch.committedAt)
            check(batch.undoneAt == null || latest.getValue(target.id).voided)
            Item(target.rowKey, target.externalId, target.id, row.entry, target.allowRepeat)
        }
        check(items.size == batch.itemCount)
        session.id to Receipt(Commit(session, Collections.unmodifiableList(items)),
            items.associate { it.id to first.getValue(it.id).revision }, batch.undoneAt != null)
    }

    init {
        check(targets.size == current.size && first.keys == latest.keys && batchesById.keys == byBatch.keys)
    }

    fun receipt(id: UUID): FinanceReceipt? {
        val batch = batchesById[id] ?: return null
        val stored = receipts.getValue(id)
        return FinanceReceipt(stored.command, stored.revisions, batch.committedAt, batch.undoneAt)
    }

    // A manually voided subset still reserves its IDs but no longer contributes live fingerprints.
    // Only the command being replayed needs its exact original grouping and values.
    fun history(replayId: UUID? = null): List<Receipt<Entry>> = receipts.values.flatMap { prior ->
        if (prior.undone || prior.command.session.id == replayId) listOf(prior)
        else prior.command.items.groupBy { latest.getValue(it.id).voided }.map { (voided, items) ->
            val live = items.map { it.copy(value = latest.getValue(it.id).entry) }
            Receipt(Commit(prior.command.session, live), live.associate { it.id to latest.getValue(it.id).revision }, voided)
        }
    }

    fun checkReplay(command: Commit<Entry>, details: Map<String, FinanceDetails>) {
        for (item in command.items) {
            val row = latest.getValue(item.id)
            require(row == first.getValue(item.id) && row.memo == details[item.key]?.memo) { "Changed posting" }
        }
    }
}
