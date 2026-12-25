package com.unravel.lifelab.nativeapp

import androidx.room.withTransaction

class TaskRepository(private val db: LifeDatabase) {
    private val taskDao = db.taskDao()
    private val subtaskDao = db.subtaskDao()

    suspend fun saveTask(task: Task, subtasks: List<Subtask>): Long {
        val trimmedTitle = task.title.trim()
        require(trimmedTitle.isNotEmpty()) { "Title is required" }
        val normalizedSubtasks = subtasks.map { subtask ->
            val trimmedSubtaskTitle = subtask.title.trim()
            require(trimmedSubtaskTitle.isNotEmpty()) { "Subtask titles cannot be blank" }
            subtask.copy(title = trimmedSubtaskTitle)
        }

        TaskScheduleLogic.validate(
            task.plannedDate,
            task.plannedTime,
            task.deadlineDate,
            task.deadlineTime
        )?.let { throw IllegalArgumentException(it) }
        val normalizedTask = task.copy(
            plannedDate = task.plannedDate?.trim()?.ifBlank { null },
            plannedTime = task.plannedTime?.trim()?.ifBlank { null },
            deadlineDate = task.deadlineDate?.trim()?.ifBlank { null },
            deadlineTime = task.deadlineTime?.trim()?.ifBlank { null }
        )

        return db.withTransaction {
            val savedId = if (task.id == 0L) {
                taskDao.insert(normalizedTask.copy(title = trimmedTitle))
            } else {
                check(taskDao.updateEditedContent(task.id, trimmedTitle, normalizedTask.summary, normalizedTask.body, normalizedTask.starred) == 1) { "Task is unavailable." }
                task.id
            }

            val existing = if (task.id == 0L) {
                emptyList()
            } else {
                subtaskDao.getForTask(task.id)
            }
            val existingIds = existing.map { it.id }.toSet()
            val incomingIds = normalizedSubtasks.filter { it.id > 0L }.map { it.id }
            require(incomingIds.size == incomingIds.toSet().size) {
                "Duplicate subtask ids are not allowed"
            }
            require(incomingIds.all { it in existingIds }) {
                "Subtask does not belong to this task"
            }

            val keptIds = incomingIds.toSet()
            existing.filter { it.id !in keptIds }.forEach { subtaskDao.delete(it) }
            normalizedSubtasks.forEachIndexed { index, subtask ->
                val normalized = subtask.copy(
                    taskId = savedId,
                    position = index
                )
                if (normalized.id > 0L) {
                    subtaskDao.update(normalized)
                } else {
                    subtaskDao.insert(normalized.copy(id = 0))
                }
            }
            savedId
        }
    }

    suspend fun deleteTask(task: Task) {
        db.withTransaction {
            taskDao.delete(task)
        }
    }
}
