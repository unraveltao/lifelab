package com.unravel.lifelab.nativeapp

import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeParseException

object TaskScheduleLogic {
    private val datePattern = Regex("""\d{4}-\d{2}-\d{2}""")
    private val timePattern = Regex("""\d{2}:\d{2}""")

    fun validate(
        plannedDate: String?,
        plannedTime: String?,
        deadlineDate: String?,
        deadlineTime: String?
    ): String? {
        val plannedDateValue = plannedDate?.trim()?.takeIf { it.isNotEmpty() }
        val plannedTimeValue = plannedTime?.trim()?.takeIf { it.isNotEmpty() }
        val deadlineDateValue = deadlineDate?.trim()?.takeIf { it.isNotEmpty() }
        val deadlineTimeValue = deadlineTime?.trim()?.takeIf { it.isNotEmpty() }

        validateDate(plannedDateValue, "Planned date")?.let { return it }
        if (plannedTimeValue != null) {
            if (plannedDateValue == null) return "Planned time requires a planned date."
            validateTime(plannedTimeValue, "Planned time")?.let { return it }
        }

        validateDate(deadlineDateValue, "Deadline date")?.let { return it }
        if (deadlineTimeValue != null) {
            if (deadlineDateValue == null) return "Deadline time requires a deadline date."
            validateTime(deadlineTimeValue, "Deadline time")?.let { return it }
        }

        return null
    }

    private fun validateDate(value: String?, fieldName: String): String? {
        if (value == null) return null
        val error = "$fieldName must be a valid date in YYYY-MM-DD format."
        if (!datePattern.matches(value)) return error
        return try {
            val date = LocalDate.parse(value)
            if (date.year !in 1..9999) error else null
        } catch (exception: DateTimeParseException) {
            error
        }
    }

    private fun validateTime(value: String, fieldName: String): String? {
        val error = "$fieldName must be a valid time in HH:mm (24-hour) format."
        if (!timePattern.matches(value)) return error
        return try {
            LocalTime.parse(value)
            null
        } catch (exception: DateTimeParseException) {
            error
        }
    }
}
