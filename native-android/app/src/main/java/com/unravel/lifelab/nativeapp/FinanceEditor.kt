package com.unravel.lifelab.nativeapp

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.unravel.lifelab.nativeapp.FinanceLedger.AccountType
import com.unravel.lifelab.nativeapp.FinanceLedger.CategoryIcon
import com.unravel.lifelab.nativeapp.FinanceLedger.Entry
import com.unravel.lifelab.nativeapp.FinanceLedger.Kind
import java.util.UUID

@Composable
internal fun FinanceEditor(state: FinanceState, index: FinanceIndex, editor: FinancePage.Editor) {
    val data = editor.fields
    val enabled = !state.busy && editor.review == null
    val transfer = data.kind == Kind.TRANSFER
    var picking by remember { mutableStateOf(false) }

    fun change(next: TransactionFields) {
        if (!state.busy && editor.review == null) {
            state.error = null
            editor.fields = next
        }
    }
    fun create(target: CatalogTarget) {
        state.open(FinancePage.Create(target, data.currency, data.kind))
    }

    FinanceBody {
        FinanceChoices(Kind.entries, data.kind, { it.financeLabel() }, enabled) { change(data.changeKind(it)) }
        FinanceFieldInput("Amount in ${data.currency}", data.amount, enabled, decimal = true) { change(data.copy(amount = it)) }
        ChoiceField("Currency", data.currency, financeCurrencies, enabled, { it }) { change(data.changeCurrency(it)) }
        val accountIds = index.accountIds(data.currency)
        CatalogField(if (transfer) "From account" else "Account", data.accountId, accountIds, enabled,
            index::account, "New account", { create(CatalogTarget.ACCOUNT) }) { change(data.changeAccount(it)) }
        if (transfer) {
            val others = remember(accountIds, data.accountId) { accountIds.filter { it != data.accountId } }
            CatalogField("To account", data.destinationId, others, enabled, index::account, "New destination",
                { create(CatalogTarget.DESTINATION) }) { change(data.copy(destinationId = it)) }
        } else {
            val categories = index.categoryIds(data.kind)
            CatalogField("${data.kind.financeLabel()} category", data.categoryId, categories, enabled, index::category,
                "New category", { create(CatalogTarget.CATEGORY) }) { change(data.copy(categoryId = it)) }
        }
        FinanceFieldInput("Effective date (YYYY-MM-DD)", data.date, enabled) { change(data.copy(date = it)) }
        FinanceFieldInput("Memo (optional)", data.memo, enabled, single = false) { change(data.copy(memo = it)) }
        if (editor.old == null) {
            data.links.forEach { (target, title) ->
                FinanceRow(title, "Remove from draft", enabled) { change(data.copy(links = data.links - target)) }
            }
            OutlinedButton(onClick = { picking = true }, enabled = enabled, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("Link a receipt, note or task")
            }
        } else FinanceCaption("Manage links on the transaction detail screen.")
        FinanceAction("Review transaction", enabled && (editor.old == null || data != editor.initial)) { state.review(editor) }
    }
    if (picking) FinanceLinkPicker(state.db, data.links.keys, { picking = false }) { target, title ->
        picking = false
        change(data.copy(links = data.links + (target to title)))
    }
    editor.review?.let { review ->
        ConfirmPosting(index, review.entry, data.memo, data.links.values, review.duplicate,
            if (editor.old == null) "Post transaction" else "Save changes", { editor.review = null }) {
            state.confirm(editor, review, it)
        }
    }
}

@Composable
internal fun ConfirmPosting(
    index: FinanceIndex,
    entry: Entry,
    memo: String?,
    links: Collection<String>,
    duplicate: Boolean,
    action: String,
    cancel: () -> Unit,
    confirm: (Boolean) -> Unit,
) {
    var approved by remember(entry, duplicate) { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = cancel,
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text("Review transaction") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(entry.kind.financeLabel() + " · " + entry.displayAmount(), style = MaterialTheme.typography.titleMedium)
                Text(index.path(entry))
                Text("Effective ${entry.effectiveDate}")
                if (!memo.isNullOrEmpty()) Text(memo)
                links.forEach { Text(it) }
                if (links.isNotEmpty()) FinanceCaption("Unlink records before using Undo.")
                if (duplicate) {
                    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
                    Text("Possible duplicate", color = if (dark) Color(0xFFE8B771) else Color(0xFF906313),
                        style = MaterialTheme.typography.titleMedium)
                    Row(Modifier.fillMaxWidth().toggleable(approved, role = Role.Checkbox) { approved = it }
                        .heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = approved, onCheckedChange = null)
                        Text("Allow this as a separate transaction.")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { confirm(duplicate && approved) }, enabled = !duplicate || approved) { Text(action) }
        },
        dismissButton = { TextButton(onClick = cancel) { Text("Cancel") } },
    )
}

@Composable
internal fun FinanceCreate(state: FinanceState, form: FinancePage.Create) {
    val data = form.fields
    val enabled = !state.busy
    val category = form.target == CatalogTarget.CATEGORY
    val fromEditor = state.parent is FinancePage.Editor
    fun change(next: CatalogFields) {
        if (enabled) {
            state.error = null
            form.fields = next
        }
    }
    FinanceBody {
        FinanceFieldInput(if (category) "Category name" else "Account name", data.name, enabled) { change(data.copy(name = it)) }
        if (category) {
            if (fromEditor) FinanceCaption(data.kind.financeLabel())
            else FinanceChoices(listOf(Kind.EXPENSE, Kind.INCOME), data.kind, { it.financeLabel() }, enabled) {
                change(data.copy(kind = it))
            }
            ChoiceField("Icon", data.icon, CategoryIcon.entries, enabled, { it.financeLabel() }) { change(data.copy(icon = it)) }
        } else {
            ChoiceField("Account type", data.type, AccountType.entries, enabled, { it.financeLabel() }) { change(data.copy(type = it)) }
            if (fromEditor) FinanceCaption("Currency · ${data.currency}")
            else ChoiceField("Currency", data.currency, financeCurrencies, enabled, { it }) { change(data.copy(currency = it)) }
            FinanceFieldInput("Opening balance in ${data.currency}", data.opening, enabled) { change(data.copy(opening = it)) }
            FinanceCaption("Use a minus sign for debt. Enter zero for a new account.")
            FinanceFieldInput("Opening date (YYYY-MM-DD)", data.date, enabled) { change(data.copy(date = it)) }
            FinanceCaption("Transactions can start on this date.")
        }
        FinanceAction(if (category) "Create category" else "Create account", enabled) { state.create(form) }
    }
}

@Composable
private fun FinanceFieldInput(
    label: String,
    value: String,
    enabled: Boolean,
    decimal: Boolean = false,
    single: Boolean = true,
    change: (String) -> Unit,
) {
    OutlinedTextField(value, change, Modifier.fillMaxWidth(), enabled = enabled, label = { Text(label) },
        singleLine = single, keyboardOptions = KeyboardOptions(keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Text))
}

@Composable
private fun CatalogField(
    title: String,
    selected: UUID?,
    ids: List<UUID>,
    enabled: Boolean,
    name: (UUID) -> String,
    createLabel: String,
    create: () -> Unit,
    select: (UUID) -> Unit,
) {
    if (ids.isEmpty()) {
        FinanceRow(title, createLabel, enabled, create)
    } else {
        ChoiceField(title, selected, ids, enabled, name, createLabel, create, select)
    }
}

@Composable
private fun <T : Any> ChoiceField(
    title: String,
    selected: T?,
    values: List<T>,
    enabled: Boolean,
    name: (T) -> String,
    createLabel: String? = null,
    create: (() -> Unit)? = null,
    select: (T) -> Unit,
) {
    var choosing by remember { mutableStateOf(false) }
    OutlinedButton(onClick = { choosing = true }, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        shape = MaterialTheme.shapes.small, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)) {
        Text(title, Modifier.weight(1f))
        Text(selected?.takeIf { it in values }?.let(name) ?: "Choose", Modifier.weight(1.2f))
        Text(" ▾")
    }
    if (choosing) AlertDialog(
        containerColor = MaterialTheme.colorScheme.surface,
        onDismissRequest = { choosing = false }, title = { Text(title) },
        text = {
            LazyColumn {
                if (createLabel != null && create != null) item {
                    TextButton(onClick = { choosing = false; create() }) { Text(createLabel) }
                }
                items(values) { value ->
                    FinanceRow(name(value), if (value == selected) "Selected" else null) {
                        choosing = false
                        select(value)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { choosing = false }) { Text("Cancel") } },
    )
}
