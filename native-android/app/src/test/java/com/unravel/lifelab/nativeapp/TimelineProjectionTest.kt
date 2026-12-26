package com.unravel.lifelab.nativeapp

import com.unravel.lifelab.nativeapp.TimelineProjection.Flow
import com.unravel.lifelab.nativeapp.TimelineProjection.Kind
import com.unravel.lifelab.nativeapp.TimelineProjection.Lifecycle
import com.unravel.lifelab.nativeapp.TimelineProjection.Period
import com.unravel.lifelab.nativeapp.TimelineProjection.Query
import com.unravel.lifelab.nativeapp.TimelineProjection.Range
import com.unravel.lifelab.nativeapp.TimelineProjection.Source
import com.unravel.lifelab.nativeapp.TimelineProjection.TaskState
import com.unravel.lifelab.nativeapp.TimelineProjection.Kind.*
import com.unravel.lifelab.nativeapp.TimelineProjection.Stamp.*
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.WeekFields
import java.util.Locale
import java.util.UUID

class TimelineProjectionTest {
    private val date = LocalDate.of(2026, 12, 26)
    private val utc = ZoneId.of("UTC")
    private val zone = ZoneId.of("America/New_York")
    private val space = UUID(0, 1)
    private val query = Query(utc)
    private val day = UnknownTime(date)
    private val note = Source(RecordId.Note(1), NOTE, day, "manual")
    private val due = Source(RecordId.Task(2), TASK, null, "manual",
        taskState = TaskState.OPEN, due = AllDay(date))
    private val done = Source(RecordId.Task(1), TASK, UnknownTime(date.minusDays(3)), "manual",
        taskState = TaskState.COMPLETED, completed = Timed(Instant.parse("2026-12-26T10:05:00Z"), utc),
        due = AllDay(date.plusDays(1)))
    private val file = Source(RecordId.File("001"), FILE, day, "file-date")
    private fun domain(kind: DomainRecordKind, n: Long) = RecordId.Domain(kind, space, UUID(0, n))
    private val health = Source(domain(DomainRecordKind.VISIT, 5), HEALTH, day, "manual")
    private val mental = Source(domain(DomainRecordKind.EMOTION_OBSERVATION, 6), MENTAL, day, "manual")
    private fun money(n: Long, kind: FinanceLedger.Kind, amount: Long, currency: String = "CNY", on: LocalDate = date): Source {
        val id = domain(DomainRecordKind.FINANCE_TRANSACTION, n)
        val entry = FinanceLedger.Entry(id.id, space, kind, amount, currency, on, UUID(0, 9),
            categoryId = if (kind != FinanceLedger.Kind.TRANSFER) UUID(0, 10) else null,
            destinationId = if (kind == FinanceLedger.Kind.TRANSFER) UUID(0, 11) else null)
        return Source(id, FINANCE, UnknownTime(on), "ledger", finance = entry)
    }
    private val expense = money(4, FinanceLedger.Kind.EXPENSE, 2800)
    private val fixture = listOf(note, due, done, file, health, mental, expense)
    private fun project(vararg sources: Source, q: Query = query) = TimelineProjection.project(sources.asList(), q)

    @Test fun approvedSixRecordsAndSeparateDueOverlayForEveryWindow() {
        for (period in Period.entries) {
            val range = TimelineProjection.window(date, period, WeekFields.ISO)
            val result = TimelineProjection.project(fixture, Query(utc, range, includeDue = true))
            assertEquals(6, result.recordCount)
            assertEquals(1, result.dueCount)
            assertEquals(date, result.days.single().date)
            assertEquals(Kind.entries.associateWith { 1 }, result.days.single().counts)
            assertEquals(3, result.days.single().markers.size)
            assertEquals(-2800L, result.finance.getValue("CNY").netMinor)
            assertEquals(due.id, result.days.single().due.single().source.id)
        }
    }

    @Test fun duplicateSourceAliasesAndLinkEdgesDoNotAlterCounts() {
        val links = RecordLinks().link(note.id, done.id, UUID(0, 51)) { LinkAccess.LINKABLE }
            .link(file.id, expense.id, UUID(0, 52)) { LinkAccess.LINKABLE }
        assertEquals(done.id, links.relatedTo(note.id) { LinkAccess.READ_ONLY }.single().target)
        assertEquals(6, TimelineProjection.project(fixture + fixture.reversed(), query).recordCount)
        val detached = links.unlink(note.id, done.id, UUID(0, 51)) { LinkAccess.LINKABLE }
        assertTrue(detached.relatedTo(note.id) { LinkAccess.READ_ONLY }.isEmpty())
        assertEquals(6, TimelineProjection.project(fixture, query).recordCount)
    }

    @Test fun archiveTrashAndPrivacyApplyToRecordsDueCountsAndMoney() {
        val rows = arrayOf(note.copy(lifecycle = Lifecycle.ARCHIVED), file.copy(lifecycle = Lifecycle.TRASHED),
            due.copy(visible = false), expense.copy(visible = false))
        val base = project(*rows, q = query.copy(includeDue = true))
        assertEquals(0, base.recordCount)
        assertEquals(0, base.dueCount)
        assertTrue(base.finance.isEmpty())
        assertEquals(1, project(*rows, q = query.copy(includeArchived = true)).recordCount)
        assertEquals(1, project(note).recordCount)
    }

    @Test fun completionUsesStoredCompletionAndReopenRestoresFirstRecordDate() {
        val initial = project(done, q = query.copy(includeDue = true))
        assertEquals(date, initial.days.single().date)
        assertEquals(done.completed, initial.days.single().records.single().stamp)
        assertEquals(0, initial.dueCount)

        val reopened = done.copy(taskState = TaskState.OPEN, completed = null)
        val next = project(reopened, q = query.copy(includeDue = true))
        assertEquals(1, next.recordCount)
        assertEquals(1, next.dueCount)
        assertEquals(reopened.whenRecorded, next.days.last().records.single().stamp)
        assertEquals(date.minusDays(3), next.days.last().date)
        assertEquals(date.plusDays(1), next.days.first().date)
        assertEquals(UnknownDate, project(done.copy(completed = null)).undated.single().stamp)
    }

    @Test fun openTaskWithKnownFirstDateAppearsByDefaultEvenWithoutAnOverlay() {
        val open = due.copy(whenRecorded = UnknownTime(date.minusDays(1)))
        val result = project(open)
        assertEquals(1, result.recordCount)
        assertEquals(0, result.dueCount)
        assertEquals(date.minusDays(1), result.days.single().date)
        assertEquals(open.whenRecorded, result.days.single().records.single().stamp)
        assertEquals(1, project(open.copy(due = null)).recordCount)
    }

    @Test fun sameDayDueOverlaySharesCanonicalIdWithoutIncreasingRecordCount() {
        val open = due.copy(whenRecorded = UnknownTime(date))
        val result = project(open, open, q = query.copy(includeDue = true))
        assertEquals(1, result.recordCount)
        assertEquals(1, result.dueCount)
        val group = result.days.single()
        assertEquals(mapOf(TASK to 1), group.counts)
        assertEquals(group.records.single().source.id, group.due.single().source.id)
        assertEquals(AllDay(date), group.due.single().stamp)
    }

    @Test fun differentDayDueAndRecordDatesAreFilteredIndependently() {
        val first = date.minusDays(1)
        val open = due.copy(whenRecorded = UnknownTime(first))
        val firstDay = query.copy(range = Range(first, date), includeDue = true)
        val record = project(open, q = firstDay)
        assertEquals(1, record.recordCount)
        assertEquals(0, record.dueCount)
        val overlay = project(open, q = firstDay.copy(range = Range(date, date.plusDays(1))))
        assertEquals(0, overlay.recordCount)
        assertEquals(1, overlay.dueCount)
    }

    @Test fun bothTaskLanesRespectVisibilityArchiveAndTrash() {
        val open = due.copy(whenRecorded = UnknownTime(date))
        val both = query.copy(includeDue = true, includeArchived = true)
        for (source in listOf(open.copy(visible = false), open.copy(lifecycle = Lifecycle.TRASHED))) {
            val result = project(source, q = both)
            assertEquals(0, result.recordCount)
            assertEquals(0, result.dueCount)
        }
        val archived = open.copy(lifecycle = Lifecycle.ARCHIVED)
        val excluded = project(archived, q = both.copy(includeArchived = false))
        assertEquals(0, excluded.recordCount)
        assertEquals(0, excluded.dueCount)
        val included = project(archived, q = both)
        assertEquals(1, included.recordCount)
        assertEquals(1, included.dueCount)
    }

    @Test fun actualOpenTaskWithUnknownDateRemainsInAllUndated() {
        val open = due.copy(whenRecorded = UnknownDate)
        val result = project(open, q = query.copy(includeDue = true))
        assertEquals(1, result.recordCount)
        assertEquals(open.id, result.undated.single().source.id)
        assertEquals(1, result.dueCount)
        val dated = project(open, q = query.copy(range = Range(date, date.plusDays(1)), includeDue = true))
        assertEquals(0, dated.recordCount)
        assertEquals(1, dated.dueCount)
    }

    @Test fun dueOnlyRegistrationDoesNotCreateAnUndatedRecord() {
        val result = project(due, q = query.copy(includeDue = true))
        assertEquals(0, result.recordCount)
        assertTrue(result.undated.isEmpty())
        assertEquals(1, result.dueCount)
        assertEquals(0, project(due).dueCount)
        assertThrows(IllegalArgumentException::class.java) { project(due.copy(due = null)) }
        assertThrows(IllegalArgumentException::class.java) { project(note.copy(whenRecorded = null)) }
    }

    @Test fun unknownDateStaysUndatedAndUnknownTimeIsDifferentFromAllDay() {
        val unknown = note.copy(id = RecordId.Note(3), whenRecorded = UnknownDate)
        val allDay = note.copy(id = RecordId.Note(4), whenRecorded = AllDay(date))
        val result = project(unknown, allDay, file)
        assertEquals(3, result.recordCount)
        assertEquals(unknown.id, result.undated.single().source.id)
        assertEquals(setOf(AllDay(date), day), result.days.single().records.map { it.stamp }.toSet())
        assertEquals(2, project(unknown, allDay, file, q = query.copy(
            range = Range(date, date.plusDays(1)))).recordCount)
        assertEquals("file-date", result.days.single().records.single { it.source.id == file.id }.source.provenance)
    }

    @Test fun localeWeekMonthAndLeapBoundaries() {
        val anchor = LocalDate.of(2024, 12, 29)
        assertEquals(Range(LocalDate.of(2024, 12, 23), LocalDate.of(2024, 12, 30)),
            TimelineProjection.window(anchor, Period.WEEK, WeekFields.of(Locale.UK)))
        assertEquals(Range(anchor, LocalDate.of(2025, 1, 5)),
            TimelineProjection.window(anchor, Period.WEEK, WeekFields.of(Locale.US)))
        val leap = LocalDate.of(2024, 2, 29)
        val month = TimelineProjection.window(leap, Period.MONTH, WeekFields.ISO)
        assertEquals(Range(LocalDate.of(2024, 2, 1), LocalDate.of(2024, 3, 1)), month)
        val leapNote = note.copy(whenRecorded = AllDay(leap))
        val march = note.copy(id = RecordId.Note(4), whenRecorded = AllDay(leap.plusDays(1)))
        assertEquals(1, project(leapNote, march, q = query.copy(range = month)).recordCount)
        assertNull(TimelineProjection.window(leap, Period.ALL, WeekFields.ISO))
    }

    @Test fun timedRecordsUseDisplayZoneAndDateOnlyRecordsStayOnStoredDay() {
        val moment = Timed(Instant.parse("2024-02-29T01:00:00Z"), utc)
        val timed = note.copy(whenRecorded = moment)
        val floating = file.copy(whenRecorded = UnknownTime(LocalDate.of(2024, 2, 29)))
        val local = project(timed, floating, q = Query(zone))
        assertEquals(listOf(LocalDate.of(2024, 2, 29), LocalDate.of(2024, 2, 28)), local.days.map { it.date })
        assertEquals(moment, local.days.last().records.single().stamp)
        assertEquals(2, project(timed, floating).days.single().records.size)
    }

    @Test fun repeatedFallClockTimesSortByInstantAndSpringGapIsNeverSynthesized() {
        fun at(id: Long, value: String) = note.copy(id = RecordId.Note(id), whenRecorded = Timed(Instant.parse(value)))
        val first = at(2, "2024-11-03T05:30:00Z")
        val second = at(1, "2024-11-03T06:30:00Z")
        val fallback = project(first, second, q = Query(zone)).days.single()
        assertEquals(listOf(second, first), fallback.records.map { it.source })
        val before = at(3, "2024-03-10T06:59:00Z")
        val after = at(4, "2024-03-10T07:00:00Z")
        assertEquals(listOf(after, before), project(after, before, q = Query(zone)).days.single().records.map { it.source })
    }

    @Test fun tiedTimesOrderByTypedIdAndKindFilterScopesCounts() {
        val equalTime = Timed(Instant.parse("2026-12-26T00:00:00Z"))
        val records = listOf(note.copy(whenRecorded = equalTime), file.copy(whenRecorded = equalTime), done.copy(completed = equalTime))
        assertEquals(TimelineProjection.project(records, query), TimelineProjection.project(records.reversed(), query))
        val filtered = TimelineProjection.project(fixture, query.copy(kinds = setOf(TASK), includeDue = true))
        assertEquals(1, filtered.recordCount)
        assertEquals(1, filtered.dueCount)
        assertTrue(filtered.finance.isEmpty())
    }

    @Test fun exactMoneyByCurrencyExcludesTransferFromFlowButCountsItsRecord() {
        val rows = arrayOf(expense, money(5, FinanceLedger.Kind.INCOME, 5000),
            money(6, FinanceLedger.Kind.TRANSFER, 400), money(7, FinanceLedger.Kind.EXPENSE, 2, "JPY"))
        val result = project(*rows)
        assertEquals(4, result.recordCount)
        assertEquals(mapOf("CNY" to Flow(5000, 2800), "JPY" to Flow(0, 2)), result.finance)
        assertEquals(2200L, result.finance.getValue("CNY").netMinor)
        assertThrows(ArithmeticException::class.java) {
            project(money(11, FinanceLedger.Kind.INCOME, Long.MAX_VALUE), money(12, FinanceLedger.Kind.INCOME, 1))
        }
    }

    @Test fun invalidOrConflictingSourceSnapshotsFailWithoutChoosingInputOrder() {
        assertThrows(IllegalArgumentException::class.java) { project(note, note.copy(visible = false)) }
        assertThrows(IllegalArgumentException::class.java) { project(note.copy(kind = FILE)) }
        assertThrows(IllegalArgumentException::class.java) { project(due.copy(completed = AllDay(date))) }
        assertThrows(IllegalArgumentException::class.java) { project(expense.copy(whenRecorded = UnknownDate)) }
        assertThrows(IllegalArgumentException::class.java) { project(note, q = query.copy(range = Range(date, date))) }
    }

    @Test fun emptyAndLargeInputsKeepCountsDistinct() {
        assertEquals(0, project().recordCount)
        val records = (1L..10000L).map { note.copy(id = RecordId.Note(it)) }
        val result = TimelineProjection.project(records + records, query)
        assertEquals(10000, result.recordCount)
        assertEquals(mapOf(NOTE to 10000), result.days.single().counts)
    }
}
