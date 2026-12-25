package com.unravel.lifelab.nativeapp

import com.google.gson.JsonArray
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.google.gson.JsonPrimitive

data class LegacySubtaskItem(
    val legacyId: String,
    val subtask: Subtask,
)

data class LegacyTaskItem(
    val legacyId: String,
    val task: Task,
    val subtasks: List<LegacySubtaskItem>,
    val legacyNoteId: String?,
)

data class LegacyTaskPlan(
    val lists: List<TaskList>,
    val tasks: List<LegacyTaskItem>,
)

class LegacyTaskMappingException : Exception("INVALID_LEGACY_TASK_MAPPING")

object LegacyTaskMapping {
    private val defaultListTitles = mapOf(
        "body" to "Body",
        "mind" to "Mind",
        "fitness" to "Fitness",
        "nutrition" to "Nutrition",
        "sleep" to "Sleep",
        "medical" to "Medical",
    )

    private val datePattern = Regex("""\d{4}-\d{2}-\d{2}""")
    private val timePattern = Regex("""\d{2}:\d{2}""")

    fun fromV3(doc: LegacyJsonDocument): LegacyTaskPlan {
        if (doc.version != 3) {
            throw err()
        }
        LegacyRelations.validate(doc)

        val root = doc.root
        val lists = ArrayList<TaskList>()
        for (list in arrayItems(root, "taskLists")) {
            val id = requireString(list, "id")
            if (id.isEmpty()) {
                throw err()
            }
            if (id == "inbox") {
                continue
            }
            val rawName = requireString(list, "name")
            val name = if (rawName.isNotBlank()) {
                rawName
            } else {
                defaultListTitles[id] ?: id
            }
            lists.add(TaskList(id = id, name = name))
        }

        val tasks = ArrayList<LegacyTaskItem>()
        for (taskObj in arrayItems(root, "tasks")) {
            val legacyId = requireString(taskObj, "id")
            if (legacyId.isEmpty()) {
                throw err()
            }
            val title = requireString(taskObj, "title")
            val summary = requireString(taskObj, "summary")
            val body = requireString(taskObj, "body")
            val status = requireString(taskObj, "status")
            if (status !in StatusLogic.STATUSES) {
                throw err()
            }
            val favorite = requireBoolean(taskObj, "favorite")
            val done = requireBoolean(taskObj, "done")
            if (done != (status == StatusLogic.DONE)) {
                throw err()
            }
            val list = requireString(taskObj, "list")
            if (list.isEmpty()) {
                throw err()
            }
            val listId = if (list == "inbox") null else list
            val due = parseDateField(taskObj, "due")
            val deadline = parseDateField(taskObj, "deadline")
            val plannedTime = parseTimeField(taskObj, "plannedTime")
            val deadlineTime = parseTimeField(taskObj, "deadlineTime")
            if (TaskScheduleLogic.validate(due, plannedTime, deadline, deadlineTime) != null) {
                throw err()
            }
            val legacyNoteId = optionalNullableString(taskObj, "noteId")

            val subtaskElements = taskObj.get("subtasks") as? JsonArray ?: throw err()
            val subtasks = ArrayList<LegacySubtaskItem>(subtaskElements.size())
            for ((index, element) in subtaskElements.withIndex()) {
                val subtaskObj = element as? JsonObject ?: throw err()
                val subtaskLegacyId = requireString(subtaskObj, "id")
                if (subtaskLegacyId.isEmpty()) {
                    throw err()
                }
                val subtaskTitle = requireString(subtaskObj, "title")
                val subtaskDone = requireBoolean(subtaskObj, "done")
                subtasks.add(
                    LegacySubtaskItem(
                        legacyId = subtaskLegacyId,
                        subtask = Subtask(
                            id = 0L,
                            taskId = 0L,
                            title = subtaskTitle,
                            done = subtaskDone,
                            position = index,
                        ),
                    ),
                )
            }

            tasks.add(
                LegacyTaskItem(
                    legacyId = legacyId,
                    task = Task(
                        id = 0L,
                        title = title,
                        summary = summary,
                        body = body,
                        starred = favorite,
                        status = status,
                        plannedDate = due,
                        plannedTime = plannedTime,
                        deadlineDate = deadline,
                        deadlineTime = deadlineTime,
                        listId = listId,
                    ),
                    subtasks = subtasks,
                    legacyNoteId = legacyNoteId,
                ),
            )
        }

        return LegacyTaskPlan(lists = lists, tasks = tasks)
    }

    private fun parseDateField(obj: JsonObject, name: String): String? {
        val raw = requireString(obj, name)
        if (raw.isEmpty()) {
            return null
        }
        if (!datePattern.matches(raw)) {
            throw err()
        }
        return raw
    }

    private fun parseTimeField(obj: JsonObject, name: String): String? {
        val raw = requireString(obj, name)
        if (raw.isEmpty()) {
            return null
        }
        if (!timePattern.matches(raw)) {
            throw err()
        }
        return raw
    }

    private fun arrayItems(root: JsonObject, name: String): List<JsonObject> {
        val element = root.get(name) ?: throw err()
        val array = element as? JsonArray ?: throw err()
        return array.map { it as? JsonObject ?: throw err() }
    }

    private fun requireString(obj: JsonObject, name: String): String {
        val element = obj.get(name) ?: throw err()
        val primitive = element as? JsonPrimitive ?: throw err()
        if (!primitive.isString) {
            throw err()
        }
        return primitive.asString
    }

    private fun requireBoolean(obj: JsonObject, name: String): Boolean {
        val element = obj.get(name) ?: throw err()
        val primitive = element as? JsonPrimitive ?: throw err()
        if (!primitive.isBoolean) {
            throw err()
        }
        return primitive.asBoolean
    }

    private fun optionalNullableString(obj: JsonObject, name: String): String? {
        if (!obj.has(name)) {
            return null
        }
        val element = obj.get(name)
        if (element is JsonNull) {
            return null
        }
        val primitive = element as? JsonPrimitive ?: throw err()
        if (!primitive.isString) {
            throw err()
        }
        return primitive.asString
    }

    private fun err(): LegacyTaskMappingException = LegacyTaskMappingException()
}
