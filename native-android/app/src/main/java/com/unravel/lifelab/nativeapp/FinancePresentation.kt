package com.unravel.lifelab.nativeapp

import com.unravel.lifelab.nativeapp.FinanceLedger.Entry
import com.unravel.lifelab.nativeapp.FinanceLedger.Kind
import java.math.BigDecimal
import java.math.BigInteger
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

internal val financeCurrencies = listOf("CNY", "USD", "EUR", "JPY", "KWD")
internal val financeMonthFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("MMMM uuuu", Locale.ENGLISH)

internal fun Enum<*>.financeLabel(): String = when (this) {
    FinanceLedger.AccountType.E_WALLET -> "E-wallet"
    ImportReview.Source.CSV, ImportReview.Source.JSON, ImportReview.Source.XLSX -> name
    else -> name.lowercase(Locale.ROOT).replaceFirstChar { it.uppercaseChar() }
}

private val signedDecimal = Regex("[+-]?[0-9]+(?:[.][0-9]+)?")

internal fun openingMinor(text: String, currency: String): Long {
    val scale = FinanceLedger.scale(currency)
    require(text.length in 1..32 && signedDecimal.matches(text))
    require(text.substringAfter('.', "").length <= scale)
    return requireNotNull(BigDecimal(text).movePointRight(scale).toPlainString().toLongOrNull())
}

internal fun decimalAmount(minor: Long, currency: String): String =
    BigDecimal.valueOf(minor, FinanceLedger.scale(currency)).toPlainString()

internal fun money(minor: Long, currency: String, signed: Boolean = false): String {
    val sign = if (signed && minor > 0) "+" else ""
    return sign + decimalAmount(minor, currency) + " " + currency
}

internal fun Entry.displayAmount(): String = when (kind) {
    Kind.INCOME -> money(amountMinor, currency, signed = true)
    Kind.EXPENSE -> money(-amountMinor, currency)
    Kind.TRANSFER -> money(amountMinor, currency)
}

internal data class FinancePeriod(
    val through: LocalDate,
    val totals: Map<String, FinanceLedger.Totals>,
    val dailyAssets: Map<String, List<Long>>,
    val recent: List<FinanceRevision>,
)

private val newestPosting = compareByDescending<FinanceRevision> { it.entry.effectiveDate }
    .thenByDescending { it.changedAt }.thenBy { it.entry.id }

/** The current month stops today. Later months explicitly show projected balances. */
internal fun FinanceSnapshot.period(month: YearMonth, today: LocalDate): FinancePeriod {
    val start = month.atDay(1)
    val through = if (month == YearMonth.from(today)) today else minOf(month.atEndOfMonth(), LocalDate.MAX.minusDays(1))
    val totals = overview(start, through.plusDays(1)).toSortedMap()
    val rows = current.filter { !it.voided && it.entry.effectiveDate in start..through }.sortedWith(newestPosting)

    // Work back from the ledger's closing balances. Settle whole days before converting to Long.
    val changes = totals.keys.associateWith { Array(through.dayOfMonth) { BigInteger.ZERO } }
    fun effect(currency: String, date: LocalDate, amount: Long) {
        val series = changes.getValue(currency)
        series[date.dayOfMonth - 1] += BigInteger.valueOf(amount)
    }
    val firstDay = mutableMapOf<String, LocalDate>()
    for (account in accounts) {
        val earliest = firstDay[account.currency]
        if (earliest == null || account.openingAsOf < earliest) firstDay[account.currency] = account.openingAsOf
        if (account.openingAsOf in start..through) effect(account.currency, account.openingAsOf, account.openingBalanceMinor)
    }
    for (row in rows) with(row.entry) {
        when (kind) {
            Kind.INCOME -> effect(currency, effectiveDate, amountMinor)
            Kind.EXPENSE -> effect(currency, effectiveDate, -amountMinor)
            Kind.TRANSFER -> Unit
        }
    }
    val daily = totals.mapValues { (currency, total) ->
        var balance = BigInteger.valueOf(total.assetsMinor)
        val days = changes.getValue(currency)
        val first = maxOf(start, firstDay.getValue(currency)).dayOfMonth - 1
        (days.lastIndex downTo first).map { index ->
            check(balance.bitLength() <= 63)
            val end = balance.toLong()
            balance -= days[index]
            end
        }.asReversed()
    }
    return FinancePeriod(through, totals, daily, rows.take(5))
}

internal data class PostingFilter(
    val query: String = "",
    val kind: Kind? = null,
    val accountId: UUID? = null,
    val voided: Boolean = false,
)

internal class FinanceIndex(val book: FinanceSnapshot) {
    private val accounts = book.accounts.associateBy { it.id }
    private val categories = book.categories.associateBy { it.id }
    private val repeatedAccounts = book.accounts.groupingBy { it.name to it.currency }.eachCount()
    private val repeatedCategories = book.categories.groupingBy { it.name to it.kind }.eachCount()
    val revisions = book.current.associateBy { it.entry.id }
    private val singleAccount = book.accounts.singleOrNull { !it.archived }
    private val availableAccounts = book.accounts.filterNot { it.archived }.groupBy({ it.currency }, { it.id })
    private val availableCategories = book.categories.filterNot { it.archived }.groupBy({ it.kind }, { it.id })

    fun suggestedAccount(filter: UUID?) =
        if (filter == null) singleAccount else accounts[filter]?.takeUnless { it.archived }

    fun accountIds(currency: String) = availableAccounts[currency].orEmpty()
    fun categoryIds(kind: Kind) = availableCategories[kind].orEmpty()

    fun account(id: UUID): String = with(accounts.getValue(id)) {
        if (repeatedAccounts.getValue(name to currency) > 1) "$name · $id" else name
    }

    fun category(id: UUID): String = with(categories.getValue(id)) {
        if (repeatedCategories.getValue(name to kind) > 1) "$name · $id" else name
    }

    fun path(entry: Entry): String = with(entry) {
        val from = account(accountId)
        if (destinationId != null) "$from → " + account(destinationId)
        else "$from · " + category(requireNotNull(categoryId))
    }

    fun groups(filter: PostingFilter): Map<LocalDate, List<FinanceRevision>> {
        val query = filter.query.trim()
        return book.current.asSequence().filter { row ->
            val entry = row.entry
            row.voided == filter.voided &&
                (filter.kind == null || filter.kind == entry.kind) &&
                (filter.accountId == null || filter.accountId == entry.accountId || filter.accountId == entry.destinationId) &&
                (query.isEmpty() || row.memo.orEmpty().contains(query, true) || path(entry).contains(query, true) ||
                    entry.displayAmount().contains(query, true) || entry.effectiveDate.toString().contains(query))
        }.sortedWith(newestPosting).groupBy { it.entry.effectiveDate }
    }
}

// Match FinanceRepository.revise. A memo-only edit does not create another posting.
internal fun FinanceSnapshot.requiresRepeat(next: Entry, old: Entry?): Boolean =
    next != old && posted.any { it.id != next.id && it.copy(id = next.id) == next }

internal data class TransactionFields(
    val kind: Kind,
    val amount: String,
    val currency: String,
    val date: String,
    val accountId: UUID?,
    val categoryId: UUID?,
    val destinationId: UUID?,
    val memo: String,
    val links: Map<RecordId, String> = emptyMap(),
) {
    fun changeKind(value: Kind) = if (kind == value) this else copy(kind = value, categoryId = null, destinationId = null)
    fun changeCurrency(code: String) = if (code == currency) this else copy(currency = code, accountId = null, destinationId = null)
    fun changeAccount(id: UUID) = copy(accountId = id, destinationId = destinationId?.takeUnless { it == id })

    fun draft(id: UUID) = FinanceDraft(id, kind, amount, currency, date, accountId, categoryId, destinationId)

    companion object {
        fun from(row: FinanceRevision) = with(row.entry) {
            TransactionFields(kind, decimalAmount(amountMinor, currency), currency, effectiveDate.toString(),
                accountId, categoryId, destinationId, row.memo.orEmpty())
        }

        fun new(account: FinanceLedger.Account?) = TransactionFields(
            Kind.EXPENSE, "", account?.currency ?: financeCurrencies.first(), LocalDate.now().toString(),
            account?.id, null, null, "",
        )
    }
}
