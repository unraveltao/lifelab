package com.unravel.lifelab.nativeapp

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.time.LocalDate
import java.util.UUID
enum class LabError {
    EXPERIMENT_MISMATCH, SPACE_MISMATCH, WRONG_CONDITION, UNSUPPORTED_METRIC, VALUE_TYPE,
    UNIT_MISMATCH, NEGATIVE_DURATION, METRIC_MISMATCH, OLD_METRIC_REVISION, PLAN_NOT_REVISED,
    INVALID_OBSERVATION, STALE_REVISION, CONFLICT, NOT_FOUND, DENIED, ALREADY_FINISHED,
    MISSING_NOTE, MISSING_LINKS, CANCELLED, FAILED,
}
sealed interface LabDesign {
    val conditions: List<UUID>
    data class Observe(val conditionId: UUID) : LabDesign { override val conditions = listOf(conditionId) }
    data class Compare(val conditionA: UUID, val conditionB: UUID) : LabDesign {
        init { require(conditionA != conditionB) { "conditions must be distinct" } }
        override val conditions = listOf(conditionA, conditionB)
    }
}
sealed interface LabStatus {
    object Active : LabStatus
    data class Finished(val finishedOn: LocalDate, val noteId: UUID) : LabStatus
}
data class LabExperiment(val id: UUID, val spaceId: UUID, val question: String? = null,
    val design: LabDesign, val metricId: UUID, val metricVersion: Int,
    val status: LabStatus = LabStatus.Active, val revision: Long = 0)
sealed interface LabReading {
    data class Observed(val value: MetricValue) : LabReading
    object Missing : LabReading
}
data class LabSessionDraft(val id: UUID, val experimentId: UUID, val spaceId: UUID,
    val observedOn: LocalDate, val conditionId: UUID? = null, val reading: LabReading,
    val source: String, val notes: String? = null, val expectedRevision: Long? = null)
data class LabSession(val id: UUID, val experimentId: UUID, val spaceId: UUID,
    val observedOn: LocalDate, val conditionId: UUID?, val source: String, val notes: String?,
    val snapshot: MetricDefinition, val observation: MetricObservation?, val revision: Long)
sealed interface SaveResult {
    data class Saved(val session: LabSession, val written: Boolean) : SaveResult
    data class Rejected(val error: LabError) : SaveResult
}
enum class LabWrite { WRITTEN, CONFLICT, DENIED }
/** Source adapters enforce space permission and never return cross-space rows. */
interface LabSessionAdapter {
    fun read(spaceId: UUID, sessionId: UUID): LabSession?
    fun insert(session: LabSession): LabWrite
    fun compareAndSet(session: LabSession, expectedRevision: Long): LabWrite
}
fun saveSession(draft: LabSessionDraft, experiment: LabExperiment, definition: MetricDefinition,
                adapter: LabSessionAdapter): SaveResult {
    if (draft.experimentId != experiment.id) return SaveResult.Rejected(LabError.EXPERIMENT_MISMATCH)
    if (draft.spaceId != experiment.spaceId) return SaveResult.Rejected(LabError.SPACE_MISMATCH)
    if (draft.conditionId != null && draft.conditionId !in experiment.design.conditions)
        return SaveResult.Rejected(LabError.WRONG_CONDITION)
    metricError(definition, experiment)?.let { return SaveResult.Rejected(it) }
    val built = buildSession(draft, definition)
    val session = built.first ?: return SaveResult.Rejected(built.second ?: LabError.INVALID_OBSERVATION)
    val existing = adapter.read(draft.spaceId, draft.id)
    if (existing != null) {
        if (existing.spaceId != draft.spaceId) return SaveResult.Rejected(LabError.SPACE_MISMATCH)
        if (existing.experimentId != draft.experimentId) return SaveResult.Rejected(LabError.CONFLICT)
    }
    val expected = draft.expectedRevision
    if (expected == null) {
        if (existing != null) return if (sameContent(existing, session)) SaveResult.Saved(existing, false)
        else SaveResult.Rejected(LabError.CONFLICT)
        return when (adapter.insert(session)) {
            LabWrite.WRITTEN -> SaveResult.Saved(session, true)
            LabWrite.CONFLICT -> SaveResult.Rejected(LabError.CONFLICT)
            LabWrite.DENIED -> SaveResult.Rejected(LabError.DENIED)
        }
    }
    if (existing == null) return SaveResult.Rejected(LabError.NOT_FOUND)
    if (existing.revision != expected) return SaveResult.Rejected(LabError.STALE_REVISION)
    if (sameContent(existing, session)) return SaveResult.Saved(existing, false)
    val corrected = session.copy(revision = expected + 1)
    return when (adapter.compareAndSet(corrected, expected)) {
        LabWrite.WRITTEN -> SaveResult.Saved(corrected, true)
        LabWrite.CONFLICT -> SaveResult.Rejected(LabError.STALE_REVISION)
        LabWrite.DENIED -> SaveResult.Rejected(LabError.DENIED)
    }
}
private fun metricError(definition: MetricDefinition, experiment: LabExperiment): LabError? {
    if (definition.id != experiment.metricId) return LabError.METRIC_MISMATCH
    if (definition.spaceId != experiment.spaceId) return LabError.SPACE_MISMATCH
    if (definition.version < experiment.metricVersion) return LabError.OLD_METRIC_REVISION
    if (definition.version > experiment.metricVersion) return LabError.PLAN_NOT_REVISED
    return specError(definition.spec)
}
private fun specError(spec: MetricSpec): LabError? = when (spec) {
    is MetricSpec.Numeric, is MetricSpec.Minutes -> null
    else -> LabError.UNSUPPORTED_METRIC
}
private fun valueError(spec: MetricSpec, value: MetricValue): LabError? {
    return when (spec) {
        is MetricSpec.Numeric -> {
            val numeric = value as? MetricValue.Numeric ?: return LabError.VALUE_TYPE
            if (numeric.unit != spec.unit) return LabError.UNIT_MISMATCH
            if (numeric.number.signum() < 0 && isDuration(spec.unit)) return LabError.NEGATIVE_DURATION
            null
        }
        is MetricSpec.Minutes -> {
            val minutes = value as? MetricValue.Minutes ?: return LabError.VALUE_TYPE
            if (minutes.count < 0) LabError.NEGATIVE_DURATION else null
        }
        else -> LabError.UNSUPPORTED_METRIC
    }
}
private fun isDuration(unit: String?) =
    unit?.trim()?.lowercase() in setOf("ms", "s", "sec", "second", "seconds", "min", "mins", "minute", "minutes", "h", "hr", "hour", "hours")
private fun buildSession(draft: LabSessionDraft, definition: MetricDefinition): Pair<LabSession?, LabError?> {
    val observation = when (val reading = draft.reading) {
        LabReading.Missing -> null
        is LabReading.Observed -> {
            valueError(definition.spec, reading.value)?.let { return null to it }
            val obs = try {
                definition.observe(draft.id, definition.version, reading.value, draft.observedOn, draft.source)
            } catch (_: Exception) { null } ?: return null to LabError.INVALID_OBSERVATION
            val check: Any? = try { definition.validateForCommit(obs) }
            catch (_: Exception) { return null to LabError.INVALID_OBSERVATION }
            if (check == false) return null to LabError.INVALID_OBSERVATION
            obs
        }
    }
    return LabSession(draft.id, draft.experimentId, draft.spaceId, draft.observedOn, draft.conditionId,
        draft.source, draft.notes, observation?.definition ?: definition, observation, 0) to null
}
private fun sameContent(a: LabSession, b: LabSession) =
    a.id == b.id && a.experimentId == b.experimentId && a.spaceId == b.spaceId &&
    a.observedOn == b.observedOn && a.conditionId == b.conditionId && a.source == b.source &&
    a.notes == b.notes && a.snapshot.id == b.snapshot.id && a.snapshot.version == b.snapshot.version &&
    a.snapshot.spec == b.snapshot.spec && (a.observation == null) == (b.observation == null) &&
    a.observation?.value == b.observation?.value
fun revisePlan(experiment: LabExperiment, revised: MetricDefinition): LabExperiment? {
    if (experiment.status != LabStatus.Active || revised.id != experiment.metricId ||
        revised.spaceId != experiment.spaceId || revised.version <= experiment.metricVersion ||
        specError(revised.spec) != null) return null
    return experiment.copy(metricVersion = revised.version, revision = experiment.revision + 1)
}
data class LabSnapshot(val metricId: UUID, val version: Int, val spec: MetricSpec)
data class LabGroup(val snapshot: LabSnapshot, val conditionId: UUID?, val sampleCount: Int, val mean: BigDecimal?, val missingCount: Int)
data class LabDelta(val snapshot: LabSnapshot, val aMean: BigDecimal?, val bMean: BigDecimal?, val bMinusA: BigDecimal?)
data class LabSummary(val groups: List<LabGroup>, val comparisons: List<LabDelta>)
private data class Sum(val total: BigDecimal = BigDecimal.ZERO, val count: Int = 0, val missing: Int = 0)
fun aggregate(experiment: LabExperiment, sessions: List<LabSession>): LabSummary {
    val current = sessions.groupBy { it.id }.values.map { rows ->
        val top = rows.maxOf { it.revision }
        val latest = rows.filter { it.revision == top }
        require(latest.all { sameContent(latest.first(), it) }) { "Conflicting session revision" }
        latest.first()
    }
    require(current.all { it.experimentId == experiment.id && it.spaceId == experiment.spaceId })
    val sums = linkedMapOf<Pair<LabSnapshot, UUID?>, Sum>()
    current.forEach { s ->
        val snap = LabSnapshot(s.snapshot.id, s.snapshot.version, s.snapshot.spec)
        val key = snap to s.conditionId
        val old = sums[key] ?: Sum()
        val value = s.observation?.value
        if (value == null) sums[key] = old.copy(missing = old.missing + 1)
        else {
            valueError(s.snapshot.spec, value)?.let { error("Invalid stored value: $it") }
            val amount = when (value) {
                is MetricValue.Numeric -> value.number
                is MetricValue.Minutes -> BigDecimal.valueOf(value.count)
                else -> error("Unsupported stored value")
            }
            sums[key] = old.copy(total = old.total.add(amount), count = old.count + 1)
        }
    }
    val groups = sums.map { (key, v) ->
        LabGroup(key.first, key.second, v.count,
            if (v.count == 0) null else v.total.divide(BigDecimal(v.count), MathContext.DECIMAL128), v.missing)
    }
    val comparisons = when (val design = experiment.design) {
        is LabDesign.Observe -> emptyList()
        is LabDesign.Compare -> groups.map { it.snapshot }.distinct().map { snap -> // descriptive B - A, no causal claim
            fun mean(c: UUID) = groups.firstOrNull { it.snapshot == snap && it.conditionId == c }
                ?.takeIf { it.sampleCount > 0 }?.mean
            val a = mean(design.conditionA); val b = mean(design.conditionB)
            LabDelta(snap, a, b, if (a != null && b != null) b.subtract(a) else null)
        }
    }
    return LabSummary(groups, comparisons)
}
fun formatRounded(value: BigDecimal, scale: Int, mode: RoundingMode = RoundingMode.HALF_UP) =
    value.setScale(scale, mode).toPlainString()
data class LabNoteIntent(val title: String, val body: String)
enum class LabLinkKind { NOTE, TASK }
data class LabLinkRef(val kind: LabLinkKind, val id: UUID)
data class LabFinishIntent(val requestId: UUID, val experimentId: UUID, val spaceId: UUID,
    val expectedRevision: Long, val finishedOn: LocalDate, val note: LabNoteIntent, val links: List<LabLinkRef>)
sealed interface FinishIntentResult {
    data class Ready(val intent: LabFinishIntent) : FinishIntentResult
    data class Rejected(val error: LabError) : FinishIntentResult
}
fun finishIntent(experiment: LabExperiment, requestId: UUID, expectedRevision: Long, finishedOn: LocalDate,
                 note: LabNoteIntent, links: List<LabLinkRef>): FinishIntentResult {
    if (experiment.status != LabStatus.Active) return FinishIntentResult.Rejected(LabError.ALREADY_FINISHED)
    if (expectedRevision != experiment.revision) return FinishIntentResult.Rejected(LabError.STALE_REVISION)
    if (note.title.isBlank() || note.body.isBlank()) return FinishIntentResult.Rejected(LabError.MISSING_NOTE)
    if (links.isEmpty()) return FinishIntentResult.Rejected(LabError.MISSING_LINKS)
    return FinishIntentResult.Ready(LabFinishIntent(requestId, experiment.id, experiment.spaceId,
        expectedRevision, finishedOn, note, links))
}
sealed interface FinishOutcome {
    data class Committed(val experiment: LabExperiment, val noteId: UUID, val replayed: Boolean = false) : FinishOutcome
    data class Rejected(val error: LabError) : FinishOutcome
}
/** Transactionally create/link one Note and finish; retries reuse the request; linked tasks stay untouched. */
interface LabFinishAdapter {
    fun commit(intent: LabFinishIntent): FinishOutcome
    fun undoIntent(requestId: UUID): Boolean
}
fun commitFinish(intent: LabFinishIntent, adapter: LabFinishAdapter): FinishOutcome =
    if (intent.note.title.isBlank() || intent.note.body.isBlank()) FinishOutcome.Rejected(LabError.MISSING_NOTE)
    else if (intent.links.isEmpty()) FinishOutcome.Rejected(LabError.MISSING_LINKS)
    else adapter.commit(intent)
