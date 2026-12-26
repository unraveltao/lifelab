package com.unravel.lifelab.nativeapp

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun InsightsScreen(
    db: LifeDatabase,
    personal: PersonalState,
    onBack: () -> Unit,
    onOpenRecord: (RecordId) -> Unit,
) {
    BackHandler(onBack = onBack)
    var spaceName by rememberSaveable { mutableStateOf(PersonalSpace.HEALTH.name) }
    val space = PersonalSpace.entries.singleOrNull { it.name == spaceName }
    var days by rememberSaveable { mutableStateOf(7) }
    var firstKey by rememberSaveable { mutableStateOf("") }
    var secondKey by rememberSaveable { mutableStateOf("") }
    var savedNoteId by rememberSaveable { mutableStateOf(0L) }
    var catalog by remember { mutableStateOf<InsightCatalog?>(null) }
    var comparison by remember { mutableStateOf<InsightComparison?>(null) }
    var loading by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val repository = remember(db, personal, space) { InsightsRepository(db, personal, space) }
    val flow = remember(repository) { repository.observe() }
    val snapshot by flow.collectAsStateWithLifecycle(initialValue = null)
    val scope = rememberCoroutineScope()

    LaunchedEffect(snapshot, space, days, firstKey, secondKey) {
        val current = snapshot ?: return@LaunchedEffect
        loading = true
        error = null
        try {
            val state = repository.state(
                current,
                firstKey.takeIf { it.isNotBlank() },
                secondKey.takeIf { it.isNotBlank() },
                days,
                LocalDate.now()
            )
            catalog = state.catalog
            comparison = state.comparison
        } catch (e: Exception) {
            error = e.message ?: "Insights unavailable"
            catalog = null
            comparison = null
        } finally {
            loading = false
        }
    }

    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("Insights", style = MaterialTheme.typography.headlineSmall)
            TextButton(onClick = onBack) { Text("Back") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (option in PersonalSpace.entries) {
                FilterChip(
                    selected = space == option,
                    onClick = {
                        spaceName = option.name
                        firstKey = ""
                        secondKey = ""
                        savedNoteId = 0L
                        catalog = null
                        comparison = null
                    },
                    label = { Text(option.title) }
                )
            }
            FilterChip(selected = space == null, onClick = {
                spaceName = "BOTH"; firstKey = ""; secondKey = ""; savedNoteId = 0L; catalog = null; comparison = null
            }, label = { Text("Both") })
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (option in listOf(7, 14, 30)) {
                FilterChip(
                    selected = days == option,
                    onClick = { days = option; savedNoteId = 0L },
                    label = { Text("$option days") }
                )
            }
        }
        val cat = catalog
        if (cat == null) {
            if (loading) Text("Loading...")
            error?.let { Text(it) }
        } else {
            if (cat.metrics.size < 2) {
                Text("No two permitted numeric or ordinal metrics are available in ${space?.title ?: "both spaces"}.")
            } else {
                MetricPicker(
                    "Select first metric", cat.metrics, firstKey.takeIf { it.isNotBlank() }
                ) { firstKey = it ?: ""; savedNoteId = 0L }
                MetricPicker(
                    "Select second metric", cat.metrics, secondKey.takeIf { it.isNotBlank() }
                ) { secondKey = it ?: ""; savedNoteId = 0L }
            }
            if (cat.unsupported.isNotEmpty()) {
                Text(
                    "Unsupported sources (not imported): ${cat.unsupported.joinToString()}",
                    style = MaterialTheme.typography.bodySmall
                )
            }
            if (firstKey.isBlank() || secondKey.isBlank()) {
                Text("Select two metrics to compare.")
            } else if (firstKey == secondKey) {
                Text("Choose two different metrics.")
            }
            if (loading) Text("Loading...")
            error?.let { Text(it) }
            val cmp = comparison?.takeIf { it.space == space && it.firstMetric?.key == firstKey && it.secondMetric?.key == secondKey && it.window.dayCount == days }
            if (cmp != null) {
                if (cmp.unavailable != null) {
                    Text(cmp.unavailable)
                } else {
                    Text("Current ${cmp.window.start} to ${cmp.window.end}: ${cmp.matchedCurrent} matched, ${cmp.incompleteCurrent} incomplete")
                    Text("Previous ${cmp.previousWindow.start} to ${cmp.previousWindow.end}: ${cmp.matchedPrevious} matched, ${cmp.incompletePrevious} incomplete")
                    if (!cmp.hasData) {
                        Text("No observations for the selected metrics in this window.")
                    } else {
                        DateRows("Current window", cmp.current, cmp.firstMetric, cmp.secondMetric, onOpenRecord)
                        DateRows("Previous window", cmp.previous, cmp.firstMetric, cmp.secondMetric, onOpenRecord)
                        Button(
                            onClick = {
                                scope.launch {
                                    saving = true
                                    error = null
                                    try {
                                        val id = repository.saveAsNote(cmp)
                                        if (id == null) error = "Save unavailable" else savedNoteId = id
                                    } catch (e: Exception) {
                                        error = e.message ?: "Save unavailable"
                                    } finally {
                                        saving = false
                                    }
                                }
                            },
                            enabled = !saving && !loading
                        ) { Text(if (saving) "Saving..." else "Save as Note") }
                    }
                    if (savedNoteId > 0L) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text("Saved note #$savedNoteId")
                            TextButton(onClick = { onOpenRecord(RecordId.Note(savedNoteId)) }) {
                                Text("Open note")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MetricPicker(
    label: String,
    metrics: List<InsightMetric>,
    selected: String?,
    onSelect: (String?) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth()) {
        OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth()) {
            Text(selected?.let { key -> metrics.firstOrNull { it.key == key }?.name } ?: label)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            for (metric in metrics) {
                DropdownMenuItem(
                    text = { Text("${metric.name} (${metric.kind.name.lowercase()})") },
                    onClick = { onSelect(metric.key); expanded = false }
                )
            }
        }
    }
}

@Composable
private fun DateRows(
    title: String,
    rows: List<InsightDayRow>,
    first: InsightMetric?,
    second: InsightMetric?,
    onOpenRecord: (RecordId) -> Unit,
) {
    Text(title, style = MaterialTheme.typography.titleMedium)
    for (row in rows) {
        Column(
            Modifier.fillMaxWidth().padding(vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(row.date.toString())
            Text("${first?.name ?: "First"}: ${row.firstText}")
            SourceButtons(row.firstLinks, onOpenRecord)
            Text("${second?.name ?: "Second"}: ${row.secondText}")
            SourceButtons(row.secondLinks, onOpenRecord)
            Text(if (row.matched) "Matched" else "Incomplete", style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun SourceButtons(
    links: List<InsightSourceLink>,
    onOpenRecord: (RecordId) -> Unit,
) {
    if (links.isEmpty()) return
    Row(
        Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        for (link in links) {
            TextButton(onClick = { onOpenRecord(link.record) }) {
                Text("Source ${link.record.id.toString().take(8)}")
            }
        }
    }
}
