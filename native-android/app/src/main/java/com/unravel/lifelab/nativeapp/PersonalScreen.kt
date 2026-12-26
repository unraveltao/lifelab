package com.unravel.lifelab.nativeapp

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp

internal fun PersonalState.quickActions(space: PersonalSpace): List<Pair<String, () -> Unit>> =
    space.createKinds().map { kind ->
        kind.personalLabel() to { open(PersonalPage.Edit(space, kind)) }
    } + listOf<Pair<String, () -> Unit>>(
        "Linked task" to { open(PersonalPage.Write(space, space.ref, task = true)) },
        "My metrics" to { open(PersonalPage.Metrics(space)) },
    )

@Composable
internal fun PersonalGlyph(space: PersonalSpace) {
    val ink = LocalContentColor.current
    Canvas(Modifier.size(24.dp)) {
        val u = size.minDimension / 24
        val pen = Stroke(1.65f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
        if (space == PersonalSpace.HEALTH) {
            drawCircle(ink, 9.5f * u, style = pen)
            drawLine(ink, Offset(7.5f * u, 12 * u), Offset(16.5f * u, 12 * u), pen.width, StrokeCap.Round)
            drawLine(ink, Offset(12 * u, 7.5f * u), Offset(12 * u, 16.5f * u), pen.width, StrokeCap.Round)
        } else {
            drawPath(Path().apply {
                moveTo(7 * u, 18 * u)
                cubicTo(-2 * u, 12 * u, 5 * u, 1 * u, 14 * u, 3 * u)
                cubicTo(24 * u, 5 * u, 23 * u, 20 * u, 12 * u, 21 * u)
                cubicTo(6 * u, 21 * u, 7 * u, 8 * u, 13 * u, 8 * u)
                cubicTo(17 * u, 8 * u, 17 * u, 14 * u, 13 * u, 14 * u)
            }, ink, style = pen)
        }
    }
}

@Composable
internal fun PersonalScreen(
    state: PersonalState,
    page: PersonalPage,
    bottomBar: @Composable () -> Unit,
    onImport: (@Composable (PersonalRepository, () -> Unit) -> Unit)? = null,
) {
    val space = page.space
    val repository = state.repository(space)
    if (page is PersonalPage.File) {
        PersonalFile(state, page)
        return
    }
    if (page is PersonalPage.Import) {
        if (onImport == null) {
            LaunchedEffect(page) { state.back() }
            return
        }
        Surface(Modifier.fillMaxSize()) {
            Box(Modifier.safeDrawingPadding()) { onImport(repository, state::back) }
        }
        return
    }
    var discard by remember(page) { mutableStateOf(false) }
    fun back() {
        if (state.busy) return
        if (page.dirty) discard = true else state.back()
    }
    BackHandler { back() }
    if (discard) FinanceConfirm("Discard changes?", "Your unsaved edits will be lost.", "Discard",
        { discard = false }, state::back)
    Scaffold(containerColor = MaterialTheme.colorScheme.surface,
        bottomBar = { if (page is PersonalPage.Home) bottomBar() }) { insets ->
        Column(Modifier.fillMaxSize().padding(insets).consumeWindowInsets(insets).imePadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = ::back, enabled = !state.busy) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                Column(Modifier.weight(1f)) {
                    if (page !is PersonalPage.Home) Text(space.title, style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(page.title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                }
                if (page is PersonalPage.Home) IconButton(onClick = {
                    state.open(PersonalPage.Records(space, RecordSection.ALL))
                }, enabled = !state.busy, modifier = Modifier.semantics { contentDescription = "Search records" }) {
                    PaperIcon(PaperSymbol.SEARCH)
                }
            }
            if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            state.error?.let {
                Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(it, Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                        color = MaterialTheme.colorScheme.error)
                    TextButton({ state.error = null }) { Text("Dismiss") }
                }
            }
            key(page) {
                when (page) {
                    is PersonalPage.Home -> SpaceOverview(state, space, onImport != null)
                    is PersonalPage.Records -> SpaceRecords(state, page)
                    is PersonalPage.Edit -> PersonalEditor(state, page)
                    is PersonalPage.Detail -> when (page.ref.kind) {
                        DomainRecordKind.METRIC_DEFINITION, DomainRecordKind.METRIC_OBSERVATION -> PersonalMetricDetail(state, page)
                        else -> EntryDetail(state, page)
                    }
                    is PersonalPage.Links -> PersonalLinks(state, page)
                    is PersonalPage.Pick -> PersonalPicker(state, page)
                    is PersonalPage.Metrics -> PersonalMetrics(state, space)
                    is PersonalPage.Define -> DefineMetric(state, page)
                    is PersonalPage.Read -> AddReading(state, page)
                    is PersonalPage.Import, is PersonalPage.Write, is PersonalPage.Local, is PersonalPage.File -> Unit
                }
            }
        }
    }
}

@Composable
internal fun PaperColumn(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
}

@Composable
internal fun PaperField(label: String, text: String, enabled: Boolean, lines: Int = 1, change: (String) -> Unit) {
    OutlinedTextField(text, change, Modifier.fillMaxWidth(), enabled = enabled, label = { Text(label) },
        minLines = lines)
}

@Composable
internal fun PaperToggle(label: String, value: Boolean, enabled: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(value, enabled, Role.Checkbox, onValueChange = change).heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Checkbox(value, onCheckedChange = null, enabled = enabled)
        Text(label, Modifier.weight(1f))
    }
}

@Composable
internal fun PersonalRow(
    title: String, caption: String? = null, status: String? = null, enabled: Boolean = true, open: () -> Unit,
) {
    Row(Modifier.fillMaxWidth().clickable(enabled = enabled, role = Role.Button, onClick = open)
        .heightIn(min = 48.dp).padding(vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        status?.let { StatusIcon(it, iconSize = 20.dp) }
        val completed = status == StatusLogic.DONE
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium,
                textDecoration = if (completed) TextDecoration.LineThrough else null,
                color = if (completed) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
            caption?.let { FinanceCaption(it) }
        }
        val ink = MaterialTheme.colorScheme.onSurfaceVariant
        Canvas(Modifier.size(14.dp)) {
            val u = size.width / 14
            drawPath(Path().apply { moveTo(5 * u, 2 * u); lineTo(10 * u, 7 * u); lineTo(5 * u, 12 * u) },
                ink, style = Stroke(1.5f * u, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

@Composable
internal fun ActivityItem(state: PersonalState, space: PersonalSpace, row: ActivityRow) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (row.taskStatus == null) {
            PaperIcon(row.symbol())
            Spacer(Modifier.width(12.dp))
        }
        Box(Modifier.weight(1f)) {
            PersonalRow(row.title, row.caption, row.taskStatus, !state.busy) { state.follow(space, row.target) }
        }
    }
}

@Composable
private fun SpaceRecords(state: PersonalState, page: PersonalPage.Records) {
    val space = page.space
    val active = page.lifecycle == LifecycleState.ACTIVE
    val kinds = page.section.kinds(space)
    val all = page.section == RecordSection.ALL
    val filters = kinds.map { it.personalLabel() } + if (all && active) listOf("Reading", "Note", "Task") else emptyList()
    FinanceRead(page, page.lifecycle, source = { state.timeline(space, page.section, page.lifecycle) }) { rows ->
        val visible = remember(rows, page.filter, page.query) { rows.filter { it.matches(page.filter, page.query) } }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp)) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(page.query, { page.query = it }, Modifier.fillMaxWidth(),
                        label = { Text("Search records") }, singleLine = true)
                    FinanceChoices(listOf(LifecycleState.ACTIVE, LifecycleState.ARCHIVED, LifecycleState.TRASH),
                        page.lifecycle, { it.replaceFirstChar { c -> c.uppercase() } }) {
                        page.lifecycle = it
                        page.filter = null
                    }
                    FinanceChoices(listOf<String?>(null) + filters, page.filter, { it ?: "All" }) { page.filter = it }
                    if (active) {
                        var adding by remember { mutableStateOf(false) }
                        Box {
                            TextButton({ adding = true }) { Text("Add record") }
                            DropdownMenu(adding, { adding = false }) {
                                kinds.filter { it != DomainRecordKind.SYMPTOM_UPDATE }.forEach { kind ->
                                    DropdownMenuItem(text = { Text(kind.personalLabel()) }, onClick = {
                                        adding = false
                                        state.open(PersonalPage.Edit(space, kind))
                                    })
                                }
                            }
                        }
                    }
                    if (visible.isEmpty()) FinanceCaption("No matching records.")
                }
            }
            visible.groupBy { it.group }.forEach { (group, entries) ->
                item { HorizontalDivider(); FinanceHeading(group.label) }
                items(entries, key = { it.target.orderKey }) { row ->
                    val ref = row.target as? RecordId.Domain
                    if (active || ref == null) ActivityItem(state, space, row)
                    else PersonalRow(row.title, row.caption) { state.open(PersonalPage.Detail(space, ref, page.lifecycle)) }
                }
            }
        }
    }
}
