package com.unravel.lifelab.nativeapp

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.google.gson.JsonPrimitive

enum class LegacyRelationError {
    DANGLING_REFERENCE,
    CYCLE,
    WRONG_TYPE,
    CATEGORY_MISMATCH,
    INVALID_TASK_LIST,
    INVALID_SUBTASK,
    INVALID_PROPERTY,
}

class LegacyRelationException(val error: LegacyRelationError) : Exception(error.name)

object LegacyRelations {
    private const val MAX_SUBTASKS = 1000
    private const val MAX_ID_LENGTH = 128

    fun validate(doc: LegacyJsonDocument) {
        val root = doc.root
        val version = doc.version

        val folders = arrayItems(root, "folders")
        val folderById = HashMap<String, JsonObject>(folders.size)
        for (folder in folders) {
            folderById[idOf(folder)] = folder
        }

        val parentById = HashMap<String, String?>(folders.size)
        for (folder in folders) {
            val id = idOf(folder)
            val parent = when (val element = folder.get("parent")) {
                is JsonNull -> null
                is JsonPrimitive -> if (element.isString) element.asString else throw err(LegacyRelationError.WRONG_TYPE)
                else -> throw err(LegacyRelationError.WRONG_TYPE)
            }
            if (parent != null && !folderById.containsKey(parent)) {
                throw err(LegacyRelationError.DANGLING_REFERENCE)
            }
            parentById[id] = parent
            if (version == 1 && parent != null) {
                val childCategory = stringField(folder, "category")
                val parentCategory = stringField(folderById.getValue(parent), "category")
                if (childCategory != parentCategory) {
                    throw err(LegacyRelationError.CATEGORY_MISMATCH)
                }
            }
        }
        detectCycles(folders, parentById)

        val notes = arrayItems(root, "notes")
        val noteIds = HashSet<String>(notes.size)
        for (note in notes) {
            noteIds.add(idOf(note))
        }
        for (note in notes) {
            validateNote(note, version, folderById)
        }

        val taskListIds = HashSet<String>()
        if (version == 3) {
            for (list in arrayItems(root, "taskLists")) {
                taskListIds.add(idOf(list))
            }
            if (!taskListIds.contains("inbox")) {
                throw err(LegacyRelationError.INVALID_TASK_LIST)
            }
        }

        if (version >= 2) {
            val definitions = HashMap<String, JsonObject>()
            for (definition in arrayItems(root, "propertyDefinitions")) {
                definitions[idOf(definition)] = definition
            }
            for (note in notes) {
                validateProperties(note, definitions, noteIds)
            }
        }

        for (task in arrayItems(root, "tasks")) {
            validateTask(task, version, noteIds, taskListIds)
        }
    }

    private fun detectCycles(folders: List<JsonObject>, parentById: Map<String, String?>) {
        val state = HashMap<String, Int>(folders.size)
        for (folder in folders) {
            val start = idOf(folder)
            if (state[start] == 2) continue
            val path = ArrayList<String>()
            var current: String? = start
            while (current != null) {
                when (state[current]) {
                    1 -> throw err(LegacyRelationError.CYCLE)
                    2 -> break
                    else -> {
                        state[current] = 1
                        path.add(current)
                        current = parentById[current]
                    }
                }
            }
            for (id in path) {
                state[id] = 2
            }
        }
    }

    private fun validateNote(note: JsonObject, version: Int, folderById: Map<String, JsonObject>) {
        val folderElement = note.get("folder")
        val folderId: String? = when {
            folderElement == null -> if (version == 1) {
                null
            } else {
                throw err(LegacyRelationError.WRONG_TYPE)
            }
            folderElement is JsonNull -> null
            folderElement is JsonPrimitive && folderElement.isString -> folderElement.asString
            else -> throw err(LegacyRelationError.WRONG_TYPE)
        }
        if (folderId != null) {
            val folder = folderById[folderId] ?: throw err(LegacyRelationError.DANGLING_REFERENCE)
            if (version == 1) {
                val noteCategory = stringField(note, "category")
                val folderCategory = stringField(folder, "category")
                if (noteCategory != folderCategory) {
                    throw err(LegacyRelationError.CATEGORY_MISMATCH)
                }
            }
        }
    }

    private fun validateTask(
        task: JsonObject,
        version: Int,
        noteIds: Set<String>,
        taskListIds: Set<String>,
    ) {
        val listElement = task.get("list")
        when (version) {
            1 -> if (listElement != null && listElement !is JsonNull) {
                val listPrimitive = listElement as? JsonPrimitive
                if (listPrimitive == null || !listPrimitive.isString || listPrimitive.asString.isEmpty()) {
                    throw err(LegacyRelationError.INVALID_TASK_LIST)
                }
            }
            2 -> {
                val listPrimitive = listElement as? JsonPrimitive
                if (listPrimitive == null || !listPrimitive.isString || listPrimitive.asString.isEmpty()) {
                    throw err(LegacyRelationError.INVALID_TASK_LIST)
                }
            }
            else -> {
                val listPrimitive = listElement as? JsonPrimitive
                if (listPrimitive == null || !listPrimitive.isString || listPrimitive.asString.isEmpty()) {
                    throw err(LegacyRelationError.INVALID_TASK_LIST)
                }
                if (!taskListIds.contains(listPrimitive.asString)) {
                    throw err(LegacyRelationError.DANGLING_REFERENCE)
                }
            }
        }

        val noteIdElement = task.get("noteId")
        if (noteIdElement != null && noteIdElement !is JsonNull) {
            val noteIdPrimitive = noteIdElement as? JsonPrimitive
            if (noteIdPrimitive == null || !noteIdPrimitive.isString) {
                throw err(LegacyRelationError.WRONG_TYPE)
            }
            if (!noteIds.contains(noteIdPrimitive.asString)) {
                throw err(LegacyRelationError.DANGLING_REFERENCE)
            }
        }

        val subtasksElement = task.get("subtasks")
        if (subtasksElement == null) {
            if (version >= 2) {
                throw err(LegacyRelationError.INVALID_SUBTASK)
            }
        } else {
            validateSubtasks(subtasksElement)
        }
    }

    private fun validateSubtasks(element: JsonElement) {
        val array = element as? JsonArray ?: throw err(LegacyRelationError.WRONG_TYPE)
        if (array.size() > MAX_SUBTASKS) {
            throw err(LegacyRelationError.INVALID_SUBTASK)
        }
        val ids = HashSet<String>(array.size())
        for (item in array) {
            val subtask = item as? JsonObject ?: throw err(LegacyRelationError.WRONG_TYPE)
            val idElement = subtask.get("id")
            val idPrimitive = idElement as? JsonPrimitive
            if (idPrimitive == null || !idPrimitive.isString) {
                throw err(LegacyRelationError.INVALID_SUBTASK)
            }
            val id = idPrimitive.asString
            if (id.isEmpty() || id.length > MAX_ID_LENGTH) {
                throw err(LegacyRelationError.INVALID_SUBTASK)
            }
            if (!ids.add(id)) {
                throw err(LegacyRelationError.INVALID_SUBTASK)
            }

            val titleElement = subtask.get("title")
            val titlePrimitive = titleElement as? JsonPrimitive
            if (titlePrimitive == null || !titlePrimitive.isString || titlePrimitive.asString.isBlank()) {
                throw err(LegacyRelationError.INVALID_SUBTASK)
            }

            val doneElement = subtask.get("done")
            val donePrimitive = doneElement as? JsonPrimitive
            if (donePrimitive == null || !donePrimitive.isBoolean) {
                throw err(LegacyRelationError.INVALID_SUBTASK)
            }
        }
    }

    private fun validateProperties(
        note: JsonObject,
        definitions: Map<String, JsonObject>,
        noteIds: Set<String>,
    ) {
        val propertiesElement = note.get("properties") ?: return
        val properties = propertiesElement as? JsonObject ?: throw err(LegacyRelationError.WRONG_TYPE)
        for ((key, value) in properties.entrySet()) {
            val definition = definitions[key] ?: throw err(LegacyRelationError.INVALID_PROPERTY)
            val typeElement = definition.get("type")
            val typePrimitive = typeElement as? JsonPrimitive
            if (typePrimitive != null && typePrimitive.isString && typePrimitive.asString == "relation") {
                val valuePrimitive = value as? JsonPrimitive
                if (valuePrimitive == null || !valuePrimitive.isString) {
                    throw err(LegacyRelationError.WRONG_TYPE)
                }
                if (!noteIds.contains(valuePrimitive.asString)) {
                    throw err(LegacyRelationError.DANGLING_REFERENCE)
                }
            }
        }
    }

    private fun arrayItems(root: JsonObject, name: String): List<JsonObject> {
        val element = root.get(name) ?: return emptyList()
        val array = element as? JsonArray ?: throw err(LegacyRelationError.WRONG_TYPE)
        return array.map { it as? JsonObject ?: throw err(LegacyRelationError.WRONG_TYPE) }
    }

    private fun idOf(obj: JsonObject): String {
        val element = obj.get("id")
        val primitive = element as? JsonPrimitive
        if (primitive == null || !primitive.isString || primitive.asString.isEmpty()) {
            throw err(LegacyRelationError.WRONG_TYPE)
        }
        return primitive.asString
    }

    private fun stringField(obj: JsonObject, name: String): String {
        val element = obj.get(name)
        val primitive = element as? JsonPrimitive
        if (primitive == null || !primitive.isString) {
            throw err(LegacyRelationError.WRONG_TYPE)
        }
        return primitive.asString
    }

    private fun err(error: LegacyRelationError): LegacyRelationException = LegacyRelationException(error)
}
