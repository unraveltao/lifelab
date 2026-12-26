package com.unravel.lifelab.nativeapp

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import androidx.room.withTransaction
import com.google.gson.JsonArray
import com.google.gson.JsonParser
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.LocalDate
import java.util.UUID

@Entity(tableName = "metric_versions", primaryKeys = ["spaceId", "id", "version"])
internal data class MetricVersion(
    val spaceId: UUID,
    val id: UUID,
    val version: Int,
    val name: String,
    val kind: String,
    val unit: String? = null,
    val firstName: String? = null,
    val secondName: String? = null,
    val choices: String? = null,
) {
    fun definition(): MetricDefinition {
        val spec = when (kind) {
            "numeric" -> MetricSpec.Numeric(unit)
            "pair" -> MetricSpec.Pair(requireNotNull(firstName), requireNotNull(secondName), requireNotNull(unit))
            "minutes" -> MetricSpec.Minutes
            "text" -> MetricSpec.Text
            "ordinal" -> MetricSpec.Ordinal(JsonParser.parseString(requireNotNull(choices)).asJsonArray.map { it.asString })
            else -> error("Unknown metric type")
        }
        return MetricDefinition(id, spaceId, name, spec, version)
    }
}

internal fun MetricDefinition.storedVersion(): MetricVersion = when (val type = spec) {
    is MetricSpec.Numeric -> MetricVersion(spaceId, id, version, name, "numeric", type.unit)
    is MetricSpec.Pair -> MetricVersion(spaceId, id, version, name, "pair", type.unit, type.first, type.second)
    MetricSpec.Minutes -> MetricVersion(spaceId, id, version, name, "minutes")
    MetricSpec.Text -> MetricVersion(spaceId, id, version, name, "text")
    is MetricSpec.Ordinal -> MetricVersion(spaceId, id, version, name, "ordinal",
        choices = JsonArray().apply { type.options.forEach { add(it) } }.toString())
}

@Entity(
    tableName = "metric_display", primaryKeys = ["spaceId", "id"],
    indices = [Index(value = ["spaceId", "id", "version"])],
    foreignKeys = [
        ForeignKey(entity = MetricVersion::class, parentColumns = ["spaceId", "id", "version"],
            childColumns = ["spaceId", "id", "version"]),
    ],
)
internal data class MetricDisplay(
    val spaceId: UUID, val id: UUID, val version: Int, val name: String, val pinOrder: Int?, val archived: Boolean,
    @ColumnInfo(defaultValue = "'TREND'") val icon: String = MetricIcon.TREND.name,
    @ColumnInfo(defaultValue = "'LATEST'") val overview: String = MetricOverview.LATEST.name,
)

private fun MetricDefinition.displayRow() =
    MetricDisplay(spaceId, id, version, name, pinOrder, archived, icon.name, overview.name)

@Entity(
    tableName = "metric_readings", primaryKeys = ["spaceId", "id"],
    indices = [Index(value = ["spaceId", "definitionId", "version"])],
    foreignKeys = [
        ForeignKey(entity = MetricVersion::class, parentColumns = ["spaceId", "id", "version"],
            childColumns = ["spaceId", "definitionId", "version"]),
    ],
)
internal data class MetricReading(
    val spaceId: UUID, val id: UUID, val definitionId: UUID, val version: Int,
    val name: String, val pinOrder: Int?, val observedOn: LocalDate, val source: String,
    val firstValue: String, val secondValue: String?,
) {
    fun observation(original: MetricDefinition): MetricObservation {
        require(original.spaceId == spaceId && original.id == definitionId && original.version == version)
        val value = when (val spec = original.spec) {
            is MetricSpec.Numeric -> MetricValue.Numeric(firstValue.toBigDecimal(), spec.unit)
            is MetricSpec.Pair -> MetricValue.Pair(firstValue.toBigDecimal(), requireNotNull(secondValue).toBigDecimal(), spec.unit)
            MetricSpec.Minutes -> MetricValue.Minutes(firstValue.toLong())
            MetricSpec.Text -> MetricValue.Text(firstValue)
            is MetricSpec.Ordinal -> MetricValue.Ordinal(firstValue)
        }
        return MetricObservation(id, original.display(name, pinOrder), value, observedOn, source)
    }
}

internal fun MetricObservation.storedReading(): MetricReading {
    // BigDecimal.toString round-trips the unscaled value and scale, including negative scales.
    val first = when (val v = value) {
        is MetricValue.Numeric -> v.number.toString()
        is MetricValue.Pair -> v.first.toString()
        is MetricValue.Minutes -> v.count.toString()
        is MetricValue.Text -> v.raw
        is MetricValue.Ordinal -> v.label
    }
    return MetricReading(definition.spaceId, id, definition.id, definition.version, definition.name,
        definition.pinOrder, observedOn, source, first, (value as? MetricValue.Pair)?.second?.toString())
}

@Dao
internal interface MetricDao {
    @Insert suspend fun addVersion(row: MetricVersion)
    @Insert suspend fun addDisplay(row: MetricDisplay)
    @Update suspend fun updateDisplay(row: MetricDisplay): Int
    @Insert suspend fun addReading(row: MetricReading)

    @Query("SELECT * FROM metric_versions WHERE spaceId=:space ORDER BY id, version")
    suspend fun versions(space: UUID): List<MetricVersion>

    @Query("SELECT * FROM metric_display WHERE spaceId=:space ORDER BY pinOrder IS NULL, pinOrder, id")
    suspend fun displays(space: UUID): List<MetricDisplay>

    @Query("SELECT * FROM metric_readings WHERE spaceId=:space")
    suspend fun allReadings(space: UUID): List<MetricReading>

    @Query("""SELECT r.* FROM metric_readings r WHERE r.spaceId=:space AND NOT EXISTS (
        SELECT 1 FROM personal_targets t JOIN personal_batches b ON b.spaceId=t.spaceId AND b.id=t.batchId
        WHERE t.spaceId=r.spaceId AND t.readingId=r.id AND b.undoneAt IS NOT NULL)
        ORDER BY r.observedOn, r.id""")
    suspend fun readings(space: UUID): List<MetricReading>
}

internal data class MetricSnapshot(
    val definitions: List<MetricDefinition>,
    val observations: List<MetricObservation>,
)

internal class MetricRepository(
    private val db: LifeDatabase, private val spaceId: UUID, private val permission: PersonalPermission? = null,
) {
    private val dao = db.metricDao()
    private val personal = PersonalSpace.entries.singleOrNull { it.id == spaceId }

    private fun allowed(kind: DomainRecordKind, id: UUID, write: Boolean = false): Boolean {
        val owner = personal ?: return true
        return owner.allows(permission ?: return false, owner.domain(kind, id), write)
    }

    private suspend fun versions() = dao.versions(spaceId).associate { (it.id to it.version) to it.definition() }

    private suspend fun current(versions: Map<Pair<UUID, Int>, MetricDefinition>) =
        dao.displays(spaceId).map { row ->
            versions.getValue(row.id to row.version).display(
                row.name, row.pinOrder, MetricIcon.valueOf(row.icon), MetricOverview.valueOf(row.overview),
            ).archive(row.archived)
        }

    fun observe(): Flow<MetricSnapshot> =
        db.invalidationTracker.createFlow("metric_versions", "metric_display", "metric_readings", "personal_batches")
            .map { snapshot() }

    suspend fun snapshot(): MetricSnapshot = db.withTransaction {
        val versions = versions()
        val definitions = current(versions).filter { allowed(DomainRecordKind.METRIC_DEFINITION, it.id) }
        val readable = definitions.mapTo(hashSetOf()) { it.id }
        MetricSnapshot(definitions, dao.readings(spaceId).filter {
            it.definitionId in readable && allowed(DomainRecordKind.METRIC_OBSERVATION, it.id)
        }.map {
            it.observation(versions.getValue(it.definitionId to it.version))
        })
    }

    suspend fun saveDefinition(next: MetricDefinition, expected: MetricDefinition? = null) = db.withTransaction {
        require(next.spaceId == spaceId)
        if (!allowed(DomainRecordKind.METRIC_DEFINITION, next.id, true)) throw SecurityException("Metric unavailable")
        val old = current(versions()).singleOrNull { it.id == next.id }
        require(old?.displayRow() == expected?.displayRow() && old?.spec == expected?.spec) { "Stale definition" }
        require(next.version == (old?.revise(next.spec)?.version ?: 1)) { "Invalid metric version" }
        if (old?.version != next.version) dao.addVersion(next.storedVersion())
        if (old == null) dao.addDisplay(next.displayRow()) else check(dao.updateDisplay(next.displayRow()) == 1)
    }

    /** Compare the displayed order as a unit before renumbering. Never touch historical versions or readings. */
    suspend fun movePin(expected: List<MetricDefinition>, id: UUID, step: Int) = db.withTransaction {
        require(step == -1 || step == 1)
        val pins = current(versions()).filter { it.visibleOnOverview }.toMutableList()
        require(pins.map { it.displayRow() } == expected.map { it.displayRow() }) { "Stale pin order" }
        val from = pins.indexOfFirst { it.id == id }
        require(from >= 0 && from + step in pins.indices)
        pins.add(from + step, pins.removeAt(from))
        for ((index, metric) in pins.withIndex()) {
            if (!allowed(DomainRecordKind.METRIC_DEFINITION, metric.id, true)) throw SecurityException("Metric unavailable")
            if (metric.pinOrder != index) check(dao.updateDisplay(metric.display(metric.name, index).displayRow()) == 1)
        }
    }

    suspend fun record(row: MetricObservation?) {
        if (row == null) return
        db.withTransaction {
            require(row.definition.spaceId == spaceId)
            if (!allowed(DomainRecordKind.METRIC_DEFINITION, row.definition.id, true) ||
                !allowed(DomainRecordKind.METRIC_OBSERVATION, row.id, true)) throw SecurityException("Metric unavailable")
            val definition = requireNotNull(current(versions()).singleOrNull { it.id == row.definition.id })
            definition.validateForCommit(row)
            dao.addReading(row.storedReading())
        }
    }
}
