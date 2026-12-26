package com.unravel.lifelab.nativeapp

import java.time.LocalDate

internal object QuickTaskLogic {
    fun newDraft(key: String, lists: List<TaskList>?, today: LocalDate): Task {
        val list = key.takeIf { it.startsWith("list:") }?.removePrefix("list:")
        val validList = list?.takeIf { id -> lists?.any { it.id == id && it.lifecycleRef().position.isActive() } == true }
        return Task(
            title = "",
            starred = key == "starred",
            plannedDate = if (key == "today") today.toString() else null,
            listId = validList
        )
    }

    fun selectedKey(key: String, draft: Task): String =
        when {
            key == CollectionDrawerModel.ARCHIVE_KEY || key == CollectionDrawerModel.TRASH_KEY -> "inbox"
            key.startsWith("list:") && draft.listId == null -> "inbox"
            else -> key
        }

    fun prepareSubmission(draft: Task, rawTitle: String, lists: List<TaskList>?): Task {
        require(draft.id == 0L) { "Quick Task can only create a new task." }
        val title = rawTitle.trim()
        require(title.isNotEmpty()) { "Title is required." }
        require(draft.listId == null || lists?.any { it.id == draft.listId && it.lifecycleRef().position.isActive() } == true) {
            "This collection is unavailable. Cancel and choose another collection."
        }
        return draft.copy(title = title)
    }
}
