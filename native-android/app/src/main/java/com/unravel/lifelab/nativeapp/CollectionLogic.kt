package com.unravel.lifelab.nativeapp

object CollectionLogic {

    enum class NoteFilter {
        ALL,
        UNCLASSIFIED,
        FAVORITES,
        CUSTOM
    }

    enum class TaskFilter {
        ALL,
        STARRED,
        TODAY,
        INBOX,
        CUSTOM
    }

    fun filterNotes(
        notes: List<Note>,
        filter: NoteFilter,
        folderId: String? = null
    ): List<Note> {
        return when (filter) {
            NoteFilter.ALL -> notes
            NoteFilter.UNCLASSIFIED -> notes.filter { it.folderId == null }
            NoteFilter.FAVORITES -> notes.filter { it.starred }
            NoteFilter.CUSTOM -> {
                if (folderId == null) emptyList()
                else notes.filter { it.folderId == folderId }
            }
        }
    }

    fun filterTasks(
        tasks: List<Task>,
        filter: TaskFilter,
        today: String,
        listId: String? = null
    ): List<Task> {
        return when (filter) {
            TaskFilter.ALL -> tasks
            TaskFilter.STARRED -> tasks.filter { it.starred }
            TaskFilter.TODAY -> tasks.filter {
                it.plannedDate == today || it.deadlineDate == today
            }
            TaskFilter.INBOX -> tasks.filter { it.listId == null }
            TaskFilter.CUSTOM -> {
                if (listId == null) emptyList()
                else tasks.filter { it.listId == listId }
            }
        }
    }
}
