package com.unravel.lifelab.nativeapp

import androidx.room.withTransaction
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.math.BigDecimal
import java.util.UUID

internal data class LinkedRecord(val related: RelatedRecord, val title: String)
internal data class LinkSnapshot(val visible: List<LinkedRecord>, val unavailableCount: Int)
internal typealias FinanceRelation = LinkedRecord

internal fun transactionRef(space: UUID, id: UUID) =
    RecordId.Domain(DomainRecordKind.FINANCE_TRANSACTION, space, id)

private fun RecordEdge.pair() = RecordLinkKey(parseRecordId(firstKey), parseRecordId(secondKey))

/** The local workspace shares notes, tasks and files. Additional restrictions apply in both directions. */
internal class SharedRecordLinks(
    internal val db: LifeDatabase,
    internal val space: UUID,
    private val permission: (UUID, RecordId) -> LinkAccess,
    private val personal: PersonalSpace?,
) {
    constructor(db: LifeDatabase, space: UUID, permission: PersonalPermission) : this(db, space, permission, null)

    private val dao = db.financeDao()

    internal fun access(id: RecordId): LinkAccess = permission(space, id)

    init {
        require(personal == PersonalSpace.entries.singleOrNull { it.id == space }) { "Wrong workspace" }
    }

    private fun RecordId.Domain.inScope() = spaceId == space &&
        ((kind == DomainRecordKind.FINANCE_TRANSACTION) == (personal == null))

    private suspend fun active(kind: LifecycleKind, id: Long): Boolean {
        val guard = CollectionGuard(db.lifecycleDao())
        val position = guard.find(LifecycleKey(kind, id.toString()))?.position ?: return false
        return position.isActive() && guard.eligible(kind, position.parentId)
    }

    internal suspend fun title(id: RecordId, write: Boolean = false): String? {
        if (personal != null && !permission(space, personal.ref).permits(write)) return null
        if (!access(id).permits(write)) return null
        return when (id) {
            is RecordId.Note -> if (active(LifecycleKind.NOTE, id.id)) dao.noteTitle(id.id) else null
            is RecordId.Task -> if (active(LifecycleKind.TASK, id.id)) dao.taskTitle(id.id) else null
            is RecordId.File -> db.storedFileDao().getFile(id.id)?.displayName
            is RecordId.Domain -> {
                if (!id.inScope()) return null
                if (personal != null) return personalTitle(id, write)
                val row = dao.current(space, id.id)?.takeUnless { it.voided } ?: return null
                row.memo?.takeIf { it.isNotBlank() } ?: with(row.entry) {
                    val amount = BigDecimal.valueOf(amountMinor, FinanceLedger.scale(currency))
                    "$kind $amount $currency"
                }
            }
            is RecordId.Space -> personal?.takeIf { it.ref == id }?.title
        }
    }

    private suspend fun personalTitle(id: RecordId.Domain, write: Boolean): String? {
        if (id.kind == DomainRecordKind.METRIC_DEFINITION || id.kind == DomainRecordKind.METRIC_OBSERVATION) {
            val metrics = MetricRepository(db, space, permission).snapshot()
            if (id.kind == DomainRecordKind.METRIC_DEFINITION) {
                return metrics.definitions.singleOrNull { it.id == id.id && !it.archived }?.name
            }
            val reading = metrics.observations.singleOrNull { it.id == id.id } ?: return null
            val definition = RecordId.Domain(DomainRecordKind.METRIC_DEFINITION, space, reading.definition.id)
            if (!permission(space, definition).permits(write) ||
                metrics.definitions.none { it.id == definition.id && !it.archived }) return null
            return reading.definition.name
        }
        val record = db.personalDao().current(space, id.id)?.record() ?: return null
        if (!record.active || record.entry.ref != id) return null
        val parent = record.entry.detail.parent
        if (parent != null && title(parent, write) == null) return null
        return record.entry.title
    }

    fun observe(origin: RecordId): Flow<List<FinanceRelation>> = observeState(origin).map { it.visible }

    fun observeState(origin: RecordId, include: (RecordId) -> Boolean = { true }): Flow<LinkSnapshot> =
        db.invalidationTracker.createFlow("record_edges", "finance_revisions", "notes", "tasks",
            "stored_files", "note_folders", "task_lists", "personal_revisions", "personal_batches",
            "metric_display", "metric_readings").map { snapshot(origin, include) }

    suspend fun relatedTo(origin: RecordId): List<FinanceRelation> = snapshot(origin).visible

    internal suspend fun snapshot(origin: RecordId, include: (RecordId) -> Boolean = { true }): LinkSnapshot = db.withTransaction {
        if (title(origin) == null) return@withTransaction LinkSnapshot(emptyList(), 0)
        val rows = dao.connected(space, origin.orderKey)
        var unavailable = 0
        val visible = rows.mapNotNull { edge ->
            val pair = edge.pair()
            val target = requireNotNull(pair.other(origin))
            if (!include(target)) return@mapNotNull null
            val label = title(target)
            if (label == null && permission(space, target).readable && recoverable(target)) unavailable++
            label?.let { FinanceRelation(RelatedRecord(edge.id, target), it) }
        }
        LinkSnapshot(visible, unavailable)
    }

    // Reveal no titles or identifiers for inactive records. A denied parent also hides its dependents.
    private suspend fun recoverable(target: RecordId): Boolean = when (target) {
        is RecordId.Note, is RecordId.Task -> true
        is RecordId.Domain -> if (personal == null || !target.inScope()) false else {
            val row = db.personalDao().current(space, target.id)?.record()
            val parent = row?.entry?.detail?.parent
            row?.entry?.ref == target && (parent == null || permission(space, parent).readable)
        }
        else -> false
    }

    suspend fun link(a: RecordId, b: RecordId, newId: UUID = UUID.randomUUID()): UUID =
        db.withTransaction { attach(a, b, newId, null, System.currentTimeMillis()) }

    private suspend fun writable(a: RecordId, b: RecordId): RecordLinkKey {
        val pair = RecordLinkKey.of(a, b)
        for (endpoint in listOf(a, b)) {
            if (endpoint is RecordId.Domain) require(endpoint.inScope()) { "Wrong record scope" }
        }
        require(personal != null || a !is RecordId.Domain || b !is RecordId.Domain) { "Link one posting to a local record" }
        if (title(a, write = true) == null || title(b, write = true) == null) {
            throw SecurityException("Link change unavailable")
        }
        return pair
    }

    // Called inside the same transaction as the posting, or by link() above.
    internal suspend fun attach(a: RecordId, b: RecordId, newId: UUID, batchId: UUID?, time: Long): UUID {
        val pair = writable(a, b)
        val old = dao.edge(space, pair.first.orderKey, pair.second.orderKey)
        val graph = if (old == null) RecordLinks() else RecordLinks().link(a, b, old.id, ::access)
        val next = graph.link(a, b, newId, ::access)
        if (next === graph) return requireNotNull(old).id
        val transaction = (pair.first as? RecordId.Domain)?.takeIf { it.kind == DomainRecordKind.FINANCE_TRANSACTION }?.id
        require(batchId == null || transaction != null || personal != null)
        // The global primary key also reserves every retired UUID across reopens.
        dao.addEdge(RecordEdge(newId, space, transaction, pair.first.orderKey, pair.second.orderKey, time, batchId))
        return newId
    }

    suspend fun unlink(a: RecordId, b: RecordId, expectedId: UUID) = db.withTransaction {
        val pair = writable(a, b)
        val old = dao.edge(space, pair.first.orderKey, pair.second.orderKey)
            ?: return@withTransaction
        RecordLinks().link(a, b, old.id, ::access).unlink(a, b, expectedId, ::access)
        check(dao.retire(space, expectedId, System.currentTimeMillis()) == 1)
    }

    internal suspend fun verifyOriginal(spaceBatch: UUID, selected: Map<UUID, Set<RecordId>>) {
        val original = dao.originalEdges(space, spaceBatch)
        require(original.all { it.live == true } && original.size == selected.values.sumOf { it.size })
        for (edge in original) {
            val id = requireNotNull(edge.transactionId)
            val source = transactionRef(space, id)
            val other = requireNotNull(edge.pair().other(source))
            require(other in selected.getValue(id))
            writable(source, other)
        }
    }
}
