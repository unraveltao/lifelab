package com.unravel.lifelab.nativeapp

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.LocalDate
import java.time.temporal.ChronoUnit

// Limitation: authored from the E-162 contract without reading the /work snapshot;
// this candidate is additive, isolated, and does not reference existing adapter types.
internal object TraceInsights {
    enum class E {
        INVALID_SCOPE, INVALID_DEFINITION, INVALID_WINDOW, INVALID_RECORD,
        UNAUTHORIZED_SCOPE, SCOPE_MISMATCH, UNKNOWN_METRIC, METRIC_DEFINITION_CONFLICT,
        KIND_MISMATCH, UNIT_MISMATCH, INVALID_NUMERIC_VALUE, CONFLICTING_RECORD,
        AMBIGUOUS_ORDERING, INVALID_ALIGNMENT, INVALID_INTENT, CONFLICTING_INTENT
    }

    class X(val code: E, msg: String) : IllegalArgumentException(msg)

    data class Scope(val id: String) {
        init { if (id.isBlank()) throw X(E.INVALID_SCOPE, "scope") }
    }

    data class DateWindow(val start: LocalDate, val end: LocalDate) {
        init {
            if (end.isBefore(start)) throw X(E.INVALID_WINDOW, "order")
            if (ChronoUnit.DAYS.between(start, end) + 1L > 366L) throw X(E.INVALID_WINDOW, "size")
        }
        val dayCount: Int get() = (ChronoUnit.DAYS.between(start, end) + 1L).toInt()
        fun dates(): List<LocalDate> {
            val r = ArrayList<LocalDate>(dayCount)
            var d = start
            while (!d.isAfter(end)) { r.add(d); d = d.plusDays(1) }
            return r
        }
    }

    sealed class Unit {
        data class Plain(val code: String) : Unit() {
            init { if (code.isBlank()) throw X(E.INVALID_DEFINITION, "unit") }
        }
        data class Currency(val code: String, val minorUnitsScale: Int) : Unit() {
            init { if (code.isBlank() || minorUnitsScale < 0) throw X(E.INVALID_DEFINITION, "currency") }
        }
    }

    enum class Reducer { SUM, MEAN, LAST }
    enum class CategoricalSelection { SINGLE, LATEST_EXPLICIT }
    enum class Kind { NUMERIC, CATEGORICAL }

    sealed class Definition {
        abstract val metricId: String
        abstract val revision: Int
        abstract val kind: Kind

        data class Numeric(
            override val metricId: String,
            override val revision: Int,
            val unit: Unit,
            val reducer: Reducer,
            val precision: Int,
            val rounding: RoundingMode
        ) : Definition() {
            override val kind: Kind get() = Kind.NUMERIC
            init {
                if (metricId.isBlank() || revision < 0 || precision < 0) throw X(E.INVALID_DEFINITION, "numeric")
                if (unit is Unit.Currency && precision != 0) throw X(E.INVALID_DEFINITION, "currency precision")
            }
        }

        data class Categorical(
            override val metricId: String,
            override val revision: Int,
            val selection: CategoricalSelection
        ) : Definition() {
            override val kind: Kind get() = Kind.CATEGORICAL
            init { if (metricId.isBlank() || revision < 0) throw X(E.INVALID_DEFINITION, "categorical") }
        }
    }

    sealed class Value {
        data class Numeric(val amount: BigDecimal, val unit: Unit) : Value()
        data class Label(val label: String) : Value()
    }

    data class SourceRecord(
        val sourceId: String,
        val metricId: String,
        val day: LocalDate,
        val revision: Int,
        val provenance: String,
        val observedAt: Instant?,
        val value: Value
    ) {
        init {
            if (sourceId.isBlank() || metricId.isBlank() || provenance.isBlank() || revision < 0) {
                throw X(E.INVALID_RECORD, "record")
            }
        }
    }

    data class Snapshot(val scope: Scope, val records: List<SourceRecord>)
    enum class Access { AUTHORIZED, DENIED, MASKED }

    data class Authorization(val scope: Scope, val access: Map<String, Access>) {
        fun accessFor(id: String) = access[id] ?: Access.DENIED
    }

    class Catalog private constructor(val definitions: Map<String, Definition>) {
        fun definition(id: String) = definitions[id] ?: throw X(E.UNKNOWN_METRIC, "metric")
        companion object {
            fun of(defs: List<Definition>): Catalog {
                val m = LinkedHashMap<String, Definition>()
                for (d in defs) {
                    val e = m[d.metricId]
                    if (e == null) m[d.metricId] = d else if (e != d) throw X(E.METRIC_DEFINITION_CONFLICT, "metric")
                }
                return Catalog(m.toMap())
            }
        }
    }

    data class NumericPoint(val date: LocalDate, val value: BigDecimal, val sourceIds: List<String>)
    data class CategoricalPoint(val date: LocalDate, val label: String, val sourceIds: List<String>)

    sealed interface Projection {
        val scope: Scope
        val metricId: String
        val definition: Definition
        val window: DateWindow
        val dates: List<LocalDate>
    }

    data class NumericProjection(
        override val scope: Scope,
        override val metricId: String,
        override val definition: Definition.Numeric,
        override val window: DateWindow,
        override val dates: List<LocalDate>,
        val points: List<NumericPoint?>
    ) : Projection {
        init { if (dates != window.dates() || points.size != dates.size) throw X(E.INVALID_ALIGNMENT, "projection") }
        val values: List<BigDecimal?> get() = points.map { it?.value }
        fun pointOn(d: LocalDate): NumericPoint? { val i = dates.indexOf(d); return if (i >= 0) points[i] else null }
    }

    data class CategoricalProjection(
        override val scope: Scope,
        override val metricId: String,
        override val definition: Definition.Categorical,
        override val window: DateWindow,
        override val dates: List<LocalDate>,
        val points: List<CategoricalPoint?>
    ) : Projection {
        init { if (dates != window.dates() || points.size != dates.size) throw X(E.INVALID_ALIGNMENT, "projection") }
        val labels: List<String?> get() = points.map { it?.label }
        fun pointOn(d: LocalDate): CategoricalPoint? { val i = dates.indexOf(d); return if (i >= 0) points[i] else null }
    }

    sealed interface DayObservation {
        data class Numeric(val point: NumericPoint) : DayObservation
        data class Categorical(val point: CategoricalPoint) : DayObservation
    }

    data class AlignedDay(val date: LocalDate, val first: DayObservation?, val second: DayObservation?) {
        val isMatched get() = first != null && second != null
        val firstNumeric get() = (first as? DayObservation.Numeric)?.point
        val secondNumeric get() = (second as? DayObservation.Numeric)?.point
        val firstCategorical get() = (first as? DayObservation.Categorical)?.point
        val secondCategorical get() = (second as? DayObservation.Categorical)?.point
    }

    data class NumericPair(
        val date: LocalDate,
        val first: BigDecimal,
        val second: BigDecimal,
        val firstSourceIds: List<String>,
        val secondSourceIds: List<String>
    )

    data class Alignment(
        val scope: Scope,
        val window: DateWindow,
        val dates: List<LocalDate>,
        val all: List<AlignedDay>,
        val matched: List<AlignedDay>,
        val missing: List<AlignedDay>,
        val numericPairs: List<NumericPair>
    ) {
        val matchedCount get() = matched.size
        val incompleteCount get() = missing.size
    }

    private data class Id(
        val scope: Scope,
        val sourceId: String,
        val metricId: String,
        val day: LocalDate,
        val revision: Int,
        val provenance: String
    )
    private data class Entry(val record: SourceRecord, val amount: BigDecimal)

    private fun authorized(scope: Scope, auth: Authorization, snaps: List<Snapshot>): List<SourceRecord> {
        if (auth.scope != scope) throw X(E.UNAUTHORIZED_SCOPE, "auth")
        val r = ArrayList<SourceRecord>()
        for (s in snaps) {
            if (s.scope != scope) throw X(E.SCOPE_MISMATCH, "snap")
            for (rec in s.records) if (auth.accessFor(rec.sourceId) == Access.AUTHORIZED) r.add(rec)
        }
        return r
    }

    private fun canonical(scope: Scope, records: List<SourceRecord>): List<SourceRecord> {
        val m = LinkedHashMap<Id, SourceRecord>()
        for (r in records) {
            val id = Id(scope, r.sourceId, r.metricId, r.day, r.revision, r.provenance)
            val e = m[id]
            if (e == null) m[id] = r else if (!samePayload(e, r)) throw X(E.CONFLICTING_RECORD, "conflict")
        }
        return m.values.toList()
    }

    private fun samePayload(a: SourceRecord, b: SourceRecord): Boolean {
        if (a.observedAt != b.observedAt) return false
        val x = a.value
        val y = b.value
        return when {
            x is Value.Numeric && y is Value.Numeric -> x.unit == y.unit && x.amount.compareTo(y.amount) == 0
            x is Value.Label && y is Value.Label -> x.label == y.label
            else -> false
        }
    }

    fun projectNumeric(
        scope: Scope,
        auth: Authorization,
        snaps: List<Snapshot>,
        catalog: Catalog,
        metricId: String,
        window: DateWindow
    ): NumericProjection {
        val def = catalog.definition(metricId) as? Definition.Numeric ?: throw X(E.KIND_MISMATCH, "kind")
        val data = canonical(scope, authorized(scope, auth, snaps))
            .filter { it.metricId == metricId && !it.day.isBefore(window.start) && !it.day.isAfter(window.end) }
            .groupBy { it.day }
        val dates = window.dates()
        return NumericProjection(scope, metricId, def, window, dates, dates.map { d ->
            val rs = data[d].orEmpty()
            if (rs.isEmpty()) null else aggNumeric(def, d, rs)
        })
    }

    private fun aggNumeric(def: Definition.Numeric, date: LocalDate, records: List<SourceRecord>): NumericPoint {
        val ids = records.map { it.sourceId }.distinct().sorted()
        val entries = records.map { r ->
            val v = r.value as? Value.Numeric ?: throw X(E.KIND_MISMATCH, "value")
            if (v.unit != def.unit) throw X(E.UNIT_MISMATCH, "unit")
            val sc = v.amount.stripTrailingZeros().scale()
            if (def.unit is Unit.Currency && sc > 0) throw X(E.INVALID_NUMERIC_VALUE, "minor")
            if (def.unit is Unit.Plain && sc > def.precision) throw X(E.INVALID_NUMERIC_VALUE, "precision")
            Entry(r, v.amount)
        }
        val raw = when (def.reducer) {
            Reducer.SUM -> entries.fold(BigDecimal.ZERO) { t, e -> t.add(e.amount) }
            Reducer.MEAN -> entries.fold(BigDecimal.ZERO) { t, e -> t.add(e.amount) }
                .divide(BigDecimal.valueOf(entries.size.toLong()), def.precision, def.rounding)
            Reducer.LAST -> {
                for (e in entries) if (e.record.observedAt == null) throw X(E.AMBIGUOUS_ORDERING, "last")
                val latest = entries.maxOf { it.record.observedAt!! }
                val last = entries.filter { it.record.observedAt == latest }
                val a = last.first().amount
                if (last.any { it.amount.compareTo(a) != 0 }) throw X(E.AMBIGUOUS_ORDERING, "tie")
                a
            }
        }
        return NumericPoint(date, raw.setScale(def.precision, def.rounding), ids)
    }

    fun projectCategorical(
        scope: Scope,
        auth: Authorization,
        snaps: List<Snapshot>,
        catalog: Catalog,
        metricId: String,
        window: DateWindow
    ): CategoricalProjection {
        val def = catalog.definition(metricId) as? Definition.Categorical ?: throw X(E.KIND_MISMATCH, "kind")
        val data = canonical(scope, authorized(scope, auth, snaps))
            .filter { it.metricId == metricId && !it.day.isBefore(window.start) && !it.day.isAfter(window.end) }
            .groupBy { it.day }
        val dates = window.dates()
        return CategoricalProjection(scope, metricId, def, window, dates, dates.map { d ->
            val rs = data[d].orEmpty()
            if (rs.isEmpty()) null else aggCategorical(def, d, rs)
        })
    }

    private fun aggCategorical(def: Definition.Categorical, date: LocalDate, records: List<SourceRecord>): CategoricalPoint {
        val ids = records.map { it.sourceId }.distinct().sorted()
        val labels = records.map {
            val v = it.value as? Value.Label ?: throw X(E.KIND_MISMATCH, "value")
            v.label
        }
        val distinct = labels.distinct()
        val selected = when (def.selection) {
            CategoricalSelection.SINGLE -> {
                if (distinct.size > 1) throw X(E.AMBIGUOUS_ORDERING, "single")
                distinct.single()
            }
            CategoricalSelection.LATEST_EXPLICIT -> {
                if (distinct.size == 1) distinct.single()
                else {
                    for (r in records) if (r.observedAt == null) throw X(E.AMBIGUOUS_ORDERING, "order")
                    val latest = records.maxOf { it.observedAt!! }
                    val ll = records.filter { it.observedAt == latest }
                        .map { (it.value as Value.Label).label }.distinct()
                    if (ll.size > 1) throw X(E.AMBIGUOUS_ORDERING, "tie")
                    ll.single()
                }
            }
        }
        return CategoricalPoint(date, selected, ids)
    }

    fun align(first: Projection, second: Projection): Alignment {
        if (first.scope != second.scope || first.window != second.window || first.metricId == second.metricId) {
            throw X(E.INVALID_ALIGNMENT, "align")
        }
        val dates = first.window.dates()
        val all = dates.map { d -> AlignedDay(d, obs(first, d), obs(second, d)) }
        val matched = all.filter { it.isMatched }
        val missing = all.filter { !it.isMatched }
        val pairs = if (first is NumericProjection && second is NumericProjection) {
            matched.mapNotNull { day ->
                val a = day.firstNumeric
                val b = day.secondNumeric
                if (a != null && b != null) NumericPair(day.date, a.value, b.value, a.sourceIds, b.sourceIds) else null
            }
        } else emptyList()
        return Alignment(first.scope, first.window, dates, all, matched, missing, pairs)
    }

    private fun obs(p: Projection, d: LocalDate): DayObservation? = when (p) {
        is NumericProjection -> p.pointOn(d)?.let { DayObservation.Numeric(it) }
        is CategoricalProjection -> p.pointOn(d)?.let { DayObservation.Categorical(it) }
    }

    fun previousWeekWindow(w: DateWindow) =
        DateWindow(w.start.minusDays(w.dayCount.toLong()), w.start.minusDays(1))

    data class SourceLink(val metricId: String, val sourceId: String) {
        init { if (metricId.isBlank() || sourceId.isBlank()) throw X(E.INVALID_INTENT, "link") }
    }

    data class NoteIntent(
        val idempotencyRequestId: String,
        val scope: Scope,
        val window: DateWindow,
        val metrics: List<Definition>,
        val sourceLinks: List<SourceLink>
    ) {
        init {
            if (idempotencyRequestId.isBlank()) throw X(E.INVALID_INTENT, "id")
            val ids = metrics.map { it.metricId }
            if (ids.size != ids.distinct().size) throw X(E.INVALID_INTENT, "dup")
            val set = ids.toSet()
            if (sourceLinks.any { it.metricId !in set }) throw X(E.INVALID_INTENT, "link")
        }
    }

    data class NoteIntentAdapterContract(
        val transactionRequired: Boolean,
        val uniquenessOwner: String,
        val performsWrites: Boolean
    )

    val noteIntentAdapterContract = NoteIntentAdapterContract(true, "existing note/link store", false)

    fun buildNoteIntent(
        id: String,
        scope: Scope,
        window: DateWindow,
        metrics: List<Definition>,
        links: List<SourceLink>
    ): NoteIntent {
        if (id.isBlank()) throw X(E.INVALID_INTENT, "id")
        val cm = canonicalDefs(metrics)
        val ids = cm.map { it.metricId }.toSet()
        if (links.any { it.metricId !in ids }) throw X(E.INVALID_INTENT, "link")
        return NoteIntent(id, scope, window, cm, links.distinct().sortedWith(compareBy<SourceLink>({ it.metricId }, { it.sourceId })))
    }

    fun noteIntentFromProjections(id: String, projections: List<Projection>): NoteIntent {
        if (projections.isEmpty()) throw X(E.INVALID_INTENT, "empty")
        val scope = projections.first().scope
        val window = projections.first().window
        for (p in projections) if (p.scope != scope || p.window != window) throw X(E.INVALID_INTENT, "mismatch")
        val metrics = projections.map { it.definition }
        val links = projections.flatMap { p -> permitted(p).map { SourceLink(p.metricId, it) } }
        return buildNoteIntent(id, scope, window, metrics, links)
    }

    fun reconcileNoteIntent(existing: Map<String, NoteIntent>, candidate: NoteIntent): NoteIntent {
        val e = existing[candidate.idempotencyRequestId]
        if (e == null) return candidate
        if (e == candidate) return e
        throw X(E.CONFLICTING_INTENT, "conflict")
    }

    private fun canonicalDefs(defs: List<Definition>): List<Definition> {
        val m = LinkedHashMap<String, Definition>()
        for (d in defs) {
            val e = m[d.metricId]
            if (e == null) m[d.metricId] = d else if (e != d) throw X(E.METRIC_DEFINITION_CONFLICT, "metric")
        }
        return m.values.sortedWith(compareBy<Definition>({ it.metricId }, { it.revision }))
    }

    private fun permitted(p: Projection): List<String> = when (p) {
        is NumericProjection -> p.points.filterNotNull().flatMap { it.sourceIds }.distinct().sorted()
        is CategoricalProjection -> p.points.filterNotNull().flatMap { it.sourceIds }.distinct().sorted()
    }
}
