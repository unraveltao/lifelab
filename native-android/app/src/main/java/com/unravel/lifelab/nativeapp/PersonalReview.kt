package com.unravel.lifelab.nativeapp

import com.unravel.lifelab.nativeapp.ImportReview.Commit
import com.unravel.lifelab.nativeapp.ImportReview.Draft
import com.unravel.lifelab.nativeapp.ImportReview.Item
import com.unravel.lifelab.nativeapp.ImportReview.Receipt
import java.time.DateTimeException
import java.util.Collections
import java.util.UUID

/** Pin both the reviewed interpretation and the display at recording time. */
internal data class PersonalMeasurement(val version: MetricVersion, val reading: MetricReading) : PersonalFact {
    override val ref get() = RecordId.Domain(DomainRecordKind.METRIC_OBSERVATION, reading.spaceId, reading.id)

    fun observation(): MetricObservation = reading.observation(version.definition())

    init {
        require(version.name == reading.name)
        require(version.kind != "numeric" || !version.unit.isNullOrBlank()) { "Missing measurement unit" }
        val row = observation()
        require(row.storedReading() == reading && row.definition.storedVersion() == version)
    }

    companion object {
        fun from(row: MetricObservation) = PersonalMeasurement(row.definition.storedVersion(), row.storedReading())
    }
}

internal data class PersonalDraft(val fact: PersonalFact?, val links: Set<RecordId> = emptySet())

internal fun MetricReading.fingerprint() = copy(id = UUID(0, 0), name = "", pinOrder = null)

internal data class PersonalItem(
    val fact: PersonalFact, val links: Set<RecordId>, val parentRevision: Long?,
) {
    val parent get() = (fact as? PersonalEntry)?.detail?.parent
}

internal typealias PersonalPreview = ImportReview.Preview<PersonalItem>
internal data class PersonalProvenance(val session: ImportReview.Session, val key: String, val externalId: String?)
internal data class PersonalReceipt(
    val session: ImportReview.Session, val revisions: Map<UUID, Long>, val committedAt: Long, val undoneAt: Long?,
)

/** The mapper supplies explicit column choices. A partial row remains reviewable but cannot be selected. */
internal fun ReviewTable.personalDrafts(
    externalIdColumn: Int?, mapFact: (Map<String, String>) -> PersonalFact?,
): List<Draft<PersonalDraft>> {
    require(externalIdColumn == null || externalIdColumn in headers.indices)
    return rows.mapIndexed { index, row ->
        val key = (sheet?.let { "$it/" } ?: "") + (index + 1)
        val external = externalIdColumn?.let { row[it].ifEmpty { null } }
        val fact = try {
            mapFact(headers.zip(row).toMap())
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: DateTimeException) {
            null
        }
        Draft(key, PersonalDraft(fact), external)
    }
}

internal fun PersonalSpace.importReview(
    current: Map<UUID, PersonalRecord>, proposed: Set<UUID> = emptySet(),
): ImportReview<PersonalDraft, PersonalItem> = ImportReview(
    id, name,
    normalize = { draft ->
        val fact = requireNotNull(draft.fact) { "Incomplete fact" }
        val parent = (fact as? PersonalEntry)?.detail?.parent
        val expected = if (parent == null || parent.id in proposed) null else {
            val record = requireNotNull(current[parent.id]) { "Missing dependency" }
            require(record.active && record.entry.ref == parent) { "Unavailable dependency" }
            record.revision
        }
        PersonalItem(fact, Collections.unmodifiableSet(LinkedHashSet(draft.links)), expected)
    },
    targetId = { it.fact.ref.id },
    fingerprint = {
        when (val fact = it.fact) {
            is PersonalEntry -> fact.copy(id = UUID(0, 0))
            is PersonalMeasurement -> fact.reading.fingerprint()
        }
    },
    validate = { item ->
        require(item.fact.ref.spaceId == id) { "Wrong personal space" }
        require(item.links.all { it is RecordId.Note || it is RecordId.Task || it is RecordId.File })
        require(item.parent != item.fact.ref && (item.parent != null || item.parentRevision == null))
    },
)

internal fun validateDependencies(items: List<PersonalItem>, current: Map<UUID, PersonalRecord>) {
    val selected = items.mapTo(hashSetOf()) { it.fact.ref }
    for (item in items) {
        val parent = item.parent ?: continue
        if (item.parentRevision == null) {
            require(parent in selected) { "Select the related record" }
        } else {
            val record = requireNotNull(current[parent.id]) { "Missing dependency" }
            require(record.entry.ref == parent && record.active && record.revision == item.parentRevision) {
                "Related record changed"
            }
        }
    }
}

internal fun validateScales(scales: List<EmotionScale>) {
    val seen = mutableMapOf<Pair<UUID, Int>, EmotionScale>()
    for (scale in scales) {
        val prior = seen.put(scale.id to scale.version, scale)
        require(prior == null || prior == scale) { "Scale version changed" }
    }
}

/** Rebuild commands from revision one and the original edge IDs, including retired IDs and undone batches. */
internal class PersonalJournal(
    batches: List<PersonalBatch>, targets: List<PersonalTarget>, entries: Map<UUID, PersonalEntry>,
    measurements: Map<UUID, PersonalMeasurement>, edges: List<RecordEdge>,
) {
    private val byId = batches.associateBy { it.session.id }
    private val byBatch = targets.groupBy { it.batchId }
    val originals = edges.groupBy { it.batchId to it.firstKey }
    val receipts = batches.associate { batch ->
        val session = batch.session
        val items = byBatch.getValue(session.id).sortedBy { it.rowKey }.map { target ->
            check(target.namespace == session.namespace && target.spaceId == session.spaceId)
            val fact: PersonalFact = if (target.readingId == null) entries.getValue(target.id) else measurements.getValue(target.readingId)
            check(fact.ref.id == target.id && fact.ref.spaceId == target.spaceId)
            val links = originals[session.id to fact.ref.orderKey].orEmpty().map { parseRecordId(it.secondKey) }
            val value = PersonalItem(fact, Collections.unmodifiableSet(LinkedHashSet(links)), target.parentRevision)
            Item(target.rowKey, target.externalId, target.id, value, target.allowRepeat)
        }
        check(items.size == batch.itemCount)
        session.id to Receipt(Commit(session, Collections.unmodifiableList(items)),
            items.associate { it.id to 1L }, batch.undoneAt != null)
    }

    fun receipt(id: UUID): PersonalReceipt? {
        val batch = byId[id] ?: return null
        return PersonalReceipt(batch.session, receipts.getValue(id).revisions, batch.committedAt, batch.undoneAt)
    }

    fun history(current: Map<UUID, PersonalRecord>, replayId: UUID? = null) = receipts.values.map { prior ->
        if (prior.undone || prior.command.session.id == replayId) prior else {
            val items = prior.command.items.map { item ->
                val live = current[item.id]
                if (live == null) item else item.copy(value = item.value.copy(fact = live.entry))
            }
            Receipt(prior.command.copy(items = items), prior.revisions)
        }
    }
}
