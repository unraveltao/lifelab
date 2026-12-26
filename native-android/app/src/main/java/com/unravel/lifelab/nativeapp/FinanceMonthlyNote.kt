package com.unravel.lifelab.nativeapp

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.time.YearMonth
import kotlinx.coroutines.flow.map

@Composable
internal fun FinanceMonthlyNote(state: FinanceState, page: FinancePage.MonthlyNote, folders: List<NoteFolder>?) {
    if (folders == null) {
        BackHandler(onBack = state::back)
        LinearProgressIndicator(Modifier.safeDrawingPadding().fillMaxWidth())
        return
    }
    val entry = page.posting.entry
    val month = page.month
    val existing = remember(page) { folders.filter { it.name == "Finance" && it.parentId == null } }
    // A new folder is part of this draft and is created only if still selected on Save.
    val planned = remember(page) {
        if (existing.isEmpty()) page.newFolder else null
    }
    val initial = remember(page) {
        Note(title = month.format(financeMonthFormat) + " review", body = "",
            folderId = existing.singleOrNull()?.id ?: planned?.id)
    }
    val draft = remember(page) { page.draft ?: NoteDetailDraft(initial).also { page.draft = it } }
    Box(Modifier.fillMaxSize().safeDrawingPadding()) {
        NoteDetailScreen(
            initial = initial,
            retainedDraft = draft,
            folders = if (planned == null) folders else folders + planned,
            errorMessage = state.error,
            isSaving = state.busy,
            onDismiss = state::back,
            onSave = { state.saveMonthlyNote(page, it, planned) },
            onLifecycle = null,
            relatedRecords = {
                FinanceCaption("Saving links this note to ${entry.displayAmount()} on ${entry.effectiveDate}.")
                if (planned != null) FinanceCaption("The Finance folder will be created if selected on save.")
                if (existing.size > 1) FinanceCaption("Several Finance folders exist. Choose a folder above.")
                LiveSummary(state, month)
            },
        )
    }
}

@Composable
internal fun LinkedMonthSummary(state: FinanceState, rows: List<FinanceRelation>) {
    FinanceRead(rows, source = {
        val ids = rows.mapNotNull { (it.related.target as? RecordId.Domain)?.id }.toSet()
        state.repository.observe().map { book ->
            book.posted.filter { it.id in ids }.map { YearMonth.from(it.effectiveDate) }.distinct().sortedDescending()
        }
    }) { months ->
        if (months.isNotEmpty()) {
            var selected by remember(months) { mutableStateOf(months.first()) }
            if (months.size > 1) FinanceChoices(months, selected, { it.format(financeMonthFormat) }) { selected = it }
            LiveSummary(state, selected)
        }
    }
}

@Composable
private fun LiveSummary(state: FinanceState, month: YearMonth) {
    val today = financeToday()
    FinanceRead(month, today, source = {
        state.repository.observe().map { it.period(month, today) }
    }) { period ->
        val label = if (period.through > today) "Projected" else "Live"
        FinanceHeading("$label · " + month.format(financeMonthFormat))
        FinanceCaption("All accounts through ${period.through}")
        period.totals.forEach { (currency, total) ->
            Text("Net " + money(total.netMinor, currency, signed = true), style = MaterialTheme.typography.titleSmall)
            FinanceCaption("Income " + money(total.incomeMinor, currency) + " · Expenses " + money(total.expenseMinor, currency))
        }
    }
}
