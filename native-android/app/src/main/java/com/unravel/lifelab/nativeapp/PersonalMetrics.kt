package com.unravel.lifelab.nativeapp

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.time.LocalDate

private fun MetricSnapshot.nextPin(): Int {
    val last = definitions.mapNotNull { it.pinOrder }.maxOrNull() ?: return 0
    return if (last == Int.MAX_VALUE) last else last + 1
}

@Composable
internal fun PersonalMetrics(state: PersonalState, space: PersonalSpace) {
    val metrics = state.repository(space).metrics
    FinanceRead(metrics, source = { metrics.observe() }) { snapshot ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp)) {
            item {
                FinanceAction("New metric") { state.open(PersonalPage.Define(space)) }
                if (snapshot.definitions.isEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    FinanceCaption("No metrics yet. Pin any you want to see on the ${space.title} overview.")
                }
            }
            val grouped = snapshot.definitions.groupBy {
                when {
                    it.archived -> "Archived"
                    it.visibleOnOverview -> "Pinned"
                    else -> "Other metrics"
                }
            }
            for (label in listOf("Pinned", "Other metrics", "Archived")) {
                val group = grouped[label] ?: continue
                item { FinanceHeading(label) }
                items(group, key = { it.id }) { metric ->
                    val enabled = !state.busy
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        PaperIcon(metric.icon.symbol)
                        Box(Modifier.weight(1f).padding(start = 12.dp)) {
                            PersonalRow(metric.name, "${metric.spec.description()} · v${metric.version}", enabled = enabled) {
                                state.follow(space, space.domain(DomainRecordKind.METRIC_DEFINITION, metric.id))
                            }
                        }
                        if (!metric.archived) Switch(metric.visibleOnOverview, { pin ->
                            state.perform("Metric changed. Check the new pin order and try again.") {
                                metrics.saveDefinition(metric.display(metric.name, if (pin) snapshot.nextPin() else null), metric)
                            }
                        }, enabled = enabled, modifier = Modifier.semantics { contentDescription = "Pin ${metric.name}" })
                    }
                    if (metric.visibleOnOverview && group.size > 1) {
                        val index = group.indexOf(metric)
                        Row {
                            fun move(step: Int) = state.perform("Pinned metrics changed. Review the new order.") {
                                metrics.movePin(group, metric.id, step)
                            }
                            TextButton({ move(-1) }, enabled = enabled && index > 0) { Text("Move up") }
                            TextButton({ move(1) }, enabled = enabled && index < group.lastIndex) { Text("Move down") }
                        }
                    }
                    HorizontalDivider()
                }
            }
        }
    }
}

@Composable
internal fun DefineMetric(state: PersonalState, page: PersonalPage.Define) {
    val fields = page.fields
    val enabled = !state.busy
    fun set(next: DefinitionFields) {
        state.error = null
        page.fields = next
    }
    PaperColumn {
        PaperField("Metric name", fields.name, enabled) { set(fields.copy(name = it)) }
        FinanceHeading("Value type")
        FinanceChoices(MetricType.entries, fields.type, { it.label }, enabled) { set(fields.copy(type = it)) }
        when (fields.type) {
            MetricType.NUMBER -> {
                PaperToggle("Unitless", fields.unitless, enabled) { set(fields.copy(unitless = it)) }
                if (!fields.unitless) PaperField("Unit", fields.unit, enabled) { set(fields.copy(unit = it)) }
            }
            MetricType.PAIR -> {
                PaperField("First component", fields.first, enabled) { set(fields.copy(first = it)) }
                PaperField("Second component", fields.second, enabled) { set(fields.copy(second = it)) }
                PaperField("Shared unit", fields.unit, enabled) { set(fields.copy(unit = it)) }
            }
            MetricType.ORDINAL -> PaperField("Ordered categories · one per line", fields.choices, enabled, 4) {
                set(fields.copy(choices = it))
            }
            MetricType.DURATION -> FinanceCaption("Record duration in whole minutes.")
            MetricType.TEXT -> FinanceCaption("Each reading keeps the original text.")
        }
        FinanceHeading("Icon")
        Row(verticalAlignment = Alignment.CenterVertically) {
            PaperIcon(fields.icon.symbol)
            Box(Modifier.weight(1f).padding(start = 12.dp)) {
                FinanceChoices(MetricIcon.entries, fields.icon, { it.optionLabel() }, enabled) { set(fields.copy(icon = it)) }
            }
        }
        FinanceHeading("Overview display")
        FinanceChoices(MetricOverview.entries, fields.overview,
            { if (it == MetricOverview.LATEST) "Latest reading" else "Reading count" }, enabled) {
            set(fields.copy(overview = it))
        }
        PaperToggle("Pin on ${page.space.title} overview", fields.pin, enabled) { set(fields.copy(pin = it)) }
        FinanceRead(page, source = { state.repository(page.space).metrics.observe() }) { snapshot ->
            FinanceAction(if (page.old == null) "Create metric" else "Save metric", enabled && page.dirty) {
                state.define(page, snapshot.nextPin())
            }
        }
    }
    page.pending?.let { next ->
        FinanceConfirm("Create version ${next.version}?",
            "${next.spec.description()}\n\nExisting readings will keep their original scale and unit. The overview will use the new version.",
            "Create version", { page.pending = null }) { state.define(page, next.pinOrder ?: 0, next) }
    }
}

@Composable
internal fun AddReading(state: PersonalState, page: PersonalPage.Read) {
    val metric = page.definition
    val fields = page.fields
    val enabled = !state.busy
    fun set(next: ReadingFields) {
        state.error = null
        page.fields = next
    }
    PaperColumn {
        Text(metric.name, style = MaterialTheme.typography.headlineSmall)
        FinanceCaption("${metric.spec.description()} · v${metric.version}")
        PaperField("Observed date · YYYY-MM-DD", fields.day, enabled) { set(fields.copy(day = it)) }
        when (val type = metric.spec) {
            is MetricSpec.Numeric -> PaperField("Value · ${type.unit ?: "unitless"}", fields.first, enabled) {
                set(fields.copy(first = it))
            }
            is MetricSpec.Pair -> {
                PaperField("${type.first} · ${type.unit}", fields.first, enabled) { set(fields.copy(first = it)) }
                PaperField("${type.second} · ${type.unit}", fields.second, enabled) { set(fields.copy(second = it)) }
            }
            MetricSpec.Minutes -> PaperField("Minutes", fields.first, enabled) { set(fields.copy(first = it)) }
            MetricSpec.Text -> PaperField("Recorded text", fields.first, enabled, 3) { set(fields.copy(first = it)) }
            is MetricSpec.Ordinal -> Column(Modifier.selectableGroup()) {
                type.options.forEach { option ->
                    val selected = fields.first == option
                    Row(Modifier.fillMaxWidth().selectable(selected, enabled, Role.RadioButton) {
                        set(fields.copy(first = option))
                    }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected, onClick = null, enabled = enabled)
                        Text(option, Modifier.weight(1f).padding(start = 12.dp))
                    }
                }
            }
        }
        PaperField("Source", fields.source, enabled) { set(fields.copy(source = it)) }
        FinanceAction("Save reading", enabled) { state.record(page) }
    }
}

@Composable
internal fun PersonalMetricDetail(state: PersonalState, page: PersonalPage.Detail) {
    val metrics = state.repository(page.space).metrics
    FinanceRead(page, source = { metrics.observe() }) { snapshot ->
        val reading = page.ref.kind == DomainRecordKind.METRIC_OBSERVATION
        val row = if (reading) snapshot.observations.singleOrNull { it.id == page.ref.id } else null
        val id = if (reading) row?.definition?.id else page.ref.id
        val metric = snapshot.definitions.singleOrNull { it.id == id }
        when {
            metric == null -> Text("Metric unavailable.", Modifier.padding(16.dp))
            row != null -> PaperColumn {
                Text(row.definition.name, style = MaterialTheme.typography.headlineSmall)
                DetailField("Recorded value", row.recordedValue())
                DetailField("Observed", row.observedOn.toString())
                DetailField("Source", row.source)
                DetailField("Version ${row.definition.version}", row.definition.spec.description())
                PersonalRow("Metric history", metric.name) {
                    state.follow(page.space, page.space.domain(DomainRecordKind.METRIC_DEFINITION, metric.id))
                }
                if (!metric.archived) RelatedSummary(state, page.space, page.ref)
            }
            else -> MetricHistory(state, page, metric, snapshot)
        }
    }
}

@Composable
private fun MetricHistory(
    state: PersonalState, page: PersonalPage.Detail, metric: MetricDefinition, snapshot: MetricSnapshot,
) {
    var window by remember(page) { mutableStateOf(ReadingWindow.ALL) }
    val today = LocalDate.now()
    val rows = remember(snapshot, metric, window, today) {
        snapshot.observations.filter {
            it.definition.id == metric.id && window.includes(it.observedOn, today)
        }.sortedByDescending { it.observedOn }
    }
    var confirm by remember { mutableStateOf<MetricDefinition?>(null) }
    val enabled = !state.busy
    val repository = state.repository(page.space).metrics
    fun update(old: MetricDefinition, next: MetricDefinition) {
        state.perform("Metric changed or unavailable. Review the latest definition.") {
            repository.saveDefinition(next, expected = old)
        }
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp)) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(metric.name, style = MaterialTheme.typography.headlineSmall)
                FinanceCaption("${metric.spec.description()} · v${metric.version}")
                if (metric.archived) FinanceCaption("Archived")
                else {
                    val latest = snapshot.latestFor(metric)
                    latest.forEach { reading ->
                        Text(reading.recordedValue(), style = MaterialTheme.typography.headlineMedium)
                        FinanceCaption("${reading.observedOn} · ${reading.source}")
                    }
                    FinanceAction("New reading", enabled) { state.open(PersonalPage.Read(page.space, metric)) }
                    TextButton({ state.open(PersonalPage.Define(page.space, metric)) }, enabled = enabled) {
                        Text("Edit metric")
                    }
                }
                Row {
                    if (!metric.archived) TextButton({
                        val order = if (metric.visibleOnOverview) null else snapshot.nextPin()
                        update(metric, metric.display(metric.name, order))
                    }, enabled = enabled) { Text(if (metric.visibleOnOverview) "Unpin" else "Pin") }
                    TextButton({ confirm = metric }, enabled = enabled) {
                        Text(if (metric.archived) "Unarchive" else "Archive")
                    }
                }
                if (!metric.archived) RelatedSummary(state, page.space, page.ref)
                HorizontalDivider()
                FinanceHeading("Reading history")
                FinanceChoices(ReadingWindow.entries, window, { it.label }) { window = it }
                if (window.days != null) FinanceCaption("Through $today, inclusive")
                if (rows.isEmpty()) FinanceCaption("No readings for this period.")
            }
        }
        rows.groupBy { it.definition.version }.toSortedMap(reverseOrder()).forEach { (version, history) ->
            item {
                FinanceHeading("Version $version")
                FinanceCaption(history.first().definition.spec.description())
                HistoryPlot(history)
            }
            items(history, key = { it.id }) { row ->
                PersonalRow(row.recordedValue(), "${row.observedOn} · ${row.definition.name} · v$version · ${row.source}",
                    enabled = enabled) { state.follow(page.space, row.activity().target) }
                HorizontalDivider()
            }
        }
    }
    confirm?.let { expected ->
        val label = if (expected.archived) "Unarchive" else "Archive"
        FinanceConfirm("$label metric?", "The recorded values and their original units will be kept.", label,
            { confirm = null }) {
            confirm = null
            update(expected, expected.archive(!expected.archived))
        }
    }
}

@Composable
private fun HistoryPlot(history: List<MetricObservation>) {
    val marks = remember(history) { historyMarks(history) }
    if (marks.isEmpty()) return
    val spec = history.first().definition.spec
    val ink = MaterialTheme.colorScheme.onSurface
    val edge = MaterialTheme.colorScheme.outlineVariant
    val label = when (spec) {
        is MetricSpec.Pair -> "Filled · ${spec.first}    Ring · ${spec.second}"
        is MetricSpec.Ordinal, MetricSpec.Text -> "Recorded dates"
        else -> "Recorded values"
    }
    val dates = "${history.last().observedOn} to ${history.first().observedOn}"
    Column(Modifier.padding(vertical = 10.dp)) {
        FinanceCaption(label)
        Canvas(Modifier.fillMaxWidth().height(if (spec is MetricSpec.Ordinal || spec == MetricSpec.Text) 36.dp else 92.dp)
            .semantics { contentDescription = "${history.size} readings, $dates. Values listed below." }) {
            val pad = 8.dp.toPx()
            drawLine(edge, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx())
            for (mark in marks) {
                val point = Offset(pad + (size.width - 2 * pad) * mark.x, pad + (size.height - 2 * pad) * mark.y)
                if (mark.second) drawCircle(ink, 6.dp.toPx(), point, style = Stroke(1.5.dp.toPx()))
                else drawCircle(ink, 3.dp.toPx(), point)
            }
        }
        Text(dates, style = MaterialTheme.typography.labelMedium)
    }
}
