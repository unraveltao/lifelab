package com.unravel.lifelab.nativeapp

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.WeekFields
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OverviewProjectionTest {
    private val utc: ZoneId = ZoneId.of("UTC")

    private fun note(
        id: Long,
        stamp: TimelineProjection.Stamp,
        lifecycle: TimelineProjection.Lifecycle = TimelineProjection.Lifecycle.ACTIVE,
        visible: Boolean = true,
    ) = TimelineProjection.Source(
        id = RecordId.Note(id),
        kind = TimelineProjection.Kind.NOTE,
        whenRecorded = stamp,
        provenance = "test",
        lifecycle = lifecycle,
        visible = visible,
    )

    private fun file(key: String, stamp: TimelineProjection.Stamp) =
        TimelineProjection.Source(
            id = RecordId.File(key),
            kind = TimelineProjection.Kind.FILE,
            whenRecorded = stamp,
            provenance = "test",
        )

    private fun task(
        id: Long,
        whenRecorded: TimelineProjection.Stamp?,
        due: TimelineProjection.Stamp? = null,
        state: TimelineProjection.TaskState = TimelineProjection.TaskState.OPEN,
        completed: TimelineProjection.Stamp? = null,
    ) = TimelineProjection.Source(
        id = RecordId.Task(id),
        kind = TimelineProjection.Kind.TASK,
        whenRecorded = whenRecorded,
        provenance = "test",
        taskState = state,
        due = due,
        completed = completed,
    )

    private fun project(
        sources: Iterable<TimelineProjection.Source>,
        anchor: LocalDate,
        zone: ZoneId,
        coverageStart: LocalDate?,
        todaySummaryCount: Int,
    ) = OverviewProjection.project(
        sources = sources,
        anchor = anchor,
        zone = zone,
        coverageStart = coverageStart,
        todaySummaryCount = todaySummaryCount,
    )

    @Test
    fun gridIsThirteenWeeksWithExplicitLeapDayAndYear() {
        val anchor = LocalDate.of(2024, 3, 3)
        val overview = project(emptyList(), anchor, utc, anchor, 0)
        val grid = overview.grid

        assertEquals(91, grid.days.size)
        assertEquals(LocalDate.of(2023, 12, 4), grid.start)
        assertEquals(LocalDate.of(2024, 3, 4), grid.endExclusive)
        assertEquals(DayOfWeek.MONDAY, grid.start.dayOfWeek)
        assertEquals(setOf(2023, 2024), grid.years)
        assertEquals(91, grid.days.map { it.date }.distinct().size)
        assertEquals(LocalDate.of(2023, 12, 4), grid.days.first().date)
        assertEquals(LocalDate.of(2024, 3, 3), grid.days.last().date)

        val leap = grid.byDate.getValue(LocalDate.of(2024, 2, 29))
        assertEquals(2024, leap.year)
        assertEquals(2024, leap.date.year)
        assertEquals(OverviewProjection.Coverage.UNKNOWN,
            grid.byDate.getValue(LocalDate.of(2024, 3, 2)).coverage)
        assertEquals(OverviewProjection.Coverage.ZERO, overview.today.coverage)
    }

    @Test
    fun coverageDistinguishesUnknownHistoryFromZeroActivity() {
        val anchor = LocalDate.of(2024, 2, 28)
        val overview = project(emptyList(), anchor, utc, anchor, 0)

        assertEquals(OverviewProjection.Coverage.UNKNOWN,
            overview.grid.byDate.getValue(anchor.minusDays(1)).coverage)
        assertEquals(OverviewProjection.Coverage.ZERO, overview.today.coverage)
        assertEquals(OverviewProjection.Coverage.ZERO,
            overview.grid.byDate.getValue(anchor.plusDays(1)).coverage)

        val unknown = project(emptyList(), anchor, utc, null, 0)
        assertTrue(unknown.grid.days.all { it.coverage == OverviewProjection.Coverage.UNKNOWN })
    }

    @Test
    fun projectionDeduplicatesTypedIdsAndSeparatesDueOverlays() {
        val today = LocalDate.of(2024, 3, 3)
        val allDay = TimelineProjection.Stamp.AllDay(today)
        val note1 = note(1, allDay)
        val task1 = task(1, allDay)
        val hidden = note(2, allDay, visible = false)
        val trashed = note(3, allDay, lifecycle = TimelineProjection.Lifecycle.TRASHED)
        val archived = note(4, allDay, lifecycle = TimelineProjection.Lifecycle.ARCHIVED)
        val dueOnly = task(10, whenRecorded = null, due = allDay)

        val overview = project(
            listOf(note1, note1, task1, hidden, trashed, archived, dueOnly),
            today, utc, today, 0,
        )

        assertEquals(2, overview.today.recordCount)
        assertEquals(
            setOf(RecordId.Note(1), RecordId.Task(1)),
            overview.today.records.map { it.source.id }.toSet(),
        )
        assertEquals(1, overview.today.dueCount)
        assertEquals(RecordId.Task(10), overview.today.due.single().source.id)
        assertEquals(OverviewProjection.Coverage.ACTIVE, overview.today.coverage)

        val other = today.minusDays(1)
        val dueDay = project(
            listOf(task(11, whenRecorded = null, due = TimelineProjection.Stamp.AllDay(other))),
            other, utc, other, 0,
        )
        assertTrue(dueDay.today.records.isEmpty())
        assertEquals(0, dueDay.today.recordCount)
        assertEquals(1, dueDay.today.dueCount)
        assertEquals(OverviewProjection.Coverage.ZERO, dueDay.today.coverage)
    }

    @Test
    fun completionCountsOnceOnCompletionDateNotUpdatedAt() {
        val today = LocalDate.of(2024, 3, 3)
        val created = today.minusDays(5)
        val completed = task(
            5,
            whenRecorded = TimelineProjection.Stamp.AllDay(created),
            state = TimelineProjection.TaskState.COMPLETED,
            completed = TimelineProjection.Stamp.AllDay(today),
        )
        val overview = project(listOf(completed, completed), today, utc, created, 0)

        assertEquals(1, overview.today.recordCount)
        assertEquals(RecordId.Task(5), overview.today.records.single().source.id)
        assertTrue(overview.grid.byDate.getValue(created).records.isEmpty())
        assertEquals(1, overview.totalRecords)
    }

    @Test
    fun midnightTimezoneUsesProjectionCalendarDateAcrossYearBoundary() {
        val anchor = LocalDate.of(2024, 1, 1)
        val zone = ZoneId.of("America/Los_Angeles")
        val stamp = TimelineProjection.Stamp.Timed(
            instant = Instant.parse("2024-01-01T00:30:00Z"),
            sourceZone = utc,
            sourceDate = LocalDate.of(2024, 1, 1),
            sourceTime = "00:30",
        )
        val overview = project(
            listOf(note(7, stamp)),
            anchor,
            zone,
            LocalDate.of(2023, 12, 31),
            0,
        )
        val dec31 = LocalDate.of(2023, 12, 31)
        val jan1 = LocalDate.of(2024, 1, 1)

        assertEquals(RecordId.Note(7),
            overview.grid.byDate.getValue(dec31).records.single().source.id)
        assertTrue(overview.grid.byDate.getValue(jan1).records.isEmpty())
        assertEquals(OverviewProjection.Coverage.UNKNOWN,
            overview.grid.byDate.getValue(LocalDate.of(2023, 12, 30)).coverage)
        assertEquals(OverviewProjection.Coverage.ACTIVE,
            overview.grid.byDate.getValue(dec31).coverage)
        assertEquals(setOf(2023, 2024), overview.grid.years)
    }

    @Test
    fun todayCalendarCountNineAndPreviewLimitFourWithIndependentTodayCount() {
        val today = LocalDate.of(2024, 3, 3)
        val allDay = TimelineProjection.Stamp.AllDay(today)
        val sources = mutableListOf<TimelineProjection.Source>()
        for (i in 1L..3L) sources.add(note(i, allDay))
        for (i in 1L..3L) sources.add(task(i, allDay))
        for (key in listOf("a", "b", "c")) sources.add(file(key, allDay))
        sources.add(note(1, allDay))

        val overview = project(sources, today, utc, today, 3)
        assertEquals(9, overview.today.recordCount)
        assertEquals(9, overview.today.records.size)
        assertEquals(3, overview.todaySummaryCount)
        assertEquals(4, overview.latest.size)
        assertEquals(
            overview.latest,
            project(sources, today, utc, today, 3).latest,
        )
        assertEquals(
            overview.today.records.take(4).map { it.source.id },
            overview.latest.map { it.source.id },
        )
    }

    @Test
    fun layoutContractSupportsStableOrderReorderHideCancelReset() {
        assertEquals(
            listOf("notes", "open_tasks", "today", "files", "pinned_readings", "task_status"),
            OverviewLayoutPolicy.defaultOrder.map { it.stableKey },
        )
        val saved = OverviewLayoutPolicy.default
        val reordered = OverviewLayoutPolicy.reorder(
            saved,
            listOf(
                OverviewModule.Files,
                OverviewModule.Today,
                OverviewModule.Notes,
                OverviewModule.OpenTasks,
                OverviewModule.PinnedReadings,
                OverviewModule.TaskStatus,
            ),
        )
        assertEquals(OverviewModule.Files, reordered.order.first())

        var draft = OverviewLayoutDraft(saved, saved)
        draft = draft.reorder(reordered.order)
        draft = draft.setVisible(OverviewModule.Files, false)
        assertTrue(draft.dirty)
        assertEquals(reordered.order, draft.current.order)
        assertFalse(draft.current.isVisible(OverviewModule.Files))
        assertEquals(saved, draft.cancel())
        assertEquals(reordered.order, draft.save().order)

        val orderKeys = reordered.order.map { it.stableKey }
        val reorderedPersisted = OverviewLayoutAdapter.reorder(null, orderKeys)
        assertEquals(reordered, OverviewLayoutAdapter.decode(reorderedPersisted))
        val hiddenPersisted = OverviewLayoutAdapter.setVisible(reorderedPersisted, "files", false)
        val hiddenLayout = OverviewLayoutAdapter.decode(hiddenPersisted)
        assertFalse(hiddenLayout.isVisible(OverviewModule.Files))

        var allHidden = hiddenLayout
        OverviewModule.entries.forEach { allHidden = OverviewLayoutPolicy.setVisible(allHidden, it, false) }
        assertTrue(OverviewModule.entries.all { !allHidden.isVisible(it) })
        assertEquals(
            listOf(OverviewLayoutPolicy.SETTINGS_KEY),
            OverviewLayoutPolicy.visibleKeys(allHidden),
        )
        assertTrue(OverviewLayoutPolicy.settingsAccessible(allHidden))
        assertEquals(
            OverviewLayoutPolicy.default,
            OverviewLayoutAdapter.decode(OverviewLayoutAdapter.reset()),
        )
        assertEquals(OverviewLayoutPolicy.default, OverviewLayoutAdapter.decode(null))
    }

    @Test(expected = IllegalArgumentException::class)
    fun invalidReorderIsRejected() {
        OverviewLayoutPolicy.reorder(OverviewLayoutPolicy.default, listOf(OverviewModule.Notes))
    }
}
