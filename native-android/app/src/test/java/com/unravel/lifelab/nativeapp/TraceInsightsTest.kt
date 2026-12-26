package com.unravel.lifelab.nativeapp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.LocalDate

// Verification note: these tests were authored but not executed in this authoring environment.
class TraceInsightsTest {
    private val scope = TraceInsights.Scope("s1")
    private val other = TraceInsights.Scope("s2")
    private val h = TraceInsights.Unit.Plain("hours")
    private val m = TraceInsights.Unit.Plain("minutes")
    private val sleep = TraceInsights.Definition.Numeric("sleep", 1, h, TraceInsights.Reducer.SUM, 1, RoundingMode.HALF_UP)
    private val focus = TraceInsights.Definition.Numeric("focus", 1, m, TraceInsights.Reducer.SUM, 0, RoundingMode.HALF_UP)
    private val mood = TraceInsights.Definition.Categorical("mood", 1, TraceInsights.CategoricalSelection.LATEST_EXPLICIT)
    private val window = TraceInsights.DateWindow(d(20), d(26))

    private fun d(n: Int) = LocalDate.of(2026, 12, n)

    private fun rec(
        id: String, metric: String, day: Int, amt: String,
        unit: TraceInsights.Unit = h, rev: Int = 1, prov: String = "p", at: Instant? = null
    ) = TraceInsights.SourceRecord(id, metric, d(day), rev, prov, at, TraceInsights.Value.Numeric(BigDecimal(amt), unit))

    private fun lab(id: String, day: Int, label: String, at: Instant? = null) =
        TraceInsights.SourceRecord(id, "mood", d(day), 1, "p", at, TraceInsights.Value.Label(label))

    private fun auth(records: List<TraceInsights.SourceRecord>) =
        TraceInsights.Authorization(scope, records.map { it.sourceId }.distinct().associateWith { TraceInsights.Access.AUTHORIZED })

    private fun auth(vararg ids: String) =
        TraceInsights.Authorization(scope, ids.toList().associateWith { TraceInsights.Access.AUTHORIZED })

    private fun authMix(vararg p: Pair<String, TraceInsights.Access>) =
        TraceInsights.Authorization(scope, p.toMap())

    private fun pn(
        metric: String, records: List<TraceInsights.SourceRecord>,
        range: TraceInsights.DateWindow = window,
        defs: List<TraceInsights.Definition> = listOf(sleep, focus),
        a: TraceInsights.Authorization = auth(records)
    ) = TraceInsights.projectNumeric(scope, a, listOf(TraceInsights.Snapshot(scope, records)), TraceInsights.Catalog.of(defs), metric, range)

    private fun pc(
        records: List<TraceInsights.SourceRecord>,
        range: TraceInsights.DateWindow = window,
        defs: List<TraceInsights.Definition> = listOf(mood),
        a: TraceInsights.Authorization = auth(records)
    ) = TraceInsights.projectCategorical(scope, a, listOf(TraceInsights.Snapshot(scope, records)), TraceInsights.Catalog.of(defs), "mood", range)

    private fun err(e: TraceInsights.E, block: () -> Unit) {
        try {
            block()
            throw AssertionError("expected $e")
        } catch (x: TraceInsights.X) {
            assertEquals(e, x.code)
        }
    }

    private fun dec(expected: String, actual: BigDecimal?) {
        if (actual == null) throw AssertionError("null")
        assertEquals(0, BigDecimal(expected).compareTo(actual))
    }

    private fun example() = listOf(
        rec("s20", "sleep", 20, "7"), rec("s21", "sleep", 21, "8"), rec("s22", "sleep", 22, "7.2"),
        rec("s24", "sleep", 24, "7.6"), rec("s25", "sleep", 25, "6.5"), rec("s26", "sleep", 26, "7.8"),
        rec("f20", "focus", 20, "30", m), rec("f21", "focus", 21, "40", m), rec("f23", "focus", 23, "29", m),
        rec("f24", "focus", 24, "40", m), rec("f26", "focus", 26, "42", m)
    )

    @Test fun sevenDateExample() {
        val r = example(); val a = auth(r)
        val s = pn("sleep", r, a = a); val f = pn("focus", r, a = a)
        assertEquals(window.dates(), s.dates); assertEquals(s.dates, f.dates)
        dec("7.0", s.points[0]?.value); dec("8.0", s.points[1]?.value); dec("7.2", s.points[2]?.value)
        assertNull(s.points[3]); dec("7.6", s.points[4]?.value); dec("6.5", s.points[5]?.value); dec("7.8", s.points[6]?.value)
        dec("30", f.points[0]?.value); dec("40", f.points[1]?.value); assertNull(f.points[2])
        dec("29", f.points[3]?.value); dec("40", f.points[4]?.value); assertNull(f.points[5]); dec("42", f.points[6]?.value)
        val al = TraceInsights.align(s, f)
        assertEquals(7, al.all.size); assertEquals(4, al.matched.size); assertEquals(3, al.missing.size); assertEquals(4, al.numericPairs.size)
        assertEquals(listOf(d(20), d(21), d(24), d(26)), al.matched.map { it.date })
        assertEquals(listOf(d(22), d(23), d(25)), al.missing.map { it.date })
        assertEquals(window.dates(), al.all.map { it.date })
    }

    @Test fun knownZeroAndNoObservations() {
        val range = TraceInsights.DateWindow(d(20), d(21))
        val p = pn("focus", listOf(rec("z", "focus", 20, "0", m)), range)
        val pt = p.points[0] ?: throw AssertionError()
        dec("0", pt.value); assertEquals(0, pt.value.scale()); assertNull(p.points[1])
        val s = pn("sleep", emptyList(), a = auth()); val f = pn("focus", emptyList(), a = auth())
        assertTrue(s.points.all { it == null })
        val al = TraceInsights.align(s, f)
        assertEquals(0, al.matched.size); assertEquals(7, al.missing.size); assertTrue(al.numericPairs.isEmpty())
    }

    @Test fun cnyAndIncompatibleUnits() {
        val cny = TraceInsights.Unit.Currency("CNY", 2); val usd = TraceInsights.Unit.Currency("USD", 2)
        val def = TraceInsights.Definition.Numeric("spend", 1, cny, TraceInsights.Reducer.SUM, 0, RoundingMode.HALF_UP)
        val p = pn("spend", listOf(rec("a", "spend", 20, "1001", cny), rec("b", "spend", 20, "2002", cny)), defs = listOf(def))
        dec("3003", p.points[0]?.value); assertEquals(0, p.points[0]!!.value.scale())
        err(TraceInsights.E.UNIT_MISMATCH) { pn("spend", listOf(rec("c", "spend", 20, "1001", usd)), defs = listOf(def)) }
        err(TraceInsights.E.UNIT_MISMATCH) { pn("sleep", listOf(rec("d", "sleep", 20, "7", m))) }
        val usdDef = TraceInsights.Definition.Numeric("spend", 1, usd, TraceInsights.Reducer.SUM, 0, RoundingMode.HALF_UP)
        err(TraceInsights.E.METRIC_DEFINITION_CONFLICT) { TraceInsights.Catalog.of(listOf(def, usdDef)) }
        err(TraceInsights.E.INVALID_NUMERIC_VALUE) { pn("spend", listOf(rec("e", "spend", 20, "10.10", cny)), defs = listOf(def)) }
    }

    @Test fun conflictAndDuplicate() {
        err(TraceInsights.E.CONFLICTING_RECORD) { pn("sleep", listOf(rec("same", "sleep", 20, "7"), rec("same", "sleep", 20, "8"))) }
        err(TraceInsights.E.METRIC_DEFINITION_CONFLICT) { TraceInsights.Catalog.of(listOf(sleep, sleep.copy(revision = 2))) }
        val dup = rec("dup", "sleep", 20, "7")
        val proj = TraceInsights.projectNumeric(scope, auth("dup"), listOf(TraceInsights.Snapshot(scope, listOf(dup, dup)), TraceInsights.Snapshot(scope, listOf(dup))), TraceInsights.Catalog.of(listOf(sleep)), "sleep", window)
        dec("7.0", proj.points[0]?.value); assertEquals(listOf("dup"), proj.points[0]?.sourceIds)
    }

    @Test fun deniedAndMasked() {
        val ok = rec("ok", "sleep", 20, "7"); val denied = rec("denied-secret", "sleep", 21, "99"); val masked = rec("masked-secret", "sleep", 22, "88")
        val a = authMix("ok" to TraceInsights.Access.AUTHORIZED, "denied-secret" to TraceInsights.Access.DENIED, "masked-secret" to TraceInsights.Access.MASKED)
        val p = pn("sleep", listOf(ok, denied, masked), a = a)
        dec("7.0", p.points[0]?.value); assertNull(p.points[1]); assertNull(p.points[2])
        assertFalse(p.toString().contains("denied-secret")); assertFalse(p.toString().contains("masked-secret"))
        assertFalse(p.toString().contains("99")); assertFalse(p.toString().contains("88"))
        val mp = pc(listOf(lab("masked-mood", 20, "secret-label")), a = authMix("masked-mood" to TraceInsights.Access.MASKED))
        assertNull(mp.points[0]); assertFalse(mp.toString().contains("secret-label"))
    }

    @Test fun windowBoundary() {
        val full = TraceInsights.DateWindow(LocalDate.of(2026, 1, 1), LocalDate.of(2027, 1, 1))
        assertEquals(366, full.dayCount)
        err(TraceInsights.E.INVALID_WINDOW) { TraceInsights.DateWindow(LocalDate.of(2026, 1, 1), LocalDate.of(2027, 1, 2)) }
        err(TraceInsights.E.INVALID_WINDOW) { TraceInsights.DateWindow(d(21), d(20)) }
        val small = TraceInsights.DateWindow(d(20), d(21))
        val r = listOf(rec("before", "sleep", 19, "1"), rec("start", "sleep", 20, "7"), rec("end", "sleep", 21, "8"), rec("after", "sleep", 22, "9"))
        val p = pn("sleep", r, small)
        assertEquals(listOf(d(20), d(21)), p.dates); dec("7.0", p.points[0]?.value); dec("8.0", p.points[1]?.value)
    }

    @Test fun latestLabel() {
        val early = lab("e", 20, "calm", Instant.parse("2026-12-20T08:00:00Z"))
        val late = lab("l", 20, "tired", Instant.parse("2026-12-20T20:00:00Z"))
        val p = pc(listOf(late, early))
        assertEquals("tired", p.points[0]?.label); assertEquals(listOf("e", "l"), p.points[0]?.sourceIds); assertNull(p.points[1])
        err(TraceInsights.E.AMBIGUOUS_ORDERING) { pc(listOf(lab("a", 20, "calm"), lab("b", 20, "tired"))) }
        val t = Instant.parse("2026-12-20T12:00:00Z")
        err(TraceInsights.E.AMBIGUOUS_ORDERING) { pc(listOf(lab("a", 20, "calm", t), lab("b", 20, "tired", t))) }
        val gap = pc(listOf(lab("g", 20, "calm", Instant.parse("2026-12-20T08:00:00Z"))), TraceInsights.DateWindow(d(20), d(22)))
        assertEquals("calm", gap.points[0]?.label); assertNull(gap.points[1]); assertNull(gap.points[2])
    }

    @Test fun moodAlignAndUpdateRemove() {
        val range = TraceInsights.DateWindow(d(20), d(21))
        val mo = pc(listOf(lab("m", 20, "calm", Instant.parse("2026-12-20T08:00:00Z"))), range)
        val sl = pn("sleep", listOf(rec("s", "sleep", 20, "7")), range)
        val al = TraceInsights.align(mo, sl)
        assertEquals(1, al.matched.size); assertEquals("calm", al.matched.single().firstCategorical?.label)
        dec("7.0", al.matched.single().secondNumeric?.value); assertTrue(al.numericPairs.isEmpty())
        assertTrue(TraceInsights.align(sl, mo).numericPairs.isEmpty())
        val p1 = pn("sleep", listOf(rec("s", "sleep", 20, "7", h, 1, "p1")))
        dec("7.0", p1.points[0]?.value)
        val p2 = pn("sleep", listOf(rec("s", "sleep", 20, "8.5", h, 2, "p2")))
        dec("8.5", p2.points[0]?.value); dec("7.0", p1.points[0]?.value)
        val p3 = pn("sleep", emptyList(), a = auth())
        assertNull(p3.points[0]); dec("8.5", p2.points[0]?.value)
    }

    @Test fun previousWeekAndReducers() {
        val prev = TraceInsights.previousWeekWindow(window)
        assertEquals(d(13), prev.start); assertEquals(d(19), prev.end)
        val r = example(); val a = auth(r)
        val cur = pn("sleep", r, a = a); val old = pn("sleep", r, prev, a = a)
        assertTrue(old.points.all { it == null }); dec("7.0", cur.pointOn(d(20))?.value)
        val oldF = pn("focus", emptyList(), prev, a = auth())
        val al = TraceInsights.align(old, oldF)
        assertEquals(0, al.matched.size); assertEquals(7, al.missing.size); assertTrue(al.numericPairs.isEmpty())
        val u = TraceInsights.Unit.Plain("units")
        val mean = TraceInsights.Definition.Numeric("mean", 1, u, TraceInsights.Reducer.MEAN, 0, RoundingMode.HALF_EVEN)
        dec("2", pn("mean", listOf(rec("a", "mean", 20, "2", u), rec("b", "mean", 20, "3", u)), defs = listOf(mean)).points[0]?.value)
        val last = TraceInsights.Definition.Numeric("last", 1, h, TraceInsights.Reducer.LAST, 1, RoundingMode.HALF_UP)
        val lp = pn("last", listOf(rec("a", "last", 20, "7", h, 1, "p", Instant.parse("2026-12-20T08:00:00Z")), rec("b", "last", 20, "8", h, 1, "p", Instant.parse("2026-12-20T09:00:00Z"))), defs = listOf(last))
        dec("8.0", lp.points[0]?.value)
        err(TraceInsights.E.AMBIGUOUS_ORDERING) { pn("last", listOf(rec("c", "last", 20, "8", h)), defs = listOf(last)) }
    }

    @Test fun saveReflection() {
        val r = example(); val a = auth(r)
        val s = pn("sleep", r, a = a); val f = pn("focus", r, a = a)
        val i = TraceInsights.noteIntentFromProjections("req", listOf(s, f))
        val j = TraceInsights.noteIntentFromProjections("req", listOf(f, s))
        assertEquals(i, j); assertEquals(listOf("focus", "sleep"), i.metrics.map { it.metricId })
        assertEquals(i.sourceLinks, i.sourceLinks.distinct().sortedWith(compareBy<TraceInsights.SourceLink>({ it.metricId }, { it.sourceId })))
        val existing = mapOf("req" to i)
        assertSame(i, TraceInsights.reconcileNoteIntent(existing, i))
        val conflict = TraceInsights.noteIntentFromProjections("req", listOf(s))
        err(TraceInsights.E.CONFLICTING_INTENT) { TraceInsights.reconcileNoteIntent(existing, conflict) }
        assertEquals(1, existing.size)
        assertTrue(TraceInsights.noteIntentAdapterContract.transactionRequired)
        assertEquals("existing note/link store", TraceInsights.noteIntentAdapterContract.uniquenessOwner)
        assertFalse(TraceInsights.noteIntentAdapterContract.performsWrites)
        val ok = rec("ok-link", "sleep", 20, "7"); val denied = rec("denied-link", "sleep", 21, "99")
        val am = authMix("ok-link" to TraceInsights.Access.AUTHORIZED, "denied-link" to TraceInsights.Access.DENIED)
        val pi = pn("sleep", listOf(ok, denied), a = am)
        val ii = TraceInsights.noteIntentFromProjections("req2", listOf(pi))
        assertEquals(listOf(TraceInsights.SourceLink("sleep", "ok-link")), ii.sourceLinks)
    }

    @Test fun scopeAndValidation() {
        val r = rec("s", "sleep", 20, "7")
        val wa = TraceInsights.Authorization(other, mapOf("s" to TraceInsights.Access.AUTHORIZED))
        err(TraceInsights.E.UNAUTHORIZED_SCOPE) { TraceInsights.projectNumeric(scope, wa, listOf(TraceInsights.Snapshot(scope, listOf(r))), TraceInsights.Catalog.of(listOf(sleep)), "sleep", window) }
        err(TraceInsights.E.SCOPE_MISMATCH) { TraceInsights.projectNumeric(scope, auth("s"), listOf(TraceInsights.Snapshot(other, listOf(r))), TraceInsights.Catalog.of(listOf(sleep)), "sleep", window) }
        err(TraceInsights.E.METRIC_DEFINITION_CONFLICT) { TraceInsights.buildNoteIntent("x", scope, window, listOf(sleep, sleep.copy(revision = 2)), emptyList()) }
        err(TraceInsights.E.INVALID_INTENT) { TraceInsights.buildNoteIntent("x", scope, window, listOf(sleep), listOf(TraceInsights.SourceLink("focus", "f"))) }
        val s1 = pn("sleep", listOf(rec("a", "sleep", 20, "7")), a = auth("a"))
        val s2 = pn("sleep", listOf(rec("a", "sleep", 20, "7")), a = auth("a"))
        err(TraceInsights.E.INVALID_ALIGNMENT) { TraceInsights.align(s1, s2) }
    }
}
