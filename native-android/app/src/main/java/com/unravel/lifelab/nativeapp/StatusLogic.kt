package com.unravel.lifelab.nativeapp

object StatusLogic {
    const val TODO = "todo"
    const val IN_PROGRESS = "in-progress"
    const val REVIEW = "review"
    const val DONE = "done"

    const val LEGACY_DOING = "doing"

    val STATUSES: List<String> = listOf(TODO, IN_PROGRESS, REVIEW, DONE)

    fun isValid(status: String): Boolean = status in STATUSES

    fun label(status: String): String = when (status) {
        TODO -> "Todo"
        IN_PROGRESS -> "In Progress"
        REVIEW -> "Review"
        DONE -> "Done"
        else -> status
    }

    fun transition(current: String, target: String): String =
        if (isValid(target)) target else current

    fun migratePersistedStatus(status: String): String =
        if (status == LEGACY_DOING) IN_PROGRESS else status

    fun next(status: String): String = when (status) {
        TODO -> IN_PROGRESS
        IN_PROGRESS -> REVIEW
        REVIEW -> DONE
        DONE -> TODO
        else -> TODO
    }

    fun completedCount(statuses: List<String>): Int = statuses.count { it == DONE }

    fun progress(doneCount: Int, totalCount: Int): Float = when {
        totalCount <= 0 -> 0f
        doneCount <= 0 -> 0f
        doneCount >= totalCount -> 1f
        else -> doneCount.toFloat() / totalCount.toFloat()
    }

    fun progressFraction(doneStates: List<Boolean>): Float =
        progress(doneStates.count { it }, doneStates.size)

    fun progressLabel(doneCount: Int, totalCount: Int): String? =
        if (totalCount <= 0) null else "$doneCount/$totalCount"
}
