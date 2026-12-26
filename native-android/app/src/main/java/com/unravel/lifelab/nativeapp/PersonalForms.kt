package com.unravel.lifelab.nativeapp

import java.math.BigDecimal
import java.time.DateTimeException
import java.time.LocalDate
import java.util.UUID

internal fun DomainRecordKind.personalLabel() = when (this) {
    DomainRecordKind.SYMPTOM_EPISODE -> "Symptom episode"
    DomainRecordKind.SYMPTOM_UPDATE -> "Symptom update"
    DomainRecordKind.DOCUMENTED_CONDITION -> "Documented condition"
    DomainRecordKind.VISIT -> "Visit"
    DomainRecordKind.MEDICATION_LOG -> "Medication log"
    DomainRecordKind.EVENT -> "Event"
    DomainRecordKind.EMOTION_OBSERVATION -> "Check-in"
    DomainRecordKind.METRIC_DEFINITION -> "Metric"
    DomainRecordKind.METRIC_OBSERVATION -> "Reading"
    DomainRecordKind.FINANCE_TRANSACTION -> error("Outside personal space")
}

internal fun Enum<*>.optionLabel() = name.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() }

internal fun String.required(label: String): String {
    require(isNotBlank()) { "Enter $label." }
    return this
}

internal fun String.recordedDay(): LocalDate = try {
    LocalDate.parse(this)
} catch (_: DateTimeException) {
    throw IllegalArgumentException("Enter a valid date in YYYY-MM-DD format.")
}

internal data class ObservationFields(val day: String = "", val clock: String = "", val zone: String = "") {
    constructor(value: ObservedTime?) : this(
        value?.date?.toString().orEmpty(), value?.time.orEmpty(), value?.zone.orEmpty(),
    )

    fun observed(): ObservedTime? {
        if (day.isEmpty()) {
            require(clock.isEmpty() && zone.isEmpty()) { "Add a date or clear the time and zone." }
            return null
        }
        val date = day.recordedDay()
        return try {
            ObservedTime(date, clock.ifEmpty { null }, zone.ifEmpty { null })
        } catch (_: IllegalArgumentException) {
            throw IllegalArgumentException("Check the 24-hour time and zone. Use HH:mm or HH:mm:ss with optional fractions.")
        }
    }
}

internal fun ObservedTime.display() = listOfNotNull(date.toString(), time, zone).joinToString(" ")

/** Reuse the displayed identity on edit. Import and manual sources can spell the same label identically. */
internal fun emotionChoices(previous: List<EmotionLabel>, selected: List<EmotionLabel>): List<EmotionLabel> {
    val current = selected.associateBy { it.name }
    val existing = previous.associateBy { it.name }
    val ordinary = (emotionOptions + previous + selected).distinctBy { it.name }
        .map { current[it.name] ?: existing[it.name] ?: it }
    // Keep every identity selected on an existing record, even in a legacy name collision.
    val selectedIds = selected.associateBy { it.id }
    return (ordinary + selected).distinctBy { it.id }.map { selectedIds[it.id] ?: it }
}

private fun mentalId(key: String) = UUID.nameUUIDFromBytes(("trace/mental/" + key).toByteArray(Charsets.UTF_8))

internal val emotionOptions = listOf("Calm", "Happy", "Sad", "Angry", "Anxious", "Excited", "Tired", "Hopeful")
    .map { EmotionLabel(mentalId("label/$it"), it) }

internal val personalIntensity = EmotionScale(mentalId("intensity"), 1, "Self-reported intensity",
    BigDecimal.ZERO, BigDecimal.TEN)

internal fun EmotionScale.description() = "$name · $minimum to $maximum · v$version"

// Empty UI fields retain an existing empty string. Do not trim or normalize original wording.
private fun String.optional(previous: String? = null): String? = if (isEmpty() && previous != "") null else this

internal data class EntryFields(
    val wording: String = "",
    val source: String = "Manual",
    val context: String = "",
    val observed: ObservationFields = ObservationFields(),
    val end: ObservationFields = ObservationFields(),
    val severity: String = "",
    val location: String = "",
    val status: EpisodeStatus? = null,
    val institution: String = "",
    val clinician: String = "",
    val attribution: ConditionSource? = null,
    val reference: String = "",
    val uncertainty: String = "",
    val dose: String = "",
    val unit: String = "",
    val medication: MedicationStatus? = null,
    val labels: List<EmotionLabel> = emptyList(),
    val custom: String = "",
    val useIntensity: Boolean = false,
    val intensity: String = "",
    val scale: EmotionScale = personalIntensity,
) {
    companion object {
        fun from(entry: PersonalEntry): EntryFields {
            val common = EntryFields(source = entry.source, context = entry.context.orEmpty(),
                observed = ObservationFields(entry.observed))
            return when (val d = entry.detail) {
                is SymptomEpisode -> common.copy(wording = d.label, severity = d.severity.orEmpty(),
                    location = d.bodyLocation.orEmpty(), end = ObservationFields(d.end), status = d.status)
                is SymptomUpdate -> common.copy(wording = d.change)
                is Visit -> common.copy(institution = d.institution.orEmpty(), clinician = d.clinician.orEmpty(),
                    wording = d.note.orEmpty())
                is DocumentedCondition -> common.copy(wording = d.wording, attribution = d.attribution,
                    reference = d.reference.orEmpty(), uncertainty = d.uncertainty.orEmpty())
                is MedicationLog -> common.copy(wording = d.name, dose = d.dose.orEmpty(), unit = d.unit.orEmpty(),
                    medication = d.status)
                is Event -> common.copy(wording = d.title)
                is EmotionObservation -> common.copy(labels = d.labels.values, useIntensity = d.intensity != null,
                    intensity = d.intensity?.value?.toString().orEmpty(), scale = d.intensity?.scale ?: personalIntensity)
            }
        }
    }

    fun toggle(label: EmotionLabel): EntryFields = copy(labels = if (labels.any { it.id == label.id })
        labels.filterNot { it.id == label.id } else labels + label)

    fun addCustom(options: List<EmotionLabel>): EntryFields {
        custom.required("a label")
        require(labels.none { it.name == custom }) { "That label is already selected." }
        val label = options.firstOrNull { it.name == custom } ?: EmotionLabel(mentalId("custom/$custom"), custom)
        return copy(labels = labels + label, custom = "")
    }

    fun entry(
        id: UUID, kind: DomainRecordKind, parent: RecordId.Domain?, old: PersonalEntry? = null,
    ): PersonalEntry {
        val date = observed.observed()
        val previous = old?.detail
        val detail = when (kind) {
            DomainRecordKind.SYMPTOM_EPISODE -> {
                val prior = previous as? SymptomEpisode
                SymptomEpisode(wording.required("a symptom"), severity.optional(prior?.severity),
                    location.optional(prior?.bodyLocation), end.observed(), status)
            }
            DomainRecordKind.SYMPTOM_UPDATE -> {
                if (old == null || old.observed != null) require(date != null) { "Enter the date of this update." }
                SymptomUpdate(requireNotNull(parent) { "Choose the original episode." }.id, wording.required("the change"))
            }
            DomainRecordKind.VISIT -> {
                val prior = previous as? Visit
                require(date != null || listOf(institution, clinician, wording, context).any { it.isNotBlank() }) {
                    "Enter a date or visit details."
                }
                Visit(institution.optional(prior?.institution), clinician.optional(prior?.clinician),
                    wording.optional(prior?.note))
            }
            DomainRecordKind.DOCUMENTED_CONDITION -> {
                val prior = previous as? DocumentedCondition
                val author = requireNotNull(attribution) { "Choose who documented the condition." }
                if (author != ConditionSource.SELF_REPORTED) reference.required("the document or clinician reference")
                DocumentedCondition(wording.required("the original wording"), author, reference.optional(prior?.reference),
                    uncertainty.optional(prior?.uncertainty))
            }
            DomainRecordKind.MEDICATION_LOG -> {
                require(unit.isEmpty() || dose.isNotBlank()) { "Enter a dose or clear its unit." }
                require(dose.isEmpty() || dose.isNotBlank()) { "Enter a dose or leave it empty." }
                require(unit.isEmpty() || unit.isNotBlank()) { "Enter a unit or leave it empty." }
                MedicationLog(wording.required("a medication name"), dose.optional(), unit.optional(), medication, parent?.id)
            }
            DomainRecordKind.EVENT -> Event(wording.required("an event title"))
            DomainRecordKind.EMOTION_OBSERVATION -> {
                require(custom.isEmpty()) { "Add the custom label or clear the field." }
                require(labels.isNotEmpty()) { "Select or add an emotion." }
                val level = if (useIntensity) {
                    val amount = intensity.toBigDecimalOrNull()
                    require(amount != null && amount >= scale.minimum && amount <= scale.maximum) {
                        "Enter an intensity from ${scale.minimum} to ${scale.maximum}."
                    }
                    EmotionIntensity(amount, scale)
                } else null
                EmotionObservation(EmotionLabels(labels), parent?.id, level)
            }
            else -> error("Unsupported entry")
        }
        require(detail.parent == parent && (old == null || old.ref == detail.space.domain(kind, id))) {
            "The original record is unavailable."
        }
        require(previous !is SymptomUpdate || previous.parent == parent) { "Keep the original episode." }
        return PersonalEntry(id, detail, source.required("a source"), date, context.optional(old?.context))
    }
}

internal enum class MetricType(val label: String) {
    NUMBER("Number"), PAIR("Pair"), ORDINAL("Ordinal"), DURATION("Duration"), TEXT("Text")
}

internal data class DefinitionFields(
    val name: String = "", val type: MetricType = MetricType.NUMBER, val unit: String = "",
    val unitless: Boolean = false, val first: String = "", val second: String = "",
    val choices: String = "", val pin: Boolean = false,
    val icon: MetricIcon = MetricIcon.TREND, val overview: MetricOverview = MetricOverview.LATEST,
) {
    companion object {
        fun from(metric: MetricDefinition): DefinitionFields {
            val common = DefinitionFields(name = metric.name, pin = metric.visibleOnOverview,
                icon = metric.icon, overview = metric.overview)
            return when (val spec = metric.spec) {
                is MetricSpec.Numeric -> common.copy(unit = spec.unit.orEmpty(), unitless = spec.unit == null)
                is MetricSpec.Pair -> common.copy(type = MetricType.PAIR, first = spec.first,
                    second = spec.second, unit = spec.unit)
                is MetricSpec.Ordinal -> common.copy(type = MetricType.ORDINAL, choices = spec.options.joinToString("\n"))
                MetricSpec.Minutes -> common.copy(type = MetricType.DURATION)
                MetricSpec.Text -> common.copy(type = MetricType.TEXT)
            }
        }
    }

    fun definition(space: PersonalSpace, id: UUID, nextPin: Int, old: MetricDefinition? = null): MetricDefinition {
        name.required("a metric name")
        val spec = when (type) {
            MetricType.NUMBER -> MetricSpec.Numeric(if (unitless) null else unit.required("a unit or select Unitless"))
            MetricType.PAIR -> {
                first.required("the first component name")
                second.required("the second component name")
                require(first != second) { "Use different component names." }
                MetricSpec.Pair(first, second, unit.required("a shared unit"))
            }
            MetricType.ORDINAL -> {
                val options = choices.lines()
                require(options.none { it.isBlank() } && options.distinct().size == options.size) {
                    "Enter distinct categories, one per line, with no blank lines."
                }
                MetricSpec.Ordinal(options)
            }
            MetricType.DURATION -> MetricSpec.Minutes
            MetricType.TEXT -> MetricSpec.Text
        }
        if (old != null) require(old.id == id && old.spaceId == space.id && !old.archived)
        val base = old?.revise(spec) ?: MetricDefinition(id, space.id, name, spec)
        return base.display(name, if (pin) old?.pinOrder ?: nextPin else null, icon, overview)
    }
}

internal data class ReadingFields(
    val day: String = "", val source: String = "Manual", val first: String = "", val second: String = "",
) {
    fun observation(id: UUID, definition: MetricDefinition): MetricObservation {
        val date = day.recordedDay()
        fun String.number() = requireNotNull(toBigDecimalOrNull()) { "Enter a number for each value." }
        val value = when (val spec = definition.spec) {
            is MetricSpec.Numeric -> MetricValue.Numeric(first.number(), spec.unit)
            is MetricSpec.Pair -> MetricValue.Pair(first.number(), second.number(), spec.unit)
            MetricSpec.Minutes -> MetricValue.Minutes(requireNotNull(first.toLongOrNull()?.takeIf { it >= 0 }) {
                "Enter whole minutes, zero or more."
            })
            is MetricSpec.Ordinal -> {
                require(first in spec.options) { "Choose a recorded category." }
                MetricValue.Ordinal(first)
            }
            MetricSpec.Text -> MetricValue.Text(first.required("the recorded text"))
        }
        return requireNotNull(definition.observe(id, definition.version, value, date, source.required("a source")))
    }
}
