package com.unravel.lifelab.nativeapp

import java.math.BigDecimal
import java.time.DateTimeException
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.Collections
import java.util.UUID

internal enum class PersonalSpace(val title: String) {
    HEALTH("Health"), MENTAL("Mental");

    val id: UUID = UUID.nameUUIDFromBytes("com.unravel.lifelab.test.native/personal/$name".toByteArray())
    val ref = RecordId.Space(id)

    fun domain(kind: DomainRecordKind, id: UUID) = RecordId.Domain(kind, this.id, id)
}

internal typealias PersonalPermission = (UUID, RecordId) -> LinkAccess

internal fun LinkAccess.permits(write: Boolean) = if (write) this == LinkAccess.LINKABLE else readable

internal fun PersonalSpace.allows(permission: PersonalPermission, id: RecordId, write: Boolean = false) =
    permission(this.id, ref).permits(write) && permission(this.id, id).permits(write)

/** A missing observation stays null. The supplied clock string retains minute, second or fractional precision. */
internal data class ObservedTime(val date: LocalDate, val time: String? = null, val zone: String? = null) {
    init {
        try {
            if (time != null) {
                require(time.matches(Regex("[0-9]{2}:[0-9]{2}(:[0-9]{2}(\\.[0-9]{1,9})?)?"))) { "Invalid clock precision" }
                LocalTime.parse(time)
            }
            if (zone != null) ZoneId.of(zone)
        } catch (_: DateTimeException) {
            throw IllegalArgumentException("Invalid time or zone")
        }
    }
}

internal enum class EpisodeStatus { ONGOING, RESOLVED, UNKNOWN }
internal enum class MedicationStatus { TAKEN, SKIPPED, UNKNOWN }
internal enum class ConditionSource { DOCUMENT, CLINICIAN, SELF_REPORTED }

internal sealed class PersonalDetail(val kind: DomainRecordKind, val space: PersonalSpace) {
    open val parent: RecordId.Domain? get() = null
}

internal data class SymptomEpisode(
    val label: String, val severity: String? = null, val bodyLocation: String? = null,
    val end: ObservedTime? = null, val status: EpisodeStatus? = null,
) : PersonalDetail(DomainRecordKind.SYMPTOM_EPISODE, PersonalSpace.HEALTH) {
    init { require(label.isNotBlank()) }
}

internal data class SymptomUpdate(val episodeId: UUID, val change: String) :
    PersonalDetail(DomainRecordKind.SYMPTOM_UPDATE, PersonalSpace.HEALTH) {
    init { require(change.isNotBlank()) }
    override val parent get() = space.domain(DomainRecordKind.SYMPTOM_EPISODE, episodeId)
}

internal data class Visit(val institution: String? = null, val clinician: String? = null, val note: String? = null) :
    PersonalDetail(DomainRecordKind.VISIT, PersonalSpace.HEALTH)

internal data class DocumentedCondition(
    val wording: String, val attribution: ConditionSource, val reference: String? = null, val uncertainty: String? = null,
) : PersonalDetail(DomainRecordKind.DOCUMENTED_CONDITION, PersonalSpace.HEALTH) {
    init {
        require(wording.isNotBlank())
        require(attribution == ConditionSource.SELF_REPORTED || !reference.isNullOrBlank()) { "Missing attribution" }
    }
}

internal data class MedicationLog(
    val name: String, val dose: String? = null, val unit: String? = null,
    val status: MedicationStatus? = null, val visitId: UUID? = null,
) : PersonalDetail(DomainRecordKind.MEDICATION_LOG, PersonalSpace.HEALTH) {
    init {
        require(name.isNotBlank() && (dose == null || dose.isNotBlank()))
        require(unit == null || (unit.isNotBlank() && dose != null))
    }
    override val parent get() = visitId?.let { space.domain(DomainRecordKind.VISIT, it) }
}

internal data class Event(val title: String) : PersonalDetail(DomainRecordKind.EVENT, PersonalSpace.MENTAL) {
    init { require(title.isNotBlank()) }
}

internal data class EmotionLabel(val id: UUID, val name: String) {
    init { require(name.isNotBlank()) }
}

internal class EmotionLabels(labels: List<EmotionLabel>) {
    val values: List<EmotionLabel> = Collections.unmodifiableList(ArrayList(labels))

    init {
        require(values.isNotEmpty() && values.distinctBy { it.id }.size == values.size)
    }

    override fun equals(other: Any?) = other is EmotionLabels && values == other.values
    override fun hashCode() = values.hashCode()
}

internal data class EmotionScale(
    val id: UUID, val version: Int, val name: String, val minimum: BigDecimal, val maximum: BigDecimal,
) {
    init { require(version > 0 && name.isNotBlank() && minimum < maximum) }
}

internal data class EmotionIntensity(val value: BigDecimal, val scale: EmotionScale) {
    init { require(value >= scale.minimum && value <= scale.maximum) }
}

internal data class EmotionObservation(
    val labels: EmotionLabels, val eventId: UUID? = null, val intensity: EmotionIntensity? = null,
) : PersonalDetail(DomainRecordKind.EMOTION_OBSERVATION, PersonalSpace.MENTAL) {
    override val parent get() = eventId?.let { space.domain(DomainRecordKind.EVENT, it) }
}

internal sealed interface PersonalFact {
    val ref: RecordId.Domain
}

/** observed is the onset for episodes. No date, time, status, severity or attribution is inferred. */
internal data class PersonalEntry(
    val id: UUID, val detail: PersonalDetail, val source: String,
    val observed: ObservedTime? = null, val context: String? = null,
) : PersonalFact {
    override val ref get() = detail.space.domain(detail.kind, id)

    init {
        require(source.isNotBlank())
        if (detail is Visit) require(observed != null || listOf(detail.note, detail.institution, detail.clinician, context)
            .any { !it.isNullOrBlank() }) { "Missing visit details" }
    }

    val title: String get() = when (detail) {
        is SymptomEpisode -> detail.label
        is SymptomUpdate -> detail.change
        is Visit -> detail.institution ?: detail.clinician ?: "Visit"
        is DocumentedCondition -> detail.wording
        is MedicationLog -> detail.name
        is Event -> detail.title
        is EmotionObservation -> detail.labels.values.joinToString { it.name }
    }
}

internal data class PersonalRecord(
    val entry: PersonalEntry, val revision: Long, val state: LifecycleSnapshot,
    val createdAt: Long, val changedAt: Long,
) {
    init {
        require(revision > 0 && LifecycleSnapshot.validated(state.lifecycle, state.lifecycleRevision,
            state.trashedAt, state.trashOrigin) != null)
    }
    val active get() = state.lifecycle == LifecycleState.ACTIVE
}
