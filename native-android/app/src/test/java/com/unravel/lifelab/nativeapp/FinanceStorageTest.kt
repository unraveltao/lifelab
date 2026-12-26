package com.unravel.lifelab.nativeapp

import com.unravel.lifelab.nativeapp.FinanceLedger.Kind.EXPENSE
import com.unravel.lifelab.nativeapp.ImportReview.Draft
import com.unravel.lifelab.nativeapp.ImportReview.Session
import com.unravel.lifelab.nativeapp.ImportReview.Source
import org.junit.Assert.*
import org.junit.Test
import java.math.BigDecimal
import java.time.LocalDate
import java.util.UUID

class FinanceStorageTest {
    private fun id(n: Long) = UUID(0, n)
    private val day = LocalDate.of(1969, 12, 31)
    private val space = id(1)
    private val account = FinanceLedger.Account(id(2), space, "Cash", "CNY", -10, day)
    private val category = FinanceLedger.Category(id(3), space, "Food", EXPENSE)
    private val ledger = FinanceLedger(space, listOf(account), listOf(category))
    private val draft = FinanceDraft(id(4), EXPENSE, "0.10", "CNY", day.toString(), account.id, category.id)
    private val session = Session(id(5), space, "FINANCE", Source.CSV, "bank", "a".repeat(64))
    private val adapter = ledger.importReview()
    private val entry = FinanceLedger.Entry(draft.id, space, EXPENSE, 10, "CNY", day, account.id, category.id)
    private val first = FinanceRevision(entry, "杯 🥤", 1, false, 42)

    @Test fun fixedScalesAndEpochDaysDoNotDependOnLocale() {
        assertEquals(10L, FinanceLedger.parseMinor("0.10", "CNY"))
        assertEquals(500L, FinanceLedger.parseMinor("500", "JPY"))
        assertEquals(12L, FinanceLedger.parseMinor("0.012", "KWD"))
        for (code in listOf("EUR", "USD")) assertEquals(200L, FinanceLedger.parseMinor("2", code))
        for (code in listOf("GBP", "JPY", "eur")) {
            assertThrows(IllegalArgumentException::class.java) { FinanceLedger.parseMinor("1.00", code) }
        }
        val types = LedgerTypes()
        assertEquals(-1L, types.day(day))
        assertEquals(day, types.date(-1))
        assertEquals(space, types.uuid(types.text(space)))
        assertNull(types.uuid(types.text(null)))
    }

    @Test fun mixedBatchUsesEditedValuesForReviewAndReservesVoidedIds() {
        val second = first.copy(entry = entry.copy(id = id(6), amountMinor = 12))
        val targets = listOf(FinanceTarget(space, entry.id, session.id, "a", "bank", "one", false),
            FinanceTarget(space, id(6), session.id, "b", "bank", "two", false))
        val journal = FinanceJournal(listOf(FinanceBatch(session, 2, 42)), targets, listOf(first, second),
            listOf(first.copy(revision = 2, entry = entry.copy(amountMinor = 20)), second.copy(revision = 2, voided = true)))
        val next = session.copy(id = id(7), fileHash = "b".repeat(64))
        fun review(amount: String, external: String? = null, target: UUID = id(8)) =
            adapter.review(next, listOf(Draft("x", draft.copy(id = target, amount = amount), external)),
                journal.history()).rows.single()
        assertTrue(review("0.2").possibleDuplicate)
        assertFalse(review("0.10").possibleDuplicate)
        assertFalse(review("0.12").possibleDuplicate)
        assertNotNull(review("3", "two").error)
        assertNotNull(review("4", target = id(6)).error)
        val original = journal.receipts.getValue(session.id).command
        assertEquals(10L, original.items.first().value.amountMinor)
        assertThrows(IllegalArgumentException::class.java) { journal.checkReplay(original, emptyMap()) }
    }

    @Test fun selectedMetadataIsFrozenAndLastCalendarDayCannotEscapeProjection() {
        val targets = mutableSetOf<RecordId>(RecordId.File("00:Ab"))
        val preview = FinancePreview(adapter.review(session, listOf(Draft("x", draft))),
            mapOf("x" to FinanceDetails("午餐", targets)))
        targets.clear()
        assertEquals(RecordId.File("00:Ab"), preview.details.getValue("x").links.single())
        val book = FinanceSnapshot(space, listOf(account), listOf(category), listOf(first))
        assertEquals(-20L, book.overview(day.plusDays(1), day.plusDays(2)).getValue("CNY").assetsMinor)
        assertThrows(IllegalArgumentException::class.java) {
            book.project(add = listOf(entry.copy(id = id(20), effectiveDate = LocalDate.MAX)))
        }
    }

    @Test fun metricStorageRoundTripsScaleLabelsAndPairOrder() {
        val cases = listOf(
            MetricSpec.Numeric(null) to MetricValue.Numeric(BigDecimal("-1.2300"), null),
            MetricSpec.Pair("left", "right", "u") to MetricValue.Pair(BigDecimal("1E+7"), BigDecimal("0.010"), "u"),
            MetricSpec.Ordinal(listOf("b", "a", "A,\"β")) to MetricValue.Ordinal("A,\"β"),
            MetricSpec.Minutes to MetricValue.Minutes(Long.MAX_VALUE),
            MetricSpec.Text to MetricValue.Text("  01 文  "),
        )
        for ((spec, value) in cases) {
            val definition = MetricDefinition(id(8), space, "Recorded", spec, 3, 0)
            val row = requireNotNull(definition.observe(id(9), 3, value, day, "manual"))
            val stored = definition.storedVersion().definition()
            val restored = row.storedReading().observation(stored)
            assertEquals(spec, restored.definition.spec)
            assertEquals(value, restored.value)
            assertEquals("manual", restored.source)
            assertEquals(day, restored.observedOn)
            assertEquals(3, restored.definition.version)
        }
    }
}
