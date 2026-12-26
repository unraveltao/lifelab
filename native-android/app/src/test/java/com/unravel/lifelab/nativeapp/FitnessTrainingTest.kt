package com.unravel.lifelab.nativeapp

import com.unravel.lifelab.nativeapp.FitnessTraining.Dimension
import com.unravel.lifelab.nativeapp.FitnessTraining.ExerciseKey
import com.unravel.lifelab.nativeapp.FitnessTraining.ExerciseLog
import com.unravel.lifelab.nativeapp.FitnessTraining.ExerciseRevision
import com.unravel.lifelab.nativeapp.FitnessTraining.Field
import com.unravel.lifelab.nativeapp.FitnessTraining.Lifecycle
import com.unravel.lifelab.nativeapp.FitnessTraining.Plan
import com.unravel.lifelab.nativeapp.FitnessTraining.PlanKey
import com.unravel.lifelab.nativeapp.FitnessTraining.Session
import com.unravel.lifelab.nativeapp.FitnessTraining.SetEntry
import com.unravel.lifelab.nativeapp.FitnessTraining.Summary
import com.unravel.lifelab.nativeapp.FitnessTraining.Unit
import com.unravel.lifelab.nativeapp.FitnessTraining.Window
import org.junit.Assert.*
import org.junit.Test
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

class FitnessTrainingTest {
    private fun id(n: Long) = UUID(0, n)
    private val space = id(1)
    private val benchId = id(2)
    private val day = LocalDate.of(2026, 12, 26)
    private val closed = Instant.parse("2026-12-26T18:00:00Z")
    private val load = metric(3, "Load", MetricSpec.Numeric("kg"))
    private val reps = metric(4, "Reps", MetricSpec.Numeric("reps"))

    private fun metric(n: Long, name: String, spec: MetricSpec) = MetricDefinition(id(n), space, name, spec)
    private fun revision(version: Int = 1, fields: List<Field> = listOf(Field(load, Unit.KG), Field(reps, Unit.REPS))) =
        ExerciseRevision(ExerciseKey(space, benchId, version), "Bench", "Strength", fields)
    private fun record(metric: MetricDefinition, n: Long, value: MetricValue?) =
        metric.observe(id(n), metric.version, value, day, "manual")
    private fun number(metric: MetricDefinition, n: Long, value: String, unit: String?) =
        record(metric, n, MetricValue.Numeric(BigDecimal(value), unit))!!
    private fun draft(n: Long = 10, title: String = "Upper body", on: LocalDate? = day, minutes: Long? = 35) =
        Session.draft(id(n), space, title, on, minutes, "manual")
    private fun training(sets: List<SetEntry>, definition: ExerciseRevision = revision()) =
        draft().withExercises(listOf(ExerciseLog(id(20), definition, sets))).complete(closed)
    private fun set(n: Long, checked: Boolean, vararg values: MetricObservation) =
        SetEntry(id(n), checked, values.toList())

    @Test fun approvedThreeSessionsAndNinetyFiveKnownMinutes() {
        val full = draft(11, "Full body", day.minusDays(2), 40).complete(closed.minusSeconds(172800))
        val walk = draft(12, "Walk", day.minusDays(1), 20).complete(closed.minusSeconds(86400))
        val upper = draft().complete(closed)
        val week = Window(day.minusDays(5), day.plusDays(2))
        assertEquals(Summary(3, 95L, 0), FitnessTraining.summary(listOf(full, walk, upper, full), space, week))
    }

    @Test fun benchSetsKeepFortyKgAndActualRepsAndPeakExcludesUncheckedSet() {
        val sets = listOf(8, 8, 7).mapIndexed { i, count ->
            set(30L + i, true, number(load, 40L + i, "40", "kg"), number(reps, 50L + i, "$count", "reps"))
        } + set(33, false, number(load, 43, "60", "kg"))
        val session = training(sets)
        assertEquals(listOf(8, 8, 7), session.exercises.single().sets.take(3).map {
            (it.values.last().value as MetricValue.Numeric).number.intValueExact()
        })
        val peak = FitnessTraining.progress(listOf(session), space, benchId, load.id, Dimension.LOAD).single()
        assertEquals(BigDecimal("40"), peak.canonical)
        assertEquals(id(30), peak.setId)
        assertSame(sets.first().values.first(), peak.observation)
    }

    @Test fun optionalDurationDistinguishesUnknownFromRealZeroAndFiltersWindow() {
        val unknown = draft(11, minutes = null).complete(closed)
        val zero = draft(12, minutes = 0).complete(closed)
        val undated = draft(13, on = null, minutes = 20).complete(closed)
        val all = listOf(unknown, zero, undated, draft(14))
        assertEquals(Summary(3, 20L, 1), FitnessTraining.summary(all, space))
        assertEquals(Summary(2, 0L, 1), FitnessTraining.summary(all, space, Window(day, day.plusDays(1))))
        assertEquals(Summary(1, null, 1), FitnessTraining.summary(listOf(unknown), space))
        assertEquals(Summary(0, null, 0), FitnessTraining.summary(emptyList(), space))
    }

    @Test fun poundsConvertExactlyWithoutChangingRecordedUnitAndRepsStaySeparate() {
        val lb = load.revise(MetricSpec.Numeric("lb"))
        val latest = revision(2, listOf(Field(lb, Unit.LB), Field(reps, Unit.REPS)))
        val pounds = number(lb, 40, "100", "lb")
        val older = draft(11).withExercises(listOf(ExerciseLog(id(21), revision(),
            listOf(set(31, true, number(load, 41, "40", "kg")))))).complete(closed)
        val session = training(listOf(set(30, true, pounds)), latest)
        val peaks = FitnessTraining.progress(listOf(older, session), space, benchId, lb.id, Dimension.LOAD)
        assertEquals(listOf("45.35923700", "40"), peaks.map { it.canonical.toPlainString() })
        assertEquals("lb", (peaks.first().observation.value as MetricValue.Numeric).unit)
        assertTrue(FitnessTraining.progress(listOf(session), space, benchId, lb.id, Dimension.REPETITIONS).isEmpty())
    }

    @Test fun templatesStartIndependentDraftsWithoutMeasurementsOrCompletion() {
        val mutable = mutableListOf(benchId)
        val plan = Plan(PlanKey(space, id(9), 1), "Plan", mutable)
        mutable.clear()
        val a = Session.start(plan, id(10), day, "manual")
        val b = Session.start(plan, id(11), day, "manual")
        assertEquals(listOf(benchId), plan.exerciseIds)
        assertEquals(plan.key, a.plan)
        assertNotEquals(a.id, b.id)
        assertTrue(a.exercises.isEmpty())
        assertNull(a.durationMinutes)
        assertNull(a.completedAt)
        assertEquals(Summary(0, null, 0), FitnessTraining.summary(listOf(a, b), space))
        assertSame(a.complete(closed).plan, a.plan)
    }

    @Test fun completionIsExplicitIdempotentAndDoesNotCheckSets() {
        val a = draft().withExercises(listOf(ExerciseLog(id(20), revision(), listOf(set(30, false)))))
        assertEquals(0, FitnessTraining.summary(listOf(a), space).sessions)
        val b = a.complete(closed)
        assertSame(b, b.complete(closed))
        assertFalse(b.exercises.single().sets.single().checked)
        assertNull(a.completedAt)
        assertThrows(IllegalArgumentException::class.java) { b.complete(closed.plusSeconds(1)) }
        assertTrue(FitnessTraining.progress(listOf(b), space, benchId, load.id, Dimension.LOAD).isEmpty())
    }

    @Test fun fieldsAndValuesRejectMissingUnitsNegativeOrFractionalRepetitions() {
        assertThrows(IllegalArgumentException::class.java) { number(load, 40, "20", null) }
        assertThrows(IllegalArgumentException::class.java) { number(load, 40, "20", "km") }
        assertThrows(IllegalArgumentException::class.java) {
            training(listOf(set(30, true, number(load, 40, "-1", "kg"))))
        }
        assertThrows(IllegalArgumentException::class.java) {
            training(listOf(set(30, true, number(reps, 40, "2.5", "reps"))))
        }
        assertThrows(IllegalArgumentException::class.java) { revision(fields = listOf(Field(load, Unit.KM))) }
        assertThrows(IllegalArgumentException::class.java) { draft(minutes = -1) }
    }

    @Test fun customTypedFieldsAndGenuineZeroRemainOptional() {
        val note = metric(9, "Technique", MetricSpec.Text)
        val def = revision(fields = listOf(Field(load, Unit.KG), Field(note)))
        assertNull(record(note, 44, null))
        val row = set(30, true, number(load, 40, "0", "kg"), record(note, 44, MetricValue.Text("manual note"))!!)
        val session = training(listOf(row, set(31, true)), def)
        val peak = FitnessTraining.progress(listOf(session), space, benchId, load.id, Dimension.LOAD).single()
        assertEquals(BigDecimal.ZERO, peak.canonical)
        assertTrue(session.exercises.single().sets.last().values.isEmpty())
        assertThrows(IllegalArgumentException::class.java) { record(note, 44, MetricValue.Minutes(5)) }
    }

    @Test fun competingRevisionsWithSameNumberMustHaveSameInterpretation() {
        val preview = revision(2, listOf(Field(load.revise(MetricSpec.Numeric("lb")), Unit.LB)))
        val competing = revision(2, listOf(Field(load.revise(MetricSpec.Numeric("km")), Unit.KM)))
        assertThrows(IllegalArgumentException::class.java) { competing.validateForCommit(preview) }
        assertThrows(IllegalArgumentException::class.java) { revision().validateForCommit(preview) }
        val same = revision(2, listOf(Field(load.revise(MetricSpec.Numeric("lb")), Unit.LB)))
        same.validateForCommit(preview)
        assertThrows(IllegalArgumentException::class.java) {
            training(listOf(set(30, true, number(load, 40, "40", "kg"))), preview)
        }
    }

    @Test fun duplicateIdsConflictButEqualExerciseNamesNeverMerge() {
        val entry = set(30, true, number(load, 40, "40", "kg"))
        assertThrows(IllegalArgumentException::class.java) { training(listOf(entry, entry)) }
        assertThrows(IllegalArgumentException::class.java) { training(listOf(entry, entry.copy(id = id(31)))) }
        val a = draft().complete(closed)
        assertThrows(IllegalArgumentException::class.java) {
            FitnessTraining.summary(listOf(a, draft(minutes = 10).complete(closed)), space)
        }
        val other = ExerciseRevision(ExerciseKey(space, id(22), 1), "Bench", "Strength", revision().fields)
        assertTrue(FitnessTraining.progress(listOf(training(listOf(entry), other)), space, benchId, load.id,
            Dimension.LOAD).isEmpty())
    }

    @Test fun scopeLifecycleAndInputCollectionsProtectCanonicalSnapshots() {
        val values = mutableListOf(number(load, 40, "40", "kg"))
        val sets = mutableListOf(SetEntry(id(30), true, values))
        val session = training(sets)
        values.clear()
        sets.clear()
        assertEquals(1, session.exercises.single().sets.single().values.size)
        val removed = session.withLifecycle(Lifecycle.TRASHED)
        assertEquals(0, FitnessTraining.summary(listOf(removed), space).sessions)
        assertEquals(0, FitnessTraining.summary(listOf(session.withLifecycle(Lifecycle.ARCHIVED)), space).sessions)
        assertEquals(1, FitnessTraining.summary(listOf(removed.withLifecycle(Lifecycle.ACTIVE)), space).sessions)
        assertEquals(0, FitnessTraining.summary(listOf(session), id(99)).sessions)
    }

    @Test fun crossSpaceFieldsAndAggregateOverflowAreRejected() {
        val foreign = MetricDefinition(load.id, id(99), "Load", MetricSpec.Numeric("kg"))
        assertThrows(IllegalArgumentException::class.java) { revision(fields = listOf(Field(foreign, Unit.KG))) }
        val a = draft(10, minutes = Long.MAX_VALUE).complete(closed)
        val b = draft(11, minutes = 1).complete(closed)
        assertThrows(ArithmeticException::class.java) { FitnessTraining.summary(listOf(a, b), space) }
        assertThrows(IllegalArgumentException::class.java) { Window(day, day) }
    }

    @Test fun cardioAndMobilityPreserveDistanceDurationAndFreeNotes() {
        val walk = metric(5, "Distance", MetricSpec.Numeric("km"))
        val stretching = metric(6, "Hold", MetricSpec.Minutes)
        val walked = revision(fields = listOf(Field(walk, Unit.KM), Field(stretching, Unit.MIN)))
        val row = set(30, true, number(walk, 40, "1.2", "km"), record(stretching, 44, MetricValue.Minutes(2))!!)
        val session = training(listOf(row), walked)
        assertEquals(0, BigDecimal("1200").compareTo(FitnessTraining.progress(listOf(session), space, benchId,
            walk.id, Dimension.DISTANCE).single().canonical))
        assertEquals(BigDecimal("120"), FitnessTraining.progress(listOf(session), space, benchId,
            stretching.id, Dimension.DURATION).single().canonical)
        val empty = revision(fields = emptyList())
        assertEquals(1, FitnessTraining.summary(listOf(training(listOf(set(30, true)), empty)), space).sessions)
    }

    @Test fun approvedProgressPeaksUseRecordedSetsAndDateWindow() {
        val values = listOf("35", "37.5", "40")
        val sessions = values.mapIndexed { i, value ->
            val on = day.minusDays(2L - i)
            val row = load.observe(id(60L + i), load.version, MetricValue.Numeric(BigDecimal(value), "kg"), on, "manual")!!
            draft(11L + i, on = on).withExercises(listOf(ExerciseLog(id(20L + i), revision(),
                listOf(set(30L + i, true, row))))).complete(closed.minusSeconds((2L - i) * 86400))
        }
        val peaks = FitnessTraining.progress(sessions.reversed(), space, benchId, load.id, Dimension.LOAD,
            Window(day.minusDays(2), day.plusDays(1)))
        assertEquals(values, peaks.reversed().map { it.canonical.toPlainString() })
        val one = FitnessTraining.progress(sessions, space, benchId, load.id, Dimension.LOAD,
            Window(day.minusDays(1), day))
        assertEquals("37.5", one.single().canonical.toPlainString())
    }

    @Test fun reloadedEquivalentSessionCountsOnceAndConflictingExerciseRevisionIsRejected() {
        fun loaded() = training(listOf(set(30, true, number(load, 40, "40", "kg"))))
        assertEquals(1, FitnessTraining.summary(listOf(loaded(), loaded()), space).sessions)
        val pounds = load.revise(MetricSpec.Numeric("lb"))
        val conflicting = revision(fields = listOf(Field(pounds, Unit.LB)))
        val other = draft(11).withExercises(listOf(ExerciseLog(id(21), conflicting,
            listOf(set(31, true, number(pounds, 41, "40", "lb")))))).complete(closed)
        assertThrows(IllegalArgumentException::class.java) {
            FitnessTraining.progress(listOf(loaded(), other), space, benchId, load.id, Dimension.LOAD)
        }
    }

    @Test fun milesConvertExactlyAndUnknownUnitCannotBecomeDistance() {
        val mile = metric(5, "Distance", MetricSpec.Numeric("mi"))
        val definition = revision(fields = listOf(Field(mile, Unit.MI)))
        val row = number(mile, 40, "1", "mi")
        val session = training(listOf(set(30, true, row)), definition)
        assertEquals(BigDecimal("1609.344"), FitnessTraining.progress(listOf(session), space, benchId,
            mile.id, Dimension.DISTANCE).single().canonical)
        assertThrows(IllegalArgumentException::class.java) { number(mile, 41, "1", null) }
    }
}
