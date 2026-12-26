package com.unravel.lifelab.nativeapp

import org.junit.Assert.*
import org.junit.Test

class TrashRetentionTest {
    private val day = 86_400_000L
    private val start = ClockReading(day, 10)
    private val trash = LifecycleSnapshot("trash", 1, day, "active")

    private fun estimate(
        age: Long,
        days: Int = 7,
        enabledAt: Long = day,
        state: LifecycleSnapshot = trash,
        elapsed: Long = age,
    ) = RetentionLogic.estimate(
        RetentionSetting(days = days, enabledAt = enabledAt), state, start,
        ClockReading(start.wallMillis + age, start.elapsedMillis + elapsed)
    )

    @Test fun neverIsTheDefaultAndUnknownSettingsFailClosed() {
        assertEquals(TrashRetention.NEVER, TrashRetention.fromDays(null))
        assertEquals(TrashRetention.NEVER, TrashRetention.fromDays(14))
        assertNull(RetentionLogic.estimate(null, trash, start, start))
        for (days in listOf(-1, 0, 1, 14, 365)) assertNull(estimate(400 * day, days))
        assertNull(estimate(100 * day, enabledAt = 0))
    }

    @Test fun fullDaysRoundUpAndOnlyOptedInIntervalsCanBeDue() {
        for (days in listOf(7, 30, 90)) {
            assertEquals(days, estimate(0, days)?.remainingDays)
            assertEquals(1, estimate(day * days - 1, days)?.remainingDays)
            assertTrue(checkNotNull(estimate(day * days, days)).due)
            assertTrue(checkNotNull(estimate(day * (days + 1), days)).due)
        }
    }

    @Test fun optInLaterTrashAndNewObservationWindowsCannotBackdateEligibility() {
        assertEquals(7, estimate(day * 8, enabledAt = day * 9)?.remainingDays)
        assertEquals(4, estimate(day * 8, state = trash.copy(trashedAt = day * 6))?.remainingDays)
        val restarted = ClockReading(day * 100, 50)
        val result = RetentionLogic.estimate(RetentionSetting(days = 7, enabledAt = day), trash, restarted, restarted)
        assertEquals(7, result?.remainingDays)
    }

    @Test fun trustedElapsedTimeSurvivesAnAppRestartWithoutBackdatingLaterTrash() {
        val policy = RetentionSetting(days = 7, enabledAt = day, anchorWallMillis = day, anchorElapsedMillis = 10L)
        val nextStart = ClockReading(day * 6, day * 5 + 10L)
        val end = ClockReading(day * 8, day * 7 + 10L)
        assertEquals(2, RetentionLogic.estimate(policy, trash, nextStart, nextStart)?.remainingDays)
        assertTrue(checkNotNull(RetentionLogic.estimate(policy, trash, nextStart, end)).due)
        assertEquals(5, RetentionLogic.estimate(policy, trash.copy(trashedAt = day * 6), nextStart, end)?.remainingDays)
    }

    @Test fun rebootAndClockChangesDoNotCreditUntrustedTimeOrPrematurelyExpire() {
        val policy = RetentionSetting(days = 7, enabledAt = day, anchorWallMillis = day, anchorElapsedMillis = 10L)
        val reboot = ClockReading(day * 9, 2L)
        assertEquals(7, RetentionLogic.estimate(policy, trash, reboot, reboot)?.remainingDays)
        val clockJump = ClockReading(day * 20, day + 10L)
        assertEquals(7, RetentionLogic.estimate(policy, trash, clockJump, clockJump)?.remainingDays)
        assertNull(RetentionLogic.estimate(policy, trash, reboot, ClockReading(day * 30, day + 2L)))
        val slightlyAhead = ClockReading(day * 8, day * 7 - 290L)
        assertFalse(checkNotNull(RetentionLogic.estimate(policy, trash, slightlyAhead, slightlyAhead)).due)
    }

    @Test fun invalidStateFutureTimesAndClockChangesCannotMakeRecordsDue() {
        for (state in listOf(
            trash.copy(trashedAt = null), trash.copy(trashedAt = 0), trash.copy(trashOrigin = "trash"),
            trash.copy(lifecycleRevision = -1), LifecycleSnapshot("archived", 1, null, null),
            LifecycleSnapshot("active", 2, null, null)
        )) assertNull(estimate(day * 10, state = state))
        assertNull(estimate(day, state = trash.copy(trashedAt = 3 * day)))
        assertNull(estimate(day, enabledAt = 3 * day))
        assertNull(estimate(-1))
        assertNull(estimate(30 * day, elapsed = 1))
        assertNull(estimate(30 * day, elapsed = -1))
        assertNull(estimate(8 * day, elapsed = 20 * day))
        assertNull(estimate(Long.MAX_VALUE))
        assertFalse(checkNotNull(estimate(7 * day, elapsed = 7 * day - 500)).due)
    }
}
