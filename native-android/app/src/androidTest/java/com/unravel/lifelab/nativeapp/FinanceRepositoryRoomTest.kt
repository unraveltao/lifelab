package com.unravel.lifelab.nativeapp

import android.database.sqlite.SQLiteConstraintException
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.unravel.lifelab.nativeapp.FinanceLedger.Kind.*
import com.unravel.lifelab.nativeapp.ImportReview.Draft
import com.unravel.lifelab.nativeapp.ImportReview.Session
import com.unravel.lifelab.nativeapp.ImportReview.Source
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.math.BigDecimal
import java.time.LocalDate
import java.util.Currency
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class FinanceRepositoryRoomTest {
    private fun id(n: Long) = UUID(0, n)
    private val space = id(1)
    private val day = LocalDate.of(2026, 12, 1)
    private val cash = FinanceLedger.Account(id(2), space, "Cash", "CNY", -20, day)
    private val food = FinanceLedger.Category(id(3), space, "Food", EXPENSE)
    private val spend = FinanceDraft(id(4), EXPENSE, "0.10", "CNY", day.toString(), cash.id, food.id)
    private val session = Session(id(5), space, "FINANCE", Source.CSV, "statement", "a".repeat(64))
    private val rows = listOf(Draft("1", spend, "external-1"),
        Draft("2", spend.copy(id = id(6), amount = "1.50")), Draft("3", spend.copy(id = id(7), amount = null)))
    private val picked = setOf("1", "2")
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    private inner class Store {
        val name = "synthetic-finance-" + UUID.randomUUID() + ".db"
        private fun open() = Room.databaseBuilder(context, LifeDatabase::class.java, name)
            .addMigrations(LifeDatabase.MIGRATION_7_8, LifeDatabase.MIGRATION_8_9, LifeDatabase.MIGRATION_9_10, LifeDatabase.MIGRATION_10_11, LifeDatabase.MIGRATION_11_12, LifeDatabase.MIGRATION_12_13).build()
        var db = open()
        val repo get() = FinanceRepository(db, space)
        val metrics get() = MetricRepository(db, space)

        fun reopen() {
            db.close()
            db = open()
        }

        suspend fun catalog(opening: Long = cash.openingBalanceMinor) {
            repo.addAccount(cash.copy(openingBalanceMinor = opening))
            repo.addCategory(food)
        }

        suspend fun refuseLegacyRestore() {
            val raw = InstrumentationRegistry.getInstrumentation().context.assets
                .open("legacy-fixtures/v2-expected-v3.json").use { it.readBytes() }
            val error = runCatching { LegacyImportRepository(db).importBackup(raw) }.exceptionOrNull()
            assertEquals(LegacyImportReason.ALREADY_HAS_DATA, (error as? LegacyImportException)?.reason)
            assertEquals(0, db.legacyArchiveDao().countImports())
        }
    }

    private fun onDisk(test: suspend Store.() -> Unit) = runBlocking<Unit> {
        val store = Store()
        try {
            store.test()
        } finally {
            store.db.close()
            context.deleteDatabase(store.name)
        }
    }

    private suspend inline fun <reified T : Throwable> rejects(block: () -> Unit) {
        val error = runCatching { block() }.exceptionOrNull()
        assertTrue("Expected " + T::class.java.simpleName + ", got " + error, error is T)
    }

    @Test fun signedOpeningsExactCurrenciesAndOneNeutralTransferSurviveReopen() = onDisk {
        for (code in listOf("CNY", "USD", "EUR", "JPY", "KWD")) {
            assertEquals(Currency.getInstance(code).defaultFractionDigits, FinanceLedger.scale(code))
        }
        rejects<IllegalArgumentException> { repo.addAccount(cash.copy(currency = "GBP")) }
        catalog()
        repo.addAccount(cash.copy(id = id(8), name = "Bank", openingBalanceMinor = 200))
        repo.addAccount(cash.copy(id = id(9), name = "Yen", openingBalanceMinor = 0, currency = "JPY"))
        val memo = "午餐 · ☕️\n𠮷"
        val review = repo.reviewManual(id(10), spend, FinanceDetails(memo))
        assertNull(repo.commitManual(review, approved = false))
        assertTrue(repo.snapshot().current.isEmpty())
        val receipt = requireNotNull(repo.commitManual(review, true))
        val yen = spend.copy(id = id(11), currency = "JPY", amount = "500", accountId = id(9))
        repo.commitManual(repo.reviewManual(id(12), yen), true)
        val transfer = spend.copy(id = id(13), kind = TRANSFER, amount = "1.00", accountId = id(8),
            categoryId = null, destinationId = cash.id)
        repo.commitManual(repo.reviewManual(id(14), transfer), true)
        reopen()
        refuseLegacyRestore()
        assertEquals(receipt, repo.receipt(id(10)))
        assertEquals(receipt, repo.commitManual(repo.reviewManual(id(10), spend, FinanceDetails(memo)), true))
        rejects<IllegalArgumentException> { repo.commitManual(repo.reviewManual(id(10), spend), true) }
        assertEquals(memo, repo.history(spend.id).single().memo)
        val book = repo.observe().first()
        assertEquals(3, book.posted.size)
        assertEquals(1, book.posted.count { it.kind == TRANSFER })
        val totals = book.overview(day, day.plusDays(1))
        val cny = totals.getValue("CNY")
        assertEquals(170L, cny.assetsMinor)
        assertEquals(mapOf(cash.id to 70L, id(8) to 100L), cny.balances)
        assertEquals(10L, cny.expenseMinor)
        assertEquals(0L, cny.incomeMinor)
        assertEquals(500L, totals.getValue("JPY").expenseMinor)
        assertEquals(0L, book.overview(day.plusDays(1), day.plusDays(2)).getValue("CNY").expenseMinor)
        assertTrue(FinanceRepository(db, id(99)).snapshot().current.isEmpty())
    }

    @Test fun quotedCsvAndLocaleIndependentExportRoundTripAfterReopen() = onDisk {
        catalog()
        repo.addAccount(cash.copy(id = id(9), name = "Yen", openingBalanceMinor = 0, currency = "JPY"))
        val data = ("Date,Type,Amount,Currency,Account,Category,Memo\r\n" +
            "2026-12-01,EXPENSE,0.10,CNY,Cash,Food,\"午餐, 路上\"\r\n" +
            "2026-12-01,EXPENSE,500,JPY,Yen,Food,Test\r\n" +
            "03/04/26,EXPENSE,\"1,234\",CNY,Cash,Food,Check").toByteArray()
        val table = ReviewFiles.parse(data, Source.CSV).single()
        val inputs = table.financeInputs(FinanceField.suggested(table.headers))
        val initial = repo.snapshot()
        val review = repo.review(session.copy(fileHash = table.digest),
            inputs.map { it.draft(initial.accounts, initial.categories) },
            inputs.associate { it.key to FinanceDetails(it.memo) })
        assertNotNull(review.preview.rows.last().error)
        assertNull(repo.commit(review, picked, false))
        assertTrue(repo.snapshot().current.isEmpty())
        val saved = requireNotNull(repo.commit(review, picked, true))
        reopen()
        refuseLegacyRestore()
        assertEquals(saved, repo.commit(review, picked, true))
        val book = repo.snapshot()
        assertEquals(2, book.current.size)
        assertEquals("午餐, 路上", book.current.single { it.entry.currency == "CNY" }.memo)
        val originalLocale = java.util.Locale.getDefault()
        try {
            java.util.Locale.setDefault(java.util.Locale.GERMANY)
            val exported = financeJson(book.current.map { it.entry to it.memo }) { FinanceLedger.scale(it) }
            val json = ReviewFiles.parse(exported.toByteArray(), Source.JSON).single()
            val rows = json.financeInputs(FinanceField.suggested(json.headers))
            val repeat = repo.review(session.copy(id = id(80), source = Source.JSON, fileHash = json.digest),
                rows.map { it.draft(book.accounts, book.categories) })
            assertEquals(mapOf("CNY" to 10L, "JPY" to 500L),
                repeat.preview.rows.map { requireNotNull(it.value) }.associate { it.currency to it.amountMinor })
            assertTrue(repeat.preview.rows.all { it.possibleDuplicate })
            rejects<IllegalArgumentException> { repo.commit(repeat, picked, true) }
            assertEquals(book.current, repo.snapshot().current)
        } finally {
            java.util.Locale.setDefault(originalLocale)
        }
    }

    @Test fun oneSharedRelationWorksFromBothLocalEditorsWithoutCreatingALedgerEntry() = onDisk {
        val note = RecordId.Note(db.noteDao().insert(Note(title = "Page", body = "", updatedAt = 1)))
        val task = RecordId.Task(db.taskDao().insert(Task(title = "Action")))
        val edge = repo.links.link(task, note)
        reopen()
        assertEquals(edge, repo.links.link(note, task))
        assertEquals("Page", repo.links.relatedTo(task).single().title)
        assertEquals("Action", repo.links.relatedTo(note).single().title)
        assertTrue(repo.snapshot().current.isEmpty())
        repo.links.unlink(note, task, edge)
        assertTrue(repo.links.relatedTo(task).isEmpty())
        assertEquals("Page", db.noteDao().observeAll().first().single().title)
        assertEquals("Action", db.taskDao().observeAll().first().single().title)
    }

    @Test fun financeScreenSeesCurrentNoteTitlesAndFollowsUnlinkAfterReopen() = onDisk {
        val local = FinanceRepository(db, LocalWorkspace.id)
        local.addAccount(cash.copy(spaceId = LocalWorkspace.id))
        local.addCategory(food.copy(spaceId = LocalWorkspace.id))
        val note = RecordId.Note(db.noteDao().insert(Note(title = "Lunch", body = "Test")))
        val reviewed = local.reviewManual(id(42), spend, FinanceDetails(links = setOf(note)))
        requireNotNull(local.commitManual(reviewed, true))
        reopen()
        val state = FinanceState(db)
        assertEquals(listOf(note to "Lunch"), state.linkedNotes(3).first())
        assertEquals(1, db.noteDao().updateEditedContent(note.id, "Receipt", "Test", false, 2L, 0, 0L))
        assertEquals(listOf(note to "Receipt"), state.linkedNotes().first())
        val edge = state.repository.links.relatedTo(note).single().related
        state.repository.links.unlink(note, edge.target, edge.linkId)
        assertTrue(state.linkedNotes().first().isEmpty())
        assertEquals("Receipt", db.noteDao().observeAll().first().single().title)
    }

    @Test fun selectedReplayLateDuplicatesAndSourceTombstones() = onDisk {
        catalog()
        val late = repo.reviewManual(id(8), spend.copy(id = id(9), amount = "0.1"))
        val preview = repo.review(session, rows)
        assertNotNull(preview.preview.rows.last().error)
        val receipt = requireNotNull(repo.commit(preview, picked, true))
        assertEquals(receipt, repo.commit(preview, picked, true))
        rejects<IllegalArgumentException> { repo.commit(preview, setOf("1"), true) }
        rejects<IllegalArgumentException> { repo.commitManual(late, true) }
        assertNull(repo.receipt(id(8)))
        val second = session.copy(id = id(10))
        val candidates = repo.review(second, listOf(Draft("1", spend.copy(id = id(11), amount = "7")),
            Draft("4", spend.copy(id = id(12), amount = "0.1"))))
        assertTrue(candidates.preview.rows.all { it.possibleDuplicate })
        rejects<IllegalArgumentException> { repo.commit(candidates, setOf("1", "4"), true, setOf("1")) }
        repo.commit(candidates, setOf("1", "4"), true, setOf("1", "4"))
        assertEquals(4, repo.snapshot().posted.size)
        reopen()
        val retried = repo.review(session, rows.reversed())
        assertEquals(receipt, repo.commit(retried, picked, true))
        val altered = receipt.command.copy(items = receipt.command.items.dropLast(1))
        rejects<IllegalArgumentException> { repo.undo(receipt.copy(command = altered)) }
        assertEquals(4, repo.snapshot().posted.size)
        val undone = repo.undo(receipt)
        reopen()
        assertEquals(undone, repo.receipt(session.id))
        assertEquals(2, repo.snapshot().posted.size)
        assertTrue(repo.history(spend.id).last().voided)
        rejects<IllegalArgumentException> { repo.undo(receipt) }
        rejects<IllegalArgumentException> { repo.undoVoid(spend.id, 2) }
        rejects<IllegalArgumentException> { repo.commit(preview, picked, true) }
        val blocked = repo.review(session.copy(id = id(13)), listOf(
            Draft("7", spend.copy(id = id(14)), "external-1"), Draft("8", spend)))
        assertTrue(blocked.preview.rows.all { it.error != null })
    }

    @Test fun spacesIsolateCatalogsCommandsAndStableIds() = onDisk {
        catalog()
        val original = repo.review(session, rows)
        val receipt = requireNotNull(repo.commit(original, picked, true))
        val elsewhere = FinanceRepository(db, id(99))
        rejects<IllegalArgumentException> { elsewhere.addAccount(cash) }
        elsewhere.addAccount(cash.copy(spaceId = id(99)))
        elsewhere.addCategory(food.copy(spaceId = id(99)))
        rejects<IllegalArgumentException> { elsewhere.commit(original, picked, true) }
        val second = elsewhere.review(session.copy(spaceId = id(99)), rows)
        val otherReceipt = requireNotNull(elsewhere.commit(second, picked, true))
        rejects<IllegalArgumentException> { elsewhere.undo(receipt) }
        elsewhere.undo(otherReceipt)
        reopen()
        assertEquals(receipt, repo.receipt(session.id))
        assertEquals(2, repo.snapshot().posted.size)
        assertTrue(FinanceRepository(db, id(99)).snapshot().posted.isEmpty())
    }

    @Test fun staleEditsIndividualVoidAndUndoNeverRewriteHistory() = onDisk {
        catalog()
        val preview = repo.review(session, rows)
        val receipt = requireNotNull(repo.commit(preview, picked, true))
        val original = repo.history(spend.id).single()
        val changed = original.entry.copy(amountMinor = 20)
        repo.edit(changed, "edited", 1)
        rejects<IllegalArgumentException> { repo.edit(changed, "stale", 1) }
        rejects<IllegalArgumentException> { repo.void(spend.id, 1) }
        rejects<IllegalArgumentException> { repo.undo(receipt) }
        rejects<IllegalArgumentException> { repo.commit(preview, picked, true) }
        assertTrue(repo.reviewManual(id(8), spend.copy(id = id(9), amount = "0.20"))
            .preview.rows.single().possibleDuplicate)
        repo.void(spend.id, 2)
        assertEquals(1, repo.snapshot().posted.size)
        rejects<IllegalArgumentException> { repo.undoVoid(spend.id, 2) }
        repo.undoVoid(spend.id, 3)
        reopen()
        val history = repo.history(spend.id)
        assertEquals(original, history.first())
        assertEquals(listOf(1L, 2L, 3L, 4L), history.map { it.revision })
        assertEquals(changed, history.last().entry)
        assertEquals(2, repo.snapshot().posted.size)
    }

    @Test fun wholeLedgerReprojectionProtectsEarlierDayOnCommitEditVoidAndUndo() = onDisk {
        catalog(Long.MAX_VALUE)
        repo.addCategory(food.copy(id = id(8), name = "Pay", kind = INCOME))
        val credit = spend.copy(id = id(9), kind = INCOME, categoryId = id(8), date = day.plusDays(1).toString())
        val preview = repo.reviewManual(id(10), credit)
        rejects<ArithmeticException> { repo.commitManual(preview, true) }
        assertNull(repo.receipt(id(10)))
        val debit = requireNotNull(repo.commitManual(repo.reviewManual(id(11), spend), true))
        repo.commitManual(preview, true)
        repo.commitManual(repo.reviewManual(id(12), spend.copy(id = id(13), date = day.plusDays(2).toString())), true)
        rejects<ArithmeticException> { repo.undo(debit) }
        rejects<ArithmeticException> { repo.void(spend.id, 1) }
        rejects<ArithmeticException> { repo.edit(repo.history(spend.id).single().entry.copy(amountMinor = 9), null, 1) }
        assertEquals(debit, repo.receipt(id(11)))
        assertEquals(3, repo.snapshot().posted.size)
    }

    @Test fun failedSecondLinkAndFailedReceiptUpdateRollBackEntireBatch() = onDisk {
        catalog()
        val note = RecordId.Note(db.noteDao().insert(Note(title = "A", body = "Body")))
        val details = mapOf("1" to FinanceDetails(links = setOf(note)),
            "2" to FinanceDetails(links = setOf(RecordId.File("missing"))))
        val preview = repo.review(session, rows, details)
        rejects<SecurityException> { repo.commit(preview, picked, true) }
        reopen()
        assertTrue(repo.snapshot().current.isEmpty())
        assertNull(repo.receipt(session.id))
        assertTrue(repo.links.relatedTo(note).isEmpty())
        val receipt = requireNotNull(repo.commit(repo.review(session, rows), picked, true))
        db.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER fail_undo BEFORE UPDATE ON finance_batches BEGIN SELECT RAISE(ABORT, 'fixture'); END")
        rejects<SQLiteConstraintException> { repo.undo(receipt) }
        reopen()
        assertEquals(receipt, repo.observeReceipts().first().single())
        assertTrue(repo.snapshot().current.all { !it.voided && it.revision == 1L })
        assertEquals(2, repo.snapshot().posted.size)
    }

    @Test fun symmetricEdgesResolveLiveTitlesRespectAccessAndReserveIdsAcrossReopen() = onDisk {
        catalog()
        val note = RecordId.Note(db.noteDao().insert(Note(title = "Original", body = "Keep")))
        val task = RecordId.Task(db.taskDao().insert(Task(title = "Task")))
        val child = db.subtaskDao().insert(Subtask(taskId = task.id, title = "Child"))
        val file = RecordId.File("00:a/B")
        db.storedFileDao().insertFile(StoredFile(file.id, "Receipt", "text/plain", 1, "fixture", 1, 1))
        db.storedFileDao().insertChunks(listOf(StoredFileChunk(file.id, 0, byteArrayOf(42))))
        val origin = transactionRef(space, spend.id)
        val preview = repo.reviewManual(id(8), spend, FinanceDetails("Lunch", setOf(note, task, file)))
        val receipt = requireNotNull(repo.commitManual(preview, true))
        reopen()
        assertEquals(receipt, repo.commitManual(preview, true))
        val inverse = repo.links.relatedTo(note).single()
        assertEquals(RelatedKind.RELATED_RECORD, inverse.related.relation)
        assertEquals("Lunch", inverse.title)
        val edge = inverse.related.linkId
        assertEquals(edge, repo.links.link(note, origin))
        assertEquals(1, db.noteDao().updateEditedContent(note.id, "Current", "Keep", false, 10L, 0, 0L))
        val related = repo.links.observe(origin).first()
        assertEquals(setOf("Current", "Task", "Receipt"), related.map { it.title }.toSet())
        assertEquals(file, related.single { it.related.relation == RelatedKind.RELATED_FILE }.related.target)
        assertEquals(child, db.subtaskDao().getForTask(task.id).single().id)
        assertEquals(42, db.storedFileDao().getChunks(file.id).single().bytes.single().toInt())
        rejects<IllegalArgumentException> { repo.undo(receipt) }
        rejects<IllegalArgumentException> { repo.void(spend.id, 1) }
        val restricted = FinanceRepository(db, space) { _, id ->
            if (id == task) LinkAccess.READ_ONLY else if (id == file) LinkAccess.DENIED else LinkAccess.LINKABLE
        }
        assertTrue(restricted.links.relatedTo(file).isEmpty())
        rejects<SecurityException> { restricted.links.link(task, origin) }
        rejects<IllegalArgumentException> { repo.links.link(transactionRef(id(99), spend.id), task) }
        repo.links.unlink(note, origin, edge)
        reopen()
        rejects<SQLiteConstraintException> { repo.links.link(origin, note, edge) }
        val replacement = repo.links.link(origin, note)
        rejects<IllegalStateException> { repo.links.unlink(origin, note, edge) }
        assertEquals(replacement, repo.links.relatedTo(note).single().related.linkId)
        val displayed = db.noteDao().observeByLifecycle("active").first().single()
        LifecycleRepository(db).change(listOf(displayed.lifecycleRef()), LifecycleAction.ARCHIVE)
        assertTrue(repo.links.relatedTo(note).isEmpty())
        assertEquals(2, repo.links.relatedTo(origin).size)
        rejects<SecurityException> { repo.links.unlink(note, origin, replacement) }
    }

    @Test fun metricVersionsRetainExactObservedValuesAndBlockCompetingSpecifications() = onDisk {
        val definition = MetricDefinition(id(20), space, "Pair", MetricSpec.Pair("L", "R", "u"))
        metrics.saveDefinition(definition)
        val value = MetricValue.Pair(BigDecimal("1.2300"), BigDecimal("-0.040"), "u")
        metrics.record(definition.observe(id(21), 1, null, day, "manual"))
        assertTrue(metrics.snapshot().observations.isEmpty())
        metrics.record(definition.observe(id(21), 1, value, day, "manual"))
        val revised = definition.revise(MetricSpec.Ordinal(listOf("Second", "First"))).display("Order", 0)
        metrics.saveDefinition(revised, definition)
        val competing = definition.revise(MetricSpec.Ordinal(listOf("First", "Second")))
        rejects<IllegalArgumentException> { metrics.saveDefinition(competing, definition) }
        rejects<IllegalArgumentException> {
            metrics.record(competing.observe(id(22), 2, MetricValue.Ordinal("First"), day, "manual"))
        }
        rejects<IllegalArgumentException> { metrics.record(definition.observe(id(23), 1, value, day, "manual")) }
        metrics.record(revised.observe(id(22), 2, MetricValue.Ordinal("First"), day, "import"))
        metrics.saveDefinition(revised.display("Renamed", null).archive(true), revised)
        reopen()
        refuseLegacyRestore()
        val state = metrics.observe().first()
        assertTrue(state.definitions.single().archived)
        val old = state.observations.single { it.id == id(21) }
        assertEquals(value, old.value)
        assertEquals(day, old.observedOn)
        assertEquals(definition.spec, old.definition.spec)
        val ordinal = state.observations.single { it.id == id(22) }
        assertEquals(revised.spec, ordinal.definition.spec)
        assertEquals("Order", ordinal.definition.name)
        assertEquals("import", ordinal.source)
        assertTrue(MetricRepository(db, id(99)).snapshot().definitions.isEmpty())
    }
}
