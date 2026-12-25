package com.unravel.lifelab.nativeapp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TaskScheduleLogicTest {
    @Test
    fun `all fields null are valid`() {
        assertNull(TaskScheduleLogic.validate(null, null, null, null))
    }

    @Test
    fun `all fields blank are valid`() {
        assertNull(TaskScheduleLogic.validate(" ", "\t", "", "  "))
    }

    @Test
    fun `planned date only is valid`() {
        assertNull(TaskScheduleLogic.validate("2024-02-29", null, null, null))
    }

    @Test
    fun `deadline date only is valid`() {
        assertNull(TaskScheduleLogic.validate(null, null, "2024-12-31", null))
    }

    @Test
    fun `planned and deadline schedules are independent`() {
        assertNull(
            TaskScheduleLogic.validate(
                plannedDate = "2024-06-01",
                plannedTime = "09:30",
                deadlineDate = "2024-05-01",
                deadlineTime = "08:00"
            )
        )
        assertNull(
            TaskScheduleLogic.validate(
                plannedDate = "2024-06-01",
                plannedTime = null,
                deadlineDate = "2025-01-01",
                deadlineTime = "23:59"
            )
        )
    }

    @Test
    fun `leap day is valid`() {
        assertNull(
            TaskScheduleLogic.validate(
                plannedDate = "2024-02-29",
                plannedTime = "00:00",
                deadlineDate = "2000-02-29",
                deadlineTime = "23:59"
            )
        )
    }

    @Test
    fun `invalid leap day is rejected`() {
        assertEquals(
            "Planned date must be a valid date in YYYY-MM-DD format.",
            TaskScheduleLogic.validate("2023-02-29", null, null, null)
        )
        assertEquals(
            "Deadline date must be a valid date in YYYY-MM-DD format.",
            TaskScheduleLogic.validate(null, null, "1900-02-29", null)
        )
    }

    @Test
    fun `invalid date formats and year zero are rejected`() {
        assertEquals(
            "Planned date must be a valid date in YYYY-MM-DD format.",
            TaskScheduleLogic.validate("2024-2-03", null, null, null)
        )
        assertEquals(
            "Deadline date must be a valid date in YYYY-MM-DD format.",
            TaskScheduleLogic.validate(null, null, "0000-01-01", null)
        )
    }

    @Test
    fun `invalid times including 24 00 are rejected`() {
        assertEquals(
            "Planned time must be a valid time in HH:mm (24-hour) format.",
            TaskScheduleLogic.validate("2024-01-01", "24:00", null, null)
        )
        assertEquals(
            "Deadline time must be a valid time in HH:mm (24-hour) format.",
            TaskScheduleLogic.validate(null, null, "2024-01-01", "23:60")
        )
        assertEquals(
            "Planned time must be a valid time in HH:mm (24-hour) format.",
            TaskScheduleLogic.validate("2024-01-01", "8:00", null, null)
        )
    }

    @Test
    fun `time without matching date is rejected`() {
        assertEquals(
            "Planned time requires a planned date.",
            TaskScheduleLogic.validate(null, "10:00", "2024-01-01", null)
        )
        assertEquals(
            "Deadline time requires a deadline date.",
            TaskScheduleLogic.validate("2024-01-01", null, null, "10:00")
        )
    }

    @Test
    fun `whitespace is trimmed and blank optional values are ignored`() {
        assertNull(
            TaskScheduleLogic.validate(
                plannedDate = " 2024-02-29 ",
                plannedTime = " 00:00 ",
                deadlineDate = " 0001-01-01 ",
                deadlineTime = " 23:59 "
            )
        )
        assertNull(TaskScheduleLogic.validate(" 2024-01-01 ", "   ", null, ""))
    }
}
