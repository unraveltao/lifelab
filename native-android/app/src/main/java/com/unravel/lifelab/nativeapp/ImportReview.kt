package com.unravel.lifelab.nativeapp

import java.time.LocalDate
import java.time.format.DateTimeParseException
import java.util.Collections
import java.util.UUID

/** D and V must be immutable snapshots. The adapter defines normalization and duplicate equality. */
internal class ImportReview<D : Any, V : Any>(
    private val spaceId: UUID,
    private val domain: String,
    private val normalize: (D) -> V,
    private val targetId: (V) -> UUID,
    private val fingerprint: (V) -> Any,
    private val validate: (V) -> Unit = {},
) {
    enum class Source { MANUAL, CSV, XLSX, JSON, STRUCTURED }

    data class Session(
        val id: UUID,
        val spaceId: UUID,
        val domain: String,
        val source: Source,
        val namespace: String,
        val fileHash: String? = null,
        val version: Int = 1,
    )

    data class Draft<D>(val key: String, val payload: D, val externalId: String? = null)
    data class Row<V>(val key: String, val externalId: String?, val value: V?, val error: String?, val possibleDuplicate: Boolean)
    data class Preview<V>(val session: Session, val rows: List<Row<V>>)
    data class Item<V>(val key: String, val externalId: String?, val id: UUID, val value: V, val allowRepeat: Boolean)
    data class Commit<V>(val session: Session, val items: List<Item<V>>)
    class Receipt<V>(val command: Commit<V>, revisions: Map<UUID, Long>, val undone: Boolean = false) {
        val revisions: Map<UUID, Long> = Collections.unmodifiableMap(LinkedHashMap(revisions))

        init {
            require(command.items.isNotEmpty() && command.items.size == this.revisions.size)
            require(command.items.all { it.id in this.revisions } && this.revisions.values.all { it >= 0 })
        }

        fun copy(undone: Boolean) = Receipt(command, revisions, undone)
    }
    sealed interface Plan<V>
    data class Ready<V>(val command: Commit<V>) : Plan<V>
    data class Replay<V>(val receipt: Receipt<V>) : Plan<V>
    data class Current(val revision: Long, val active: Boolean = true, val hasDependents: Boolean = false)
    data class Undo(val session: Session, val expectedRevisions: Map<UUID, Long>)

    private fun inScope(s: Session) = s.spaceId == spaceId && s.domain == domain

    private fun checkSession(s: Session) {
        require(inScope(s) && domain.isNotBlank() && s.namespace.isNotBlank()) { "Invalid scope" }
        require(s.version == 1) { "Unsupported draft version" }
        if (s.source in setOf(Source.CSV, Source.JSON, Source.XLSX)) requireNotNull(s.fileHash)
        require(s.fileHash == null || s.fileHash.matches(Regex("[a-f0-9]{64}"))) { "Invalid file digest" }
    }

    // Receipts may be fetched by key. Include tombstones for target and stable source IDs.
    private inner class Known(session: Session, history: List<Receipt<V>>) {
        val ids = mutableSetOf<UUID>()
        val external = mutableSetOf<String>()
        val fingerprints = mutableSetOf<Any>()
        val fileRows = mutableSetOf<String>()

        init {
            for (receipt in history) {
                val prior = receipt.command.session
                if (!inScope(prior)) continue
                for (item in receipt.command.items) {
                    ids.add(item.id)
                    if (prior.namespace == session.namespace) item.externalId?.let { external.add(it) }
                    if (receipt.undone) continue
                    fingerprints.add(fingerprint(item.value))
                    if (session.fileHash != null && prior.fileHash == session.fileHash) fileRows.add(item.key)
                }
            }
        }
    }

    fun review(session: Session, drafts: List<Draft<D>>, history: List<Receipt<V>> = emptyList()): Preview<V> {
        checkSession(session)
        require(drafts.all { it.key.isNotBlank() } && drafts.distinctBy { it.key }.size == drafts.size)
        val known = Known(session, history)
        val externalCounts = drafts.mapNotNull { it.externalId }.groupingBy { it }.eachCount()
        val rows = drafts.map { draft ->
            val external = draft.externalId
            try {
                require(external == null || (external.isNotBlank() && external !in known.external &&
                    externalCounts[external] == 1)) { "Duplicate or invalid source ID" }
                val value = normalize(draft.payload)
                validate(value)
                require(targetId(value) !in known.ids) { "Target ID already used" }
                Row(draft.key, external, value, null, false)
            } catch (e: IllegalArgumentException) {
                Row<V>(draft.key, external, null, e.message ?: "Invalid draft", false)
            }
        }
        val counts = rows.mapNotNull { it.value?.let(fingerprint) }.groupingBy { it }.eachCount()
        val evaluated = rows.map { row ->
            val key = row.value?.let(fingerprint) ?: return@map row
            row.copy(possibleDuplicate = key in known.fingerprints || row.key in known.fileRows || counts.getValue(key) > 1)
        }
        return Preview(session, Collections.unmodifiableList(evaluated))
    }

    /** Only a trusted UI action supplies approval and per-row duplicate decisions. */
    fun confirm(
        preview: Preview<V>,
        selected: Set<String>,
        approved: Boolean,
        allowRepeat: Set<String> = emptySet(),
    ): Commit<V>? {
        if (!approved || selected.isEmpty()) return null
        checkSession(preview.session)
        val rows = preview.rows.filter { it.key in selected }.sortedBy { it.key }
        require(rows.map { it.key }.toSet() == selected && rows.size == selected.size) { "Unknown selection" }
        require(allowRepeat == rows.filter { it.possibleDuplicate }.map { it.key }.toSet()) { "Review duplicates" }
        val items = rows.map { row ->
            require(row.error == null)
            val value = requireNotNull(row.value) { "Incomplete selection" }
            Item(row.key, row.externalId, targetId(value), value, row.key in allowRepeat)
        }
        require(items.distinctBy { it.id }.size == items.size) { "Repeated target ID" }
        return Commit(preview.session, Collections.unmodifiableList(items))
    }

    /**
     * Run against current rows inside the future writer's transaction. No writes here.
     * validateBatch must check the projected whole ledger and any cross-row dependencies.
     */
    fun plan(command: Commit<V>, history: List<Receipt<V>>, validateBatch: (List<V>) -> Unit): Plan<V> {
        val session = command.session
        checkSession(session)
        val prior = history.filter { inScope(it.command.session) && it.command.session.id == session.id }
        if (prior.isNotEmpty()) {
            require(prior.size == 1 && !prior.first().undone && prior.first().command == command) {
                "Changed, conflicting or undone command"
            }
            return Replay(prior.first())
        }
        val known = Known(session, history)
        val items = command.items
        require(items.isNotEmpty() && items.distinctBy { it.key }.size == items.size)
        val counts = items.groupingBy { fingerprint(it.value) }.eachCount()
        for (item in items) {
            validate(item.value)
            require(item.key.isNotBlank() && targetId(item.value) == item.id && known.ids.add(item.id))
            require(item.externalId == null || item.externalId.isNotBlank() && known.external.add(item.externalId))
            val key = fingerprint(item.value)
            require(item.allowRepeat || (key !in known.fingerprints && item.key !in known.fileRows &&
                counts.getValue(key) == 1)) { "Duplicate requires review" }
        }
        validateBatch(items.map { it.value })
        return Ready(command)
    }

    /** Read the current receipt and all revisions in the same transaction as the eventual void. */
    fun undo(receipt: Receipt<V>, current: Map<UUID, Current>, validateRemoval: (Set<UUID>) -> Unit): Undo {
        checkSession(receipt.command.session)
        require(!receipt.undone)
        for ((id, version) in receipt.revisions) {
            val now = requireNotNull(current[id]) { "Missing target" }
            require(now.active && !now.hasDependents && now.revision == version) { "Undo conflict" }
        }
        validateRemoval(receipt.revisions.keys)
        return Undo(receipt.command.session, receipt.revisions)
    }
}

internal data class FinanceDraft(
    val id: UUID,
    val kind: FinanceLedger.Kind?,
    val amount: String?,
    val currency: String?,
    val date: String?,
    val accountId: UUID?,
    val categoryId: UUID? = null,
    val destinationId: UUID? = null,
)

/** File adapters must map signs, columns and currencies explicitly before this boundary. */
internal fun FinanceLedger.importReview(): ImportReview<FinanceDraft, FinanceLedger.Entry> =
    ImportReview(
        spaceId, "FINANCE",
        normalize = { draft ->
            val currency = requireNotNull(draft.currency) { "Missing currency" }
            val date = try {
                LocalDate.parse(requireNotNull(draft.date) { "Missing date" })
            } catch (_: DateTimeParseException) {
                throw IllegalArgumentException("Invalid effective date")
            }
            FinanceLedger.Entry(
                draft.id, spaceId, requireNotNull(draft.kind) { "Missing direction" },
                FinanceLedger.parseMinor(requireNotNull(draft.amount) { "Missing amount" }, currency),
                currency, date, requireNotNull(draft.accountId) { "Missing account" },
                draft.categoryId, draft.destinationId,
            )
        },
        targetId = { it.id },
        // Equality excludes only the generated transaction ID. Never use this as an identity.
        fingerprint = { it.copy(id = UUID(0, 0)) },
        validate = { effects(it) },
    )
