package com.unravel.lifelab.nativeapp

import com.google.gson.JsonArray
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.google.gson.JsonPrimitive
import java.time.Instant
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException

data class LegacyNoteItem(
    val legacyId: String,
    val note: Note,
)

data class LegacyNotePlan(
    val folders: List<NoteFolder>,
    val notes: List<LegacyNoteItem>,
)

class LegacyNoteMappingException : Exception("INVALID_LEGACY_NOTE_MAPPING")

object LegacyNoteMapping {
    private val defaultTopicTitles = mapOf(
        "body" to "Body",
        "mind" to "Mind",
        "fitness" to "Fitness",
        "nutrition" to "Nutrition",
        "sleep" to "Sleep",
        "medical" to "Medical",
    )

    fun fromV3(doc: LegacyJsonDocument): LegacyNotePlan {
        if (doc.version != 3) {
            throw err()
        }
        LegacyRelations.validate(doc)

        val root = doc.root
        val folderObjects = arrayItems(root, "folders")
        val folderIds = HashSet<String>(folderObjects.size)
        val pendingFolders = ArrayList<PendingFolder>(folderObjects.size)

        for (folder in folderObjects) {
            val id = requireString(folder, "id")
            if (id.isEmpty() || !folderIds.add(id)) {
                throw err()
            }
            val rawName = requireString(folder, "name")
            val parentId = requireNullableString(folder, "parent")
            val defaultTopic = optionalNullableString(folder, "defaultTopic")
            pendingFolders.add(PendingFolder(id, rawName, parentId, defaultTopic))
        }

        val folders = ArrayList<NoteFolder>(pendingFolders.size)
        for (folder in pendingFolders) {
            if (folder.parentId != null && folder.parentId !in folderIds) {
                throw err()
            }
            val displayedName = if (folder.rawName.isNotBlank()) {
                folder.rawName
            } else {
                val topic = folder.defaultTopic?.takeIf { it.isNotBlank() }
                val title = if (topic != null) defaultTopicTitles[topic] else null
                title ?: folder.id
            }
            folders.add(NoteFolder(folder.id, displayedName, folder.parentId))
        }

        val notes = ArrayList<LegacyNoteItem>()
        for (note in arrayItems(root, "notes")) {
            val legacyId = requireString(note, "id")
            if (legacyId.isEmpty()) {
                throw err()
            }
            val title = requireString(note, "title")
            val body = requireString(note, "body")
            val starred = requireBoolean(note, "favorite")
            val date = requireString(note, "date")
            val updatedAt = parseTimestamp(date)
            val folderId = requireNullableString(note, "folder")
            if (folderId != null && folderId !in folderIds) {
                throw err()
            }
            notes.add(
                LegacyNoteItem(
                    legacyId = legacyId,
                    note = Note(
                        id = 0L,
                        title = title,
                        body = body,
                        starred = starred,
                        updatedAt = updatedAt,
                        folderId = folderId,
                    ),
                ),
            )
        }

        return LegacyNotePlan(folders = folders, notes = notes)
    }

    private data class PendingFolder(
        val id: String,
        val rawName: String,
        val parentId: String?,
        val defaultTopic: String?,
    )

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

    private fun requireNullableString(obj: JsonObject, name: String): String? {
        val element = obj.get(name) ?: throw err()
        if (element is JsonNull) {
            return null
        }
        val primitive = element as? JsonPrimitive ?: throw err()
        if (!primitive.isString) {
            throw err()
        }
        return primitive.asString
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

    private fun parseTimestamp(value: String): Long {
        return try {
            try {
                Instant.parse(value).toEpochMilli()
            } catch (_: DateTimeParseException) {
                OffsetDateTime.parse(value).toInstant().toEpochMilli()
            }
        } catch (_: RuntimeException) {
            throw err()
        }
    }

    private fun err(): LegacyNoteMappingException = LegacyNoteMappingException()
}
