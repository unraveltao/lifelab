package com.unravel.lifelab.nativeapp

import java.util.UUID

enum class DomainRecordKind {
    FINANCE_TRANSACTION, METRIC_DEFINITION, METRIC_OBSERVATION, SYMPTOM_EPISODE, SYMPTOM_UPDATE,
    VISIT, DOCUMENTED_CONDITION, MEDICATION_LOG, EVENT, EMOTION_OBSERVATION
}

sealed class RecordId {
    data class Note(val id: Long) : RecordId() {
        init { require(id > 0) }
    }

    data class Task(val id: Long) : RecordId() {
        init { require(id > 0) }
    }

    /** The canonical file key is opaque. Preserve case, leading zeros and punctuation. */
    data class File(val id: String) : RecordId() {
        init { require(id.isNotBlank()) }
    }

    data class Space(val id: UUID) : RecordId()
    data class Domain(val kind: DomainRecordKind, val spaceId: UUID, val id: UUID) : RecordId()

    // A total order for a single endpoint. The pair always retains two typed values.
    internal val orderKey: String
        get() = when (this) {
            is Note -> "note:$id"
            is Task -> "task:$id"
            is File -> "file:$id"
            is Space -> "space:$id"
            is Domain -> "domain:${kind.name}:$spaceId:$id"
        }
}

/** The caller resolves current visibility and authority to change links for each endpoint. */
enum class LinkAccess(val readable: Boolean) {
    UNAVAILABLE(false), DENIED(false), READ_ONLY(true), LINKABLE(true)
}

/** A single symmetric association. Its presentation depends on the target of traversal. */
enum class RelatedKind { RELATED_NOTE, RELATED_TASK, RELATED_FILE, RELATED_RECORD }

data class RecordLinkKey(val first: RecordId, val second: RecordId) {
    init { require(first.orderKey < second.orderKey) { "Expected distinct endpoints in canonical order" } }

    companion object {
        fun of(a: RecordId, b: RecordId): RecordLinkKey =
            if (a.orderKey < b.orderKey) RecordLinkKey(a, b) else RecordLinkKey(b, a)
    }

    internal fun other(origin: RecordId): RecordId? = when (origin) {
        first -> second
        second -> first
        else -> null
    }
}

data class RelatedRecord(val linkId: UUID, val target: RecordId) {
    val relation: RelatedKind
        get() = when (target) {
            is RecordId.Note -> RelatedKind.RELATED_NOTE
            is RecordId.Task -> RelatedKind.RELATED_TASK
            is RecordId.File -> RelatedKind.RELATED_FILE
            is RecordId.Space, is RecordId.Domain -> RelatedKind.RELATED_RECORD
        }
}

/**
 * Immutable candidate for local link operations. The caller supplies fresh UUIDs
 * and must recheck permissions and the expected edge in the eventual write transaction.
 * Retire only the UUID on unlink, never a copy of an endpoint or its contents.
 * The storage adapter must also guarantee fresh IDs across independent snapshots.
 */
class RecordLinks private constructor(
    private val edges: Map<RecordLinkKey, UUID>,
    private val issued: Set<UUID>,
) {
    constructor() : this(emptyMap(), emptySet())

    fun link(a: RecordId, b: RecordId, newId: UUID, access: (RecordId) -> LinkAccess): RecordLinks {
        val key = writablePair(a, b, access)
        if (key in edges) return this
        require(newId !in issued) { "A new link requires a fresh ID" }
        return RecordLinks(edges + (key to newId), issued + newId)
    }

    fun unlink(a: RecordId, b: RecordId, expectedId: UUID, access: (RecordId) -> LinkAccess): RecordLinks {
        val key = writablePair(a, b, access)
        val current = edges[key] ?: return this
        check(current == expectedId) { "The link has changed" }
        return RecordLinks(edges - key, issued)
    }

    fun relatedTo(origin: RecordId, access: (RecordId) -> LinkAccess): List<RelatedRecord> {
        if (!access(origin).readable) return emptyList()
        return edges.mapNotNull { (key, linkId) ->
            val target = key.other(origin) ?: return@mapNotNull null
            if (access(target).readable) RelatedRecord(linkId, target) else null
        }
    }

    private fun writablePair(a: RecordId, b: RecordId, access: (RecordId) -> LinkAccess): RecordLinkKey {
        val key = RecordLinkKey.of(a, b)
        if (access(a) != LinkAccess.LINKABLE || access(b) != LinkAccess.LINKABLE) {
            throw SecurityException("Link change unavailable")
        }
        return key
    }
}

/** Round-trip the tagged storage key. In particular a file ID is an opaque suffix. */
internal fun parseRecordId(raw: String): RecordId {
    val payload = raw.substringAfter(':')
    val id = when (raw.substringBefore(':')) {
        "note" -> RecordId.Note(payload.toLong())
        "task" -> RecordId.Task(payload.toLong())
        "file" -> RecordId.File(payload)
        "space" -> RecordId.Space(UUID.fromString(payload))
        "domain" -> {
            val parts = payload.split(':', limit = 3)
            require(parts.size == 3)
            RecordId.Domain(DomainRecordKind.valueOf(parts[0]), UUID.fromString(parts[1]), UUID.fromString(parts[2]))
        }
        else -> throw IllegalArgumentException("Unknown record type")
    }
    require(id.orderKey == raw) { "Invalid record key" }
    return id
}
