package com.unravel.lifelab.nativeapp

import com.unravel.lifelab.nativeapp.FinanceLedger.Kind
import com.unravel.lifelab.nativeapp.ImportReview.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.util.UUID

class ImportReviewTest {
    private fun id(n: Long) = UUID(0, n)
    private val day = LocalDate.of(2026, 12, 1)
    private val space = id(1)
    private val cash = FinanceLedger.Account(id(2), space, "Cash", "CNY", 200000, day)
    private val categories = listOf(
        FinanceLedger.Category(id(3), space, "Food", Kind.EXPENSE),
        FinanceLedger.Category(id(4), space, "Transport", Kind.EXPENSE),
        FinanceLedger.Category(id(5), space, "Salary", Kind.INCOME),
    )
    private val ledger = FinanceLedger(space, listOf(cash), categories)
    private val reviewer = ledger.importReview()
    private val session = Session(id(6), space, "FINANCE", Source.CSV, "local-statement", "a".repeat(64))
    private val lunch = FinanceDraft(id(10), Kind.EXPENSE, "25", "CNY", "2026-12-02", cash.id, id(3))
    private val bus = lunch.copy(id = id(11), amount = "4", categoryId = id(4))
    private val freelance = lunch.copy(id = id(12), kind = Kind.INCOME, amount = "100", accountId = null, categoryId = id(5))
    private val rows = listOf(Draft("Lunch", lunch), Draft("Bus", bus), Draft("Freelance", freelance))
    private val picked = setOf("Lunch", "Bus")
    private val later = session.copy(id = id(7), fileHash = "b".repeat(64))
    private val invalid = IllegalArgumentException::class.java
    private fun preview() = reviewer.review(session, rows)
    private fun command() = requireNotNull(reviewer.confirm(preview(), picked, approved = true))
    private fun receipt() = Receipt(command(), mapOf(lunch.id to 1L, bus.id to 2L))
    private fun checkBalances(values: List<FinanceLedger.Entry>) {
        ledger.overview(values, day, day.plusMonths(1))
    }

    @Test
    fun selectLunchAndBusOnlyAndComputeExactNet() {
        val review = preview()
        assertEquals(listOf(true, true, false), review.rows.map { it.error == null })
        assertTrue(review.rows.last().error.orEmpty().contains("account", ignoreCase = true))
        val cmd = command()
        assertEquals(picked, cmd.items.map { it.key }.toSet())
        val plan = reviewer.plan(cmd, emptyList(), ::checkBalances) as Ready
        assertEquals(cmd, plan.command)
        val totals = ledger.overview(cmd.items.map { it.value }, day, day.plusMonths(1))
        assertEquals(-2900L, totals.getValue("CNY").netMinor)
    }

    @Test
    fun cancelEmptyUnknownAndInvalidSelectionsCannotProducePartialCommands() {
        assertNull(reviewer.confirm(preview(), picked, approved = false))
        assertNull(reviewer.confirm(preview(), emptySet(), approved = true))
        for (bad in listOf("missing", "Freelance")) {
            assertThrows(invalid) { reviewer.confirm(preview(), picked + bad, approved = true) }
        }
        assertThrows(invalid) { reviewer.review(session, rows + rows.first()) }
        assertThrows(invalid) { reviewer.review(session.copy(version = 2), rows) }
        assertThrows(invalid) { reviewer.review(session.copy(fileHash = null), rows) }
        assertThrows(invalid) { reviewer.review(session.copy(spaceId = id(99)), rows) }
        assertThrows(invalid) { reviewer.review(session.copy(domain = "HEALTH"), rows) }
    }

    @Test
    fun invalidDraftValuesStayInvalidUntilExplicitlyEdited() {
        val bad = listOf(lunch.copy(amount = null), lunch.copy(amount = "1.123"), lunch.copy(date = "2026-02-29"),
            lunch.copy(date = null), lunch.copy(currency = "USD"), lunch.copy(kind = null), freelance)
        val check = reviewer.review(session, bad.mapIndexed { i, d -> Draft(i.toString(), d) })
        assertTrue(check.rows.all { it.value == null && it.error != null })
        val fixed = reviewer.review(session, listOf(Draft("Freelance", freelance.copy(accountId = cash.id))))
        val cmd = requireNotNull(reviewer.confirm(fixed, setOf("Freelance"), approved = true))
        assertEquals(10000L, cmd.items.single().value.amountMinor)
    }

    @Test
    fun sameSessionSameSelectionReplaysAndChangedOrUndoneSessionFails() {
        val prior = receipt()
        val again = reviewer.confirm(reviewer.review(session, rows.reversed()), picked, approved = true)!!
        val result = reviewer.plan(again, listOf(prior)) { fail("Must not attempt a second write") }
        assertEquals(Replay(prior), result)
        val changed = reviewer.confirm(preview(), setOf("Lunch"), approved = true)!!
        assertThrows(invalid) { reviewer.plan(changed, listOf(prior), ::checkBalances) }
        val undone = prior.copy(undone = true)
        assertThrows(invalid) { reviewer.plan(again, listOf(undone), ::checkBalances) }
    }

    @Test
    fun normalizedDuplicateRequiresSeparateReviewAndLateDuplicateBlocksCommit() {
        val candidate = Draft("Another", lunch.copy(id = id(90), amount = "25.00"))
        val items = listOf(candidate)
        val keys = setOf(candidate.key)
        val history = listOf(receipt())
        val stale = reviewer.confirm(reviewer.review(later, items), keys, approved = true)!!
        assertThrows(invalid) { reviewer.plan(stale, history, ::checkBalances) }
        val review = reviewer.review(later, items, history)
        assertTrue(review.rows.single().possibleDuplicate)
        assertThrows(invalid) { reviewer.confirm(review, keys, approved = true) }
        val allowed = reviewer.confirm(review, keys, approved = true, allowRepeat = keys)!!
        assertTrue(reviewer.plan(allowed, history, ::checkBalances) is Ready)
    }

    @Test
    fun fileAndRowIsACandidateEvenIfMappingChangedButAnotherFileIsIndependent() {
        val changed = listOf(Draft("Lunch", lunch.copy(id = id(14), amount = "26")))
        val history = listOf(receipt())
        assertTrue(reviewer.review(session.copy(id = id(80)), changed, history).rows.single().possibleDuplicate)
        assertFalse(reviewer.review(later, changed, history).rows.single().possibleDuplicate)
    }

    @Test
    fun stableSourceIdentityCannotBeOverriddenOrMixedAcrossNamespaces() {
        val original = rows.first().copy(externalId = "42")
        val keys = setOf("Lunch")
        val first = reviewer.confirm(reviewer.review(session, listOf(original)), keys, approved = true)!!
        val history = listOf(Receipt(first, mapOf(lunch.id to 1L)))
        val edited = listOf(original.copy(payload = lunch.copy(id = id(26), amount = "26")))
        val blocked = reviewer.review(later, edited, history)
        assertNotNull(blocked.rows.single().error)
        assertThrows(invalid) { reviewer.confirm(blocked, keys, approved = true, allowRepeat = keys) }
        assertNull(reviewer.review(later.copy(namespace = "other"), edited, history).rows.single().error)
        val repeated = listOf(original, edited.first().copy(key = "other"))
        assertTrue(reviewer.review(session, repeated).rows.all { it.error != null })
    }

    @Test
    fun duplicateRowsInOneBatchAndRepeatedTargetIdsAreNotSilentlyMerged() {
        val copy = rows.first().copy(key = "Another", payload = lunch.copy(id = id(80)))
        val review = reviewer.review(session, listOf(rows.first(), copy))
        assertTrue(review.rows.all { it.possibleDuplicate })
        val both = setOf("Lunch", "Another")
        assertThrows(invalid) { reviewer.confirm(review, both, approved = true) }
        val sameId = reviewer.review(session, listOf(rows.first(), copy.copy(payload = lunch)))
        assertThrows(invalid) { reviewer.confirm(sameId, both, approved = true, allowRepeat = both) }
    }

    @Test
    fun revalidateCurrentCatalogAndWholeBatchBeforeOfferingAWrite() {
        val stale = FinanceLedger(space, listOf(cash.copy(archived = true)), categories).importReview()
        assertThrows(invalid) { stale.plan(command(), emptyList(), ::checkBalances) }
        assertThrows(ArithmeticException::class.java) {
            reviewer.plan(command(), emptyList()) { throw ArithmeticException("balance overflow") }
        }
        assertThrows(invalid) { Receipt(command(), mapOf(lunch.id to 1L)) }
    }

    @Test
    fun undoChecksExactIdsRevisionsAvailabilityDependenciesAndNewOverflow() {
        val receipt = receipt()
        val current = mapOf(lunch.id to Current(1), bus.id to Current(2), id(999) to Current(3))
        val undo = reviewer.undo(receipt, current) { ids -> assertEquals(setOf(lunch.id, bus.id), ids) }
        assertEquals(receipt.revisions, undo.expectedRevisions)
        for (state in listOf(Current(3), Current(1, active = false), Current(1, hasDependents = true))) {
            assertThrows(invalid) { reviewer.undo(receipt, current + (lunch.id to state)) {} }
        }
        assertThrows(invalid) { reviewer.undo(receipt, current - bus.id) {} }
        assertThrows(invalid) { reviewer.undo(receipt.copy(undone = true), current) {} }
        assertThrows(ArithmeticException::class.java) {
            reviewer.undo(receipt, current) { throw ArithmeticException("reversal would overflow") }
        }
    }

    @Test
    fun manualAndStructuredDraftsUseTheSameRulesWithoutAutomaticApproval() {
        for (source in Source.entries) {
            val review = reviewer.review(session.copy(source = source), rows)
            assertNull(reviewer.confirm(review, picked, approved = false))
            val cmd = reviewer.confirm(review, picked, approved = true)!!
            assertEquals(source, cmd.session.source)
            assertEquals(2, cmd.items.size)
        }
    }

    @Test
    fun secondAdapterPreservesLiteralUserLabelsWithoutInventingMissingValues() {
        data class Label(val id: UUID, val text: String)
        val core = ImportReview<Label, Label>(space, "MENTAL", { require(it.text.isNotBlank()); it },
            { it.id }, { it.text })
        val batch = session.copy(domain = "MENTAL", source = Source.STRUCTURED, fileHash = null)
        val review = core.review(batch, listOf(Draft("label", Label(id(88), "Calm")), Draft("empty", Label(id(89), ""))))
        assertNotNull(review.rows.last().error)
        val command = core.confirm(review, setOf("label"), approved = true)!!
        assertEquals("Calm", command.items.single().value.text)
        assertTrue(core.plan(command, emptyList()) {} is Ready)
    }

    @Test
    fun callerCannotMutateTheReviewedRowsOrTheCommittedRevisions() {
        val review = preview()
        val cmd = command()
        val revisions = mutableMapOf(lunch.id to 1L, bus.id to 2L)
        val receipt = Receipt(cmd, revisions)
        revisions.clear()
        assertEquals(2, receipt.revisions.size)
        assertThrows(UnsupportedOperationException::class.java) { (review.rows as MutableList).clear() }
        assertThrows(UnsupportedOperationException::class.java) { (cmd.items as MutableList).clear() }
    }

    @Test
    fun actualLedgerReprojectionProtectsUndoFromLaterCredit() {
        val cmd = command()
        val targets = cmd.items.map { it.value }
        val laterCredit = FinanceLedger.Entry(id(82), space, Kind.INCOME,
            Long.MAX_VALUE - cash.openingBalanceMinor + 2900, "CNY", day.plusDays(4), cash.id, id(5))
        val posted = targets + laterCredit
        checkBalances(posted)
        val current = mapOf(lunch.id to Current(1), bus.id to Current(2))
        assertThrows(ArithmeticException::class.java) {
            reviewer.undo(receipt(), current) { ids -> checkBalances(posted.filterNot { it.id in ids }) }
        }
    }
}
