package com.unravel.lifelab.nativeapp

import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters.previousOrSame
import java.time.temporal.WeekFields

internal object OverviewProjection {
    const val WEEKS = 13
    const val DAYS_PER_WEEK = 7
    const val PREVIEW_LIMIT = 4

    enum class Coverage { UNKNOWN, ZERO, ACTIVE }

    data class Day(
        val date: LocalDate,
        val records: List<TimelineProjection.Row>,
        val due: List<TimelineProjection.Row>,
        val coverage: Coverage,
    ) {
        val year: Int get() = date.year
        val recordCount: Int get() = records.map { it.source.id }.distinct().size
        val dueCount: Int get() = due.size
    }

    data class Grid(
        val start: LocalDate,
        val endExclusive: LocalDate,
        val days: List<Day>,
        val weekFields: WeekFields,
    ) {
        init {
            require(days.size == OverviewProjection.WEEKS * OverviewProjection.DAYS_PER_WEEK) {
                "Expected a 13-week grid"
            }
            require(days.withIndex().all { (i, d) -> d.date == start.plusDays(i.toLong()) }) {
                "Grid dates are not consecutive"
            }
            require(endExclusive == start.plusDays(
                (OverviewProjection.WEEKS * OverviewProjection.DAYS_PER_WEEK).toLong()
            )) { "Invalid grid range" }
        }

        val years: Set<Int> get() = days.map { it.date.year }.toSet()
        val byDate: Map<LocalDate, Day> get() = days.associateBy { it.date }
    }

    data class Overview(
        val grid: Grid,
        val latest: List<TimelineProjection.Row>,
        val today: Day,
        val todaySummaryCount: Int,
        val totalRecords: Int,
    ) {
        init {
            require(todaySummaryCount >= 0) { "Negative today count" }
            require(latest.size <= OverviewProjection.PREVIEW_LIMIT) { "Preview exceeds limit" }
        }
    }

    fun project(
        sources: Iterable<TimelineProjection.Source>,
        anchor: LocalDate,
        zone: ZoneId,
        coverageStart: LocalDate?,
        todaySummaryCount: Int,
        weekFields: WeekFields = WeekFields.ISO,
        includeArchived: Boolean = false,
    ): Overview {
        require(todaySummaryCount >= 0) { "Negative today count" }
        val weekStart = anchor.with(previousOrSame(weekFields.firstDayOfWeek))
        val start = weekStart.minusWeeks((WEEKS - 1).toLong())
        val endExclusive = weekStart.plusWeeks(1)

        val result = TimelineProjection.project(
            sources,
            TimelineProjection.Query(
                zone = zone,
                range = TimelineProjection.Range(start, endExclusive),
                includeArchived = includeArchived,
                includeDue = true,
            ),
        )
        val projectedByDate = result.days.associateBy { it.date }
        val days = (0 until WEEKS * DAYS_PER_WEEK).map { offset ->
            val date = start.plusDays(offset.toLong())
            val projected = projectedByDate[date]
            val records = projected?.records.orEmpty()
            val due = projected?.due.orEmpty()
            val coverage = when {
                coverageStart == null || date < coverageStart -> Coverage.UNKNOWN
                records.isEmpty() -> Coverage.ZERO
                else -> Coverage.ACTIVE
            }
            Day(date, records, due, coverage)
        }
        val grid = Grid(start, endExclusive, days, weekFields)
        val today = grid.byDate.getValue(anchor)
        val latest = days.asReversed()
            .flatMap { it.records }
            .distinctBy { it.source.id }
            .take(PREVIEW_LIMIT)
        return Overview(
            grid = grid,
            latest = latest,
            today = today,
            todaySummaryCount = todaySummaryCount,
            totalRecords = days.sumOf { it.recordCount },
        )
    }
}

internal enum class OverviewModule(val stableKey: String) {
    Notes("notes"),
    OpenTasks("open_tasks"),
    Today("today"),
    Files("files"),
    PinnedReadings("pinned_readings"),
    TaskStatus("task_status");

    companion object {
        private val byKey: Map<String, OverviewModule> = entries.associateBy { it.stableKey }
        fun fromKey(key: String): OverviewModule? = byKey[key]
    }
}

internal data class OverviewLayout(
    val order: List<OverviewModule> = OverviewModule.entries,
    val hidden: Set<OverviewModule> = emptySet(),
) {
    init {
        require(order.size == OverviewModule.entries.size &&
            order.toSet() == OverviewModule.entries.toSet()) { "Invalid module order" }
    }

    fun isVisible(module: OverviewModule): Boolean = module !in hidden
}

internal data class PersistedOverviewLayout(
    val order: List<String>,
    val hidden: Set<String> = emptySet(),
)

internal object OverviewLayoutPolicy {
    const val SETTINGS_KEY = "settings"

    val defaultOrder: List<OverviewModule> = OverviewModule.entries
    val default: OverviewLayout = OverviewLayout()

    fun reorder(layout: OverviewLayout, order: List<OverviewModule>): OverviewLayout {
        require(order.size == defaultOrder.size && order.toSet() == defaultOrder.toSet()) {
            "Invalid module order"
        }
        return layout.copy(order = order.toList())
    }

    fun setVisible(
        layout: OverviewLayout,
        module: OverviewModule,
        visible: Boolean,
    ): OverviewLayout = layout.copy(
        hidden = if (visible) layout.hidden - module else layout.hidden + module
    )

    fun reset(): OverviewLayout = default

    fun visibleKeys(layout: OverviewLayout): List<String> =
        layout.order.filter { it !in layout.hidden }.map { it.stableKey } + SETTINGS_KEY

    fun settingsAccessible(layout: OverviewLayout): Boolean = SETTINGS_KEY in visibleKeys(layout)
}

internal object OverviewLayoutAdapter {
    fun decode(persisted: PersistedOverviewLayout?): OverviewLayout {
        if (persisted == null) return OverviewLayoutPolicy.default
        val order = persisted.order.map { key ->
            requireNotNull(OverviewModule.fromKey(key)) { "Unknown module key" }
        }
        require(order.size == OverviewModule.entries.size &&
            order.toSet() == OverviewModule.entries.toSet()) { "Invalid persisted order" }
        val hidden = persisted.hidden.map { key ->
            requireNotNull(OverviewModule.fromKey(key)) { "Unknown hidden module key" }
        }.toSet()
        return OverviewLayout(order, hidden)
    }

    fun encode(layout: OverviewLayout): PersistedOverviewLayout =
        PersistedOverviewLayout(
            order = layout.order.map { it.stableKey },
            hidden = layout.hidden.map { it.stableKey }.toSet(),
        )

    fun reorder(
        persisted: PersistedOverviewLayout?,
        orderKeys: List<String>,
    ): PersistedOverviewLayout {
        val layout = decode(persisted)
        val order = orderKeys.map { key ->
            requireNotNull(OverviewModule.fromKey(key)) { "Unknown module key" }
        }
        return encode(OverviewLayoutPolicy.reorder(layout, order))
    }

    fun setVisible(
        persisted: PersistedOverviewLayout?,
        moduleKey: String,
        visible: Boolean,
    ): PersistedOverviewLayout {
        val layout = decode(persisted)
        val module = requireNotNull(OverviewModule.fromKey(moduleKey)) { "Unknown module key" }
        return encode(OverviewLayoutPolicy.setVisible(layout, module, visible))
    }

    fun reset(): PersistedOverviewLayout = encode(OverviewLayoutPolicy.reset())
}

internal data class OverviewLayoutDraft(
    val saved: OverviewLayout,
    val current: OverviewLayout,
) {
    val dirty: Boolean get() = saved != current

    fun reorder(order: List<OverviewModule>): OverviewLayoutDraft =
        copy(current = OverviewLayoutPolicy.reorder(current, order))

    fun setVisible(module: OverviewModule, visible: Boolean): OverviewLayoutDraft =
        copy(current = OverviewLayoutPolicy.setVisible(current, module, visible))

    fun reset(): OverviewLayoutDraft =
        copy(current = OverviewLayoutPolicy.reset())

    fun cancel(): OverviewLayout = saved

    fun save(): OverviewLayout = current
}
