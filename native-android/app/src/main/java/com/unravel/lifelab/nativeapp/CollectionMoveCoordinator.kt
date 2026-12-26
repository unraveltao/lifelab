package com.unravel.lifelab.nativeapp

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

enum class CollectionRecordKind { NOTE, TASK }

data class CollectionMoveToken(
    val kind: CollectionRecordKind,
    val recordId: Long,
    val from: String?,
    val to: String?,
    val generation: Long,
    val expectedRevision: Int = 0,
    val eventId: Long? = null,
)

sealed interface CollectionMoveResult {
    data class Moved(val token: CollectionMoveToken) : CollectionMoveResult
    data object Unchanged : CollectionMoveResult
    data object Rejected : CollectionMoveResult
}

class CollectionMoveCoordinator internal constructor(
    private val applyMove: suspend (CollectionRecordKind, Long, String?, String?, Int, Long) -> Long?,
    private val revertMove: suspend (CollectionMoveToken) -> Boolean,
) {
    // Preserve the original in-memory CAS adapter. Room uses the journal-backed constructor.
    constructor(compareAndSet: suspend (CollectionRecordKind, Long, String?, String?) -> Int) : this(
        applyMove = { kind, id, expected, target, revision, write ->
            if (revision == 0 && write == 0L && compareAndSet(kind, id, expected, target) == 1) 0L else null
        },
        revertMove = { compareAndSet(it.kind, it.recordId, it.to, it.from) == 1 },
    )

    private data class RecordKey(
        val kind: CollectionRecordKind,
        val recordId: Long,
    )

    private val mutex = Mutex()
    private val latestTokens = HashMap<RecordKey, CollectionMoveToken>()
    private var generationCounter = 0L

    suspend fun move(
        kind: CollectionRecordKind,
        id: Long,
        expected: String?,
        target: String?,
        expectedRevision: Int = 0,
        expectedWriteRevision: Long = 0,
    ): CollectionMoveResult = mutex.withLock {
        currentCoroutineContext().ensureActive()

        if (id <= 0L || expectedRevision < 0 || expectedWriteRevision < 0) {
            return@withLock CollectionMoveResult.Rejected
        }
        if (expected == target) {
            return@withLock CollectionMoveResult.Unchanged
        }

        val eventId = applyMove(kind, id, expected, target, expectedRevision, expectedWriteRevision)
            ?: return@withLock CollectionMoveResult.Rejected

        generationCounter += 1L
        val token = CollectionMoveToken(
            kind = kind,
            recordId = id,
            from = expected,
            to = target,
            generation = generationCounter,
            expectedRevision = expectedRevision,
            eventId = eventId.takeIf { it > 0 },
        )
        latestTokens[RecordKey(kind, id)] = token

        currentCoroutineContext().ensureActive()

        CollectionMoveResult.Moved(token)
    }

    suspend fun undo(token: CollectionMoveToken): Boolean = mutex.withLock {
        currentCoroutineContext().ensureActive()

        if (token.recordId <= 0L) {
            return@withLock false
        }

        val key = RecordKey(token.kind, token.recordId)
        if (latestTokens[key] != token) {
            return@withLock false
        }

        latestTokens.remove(key)

        val undone = revertMove(token)
        currentCoroutineContext().ensureActive()
        undone
    }
}

internal suspend fun LifecycleRepository.moveActive(
    kind: LifecycleKind, id: Long, expected: String?, target: String?, revision: Int, write: Long,
): Long? {
    val ref = LifecycleRef(
        LifecycleKey(kind, id.toString()),
        LifecyclePosition(LifecycleSnapshot(LifecycleState.ACTIVE, revision, null, null), expected, write)
    )
    return try {
        move(listOf(ref), target).eventId
    } catch (_: LifecycleConflict) {
        null
    }
}

fun LifeDatabase.collectionMoveCoordinator(): CollectionMoveCoordinator {
    val repository = LifecycleRepository(this)
    return CollectionMoveCoordinator(
        applyMove = { kind, id, expected, target, revision, write ->
            val recordKind = if (kind == CollectionRecordKind.NOTE) LifecycleKind.NOTE else LifecycleKind.TASK
            repository.moveActive(recordKind, id, expected, target, revision, write)
        },
        revertMove = { token ->
            try {
                repository.undo(checkNotNull(token.eventId))
                true
            } catch (_: LifecycleConflict) {
                false
            }
        },
    )
}
