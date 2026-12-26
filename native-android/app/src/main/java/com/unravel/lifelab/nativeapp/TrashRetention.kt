package com.unravel.lifelab.nativeapp

import android.os.SystemClock
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.withTransaction
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

enum class TrashRetention(val days: Int) {
    NEVER(0), DAYS_7(7), DAYS_30(30), DAYS_90(90);

    companion object {
        fun fromDays(days: Int?): TrashRetention = entries.find { it.days == days } ?: NEVER
    }
}

@Entity(tableName = "trash_retention")
data class RetentionSetting(
    @PrimaryKey val id: Int = 1,
    val days: Int,
    val enabledAt: Long,
    val anchorWallMillis: Long? = null,
    val anchorElapsedMillis: Long? = null,
)

data class RetentionEstimate(val remainingDays: Int) {
    val due: Boolean get() = remainingDays == 0
}

internal data class ClockReading(val wallMillis: Long, val elapsedMillis: Long)

internal object RetentionLogic {
    private const val DAY = 86_400_000L

    private fun elapsedIfTrusted(from: ClockReading, to: ClockReading): Long? {
        if (from.wallMillis <= 0 || from.elapsedMillis < 0 ||
            to.wallMillis < from.wallMillis || to.elapsedMillis < from.elapsedMillis) return null
        val elapsed = to.elapsedMillis - from.elapsedMillis
        val wall = to.wallMillis - from.wallMillis
        if (kotlin.math.abs(elapsed - wall) > 60_000L) return null
        return minOf(elapsed, wall)
    }

    // Process restarts need not discard verified time from the same boot. A reboot
    // or clock discontinuity starts a fresh observation window without backdating.
    fun anchor(setting: RetentionSetting, start: ClockReading): ClockReading {
        val wall = setting.anchorWallMillis ?: return start
        val elapsed = setting.anchorElapsedMillis ?: return start
        if (wall < setting.enabledAt) return start
        val saved = ClockReading(wall, elapsed)
        return when {
            wall <= start.wallMillis && elapsedIfTrusted(saved, start) != null -> saved
            wall >= start.wallMillis && elapsedIfTrusted(start, saved) != null -> saved
            else -> start
        }
    }

    fun estimate(
        setting: RetentionSetting?,
        state: LifecycleSnapshot,
        start: ClockReading,
        now: ClockReading,
    ): RetentionEstimate? {
        if (setting == null || setting.id != 1 || setting.enabledAt <= 0) return null
        val policy = TrashRetention.fromDays(setting.days)
        if (policy == TrashRetention.NEVER || state.lifecycle != LifecycleState.TRASH) return null
        if (LifecycleSnapshot.validated(state.lifecycle, state.lifecycleRevision, state.trashedAt, state.trashOrigin) == null)
            return null
        val trashed = state.trashedAt ?: return null
        if (now.wallMillis < maxOf(trashed, setting.enabledAt)) return null
        elapsedIfTrusted(start, now) ?: return null
        val elapsed = elapsedIfTrusted(anchor(setting, start), now) ?: return null
        val age = minOf(elapsed, now.wallMillis - maxOf(trashed, setting.enabledAt))
        val remaining = (policy.days * DAY - age).coerceAtLeast(0)
        return RetentionEstimate(((remaining + DAY - 1) / DAY).toInt())
    }
}

/** Advisory only. There is no purge, worker, file mutation or automatic action. */
class RetentionRepository(private val db: LifeDatabase) {
    private val dao = db.lifecycleDao()
    private fun readClock() = ClockReading(System.currentTimeMillis(), SystemClock.elapsedRealtime())
    private val start = readClock()

    fun observe(): Flow<TrashRetention> = dao.observeRetention().map { setting ->
        if (setting == null || setting.enabledAt <= 0) TrashRetention.NEVER else TrashRetention.fromDays(setting.days)
    }

    suspend fun set(policy: TrashRetention, confirmed: Boolean = false) = db.withTransaction {
        val enabled = policy != TrashRetention.NEVER
        require(!enabled || confirmed) { "Confirm the Trash retention warning first." }
        val reading = if (enabled) readClock() else null
        require(reading == null || reading.wallMillis > 0 && reading.elapsedMillis >= 0)
        dao.saveRetention(RetentionSetting(
            days = policy.days, enabledAt = reading?.wallMillis ?: 0L,
            anchorWallMillis = reading?.wallMillis, anchorElapsedMillis = reading?.elapsedMillis,
        ))
    }

    /** Null means disabled, stale, untrusted or outside the standalone-record policy. */
    suspend fun estimate(ref: LifecycleRef): RetentionEstimate? = db.withTransaction {
        val key = ref.key
        val collections = CollectionGuard(dao)
        if (key.isCollection || collections.find(key) != ref || !ref.position.validated() ||
            !collections.eligible(key.kind, ref.position.parentId)) return@withTransaction null
        val member = dao.latest(key.kind, key.itemId) ?: return@withTransaction null
        val event = dao.event(member.eventId) ?: return@withTransaction null
        if (member.after != ref.position || event.root != null || event.action != LifecycleAction.TRASH.name ||
            event.undoOf != null || event.memberCount != dao.memberCount(event.eventId)) return@withTransaction null
        val expected = LifecycleLogic.apply(member.before.state, LifecycleAction.TRASH, event.occurredAt)
            ?: return@withTransaction null
        if (member.before.copy(state = expected) != ref.position) return@withTransaction null
        val setting = dao.retention() ?: return@withTransaction null
        val now = readClock()
        val estimate = RetentionLogic.estimate(setting, ref.position.state, start, now)
            ?: return@withTransaction null
        val anchor = RetentionLogic.anchor(setting, start)
        if (anchor.wallMillis != setting.anchorWallMillis || anchor.elapsedMillis != setting.anchorElapsedMillis) {
            // The old setting may predate anchors. Establish a new trusted interval
            // inside the same transaction as the lifecycle and opt-in checks.
            val baseline = if (anchor.wallMillis >= setting.enabledAt) anchor else now
            dao.saveRetention(setting.copy(
                anchorWallMillis = baseline.wallMillis, anchorElapsedMillis = baseline.elapsedMillis,
            ))
        }
        estimate
    }
}
