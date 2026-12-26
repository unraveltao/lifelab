package com.unravel.lifelab.nativeapp

import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

/** Keep a review local to its space and Activity. Private drafts never enter a Bundle. */
internal class PersonalFileHolder : ViewModel() {
    var state by mutableStateOf(PersonalFileForm())
        private set
    fun close() { state = PersonalFileForm() }
}

internal class PersonalFileForm {
    val sessionId = UUID.randomUUID()
    var source by mutableStateOf(ImportReview.Source.CSV)
    var delimiter by mutableStateOf(",")
    var header by mutableStateOf("1")
    var dates by mutableStateOf(ReviewDate.ISO)
    var tables by mutableStateOf(emptyList<ReviewTable>())
    var sheet by mutableIntStateOf(0)
    val table get() = tables.getOrNull(sheet)
    var columns by mutableStateOf(emptyList<PersonalColumn?>())
    var ignored by mutableStateOf(emptySet<Int>())
    var rows by mutableStateOf(emptyList<PersonalFileRow>())
    var preview by mutableStateOf<PersonalPreview?>(null)
    var problems by mutableStateOf(emptyMap<String, String>())
    var selected by mutableStateOf(emptySet<String>())
    var repeats by mutableStateOf(emptySet<String>())
    var edit by mutableStateOf<PersonalFileRow?>(null)
    var receipt by mutableStateOf<PersonalReceipt?>(null)
    var busy by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var dialog by mutableStateOf<PersonalFileDialog?>(null)
    fun chooseSheet(index: Int) {
        sheet = index
        columns = tables[index].headers.map(PersonalColumn::match)
        ignored = emptySet()
        dates = ReviewDate.ISO
        error = null
    }

    fun clearSelection() {
        selected = emptySet()
        repeats = emptySet()
    }

    fun ready(): Boolean {
        val chosen = preview?.rows?.filter { it.key in selected }?.mapNotNull { it.value }.orEmpty()
        if (selected.isEmpty() || chosen.size != selected.size) return false
        val ids = chosen.mapTo(hashSetOf()) { it.fact.ref }
        return chosen.all { it.parentRevision != null || it.parent == null || it.parent in ids }
    }
}

internal enum class PersonalFileDialog { DISCARD, CONFIRM, UNDO, REMAP }

@Composable
internal fun PersonalFileImportScreen(repository: PersonalRepository, close: () -> Unit) {
    val space = repository.space
    val resolver = LocalContext.current.applicationContext.contentResolver
    val activity = LocalActivity.current as ComponentActivity
    val holder = remember(activity, space) {
        ViewModelProvider(activity)["personal-import-${space.name}", PersonalFileHolder::class.java]
    }
    val form = holder.state
    val table = form.table
    val preview = form.preview
    val receipt = form.receipt

    fun finish() { holder.close(); close() }
    fun leave() {
        if (form.busy) return
        if (table == null || receipt != null) finish() else form.dialog = PersonalFileDialog.DISCARD
    }
    BackHandler { leave() }

    fun runAction(message: String, action: suspend () -> Unit) {
        if (form.busy) return
        form.error = null
        form.busy = true
        holder.viewModelScope.launch {
            try { action() }
            catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { form.error = message }
            finally { form.busy = false }
        }
    }

    fun review(changes: List<PersonalFileRow>? = null) {
        if (table == null) return
        runAction("Cannot review these rows. Check the columns, schema version and space.") {
            val rows = changes ?: table.mappedPersonalRows(form.columns)
            val definitions = repository.metrics.snapshot().definitions
            val session = ImportReview.Session(form.sessionId, space.id, space.name, table.source,
                "personal-file-v1", table.digest)
            val mapped = withContext(Dispatchers.Default) {
                PersonalFileMapper(space, table.source, form.dates, table.date1904, definitions).prepare(rows)
            }
            val checked = repository.review(session, mapped.drafts)
            form.rows = rows
            form.problems = mapped.problems
            form.preview = checked
            form.clearSelection()
            form.edit = null
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runAction("Check the file format, header and size. No data was imported.") {
            val data = withContext(Dispatchers.IO) {
                val bytes = requireNotNull(resolver.openInputStream(uri)).use { ReviewFiles.read(it) }
                ReviewFiles.parse(bytes, form.source, form.delimiter.single(), headerRow = form.header.toInt())
            }
            form.tables = data
            form.chooseSheet(0)
        }
    }

    Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(horizontal = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(when {
                receipt != null -> "Import receipt"
                preview != null -> "Review import"
                table != null -> "Map fields"
                else -> "Import " + space.title
            }, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            TextButton(enabled = !form.busy, onClick = ::leave) {
                Text(if (receipt == null && table != null) "Cancel" else "Close")
            }
        }
        if (form.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        form.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        when {
            receipt != null -> PersonalFileResult(form, receipt)
            preview != null -> PersonalFileChecklist(form, preview)
            table != null -> PersonalFileColumns(form, table) { review() }
            else -> PersonalFileSource(form, space) { picker.launch(arrayOf("*/*")) }
        }
    }
    form.edit?.let { row ->
        PersonalFileEditor(form, row) { edited -> review(form.rows.map { if (it.key == edited.key) edited else it }) }
    }
    form.dialog?.let { dialog ->
        val (title, message, button) = when (dialog) {
            PersonalFileDialog.DISCARD -> Triple("Discard this draft?", "No rows will be imported.", "Discard")
            PersonalFileDialog.REMAP -> Triple("Return to the file?", "Discard edits and selection and use the original rows.", "Map again")
            PersonalFileDialog.CONFIRM -> Triple("Import ${form.selected.size} records?",
                "Only selected records will be saved. Skipped rows · ${form.rows.size - form.selected.size}", "Import")
            PersonalFileDialog.UNDO -> Triple("Undo this import?",
                "All records in this receipt will be reversed together if they are unchanged.", "Undo")
        }
        AlertDialog(onDismissRequest = { form.dialog = null }, title = { Text(title) }, text = { Text(message) },
            confirmButton = {
                TextButton(onClick = {
                    form.dialog = null
                    when (dialog) {
                        PersonalFileDialog.DISCARD -> finish()
                        PersonalFileDialog.REMAP -> {
                            form.preview = null
                            form.clearSelection()
                            form.error = null
                        }
                        PersonalFileDialog.CONFIRM -> if (preview != null && form.ready()) {
                            runAction("Import was not confirmed. Check for changed dependencies or duplicate records.") {
                                form.receipt = requireNotNull(repository.commit(preview, form.selected, true,
                                    form.repeats.intersect(form.selected)))
                            }
                        }
                        PersonalFileDialog.UNDO -> if (receipt != null) {
                            runAction("Undo unavailable. Check for edits, linked records or dependent updates.") {
                                form.receipt = repository.undo(receipt)
                            }
                        }
                    }
                }) { Text(button) }
            },
            dismissButton = { TextButton(onClick = { form.dialog = null }) { Text("Back") } },
        )
    }
}

@Composable
private fun PersonalFileSource(form: PersonalFileForm, space: PersonalSpace, open: () -> Unit) {
    val options = listOf(ImportReview.Source.CSV, ImportReview.Source.XLSX, ImportReview.Source.JSON, ImportReview.Source.STRUCTURED)
    val delimited = form.source == ImportReview.Source.CSV
    val header = delimited || form.source == ImportReview.Source.XLSX
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Choose a local file", style = MaterialTheme.typography.titleMedium)
        Text("Up to 2 MiB and 1,000 rows. Nothing is saved until you select and confirm records.")
        ReviewChoice("Format", listOf("CSV", "XLSX", "JSON", "Structured draft"), options.indexOf(form.source), !form.busy) {
            form.source = options[it]
            form.header = "1"
            form.error = null
        }
        if (delimited) {
            val delimiters = listOf(",", ";", "\t")
            ReviewChoice("Delimiter", listOf("Comma", "Semicolon", "Tab"), delimiters.indexOf(form.delimiter), !form.busy) {
                form.delimiter = delimiters[it]
            }
        }
        if (header) OutlinedTextField(value = form.header, onValueChange = { form.header = it },
            label = { Text("Header row") }, singleLine = true, enabled = !form.busy)
        if (form.source == ImportReview.Source.STRUCTURED) {
            Text("Local JSON array only. Each record needs Schema version 1, Domain ${space.name}, Type, Source and Source ID.")
        }
        Button(onClick = open, enabled = !form.busy && (form.header.toIntOrNull() ?: 0) in 1..1000) { Text("Choose file") }
        Text("Supported types", style = MaterialTheme.typography.titleSmall)
        Text(if (space == PersonalSpace.HEALTH)
            "SYMPTOM_EPISODE, SYMPTOM_UPDATE, VISIT, DOCUMENTED_CONDITION, MEDICATION_LOG, METRIC"
            else "EVENT, EMOTION_OBSERVATION, METRIC")
        Text("Use Parent ID for a related source row. Supply Labels separated by | for an emotion. A missing date stays unknown.")
        Text("Use an existing metric name or ID, Version, Date, Value and the original unit where required.")
    }
}

@Composable
private fun PersonalFileColumns(form: PersonalFileForm, table: ReviewTable, review: () -> Unit) {
    val selectable = table.source != ImportReview.Source.STRUCTURED
    val fields = PersonalColumn.entries
    val dateOptions = ReviewDate.entries.filter {
        if (!selectable) it == ReviewDate.ISO else it != ReviewDate.EXCEL || table.source == ImportReview.Source.XLSX
    }
    Column(Modifier.verticalScroll(rememberScrollState())) {
        Text("${table.source.name} · ${table.rows.size} rows", style = MaterialTheme.typography.titleMedium)
        if (form.tables.size > 1) ReviewChoice("Sheet", form.tables.map { it.sheet.orEmpty() },
            form.sheet, !form.busy, form::chooseSheet)
        Text(if (selectable) "Check the sample. Map each column or choose Ignore."
            else "Structured drafts use fixed field names and ISO dates. Review each fact before importing.")
        table.headers.forEachIndexed { index, header ->
            val selected = form.columns[index]
            val choice = when {
                index in form.ignored -> 1
                selected == null -> 0
                else -> fields.indexOf(selected) + 2
            }
            ReviewChoice(header, listOf("Choose", "Ignore") + fields.map { it.label }, choice, selectable && !form.busy) { item ->
                form.columns = form.columns.toMutableList().apply { set(index, fields.getOrNull(item - 2)) }
                form.ignored = if (item == 1) form.ignored + index else form.ignored - index
            }
            val sample = table.rows.first()[index]
            if (sample.isNotEmpty()) Text(sample.take(120), style = MaterialTheme.typography.bodySmall)
        }
        ReviewChoice("Dates", dateOptions.map { it.label }, dateOptions.indexOf(form.dates), selectable && !form.busy) {
            form.dates = dateOptions[it]
        }
        val mapped = form.columns.filterNotNull()
        val issue = when {
            form.columns.indices.any { form.columns[it] == null && it !in form.ignored } -> "Unmapped or unsupported field"
            PersonalColumn.KIND !in mapped -> "Choose a Type column"
            mapped.distinct().size != mapped.size -> "Map each field only once"
            else -> null
        }
        if (issue != null) Text(issue, color = MaterialTheme.colorScheme.error)
        Button(onClick = review, enabled = !form.busy && issue == null) { Text("Review rows") }
    }
}

@Composable
private fun PersonalFileChecklist(form: PersonalFileForm, preview: PersonalPreview) {
    val ready = form.ready()
    val invalid = preview.rows.count { it.error != null }
    Text("${preview.session.source.name} · ${preview.rows.size} rows · $invalid need attention",
        style = MaterialTheme.typography.titleMedium)
    TextButton(onClick = { form.dialog = PersonalFileDialog.REMAP }, enabled = !form.busy) {
        Text("Map again from the original file")
    }
    Button(enabled = !form.busy && ready, onClick = { form.dialog = PersonalFileDialog.CONFIRM }) {
        Text("Import selected (${form.selected.size})")
    }
    if (form.selected.isNotEmpty() && !ready) {
        Text("Select the related parent records as well.", color = MaterialTheme.colorScheme.error)
    }
    LazyColumn {
        itemsIndexed(preview.rows, key = { _, row -> row.key }) { index, item ->
            val row = form.rows[index]
            val issue = form.problems[item.key] ?: item.error
            val allowed = issue == null && item.value != null && (!item.possibleDuplicate || item.key in form.repeats)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = item.key in form.selected, enabled = !form.busy && allowed,
                    modifier = Modifier.semantics { contentDescription = "Select row ${item.key}" },
                    onCheckedChange = { on ->
                        form.selected = if (on) form.selected + item.key else form.selected - item.key
                    })
                Text("#${item.key} · ${row.get(PersonalColumn.KIND).orEmpty()}", Modifier.weight(1f),
                    style = MaterialTheme.typography.titleSmall)
                TextButton(enabled = !form.busy, onClick = { form.edit = row }) { Text("Edit") }
            }
            row.cells.filterValues(String::isNotBlank).forEach { (field, value) ->
                Text("${field.label} · $value", style = MaterialTheme.typography.bodyMedium)
            }
            val fact = item.value?.fact
            val date = when (fact) {
                is PersonalEntry -> fact.observed?.date
                is PersonalMeasurement -> fact.observation().observedOn
                else -> null
            }
            when {
                issue != null -> Text(issue, color = MaterialTheme.colorScheme.error)
                item.possibleDuplicate -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = item.key in form.repeats, enabled = !form.busy,
                        modifier = Modifier.semantics { contentDescription = "Approve possible duplicate ${item.key}" },
                        onCheckedChange = { on ->
                            form.repeats = if (on) form.repeats + item.key else form.repeats - item.key
                            if (!on) form.selected = form.selected - item.key
                        })
                    Text("Possible duplicate. Allow a separate record.")
                }
                else -> Text("Ready · ${date ?: "Undated"}", style = MaterialTheme.typography.labelLarge)
            }
            HorizontalDivider(Modifier.padding(vertical = 12.dp))
        }
    }
}

@Composable
private fun PersonalFileEditor(form: PersonalFileForm, row: PersonalFileRow, submit: (PersonalFileRow) -> Unit) {
    val additional = PersonalColumn.entries.filterNot { it in row.cells || it == PersonalColumn.FORMAT || it == PersonalColumn.DOMAIN }
    fun dismiss() { if (!form.busy) form.edit = null }
    AlertDialog(onDismissRequest = ::dismiss, title = { Text("Edit row ${row.key}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Check the original file before editing. Reviewing changes resets the selection.")
                form.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                row.cells.forEach { (field, value) ->
                    val identity = field == PersonalColumn.DOMAIN || field == PersonalColumn.FORMAT
                    OutlinedTextField(
                        value = value, label = { Text(field.label) }, modifier = Modifier.fillMaxWidth(),
                        enabled = !form.busy && !identity, onValueChange = {
                            if (it.length <= ReviewFiles.MAX_CELL && '\u0000' !in it) {
                                form.edit = row.copy(cells = row.cells + (field to it))
                            }
                        },
                    )
                }
                if (additional.isNotEmpty()) {
                    ReviewChoice("Add field", listOf("Choose") + additional.map { it.label }, 0, !form.busy) {
                        if (it > 0) form.edit = row.copy(cells = row.cells + (additional[it - 1] to ""))
                    }
                }
            }
        },
        confirmButton = { TextButton(enabled = !form.busy, onClick = { submit(row) }) { Text("Review changes") } },
        dismissButton = { TextButton(enabled = !form.busy, onClick = ::dismiss) { Text("Cancel") } },
    )
}

@Composable
private fun PersonalFileResult(form: PersonalFileForm, receipt: PersonalReceipt) {
    LazyColumn {
        item {
            Text(if (receipt.undoneAt == null) "Imported ${receipt.revisions.size}" else "Import undone",
                style = MaterialTheme.typography.headlineSmall)
            Text("Skipped ${form.rows.size - receipt.revisions.size}")
            Text("Receipt ${receipt.session.id}", style = MaterialTheme.typography.bodySmall)
            if (receipt.undoneAt == null) {
                OutlinedButton(enabled = !form.busy, onClick = { form.dialog = PersonalFileDialog.UNDO }) {
                    Text("Undo this import")
                }
            }
        }
        items(form.rows, key = { it.key }) { row ->
            val status = when {
                row.id !in receipt.revisions -> form.problems[row.key] ?: "Skipped"
                receipt.undoneAt != null -> "Reversed"
                else -> "Saved"
            }
            Text("#${row.key} · $status", Modifier.padding(vertical = 6.dp))
        }
    }
}
