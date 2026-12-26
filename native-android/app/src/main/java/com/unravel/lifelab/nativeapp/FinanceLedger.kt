package com.unravel.lifelab.nativeapp

import java.math.BigInteger
import java.time.LocalDate
import java.util.UUID

/** A single space's account and category catalog. Caller supplies only posted events. */
internal class FinanceLedger(
    val spaceId: UUID,
    accounts: Collection<Account>,
    categories: Collection<Category>,
) {
    enum class Kind { INCOME, EXPENSE, TRANSFER }
    enum class AccountType { CASH, BANK, E_WALLET, CREDIT, OTHER }
    enum class CategoryIcon { FOOD, TRANSPORT, HOUSING, SHOPPING, EDUCATION, HEALTH, ENTERTAINMENT, OTHER }

    data class Account(
        val id: UUID,
        val spaceId: UUID,
        val name: String,
        val currency: String,
        val openingBalanceMinor: Long,
        val openingAsOf: LocalDate,
        val archived: Boolean = false,
        val accountType: AccountType? = null,
    )

    data class Category(
        val id: UUID,
        val spaceId: UUID,
        val name: String,
        val kind: Kind,
        val archived: Boolean = false,
        val icon: CategoryIcon? = null,
    )

    data class Entry(
        val id: UUID,
        val spaceId: UUID,
        val kind: Kind,
        val amountMinor: Long,
        val currency: String,
        val effectiveDate: LocalDate,
        val accountId: UUID,
        val categoryId: UUID? = null,
        val destinationId: UUID? = null,
    )

    data class Totals(
        val balances: Map<UUID, Long>,
        val assetsMinor: Long,
        val incomeMinor: Long,
        val expenseMinor: Long,
        val spendingByCategory: Map<UUID, Long>,
    ) {
        val netMinor: Long get() = Math.subtractExact(incomeMinor, expenseMinor)
    }

    private val accounts = accounts.associateBy { it.id }
    private val categories = categories.associateBy { it.id }

    init {
        require(this.accounts.size == accounts.size && this.categories.size == categories.size) {
            "Duplicate catalog ID"
        }
        for (account in accounts) {
            require(account.spaceId == spaceId && account.name.isNotBlank()) { "Invalid account" }
            scale(account.currency)
        }
        for (category in categories) {
            require(category.spaceId == spaceId && category.name.isNotBlank() && category.kind != Kind.TRANSFER) {
                "Invalid category"
            }
        }
    }

    /** Validate a new posting. A transfer always yields both effects or neither. */
    fun effects(entry: Entry): Map<UUID, Long> = effects(entry, historical = false)

    private fun effects(entry: Entry, historical: Boolean): Map<UUID, Long> {
        require(entry.spaceId == spaceId && entry.amountMinor > 0) { "Invalid space or amount" }
        fun checkAccount(id: UUID) {
            val account = requireNotNull(accounts[id]) { "Unknown account" }
            require(historical || !account.archived) { "Archived account" }
            require(account.currency == entry.currency) { "Currency mismatch" }
            require(entry.effectiveDate >= account.openingAsOf) { "Date before account opening" }
        }

        checkAccount(entry.accountId)
        if (entry.kind == Kind.TRANSFER) {
            val to = requireNotNull(entry.destinationId) { "Missing destination" }
            require(to != entry.accountId && entry.categoryId == null) { "Invalid transfer" }
            checkAccount(to)
            return mapOf(entry.accountId to -entry.amountMinor, to to entry.amountMinor)
        }

        require(entry.destinationId == null) { "Unexpected destination" }
        val category = requireNotNull(categories[entry.categoryId]) { "Missing or unknown category" }
        require(category.kind == entry.kind && (historical || !category.archived)) { "Unavailable category" }
        return mapOf(entry.accountId to if (entry.kind == Kind.INCOME) entry.amountMinor else -entry.amountMinor)
    }

    /**
     * Assets at the exclusive cutoff include prior history and archived balances.
     * Flow includes only [start, endExclusive). Inputs are dated, so settle a day
     * together without imposing an arbitrary order on same-day transfers.
     */
    fun overview(posted: Collection<Entry>, start: LocalDate, endExclusive: LocalDate): Map<String, Totals> {
        require(start < endExclusive) { "Empty period" }
        val seen = mutableSetOf<UUID>()
        val openings = accounts.values.filter { it.openingAsOf < endExclusive }.groupBy { it.openingAsOf }
        val balances = mutableMapOf<UUID, Long>()
        val assets = mutableMapOf<String, BigInteger>()
        val income = mutableMapOf<String, Long>()
        val spending = mutableMapOf<String, Long>()
        val byCategory = mutableMapOf<String, MutableMap<UUID, Long>>()

        val days = posted.groupBy { it.effectiveDate }
        for (date in (days.keys + openings.keys).sorted()) {
            val changes = mutableMapOf<UUID, BigInteger>()
            for (account in openings[date].orEmpty()) {
                changes[account.id] = BigInteger.valueOf(account.openingBalanceMinor)
            }
            for (entry in days[date].orEmpty()) {
                require(seen.add(entry.id)) { "Duplicate entry ID" }
                val legs = effects(entry, historical = true)
                if (date >= endExclusive) continue
                for ((id, amount) in legs) {
                    changes[id] = (changes[id] ?: BigInteger.ZERO) + BigInteger.valueOf(amount)
                }
                if (date < start || entry.kind == Kind.TRANSFER) continue
                val currency = entry.currency
                if (entry.kind == Kind.INCOME) {
                    income[currency] = Math.addExact(income[currency] ?: 0L, entry.amountMinor)
                } else {
                    spending[currency] = Math.addExact(spending[currency] ?: 0L, entry.amountMinor)
                    val category = requireNotNull(entry.categoryId)
                    val amounts = byCategory.getOrPut(currency) { mutableMapOf() }
                    amounts[category] = Math.addExact(amounts[category] ?: 0L, entry.amountMinor)
                }
            }
            val affected = mutableSetOf<String>()
            for ((id, change) in changes) {
                balances[id] = (BigInteger.valueOf(balances[id] ?: 0L) + change).checkedLong()
                val currency = accounts.getValue(id).currency
                assets[currency] = (assets[currency] ?: BigInteger.ZERO) + change
                affected.add(currency)
            }
            // Check every daily cutoff, after both legs of all transfers have settled.
            for (currency in affected) assets.getValue(currency).checkedLong()
        }
        return balances.keys.groupBy { accounts.getValue(it).currency }.mapValues { (currency, ids) ->
            val amounts = ids.associateWith { balances.getValue(it) }
            Totals(
                amounts, assets.getValue(currency).checkedLong(),
                income[currency] ?: 0L, spending[currency] ?: 0L, byCategory[currency].orEmpty(),
            )
        }
    }

    companion object {
        private val decimal = Regex("[0-9]+(?:[.][0-9]+)?")

        // Schema 8 minor units are independent of the device's currency data.
        fun scale(code: String): Int = when (code) {
            "CNY", "USD", "EUR" -> 2
            "JPY" -> 0
            "KWD" -> 3
            else -> throw IllegalArgumentException("Unsupported currency")
        }

        /** The adapter supplies an unsigned decimal string after explicit direction mapping. */
        fun parseMinor(text: String, currency: String): Long {
            require(text.length in 1..32 && decimal.matches(text)) { "Invalid decimal amount" }
            val digits = scale(currency)
            val fraction = text.substringAfter('.', "")
            require(fraction.length <= digits) { "Excess precision" }
            val units = (text.substringBefore('.') + fraction.padEnd(digits, '0')).toLongOrNull()
            require(units != null && units > 0) { "Amount must fit a positive Long" }
            return units
        }

        private fun BigInteger.checkedLong(): Long {
            if (bitLength() > 63) throw ArithmeticException("Balance exceeds signed minor-unit range")
            return toLong()
        }
    }
}
