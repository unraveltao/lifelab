package com.unravel.lifelab.nativeapp

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.LocalDate
import kotlinx.coroutines.flow.map

@Composable
internal fun PersonalOverview(
    db: LifeDatabase,
    openNotes: () -> Unit,
    openTasks: () -> Unit,
    openTodayTasks: () -> Unit,
    openFiles: () -> Unit,
    pinnedReadings: @Composable () -> Unit = {},
    activityData: ActivityData? = null,
    selectedDate: LocalDate = LocalDate.now(),
    onSelectedDate: (LocalDate) -> Unit = {},
    onOpenCalendar: (LocalDate) -> Unit = {},
    activityKind: String = ACTIVITY_KIND_ALL,
    onActivityKindChange: (String) -> Unit = {},
    includeArchived: Boolean = false,
    onIncludeArchivedChange: (Boolean) -> Unit = {},
    onOpenRecord: (RecordId) -> Unit = {},
    layout: OverviewLayout = OverviewLayoutPolicy.default,
    onOpenSettings: () -> Unit = {},
    scrollState: ScrollState = rememberScrollState(),
    restoreScrollPosition: Int? = null,
    onScrollRestored: () -> Unit = {},
) {
    LaunchedEffect(restoreScrollPosition, activityData) {
        if (restoreScrollPosition != null) {
            withFrameNanos { }
            withFrameNanos { }
            scrollState.scrollTo(restoreScrollPosition.coerceAtMost(scrollState.maxValue))
            onScrollRestored()
        }
    }
    val notes by remember(db) { db.noteDao().observeByLifecycle(LifecycleState.ACTIVE) }.collectAsStateWithLifecycle(initialValue = null)
    val tasks by remember(db) { db.taskDao().observeByLifecycle(LifecycleState.ACTIVE) }.collectAsStateWithLifecycle(initialValue = null)
    val files by remember(db) { db.storedFileDao().observeAll() }.collectAsStateWithLifecycle(initialValue = null)
    val today = LocalDate.now().toString()
    val todayCount = tasks?.count { it.plannedDate == today || it.deadlineDate == today }
    Column(
        Modifier.fillMaxSize().verticalScroll(scrollState).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Overview", style = MaterialTheme.typography.headlineSmall)
        Text("Your workspace", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        val visible = layout.order.filter { layout.isVisible(it) }
        val countModules = setOf(OverviewModule.Notes, OverviewModule.OpenTasks, OverviewModule.Today, OverviewModule.Files)
        val tile: @Composable (OverviewModule, Modifier) -> Unit = { module, modifier ->
            when (module) {
                OverviewModule.Notes -> MetricCard("Notes", notes?.size, modifier, openNotes)
                OverviewModule.OpenTasks -> MetricCard("Open tasks", tasks?.count { it.status != StatusLogic.DONE }, modifier, openTasks)
                OverviewModule.Today -> MetricCard("Today", todayCount, modifier, openTodayTasks)
                OverviewModule.Files -> MetricCard("Files", files?.size, modifier, openFiles)
                else -> Unit
            }
        }
        var index = 0
        while (index < visible.size) {
            val module = visible[index]
            val next = visible.getOrNull(index + 1)
            if (module in countModules) {
                if (next != null && next in countModules) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        tile(module, Modifier.weight(1f))
                        tile(next, Modifier.weight(1f))
                    }
                    index += 2
                } else {
                    tile(module, Modifier.fillMaxWidth())
                    index++
                }
            } else {
                when (module) {
                    OverviewModule.PinnedReadings -> pinnedReadings()
                    OverviewModule.TaskStatus -> {
                        Text("Tasks", style = MaterialTheme.typography.titleMedium)
                        val entries = tasks
                        if (entries == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                        else StatusLogic.STATUSES.forEach { state ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                StatusIcon(status = state, iconSize = 20.dp)
                                Text(StatusLogic.label(state), Modifier.weight(1f).padding(start = 12.dp))
                                Text(entries.count { it.status == state }.toString(), style = MaterialTheme.typography.titleMedium)
                            }
                        }
                    }
                    else -> Unit
                }
                index++
            }
        }
        ActivityOverviewSection(
            data = activityData,
            selectedDate = selectedDate,
            onSelectDate = onSelectedDate,
            onOpenCalendar = onOpenCalendar,
            onOpenRecord = onOpenRecord,
            kind = activityKind,
            onKindChange = onActivityKindChange,
            includeArchived = includeArchived,
            onIncludeArchivedChange = onIncludeArchivedChange,
            todaySummaryCount = todayCount,
        )
        OutlinedCard(onClick = onOpenSettings, modifier = Modifier.fillMaxWidth()) {
            Text("Overview settings", Modifier.padding(16.dp))
        }
    }
}

@Composable
internal fun PinnedReadings(metrics: MetricRepository) {
    val today = financeToday()
    FinanceRead(metrics, today, showProgress = false, source = {
        metrics.observe().map { it.pinnedReadings(today) }
    }) { readings ->
        readings.forEach { (name, value) ->
            Text(name, style = MaterialTheme.typography.titleMedium)
            Text(value, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

// Keep pins in the personal overview. Never display a prior version's reading under a new unit.
internal fun MetricSnapshot.pinnedReadings(today: LocalDate): List<Pair<String, String>> {
    val byDefinition = observations.filter { it.observedOn <= today }
        .groupBy { Triple(it.definition.spaceId, it.definition.id, it.definition.version) }
    return definitions.filter { it.visibleOnOverview }.sortedBy { it.pinOrder }.flatMap { current ->
        val rows = byDefinition[Triple(current.spaceId, current.id, current.version)].orEmpty()
        val latest = rows.maxOfOrNull { it.observedOn }
        rows.filter { it.observedOn == latest }.map { row ->
            val label = when (val value = row.value) {
                is MetricValue.Numeric -> listOfNotNull(value.number.toString(), value.unit).joinToString(" ")
                is MetricValue.Pair -> {
                    val spec = row.definition.spec as MetricSpec.Pair
                    "${spec.first} ${value.first} · ${spec.second} ${value.second} ${value.unit}"
                }
                is MetricValue.Minutes -> "${value.count} min"
                is MetricValue.Ordinal -> value.label
                is MetricValue.Text -> value.raw
            }
            current.name to "$label · ${row.observedOn}"
        }
    }
}

@Composable
private fun MetricCard(label: String, count: Int?, modifier: Modifier, onClick: () -> Unit) {
    OutlinedCard(onClick = onClick, modifier = modifier) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            Text(count?.toString() ?: "…", style = MaterialTheme.typography.headlineMedium)
        }
    }
}

@Composable
internal fun PersonalMenu(
    openFiles: () -> Unit,
    openLab: () -> Unit,
    openSettings: () -> Unit,
    openBackup: () -> Unit,
    openFinance: () -> Unit,
    openCalendar: () -> Unit,
    openFitness: () -> Unit,
    openInsights: () -> Unit,
    openPersonal: (PersonalSpace) -> Unit,
) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Menu", style = MaterialTheme.typography.headlineSmall)
        OutlinedCard(onClick = openFinance, modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ShortcutIcon(FinancePage.Accounts)
                Text("Finance")
            }
        }
        OutlinedCard(onClick = openCalendar, modifier = Modifier.fillMaxWidth()) {
            Text("Calendar", Modifier.padding(16.dp))
        }
        OutlinedCard(onClick = openFitness, modifier = Modifier.fillMaxWidth()) {
            Text("Fitness", Modifier.padding(16.dp))
        }
        OutlinedCard(onClick = openInsights, modifier = Modifier.fillMaxWidth()) {
            Text("Insights", Modifier.padding(16.dp))
        }
        PersonalSpace.entries.forEach { space ->
            OutlinedCard(onClick = { openPersonal(space) }, modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    PersonalGlyph(space)
                    Text(space.title)
                }
            }
        }
        OutlinedCard(onClick = openFiles, modifier = Modifier.fillMaxWidth()) { Text("Files", Modifier.padding(16.dp)) }
        OutlinedCard(onClick = openLab, modifier = Modifier.fillMaxWidth()) { Text("Lab", Modifier.padding(16.dp)) }
        OutlinedCard(onClick = openSettings, modifier = Modifier.fillMaxWidth()) { Text("Settings", Modifier.padding(16.dp)) }
        OutlinedCard(onClick = openBackup, modifier = Modifier.fillMaxWidth()) { Text("Legacy Backup", Modifier.padding(16.dp)) }
    }
}
