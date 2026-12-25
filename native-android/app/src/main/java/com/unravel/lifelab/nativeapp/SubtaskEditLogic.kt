package com.unravel.lifelab.nativeapp

object SubtaskEditLogic {
    fun setDone(subtasks: List<Subtask>, index: Int, done: Boolean): List<Subtask> {
        if (index !in subtasks.indices) return subtasks
        return subtasks.mapIndexed { i, item ->
            if (i == index) item.copy(done = done) else item
        }
    }

    fun add(subtasks: List<Subtask>, taskId: Long, rawTitle: String): List<Subtask> {
        val title = rawTitle.trim()
        if (title.isEmpty()) return subtasks
        return subtasks + Subtask(
            taskId = taskId,
            title = title,
            done = false,
            position = subtasks.size
        )
    }

    fun moveUp(subtasks: List<Subtask>, index: Int): List<Subtask> =
        move(subtasks, index, index - 1)

    fun moveDown(subtasks: List<Subtask>, index: Int): List<Subtask> =
        move(subtasks, index, index + 1)

    fun remove(subtasks: List<Subtask>, index: Int): List<Subtask> {
        if (index !in subtasks.indices) return subtasks
        return subtasks
            .filterIndexed { i, _ -> i != index }
            .mapIndexed { i, item -> item.copy(position = i) }
    }

    private fun move(subtasks: List<Subtask>, from: Int, to: Int): List<Subtask> {
        if (from !in subtasks.indices || to !in subtasks.indices || from == to) return subtasks
        val list = subtasks.toMutableList()
        val moved = list.removeAt(from)
        list.add(to, moved)
        return list.mapIndexed { index, item -> item.copy(position = index) }
    }
}
