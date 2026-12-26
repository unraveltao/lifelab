package com.unravel.lifelab.nativeapp

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.time.LocalDate
import java.util.UUID

@Composable
internal fun LabScreen(db: LifeDatabase, spaceId: UUID, onBack: () -> Unit, onOpenNote: (Long) -> Unit) {
    val repo = remember(db, spaceId) { LabRepository(db, spaceId) }
    val scope = rememberCoroutineScope()
    var views by remember { mutableStateOf<List<LabExperimentView>?>(null) }
    var metrics by remember { mutableStateOf<List<MetricDefinition>>(emptyList()) }
    var selected by remember { mutableStateOf<UUID?>(null) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    suspend fun load() {
        busy = true
        try {
            val v = repo.experiments()
            val m = repo.supportedMetrics()
            views = v
            metrics = m
            loadError = null
            if (selected != null && v.none { it.experiment.id == selected }) selected = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            loadError = e.message ?: "Could not load Lab"
        } finally {
            busy = false
        }
    }

    LaunchedEffect(repo) { load() }

    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            TextButton(onClick = onBack) { Text("Back") }
            Spacer(Modifier.width(8.dp))
            Text("Lab", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.weight(1f))
            if (busy) Text("Loading...")
        }
        Spacer(Modifier.height(8.dp))
        Box(Modifier.fillMaxWidth().weight(1f)) {
            val err = loadError
            if (err != null) {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    Text(err, color = MaterialTheme.colorScheme.error)
                    Button(onClick = { scope.launch { load() } }, enabled = !busy) { Text("Retry") }
                }
            } else {
                val list = views
                if (list == null) Text("Loading...") else {
                    val current = selected?.let { id -> list.firstOrNull { it.experiment.id == id } }
                    if (current == null) {
                        LabList(
                            list, metrics, busy, repo, scope,
                            onSelect = { selected = it },
                            onReload = { scope.launch { load() } },
                        )
                    } else {
                        LabDetail(current, repo, spaceId, busy, { selected = null }, { scope.launch { load() } }, onOpenNote)
                    }
                }
            }
        }
    }
}

@Composable
private fun LabList(
    views: List<LabExperimentView>,
    metrics: List<MetricDefinition>,
    busy: Boolean,
    repo: LabRepository,
    scope: kotlinx.coroutines.CoroutineScope,
    onSelect: (UUID) -> Unit,
    onReload: () -> Unit,
) {
    var showCreate by remember { mutableStateOf(false) }
    var showMetric by remember { mutableStateOf(false) }
    var metricName by remember { mutableStateOf("") }
    var metricUnit by remember { mutableStateOf("") }
    var metricMinutes by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Experiments", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.weight(1f))
            OutlinedButton(onClick = { showCreate = !showCreate }, enabled = !busy) {
                Text(if (showCreate) "Close" else "New experiment")
            }
        }
        TextButton(onClick = { showMetric = !showMetric }, enabled = !busy && !saving) { Text(if (showMetric) "Close metric" else "New metric") }
        if (showMetric) {
            OutlinedTextField(metricName, { metricName = it }, label = { Text("Metric name") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(metricMinutes, { metricMinutes = it })
                Text("Duration (minutes)")
            }
            if (!metricMinutes) OutlinedTextField(metricUnit, { metricUnit = it }, label = { Text("Unit (optional)") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            Button(enabled = metricName.isNotBlank() && !saving && !busy, onClick = {
                scope.launch {
                    saving = true
                    err = null
                    try {
                        repo.createMetric(metricName, metricUnit, metricMinutes)
                        showMetric = false
                        metricName = ""
                        metricUnit = ""
                        onReload()
                    } catch (e: CancellationException) { throw e }
                    catch (e: Exception) { err = e.message ?: "Could not create metric" }
                    finally { saving = false }
                }
            }) { Text("Save metric") }
        }
        if (showCreate) {
            CreateForm(metrics, saving, { showCreate = false; err = null }) { q, d, a, b, mid, mv ->
                scope.launch {
                    saving = true
                    err = null
                    try {
                        repo.createExperiment(q, d, a, b, mid, mv)
                        showCreate = false
                        onReload()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        err = e.message ?: "Could not create experiment"
                    } finally {
                        saving = false
                    }
                }
            }
        }
        err?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Spacer(Modifier.height(8.dp))
        if (views.isEmpty()) Text("No Lab experiments yet.") else views.forEach { v ->
            val e = v.experiment
            Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                Column(Modifier.padding(12.dp)) {
                    Text(e.question ?: "Untitled experiment", fontWeight = FontWeight.Bold)
                    Text("${v.metricName} · v${e.metricVersion}")
                    Text(designLabel(e.design, v.conditionNames))
                    val fin = e.status as? LabStatus.Finished
                    if (fin != null) {
                        Text("Finished ${fin.finishedOn}" + (v.finishedNoteId?.let { " · Note #$it" } ?: ""))
                    } else Text("Active")
                    Spacer(Modifier.height(4.dp))
                    OutlinedButton(onClick = { onSelect(e.id) }, modifier = Modifier.fillMaxWidth()) { Text("Open") }
                }
            }
        }
    }
}

@Composable
private fun CreateForm(
    metrics: List<MetricDefinition>,
    saving: Boolean,
    onCancel: () -> Unit,
    onCreate: (String, LabDesign, String, String?, UUID, Int) -> Unit,
) {
    var question by remember { mutableStateOf("") }
    var compare by remember { mutableStateOf(false) }
    var aName by remember { mutableStateOf("Condition") }
    var bName by remember { mutableStateOf("B") }
    val aId = remember { UUID.randomUUID() }
    val bId = remember { UUID.randomUUID() }
    var metric by remember { mutableStateOf<MetricDefinition?>(null) }
    var menu by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Text("New experiment", style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(question, { question = it }, label = { Text("Question or title") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        Row {
            OutlinedButton(onClick = { compare = false; if (aName == "A") aName = "Condition" }) { Text("Observe") }
            Spacer(Modifier.width(8.dp))
            OutlinedButton(onClick = { compare = true; if (aName == "Condition") aName = "A" }) { Text("Compare A/B") }
        }
        OutlinedTextField(aName, { aName = it }, label = { Text(if (compare) "Condition A name" else "Condition name") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        if (compare) {
            OutlinedTextField(bName, { bName = it }, label = { Text("Condition B name") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        }
        Box {
            OutlinedButton(onClick = { menu = true }, modifier = Modifier.fillMaxWidth()) {
                Text(metric?.let { "${it.name} (v${it.version})" } ?: "Choose metric")
            }
            DropdownMenu(menu, { menu = false }) {
                metrics.forEach { m ->
                    DropdownMenuItem({ Text("${m.name} (v${m.version})") }, { metric = m; menu = false })
                }
            }
        }
        if (metrics.isEmpty()) Text("No numeric or minutes metrics are available in this space.")
        err?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Row {
            Button(
                enabled = !saving,
                onClick = {
                    val m = metric
                    if (question.isBlank()) {
                        err = "Question is required"
                    } else if (m == null) {
                        err = "Choose a metric"
                    } else if (compare && aName.trim() == bName.trim()) {
                        err = "A and B names must differ"
                    } else {
                        err = null
                        val d = if (compare) LabDesign.Compare(aId, bId) else LabDesign.Observe(aId)
                        onCreate(question, d, aName, if (compare) bName else null, m.id, m.version)
                    }
                },
            ) { Text("Create") }
            Spacer(Modifier.width(8.dp))
            TextButton(onClick = onCancel, enabled = !saving) { Text("Cancel") }
        }
    }
}

@Composable
private fun LabDetail(
    view: LabExperimentView,
    repo: LabRepository,
    spaceId: UUID,
    busy: Boolean,
    onBack: () -> Unit,
    onChanged: () -> Unit,
    onOpenNote: (Long) -> Unit,
) {
    val e = view.experiment
    val scope = rememberCoroutineScope()
    var actionError by remember(e.id) { mutableStateOf<String?>(null) }
    var actionMessage by remember(e.id) { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var finishing by remember { mutableStateOf(false) }
    var dateText by remember(e.id) { mutableStateOf(LocalDate.now().toString()) }
    var conditionId by remember(e.id) { mutableStateOf<UUID?>((e.design as? LabDesign.Observe)?.conditionId) }
    var missing by remember(e.id) { mutableStateOf(false) }
    var valueText by remember(e.id) { mutableStateOf("") }
    var noteText by remember(e.id) { mutableStateOf("") }
    var sessionId by remember(e.id) { mutableStateOf(UUID.randomUUID()) }
    var expectedRevision by remember(e.id) { mutableStateOf<Long?>(null) }
    var noteTitle by remember(e.id) { mutableStateOf(e.question ?: "Lab reflection") }
    var noteBody by remember(e.id) { mutableStateOf("") }
    var approved by remember(e.id) { mutableStateOf(false) }
    val finishRequestId = remember(e.id) { UUID.randomUUID() }

    fun reset() {
        sessionId = UUID.randomUUID()
        expectedRevision = null
        dateText = LocalDate.now().toString()
        conditionId = (e.design as? LabDesign.Observe)?.conditionId
        missing = false
        valueText = ""
        noteText = ""
    }

    fun edit(s: LabSession) {
        sessionId = s.id
        expectedRevision = s.revision
        dateText = s.observedOn.toString()
        conditionId = s.conditionId
        val v = s.observation?.value
        if (v == null) {
            missing = true
            valueText = ""
        } else {
            missing = false
            valueText = when (v) {
                is MetricValue.Numeric -> v.number.toString()
                is MetricValue.Minutes -> v.count.toString()
                else -> ""
            }
        }
        noteText = s.notes ?: ""
        actionError = null
        actionMessage = null
    }

    fun save() {
        val day = try {
            LocalDate.parse(dateText.trim())
        } catch (_: Exception) {
            actionError = "Enter a date as YYYY-MM-DD"
            return
        }
        val cid = conditionId
        if (cid == null) {
            actionError = "Choose a condition"
            return
        }
        val reading: LabReading = if (missing) {
            LabReading.Missing
        } else when (val spec = view.metricSpec) {
            is MetricSpec.Numeric -> {
                val n = valueText.trim().toBigDecimalOrNull()
                if (n == null) {
                    actionError = "Enter a numeric value or choose Missing"
                    return
                }
                LabReading.Observed(MetricValue.Numeric(n, spec.unit))
            }
            MetricSpec.Minutes -> {
                val m = valueText.trim().toLongOrNull()
                if (m == null) {
                    actionError = "Enter whole minutes or choose Missing"
                    return
                }
                LabReading.Observed(MetricValue.Minutes(m))
            }
            else -> {
                actionError = "Unsupported metric type"
                return
            }
        }
        val draft = LabSessionDraft(
            sessionId, e.id, spaceId, day, cid, reading, "Lab", noteText.trim().ifEmpty { null }, expectedRevision,
        )
        scope.launch {
            saving = true
            actionError = null
            actionMessage = null
            try {
                when (val r = repo.saveReading(e.id, draft)) {
                    is SaveResult.Saved -> {
                        actionMessage = if (r.written) "Reading saved" else "No changes"
                        reset()
                        onChanged()
                    }
                    is SaveResult.Rejected -> actionError = labError(r.error)
                }
            } catch (x: CancellationException) {
                throw x
            } catch (x: Exception) {
                actionError = x.message ?: "Could not save reading"
            } finally {
                saving = false
            }
        }
    }

    fun finish() {
        if (!approved) {
            actionError = "Approve creating the reflection note"
            return
        }
        if (noteTitle.isBlank() || noteBody.isBlank()) {
            actionError = "Reflection title and body are required"
            return
        }
        scope.launch {
            finishing = true
            actionError = null
            actionMessage = null
            try {
                when (val o = repo.finishExperiment(e.id, e.revision, LocalDate.now(), noteTitle, noteBody, finishRequestId)) {
                    is FinishOutcome.Committed -> {
                        actionMessage = if (o.replayed) "Already finished" else "Finished"
                        onChanged()
                    }
                    is FinishOutcome.Rejected -> actionError = labError(o.error)
                }
            } catch (x: CancellationException) {
                throw x
            } catch (x: Exception) {
                actionError = x.message ?: "Could not finish experiment"
            } finally {
                finishing = false
            }
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        TextButton(onClick = onBack) { Text("Back to experiments") }
        Text(e.question ?: "Untitled experiment", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Text("${view.metricName} · pinned v${e.metricVersion}")
        Text(designLabel(e.design, view.conditionNames))
        val fin = e.status as? LabStatus.Finished
        if (fin == null) Text("Active · revision ${e.revision}") else Text("Finished on ${fin.finishedOn}")
        actionError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        actionMessage?.let { Text(it) }
        Spacer(Modifier.height(8.dp))
        Text("Summary", style = MaterialTheme.typography.titleMedium)
        if (view.summary.groups.isEmpty()) Text("No readings yet.") else {
            view.summary.groups.forEach { g ->
                val name = g.conditionId?.let { view.conditionNames[it] } ?: "Condition"
                Text("$name: mean ${g.mean?.let { num(it) } ?: "—"} · n=${g.sampleCount} · missing=${g.missingCount}")
            }
            view.summary.comparisons.forEach { d ->
                Text("A mean ${d.aMean?.let { num(it) } ?: "—"} · B mean ${d.bMean?.let { num(it) } ?: "—"} · B - A ${d.bMinusA?.let { signed(it) } ?: "—"}")
            }
        }
        Spacer(Modifier.height(8.dp))
        Text("Readings", style = MaterialTheme.typography.titleMedium)
        if (view.sessions.isEmpty()) Text("No readings yet.") else view.sessions.forEach { s ->
            val name = s.conditionId?.let { view.conditionNames[it] } ?: "Condition"
            Text("${s.observedOn} · $name · ${raw(s)} · rev ${s.revision}")
            s.notes?.takeIf { it.isNotBlank() }?.let { Text("Note: $it") }
            if (fin == null) TextButton(onClick = { edit(s) }, enabled = !saving && !finishing && !busy) { Text("Edit") }
        }
        if (fin == null) {
            Spacer(Modifier.height(8.dp))
            Text(if (expectedRevision == null) "Log reading" else "Edit reading (rev $expectedRevision)", style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(dateText, { dateText = it }, label = { Text("Date (YYYY-MM-DD)") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            Text("Condition")
            Row {
                e.design.conditions.forEach { id ->
                    val name = view.conditionNames[id] ?: "Condition"
                    if (conditionId == id) Button(onClick = { conditionId = id }, enabled = !saving && !finishing) { Text(name) }
                    else OutlinedButton(onClick = { conditionId = id }, enabled = !saving && !finishing) { Text(name) }
                    Spacer(Modifier.width(8.dp))
                }
            }
            Text("Reading")
            Row {
                if (missing) Button(onClick = { missing = false }, enabled = !saving && !finishing) { Text("Value") }
                else OutlinedButton(onClick = { missing = false }, enabled = !saving && !finishing) { Text("Value") }
                Spacer(Modifier.width(8.dp))
                if (missing) OutlinedButton(onClick = { missing = true }, enabled = !saving && !finishing) { Text("Missing") }
                else Button(onClick = { missing = true }, enabled = !saving && !finishing) { Text("Missing") }
            }
            if (!missing) {
                val label = when (val spec = view.metricSpec) {
                    is MetricSpec.Numeric -> spec.unit?.let { "Value ($it)" } ?: "Value"
                    MetricSpec.Minutes -> "Minutes"
                    else -> "Value"
                }
                OutlinedTextField(
                    valueText, { valueText = it }, label = { Text(label) }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = if (view.metricSpec is MetricSpec.Minutes) KeyboardType.Number else KeyboardType.Decimal),
                )
            }
            OutlinedTextField(noteText, { noteText = it }, label = { Text("Note (optional)") }, modifier = Modifier.fillMaxWidth())
            Row {
                Button(onClick = { save() }, enabled = !saving && !finishing && !busy) { Text("Save reading") }
                Spacer(Modifier.width(8.dp))
                TextButton(onClick = { reset(); actionError = null }, enabled = !saving && !finishing && !busy) { Text("New reading") }
            }
            Spacer(Modifier.height(8.dp))
            Text("Finish reflection", style = MaterialTheme.typography.titleMedium)
            Text("Creates one Note in the shared offline database. No tasks are changed.")
            OutlinedTextField(noteTitle, { noteTitle = it }, label = { Text("Note title") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            OutlinedTextField(noteBody, { noteBody = it }, label = { Text("Reflection note body") }, modifier = Modifier.fillMaxWidth())
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(approved, { approved = it == true }, enabled = !finishing && !saving)
                Text("I approve creating this note")
            }
            Button(onClick = { finish() }, enabled = approved && noteTitle.isNotBlank() && noteBody.isNotBlank() && !finishing && !saving && !busy) {
                Text("Finish and create note")
            }
        } else {
            Spacer(Modifier.height(8.dp))
            val nid = view.finishedNoteId
            if (nid != null) {
                Text("Reflection note #$nid")
                OutlinedButton(onClick = { onOpenNote(nid) }) { Text("Open note") }
            } else Text("Finished note id is unavailable", color = MaterialTheme.colorScheme.error)
        }
    }
}

private fun designLabel(d: LabDesign, n: Map<UUID, String>) = when (d) {
    is LabDesign.Observe -> "Observe ${n[d.conditionId] ?: "Condition"}"
    is LabDesign.Compare -> "Compare ${n[d.conditionA] ?: "A"} vs ${n[d.conditionB] ?: "B"}"
}

private fun num(v: BigDecimal): String {
    val s = v.stripTrailingZeros()
    return if (s.scale() < 0) s.setScale(0).toPlainString() else s.toPlainString()
}

private fun signed(v: BigDecimal): String {
    val t = num(v)
    return if (v.signum() > 0) "+$t" else t
}

private fun raw(s: LabSession): String = when (val v = s.observation?.value) {
    null -> "Missing"
    is MetricValue.Numeric -> v.number.toString() + (v.unit?.let { " $it" } ?: "")
    is MetricValue.Minutes -> "${v.count} min"
    else -> v.toString()
}

private fun labError(e: LabError): String = when (e) {
    LabError.EXPERIMENT_MISMATCH -> "Experiment mismatch"
    LabError.SPACE_MISMATCH -> "Space mismatch"
    LabError.WRONG_CONDITION -> "Choose a condition from this experiment"
    LabError.UNSUPPORTED_METRIC -> "This metric type is not supported in Lab"
    LabError.VALUE_TYPE -> "Value type does not match the metric"
    LabError.UNIT_MISMATCH -> "Unit does not match the metric"
    LabError.NEGATIVE_DURATION -> "Duration cannot be negative"
    LabError.METRIC_MISMATCH -> "Metric version is unavailable"
    LabError.OLD_METRIC_REVISION -> "Metric revision is older than the experiment"
    LabError.PLAN_NOT_REVISED -> "Metric revision is newer than the experiment"
    LabError.INVALID_OBSERVATION -> "Reading is invalid"
    LabError.STALE_REVISION -> "The record changed. Reload and try again."
    LabError.CONFLICT -> "Conflict while saving"
    LabError.NOT_FOUND -> "Record not found"
    LabError.DENIED -> "Permission denied"
    LabError.ALREADY_FINISHED -> "Experiment is already finished"
    LabError.MISSING_NOTE -> "Reflection title and body are required"
    LabError.MISSING_LINKS -> "Note link is required"
    LabError.CANCELLED -> "Cancelled"
    LabError.FAILED -> "Operation failed"
}
