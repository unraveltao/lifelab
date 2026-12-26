package com.unravel.lifelab.nativeapp

import androidx.room.withTransaction
import com.unravel.lifelab.nativeapp.FinanceLedger.Entry
import com.unravel.lifelab.nativeapp.ImportReview.Draft
import com.unravel.lifelab.nativeapp.ImportReview.Session
import com.unravel.lifelab.nativeapp.ImportReview.Source
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.Collections
import java.util.UUID

internal class FinanceRepository(
    private val db: LifeDatabase,
    val spaceId: UUID,
    permission: (UUID, RecordId) -> LinkAccess = { _, _ -> LinkAccess.LINKABLE },
) {
    private val dao = db.financeDao()
    val links = SharedRecordLinks(db, spaceId, permission)

    private suspend fun read() = FinanceSnapshot(spaceId, dao.accounts(spaceId).map { it.account },
        dao.categories(spaceId).map { it.category }, dao.current(spaceId))

    private suspend fun journal(book: FinanceSnapshot) =
        FinanceJournal(dao.batches(spaceId), dao.targets(spaceId), dao.originals(spaceId), book.current)

    fun observe(): Flow<FinanceSnapshot> =
        db.invalidationTracker.createFlow("finance_accounts", "finance_categories", "finance_revisions")
            .map { snapshot() }

    suspend fun snapshot(): FinanceSnapshot = db.withTransaction { read() }

    suspend fun history(id: UUID): List<FinanceRevision> = dao.history(spaceId, id)

    suspend fun receipt(sessionId: UUID): FinanceReceipt? = db.withTransaction { journal(read()).receipt(sessionId) }

    fun observeReceipts(): Flow<List<FinanceReceipt>> =
        db.invalidationTracker.createFlow("finance_batches", "finance_targets").map {
            db.withTransaction {
                val journal = journal(read())
                journal.receipts.keys.map { id -> checkNotNull(journal.receipt(id)) }
            }
        }

    suspend fun addAccount(account: FinanceLedger.Account) = db.withTransaction {
        val book = read()
        FinanceSnapshot(spaceId, book.accounts + account, book.categories, book.current).project()
        dao.addAccount(FinanceAccountRow(account))
    }

    suspend fun addCategory(category: FinanceLedger.Category) = db.withTransaction {
        val book = read()
        FinanceSnapshot(spaceId, book.accounts, book.categories + category, book.current).project()
        dao.addCategory(FinanceCategoryRow(category))
    }

    suspend fun reviewManual(sessionId: UUID, draft: FinanceDraft, details: FinanceDetails = FinanceDetails()) =
        review(Session(sessionId, spaceId, "FINANCE", Source.MANUAL, "manual"),
            listOf(Draft("manual", draft)), mapOf("manual" to details))

    suspend fun review(
        session: Session,
        drafts: List<Draft<FinanceDraft>>,
        details: Map<String, FinanceDetails> = emptyMap(),
    ): FinancePreview = db.withTransaction {
        val book = read()
        val journal = journal(book)
        // Reconstructing a preview after a restart may only replay this exact active session.
        val prior = journal.receipts[session.id]
        require(prior == null || (!prior.undone && prior.command.session == session)) { "Session conflict" }
        val history = journal.history().filterNot { it.command.session.id == session.id }
        val preview = book.ledger.importReview().review(session, drafts, history)
        if (prior == null) return@withTransaction FinancePreview(preview, details)

        // A later duplicate cannot change the decisions required to retry the original command.
        // plan still compares the entire approved selection, including every repeat decision.
        val approved = prior.command.items.associateBy { it.key }
        val rows = preview.rows.map { row ->
            val item = approved[row.key]
            if (item != null && item.value == row.value && item.externalId == row.externalId)
                row.copy(possibleDuplicate = item.allowRepeat) else row
        }
        FinancePreview(preview.copy(rows = Collections.unmodifiableList(rows)), details)
    }

    suspend fun commitManual(review: FinancePreview, approved: Boolean, allowRepeat: Boolean = false): FinanceReceipt? {
        require(review.preview.session.source == Source.MANUAL && review.preview.rows.single().key == "manual")
        return commit(review, setOf("manual"), approved, if (allowRepeat) setOf("manual") else emptySet())
    }

    /** Selected keys and repeat decisions come only from the explicit confirmation action. */
    suspend fun commit(
        review: FinancePreview,
        selected: Set<String>,
        approved: Boolean,
        allowRepeat: Set<String> = emptySet(),
    ): FinanceReceipt? {
        val keys = selected.toSet()
        val repeats = allowRepeat.toSet()
        return db.withTransaction {
            val book = read()
            val adapter = book.ledger.importReview()
            val command = adapter.confirm(review.preview, keys, approved, repeats) ?: return@withTransaction null
            val session = command.session
            val journal = journal(book)
            val plan = adapter.plan(command, journal.history(session.id)) { book.project(add = it) }
            if (plan is ImportReview.Replay) {
                journal.checkReplay(command, review.details)
                links.verifyOriginal(session.id, command.items.associate { it.id to review.details[it.key]?.links.orEmpty() })
                return@withTransaction checkNotNull(journal.receipt(session.id))
            }

            check(plan is ImportReview.Ready)
            val time = System.currentTimeMillis()
            dao.addBatch(FinanceBatch(session, command.items.size, time))
            for (item in command.items) {
                val details = review.details[item.key]
                dao.addTarget(FinanceTarget(spaceId, item.id, session.id, item.key, session.namespace,
                    item.externalId, item.allowRepeat))
                dao.append(FinanceRevision(item.value, details?.memo, 1, false, time))
                for (target in details?.links.orEmpty()) {
                    links.attach(transactionRef(spaceId, item.id), target, UUID.randomUUID(), session.id, time)
                }
            }
            val receipt = ImportReview.Receipt(command, command.items.associate { it.id to 1L })
            FinanceReceipt(command, receipt.revisions, time, null)
        }
    }

    suspend fun undo(expected: FinanceReceipt): FinanceReceipt = db.withTransaction {
        val book = read()
        val journal = journal(book)
        val id = expected.session.id
        val stored = requireNotNull(journal.receipt(id))
        require(stored == expected) { "Receipt changed" }
        val rows = book.current.associateBy { it.entry.id }
        val linked = dao.linkedIds(spaceId).toSet()
        val current = stored.revisions.keys.associateWith { key ->
            val row = rows.getValue(key)
            ImportReview.Current(row.revision, !row.voided, key in linked)
        }
        val undo = book.ledger.importReview().undo(journal.receipts.getValue(id), current) { book.project(remove = it) }
        val time = System.currentTimeMillis()
        for (key in undo.expectedRevisions.keys) {
            val row = rows.getValue(key)
            dao.append(row.copy(revision = Math.incrementExact(row.revision), voided = true, changedAt = time))
        }
        check(dao.markUndone(spaceId, id, time) == 1)
        stored.copy(undoneAt = time)
    }

    suspend fun edit(entry: Entry, memo: String?, expectedRevision: Long, allowRepeat: Boolean = false) =
        revise(entry.id, expectedRevision, restore = false, allowRepeat = allowRepeat) { it.copy(entry = entry, memo = memo) }

    suspend fun void(id: UUID, expectedRevision: Long) =
        revise(id, expectedRevision, restore = false, allowRepeat = false) { it.copy(voided = true) }

    suspend fun undoVoid(id: UUID, expectedRevision: Long, allowRepeat: Boolean = false) =
        revise(id, expectedRevision, restore = true, allowRepeat = allowRepeat) { it.copy(voided = false) }

    private suspend fun revise(
        id: UUID,
        expectedRevision: Long,
        restore: Boolean,
        allowRepeat: Boolean,
        change: (FinanceRevision) -> FinanceRevision,
    ): FinanceRevision = db.withTransaction {
        val book = read()
        val old = requireNotNull(book.current.singleOrNull { it.entry.id == id })
        require(old.revision == expectedRevision && old.voided == restore) { "Stale transaction" }
        if (restore) {
            val receipt = journal(book).receipts.values.single { id in it.revisions }
            require(!receipt.undone) { "Batch already undone" }
        }
        val next = change(old).copy(revision = Math.incrementExact(old.revision), changedAt = System.currentTimeMillis())
        if (next.voided) {
            require(dao.outgoing(spaceId, id).isEmpty()) { "Transaction has links" }
            book.project(remove = setOf(id))
        } else {
            book.ledger.effects(next.entry)
            if (restore || next.entry != old.entry) {
                require(allowRepeat || book.posted.none { it.id != id && it.copy(id = id) == next.entry }) {
                    "Duplicate requires review"
                }
            }
            book.project(remove = setOf(id), add = listOf(next.entry))
        }
        // The transaction serializes the check and append. The composite key also rejects revision reuse.
        dao.append(next)
        next
    }
}
