package com.unravel.lifelab.nativeapp

import com.unravel.lifelab.nativeapp.PersonalColumn.*
import java.math.BigDecimal
import java.time.DateTimeException
import java.time.LocalDate
import java.util.Locale
import java.util.UUID

/** Explicit column contract for local personal records. Unknown cells require a mapping or exclusion. */
internal enum class PersonalColumn(val label: String) {
    KIND("Type"), ID("Source ID"), PARENT("Parent ID"), DATE("Date"), TIME("Time"), ZONE("Zone"),
    TEXT("Text"), CONTEXT("Context"), SOURCE("Source"), SEVERITY("Severity"), LOCATION("Location"),
    STATUS("Status"), END("End date"), END_TIME("End time"), END_ZONE("End zone"),
    INSTITUTION("Institution"), CLINICIAN("Clinician"), ATTRIBUTION("Attribution"),
    REFERENCE("Reference"), UNCERTAINTY("Uncertainty"), DOSE("Dose"), UNIT("Unit"),
    LABELS("Labels"), INTENSITY("Intensity"), SCALE("Scale"), MINIMUM("Minimum"), MAXIMUM("Maximum"),
    METRIC("Metric"), VERSION("Version"), VALUE("Value"), SECOND("Second value"),
    DOMAIN("Domain"), FORMAT("Schema version");

    companion object {
        private fun key(text: String) = text.trim().lowercase(Locale.ROOT).replace(Regex("[ _-]"), "")
        fun match(header: String): PersonalColumn? = when (val value = key(header)) {
            "kind" -> KIND
            else -> entries.singleOrNull { key(it.label) == value }
        }
    }
}

internal data class PersonalFileRow(
    val key: String,
    val id: UUID,
    val cells: Map<PersonalColumn, String>,
) {
    fun get(column: PersonalColumn) = cells[column]?.takeIf { it.isNotBlank() }
    val externalId get() = get(PersonalColumn.ID)
}

internal fun ReviewTable.mappedPersonalRows(columns: List<PersonalColumn?>): List<PersonalFileRow> {
    require(columns.size == headers.size && PersonalColumn.KIND in columns) { "Choose a Type column" }
    val mapped = columns.filterNotNull()
    require(mapped.distinct().size == mapped.size) { "Map each field only once" }
    if (source == ImportReview.Source.STRUCTURED) {
        require(columns == headers.map(PersonalColumn::match) && null !in columns &&
            PersonalColumn.FORMAT in columns && PersonalColumn.DOMAIN in columns) {
            "Use schema version 1, the matching domain and known columns"
        }
    }
    return rows.mapIndexed { index, row ->
        val key = (sheet?.let { "$it/" } ?: "") + (index + 1)
        val cells = columns.mapIndexedNotNull { i, field -> field?.let { it to row[i] } }.toMap()
        PersonalFileRow(key, UUID.randomUUID(), cells)
    }
}

internal data class PersonalFileReview(
    val drafts: List<ImportReview.Draft<PersonalDraft>>,
    val problems: Map<String, String>,
)

internal class PersonalFileMapper(
    private val space: PersonalSpace,
    private val source: ImportReview.Source,
    private val dates: ReviewDate,
    private val date1904: Boolean,
    private val metrics: List<MetricDefinition>,
) {
    fun prepare(rows: List<PersonalFileRow>): PersonalFileReview {
        val bySource = rows.filter { it.externalId != null }.groupBy { it.externalId }
        val problems = mutableMapOf<String, String>()
        val drafts = rows.map { row ->
            val fact = try {
                read(row) { key ->
                    if (key.startsWith("id:")) {
                        val id = key.removePrefix("id:")
                        UUID.fromString(id).also { require(it.toString().equals(id, true)) { "Check the parent UUID" } }
                    } else requireNotNull(bySource[key]?.singleOrNull()) { "Choose a unique parent source ID" }.id
                }
            } catch (_: DateTimeException) {
                problems[row.key] = "Check the date, time or time zone"
                null
            } catch (_: NumberFormatException) {
                problems[row.key] = "Check the exact number and scale"
                null
            } catch (error: IllegalArgumentException) {
                problems[row.key] = error.message ?: "Check required fields"
                null
            }
            ImportReview.Draft(row.key, PersonalDraft(fact), row.externalId)
        }
        return PersonalFileReview(drafts, problems)
    }

    private fun read(row: PersonalFileRow, parentId: (String) -> UUID): PersonalFact {
        val used = mutableSetOf(ID)
        fun field(key: PersonalColumn) = row.get(key.also { used.add(it) })
        fun required(key: PersonalColumn) = requireNotNull(field(key)) { "Missing ${key.label}" }
        fun timestamp(date: PersonalColumn, time: PersonalColumn, zone: PersonalColumn): ObservedTime? {
            val day = field(date)
            val clock = field(time)
            val region = field(zone)
            if (day == null) {
                require(clock == null && region == null) { "A clock or time zone needs an explicit date" }
                return null
            }
            return ObservedTime(LocalDate.parse(dates.normalized(day, date1904)), clock, region)
        }
        fun parent() = field(PARENT)?.let(parentId)
        val structured = source == ImportReview.Source.STRUCTURED
        if (structured) {
            require(required(FORMAT) == "1") { "Unsupported draft schema" }
            require(required(DOMAIN).equals(space.name, true)) { "Draft belongs to another domain" }
            required(ID)
            required(SOURCE)
        } else {
            field(FORMAT)?.let { require(it == "1") { "Unsupported schema" } }
            field(DOMAIN)?.let { require(it.equals(space.name, true)) { "Wrong domain" } }
        }
        val kind = required(KIND).trim().uppercase(Locale.ROOT)
        val observation = timestamp(DATE, TIME, ZONE)
        val origin = field(SOURCE) ?: source.name
        val fact = if (kind == "METRIC") {
            val name = required(METRIC)
            val definition = requireNotNull(metrics.singleOrNull {
                it.spaceId == space.id && !it.archived && (it.name == name || it.id.toString() == name)
            }) { "Choose an existing unambiguous metric and version" }
            val day = requireNotNull(observation) { "Measurements need a date" }
            require(day.time == null && day.zone == null) { "This metric supports date precision only" }
            val value = required(VALUE)
            val typed = when (val spec = definition.spec) {
                is MetricSpec.Numeric -> {
                    require(spec.unit != null && required(UNIT) == spec.unit) { "Check the measurement unit" }
                    MetricValue.Numeric(decimal(value), spec.unit)
                }
                is MetricSpec.Pair -> {
                    require(required(UNIT) == spec.unit) { "Check the pair unit" }
                    MetricValue.Pair(decimal(value), decimal(required(SECOND)), spec.unit)
                }
                MetricSpec.Minutes -> {
                    require(required(UNIT) == "minutes") { "Supply the duration in minutes" }
                    MetricValue.Minutes(value.toLong())
                }
                MetricSpec.Text -> MetricValue.Text(value)
                is MetricSpec.Ordinal -> MetricValue.Ordinal(value)
            }
            val recorded = definition.observe(row.id, required(VERSION).toInt(), typed, day.date, origin)
            PersonalMeasurement.from(requireNotNull(recorded))
        } else {
            val detail = when (kind) {
                "SYMPTOM_EPISODE" -> SymptomEpisode(required(TEXT), field(SEVERITY), field(LOCATION),
                    timestamp(END, END_TIME, END_ZONE), enumField<EpisodeStatus>(field(STATUS)))
                "SYMPTOM_UPDATE" -> SymptomUpdate(requireNotNull(parent()) { "Choose the original episode" }, required(TEXT))
                "VISIT" -> Visit(field(INSTITUTION), field(CLINICIAN), field(TEXT))
                "DOCUMENTED_CONDITION" -> DocumentedCondition(required(TEXT),
                    requireNotNull(enumField<ConditionSource>(required(ATTRIBUTION))), field(REFERENCE), field(UNCERTAINTY))
                "MEDICATION_LOG" -> MedicationLog(required(TEXT), field(DOSE), field(UNIT),
                    enumField<MedicationStatus>(field(STATUS)), parent())
                "EVENT" -> Event(required(TEXT))
                "EMOTION_OBSERVATION" -> {
                    val labels = required(LABELS).split('|').map { label ->
                        EmotionLabel(named("label", label), label)
                    }
                    val intensity = field(INTENSITY)?.let {
                        val scaleName = required(SCALE)
                        EmotionIntensity(decimal(it), EmotionScale(named("scale", scaleName),
                            required(VERSION).toInt(), scaleName, decimal(required(MINIMUM)), decimal(required(MAXIMUM))))
                    }
                    EmotionObservation(EmotionLabels(labels), parent(), intensity)
                }
                else -> throw IllegalArgumentException("Check the record type")
            }
            require(detail.space == space) { "Record belongs to a different space" }
            PersonalEntry(row.id, detail, origin, observation, field(CONTEXT))
        }
        val extra = row.cells.keys.firstOrNull { it !in used && row.get(it) != null }
        require(extra == null) { "This record cannot store ${extra?.label}" }
        return fact
    }

    private fun named(kind: String, name: String) =
        UUID.nameUUIDFromBytes("${space.id}/$kind/$name".toByteArray(Charsets.UTF_8))

    private fun decimal(text: String): BigDecimal {
        require(text.matches(Regex("[+-]?[0-9]+(\\.[0-9]+)?"))) { "Use an exact decimal with a dot" }
        return text.toBigDecimal()
    }

    private inline fun <reified E : Enum<E>> enumField(text: String?): E? = text?.let { raw ->
        requireNotNull(enumValues<E>().singleOrNull { it.name.equals(raw, true) }) { "Check the selected status or source" }
    }
}
