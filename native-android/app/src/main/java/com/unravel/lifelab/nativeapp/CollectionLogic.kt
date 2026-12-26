package com.unravel.lifelab.nativeapp

object CollectionLogic {

    enum class NoteFilter(val lifecycle: String) {
        ALL(LifecycleState.ACTIVE),
        UNCLASSIFIED(LifecycleState.ACTIVE),
        FAVORITES(LifecycleState.ACTIVE),
        CUSTOM(LifecycleState.ACTIVE),
        ARCHIVE(LifecycleState.ARCHIVED),
        TRASH(LifecycleState.TRASH),
    }

    enum class TaskFilter(val lifecycle: String) {
        ALL(LifecycleState.ACTIVE),
        STARRED(LifecycleState.ACTIVE),
        TODAY(LifecycleState.ACTIVE),
        INBOX(LifecycleState.ACTIVE),
        CUSTOM(LifecycleState.ACTIVE),
        ARCHIVE(LifecycleState.ARCHIVED),
        TRASH(LifecycleState.TRASH),
    }

    data class TaskPartition(
        val open: List<Task>,
        val completed: List<Task>,
    )

    fun partitionTasksByCompletion(tasks: List<Task>): TaskPartition {
        val open = ArrayList<Task>(tasks.size)
        val completed = ArrayList<Task>()
        for (task in tasks) {
            if (task.status == StatusLogic.DONE) {
                completed.add(task)
            } else {
                open.add(task)
            }
        }
        return TaskPartition(open = open, completed = completed)
    }

    fun filterNotes(
        notes: List<Note>,
        filter: NoteFilter,
        folderId: String? = null
    ): List<Note> {
        return notes.filter { note ->
            note.lifecycle == filter.lifecycle && when (filter) {
                NoteFilter.ALL, NoteFilter.ARCHIVE, NoteFilter.TRASH -> true
                NoteFilter.UNCLASSIFIED -> note.folderId == null
                NoteFilter.FAVORITES -> note.starred
                NoteFilter.CUSTOM -> folderId != null && note.folderId == folderId
            }
        }
    }

    fun filterTasks(
        tasks: List<Task>,
        filter: TaskFilter,
        today: String,
        listId: String? = null
    ): List<Task> {
        return tasks.filter { task ->
            task.lifecycle == filter.lifecycle && when (filter) {
                TaskFilter.ALL, TaskFilter.ARCHIVE, TaskFilter.TRASH -> true
                TaskFilter.STARRED -> task.starred
                TaskFilter.TODAY -> task.plannedDate == today || task.deadlineDate == today
                TaskFilter.INBOX -> task.listId == null
                TaskFilter.CUSTOM -> listId != null && task.listId == listId
            }
        }
    }

    // The drawer can project orphans for reading. Pickers require a real active path to root.
    fun eligibleFolders(folders: List<NoteFolder>): List<NoteFolder> {
        val active = folders.filter { it.id.isNotBlank() && it.lifecycleRef().position.isActive() }
        val children = active.groupBy { it.parentId }
        val pending = ArrayDeque(children[null].orEmpty())
        val eligible = hashSetOf<String>()
        while (pending.isNotEmpty()) {
            val id = pending.removeFirst().id
            if (eligible.add(id)) pending.addAll(children[id].orEmpty())
        }
        return active.filter { it.id in eligible }
    }

    fun eligibleLists(lists: List<TaskList>): List<TaskList> =
        lists.filter { it.id.isNotBlank() && it.lifecycleRef().position.isActive() }
}
