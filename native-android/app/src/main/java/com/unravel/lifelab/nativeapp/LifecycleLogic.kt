package com.unravel.lifelab.nativeapp

object LifecycleState {
    const val ACTIVE = "active"
    const val ARCHIVED = "archived"
    const val TRASH = "trash"
}

enum class LifecycleAction { ARCHIVE, UNARCHIVE, TRASH, RESTORE }

data class LifecycleSnapshot(
    val lifecycle: String,
    val lifecycleRevision: Int,
    val trashedAt: Long?,
    val trashOrigin: String?,
) {
    companion object {
        fun validated(
            lifecycle: String,
            lifecycleRevision: Int,
            trashedAt: Long?,
            trashOrigin: String?,
        ): LifecycleSnapshot? {
            if (lifecycleRevision < 0) return null
            return when (lifecycle) {
                LifecycleState.ACTIVE, LifecycleState.ARCHIVED ->
                    if (trashedAt == null && trashOrigin == null)
                        LifecycleSnapshot(lifecycle, lifecycleRevision, null, null)
                    else null
                LifecycleState.TRASH ->
                    if (trashedAt != null && trashedAt > 0L &&
                        (trashOrigin == LifecycleState.ACTIVE || trashOrigin == LifecycleState.ARCHIVED)
                    ) LifecycleSnapshot(lifecycle, lifecycleRevision, trashedAt, trashOrigin)
                    else null
                else -> null
            }
        }
    }
}

object LifecycleLogic {
    fun apply(snapshot: LifecycleSnapshot, action: LifecycleAction, now: Long? = null): LifecycleSnapshot? {
        val current = LifecycleSnapshot.validated(
            snapshot.lifecycle,
            snapshot.lifecycleRevision,
            snapshot.trashedAt,
            snapshot.trashOrigin,
        ) ?: return null
        if (current.lifecycleRevision == Int.MAX_VALUE) return null
        val nextRevision = current.lifecycleRevision + 1
        return when (action) {
            LifecycleAction.ARCHIVE ->
                if (current.lifecycle == LifecycleState.ACTIVE)
                    LifecycleSnapshot(LifecycleState.ARCHIVED, nextRevision, null, null)
                else null
            LifecycleAction.UNARCHIVE ->
                if (current.lifecycle == LifecycleState.ARCHIVED)
                    LifecycleSnapshot(LifecycleState.ACTIVE, nextRevision, null, null)
                else null
            LifecycleAction.TRASH -> {
                if (current.lifecycle != LifecycleState.ACTIVE &&
                    current.lifecycle != LifecycleState.ARCHIVED
                ) return null
                if (now == null || now <= 0L) return null
                LifecycleSnapshot(LifecycleState.TRASH, nextRevision, now, current.lifecycle)
            }
            LifecycleAction.RESTORE -> {
                if (current.lifecycle != LifecycleState.TRASH) return null
                val origin = current.trashOrigin ?: return null
                if (origin != LifecycleState.ACTIVE && origin != LifecycleState.ARCHIVED) return null
                LifecycleSnapshot(origin, nextRevision, null, null)
            }
        }
    }
}
