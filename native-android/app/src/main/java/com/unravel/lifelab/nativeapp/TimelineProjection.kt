package com.unravel.lifelab.nativeapp

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters.previousOrSame
import java.time.temporal.WeekFields
import java.util.Currency

internal object TimelineProjection {
    enum class Kind { NOTE, TASK, FINANCE, HEALTH, MENTAL, FILE }
    enum class Lifecycle { ACTIVE, ARCHIVED, TRASHED }
    enum class Period { DAY, WEEK, MONTH, ALL }
    enum class TaskState { OPEN, COMPLETED }
    enum class UnresolvedReason { UNZONED, GAP, OVERLAP }

    sealed interface Stamp {
        data class Timed(
            val instant: Instant,
            val sourceZone: ZoneId? = null,
            val sourceDate: LocalDate? = null,
            val sourceTime: String? = null,
        ) : Stamp
        data class AllDay(val date: LocalDate) : Stamp
        data class UnknownTime(val date: LocalDate) : Stamp
        data class UnresolvedTime(
            val date: LocalDate,
            val time: String,
            val reason: UnresolvedReason,
            val zone: String? = null,
        ) : Stamp
        data object UnknownDate : Stamp
    }

    data class Source(
        val id: RecordId,
        val kind: Kind,
        // Null registers only an open task due overlay. UnknownDate registers an undated record.
        val whenRecorded: Stamp?,
        val provenance: String,
        val lifecycle: Lifecycle = Lifecycle.ACTIVE,
        val visible: Boolean = true,
        val taskState: TaskState? = null,
        val due: Stamp? = null,
        val completed: Stamp? = null,
        val finance: FinanceLedger.Entry? = null,
    )

    data class Range(val start: LocalDate, val endExclusive: LocalDate)

    data class Query(
        val zone: ZoneId,
        val range: Range? = null,
        val kinds: Set<Kind> = Kind.entries.toSet(),
        val includeArchived: Boolean = false,
        val includeDue: Boolean = false,
    )

    data class Row(val source: Source, val stamp: Stamp)
    data class Day(val date: LocalDate, val records: List<Row>, val due: List<Row>) {
        val counts: Map<Kind, Int> = records.groupingBy { it.source.kind }.eachCount()
        val markers: List<Kind> = Kind.entries.filter { it in counts }.take(3)
    }
    data class Flow(val incomeMinor: Long, val expenseMinor: Long) {
        val netMinor: Long get() = Math.subtractExact(incomeMinor, expenseMinor)
    }
    data class Result(val days: List<Day>, val undated: List<Row>, val undatedDue: List<Row>, val finance: Map<String, Flow>) {
        val recordCount: Int = days.sumOf { it.records.size } + undated.size
        val dueCount: Int = days.sumOf { it.due.size } + undatedDue.size
    }

    fun window(anchor: LocalDate, period: Period, weekFields: WeekFields): Range? = when (period) {
        Period.DAY -> Range(anchor, anchor.plusDays(1))
        Period.WEEK -> {
            val first = anchor.with(previousOrSame(weekFields.firstDayOfWeek))
            Range(first, first.plusWeeks(1))
        }
        Period.MONTH -> {
            val first = anchor.withDayOfMonth(1)
            Range(first, first.plusMonths(1))
        }
        Period.ALL -> null
    }

    fun fromObserved(value: ObservedTime?): Stamp {
        if (value == null) return Stamp.UnknownDate
        val time = value.time ?: return Stamp.UnknownTime(value.date)
        val zone = value.zone
        if (zone == null) {
            return Stamp.UnresolvedTime(value.date, time, UnresolvedReason.UNZONED, null)
        }
        val zoneId = ZoneId.of(zone)
        val local = LocalDateTime.of(value.date, LocalTime.parse(time))
        val offsets = zoneId.rules.getValidOffsets(local)
        return when (offsets.size) {
            1 -> Stamp.Timed(local.toInstant(offsets.single()), zoneId, value.date, time)
            0 -> Stamp.UnresolvedTime(value.date, time, UnresolvedReason.GAP, zone)
            else -> Stamp.UnresolvedTime(value.date, time, UnresolvedReason.OVERLAP, zone)
        }
    }

    /**
     * Project current canonical snapshots supplied by the authorized source adapter.
     * Linked endpoints enter only as independently registered source records.
     */
    fun project(sources: Iterable<Source>, query: Query): Result {
        require(query.range == null || query.range.start < query.range.endExclusive) { "Invalid range" }
        val canonical = LinkedHashMap<RecordId, Source>()
        for (source in sources) {
            val previous = canonical.put(source.id, source)
            require(previous == null || previous == source) { "Conflicting canonical snapshots" }
        }

        val dated = mutableMapOf<LocalDate, MutableList<Row>>()
        val dueByDay = mutableMapOf<LocalDate, MutableList<Row>>()
        val undated = mutableListOf<Row>()
        val undatedDue = mutableListOf<Row>()
        val finance = sortedMapOf<String, Flow>()

        fun addRow(
            source: Source,
            stamp: Stamp,
            lane: MutableMap<LocalDate, MutableList<Row>>,
            withoutDate: MutableList<Row>,
        ): Boolean {
            val date = stamp.dateIn(query.zone)
            val range = query.range
            if (range != null && (date == null || date < range.start || date >= range.endExclusive)) return false
            val row = Row(source, stamp)
            if (date == null) withoutDate.add(row) else lane.getOrPut(date) { mutableListOf() }.add(row)
            return true
        }

        for (source in canonical.values) {
            if (!source.visible || source.lifecycle == Lifecycle.TRASHED ||
                (source.lifecycle == Lifecycle.ARCHIVED && !query.includeArchived) || source.kind !in query.kinds
            ) continue
            validate(source)

            if (query.includeDue && source.taskState == TaskState.OPEN) {
                source.due?.let { addRow(source, it, dueByDay, undatedDue) }
            }
            val recordStamp = if (source.taskState == TaskState.COMPLETED) {
                source.completed ?: Stamp.UnknownDate
            } else {
                source.whenRecorded ?: continue
            }
            if (!addRow(source, recordStamp, dated, undated)) continue

            source.finance?.let { entry ->
                val flow = finance[entry.currency] ?: Flow(0, 0)
                when (entry.kind) {
                    FinanceLedger.Kind.INCOME -> finance[entry.currency] =
                        flow.copy(incomeMinor = Math.addExact(flow.incomeMinor, entry.amountMinor))
                    FinanceLedger.Kind.EXPENSE -> finance[entry.currency] =
                        flow.copy(expenseMinor = Math.addExact(flow.expenseMinor, entry.amountMinor))
                    FinanceLedger.Kind.TRANSFER -> Unit
                }
            }
        }

        val days = (dated.keys + dueByDay.keys).sortedDescending().map { date ->
            Day(date, dated[date].orEmpty().sortedWith(rowOrder), dueByDay[date].orEmpty().sortedWith(rowOrder))
        }
        return Result(days, undated.sortedWith(rowOrder), undatedDue.sortedWith(rowOrder), finance.toMap())
    }

    private fun Stamp.dateIn(zone: ZoneId): LocalDate? = when (this) {
        is Stamp.Timed -> instant.atZone(zone).toLocalDate()
        is Stamp.AllDay -> date
        is Stamp.UnknownTime -> date
        is Stamp.UnresolvedTime -> date
        Stamp.UnknownDate -> null
    }

    private fun stampRank(stamp: Stamp): Int = when (stamp) {
        is Stamp.Timed -> 0
        is Stamp.UnresolvedTime -> 1
        is Stamp.AllDay -> 2
        is Stamp.UnknownTime -> 3
        Stamp.UnknownDate -> 4
    }

    // Resolved instants sort newest first. Known but unresolved clocks sort after resolved
    // instants and before date-only rows, using only their entered wall-clock text (including
    // seconds and fractional precision), then zone/reason/typed ID. No absolute instant is invented.
    private val rowOrder = compareBy<Row> { stampRank(it.stamp) }
        .thenByDescending { (it.stamp as? Stamp.Timed)?.instant }
        .thenByDescending { (it.stamp as? Stamp.UnresolvedTime)?.time }
        .thenBy { (it.stamp as? Stamp.UnresolvedTime)?.zone.orEmpty() }
        .thenBy { (it.stamp as? Stamp.UnresolvedTime)?.reason?.ordinal ?: -1 }
        .thenBy { it.source.id.orderKey }

    private fun validate(source: Source) {
        require(source.provenance.isNotBlank()) { "Missing provenance" }
        val id = source.id
        val matches = when (id) {
            is RecordId.Note -> source.kind == Kind.NOTE
            is RecordId.Task -> source.kind == Kind.TASK
            is RecordId.File -> source.kind == Kind.FILE
            is RecordId.Space -> false
            is RecordId.Domain -> when (id.kind) {
                DomainRecordKind.FINANCE_TRANSACTION -> source.kind == Kind.FINANCE
                DomainRecordKind.EVENT, DomainRecordKind.EMOTION_OBSERVATION -> source.kind == Kind.MENTAL
                DomainRecordKind.METRIC_OBSERVATION -> source.kind == Kind.HEALTH || source.kind == Kind.MENTAL
                DomainRecordKind.METRIC_DEFINITION -> false
                DomainRecordKind.SYMPTOM_EPISODE, DomainRecordKind.SYMPTOM_UPDATE, DomainRecordKind.VISIT,
                DomainRecordKind.DOCUMENTED_CONDITION, DomainRecordKind.MEDICATION_LOG -> source.kind == Kind.HEALTH
            }
        }
        require(matches) { "Record type does not match source" }
        if (id is RecordId.Task) {
            require(source.taskState != null) { "Missing task state" }
            require(source.taskState == TaskState.COMPLETED || source.completed == null) { "Stale completion" }
        } else {
            require(source.taskState == null && source.due == null && source.completed == null) { "Task fields on non-task" }
        }

        require(source.whenRecorded != null || (source.taskState == TaskState.OPEN && source.due != null)) {
            "Missing record stamp for a source without a due-only registration"
        }

        val entry = source.finance
        if (id is RecordId.Domain && id.kind == DomainRecordKind.FINANCE_TRANSACTION) {
            require(entry != null && entry.id == id.id && entry.spaceId == id.spaceId) { "Finance identity mismatch" }
            require(entry.amountMinor > 0 && Currency.getInstance(entry.currency).defaultFractionDigits >= 0) {
                "Invalid minor-unit amount"
            }
            require(source.whenRecorded?.dateIn(ZoneId.of("UTC")) == entry.effectiveDate &&
                source.whenRecorded !is Stamp.Timed) { "Finance effective date mismatch" }
        } else {
            require(entry == null) { "Finance entry on non-finance record" }
        }
    }
}
