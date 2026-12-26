package com.unravel.lifelab.nativeapp

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.migration.Migration
import androidx.room.withTransaction
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import java.math.BigDecimal
import java.math.RoundingMode
import java.security.MessageDigest
import java.time.LocalDate
import java.util.UUID

@Entity(tableName = "insights_note_receipts")
internal data class InsightsNoteReceipt(
    @PrimaryKey val requestKey: String,
    val noteId: Long,
    val createdAt: Long,
)

@Dao
internal interface InsightsNoteReceiptDao {
    @Query("SELECT * FROM insights_note_receipts WHERE requestKey = :requestKey")
    suspend fun byKey(requestKey: String): InsightsNoteReceipt?

    @Insert
    suspend fun insert(receipt: InsightsNoteReceipt)

    @Query("DELETE FROM insights_note_receipts WHERE requestKey = :requestKey")
    suspend fun delete(requestKey: String)
}

internal object InsightsMigration12To13 : Migration(12, 13) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `insights_note_receipts` (" +
                "`requestKey` TEXT NOT NULL, `noteId` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, " +
                "PRIMARY KEY(`requestKey`))"
        )
    }
}

internal data class InsightMetric(
    val key: String,
    val name: String,
    val kind: TraceInsights.Kind,
    val definition: TraceInsights.Definition,
    val unitLabel: String? = null,
)

internal data class InsightCatalog(
    val metrics: List<InsightMetric>,
    val unsupported: List<String>,
)

internal data class InsightSourceLink(
    val metricKey: String,
    val sourceId: String,
    val record: RecordId.Domain,
)

internal data class InsightDayRow(
    val date: LocalDate,
    val firstText: String,
    val secondText: String,
    val firstPresent: Boolean,
    val secondPresent: Boolean,
    val firstLinks: List<InsightSourceLink>,
    val secondLinks: List<InsightSourceLink>,
    val matched: Boolean,
)

internal data class InsightComparison(
    val space: PersonalSpace?,
    val window: TraceInsights.DateWindow,
    val previousWindow: TraceInsights.DateWindow,
    val firstMetric: InsightMetric?,
    val secondMetric: InsightMetric?,
    val current: List<InsightDayRow>,
    val previous: List<InsightDayRow>,
    val matchedCurrent: Int,
    val incompleteCurrent: Int,
    val matchedPrevious: Int,
    val incompletePrevious: Int,
    val unavailable: String? = null,
) {
    val hasData: Boolean get() = current.any { it.firstPresent || it.secondPresent }

    val allLinks: List<InsightSourceLink>
        get() = (current + previous).flatMap { it.firstLinks + it.secondLinks }
            .distinctBy { it.metricKey to it.sourceId }
            .sortedWith(compareBy({ it.metricKey }, { it.sourceId }))
}

internal data class InsightsState(
    val catalog: InsightCatalog,
    val comparison: InsightComparison?,
)

internal class InsightsRepository(
    private val db: LifeDatabase,
    private val personalState: PersonalState,
    private val space: PersonalSpace?,
) {
    private val spaces = if (space == null) PersonalSpace.entries.toList() else listOf(space)
    private val receipts = db.insightsDao()
    private val permittedSpaceIds = spaces.map { it.id }.toSet()
    private fun owner(id: UUID) = spaces.single { it.id == id }
    private fun links(id: UUID) = personalState.repository(owner(id)).links
    private fun merge(a: MetricSnapshot, b: MetricSnapshot) = MetricSnapshot(a.definitions + b.definitions, a.observations + b.observations)
    fun observe(): Flow<MetricSnapshot> = if (space != null) personalState.repository(space).metrics.observe()
        else combine(personalState.repository(PersonalSpace.HEALTH).metrics.observe(), personalState.repository(PersonalSpace.MENTAL).metrics.observe(), ::merge)
    suspend fun snapshot(): MetricSnapshot = spaces.map { personalState.repository(it).metrics.snapshot() }.reduce(::merge)

    suspend fun state(
        snapshot: MetricSnapshot,
        firstKey: String?,
        secondKey: String?,
        days: Int,
        today: LocalDate,
    ): InsightsState {
        val permitted = permittedObservations(snapshot)
        val catalog = buildCatalog(snapshot, permitted)
        val comparison = if (firstKey != null && secondKey != null) {
            compare(snapshot, permitted, catalog, firstKey, secondKey, days, today)
        } else null
        return InsightsState(catalog, comparison)
    }

    suspend fun saveAsNote(comparison: InsightComparison): Long? = db.withTransaction {
        if (comparison.space != space) return@withTransaction null
        val firstKey = comparison.firstMetric?.key ?: return@withTransaction null
        val secondKey = comparison.secondMetric?.key ?: return@withTransaction null
        val latestSnapshot = snapshot()
        val permitted = permittedObservations(latestSnapshot)
        val catalog = buildCatalog(latestSnapshot, permitted)
        val latest = compare(
            latestSnapshot, permitted, catalog, firstKey, secondKey,
            comparison.window.dayCount, comparison.window.end
        )
        if (latest.unavailable != null || !latest.hasData) return@withTransaction null
        require(requestKey(latest, noteTitle(latest), noteBody(latest)) == requestKey(comparison, noteTitle(comparison), noteBody(comparison))) { "Sources changed. Review the updated comparison before saving." }
        val title = noteTitle(latest)
        val body = noteBody(latest)
        val key = requestKey(latest, title, body)
        val sourceLinks = latest.allLinks
        run {
            val existing = receipts.byKey(key)
            if (existing != null) {
                val note = db.noteDao().byId(existing.noteId)
                if (note != null && note.lifecycle == LifecycleState.ACTIVE) {
                    return@withTransaction existing.noteId
                }
                return@withTransaction null
            }
            for (link in sourceLinks) {
                if (links(link.record.spaceId).title(link.record, write = true) == null) {
                    throw SecurityException("Source unavailable")
                }
            }
            val noteId = db.noteDao().insert(Note(title = title, body = body))
            val note = RecordId.Note(noteId)
            for (link in sourceLinks) links(link.record.spaceId).link(link.record, note)
            receipts.insert(InsightsNoteReceipt(key, noteId, System.currentTimeMillis()))
            noteId
        }
    }

    private suspend fun permittedObservations(snapshot: MetricSnapshot): List<MetricObservation> {
        val current = snapshot.definitions.filter { !it.archived && it.spaceId in permittedSpaceIds }.associateBy { it.spaceId to it.id }
        val result = ArrayList<MetricObservation>()
        for (obs in snapshot.observations) {
            val def = current[obs.definition.spaceId to obs.definition.id] ?: continue
            if (obs.definition.version != def.version || obs.definition.spec != def.spec) continue
            val record = RecordId.Domain(DomainRecordKind.METRIC_OBSERVATION, def.spaceId, obs.id)
            if (links(def.spaceId).title(record) != null) result += obs
        }
        return result
    }

    private fun buildCatalog(snapshot: MetricSnapshot, permitted: List<MetricObservation>): InsightCatalog {
        val current = snapshot.definitions.filter { !it.archived && it.spaceId in permittedSpaceIds }.associateBy { it.spaceId to it.id }
        val supported = ArrayList<InsightMetric>()
        val unsupported = ArrayList<String>()
        for (def in current.values) {
            when (def.spec) {
                is MetricSpec.Numeric -> supported += numericMetric(def, permitted)
                MetricSpec.Minutes -> supported += minutesMetric(def)
                is MetricSpec.Ordinal -> {
                    val key = metricKey(def)
                    supported += InsightMetric(
                        key, metricLabel(def), TraceInsights.Kind.CATEGORICAL,
                        TraceInsights.Definition.Categorical(
                            key, def.version, TraceInsights.CategoricalSelection.SINGLE
                        )
                    )
                }
                is MetricSpec.Pair -> unsupported += "${def.name} (pair not imported)"
                MetricSpec.Text -> unsupported += "${def.name} (text not imported)"
            }
        }
        return InsightCatalog(supported.sortedBy { it.name }, unsupported.sorted())
    }

    private fun numericMetric(def: MetricDefinition, permitted: List<MetricObservation>): InsightMetric {
        val spec = def.spec as MetricSpec.Numeric
        var precision = 0
        for (obs in permitted) {
            if (obs.definition.id != def.id || obs.definition.spaceId != def.spaceId || obs.definition.version != def.version) continue
            val number = (obs.value as? MetricValue.Numeric)?.number ?: continue
            precision = maxOf(precision, number.stripTrailingZeros().scale().coerceAtLeast(0))
        }
        val unit = unitFor(spec.unit)
        val key = metricKey(def)
        return InsightMetric(
            key, metricLabel(def), TraceInsights.Kind.NUMERIC,
            TraceInsights.Definition.Numeric(
                key, def.version, unit, TraceInsights.Reducer.MEAN, precision, RoundingMode.HALF_UP
            ),
            unit.code
        )
    }

    private fun minutesMetric(def: MetricDefinition): InsightMetric {
        val key = metricKey(def)
        return InsightMetric(
            key, metricLabel(def), TraceInsights.Kind.NUMERIC,
            TraceInsights.Definition.Numeric(
                key, def.version, TraceInsights.Unit.Plain("min"),
                TraceInsights.Reducer.MEAN, 0, RoundingMode.HALF_UP
            ),
            "min"
        )
    }

    private fun metricKey(def: MetricDefinition): String = "${def.spaceId}:${def.id}@${def.version}"
    private fun metricLabel(def: MetricDefinition) = if (space == null) "${owner(def.spaceId).title}: ${def.name}" else def.name

    private fun unitFor(unit: String?): TraceInsights.Unit.Plain =
        TraceInsights.Unit.Plain(unit ?: "unitless")

    private fun compare(
        snapshot: MetricSnapshot,
        permitted: List<MetricObservation>,
        catalog: InsightCatalog,
        firstKey: String,
        secondKey: String,
        days: Int,
        today: LocalDate,
    ): InsightComparison {
        val window = TraceInsights.DateWindow(today.minusDays((days - 1).toLong()), today)
        val previous = TraceInsights.previousWeekWindow(window)
        val first = catalog.metrics.firstOrNull { it.key == firstKey }
        val second = catalog.metrics.firstOrNull { it.key == secondKey }
        if (first == null || second == null || firstKey == secondKey) {
            return InsightComparison(
                space, window, previous, first, second, emptyList(), emptyList(),
                0, 0, 0, 0, "Select two different permitted numeric or ordinal metrics."
            )
        }
        val scope = TraceInsights.Scope(space?.id?.toString() ?: "explicit-both-personal-spaces")
        val records = sourceRecords(snapshot, permitted)
        val auth = TraceInsights.Authorization(
            scope, records.map { it.sourceId }.distinct().associateWith { TraceInsights.Access.AUTHORIZED }
        )
        val traceSnapshot = TraceInsights.Snapshot(scope, records)
        val traceCatalog = TraceInsights.Catalog.of(catalog.metrics.map { it.definition })
        val currentFirst = runCatching { project(first, scope, auth, traceSnapshot, traceCatalog, window) }
        val currentSecond = runCatching { project(second, scope, auth, traceSnapshot, traceCatalog, window) }
        val prevFirst = runCatching { project(first, scope, auth, traceSnapshot, traceCatalog, previous) }
        val prevSecond = runCatching { project(second, scope, auth, traceSnapshot, traceCatalog, previous) }
        val failure = listOf(currentFirst, currentSecond, prevFirst, prevSecond)
            .firstOrNull { it.isFailure }?.exceptionOrNull()
        if (failure != null) {
            val message = if (failure is TraceInsights.X && failure.code == TraceInsights.E.AMBIGUOUS_ORDERING) {
                "Unavailable: conflicting values on the same date."
            } else "Unavailable: ${failure.message ?: "invalid data"}"
            return InsightComparison(
                space, window, previous, first, second, emptyList(), emptyList(),
                0, 0, 0, 0, message
            )
        }
        val currentAlignment = TraceInsights.align(currentFirst.getOrThrow(), currentSecond.getOrThrow())
        val previousAlignment = TraceInsights.align(prevFirst.getOrThrow(), prevSecond.getOrThrow())
        return InsightComparison(
            space, window, previous, first, second,
            rows(currentAlignment, first, second), rows(previousAlignment, first, second),
            currentAlignment.matchedCount, currentAlignment.incompleteCount,
            previousAlignment.matchedCount, previousAlignment.incompleteCount
        )
    }

    private fun project(
        metric: InsightMetric,
        scope: TraceInsights.Scope,
        auth: TraceInsights.Authorization,
        snapshot: TraceInsights.Snapshot,
        catalog: TraceInsights.Catalog,
        window: TraceInsights.DateWindow,
    ): TraceInsights.Projection = when (metric.kind) {
        TraceInsights.Kind.NUMERIC -> TraceInsights.projectNumeric(
            scope, auth, listOf(snapshot), catalog, metric.key, window
        )
        TraceInsights.Kind.CATEGORICAL -> TraceInsights.projectCategorical(
            scope, auth, listOf(snapshot), catalog, metric.key, window
        )
    }

    private fun rows(
        alignment: TraceInsights.Alignment,
        first: InsightMetric,
        second: InsightMetric,
    ): List<InsightDayRow> = alignment.all.map { day ->
        InsightDayRow(
            date = day.date,
            firstText = formatObservation(day.first, first),
            secondText = formatObservation(day.second, second),
            firstPresent = day.first != null,
            secondPresent = day.second != null,
            firstLinks = linksFor(day.first, first),
            secondLinks = linksFor(day.second, second),
            matched = day.isMatched
        )
    }

    private fun linksFor(
        observation: TraceInsights.DayObservation?,
        metric: InsightMetric,
    ): List<InsightSourceLink> {
        val sourceIds = when (observation) {
            is TraceInsights.DayObservation.Numeric -> observation.point.sourceIds
            is TraceInsights.DayObservation.Categorical -> observation.point.sourceIds
            null -> emptyList()
        }
        return sourceIds.mapNotNull { sourceId ->
            val parts = sourceId.split(":", limit = 2)
            if (parts.size != 2) return@mapNotNull null
            val sid = runCatching { UUID.fromString(parts[0]) }.getOrNull() ?: return@mapNotNull null
            val id = runCatching { UUID.fromString(parts[1]) }.getOrNull() ?: return@mapNotNull null
            if (sid !in permittedSpaceIds) return@mapNotNull null
            InsightSourceLink(
                metric.key, sourceId,
                RecordId.Domain(DomainRecordKind.METRIC_OBSERVATION, sid, id)
            )
        }
    }

    private fun formatObservation(
        observation: TraceInsights.DayObservation?,
        metric: InsightMetric,
    ): String = when (observation) {
        null -> "Missing"
        is TraceInsights.DayObservation.Numeric -> {
            val value = observation.point.value.toPlainString()
            val unit = metric.unitLabel
            if (unit == null || unit == "unitless") value else "$value $unit"
        }
        is TraceInsights.DayObservation.Categorical -> observation.point.label
    }

    private fun sourceRecords(
        snapshot: MetricSnapshot,
        permitted: List<MetricObservation>,
    ): List<TraceInsights.SourceRecord> {
        val current = snapshot.definitions.filter { !it.archived && it.spaceId in permittedSpaceIds }.associateBy { it.spaceId to it.id }
        val records = ArrayList<TraceInsights.SourceRecord>()
        for (obs in permitted) {
            val def = current[obs.definition.spaceId to obs.definition.id] ?: continue
            if (obs.definition.version != def.version || obs.definition.spec != def.spec) continue
            val value = when (val spec = def.spec) {
                is MetricSpec.Numeric -> {
                    val numeric = obs.value as? MetricValue.Numeric ?: continue
                    TraceInsights.Value.Numeric(numeric.number, unitFor(spec.unit))
                }
                MetricSpec.Minutes -> {
                    val minutes = obs.value as? MetricValue.Minutes ?: continue
                    TraceInsights.Value.Numeric(
                        BigDecimal.valueOf(minutes.count), TraceInsights.Unit.Plain("min")
                    )
                }
                is MetricSpec.Ordinal -> {
                    val ordinal = obs.value as? MetricValue.Ordinal ?: continue
                    TraceInsights.Value.Label(ordinal.label)
                }
                else -> continue
            }
            records += TraceInsights.SourceRecord(
                sourceId = "${def.spaceId}:${obs.id}",
                metricId = metricKey(def),
                day = obs.observedOn,
                revision = def.version,
                provenance = obs.source,
                observedAt = null,
                value = value
            )
        }
        return records
    }

    private fun noteTitle(c: InsightComparison): String =
        "Insights ${c.firstMetric?.name ?: "Metric"} vs ${c.secondMetric?.name ?: "Metric"} ${c.window.start} to ${c.window.end}"

    private fun noteBody(c: InsightComparison): String = buildString {
        appendLine("${space?.title ?: "Health and Mental"} insights")
        appendLine("Current window: ${c.window.start} to ${c.window.end} - ${c.matchedCurrent} matched, ${c.incompleteCurrent} incomplete")
        appendLine("Previous window: ${c.previousWindow.start} to ${c.previousWindow.end} - ${c.matchedPrevious} matched, ${c.incompletePrevious} incomplete")
        appendLine()
        appendLine("Date | ${c.firstMetric?.name ?: "First"} | ${c.secondMetric?.name ?: "Second"}")
        for (row in c.current) appendLine("${row.date} | ${row.firstText} | ${row.secondText}")
        appendLine()
        appendLine("Sources:")
        for (link in c.allLinks) appendLine("${link.metricKey} ${link.sourceId}")
    }

    private fun requestKey(c: InsightComparison, title: String, body: String): String {
        val raw = buildString {
            appendLine(space?.name ?: "BOTH")
            appendLine(c.window.start)
            appendLine(c.window.end)
            appendLine(c.firstMetric?.key ?: "")
            appendLine(c.secondMetric?.key ?: "")
            appendLine(title)
            appendLine(body)
            for (link in c.allLinks) appendLine("${link.metricKey}=${link.sourceId}")
        }
        return MessageDigest.getInstance("SHA-256")
            .digest(raw.toByteArray())
            .joinToString("") { "%02x".format(it) }
    }
}
