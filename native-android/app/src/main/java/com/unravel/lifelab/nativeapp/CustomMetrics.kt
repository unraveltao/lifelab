package com.unravel.lifelab.nativeapp

import java.math.BigDecimal
import java.time.LocalDate
import java.util.Collections
import java.util.UUID

/** A null numeric unit explicitly denotes a dimensionless quantity. */
sealed interface MetricSpec {
    data class Numeric(val unit: String?) : MetricSpec {
        init { require(unit == null || unit.isNotBlank()) }
    }

    /** The two required component names define the order of the stored pair. */
    data class Pair(val first: String, val second: String, val unit: String) : MetricSpec {
        init {
            require(first.isNotBlank() && second.isNotBlank() && first != second)
            require(unit.isNotBlank())
        }
    }

    data object Minutes : MetricSpec
    data object Text : MetricSpec

    class Ordinal(options: List<String>) : MetricSpec {
        val options: List<String> = Collections.unmodifiableList(ArrayList(options))

        init {
            require(this.options.isNotEmpty() && this.options.none { it.isBlank() })
            require(this.options.distinct().size == this.options.size)
        }

        override fun equals(other: Any?) = other is Ordinal && options == other.options
        override fun hashCode() = options.hashCode()
    }
}

sealed interface MetricValue {
    data class Numeric(val number: BigDecimal, val unit: String?) : MetricValue
    data class Pair(val first: BigDecimal, val second: BigDecimal, val unit: String) : MetricValue
    data class Minutes(val count: Long) : MetricValue
    data class Text(val raw: String) : MetricValue
    data class Ordinal(val label: String) : MetricValue
}

private fun MetricSpec.accepts(value: MetricValue): Boolean = when (this) {
    is MetricSpec.Numeric -> value is MetricValue.Numeric && value.unit == unit
    is MetricSpec.Pair -> value is MetricValue.Pair && value.unit == unit
    MetricSpec.Minutes -> value is MetricValue.Minutes && value.count >= 0
    MetricSpec.Text -> value is MetricValue.Text && value.raw.isNotBlank()
    is MetricSpec.Ordinal -> value is MetricValue.Ordinal && value.label in options
}

/** A snapshot of the interpretation at recording time, never a live pin or archive state. */
class MetricObservation internal constructor(
    val id: UUID,
    val definition: MetricDefinition,
    val value: MetricValue,
    val observedOn: LocalDate,
    val source: String,
) {
    init {
        require(!definition.archived) { "Archived metric" }
        require(source.isNotBlank()) { "Missing source" }
        require(definition.spec.accepts(value)) { "Value does not match metric version" }
    }
}

enum class MetricIcon { TREND, ENERGY, TIME, SLEEP, SCALE, ACTIVITY }
enum class MetricOverview { LATEST, COUNT }

/** Only a change of interpretation advances the version. Pin order is zero based. */
class MetricDefinition(
    val id: UUID,
    val spaceId: UUID,
    val name: String,
    val spec: MetricSpec,
    val version: Int = 1,
    val pinOrder: Int? = null,
    val archived: Boolean = false,
    val icon: MetricIcon = MetricIcon.TREND,
    val overview: MetricOverview = MetricOverview.LATEST,
) {
    init {
        require(name.isNotBlank())
        require(version > 0)
        require(pinOrder == null || pinOrder >= 0)
    }

    val visibleOnOverview: Boolean get() = !archived && pinOrder != null

    fun display(
        name: String, pinOrder: Int?, icon: MetricIcon = this.icon, overview: MetricOverview = this.overview,
    ) = MetricDefinition(id, spaceId, name, spec, version, pinOrder, archived, icon, overview)

    fun archive(archived: Boolean) =
        MetricDefinition(id, spaceId, name, spec, version, pinOrder, archived, icon, overview)

    fun revise(spec: MetricSpec): MetricDefinition {
        if (spec == this.spec) return this
        return MetricDefinition(id, spaceId, name, spec, Math.incrementExact(version), pinOrder, archived, icon, overview)
    }

    /** Call on the current definition. A missing optional value creates no observation. */
    fun observe(
        observationId: UUID,
        expectedVersion: Int,
        value: MetricValue?,
        observedOn: LocalDate,
        source: String,
    ): MetricObservation? {
        if (value == null) return null
        require(expectedVersion == version) { "Metric version changed" }
        return MetricObservation(observationId, this, value, observedOn, source)
    }

    /** Re-resolve the current definition at commit. A version alone cannot distinguish competing edits. */
    fun validateForCommit(row: MetricObservation) {
        val reviewed = row.definition
        require(!archived && id == reviewed.id && spaceId == reviewed.spaceId) { "Metric unavailable" }
        require(version == reviewed.version && spec == reviewed.spec) { "Metric interpretation changed" }
    }
}
