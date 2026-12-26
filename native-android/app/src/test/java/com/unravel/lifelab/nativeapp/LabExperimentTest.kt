package com.unravel.lifelab.nativeapp

import java.math.BigDecimal
import java.time.LocalDate
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

private val day = LocalDate.of(2026, 1, 2)
private val space = id(1)
private fun id(n: Long) = UUID(0, n)
private val a = id(10)
private val b = id(11)
private fun def(version: Int = 1, spec: MetricSpec = MetricSpec.Numeric("min")) =
    MetricDefinition(id = id(20), spaceId = space, name = "Minutes", spec = spec, version = version)
private fun exp(design: LabDesign = LabDesign.Compare(a, b), version: Int = 1) =
    LabExperiment(id = id(30), spaceId = space, question = "Compare", design = design,
        metricId = id(20), metricVersion = version)
private fun draft(n: Long, condition: UUID? = a, reading: LabReading = LabReading.Missing,
    expected: Long? = null, expId: UUID = id(30), sp: UUID = space) =
    LabSessionDraft(id = id(100 + n), experimentId = expId, spaceId = sp, observedOn = day,
        conditionId = condition, reading = reading, source = "test", expectedRevision = expected)
private fun num(v: String, unit: String = "min") =
    LabReading.Observed(MetricValue.Numeric(BigDecimal(v), unit))
private fun mins(n: Long) = LabReading.Observed(MetricValue.Minutes(n))
private fun rejected(r: SaveResult) = (r as SaveResult.Rejected).error
private fun assertDecimal(expected: String, actual: BigDecimal?) {
    assertNotNull(actual)
    assertEquals(0, actual!!.compareTo(BigDecimal(expected)))
}

private class Sessions : LabSessionAdapter {
    val rows = linkedMapOf<UUID, LabSession>()
    var deny = false
    override fun read(spaceId: UUID, sessionId: UUID) =
        if (deny) null else rows[sessionId]?.takeIf { it.spaceId == spaceId }
    override fun insert(session: LabSession): LabWrite {
        if (deny) return LabWrite.DENIED
        if (rows.containsKey(session.id)) return LabWrite.CONFLICT
        rows[session.id] = session
        return LabWrite.WRITTEN
    }
    override fun compareAndSet(session: LabSession, expectedRevision: Long): LabWrite {
        if (deny) return LabWrite.DENIED
        val old = rows[session.id] ?: return LabWrite.CONFLICT
        if (old.revision != expectedRevision) return LabWrite.CONFLICT
        rows[session.id] = session
        return LabWrite.WRITTEN
    }
}

private class Finishes(vararg experiments: LabExperiment) : LabFinishAdapter {
    val experiments = experiments.associateBy { it.id }.toMutableMap()
    val noteIds = mutableMapOf<UUID, UUID>()
    val done = mutableMapOf<UUID, FinishOutcome.Committed>()
    val intents = mutableMapOf<UUID, LabFinishIntent>()
    val cancelled = mutableSetOf<UUID>()
    var failNext = false
    var taskWrites = 0
    override fun undoIntent(requestId: UUID): Boolean {
        if (done.containsKey(requestId)) return false
        cancelled += requestId
        return true
    }
    override fun commit(intent: LabFinishIntent): FinishOutcome {
        val prior = intents[intent.requestId]
        if (prior != null && prior != intent) return FinishOutcome.Rejected(LabError.CONFLICT)
        intents[intent.requestId] = intent
        done[intent.requestId]?.let { return it.copy(replayed = true) }
        if (intent.requestId in cancelled) return FinishOutcome.Rejected(LabError.CANCELLED)
        if (failNext) { failNext = false; return FinishOutcome.Rejected(LabError.FAILED) }
        val e = experiments[intent.experimentId] ?: return FinishOutcome.Rejected(LabError.NOT_FOUND)
        if (e.spaceId != intent.spaceId) return FinishOutcome.Rejected(LabError.SPACE_MISMATCH)
        if (e.status != LabStatus.Active) return FinishOutcome.Rejected(LabError.ALREADY_FINISHED)
        if (e.revision != intent.expectedRevision) return FinishOutcome.Rejected(LabError.STALE_REVISION)
        val noteId = id(900L + noteIds.size)
        val finished = e.copy(status = LabStatus.Finished(intent.finishedOn, noteId), revision = e.revision + 1)
        experiments[e.id] = finished
        noteIds[intent.requestId] = noteId
        return FinishOutcome.Committed(finished, noteId).also { done[intent.requestId] = it }
    }
}

class LabExperimentTest {
    @Test fun compareFixtureCorrectionAndEmptyGroup() {
        val e = exp()
        val d = def()
        val s = Sessions()
        listOf("30", "29", "31").forEachIndexed { i, v ->
            assertTrue(saveSession(draft(i.toLong(), a, num(v)), e, d, s) is SaveResult.Saved)
        }
        listOf("40", "38", "42").forEachIndexed { i, v ->
            assertTrue(saveSession(draft(10L + i, b, num(v)), e, d, s) is SaveResult.Saved)
        }
        val old42 = s.rows[id(112)]!!
        val first = aggregate(e, s.rows.values.toList())
        assertEquals(3, first.groups.single { it.conditionId == a }.sampleCount)
        assertDecimal("10", first.comparisons.single().bMinusA)
        val fixed = saveSession(draft(12, b, num("39"), expected = 0), e, d, s) as SaveResult.Saved
        assertEquals(1L, fixed.session.revision)
        val second = aggregate(e, s.rows.values.toList() + old42)
        assertEquals(3, second.groups.single { it.conditionId == b }.sampleCount)
        assertDecimal("9", second.comparisons.single().bMinusA)
        val empty = exp()
        val es = Sessions()
        assertTrue(saveSession(draft(1, a, num("30")), empty, d, es) is SaveResult.Saved)
        assertNull(aggregate(empty, es.rows.values.toList()).comparisons.single().bMinusA)
    }

    @Test fun zeroMissingAndValidation() {
        val e = exp(); val d = def(); val s = Sessions()
        assertTrue(saveSession(draft(0, a, num("0")), e, d, s) is SaveResult.Saved)
        assertTrue(saveSession(draft(1, a, LabReading.Missing), e, d, s) is SaveResult.Saved)
        val g = aggregate(e, s.rows.values.toList()).groups.single()
        assertEquals(1, g.sampleCount)
        assertEquals(1, g.missingCount)
        assertDecimal("0", g.mean)
        assertEquals(LabError.UNIT_MISMATCH, rejected(saveSession(draft(2, a, num("30", "s")), e, d, s)))
        assertEquals(LabError.VALUE_TYPE, rejected(saveSession(draft(3, a, mins(30)), e, d, s)))
        assertEquals(LabError.WRONG_CONDITION, rejected(saveSession(draft(4, id(99), num("30")), e, d, s)))
        assertEquals(LabError.NEGATIVE_DURATION, rejected(saveSession(draft(5, a, num("-1")), e, d, s)))
        val me = exp(); val ms = Sessions(); val md = def(spec = MetricSpec.Minutes)
        assertTrue(saveSession(draft(6, a, mins(0)), me, md, ms) is SaveResult.Saved)
        assertEquals(LabError.NEGATIVE_DURATION, rejected(saveSession(draft(7, a, mins(-1)), me, md, ms)))
        assertEquals("1.67", formatRounded(BigDecimal("1.6666"), 2))
    }

    @Test fun duplicateConflictAndStaleCorrection() {
        val e = exp(); val d = def(); val s = Sessions()
        assertTrue((saveSession(draft(0, a, num("30")), e, d, s) as SaveResult.Saved).written)
        assertFalse((saveSession(draft(0, a, num("30")), e, d, s) as SaveResult.Saved).written)
        assertEquals(1, s.rows.size)
        assertEquals(LabError.CONFLICT, rejected(saveSession(draft(0, a, num("31")), e, d, s)))
        val fix = saveSession(draft(0, a, num("31"), expected = 0), e, d, s) as SaveResult.Saved
        assertEquals(1L, fix.session.revision)
        assertEquals(LabError.STALE_REVISION, rejected(saveSession(draft(0, a, num("32"), expected = 0), e, d, s)))
        val fix2 = saveSession(draft(0, a, num("32"), expected = 1), e, d, s) as SaveResult.Saved
        assertEquals(2L, fix2.session.revision)
        assertEquals(LabError.CONFLICT, rejected(saveSession(draft(0, a, num("33")), e, d, s)))
        assertEquals(LabError.SPACE_MISMATCH, rejected(saveSession(draft(9, a, num("1"), sp = id(2)), e, d, s)))
        s.deny = true
        assertEquals(LabError.DENIED, rejected(saveSession(draft(5, a, num("1")), e, d, s)))
        assertFalse(s.rows.containsKey(id(105)))
        s.deny = false
        assertTrue(saveSession(draft(5, a, num("1")), e, d, s) is SaveResult.Saved)
    }

    @Test fun oldMetricRevisionIsNotAveraged() {
        val e1 = exp(); val d1 = def(1); val s = Sessions()
        assertTrue(saveSession(draft(0, a, num("30")), e1, d1, s) is SaveResult.Saved)
        val e2 = revisePlan(e1, def(2))!!
        assertEquals(2, e2.metricVersion)
        assertEquals(LabError.OLD_METRIC_REVISION, rejected(saveSession(draft(1, a, num("31")), e2, d1, s)))
        val d2 = def(2)
        assertTrue(saveSession(draft(1, a, num("100")), e2, d2, s) is SaveResult.Saved)
        val summary = aggregate(e2, s.rows.values.toList())
        assertEquals(setOf(1, 2), summary.groups.map { it.snapshot.version }.toSet())
        assertTrue(summary.groups.all { it.sampleCount == 1 })
        assertEquals(1, s.rows[id(100)]!!.snapshot.version)
        assertNull(summary.comparisons.first().bMinusA)
    }

    @Test fun finishRequiresIntentAndCommit() {
        val e = exp(); val f = Finishes(e)
        val note = LabNoteIntent("Session note", "Observed only")
        val links = listOf(LabLinkRef(LabLinkKind.TASK, id(600)))
        assertEquals(LabError.MISSING_LINKS,
            (finishIntent(e, id(500), 0, day, note, emptyList()) as FinishIntentResult.Rejected).error)
        assertEquals(LabError.MISSING_NOTE,
            (finishIntent(e, id(500), 0, day, LabNoteIntent("", "x"), links) as FinishIntentResult.Rejected).error)
        assertEquals(LabError.STALE_REVISION,
            (finishIntent(e, id(500), 1, day, note, links) as FinishIntentResult.Rejected).error)
        val intent = (finishIntent(e, id(500), 0, day, note, links) as FinishIntentResult.Ready).intent
        assertEquals(LabStatus.Active, f.experiments[e.id]!!.status)
        assertTrue(f.noteIds.isEmpty())
        val undo = (finishIntent(e, id(501), 0, day, note, links) as FinishIntentResult.Ready).intent
        assertTrue(f.undoIntent(undo.requestId))
        assertEquals(LabError.CANCELLED, (commitFinish(undo, f) as FinishOutcome.Rejected).error)
        assertTrue(f.noteIds.isEmpty())
        f.failNext = true
        assertEquals(LabError.FAILED, (commitFinish(intent, f) as FinishOutcome.Rejected).error)
        assertEquals(LabStatus.Active, f.experiments[e.id]!!.status)
        assertTrue(f.noteIds.isEmpty())
        val ok = commitFinish(intent, f) as FinishOutcome.Committed
        assertTrue(ok.experiment.status is LabStatus.Finished)
        assertEquals(1, f.noteIds.size)
        val retry = commitFinish(intent, f) as FinishOutcome.Committed
        assertTrue(retry.replayed)
        assertEquals(ok.noteId, retry.noteId)
        assertEquals(1, f.noteIds.size)
        assertFalse(f.undoIntent(intent.requestId))
        assertEquals(0, f.taskWrites)
        assertEquals(LabError.ALREADY_FINISHED,
            (finishIntent(ok.experiment, id(502), ok.experiment.revision, day, note, links) as FinishIntentResult.Rejected).error)
    }
}
