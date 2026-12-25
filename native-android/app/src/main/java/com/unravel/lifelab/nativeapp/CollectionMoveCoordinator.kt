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
)

sealed interface CollectionMoveResult {
    data class Moved(val token: CollectionMoveToken) : CollectionMoveResult
    data object Unchanged : CollectionMoveResult
    data object Rejected : CollectionMoveResult
}

class CollectionMoveCoordinator(
    private val compareAndSet: suspend (
        kind: CollectionRecordKind,
        id: Long,
        expected: String?,
        target: String?,
    ) -> Int,
) {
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
    ): CollectionMoveResult = mutex.withLock {
        currentCoroutineContext().ensureActive()

        if (id <= 0L) {
            return@withLock CollectionMoveResult.Rejected
        }
        if (expected == target) {
            return@withLock CollectionMoveResult.Unchanged
        }

        val affected = compareAndSet(kind, id, expected, target)
        if (affected != 1) {
            return@withLock CollectionMoveResult.Rejected
        }

        generationCounter += 1L
        val token = CollectionMoveToken(
            kind = kind,
            recordId = id,
            from = expected,
            to = target,
            generation = generationCounter,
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

        val affected = compareAndSet(token.kind, token.recordId, token.to, token.from)

        currentCoroutineContext().ensureActive()

        affected == 1
    }
}
fun LifeDatabase.collectionMoveCoordinator(): CollectionMoveCoordinator =
    CollectionMoveCoordinator { kind, id, expected, target ->
        when (kind) {
            CollectionRecordKind.NOTE -> noteDao().moveCollection(id, expected, target)
            CollectionRecordKind.TASK -> taskDao().moveCollection(id, expected, target)
        }
    }
