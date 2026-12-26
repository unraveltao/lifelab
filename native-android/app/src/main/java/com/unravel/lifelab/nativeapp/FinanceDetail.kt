package com.unravel.lifelab.nativeapp

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map

@Composable
internal fun FinanceDetail(state: FinanceState, index: FinanceIndex, id: UUID) {
    val row = index.revisions[id]
    if (row == null) {
        Text("Transaction unavailable.", Modifier.padding(16.dp))
        return
    }
    val entry = row.entry
    val repo = state.repository
    val origin = transactionRef(repo.spaceId, id)
    var confirm by remember(row) { mutableStateOf(false) }
    FinanceBody {
        Text(entry.kind.financeLabel() + if (row.voided) " · Voided" else "", style = MaterialTheme.typography.titleMedium)
        Text(entry.displayAmount(), style = MaterialTheme.typography.headlineMedium, color = financeTint(entry.kind))
        Text(index.path(entry), style = MaterialTheme.typography.titleMedium)
        Text("Effective ${entry.effectiveDate}")
        row.memo?.takeIf { it.isNotEmpty() }?.let { Text(it) }
        FinanceCaption("Revision ${row.revision} · ${auditTime(row.changedAt)}")
        FinanceRead(repo, id, source = {
            repo.observeReceipts().map { receipts -> receipts.first { id in it.revisions } }
        }) { receipt ->
            FinanceRow("Source · " + receipt.session.source.financeLabel(),
                if (receipt.undoneAt == null) "View receipt" else "Receipt undone", !state.busy) {
                state.open(FinancePage.Receipt(receipt))
            }
            if (row.voided && receipt.undoneAt == null) {
                FinanceAction("Undo void", !state.busy) { confirm = true }
            }
        }
        if (!row.voided) {
            HorizontalDivider()
            FinanceAction("Edit transaction", !state.busy) { state.open(FinancePage.Editor(row, null)) }
            FinanceHeading("Linked records")
            FinanceRead(repo, origin, source = { repo.links.observe(origin) }) { links ->
                TransactionLinks(state, origin, links)
                TextButton(onClick = { state.open(FinancePage.MonthlyNote(row)) }, enabled = !state.busy) {
                    Text("Write a linked monthly review")
                }
                HorizontalDivider()
                if (links.isEmpty()) {
                    TextButton(onClick = { confirm = true }, enabled = !state.busy) { Text("Void transaction") }
                } else FinanceCaption("Unlink records before voiding this transaction.")
            }
        }
    }

    if (confirm && !row.voided) {
        FinanceConfirm("Void transaction?", "Remove ${entry.displayAmount()} from balances and cash flow. History is kept.",
            "Void", { confirm = false }) {
            confirm = false
            state.perform("Cannot void. Check for changes or links, including archived and trashed records.") {
                repo.void(id, row.revision)
            }
        }
    } else if (confirm) {
        FinanceRead(index, row, source = { flow<Boolean> { emit(index.book.requiresRepeat(entry, null)) } }) { duplicate ->
            ConfirmPosting(index, entry, row.memo, emptyList(), duplicate, "Undo void", { confirm = false }) { approved ->
                confirm = false
                state.perform("Cannot restore. Check for a newer revision, an undone receipt or a duplicate.") {
                    repo.undoVoid(id, row.revision, allowRepeat = approved)
                }
            }
        }
    }
}

@Composable
internal fun FinanceReceiptScreen(state: FinanceState, index: FinanceIndex, page: FinancePage.Receipt) {
    val receipt = page.result
    var confirm by remember { mutableStateOf(false) }
    val count = receipt.revisions.size
    val label = if (count == 1) "1 transaction" else "$count transactions"
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Text(if (receipt.undoneAt == null) "Posted · $label" else "Undone · $label",
                style = MaterialTheme.typography.headlineSmall)
            FinanceCaption(receipt.session.source.financeLabel() + " · " + auditTime(receipt.committedAt))
            FinanceCaption("Receipt ${receipt.session.id}")
        }
        if (receipt.undoneAt == null) {
            item {
                FinanceAction("Undo posting", !state.busy) { confirm = true }
                FinanceCaption("Undo applies to the whole receipt. Edited, voided or linked transactions block Undo.")
            }
        }
        item { FinanceHeading("As posted") }
        items(receipt.command.items, key = { it.id.toString() }) { item ->
            FinanceRow(item.value.kind.financeLabel() + " · " + item.value.displayAmount(),
                "${item.value.effectiveDate} · ${index.path(item.value)}", !state.busy) {
                state.open(FinancePage.Detail(item.id))
            }
        }
    }
    if (confirm) FinanceConfirm("Undo $label?", "All postings on this receipt will be voided together. This cannot be reversed.",
        "Undo", { confirm = false }) {
        confirm = false
        state.perform("Undo unavailable. Check for changed transactions or linked records.") {
            page.result = state.repository.undo(receipt)
        }
    }
}

private fun auditTime(millis: Long): String = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault())
    .format(DateTimeFormatter.ofPattern("MMM d, uuuu · HH:mm", Locale.ENGLISH))
