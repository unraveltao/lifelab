package com.unravel.lifelab.nativeapp

import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.nio.charset.Charset
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Hold sensitive file contents in memory across rotation, outside the saved-state Bundle. */
internal class FinanceImportHolder : ViewModel() {
    var form by mutableStateOf(StatementForm())
        private set
    fun reset() { form = StatementForm() }
}

internal class StatementForm {
    val busy = mutableStateOf(false)
    val error = mutableStateOf<String?>(null)
    val discard = mutableStateOf(false)
    val source = mutableStateOf(ImportReview.Source.CSV)
    val delimiter = mutableStateOf(",")
    val encoding = mutableStateOf("UTF-8")
    val header = mutableStateOf("1")
    val sheets = mutableStateOf<List<ReviewTable>>(emptyList())
    val sheetIndex = mutableIntStateOf(0)
    val columns = mutableStateOf(emptyMap<FinanceField, Int>())
    val dates = mutableStateOf(ReviewDate.ISO)
    val amounts = mutableStateOf(DecimalInput.PLAIN)
    val inputs = mutableStateOf(emptyList<FinanceInput>())
    val preview = mutableStateOf<FinancePreview?>(null)
    val selected = mutableStateOf(emptySet<String>())
    val approved = mutableStateOf(emptySet<String>())
    val editing = mutableStateOf<FinanceInput?>(null)
    val receipt = mutableStateOf<FinanceReceipt?>(null)
    val confirm = mutableStateOf(false)
    val exported = mutableStateOf(false)
}

/** Nothing is persisted until a validated selection is explicitly confirmed. */
@Composable
internal fun FinanceImportScreen(repository: FinanceRepository, onClose: () -> Unit) {
    val resolver = LocalContext.current.applicationContext.contentResolver
    val activity = LocalActivity.current as ComponentActivity
    val holder = remember(activity) { ViewModelProvider(activity)[FinanceImportHolder::class.java] }
    val scope = holder.viewModelScope
    val form = holder.form
    var busy by form.busy
    var error by form.error
    var discard by form.discard
    var source by form.source
    var delimiter by form.delimiter
    var encoding by form.encoding
    var header by form.header
    var sheets by form.sheets
    var sheetIndex by form.sheetIndex
    var columns by form.columns
    var dates by form.dates
    var amounts by form.amounts
    var inputs by form.inputs
    var preview by form.preview
    var selected by form.selected
    var approved by form.approved
    var editing by form.editing
    var receipt by form.receipt
    var confirm by form.confirm
    var exported by form.exported
    val table = sheets.getOrNull(sheetIndex)

    fun finish() {
        holder.reset()
        onClose()
    }
    fun leave() {
        if (busy) return
        if (sheets.isNotEmpty() && receipt == null) discard = true else finish()
    }
    BackHandler { leave() }
    fun runAction(failure: String, block: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try { block() }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { error = failure }
            finally { busy = false }
        }
    }
    fun review(rows: List<FinanceInput>) {
        val chosen = table ?: return
        runAction("Could not review these rows. Check your mapping and account list.") {
            val book = repository.snapshot()
            val session = ImportReview.Session(
                UUID.randomUUID(), repository.spaceId, "FINANCE", chosen.source,
                "local-statement", chosen.digest
            )
            val result = repository.review(
                session, rows.map { it.draft(book.accounts, book.categories) },
                rows.associate { it.key to FinanceDetails(it.memo) }
            )
            inputs = rows
            preview = result
            selected = emptySet()
            approved = emptySet()
            editing = null
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runAction("Cannot read this file. Check the format, header, encoding and limits.") {
            val loaded = withContext(Dispatchers.IO) {
                val data = requireNotNull(resolver.openInputStream(uri)).use { ReviewFiles.read(it) }
                ReviewFiles.parse(data, source, delimiter.single(), Charset.forName(encoding), header.toInt())
            }
            sheets = loaded
            sheetIndex = 0
            columns = FinanceField.suggested(loaded.first().headers)
        }
    }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) runAction("Could not export. Check the destination and the 1,000-row limit.") {
            val posted = repository.snapshot().current.filterNot { it.voided }
            withContext(Dispatchers.IO) {
                val json = financeJson(posted.map { it.entry to it.memo }) { FinanceLedger.scale(it) }
                requireNotNull(resolver.openOutputStream(uri, "wt")).use { it.write(json.toByteArray()) }
            }
            exported = true
        }
    }
    val result = receipt
    val draft = preview
    Column(Modifier.fillMaxSize().imePadding().padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(when {
                result != null -> "Import receipt"
                draft != null -> "Review import"
                table != null -> "Map fields"
                else -> "Import records"
            }, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            TextButton(onClick = ::leave, enabled = !busy) {
                Text(if (result != null || table == null) "Close" else "Cancel")
            }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        when {
            result != null -> {
                Text(if (result.undoneAt == null) "Imported " + result.revisions.size else "Import undone",
                    style = MaterialTheme.typography.headlineSmall)
                Text("Skipped " + (inputs.size - result.revisions.size))
                Text("Receipt " + result.session.id, style = MaterialTheme.typography.bodySmall)
                if (result.undoneAt == null) {
                    OutlinedButton(enabled = !busy, onClick = {
                        runAction("Undo unavailable. Check for edits or linked records.") {
                            receipt = repository.undo(result)
                        }
                    }) { Text("Undo this import") }
                }
                val written = result.command.items.associate { it.key to it.id }
                LazyColumn {
                    itemsIndexed(draft?.preview?.rows.orEmpty()) { _, row ->
                        val id = written[row.key]
                        val status = when {
                            id != null -> id.toString()
                            row.error != null -> row.error
                            row.possibleDuplicate -> "Possible duplicate · skipped"
                            else -> "Not selected"
                        }
                        Text("#" + row.key + " · " + status, Modifier.padding(vertical = 6.dp))
                    }
                }
            }
            draft != null -> {
                val rows = draft.preview.rows
                Text(draft.preview.session.source.name + " · " + rows.size + " rows · " +
                    rows.count { it.error != null } + " need attention")
                TextButton(enabled = !busy, onClick = {
                    preview = null
                    selected = emptySet()
                    approved = emptySet()
                }) { Text("Map again from the original file") }
                Button(enabled = !busy && selected.isNotEmpty(), onClick = { confirm = true }) {
                    Text("Import selected (" + selected.size + ")")
                }
                LazyColumn(Modifier.weight(1f)) {
                    itemsIndexed(rows, key = { _, row -> row.key }) { index, row ->
                        val input = inputs[index]
                        val fields = input.fields
                        val canSelect = row.error == null && (!row.possibleDuplicate || row.key in approved)
                        Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(checked = row.key in selected, enabled = !busy && canSelect, onCheckedChange = {
                                    selected = if (it) selected + row.key else selected - row.key
                                })
                                Column(Modifier.weight(1f)) {
                                    Text("#" + row.key + " · " + input.memo.orEmpty(), style = MaterialTheme.typography.titleMedium)
                                    Text(listOf(FinanceField.KIND, FinanceField.CURRENCY, FinanceField.AMOUNT)
                                        .mapNotNull { fields[it] }.joinToString(" "))
                                }
                                TextButton(enabled = !busy, onClick = { editing = input }) { Text("Edit") }
                            }
                            Text(listOf(FinanceField.DATE, FinanceField.ACCOUNT, FinanceField.CATEGORY,
                                FinanceField.DESTINATION, FinanceField.EXTERNAL).mapNotNull { fields[it]?.takeIf(String::isNotBlank) }
                                .joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                            if (row.error != null) Text(row.error.orEmpty(), color = MaterialTheme.colorScheme.error)
                            else if (row.possibleDuplicate) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Checkbox(checked = row.key in approved, enabled = !busy, onCheckedChange = {
                                        approved = if (it) approved + row.key else approved - row.key
                                        selected = selected - row.key
                                    })
                                    Text("Possible duplicate. Allow a separate transaction.")
                                }
                            } else Text("Ready", style = MaterialTheme.typography.labelMedium)
                        }
                        HorizontalDivider()
                    }
                }
            }
            table != null -> Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(table.source.name + " · " + table.rows.size + " rows")
                if (sheets.size > 1) ReviewChoice("Worksheet", sheets.map { it.sheet.orEmpty() }, sheetIndex, !busy) {
                    sheetIndex = it
                    columns = FinanceField.suggested(sheets[it].headers)
                }
                Text("Choose columns. Match existing account and category names or IDs. Use positive amounts with a separate type.")
                FinanceField.entries.forEach { field ->
                    val labels = listOf("Not mapped") + table.headers
                    ReviewChoice(field.label, labels, (columns[field] ?: -1) + 1, !busy) { i ->
                        columns = if (i == 0) columns - field else columns + (field to i - 1)
                    }
                    columns[field]?.let { i -> Text(table.rows.first()[i].take(120), style = MaterialTheme.typography.bodySmall) }
                }
                val formats = ReviewDate.entries.filter { it != ReviewDate.EXCEL || table.source == ImportReview.Source.XLSX }
                ReviewChoice("Dates", formats.map { it.label }, formats.indexOf(dates), !busy) { dates = formats[it] }
                ReviewChoice("Amounts", DecimalInput.entries.map { it.label }, amounts.ordinal, !busy) { amounts = DecimalInput.entries[it] }
                Button(enabled = !busy, onClick = {
                    if (columns.values.distinct().size != columns.size) error = "Use each column once."
                    else if (!columns.keys.containsAll(listOf(FinanceField.DATE, FinanceField.AMOUNT,
                        FinanceField.KIND, FinanceField.CURRENCY, FinanceField.ACCOUNT))) {
                        error = "Choose Date, Amount, Type, Currency and Account columns."
                    } else review(table.financeInputs(columns, dates, amounts))
                }) { Text("Review rows") }
            }
            else -> Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Choose a local file", style = MaterialTheme.typography.titleMedium)
                Text("Up to 2 MiB and 1,000 rows. Nothing is added until you select and confirm rows.")
                val formats = listOf(ImportReview.Source.CSV, ImportReview.Source.XLSX, ImportReview.Source.JSON, ImportReview.Source.STRUCTURED)
                ReviewChoice("Format", listOf("CSV", "Excel · values only", "JSON", "Structured draft · local JSON"), formats.indexOf(source), !busy) {
                    source = formats[it]
                    encoding = "UTF-8"
                    header = "1"
                }
                if (source == ImportReview.Source.CSV) {
                    val separators = listOf(",", ";", "\t")
                    ReviewChoice("Delimiter", listOf("Comma", "Semicolon", "Tab"), separators.indexOf(delimiter), !busy) { delimiter = separators[it] }
                    val charsets = listOf("UTF-8", "UTF-16", "GB18030")
                    ReviewChoice("Encoding", charsets, charsets.indexOf(encoding), !busy) { encoding = charsets[it] }
                }
                if (source == ImportReview.Source.CSV || source == ImportReview.Source.XLSX) {
                    OutlinedTextField(header, { header = it.filter(Char::isDigit).take(4) },
                        label = { Text("Header row") }, enabled = !busy, singleLine = true)
                } else Text("Use an array of flat records. Review all mapped values. No external service is contacted.")
                Button(enabled = !busy && (header.toIntOrNull() ?: 0) in 1..1000, onClick = {
                    picker.launch(arrayOf("*/*"))
                }) { Text("Choose file") }
                HorizontalDivider()
                Text("Export posted transactions", style = MaterialTheme.typography.titleMedium)
                Text("Includes memos and catalog IDs. Save only to a trusted location. This is not a backup.")
                OutlinedButton(enabled = !busy, onClick = {
                    exported = false
                    export.launch("Trace-transactions.json")
                }) { Text("Export JSON") }
                if (exported) Text("Saved to your chosen location.")
            }
        }
    }
    editing?.let { input ->
        ReviewEditor(input, busy, { editing = null }, { editing = it }) { changed ->
            review(inputs.map { if (it.key == changed.key) changed else it })
        }
    }
    if (discard || confirm) AlertDialog(
        onDismissRequest = { discard = false; confirm = false },
        title = { Text(if (discard) "Discard this draft?" else "Import " + selected.size + " transactions?") },
        text = { Text(if (discard) "No rows will be imported." else
            "Only the selected rows will be saved. Skipped rows · " + (inputs.size - selected.size)) },
        confirmButton = {
            TextButton(onClick = {
                if (discard) finish()
                else if (draft != null) {
                    confirm = false
                    runAction("Import could not be confirmed. Check the ledger before retrying.") {
                        receipt = requireNotNull(repository.commit(draft, selected, true, approved.intersect(selected)))
                    }
                }
            }) { Text(if (discard) "Discard" else "Import") }
        },
        dismissButton = { TextButton(onClick = { discard = false; confirm = false }) { Text("Back") } }
    )
}

@Composable
internal fun ReviewChoice(
    label: String, options: List<String>, index: Int, enabled: Boolean, change: (Int) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        TextButton(enabled = enabled, onClick = { expanded = true }, modifier = Modifier.fillMaxWidth()) {
            Text(label, Modifier.weight(1f))
            Text(options.getOrNull(index).orEmpty().take(72) + "  ▾", Modifier.weight(1.4f))
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEachIndexed { i, name ->
                DropdownMenuItem(text = { Text(name) }, onClick = {
                    expanded = false
                    change(i)
                })
            }
        }
    }
}

@Composable
private fun ReviewEditor(
    input: FinanceInput, busy: Boolean, close: () -> Unit, update: (FinanceInput) -> Unit, submit: (FinanceInput) -> Unit,
) {
    val fields = input.fields
    AlertDialog(
        onDismissRequest = { if (!busy) close() },
        title = { Text("Edit row " + input.key) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Use YYYY-MM-DD and a positive decimal amount. Reviewing edits clears the previous selection.")
                FinanceField.entries.filterNot { it == FinanceField.EXTERNAL }.forEach { field ->
                    OutlinedTextField(fields[field].orEmpty(), { value ->
                        if (value.length <= ReviewFiles.MAX_CELL) update(input.copy(fields = fields + (field to value)))
                    }, label = { Text(field.label) }, enabled = !busy, singleLine = field != FinanceField.MEMO)
                }
            }
        },
        confirmButton = { TextButton(enabled = !busy, onClick = { submit(input) }) { Text("Review changes") } },
        dismissButton = { TextButton(enabled = !busy, onClick = close) { Text("Cancel") } },
    )
}
