package com.unravel.lifelab.nativeapp

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

@Composable
internal fun ActivityOverviewSection(
    data: ActivityData?,
    selectedDate: LocalDate,
    onSelectDate: (LocalDate) -> Unit,
    onOpenCalendar: (LocalDate) -> Unit,
    onOpenRecord: (RecordId) -> Unit,
    kind: String,
    onKindChange: (String) -> Unit,
    includeArchived: Boolean,
    onIncludeArchivedChange: (Boolean) -> Unit,
    todaySummaryCount: Int?,
) {
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now()
    val overview = remember(data, today, todaySummaryCount, kind, includeArchived) {
        if (data == null || todaySummaryCount == null) null else OverviewProjection.project(
            sources = data.sources.filter { it.kind in activityKindSet(kind) },
            anchor = today,
            zone = zone,
            coverageStart = data.coverageStart,
            todaySummaryCount = todaySummaryCount,
            includeArchived = includeArchived,
        )
    }
    Text("Activity", style = MaterialTheme.typography.titleMedium)
    ActivityKindFilter(kind, onKindChange)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = includeArchived, onCheckedChange = onIncludeArchivedChange)
        Text("Include archived (limited)", style = MaterialTheme.typography.bodySmall)
    }
    if (overview == null) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
        Text("Loading activity…", style = MaterialTheme.typography.bodySmall)
        return
    }
    val selected = overview.grid.byDate[selectedDate]
    val selectedRows = remember(data, selectedDate, kind, includeArchived, selected) {
        when {
            selected != null -> selected.records.take(OverviewProjection.PREVIEW_LIMIT)
            data == null -> emptyList()
            else -> TimelineProjection.project(
                data.sources.filter { it.kind in activityKindSet(kind) },
                TimelineProjection.Query(
                    zone = zone,
                    range = TimelineProjection.Range(selectedDate, selectedDate.plusDays(1)),
                    kinds = activityKindSet(kind),
                    includeArchived = includeArchived,
                    includeDue = true,
                ),
            ).days.firstOrNull()?.records?.take(OverviewProjection.PREVIEW_LIMIT).orEmpty()
        }
    }
    val selectedDue = selected?.due?.size ?: data?.let {
        TimelineProjection.project(it.sources, TimelineProjection.Query(zone,
            TimelineProjection.Range(selectedDate, selectedDate.plusDays(1)), activityKindSet(kind),
            includeArchived, true)).dueCount
    } ?: 0
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("Selected: $selectedDate", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        TextButton(onClick = { onOpenCalendar(selectedDate) }) { Text("Open calendar") }
    }
    Text("13-week activity grid (recorded items only)", style = MaterialTheme.typography.bodySmall)
    val weeks = overview.grid.days.chunked(OverviewProjection.DAYS_PER_WEEK)
    (0 until OverviewProjection.DAYS_PER_WEEK).forEach { weekday ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            weeks.forEach { week ->
                val day = week[weekday]
                val count = day.recordCount
                val selectedCell = day.date == selectedDate
                val color = when {
                    selectedCell -> MaterialTheme.colorScheme.primaryContainer
                    count > 0 -> MaterialTheme.colorScheme.secondaryContainer
                    day.coverage == OverviewProjection.Coverage.ZERO -> MaterialTheme.colorScheme.surfaceVariant
                    else -> MaterialTheme.colorScheme.surface
                }
                Surface(
                    onClick = { onSelectDate(day.date) },
                    modifier = Modifier.weight(1f).height(26.dp).semantics { contentDescription = day.date.toString() + if (count > 0) ", " + count + " recorded items" else if (day.coverage == OverviewProjection.Coverage.UNKNOWN) ", coverage unknown" else ", 0 recorded items" },
                    color = color,
                    shape = MaterialTheme.shapes.small,
                ) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            when {
                                count > 0 -> count.toString()
                                day.coverage == OverviewProjection.Coverage.ZERO -> "0"
                                else -> "·"
                            },
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
            }
        }
    }
    Text("Selected day preview (max ${OverviewProjection.PREVIEW_LIMIT})", style = MaterialTheme.typography.bodySmall)
    if (selectedRows.isEmpty()) Text("No activity on this date.", style = MaterialTheme.typography.bodySmall)
    else selectedRows.forEach { row -> ActivityRowCard(row, onOpenRecord) }
    if (selectedDue > 0) {
        Text(
            "Due items on this date: $selectedDue (open calendar to view the due lane).",
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun WeekHeader(grid: OverviewProjection.Grid) {
    val first = grid.weekFields.firstDayOfWeek
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        (0..6).forEach { offset ->
            val day = first.plus(offset.toLong())
            Text(
                day.getDisplayName(TextStyle.NARROW, Locale.ENGLISH),
                Modifier.weight(1f),
                style = MaterialTheme.typography.labelSmall,
            )
        }
    }
}
