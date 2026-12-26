package com.unravel.lifelab.nativeapp

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.WeekFields

internal const val ACTIVITY_KIND_ALL = "ALL"

internal enum class ActivityPeriod(val key: String, val label: String) {
    DAY("DAY", "Day"),
    WEEK("WEEK", "Week"),
    MONTH("MONTH", "Month"),
    ALL("ALL", "All");

    fun timeline(): TimelineProjection.Period = when (this) {
        DAY -> TimelineProjection.Period.DAY
        WEEK -> TimelineProjection.Period.WEEK
        MONTH -> TimelineProjection.Period.MONTH
        ALL -> TimelineProjection.Period.ALL
    }

    companion object {
        fun fromKey(key: String): ActivityPeriod = entries.firstOrNull { it.key == key } ?: MONTH
    }
}

internal val activityKindKeys: List<String> = listOf(ACTIVITY_KIND_ALL) + TimelineProjection.Kind.entries.map { it.name }

internal fun activityKindSet(key: String): Set<TimelineProjection.Kind> =
    if (key == ACTIVITY_KIND_ALL) TimelineProjection.Kind.entries.toSet()
    else setOfNotNull(runCatching { TimelineProjection.Kind.valueOf(key) }.getOrNull())

internal fun activityKindLabel(kind: TimelineProjection.Kind): String = when (kind) {
    TimelineProjection.Kind.NOTE -> "Note"
    TimelineProjection.Kind.TASK -> "Task"
    TimelineProjection.Kind.FINANCE -> "Finance"
    TimelineProjection.Kind.HEALTH -> "Health"
    TimelineProjection.Kind.MENTAL -> "Mental"
    TimelineProjection.Kind.FILE -> "File"
}

internal fun activityFilterLabel(key: String): String =
    if (key == ACTIVITY_KIND_ALL) "All" else activityKindLabel(TimelineProjection.Kind.valueOf(key))

internal fun activityStampLabel(stamp: TimelineProjection.Stamp): String = when (stamp) {
    is TimelineProjection.Stamp.Timed -> {
        val zone = ZoneId.systemDefault()
        val date = stamp.sourceDate ?: stamp.instant.atZone(zone).toLocalDate()
        val time = stamp.sourceTime ?: stamp.instant.atZone(zone).toLocalTime().toString()
        "$date $time"
    }
    is TimelineProjection.Stamp.AllDay -> "${stamp.date} · All day"
    is TimelineProjection.Stamp.UnknownTime -> "${stamp.date} · Time unknown"
    is TimelineProjection.Stamp.UnresolvedTime -> "${stamp.date} ${stamp.time} · Time unresolved (${stamp.reason.name.lowercase()})"
    TimelineProjection.Stamp.UnknownDate -> "Unknown date"
}

@Composable
internal fun ActivityKindFilter(kind: String, onKindChange: (String) -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        activityKindKeys.forEach { key ->
            if (key == kind) Button(onClick = { onKindChange(key) }) { Text(activityFilterLabel(key)) }
            else TextButton(onClick = { onKindChange(key) }) { Text(activityFilterLabel(key)) }
        }
    }
}

@Composable
internal fun ActivityRowCard(row: TimelineProjection.Row, onOpenRecord: (RecordId) -> Unit) {
    OutlinedCard(onClick = { onOpenRecord(row.source.id) }, enabled = row.source.lifecycle == TimelineProjection.Lifecycle.ACTIVE, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(activityKindLabel(row.source.kind) + if (row.source.lifecycle == TimelineProjection.Lifecycle.ARCHIVED) " (Archived)" else "", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Text(
                activityStampLabel(row.stamp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun CalendarActivityScreen(
    data: ActivityData?,
    date: LocalDate,
    onDateChange: (LocalDate) -> Unit,
    kind: String,
    onKindChange: (String) -> Unit,
    period: String,
    onPeriodChange: (String) -> Unit,
    includeArchived: Boolean,
    onIncludeArchivedChange: (Boolean) -> Unit,
    onOpenRecord: (RecordId) -> Unit,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    val zone = ZoneId.systemDefault()
    val activePeriod = ActivityPeriod.fromKey(period)
    val result = remember(data, date, kind, activePeriod, includeArchived) {
        data?.let {
            TimelineProjection.project(
                it.sources,
                TimelineProjection.Query(
                    zone = zone,
                    range = TimelineProjection.window(date, activePeriod.timeline(), WeekFields.ISO),
                    kinds = activityKindSet(kind),
                    includeArchived = includeArchived,
                    includeDue = true,
                ),
            )
        }
    }
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("Back") }
            Text("Calendar", Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
        }
        ActivityKindFilter(kind, onKindChange)
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ActivityPeriod.entries.forEach { p ->
                if (p == activePeriod) Button(onClick = { onPeriodChange(p.key) }) { Text(p.label) }
                else TextButton(onClick = { onPeriodChange(p.key) }) { Text(p.label) }
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { onDateChange(previousDate(date, activePeriod)) }) { Text("Previous") }
            Text(date.toString(), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            TextButton(onClick = { onDateChange(nextDate(date, activePeriod)) }) { Text("Next") }
            TextButton(onClick = { onDateChange(LocalDate.now()) }) { Text("Today") }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = includeArchived, onCheckedChange = onIncludeArchivedChange)
            Text(
                "Include archived (limited: Notes/Tasks, Personal with active parent; no archived files/finance)",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        if (result == null) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Text("Loading calendar…", style = MaterialTheme.typography.bodyMedium)
        } else {
            if (result.days.isEmpty() && result.undated.isEmpty() && result.undatedDue.isEmpty()) {
                Text("No records in this view.", style = MaterialTheme.typography.bodyMedium)
            }
            result.days.forEach { day ->
                Text(day.date.toString(), style = MaterialTheme.typography.titleMedium)
                if (day.records.isEmpty()) Text("No records.", style = MaterialTheme.typography.bodySmall)
                else {
                    Text("Records", style = MaterialTheme.typography.labelLarge)
                    day.records.forEach { row -> ActivityRowCard(row, onOpenRecord) }
                }
                if (day.due.isNotEmpty()) {
                    Text("Due", style = MaterialTheme.typography.labelLarge)
                    day.due.forEach { row -> ActivityRowCard(row, onOpenRecord) }
                }
            }
            if (activePeriod == ActivityPeriod.ALL && (result.undated.isNotEmpty() || result.undatedDue.isNotEmpty())) {
                Text("Unknown date", style = MaterialTheme.typography.titleMedium)
                if (result.undated.isNotEmpty()) {
                    Text("Records · Unknown date", style = MaterialTheme.typography.labelLarge)
                    result.undated.forEach { row -> ActivityRowCard(row, onOpenRecord) }
                }
                if (result.undatedDue.isNotEmpty()) {
                    Text("Due · Unknown date", style = MaterialTheme.typography.labelLarge)
                    result.undatedDue.forEach { row -> ActivityRowCard(row, onOpenRecord) }
                }
            }
        }
    }
}

private fun previousDate(date: LocalDate, period: ActivityPeriod): LocalDate = when (period) {
    ActivityPeriod.DAY -> date.minusDays(1)
    ActivityPeriod.WEEK -> date.minusWeeks(1)
    ActivityPeriod.MONTH -> date.minusMonths(1)
    ActivityPeriod.ALL -> date.minusDays(1)
}

private fun nextDate(date: LocalDate, period: ActivityPeriod): LocalDate = when (period) {
    ActivityPeriod.DAY -> date.plusDays(1)
    ActivityPeriod.WEEK -> date.plusWeeks(1)
    ActivityPeriod.MONTH -> date.plusMonths(1)
    ActivityPeriod.ALL -> date.plusDays(1)
}
