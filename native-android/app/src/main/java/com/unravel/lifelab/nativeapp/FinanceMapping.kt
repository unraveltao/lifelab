package com.unravel.lifelab.nativeapp

import com.google.gson.stream.JsonWriter
import java.io.StringWriter
import java.math.BigDecimal
import java.time.DateTimeException
import java.util.Locale
import java.util.UUID

internal enum class FinanceField(val label: String) {
    DATE("Date"), KIND("Type"), AMOUNT("Amount"), CURRENCY("Currency"), ACCOUNT("Account"),
    CATEGORY("Category"), DESTINATION("Destination"), MEMO("Memo"), EXTERNAL("Source ID");

    companion object {
        fun suggested(headers: List<String>): Map<FinanceField, Int> = entries.mapNotNull { field ->
            val column = headers.indexOfFirst { it.trim().equals(field.label, ignoreCase = true) }
            if (column < 0) null else field to column
        }.toMap()
    }
}

internal enum class DecimalInput(val label: String) {
    PLAIN("1234.56"), COMMA_GROUPS("1,234.56"), COMMA_DECIMAL("1234,56");

    fun normalize(raw: String): String = when (this) {
        PLAIN -> raw
        COMMA_GROUPS -> if (Regex("[0-9]{1,3}(,[0-9]{3})+(\\.[0-9]+)?").matches(raw)) raw.replace(",", "") else raw
        COMMA_DECIMAL -> if (Regex("[0-9]+,[0-9]+").matches(raw)) raw.replace(',', '.') else raw
    }
}

/** Source fields remain editable outside the DB. Only stable catalog identities reach the ledger. */
internal data class FinanceInput(
    val id: UUID,
    val key: String,
    val fields: Map<FinanceField, String>,
) {
    val memo get() = fields[FinanceField.MEMO]?.ifEmpty { null }
    fun draft(
        accounts: List<FinanceLedger.Account>, categories: List<FinanceLedger.Category>,
    ): ImportReview.Draft<FinanceDraft> {
        fun field(key: FinanceField) = fields[key]?.trim()?.ifEmpty { null }
        val kind = FinanceLedger.Kind.entries.singleOrNull { it.name.equals(field(FinanceField.KIND), true) }
        val currency = field(FinanceField.CURRENCY)?.uppercase(Locale.ROOT)
        fun account(key: FinanceField): UUID? {
            val value = field(key) ?: return null
            return accounts.singleOrNull {
                !it.archived && it.currency == currency && (it.name == value || it.id.toString() == value)
            }?.id
        }
        val category = field(FinanceField.CATEGORY)?.let { value ->
            categories.singleOrNull {
                !it.archived && it.kind == kind && (it.name == value || it.id.toString() == value)
            }?.id
        }
        val destination = account(FinanceField.DESTINATION)
        // Do not silently discard an unresolved, inappropriate extra column.
        val incompatible = (kind == FinanceLedger.Kind.TRANSFER && field(FinanceField.CATEGORY) != null) ||
            (kind != FinanceLedger.Kind.TRANSFER && field(FinanceField.DESTINATION) != null)
        return ImportReview.Draft(
            key,
            FinanceDraft(id, kind.takeUnless { incompatible }, field(FinanceField.AMOUNT), currency,
                field(FinanceField.DATE), account(FinanceField.ACCOUNT), category, destination),
            field(FinanceField.EXTERNAL)
        )
    }
}

internal fun ReviewTable.financeInputs(
    mapping: Map<FinanceField, Int>,
    dates: ReviewDate = ReviewDate.ISO,
    decimals: DecimalInput = DecimalInput.PLAIN,
): List<FinanceInput> {
    require(mapping.values.distinct().size == mapping.size && mapping.values.all { it in headers.indices }) {
        "Choose a different column for each field"
    }
    return rows.mapIndexed { index, row ->
        val fields = mapping.mapValues { (field, column) ->
            val raw = row[column]
            when (field) {
                FinanceField.AMOUNT -> decimals.normalize(raw.trim())
                FinanceField.DATE -> try {
                    dates.normalized(raw.trim(), date1904)
                } catch (_: DateTimeException) { raw } catch (_: IllegalArgumentException) { raw }
                else -> raw
            }
        }
        FinanceInput(UUID.randomUUID(), (sheet?.let { "$it/" } ?: "") + (index + 1), fields)
    }
}

/** A data exchange file, never a serialized confirmation or an instruction to write. */
internal fun financeJson(
    rows: List<Pair<FinanceLedger.Entry, String?>>,
    scale: (String) -> Int,
): String {
    require(rows.size in 1..ReviewFiles.MAX_ROWS) { "Select between 1 and 1,000 transactions" }
    val out = StringWriter()
    JsonWriter(out).use { writer ->
        writer.beginArray()
        rows.forEach { (entry, memo) ->
            writer.beginObject()
            writer.name(FinanceField.EXTERNAL.label).value(entry.id.toString())
            writer.name(FinanceField.DATE.label).value(entry.effectiveDate.toString())
            writer.name(FinanceField.KIND.label).value(entry.kind.name)
            writer.name(FinanceField.AMOUNT.label).value(BigDecimal.valueOf(entry.amountMinor, scale(entry.currency)).toPlainString())
            writer.name(FinanceField.CURRENCY.label).value(entry.currency)
            writer.name(FinanceField.ACCOUNT.label).value(entry.accountId.toString())
            writer.name(FinanceField.CATEGORY.label).value(entry.categoryId?.toString())
            writer.name(FinanceField.DESTINATION.label).value(entry.destinationId?.toString())
            writer.name(FinanceField.MEMO.label).value(memo)
            writer.endObject()
            require(out.buffer.length <= ReviewFiles.MAX_BYTES) { "Export smaller groups of records" }
        }
        writer.endArray()
    }
    return out.toString().also {
        require(it.toByteArray().size <= ReviewFiles.MAX_BYTES) { "Export smaller groups of records" }
    }
}
