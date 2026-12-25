package com.unravel.lifelab.nativeapp

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.google.gson.JsonPrimitive

enum class LegacyMigrationError {
    INVALID_CATEGORY,
    INVALID_DONE,
    INVALID_DATA,
}

class LegacyMigrationException(val error: LegacyMigrationError) : Exception(error.name)

object LegacySchemaMigration {
    private val categories = listOf("body", "mind", "fitness", "nutrition", "sleep", "medical")
    private const val epochDate = "1970-01-01T00:00:00.000Z"

    fun toV3(doc: LegacyJsonDocument): LegacyJsonDocument {
        LegacyRelations.validate(doc)
        val root = when (doc.version) {
            1 -> migrateV2(initializeV1(deepCopyObject(doc.root)))
            2 -> migrateV2(deepCopyObject(doc.root))
            3 -> deepCopyObject(doc.root)
            else -> throw LegacyJsonException(LegacyJsonError.UNSUPPORTED_VERSION)
        }
        root.addProperty("version", 3)
        val result = LegacyJsonDocument(version = 3, originalJson = doc.originalJson, root = root)
        LegacyRelations.validate(result)
        return result
    }

    private fun initializeV1(root: JsonObject): JsonObject {
        val folders = arrayItems(root, "folders")
        val taken = LinkedHashSet<String>()
        for (folder in folders) {
            taken.add(idOf(folder))
        }
        val topics = LinkedHashMap<String, String>()
        for (category in categories) {
            var id = "topic-$category"
            while (taken.contains(id)) {
                id += "-"
            }
            if (id.length > 128) throw LegacyMigrationException(LegacyMigrationError.INVALID_DATA)
            taken.add(id)
            topics[category] = id
        }

        val migratedFolders = JsonArray()
        for ((order, category) in categories.withIndex()) {
            val topic = JsonObject()
            topic.addProperty("id", topics.getValue(category))
            topic.addProperty("date", epochDate)
            topic.addProperty("name", "")
            topic.addProperty("category", category)
            topic.add("parent", JsonNull.INSTANCE)
            topic.addProperty("defaultTopic", category)
            topic.addProperty("color", category)
            topic.addProperty("icon", "folder")
            topic.addProperty("order", order)
            topic.add("scopes", scopesFor(category))
            migratedFolders.add(topic)
        }
        for ((order, folder) in folders.withIndex()) {
            val category = requireCategory(folder)
            val migrated = deepCopyObject(folder)
            val parent = migrated.get("parent")
            if (parent == null || parent is JsonNull) {
                migrated.addProperty("parent", topics.getValue(category))
            }
            migrated.addProperty("order", order)
            migrated.addProperty("color", category)
            migrated.addProperty("icon", "folder")
            migrated.add("scopes", scopesFor(category))
            migratedFolders.add(migrated)
        }

        val migratedNotes = JsonArray()
        for (note in arrayItems(root, "notes")) {
            val category = requireCategory(note)
            val migrated = deepCopyObject(note)
            val folder = migrated.get("folder")
            if (folder == null || folder is JsonNull) {
                migrated.addProperty("folder", topics.getValue(category))
            }
            if (!migrated.has("created") || migrated.get("created") is JsonNull) {
                if (migrated.has("date")) {
                    migrated.add("created", deepCopy(migrated.get("date")))
                } else {
                    migrated.remove("created")
                }
            }
            if (!migrated.has("source") || migrated.get("source") is JsonNull) {
                migrated.addProperty("source", "unspecified")
            }
            if (!migrated.has("tags") || migrated.get("tags") is JsonNull) {
                migrated.add("tags", JsonArray())
            }
            if (!migrated.has("properties") || migrated.get("properties") is JsonNull) {
                migrated.add("properties", JsonObject())
            }
            if (!migrated.has("favorite") || migrated.get("favorite") is JsonNull) {
                migrated.addProperty("favorite", false)
            }
            migrated.add("scopes", scopesFor(category))
            migratedNotes.add(migrated)
        }

        val migratedTasks = JsonArray()
        for (task in arrayItems(root, "tasks")) {
            val category = requireCategory(task)
            val doneElement = task.get("done")
            val done = doneElement as? JsonPrimitive
            if (done == null || !done.isBoolean) {
                throw LegacyMigrationException(LegacyMigrationError.INVALID_DONE)
            }
            val migrated = deepCopyObject(task)
            migrated.addProperty("status", if (done.asBoolean) "done" else "todo")
            defaultString(migrated, "summary", "")
            defaultString(migrated, "body", "")
            defaultBoolean(migrated, "important", false)
            if (!migrated.has("subtasks") || migrated.get("subtasks") is JsonNull) {
                migrated.add("subtasks", JsonArray())
            }
            if (!migrated.has("list") || migrated.get("list") is JsonNull) {
                migrated.addProperty("list", category)
            }
            migrated.add("scopes", scopesFor(category))
            migratedTasks.add(migrated)
        }

        root.addProperty("version", 2)
        root.add("folders", migratedFolders)
        root.add("notes", migratedNotes)
        root.add("tasks", migratedTasks)
        if (!root.has("propertyDefinitions") || root.get("propertyDefinitions") is JsonNull) {
            root.add("propertyDefinitions", JsonArray())
        }
        return root
    }

    private fun migrateV2(root: JsonObject): JsonObject {
        val tasks = arrayItems(root, "tasks")
        val listIds = LinkedHashSet<String>()
        listIds.add("inbox")
        listIds.addAll(categories)
        for (task in tasks) {
            val listElement = task.get("list")
            val listPrimitive = listElement as? JsonPrimitive
            if (listPrimitive == null || !listPrimitive.isString) {
                throw LegacyMigrationException(LegacyMigrationError.INVALID_DATA)
            }
            val listId = listPrimitive.asString
            if (listId.isEmpty() || listId.length > 128) throw LegacyMigrationException(LegacyMigrationError.INVALID_DATA)
            listIds.add(listId)
        }

        val taskLists = JsonArray()
        var order = 0
        for (id in listIds) {
            val list = JsonObject()
            list.addProperty("id", id)
            list.addProperty(
                "name",
                if (id == "inbox" || id in categories) "" else id.take(100),
            )
            list.addProperty("color", if (id in categories) id else "body")
            list.addProperty("icon", if (id == "inbox") "inbox" else "folder")
            list.addProperty("order", order)
            order += 1
            taskLists.add(list)
        }

        val migratedTasks = JsonArray()
        for (task in tasks) {
            val migrated = deepCopyObject(task)
            if (!migrated.has("favorite") || migrated.get("favorite") is JsonNull) {
                val important = migrated.get("important")
                if (important != null && important !is JsonNull) {
                    migrated.add("favorite", deepCopy(important))
                } else {
                    migrated.addProperty("favorite", false)
                }
            }
            defaultString(migrated, "deadline", "")
            defaultString(migrated, "plannedTime", "")
            defaultString(migrated, "deadlineTime", "")
            migratedTasks.add(migrated)
        }

        root.addProperty("version", 3)
        root.add("taskLists", taskLists)
        root.add("tasks", migratedTasks)
        return root
    }

    private fun arrayItems(root: JsonObject, name: String): List<JsonObject> {
        val element = root.get(name) ?: return emptyList()
        val array = element as? JsonArray
            ?: throw LegacyMigrationException(LegacyMigrationError.INVALID_DATA)
        return array.map {
            it as? JsonObject ?: throw LegacyMigrationException(LegacyMigrationError.INVALID_DATA)
        }
    }

    private fun idOf(obj: JsonObject): String {
        val element = obj.get("id")
        val primitive = element as? JsonPrimitive
        if (primitive == null || !primitive.isString) {
            throw LegacyMigrationException(LegacyMigrationError.INVALID_DATA)
        }
        return primitive.asString
    }

    private fun requireCategory(obj: JsonObject): String {
        val element = obj.get("category")
        val primitive = element as? JsonPrimitive
        if (primitive == null || !primitive.isString) {
            throw LegacyMigrationException(LegacyMigrationError.INVALID_CATEGORY)
        }
        val category = primitive.asString
        if (category !in categories) {
            throw LegacyMigrationException(LegacyMigrationError.INVALID_CATEGORY)
        }
        return category
    }

    private fun scopesFor(category: String): JsonArray {
        val scopes = JsonArray()
        when (category) {
            "mind" -> scopes.add("mental")
            "medical" -> scopes.add("medical")
        }
        return scopes
    }

    private fun defaultString(obj: JsonObject, key: String, default: String) {
        if (!obj.has(key) || obj.get(key) is JsonNull) {
            obj.addProperty(key, default)
        }
    }

    private fun defaultBoolean(obj: JsonObject, key: String, default: Boolean) {
        if (!obj.has(key) || obj.get(key) is JsonNull) {
            obj.addProperty(key, default)
        }
    }

    private fun deepCopyObject(obj: JsonObject): JsonObject {
        val copy = JsonObject()
        for ((key, value) in obj.entrySet()) {
            copy.add(key, deepCopy(value))
        }
        return copy
    }

    private fun deepCopy(element: JsonElement): JsonElement {
        return when (element) {
            is JsonObject -> deepCopyObject(element)
            is JsonArray -> {
                val copy = JsonArray()
                for (item in element) {
                    copy.add(deepCopy(item))
                }
                copy
            }
            else -> element
        }
    }
}
