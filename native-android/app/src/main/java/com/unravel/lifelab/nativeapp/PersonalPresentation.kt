package com.unravel.lifelab.nativeapp

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal fun recordedTimestamp(millis: Long): String = Instant.ofEpochMilli(millis)
    .atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm"))

internal fun PersonalDetail.details(): List<Pair<String, String>> = buildList {
    fun field(name: String, value: String?) {
        if (value != null) add(name to value)
    }
    when (val d = this@details) {
        is SymptomEpisode -> {
            field("Status", d.status?.optionLabel())
            field("Severity", d.severity)
            field("Location", d.bodyLocation)
            field("End", d.end?.display())
        }
        is Visit -> {
            field("Institution", d.institution)
            field("Clinician", d.clinician)
            field("Visit note", d.note)
        }
        is DocumentedCondition -> {
            field("Attribution", d.attribution.optionLabel())
            field("Reference", d.reference)
            field("Uncertainty", d.uncertainty)
        }
        is MedicationLog -> {
            field("Dose", d.dose)
            field("Unit", d.unit)
            field("Status", d.status?.optionLabel())
        }
        is EmotionObservation -> {
            d.intensity?.let { field("Intensity", "${it.value} · ${it.scale.description()}") }
        }
        is Event, is SymptomUpdate -> Unit
    }
}

internal fun MetricSpec.description(): String = when (this) {
    is MetricSpec.Numeric -> "Number · ${unit ?: "unitless"}"
    is MetricSpec.Pair -> "$first / $second · $unit"
    is MetricSpec.Ordinal -> "Ordinal · " + options.joinToString(" · ")
    MetricSpec.Minutes -> "Duration · minutes"
    MetricSpec.Text -> "Text"
}

internal fun MetricObservation.recordedValue(): String = when (val v = value) {
    is MetricValue.Numeric -> "${v.number} ${v.unit ?: "unitless"}"
    is MetricValue.Pair -> {
        val type = definition.spec as MetricSpec.Pair
        "${type.first} ${v.first} ${v.unit} · ${type.second} ${v.second} ${v.unit}"
    }
    is MetricValue.Minutes -> "${v.count} min"
    is MetricValue.Ordinal -> v.label
    is MetricValue.Text -> v.raw
}

internal fun MetricSnapshot.latestFor(definition: MetricDefinition): List<MetricObservation> {
    val rows = observations.filter { it.definition.spaceId == definition.spaceId &&
        it.definition.id == definition.id && it.definition.version == definition.version }
    val latest = rows.maxOfOrNull { it.observedOn }
    return rows.filter { it.observedOn == latest }
}

internal enum class RecordSection(val title: String) {
    ALL("Records"), SYMPTOMS("Symptoms & conditions"), HISTORY("Medical history");

    fun kinds(space: PersonalSpace): List<DomainRecordKind> = when {
        space == PersonalSpace.MENTAL -> listOf(DomainRecordKind.EVENT, DomainRecordKind.EMOTION_OBSERVATION)
        this == SYMPTOMS -> listOf(DomainRecordKind.SYMPTOM_EPISODE, DomainRecordKind.SYMPTOM_UPDATE,
            DomainRecordKind.DOCUMENTED_CONDITION)
        this == HISTORY -> listOf(DomainRecordKind.VISIT, DomainRecordKind.DOCUMENTED_CONDITION,
            DomainRecordKind.MEDICATION_LOG)
        else -> (SYMPTOMS.kinds(space) + HISTORY.kinds(space)).distinct()
    }
}

internal fun PersonalSpace.createKinds() = RecordSection.ALL.kinds(this) - DomainRecordKind.SYMPTOM_UPDATE

internal enum class ActivityGroup(val label: String) {
    OBSERVED("Observed"), UNDATED("Undated"), NOTES("Related notes · last updated"), TASKS("Related tasks"), FILES("Files")
}

internal data class ActivityRow(
    val target: RecordId, val title: String, val caption: String, val type: String,
    val group: ActivityGroup, val observed: ObservedTime? = null, val timestamp: Long? = null,
    val search: String = "", val taskStatus: String? = null,
    val revision: LifecycleRef? = null, val file: StoredFile? = null,
) {
    fun matches(filter: String?, query: String): Boolean {
        if (filter != null && type != filter) return false
        val term = query.trim()
        return term.isEmpty() || listOf(title, type, caption, search).any { it.contains(term, ignoreCase = true) }
    }
}

internal fun PersonalRecord.activity(): ActivityRow {
    val d = entry.detail
    val date = entry.observed
    val type = d.kind.personalLabel()
    val whenLabel = if (date == null) "Undated" else
        (if (d is SymptomEpisode) "Onset " else "Observed ") + date.display()
    val fields = d.details().joinToString(" ") { it.second }
    return ActivityRow(entry.ref, entry.title, "$type · $whenLabel\nCreated ${recordedTimestamp(createdAt)}",
        type, if (date == null) ActivityGroup.UNDATED else ActivityGroup.OBSERVED, date, createdAt,
        listOfNotNull(entry.context, entry.source, fields).joinToString(" "))
}

internal fun MetricObservation.activity(): ActivityRow {
    val ref = RecordId.Domain(DomainRecordKind.METRIC_OBSERVATION, definition.spaceId, id)
    return ActivityRow(ref, definition.name + " · " + recordedValue(), "Observed $observedOn · v${definition.version} · $source",
        "Reading", ActivityGroup.OBSERVED, ObservedTime(observedOn))
}

internal fun Iterable<ActivityRow>.inTimelineOrder() = sortedWith(
    compareBy<ActivityRow> { it.group }.thenByDescending { it.observed?.date }
        .thenByDescending { it.observed?.time?.let(LocalTime::parse) }
        .thenByDescending { it.timestamp }.thenBy { it.taskStatus == StatusLogic.DONE }.thenBy { it.target.orderKey }
)

// Place marks by real calendar distance. Numeric components share their recorded range.
// Category and text observations use date marks only, with the actual words in the list.
internal data class HistoryMark(val x: Float, val y: Float, val second: Boolean)

internal fun historyMarks(rows: List<MetricObservation>): List<HistoryMark> {
    if (rows.isEmpty()) return emptyList()
    val version = rows.first().definition
    require(rows.all { it.definition.id == version.id && it.definition.spaceId == version.spaceId &&
        it.definition.version == version.version && it.definition.spec == version.spec })
    val first = rows.minOf { it.observedOn }.toEpochDay()
    val last = rows.maxOf { it.observedOn }.toEpochDay()
    data class Point(val day: LocalDate, val number: Double?, val second: Boolean = false)
    val points = rows.flatMap { row ->
        val date = row.observedOn
        when (val value = row.value) {
            is MetricValue.Numeric -> listOf(Point(date, value.number.toDouble()))
            is MetricValue.Pair -> listOf(Point(date, value.first.toDouble()), Point(date, value.second.toDouble(), true))
            is MetricValue.Minutes -> listOf(Point(date, value.count.toDouble()))
            is MetricValue.Text, is MetricValue.Ordinal -> listOf(Point(date, null))
        }
    }
    val numbers = points.mapNotNull { it.number }
    val low = numbers.minOrNull()
    val high = numbers.maxOrNull()
    if (low != null && high != null && !(high - low).isFinite()) return emptyList()
    return points.map { point ->
        val x = if (first == last) .5f else (point.day.toEpochDay() - first).toFloat() / (last - first)
        val y = if (low == null || high == null || high == low || point.number == null) .5f
            else ((high - point.number) / (high - low)).toFloat()
        HistoryMark(x, y, point.second)
    }
}

internal enum class ReadingWindow(val days: Long?, val label: String) {
    ALL(null, "All"), WEEK(7, "7 days"), MONTH(30, "30 days"), QUARTER(90, "90 days");

    fun includes(date: LocalDate, today: LocalDate): Boolean =
        days == null || date in today.minusDays(days - 1)..today
}

internal fun MetricSnapshot.overviewText(metric: MetricDefinition): String {
    val current = observations.filter { it.definition.id == metric.id &&
        it.definition.spaceId == metric.spaceId && it.definition.version == metric.version }
    if (current.isEmpty()) return "No readings for v${metric.version}"
    if (metric.overview == MetricOverview.COUNT) {
        return "${current.size} recorded · v${metric.version}"
    }
    // A date without a clock does not determine the order of readings on that date.
    val latest = latestFor(metric)
    val label = if (latest.size == 1) latest.single().recordedValue() else "${latest.size} readings"
    return "$label · ${latest.first().observedOn}"
}
