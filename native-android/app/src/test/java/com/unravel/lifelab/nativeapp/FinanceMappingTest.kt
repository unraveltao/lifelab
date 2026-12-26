package com.unravel.lifelab.nativeapp

import java.time.LocalDate
import java.util.Locale
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class FinanceMappingTest {
    @Test fun ambiguousDatesRequireAnExplicitOrderAndCentury() {
        val raw = "Date,Amount\n03/04/26,\"1,234\""
        val table = ReviewFiles.parse(raw.toByteArray(), ImportReview.Source.CSV).single()
        fun fields(date: ReviewDate, input: DecimalInput) =
            table.financeInputs(FinanceField.suggested(table.headers), date, input).single().fields
        val undecided = fields(ReviewDate.ISO, DecimalInput.PLAIN)
        assertEquals("03/04/26", undecided[FinanceField.DATE])
        assertEquals("1,234", undecided[FinanceField.AMOUNT])
        val dmy = fields(ReviewDate.SHORT_DAY_FIRST, DecimalInput.COMMA_GROUPS)
        assertEquals("2026-04-03", dmy[FinanceField.DATE])
        assertEquals("1234", dmy[FinanceField.AMOUNT])
        val mdy = fields(ReviewDate.SHORT_MONTH_FIRST, DecimalInput.COMMA_DECIMAL)
        assertEquals("2026-03-04", mdy[FinanceField.DATE])
        assertEquals("1.234", mdy[FinanceField.AMOUNT])
        assertThrows(IllegalArgumentException::class.java) { FinanceLedger.parseMinor(mdy.getValue(FinanceField.AMOUNT), "CNY") }
        assertEquals(1234L, FinanceLedger.parseMinor(mdy.getValue(FinanceField.AMOUNT), "KWD"))
    }

    private val space = UUID.randomUUID()
    private val date = LocalDate.of(2026, 12, 26)
    private val cash = FinanceLedger.Account(UUID.randomUUID(), space, "Cash", "CNY", 0, date)
    private val yen = cash.copy(id = UUID.randomUUID(), currency = "JPY")
    private val food = FinanceLedger.Category(UUID.randomUUID(), space, "Food", FinanceLedger.Kind.EXPENSE)
    private val accounts = listOf(cash, yen)
    private val categories = listOf(food)
    private val review = FinanceLedger(space, accounts, categories).importReview()
    private fun preview(table: ReviewTable, inputs: List<FinanceInput>) = review.review(
        ImportReview.Session(UUID.randomUUID(), space, "FINANCE", table.source, "statement", table.digest),
        inputs.map { it.draft(accounts, categories) }
    )

    @Test fun explicitMappingKeepsInvalidRowsOutAndDoesNotCommitOnCancel() {
        val raw = """
            Date,Amount,Currency,Type,Account,Category,Memo
            2026-12-26,25,CNY,Expense,Cash,Food,"午餐, 路上"
            2026-12-26,4,CNY,Expense,Cash,Food,Bus
            2026-12-26,100,CNY,Income,,,Freelance
        """.trimIndent()
        val table = ReviewFiles.parse(raw.toByteArray(), ImportReview.Source.CSV).single()
        val inputs = table.financeInputs(FinanceField.suggested(table.headers))
        assertEquals("午餐, 路上", inputs.first().memo)
        val result = preview(table, inputs)
        assertNotNull(result.rows.last().error)
        val selected = setOf("1", "2")
        assertNull(review.confirm(result, selected, false))
        assertThrows(IllegalArgumentException::class.java) { review.confirm(result, selected + "3", true) }
        val entries = review.confirm(result, selected, true)!!.items.map { it.value }
        assertEquals(2, entries.size)
        assertEquals(-2900L, FinanceLedger(space, accounts, categories).overview(entries, date, date.plusDays(1)).getValue("CNY").netMinor)
    }

    @Test fun duplicateHeadersAndUnresolvedMappingNeverGuess() {
        val table = ReviewFiles.parse(
            "Date,Amount,Currency,Type,Account,Category\n03/04/26,\"1,234\",CNY,Expense,Cash,Food".toByteArray(),
            ImportReview.Source.CSV
        ).single()
        val fields = FinanceField.suggested(table.headers)
        assertThrows(IllegalArgumentException::class.java) { table.financeInputs(fields + (FinanceField.DATE to 1)) }
        assertNotNull(preview(table, table.financeInputs(fields)).rows.single().error)
        val mapped = table.financeInputs(fields, decimals = DecimalInput.COMMA_GROUPS).single()
        assertEquals("1234", mapped.fields[FinanceField.AMOUNT])
        assertNotNull(preview(table, listOf(mapped)).rows.single().error)
        val fixed = mapped.copy(fields = mapped.fields + (FinanceField.DATE to date.toString()))
        assertEquals(123400L, preview(table, listOf(fixed)).rows.single().value!!.amountMinor)
        val ambiguous = fixed.draft(accounts + cash.copy(id = UUID.randomUUID()), categories)
        assertNull(ambiguous.payload.accountId)
    }

    @Test fun roundTripUsesExactMinorUnitsAndCanonicalIdsUnderOtherLocales() {
        val before = Locale.getDefault()
        try {
            Locale.setDefault(Locale.GERMANY)
            val rows = accounts.map { a ->
                FinanceLedger.Entry(UUID.randomUUID(), space, FinanceLedger.Kind.EXPENSE,
                    if (a == cash) 10L else 500L, a.currency, date, a.id, food.id) to "外出, café\n€"
            }
            val json = financeJson(rows) { if (it == "JPY") 0 else 2 }
            assertTrue(json.contains("\"0.10\""))
            assertTrue(json.contains("\"500\""))
            val table = ReviewFiles.parse(json.toByteArray(), ImportReview.Source.JSON).single()
            val inputs = table.financeInputs(FinanceField.suggested(table.headers))
            val result = preview(table, inputs)
            rows.forEachIndexed { i, (entry, memo) ->
                assertEquals(memo, inputs[i].memo)
                assertEquals(entry.id.toString(), result.rows[i].externalId)
                assertEquals(entry, result.rows[i].value!!.copy(id = entry.id))
            }
        } finally {
            Locale.setDefault(before)
        }
    }
}
