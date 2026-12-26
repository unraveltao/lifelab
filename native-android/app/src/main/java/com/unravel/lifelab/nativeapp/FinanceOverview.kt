package com.unravel.lifelab.nativeapp

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.unravel.lifelab.nativeapp.FinanceLedger.Kind
import java.math.BigInteger
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow

@Composable
internal fun financeToday(): LocalDate {
    val value by remember {
        flow {
            while (true) {
                emit(LocalDate.now())
                delay(60_000)
            }
        }
    }.collectAsStateWithLifecycle(initialValue = LocalDate.now())
    return value
}

@Composable
internal fun FinanceOverview(state: FinanceState, index: FinanceIndex) {
    val today = financeToday()
    val month = state.month ?: YearMonth.from(today)
    FinanceRead(index, month, today, source = { flow<FinancePeriod> { emit(index.book.period(month, today)) } }) { period ->
        OverviewContent(state, index, month, today, period)
    }
}

@Composable
private fun OverviewContent(
    state: FinanceState,
    index: FinanceIndex,
    month: YearMonth,
    today: LocalDate,
    period: FinancePeriod,
) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { state.month = month.minusMonths(1) }, enabled = month > YearMonth.from(LocalDate.MIN)) {
                    MonthArrow(false)
                }
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    TextButton(onClick = { state.month = null },
                        modifier = Modifier.semantics { contentDescription = month.format(financeMonthFormat) + ", go to this month" }) {
                        Text(month.format(financeMonthFormat), style = MaterialTheme.typography.titleMedium)
                    }
                }
                IconButton(onClick = { state.month = month.plusMonths(1) }, enabled = month < YearMonth.from(LocalDate.MAX)) {
                    MonthArrow(true)
                }
            }
        }
        item {
            if (index.book.accounts.isEmpty()) {
                FinanceHeading("Start with an account")
                FinanceCaption("Choose its currency, opening date and balance. Add a category for income or expenses.")
                Spacer(Modifier.height(12.dp))
                FinanceAction("Create account") { state.open(newAccount()) }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    val cutoff = if (period.through > today) "Projected through" else "Through"
                    FinanceCaption("$cutoff ${period.through}")
                    if (period.totals.isEmpty()) FinanceCaption("No accounts open in this period.")
                    period.totals.forEach { (currency, totals) ->
                        AssetSummary(currency, totals, period.dailyAssets.getValue(currency))
                    }
                }
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(FinancePage.Accounts, FinancePage.Categories, FinancePage.Import).forEach { page ->
                    Surface(onClick = { state.open(page) }, modifier = Modifier.weight(1f),
                        color = MaterialTheme.colorScheme.surfaceContainerLow, shape = RoundedCornerShape(16.dp)) {
                        Column(Modifier.heightIn(min = 76.dp).padding(vertical = 10.dp, horizontal = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            ShortcutIcon(page)
                            Text(if (page == FinancePage.Import) "Import / Export" else page.title,
                                style = MaterialTheme.typography.labelLarge, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                        }
                    }
                }
            }
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Recent postings", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = { state.open(FinancePage.Transactions()) }) { Text("All transactions") }
            }
            if (period.recent.isEmpty()) FinanceCaption("No postings for this period. Use + to add a transaction.")
            period.recent.forEach { row -> PostingRow(state, index, row, showDate = true) }
        }
        item {
            HorizontalDivider()
            FinanceRow("Finance notes", "View linked notes") { state.open(FinancePage.Notes) }
            LinkedNotesPreview(state)
        }
    }
}

@Composable
private fun AssetSummary(currency: String, totals: FinanceLedger.Totals, daily: List<Long>) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FinanceCaption("Total assets")
        Text(money(totals.assetsMinor, currency), style = MaterialTheme.typography.headlineMedium)
        if (daily.size > 1) AssetTrend(currency, daily)
        HorizontalDivider()
        FinanceCaption("Monthly net cash flow")
        val net = totals.netMinor
        val kind = when {
            net > 0 -> Kind.INCOME
            net < 0 -> Kind.EXPENSE
            else -> Kind.TRANSFER
        }
        Text(money(net, currency, signed = true), color = financeTint(kind), style = MaterialTheme.typography.titleLarge)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) {
                FinanceCaption("Income")
                Text(money(totals.incomeMinor, currency, signed = true), color = financeTint(Kind.INCOME))
            }
            Column(Modifier.weight(1f)) {
                FinanceCaption("Expenses")
                Text(money(-totals.expenseMinor, currency), color = financeTint(Kind.EXPENSE))
            }
        }
    }
}

@Composable
private fun AssetTrend(currency: String, daily: List<Long>) {
    val low = daily.min()
    val high = daily.max()
    val fractions = remember(daily) {
        val floor = BigInteger.valueOf(low)
        val span = (BigInteger.valueOf(high) - floor).toDouble()
        daily.map { if (low == high) 0.5f else ((BigInteger.valueOf(it) - floor).toDouble() / span).toFloat() }
    }
    val tint = MaterialTheme.colorScheme.primary
    val summary = "Daily assets from ${money(daily.first(), currency)} to ${money(daily.last(), currency)}. " +
        "Low ${money(low, currency)}, high ${money(high, currency)}."
    Canvas(Modifier.fillMaxWidth().height(54.dp).padding(4.dp).semantics { contentDescription = summary }) {
        fun point(i: Int) = Offset(i * size.width / fractions.lastIndex, size.height * (1f - fractions[i]))
        for (i in 1..fractions.lastIndex) drawLine(tint, point(i - 1), point(i), 2.dp.toPx(), StrokeCap.Round)
        drawCircle(tint, 3.dp.toPx(), point(fractions.lastIndex))
    }
}

@Composable
internal fun FinanceTransactions(state: FinanceState, index: FinanceIndex, page: FinancePage.Transactions) {
    val filter = page.filter
    val today = financeToday()
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(filter.query, { page.filter = filter.copy(query = it) }, Modifier.fillMaxWidth(),
            singleLine = true, label = { Text("Search transactions") })
        FinanceChoices(listOf(null) + Kind.entries, filter.kind, { it?.financeLabel() ?: "All" }) {
            page.filter = filter.copy(kind = it)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            filter.accountId?.let { id ->
                TextButton(onClick = { page.filter = filter.copy(accountId = null) }, modifier = Modifier.weight(1f)) {
                    Text(index.account(id) + " · Clear", maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            TextButton(onClick = { page.filter = filter.copy(voided = !filter.voided) }) {
                Text(if (filter.voided) "Voided · Show active" else "Show voided")
            }
        }
        FinanceRead(index, filter, source = { flow<Map<LocalDate, List<FinanceRevision>>> { emit(index.groups(filter)) } }) { groups ->
            if (groups.isEmpty()) FinanceCaption("No matching transactions.")
            LazyColumn(Modifier.fillMaxSize()) {
                groups.forEach { (date, rows) ->
                    item(key = "day-$date") {
                        FinanceHeading(if (date > today && !filter.voided) "$date · Scheduled" else date.toString())
                    }
                    items(rows, key = { it.entry.id.toString() }) { row -> PostingRow(state, index, row) }
                }
            }
        }
    }
}

@Composable
internal fun PostingRow(state: FinanceState, index: FinanceIndex, row: FinanceRevision, showDate: Boolean = false) {
    val entry = row.entry
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { state.open(FinancePage.Detail(entry.id)) }
        .heightIn(min = 64.dp).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        PostingIcon(entry.kind)
        Column(Modifier.weight(1f)) {
            val status = if (row.voided) "Voided · " else ""
            Text(status + entry.kind.financeLabel() + if (showDate) " · ${entry.effectiveDate}" else "",
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(index.path(entry), style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            row.memo?.takeIf { it.isNotBlank() }?.let {
                Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
            }
        }
        Text(entry.displayAmount(), Modifier.widthIn(max = 144.dp), style = MaterialTheme.typography.titleSmall,
            color = if (row.voided) MaterialTheme.colorScheme.onSurfaceVariant else financeTint(entry.kind))
    }
}

private fun newAccount() = FinancePage.Create(CatalogTarget.ACCOUNT, financeCurrencies.first(), Kind.EXPENSE)

@Composable
internal fun FinanceAccounts(state: FinanceState, index: FinanceIndex) {
    val date = financeToday()
    FinanceRead(index, date, source = { flow<Map<String, FinanceLedger.Totals>> { emit(index.book.overview(date, date.plusDays(1))) } }) { totals ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                FinanceAction("New account") { state.open(newAccount()) }
                FinanceHeading("Balances on $date")
            }
            items(index.book.accounts, key = { it.id.toString() }) { account ->
                val total = totals[account.currency]?.balances?.get(account.id)
                val balance = total?.let { money(it, account.currency) } ?: "Opens ${account.openingAsOf}"
                val type = account.accountType?.financeLabel() ?: "Account"
                val label = if (account.archived) "$type · Archived" else type
                FinanceRow(index.account(account.id) + " · $balance",
                    "$label · Opening ${money(account.openingBalanceMinor, account.currency)} on ${account.openingAsOf} · View activity") {
                    state.open(FinancePage.Transactions(account.id))
                }
                HorizontalDivider()
            }
        }
    }
}

@Composable
internal fun FinanceCategories(state: FinanceState, index: FinanceIndex) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp)) {
        item {
            FinanceAction("New category") {
                state.open(FinancePage.Create(CatalogTarget.CATEGORY, financeCurrencies.first(), Kind.EXPENSE))
            }
        }
        items(index.book.categories, key = { it.id.toString() }) { category ->
            Column(Modifier.padding(vertical = 12.dp)) {
                Text(index.category(category.id), style = MaterialTheme.typography.titleMedium)
                val icon = category.icon?.let { " · " + it.financeLabel() }.orEmpty()
                FinanceCaption(category.kind.financeLabel() + icon + if (category.archived) " · Archived" else "")
            }
            HorizontalDivider()
        }
    }
}
