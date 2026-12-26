package com.unravel.lifelab.nativeapp

import com.unravel.lifelab.nativeapp.TimelineProjection.Kind.NOTE
import com.unravel.lifelab.nativeapp.TimelineProjection.Kind.TASK
import com.unravel.lifelab.nativeapp.TimelineProjection.Query
import com.unravel.lifelab.nativeapp.TimelineProjection.Range
import com.unravel.lifelab.nativeapp.TimelineProjection.Source
import com.unravel.lifelab.nativeapp.TimelineProjection.Stamp
import com.unravel.lifelab.nativeapp.TimelineProjection.Stamp.AllDay
import com.unravel.lifelab.nativeapp.TimelineProjection.Stamp.Timed
import com.unravel.lifelab.nativeapp.TimelineProjection.Stamp.UnknownDate
import com.unravel.lifelab.nativeapp.TimelineProjection.Stamp.UnknownTime
import com.unravel.lifelab.nativeapp.TimelineProjection.Stamp.UnresolvedTime
import com.unravel.lifelab.nativeapp.TimelineProjection.TaskState
import com.unravel.lifelab.nativeapp.TimelineProjection.UnresolvedReason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class TimelineObservedTimeTest {
    private val date = LocalDate.of(2026, 12, 26)
    private val utc = ZoneId.of("UTC")
    private val newYork = ZoneId.of("America/New_York")

    private fun note(id: Long, stamp: Stamp) =
        Source(RecordId.Note(id), NOTE, stamp, "manual")

    private fun project(vararg sources: Source, query: Query = Query(utc)) =
        TimelineProjection.project(sources.asList(), query)

    @Test fun nullObservationIsUndatedAndDateOnlyIsUnknownTime() {
        val missing = TimelineProjection.fromObserved(null)
        assertEquals(UnknownDate, missing)

        val dayOnly = TimelineProjection.fromObserved(ObservedTime(date, null, "America/New_York"))
        assertEquals(UnknownTime(date), dayOnly)
        assertNotEquals(AllDay(date), dayOnly)
        assertFalse(dayOnly is Timed)

        val missingNote = note(1, missing)
        val dayOnlyNote = note(2, dayOnly)
        val result = project(missingNote, dayOnlyNote, query = Query(ZoneId.of("Pacific/Kiritimati")))
        assertEquals(listOf(date), result.days.map { it.date })
        assertEquals(dayOnly, result.days.single().records.single().stamp)
        assertEquals(missingNote.id, result.undated.single().source.id)
    }

    @Test fun wallClockTextAndFractionalPrecisionSurviveResolution() {
        val observed = ObservedTime(date, "09:30:00.500000", "+05:30")
        val resolved = TimelineProjection.fromObserved(observed)
        assertTrue(resolved is Timed)
        val timed = resolved as Timed
        assertEquals(Instant.parse("2026-12-26T04:00:00.500000Z"), timed.instant)
        assertEquals(ZoneId.of("+05:30"), timed.sourceZone)
        assertEquals(date, timed.sourceDate)
        assertEquals("09:30:00.500000", timed.sourceTime)

        val minute = TimelineProjection.fromObserved(ObservedTime(date, "09:30", "+05:30")) as Timed
        assertEquals("09:30", minute.sourceTime)
        val nanos = TimelineProjection.fromObserved(ObservedTime(date, "09:30:00.123456789", "+05:30")) as Timed
        assertEquals("09:30:00.123456789", nanos.sourceTime)
        assertEquals(Instant.parse("2026-12-26T04:00:00.123456789Z"), nanos.instant)

        val result = project(note(1, resolved), query = Query(utc))
        assertEquals(timed, result.days.single().records.single().stamp)
    }

    @Test fun explicitOffsetsResolveAcrossDateRolloverAndFilterByQueryZone() {
        val plus = TimelineProjection.fromObserved(ObservedTime(LocalDate.of(2026, 1, 1), "00:30", "+14:00"))
        val minus = TimelineProjection.fromObserved(ObservedTime(LocalDate.of(2026, 1, 1), "23:30", "-12:00"))
        assertTrue(plus is Timed)
        assertTrue(minus is Timed)
        assertEquals(Instant.parse("2025-12-31T10:30:00Z"), (plus as Timed).instant)
        assertEquals(Instant.parse("2026-01-02T11:30:00Z"), (minus as Timed).instant)

        val records = listOf(note(1, plus), note(2, minus))
        val all = TimelineProjection.project(records, Query(utc))
        assertEquals(listOf(LocalDate.of(2026, 1, 2), LocalDate.of(2025, 12, 31)), all.days.map { it.date })

        val plusOnly = TimelineProjection.project(records,
            Query(zone = utc, range = Range(LocalDate.of(2025, 12, 31), LocalDate.of(2026, 1, 1))))
        assertEquals(listOf(LocalDate.of(2025, 12, 31)), plusOnly.days.map { it.date })
        assertEquals(1, plusOnly.recordCount)

        val minusOnly = TimelineProjection.project(records,
            Query(zone = utc, range = Range(LocalDate.of(2026, 1, 2), LocalDate.of(2026, 1, 3))))
        assertEquals(listOf(LocalDate.of(2026, 1, 2)), minusOnly.days.map { it.date })
        assertEquals(1, minusOnly.recordCount)
    }

    @Test fun unzonedClockStaysLocalAndUnresolvedInAnyQueryZone() {
        val stamp = TimelineProjection.fromObserved(ObservedTime(date, "09:30:00.125", null))
        assertEquals(UnresolvedTime(date, "09:30:00.125", UnresolvedReason.UNZONED, null), stamp)

        val result = project(note(1, stamp), query = Query(ZoneId.of("Pacific/Auckland")))
        assertEquals(date, result.days.single().date)
        assertEquals(stamp, result.days.single().records.single().stamp)
        assertFalse(result.days.single().records.single().stamp is Timed)
    }

    @Test fun regionClockResolvesOnlyWithOneValidOffsetAndGapOrOverlapStaysUnresolved() {
        val winter = TimelineProjection.fromObserved(ObservedTime(date, "09:30:15.250", "America/New_York"))
        assertTrue(winter is Timed)
        val winterTimed = winter as Timed
        assertEquals(Instant.parse("2026-12-26T14:30:15.250Z"), winterTimed.instant)
        assertEquals(newYork, winterTimed.sourceZone)
        assertEquals("09:30:15.250", winterTimed.sourceTime)

        val auckland = project(note(1, winter), query = Query(ZoneId.of("Pacific/Auckland")))
        assertEquals(LocalDate.of(2026, 12, 27), auckland.days.single().date)
        assertEquals(winterTimed, auckland.days.single().records.single().stamp)

        val gap = TimelineProjection.fromObserved(
            ObservedTime(LocalDate.of(2026, 3, 8), "02:30", "America/New_York"))
        assertEquals(UnresolvedTime(LocalDate.of(2026, 3, 8), "02:30", UnresolvedReason.GAP,
            "America/New_York"), gap)
        val gapProjection = project(note(2, gap), query = Query(utc))
        assertEquals(LocalDate.of(2026, 3, 8), gapProjection.days.single().date)
        assertEquals(gap, gapProjection.days.single().records.single().stamp)

        val overlap = TimelineProjection.fromObserved(
            ObservedTime(LocalDate.of(2026, 11, 1), "01:30", "America/New_York"))
        assertEquals(UnresolvedTime(LocalDate.of(2026, 11, 1), "01:30", UnresolvedReason.OVERLAP,
            "America/New_York"), overlap)
        val overlapProjection = project(note(3, overlap), query = Query(utc))
        assertEquals(LocalDate.of(2026, 11, 1), overlapProjection.days.single().date)
        assertEquals(overlap, overlapProjection.days.single().records.single().stamp)
    }

    @Test fun orderingIsStableUnderPermutationAndKeepsUnresolvedSeparateFromDateOnly() {
        val records = listOf(
            note(1, TimelineProjection.fromObserved(ObservedTime(date, "09:30", null))),
            note(2, TimelineProjection.fromObserved(ObservedTime(date, "09:30:00", null))),
            note(3, TimelineProjection.fromObserved(ObservedTime(date, "09:30:00.5", null))),
            note(4, TimelineProjection.fromObserved(ObservedTime(date, "09:30:00.05", null))),
            note(5, TimelineProjection.fromObserved(ObservedTime(date, "10:00", null))),
            note(6, Timed(Instant.parse("2026-12-26T12:00:00Z"), utc)),
            note(7, UnknownTime(date)),
            note(8, AllDay(date)),
        )
        val result = TimelineProjection.project(records, Query(utc))
        assertEquals(result, TimelineProjection.project(records.reversed(), Query(utc)))
        assertEquals(
            listOf(6L, 5L, 3L, 4L, 2L, 1L, 8L, 7L).map { RecordId.Note(it) },
            result.days.single().records.map { it.source.id },
        )
        assertEquals(
            listOf("10:00", "09:30:00.5", "09:30:00.05", "09:30:00", "09:30"),
            result.days.single().records.filter { it.stamp is UnresolvedTime }
                .map { (it.stamp as UnresolvedTime).time },
        )
    }

    @Test fun dueLaneUsesObservedStampsAndKeepsUnresolvedAndUndatedDue() {
        val timedDue = TimelineProjection.fromObserved(ObservedTime(date, "09:00", "+08:00"))
        val floatingDue = TimelineProjection.fromObserved(ObservedTime(date, "10:00", null))
        val dateOnlyDue = TimelineProjection.fromObserved(ObservedTime(date, null, null))
        val timedTask = Source(RecordId.Task(1), TASK, null, "manual",
            taskState = TaskState.OPEN, due = timedDue)
        val floatingTask = Source(RecordId.Task(2), TASK, null, "manual",
            taskState = TaskState.OPEN, due = floatingDue)
        val dateOnlyTask = Source(RecordId.Task(3), TASK, null, "manual",
            taskState = TaskState.OPEN, due = dateOnlyDue)

        val result = TimelineProjection.project(
            listOf(dateOnlyTask, floatingTask, timedTask),
            Query(zone = utc, includeDue = true),
        )
        assertEquals(0, result.recordCount)
        assertEquals(3, result.dueCount)
        val day = result.days.single()
        assertEquals(date, day.date)
        assertEquals(listOf(timedTask.id, floatingTask.id, dateOnlyTask.id), day.due.map { it.source.id })
        assertEquals(timedDue, day.due[0].stamp)
        assertEquals(floatingDue, day.due[1].stamp)
        assertEquals(UnknownTime(date), day.due[2].stamp)

        val undatedTask = Source(RecordId.Task(4), TASK, null, "manual",
            taskState = TaskState.OPEN, due = TimelineProjection.fromObserved(null))
        val undated = TimelineProjection.project(
            listOf(undatedTask),
            Query(zone = utc, includeDue = true),
        )
        assertEquals(0, undated.recordCount)
        assertEquals(1, undated.dueCount)
        assertEquals(undatedTask.id, undated.undatedDue.single().source.id)
        assertEquals(UnknownDate, undated.undatedDue.single().stamp)
    }
}
