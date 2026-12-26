package com.unravel.lifelab.nativeapp

import com.unravel.lifelab.nativeapp.FinanceLedger.Account
import com.unravel.lifelab.nativeapp.FinanceLedger.Category
import com.unravel.lifelab.nativeapp.FinanceLedger.Entry
import com.unravel.lifelab.nativeapp.FinanceLedger.Kind.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.time.LocalDate
import java.util.UUID

class FinanceLedgerTest {
    private fun id(n: Long) = UUID(0, n)
    private val space = id(1)
    private val start = LocalDate.of(2026, 12, 1)
    private val end = start.plusMonths(1)
    private val bank = Account(id(10), space, "Bank", "CNY", 100000, start)
    private val cash = Account(id(11), space, "Cash", "CNY", 50000, start)
    private val wallet = Account(id(12), space, "E-wallet", "CNY", 50000, start)
    private val yen = Account(id(13), space, "Cash", "JPY", 500, start)
    private val salary = Category(id(20), space, "Pay", INCOME)
    private val food = Category(id(21), space, "Food", EXPENSE)
    private val travel = Category(id(22), space, "Transport", EXPENSE)
    private val daily = Category(id(23), space, "Daily", EXPENSE)
    private val other = Category(id(24), space, "Other", EXPENSE)
    private val accounts = listOf(bank, cash, wallet, yen)
    private val categories = listOf(salary, food, travel, daily, other)
    private fun ledger(a: List<Account> = accounts, c: List<Category> = categories) = FinanceLedger(space, a, c)
    private val income = Entry(id(30), space, INCOME, 320000, "CNY", start, bank.id, salary.id)
    private val transfer = Entry(id(31), space, TRANSFER, 30000, "CNY", start, bank.id, destinationId = cash.id)
    private fun spend(n: Long, amount: Long, account: Account = cash, category: Category = food) =
        Entry(id(n), space, EXPENSE, amount, account.currency, start, account.id, category.id)

    @Test
    fun exactAmountsAndIsoScales() {
        fun parse(s: String, code: String = "CNY") = FinanceLedger.parseMinor(s, code)
        assertEquals(30L, parse("0.10") + parse("0.2"))
        assertEquals(1L, parse("0.001", "KWD"))
        assertEquals(7L, parse("7", "JPY"))
        assertEquals(Long.MAX_VALUE, parse("92233720368547758.07"))
        for (s in listOf("", " ", "0", "0.00", "-1", "+1", "1.", ".5", "0.001", "1.000",
            "1e3", "NaN", "1,000", "١٢", "1 ".repeat(100), "92233720368547758.08")) {
            assertThrows(IllegalArgumentException::class.java) { parse(s) }
        }
        for (code in listOf("cny", "ZZZ", "XXX", "JPY", "")) {
            assertThrows(IllegalArgumentException::class.java) { parse("2.1", code) }
        }
    }

    @Test
    fun approvedFinanceFixtureReconcilesAllThreeAccountsAndCategories() {
        val entries = listOf(income, transfer, spend(32, 4800), spend(33, 19200),
            spend(34, 12000, wallet), spend(35, 400, wallet, travel), spend(36, 1600, wallet, travel),
            spend(37, 12400, cash, travel), spend(38, 11600, cash, daily),
            spend(39, 400, bank, daily), spend(40, 9600, bank, other))
        val totals = ledger().overview(entries, start, end)
        val cny = totals.getValue("CNY")
        assertEquals(mapOf(bank.id to 380000L, cash.id to 32000L, wallet.id to 36000L), cny.balances)
        assertEquals(448000L, cny.assetsMinor)
        assertEquals(320000L, cny.incomeMinor)
        assertEquals(72000L, cny.expenseMinor)
        assertEquals(248000L, cny.netMinor)
        assertEquals(mapOf(food.id to 36000L, travel.id to 14400L, daily.id to 12000L,
            other.id to 9600L), cny.spendingByCategory)
        assertEquals(28000L, 100000L - cny.expenseMinor)
        assertEquals(totals, ledger().overview(entries.reversed(), start, end))
        assertEquals(500L, totals.getValue("JPY").assetsMinor)
    }

    @Test
    fun bothEffectsComeFromOneTransferAndNeverAffectCashFlow() {
        val ledger = ledger()
        assertEquals(mapOf(bank.id to -30000L, cash.id to 30000L), ledger.effects(transfer))
        val cny = ledger.overview(listOf(transfer), start, end).getValue("CNY")
        assertEquals(200000L, cny.assetsMinor)
        assertEquals(0L, cny.incomeMinor)
        assertEquals(0L, cny.expenseMinor)
        assertEquals(emptyMap<UUID, Long>(), cny.spendingByCategory)
    }

    @Test
    fun badAmountsDatesScopeAccountAndCategoryFailBeforeEffects() {
        val ledger = ledger()
        for (bad in listOf(income.copy(amountMinor = 0), income.copy(amountMinor = Long.MIN_VALUE),
            income.copy(effectiveDate = start.minusDays(1)), income.copy(spaceId = id(200)),
            income.copy(categoryId = food.id), income.copy(categoryId = null), income.copy(categoryId = id(99)),
            income.copy(accountId = id(99)), income.copy(currency = "JPY"), income.copy(destinationId = cash.id),
            transfer.copy(destinationId = bank.id), transfer.copy(destinationId = null),
            transfer.copy(destinationId = yen.id), transfer.copy(categoryId = salary.id))) {
            assertThrows(IllegalArgumentException::class.java) { ledger.effects(bad) }
        }
        val later = ledger(listOf(bank, cash.copy(openingAsOf = start.plusDays(1))))
        assertThrows(IllegalArgumentException::class.java) { later.effects(transfer) }
    }

    @Test
    fun rejectDuplicateIdsForeignCatalogsAndInvalidDefinitions() {
        val bad = IllegalArgumentException::class.java
        assertThrows(bad) { ledger(accounts + bank) }
        assertThrows(bad) { ledger(c = categories + food) }
        assertThrows(bad) { ledger(listOf(cash.copy(spaceId = id(99)))) }
        assertThrows(bad) { ledger(c = listOf(food.copy(spaceId = id(99)))) }
        assertThrows(bad) { ledger(listOf(cash.copy(name = " "))) }
        assertThrows(bad) { ledger(listOf(cash.copy(currency = "XXX"))) }
        assertThrows(bad) { ledger(c = listOf(food.copy(name = ""))) }
        assertThrows(bad) { ledger(c = listOf(food.copy(kind = TRANSFER))) }
        assertThrows(bad) { ledger().overview(listOf(income, income), start, end) }
        assertThrows(bad) { ledger().overview(emptyList(), start, start) }
    }

    @Test
    fun archivedHistoryRemainsVisibleButNewActivityIsBlocked() {
        val history = ledger(listOf(bank.copy(archived = true), cash), listOf(food.copy(archived = true)))
        val purchase = spend(33, 490)
        val month = history.overview(listOf(transfer, purchase), start, end).getValue("CNY")
        assertEquals(70000L, month.balances.getValue(bank.id))
        assertEquals(149510L, month.assetsMinor)
        assertThrows(IllegalArgumentException::class.java) { history.effects(transfer) }
        assertThrows(IllegalArgumentException::class.java) { history.effects(purchase) }
    }

    @Test
    fun cutoffBalancesIncludePriorEventsButFlowOnlyUsesHalfOpenInterval() {
        val ledger = ledger(accounts + cash.copy(id = id(70), currency = "USD", openingAsOf = end))
        val entries = listOf(income, spend(33, 1, yen).copy(effectiveDate = start.plusDays(1)),
            spend(34, 5000).copy(effectiveDate = end), transfer.copy(effectiveDate = end.minusDays(1)))
        val report = ledger.overview(entries, start.plusDays(1), end)
        assertEquals(setOf("CNY", "JPY"), report.keys)
        assertEquals(520000L, report.getValue("CNY").assetsMinor)
        assertEquals(0L, report.getValue("CNY").netMinor)
        assertEquals(499L, report.getValue("JPY").assetsMinor)
        assertEquals(-1L, report.getValue("JPY").netMinor)
    }

    @Test
    fun overflowCannotWrapBalancesFlowsOrCurrencyTotals() {
        val huge = bank.copy(openingBalanceMinor = Long.MAX_VALUE)
        val error = ArithmeticException::class.java
        assertThrows(error) { ledger(listOf(huge)).overview(listOf(income), start, end) }
        assertThrows(error) { ledger(listOf(huge, cash)).overview(emptyList(), start, end) }
        val floor = cash.copy(openingBalanceMinor = Long.MIN_VALUE)
        assertThrows(error) { ledger(listOf(floor)).overview(listOf(spend(35, 1)), start, end) }
        val offset = bank.copy(openingBalanceMinor = Long.MIN_VALUE)
        val credits = listOf(income.copy(amountMinor = Long.MAX_VALUE), income.copy(id = id(100)))
        assertThrows(error) { ledger(listOf(offset)).overview(credits, start, end) }
    }

    @Test
    fun removingEarlierDebitMayOverflowAfterLaterCredit() {
        val debit = spend(43, 25, bank)
        val credit = income.copy(amountMinor = Long.MAX_VALUE - 100000L + 25, effectiveDate = end.minusDays(1))
        val ledger = ledger(listOf(bank))
        assertEquals(Long.MAX_VALUE, ledger.overview(listOf(debit, credit), start, end).getValue("CNY").assetsMinor)
        assertThrows(ArithmeticException::class.java) { ledger.overview(listOf(credit), start, end) }
    }

    @Test
    fun laterDebitCannotHideCurrencyOverflowAtAnEarlierDailyCutoff() {
        val max = bank.copy(openingBalanceMinor = Long.MAX_VALUE - 1)
        val one = cash.copy(openingBalanceMinor = 1)
        val credit = income.copy(amountMinor = 1, accountId = cash.id)
        val debit = spend(90, 1).copy(effectiveDate = start.plusDays(1))
        assertThrows(ArithmeticException::class.java) {
            ledger(listOf(max, one)).overview(listOf(credit, debit), start, end)
        }
    }

    @Test
    fun accountOpeningAloneCanOverflowBeforeLaterCorrection() {
        val max = bank.copy(openingBalanceMinor = Long.MAX_VALUE)
        val one = cash.copy(openingBalanceMinor = 1, openingAsOf = start.plusDays(1))
        val debit = spend(91, 1).copy(effectiveDate = start.plusDays(2))
        assertThrows(ArithmeticException::class.java) {
            ledger(listOf(max, one)).overview(listOf(debit), start, end)
        }
    }

    @Test
    fun sameDayTransfersAtLongLimitDoNotDependOnInputOrder() {
        val max = bank.copy(openingBalanceMinor = Long.MAX_VALUE)
        val zero = cash.copy(openingBalanceMinor = 0)
        val back = transfer.copy(id = id(92), accountId = cash.id, destinationId = bank.id)
        val core = ledger(listOf(max, zero))
        for (rows in listOf(listOf(back, transfer), listOf(transfer, back))) {
            assertEquals(Long.MAX_VALUE, core.overview(rows, start, end).getValue("CNY").assetsMinor)
        }
    }
}
