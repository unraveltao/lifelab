package com.unravel.lifelab.nativeapp

import com.unravel.lifelab.nativeapp.FinanceLedger.Account
import com.unravel.lifelab.nativeapp.FinanceLedger.Category
import com.unravel.lifelab.nativeapp.FinanceLedger.Entry
import com.unravel.lifelab.nativeapp.FinanceLedger.Kind.*
import java.time.LocalDate
import java.time.YearMonth
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class FinancePresentationTest {
    private fun id(n: Long) = UUID(0, n)
    private val space = id(1)
    private val today = LocalDate.of(2024, 2, 29)
    private val start = today.withDayOfMonth(1)
    private val cash = Account(id(2), space, "Pocket", "USD", -300, start.minusDays(2))
    private val card = cash.copy(id = id(3), name = "Card", openingBalanceMinor = 500, openingAsOf = today)
    private val yen = cash.copy(id = id(4), name = "Yen", currency = "JPY")
    private val food = Category(id(5), space, "Lunch", EXPENSE)
    private val pay = Category(id(6), space, "Pay", INCOME)
    private val purchase = Entry(id(7), space, EXPENSE, 105, "USD", start, cash.id, food.id)
    private val move = Entry(id(8), space, TRANSFER, 200, "USD", today, cash.id, destinationId = card.id)
    private val salary = purchase.copy(id = id(9), kind = INCOME, categoryId = pay.id, amountMinor = 600)
    private val later = salary.copy(id = id(10), effectiveDate = today.plusDays(1))
    private val book = FinanceSnapshot(space, listOf(cash, card, yen), listOf(food, pay), listOf(
        FinanceRevision(purchase, "午餐", 1, false, 1),
        FinanceRevision(move, null, 1, false, 2),
        FinanceRevision(salary.copy(effectiveDate = start.minusDays(1)), null, 1, false, 3),
        FinanceRevision(later, "Bonus", 1, false, 4),
        FinanceRevision(salary.copy(id = id(11)), null, 2, true, 5),
    ))

    @Test fun openingAcceptsExactSignedRangeWithoutRounding() {
        assertEquals(Long.MIN_VALUE, openingMinor("-92233720368547758.08", "USD"))
        assertEquals(Long.MAX_VALUE, openingMinor("+9223372036854775.807", "KWD"))
        assertEquals(0L, openingMinor("-0.00", "EUR"))
        assertEquals(-25L, openingMinor("-25", "JPY"))
        listOf("1.001", "1e3", "", "-", "1,2", "+-1", "92233720368547758.08").forEach {
            assertThrows(IllegalArgumentException::class.java) { openingMinor(it, "CNY") }
        }
        assertThrows(IllegalArgumentException::class.java) { openingMinor("1.0", "JPY") }
        assertEquals("-92233720368547758.08 USD", money(Long.MIN_VALUE, "USD"))
        assertEquals("+0.012 KWD", money(12, "KWD", signed = true))
        assertEquals("2.00 USD", move.displayAmount())
        assertEquals("-1.05 USD", purchase.displayAmount())
    }

    @Test fun monthClosesByCalendarDayWithOpeningsAndNoDoubleCount() {
        val period = book.period(YearMonth.from(today), today)
        val usd = period.totals.getValue("USD")
        assertEquals(695L, usd.assetsMinor)
        assertEquals(-105L, usd.netMinor)
        assertEquals(0L, usd.incomeMinor)
        assertEquals(-300L, period.totals.getValue("JPY").assetsMinor)
        assertEquals(List(28) { 195L } + 695L, period.dailyAssets.getValue("USD"))
        assertEquals(listOf(move, purchase), period.recent.map { it.entry })
        assertEquals(195L, book.period(YearMonth.from(today), start).totals.getValue("USD").assetsMinor)
        assertEquals(1295L, book.period(YearMonth.from(later.effectiveDate), today).totals.getValue("USD").assetsMinor)
    }

    @Test fun seriesStartsAtTheFirstActualOpeningAndOmitsUnopenedCurrencies() {
        val opening = card.copy(openingAsOf = today.minusDays(1))
        val future = yen.copy(openingAsOf = today.plusDays(1))
        val snapshot = FinanceSnapshot(space, listOf(opening, future), emptyList(), emptyList())
        val period = snapshot.period(YearMonth.from(today), today)
        assertEquals(mapOf("USD" to listOf(500L, 500L)), period.dailyAssets)
        assertFalse(period.totals.containsKey("JPY"))
    }

    @Test fun searchMatchesBothTransferLegsAndKeepsVoidsSeparate() {
        val index = FinanceIndex(book)
        fun rows(filter: PostingFilter) = index.groups(filter).values.flatten().map { it.entry }
        assertEquals(listOf(move), rows(PostingFilter(query = " cArD ")))
        assertEquals(listOf(move), rows(PostingFilter(kind = TRANSFER, accountId = cash.id)))
        assertEquals(listOf(move), rows(PostingFilter(accountId = card.id)))
        assertEquals(listOf(purchase), rows(PostingFilter(query = "lunch")))
        assertEquals(listOf(purchase), rows(PostingFilter(query = "午餐")))
        assertEquals(listOf(later.effectiveDate, today, start, start.minusDays(1)), index.groups(PostingFilter()).keys.toList())
        assertEquals(id(11), rows(PostingFilter(voided = true)).single().id)
    }

    @Test fun revisionReviewExcludesSelfVoidsAndMemoOnlyChanges() {
        assertFalse(book.requiresRepeat(purchase, purchase))
        assertFalse(book.requiresRepeat(salary, purchase))
        assertTrue(book.requiresRepeat(later.copy(id = purchase.id), purchase))
        assertTrue(book.requiresRepeat(later.copy(id = id(11)), null))
    }

    @Test fun changesClearIncompatibleChoicesAndRetainUserText() {
        val edit = TransactionFields.from(book.current.first())
        val transfer = edit.changeKind(TRANSFER).copy(destinationId = card.id)
        assertNull(transfer.categoryId)
        assertNull(transfer.changeKind(INCOME).destinationId)
        assertNull(transfer.changeAccount(card.id).destinationId)
        assertNull(transfer.changeCurrency("JPY").accountId)
        assertNull(transfer.changeCurrency("JPY").destinationId)
        assertEquals("午餐", transfer.memo)
        assertEquals("1.05", edit.amount)
        assertEquals(start.toString(), edit.date)
    }

    @Test fun overviewSettlesLargeSameDayChangesBeforeConvertingToMinorUnits() {
        val opening = cash.copy(openingBalanceMinor = Long.MIN_VALUE, openingAsOf = start)
        val second = card.copy(openingBalanceMinor = Long.MAX_VALUE, openingAsOf = start)
        val third = second.copy(id = id(12))
        val snapshot = FinanceSnapshot(space, listOf(second, third, opening), emptyList(), emptyList())
        val daily = snapshot.period(YearMonth.from(start), today).dailyAssets.getValue("USD")
        assertEquals(List(29) { Long.MAX_VALUE - 1 }, daily)
    }

    @Test fun accountSuggestionIsUnambiguousAndNeverSelectsAnArchivedAccount() {
        val archived = card.copy(archived = true)
        val index = FinanceIndex(FinanceSnapshot(space, listOf(cash, archived), emptyList(), emptyList()))
        assertEquals(cash, index.suggestedAccount(null))
        assertNull(index.suggestedAccount(archived.id))
        assertEquals(listOf(cash.id), index.accountIds("USD"))
        assertEquals(listOf(yen.id), FinanceIndex(book).accountIds("JPY"))
        assertEquals(listOf(food.id), FinanceIndex(book).categoryIds(EXPENSE))
        assertTrue(FinanceIndex(book).categoryIds(TRANSFER).isEmpty())
        assertNull(FinanceIndex(book).suggestedAccount(null))
        assertEquals(card, FinanceIndex(book).suggestedAccount(card.id))
    }

    @Test fun pinnedReadingsRequireTheCurrentVersionAndAnActualObservationByToday() {
        val old = MetricDefinition(id(20), space, "Distance", MetricSpec.Numeric("km"), pinOrder = 0)
        val current = old.revise(MetricSpec.Numeric("m")).display("Walk", 0)
        val past = requireNotNull(old.observe(id(21), old.version, MetricValue.Numeric("1".toBigDecimal(), "km"), start, "manual"))
        val future = requireNotNull(current.observe(id(22), current.version, MetricValue.Numeric("9".toBigDecimal(), "m"),
            today.plusDays(1), "manual"))
        val now = requireNotNull(current.observe(id(23), current.version, MetricValue.Numeric("8.00".toBigDecimal(), "m"),
            today, "manual"))
        val snapshot = MetricSnapshot(listOf(current), listOf(past, future))
        assertTrue(snapshot.pinnedReadings(today).isEmpty())
        val withCurrent = snapshot.copy(observations = snapshot.observations + now)
        assertEquals(listOf("Walk" to "8.00 m · $today"), withCurrent.pinnedReadings(today))
        assertTrue(withCurrent.copy(definitions = listOf(current.archive(true))).pinnedReadings(today).isEmpty())
    }
}
