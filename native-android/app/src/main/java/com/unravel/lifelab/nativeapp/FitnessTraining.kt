package com.unravel.lifelab.nativeapp

import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.util.Collections
import java.util.UUID

internal object FitnessTraining {
    enum class Dimension { LOAD, DISTANCE, DURATION, REPETITIONS }
    enum class Unit(val symbol: String, val dimension: Dimension, val factor: BigDecimal) {
        KG("kg", Dimension.LOAD, BigDecimal.ONE),
        LB("lb", Dimension.LOAD, BigDecimal("0.45359237")),
        M("m", Dimension.DISTANCE, BigDecimal.ONE),
        KM("km", Dimension.DISTANCE, BigDecimal("1000")),
        MI("mi", Dimension.DISTANCE, BigDecimal("1609.344")),
        S("s", Dimension.DURATION, BigDecimal.ONE),
        MIN("min", Dimension.DURATION, BigDecimal("60")),
        REPS("reps", Dimension.REPETITIONS, BigDecimal.ONE),
    }

    data class Field(val metric: MetricDefinition, val unit: Unit? = null) {
        init {
            if (unit != null) {
                val numeric = metric.spec == MetricSpec.Numeric(unit.symbol)
                val minutes = unit == Unit.MIN && metric.spec == MetricSpec.Minutes
                require(numeric || minutes) { "Metric has an incompatible unit or type" }
            }
        }

        internal fun canonical(value: MetricValue): BigDecimal? {
            val unit = unit ?: return null
            val number = when (value) {
                is MetricValue.Numeric -> value.number
                is MetricValue.Minutes -> BigDecimal.valueOf(value.count)
                else -> error("Unsupported physical metric")
            }
            require(number.signum() >= 0) { "Negative measurement" }
            require(unit != Unit.REPS || number.stripTrailingZeros().scale() <= 0) { "Fractional repetitions" }
            return number.multiply(unit.factor)
        }
    }
    data class ExerciseKey(val spaceId: UUID, val id: UUID, val revision: Int)
    class ExerciseRevision(val key: ExerciseKey, val name: String, val category: String?, fields: List<Field>) {
        val fields: List<Field> = immutable(fields)
        private val byId = this.fields.associateBy { it.metric.id }

        init {
            require(key.revision > 0 && name.isNotBlank() && (category == null || category.isNotBlank()))
            require(byId.size == this.fields.size) { "Duplicate exercise field" }
            require(this.fields.all { it.metric.spaceId == key.spaceId }) { "Field is in another space" }
        }

        /** Use the latest exercise snapshot to validate the revision shown for an explicit commit. */
        fun validateForCommit(reviewed: ExerciseRevision) {
            require(sameInterpretation(reviewed)) { "Exercise revision changed" }
            require(fields.none { it.metric.archived }) { "Exercise references an archived field" }
        }

        internal fun sameInterpretation(other: ExerciseRevision): Boolean =
            key == other.key && fields.map(::meaning) == other.fields.map(::meaning)

        internal fun validate(values: List<MetricObservation>) {
            require(values.distinctBy { it.definition.id }.size == values.size) { "Duplicate set field" }
            for (value in values) {
                val field = requireNotNull(byId[value.definition.id]) { "Unknown exercise field" }
                field.metric.validateForCommit(value)
                field.canonical(value.value)
            }
        }

        internal fun field(id: UUID): Field? = byId[id]
    }

    data class PlanKey(val spaceId: UUID, val id: UUID, val revision: Int)
    class Plan(val key: PlanKey, val title: String, exerciseIds: List<UUID>) {
        val exerciseIds: List<UUID> = immutable(exerciseIds)

        init { require(key.revision > 0 && title.isNotBlank()) }
    }

    data class SetEntry(val id: UUID, val checked: Boolean, val values: List<MetricObservation> = emptyList())
    data class ExerciseLog(val id: UUID, val definition: ExerciseRevision, val sets: List<SetEntry> = emptyList())
    enum class Lifecycle { ACTIVE, ARCHIVED, TRASHED }

    @ConsistentCopyVisibility
    data class Session private constructor(
        val id: UUID,
        val spaceId: UUID,
        val title: String,
        val observedOn: LocalDate?,
        val durationMinutes: Long?,
        val source: String,
        val plan: PlanKey?,
        val exercises: List<ExerciseLog>,
        val completedAt: Instant?,
        val lifecycle: Lifecycle,
    ) {
        /** The editor supplies an ordered draft snapshot. Session completion is a separate action. */
        fun withExercises(exercises: List<ExerciseLog>): Session {
            require(completedAt == null && lifecycle == Lifecycle.ACTIVE) { "Session is not an editable draft" }
            val snapshot = immutable(exercises.map { log ->
                require(log.definition.key.spaceId == spaceId) { "Exercise is in another space" }
                log.copy(sets = immutable(log.sets.map { set ->
                    val values = immutable(set.values)
                    log.definition.validate(values)
                    set.copy(values = values)
                }))
            })
            val changed = copy(exercises = snapshot)
            val ids = changed.nestedIds()
            require(ids.size == ids.toSet().size) { "Repeated exercise, set or observation ID" }
            return changed
        }

        fun complete(at: Instant): Session {
            require(lifecycle == Lifecycle.ACTIVE) { "Session unavailable" }
            require(completedAt == null || completedAt == at) { "Session already completed" }
            return if (completedAt == at) this else copy(completedAt = at)
        }

        fun withLifecycle(lifecycle: Lifecycle): Session = copy(lifecycle = lifecycle)

        internal fun nestedIds(): List<UUID> = exercises.flatMap { log ->
            listOf(log.id) + log.sets.flatMap { set -> listOf(set.id) + set.values.map { it.id } }
        }

        internal fun sameSnapshot(other: Session): Boolean =
            this === other || copy(exercises = emptyList()) == other.copy(exercises = emptyList()) &&
                exercises.map(::logIdentity) == other.exercises.map(::logIdentity)

        companion object {
            fun draft(id: UUID, spaceId: UUID, title: String, observedOn: LocalDate?, durationMinutes: Long?,
                      source: String, plan: PlanKey? = null): Session {
                require(title.isNotBlank() && source.isNotBlank()) { "Missing title or source" }
                require(durationMinutes == null || durationMinutes >= 0) { "Negative session duration" }
                require(plan == null || plan.spaceId == spaceId && plan.revision > 0 && plan.id != id) {
                    "Invalid plan reference"
                }
                return Session(id, spaceId, title, observedOn, durationMinutes, source, plan,
                    emptyList(), null, Lifecycle.ACTIVE)
            }

            fun start(plan: Plan, sessionId: UUID, on: LocalDate?, source: String): Session =
                draft(sessionId, plan.key.spaceId, plan.title, on, null, source, plan.key)
        }
    }

    data class Window(val start: LocalDate, val endExclusive: LocalDate) {
        init { require(start < endExclusive) { "Invalid date window" } }
        operator fun contains(date: LocalDate) = date >= start && date < endExclusive
    }
    data class Summary(val sessions: Int, val recordedMinutes: Long?, val unknownDurationCount: Int)
    data class Peak(val sessionId: UUID, val exerciseLogId: UUID, val setId: UUID, val observation: MetricObservation,
                    val observedOn: LocalDate, val canonical: BigDecimal)

    fun summary(sessions: Iterable<Session>, spaceId: UUID, window: Window? = null): Summary {
        var count = 0
        var knownTotal: Long? = null
        var unknown = 0
        for (session in completed(sessions, spaceId)) {
            if (window != null && (session.observedOn == null || session.observedOn !in window)) continue
            count++
            val minutes = session.durationMinutes
            if (minutes == null) unknown++ else knownTotal = Math.addExact(knownTotal ?: 0, minutes)
        }
        return Summary(count, knownTotal, unknown)
    }

    /** Dimensions use kg, m, s and repetitions as their exact canonical units. */
    fun progress(sessions: Iterable<Session>, spaceId: UUID, exerciseId: UUID, metricId: UUID,
                 dimension: Dimension, window: Window? = null): List<Peak> {
        val peaks = completed(sessions, spaceId).mapNotNull { session ->
            var best: Peak? = null
            for (log in session.exercises) {
                if (log.definition.key.id != exerciseId) continue
                val field = log.definition.field(metricId) ?: continue
                if (field.unit?.dimension != dimension) continue
                for (set in log.sets) {
                    if (!set.checked) continue
                    val observed = set.values.singleOrNull { it.definition.id == metricId } ?: continue
                    if (window != null && observed.observedOn !in window) continue
                    val canonical = requireNotNull(field.canonical(observed.value))
                    if (best == null || canonical > best.canonical) {
                        best = Peak(session.id, log.id, set.id, observed, observed.observedOn, canonical)
                    }
                }
            }
            best
        }
        return peaks.sortedWith(compareByDescending<Peak> { it.observedOn }.thenBy { it.sessionId })
    }

    private fun completed(sessions: Iterable<Session>, spaceId: UUID): List<Session> {
        val byId = LinkedHashMap<UUID, Session>()
        for (session in sessions) {
            if (session.spaceId != spaceId) continue
            val previous = byId.putIfAbsent(session.id, session)
            require(previous == null || previous.sameSnapshot(session)) { "Conflicting session snapshots" }
        }
        val result = byId.values.filter { it.completedAt != null && it.lifecycle == Lifecycle.ACTIVE }
        val issued = HashSet<UUID>()
        val revisions = HashMap<ExerciseKey, ExerciseRevision>()
        for (session in result) {
            require(session.nestedIds().all(issued::add)) { "Nested record belongs to multiple sessions" }
            for (log in session.exercises) {
                val existing = revisions.putIfAbsent(log.definition.key, log.definition)
                require(existing == null || existing.sameInterpretation(log.definition)) {
                    "Conflicting exercise revisions"
                }
            }
        }
        return result
    }

    private data class Meaning(val id: UUID, val space: UUID, val version: Int, val spec: MetricSpec, val unit: Unit?)
    private fun meaning(field: Field) = meaning(field.metric, field.unit)
    private fun meaning(metric: MetricDefinition, unit: Unit?) =
        Meaning(metric.id, metric.spaceId, metric.version, metric.spec, unit)

    private data class ObservationIdentity(val id: UUID, val metric: Meaning, val value: MetricValue,
                                           val date: LocalDate, val source: String)
    private data class SetIdentity(val id: UUID, val checked: Boolean, val values: List<ObservationIdentity>)
    private data class LogIdentity(val id: UUID, val key: ExerciseKey, val name: String, val category: String?,
                                   val fields: List<Meaning>, val sets: List<SetIdentity>)

    private fun logIdentity(log: ExerciseLog) = LogIdentity(
        log.id, log.definition.key, log.definition.name, log.definition.category, log.definition.fields.map(::meaning),
        log.sets.map { set ->
            SetIdentity(set.id, set.checked, set.values.map { row ->
                ObservationIdentity(row.id, meaning(row.definition, null), row.value, row.observedOn, row.source)
            })
        },
    )

    private fun <T> immutable(values: List<T>): List<T> = Collections.unmodifiableList(ArrayList(values))
}
