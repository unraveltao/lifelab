package com.unravel.lifelab.nativeapp

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.google.gson.JsonPrimitive
import com.google.gson.Strictness
import com.google.gson.internal.LazilyParsedNumber
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import java.io.StringReader

data class LegacyJsonDocument(
    val version: Int,
    val originalJson: String,
    val root: JsonObject,
)

enum class LegacyJsonError {
    TOO_LARGE,
    MALFORMED_JSON,
    DUPLICATE_MEMBER,
    DEPTH_EXCEEDED,
    TRAILING_CONTENT,
    ROOT_NOT_OBJECT,
    INVALID_NUMBER,
    UNSUPPORTED_VERSION,
    MISSING_COLLECTION,
    INVALID_COLLECTION,
    INVALID_ID,
    DUPLICATE_ID,
    TOO_MANY_ITEMS,
}

class LegacyJsonException(val error: LegacyJsonError) : Exception(error.name)

object LegacyJsonParser {
    private const val MAX_BYTES = 48 * 1024 * 1024
    private const val MAX_DEPTH = 128
    private const val MAX_ITEMS = 50_000
    private const val MAX_ID_LENGTH = 128

    private val integerPattern = Regex("-?(0|[1-9][0-9]*)")
    private val numberPattern = Regex("-?(0|[1-9][0-9]*)(\\.[0-9]+)?([eE][+-]?[0-9]+)?")

    private val alwaysRequiredCollections = listOf("notes", "tasks", "records", "experiments")

    fun parse(raw: String): LegacyJsonDocument {
        if (raw.toByteArray(Charsets.UTF_8).size > MAX_BYTES) {
            throw LegacyJsonException(LegacyJsonError.TOO_LARGE)
        }
        val source = if (raw.startsWith("\uFEFF")) raw.substring(1) else raw
        val root = parseRoot(source)
        val version = readVersion(root)
        validateSchema(root, version)
        return LegacyJsonDocument(version = version, originalJson = raw, root = root)
    }

    private fun parseRoot(source: String): JsonObject {
        try {
            val reader = JsonReader(StringReader(source))
            reader.setStrictness(Strictness.STRICT)
            if (reader.peek() != JsonToken.BEGIN_OBJECT) {
                throw LegacyJsonException(LegacyJsonError.ROOT_NOT_OBJECT)
            }
            val root = readObject(reader, 0)
            val end = try {
                reader.peek()
            } catch (_: Exception) {
                throw LegacyJsonException(LegacyJsonError.TRAILING_CONTENT)
            }
            if (end != JsonToken.END_DOCUMENT) {
                throw LegacyJsonException(LegacyJsonError.TRAILING_CONTENT)
            }
            return root
        } catch (e: LegacyJsonException) {
            throw e
        } catch (_: Exception) {
            throw LegacyJsonException(LegacyJsonError.MALFORMED_JSON)
        }
    }

    private fun readElement(reader: JsonReader, depth: Int): JsonElement {
        return when (reader.peek()) {
            JsonToken.BEGIN_OBJECT -> readObject(reader, depth)
            JsonToken.BEGIN_ARRAY -> readArray(reader, depth)
            JsonToken.STRING -> JsonPrimitive(reader.nextString())
            JsonToken.NUMBER -> readNumber(reader)
            JsonToken.BOOLEAN -> JsonPrimitive(reader.nextBoolean())
            JsonToken.NULL -> {
                reader.nextNull()
                JsonNull.INSTANCE
            }
            else -> throw LegacyJsonException(LegacyJsonError.MALFORMED_JSON)
        }
    }

    private fun readObject(reader: JsonReader, depth: Int): JsonObject {
        val nextDepth = depth + 1
        if (nextDepth > MAX_DEPTH) {
            throw LegacyJsonException(LegacyJsonError.DEPTH_EXCEEDED)
        }
        reader.beginObject()
        val obj = JsonObject()
        while (reader.hasNext()) {
            val name = reader.nextName()
            if (obj.has(name)) {
                throw LegacyJsonException(LegacyJsonError.DUPLICATE_MEMBER)
            }
            obj.add(name, readElement(reader, nextDepth))
        }
        reader.endObject()
        return obj
    }

    private fun readArray(reader: JsonReader, depth: Int): JsonArray {
        val nextDepth = depth + 1
        if (nextDepth > MAX_DEPTH) {
            throw LegacyJsonException(LegacyJsonError.DEPTH_EXCEEDED)
        }
        reader.beginArray()
        val array = JsonArray()
        while (reader.hasNext()) {
            array.add(readElement(reader, nextDepth))
        }
        reader.endArray()
        return array
    }

    private fun readNumber(reader: JsonReader): JsonPrimitive {
        val lexical = reader.nextString()
        if (!numberPattern.matches(lexical)) {
            throw LegacyJsonException(LegacyJsonError.INVALID_NUMBER)
        }
        return JsonPrimitive(LazilyParsedNumber(lexical))
    }

    private fun readVersion(root: JsonObject): Int {
        val element = root.get("version")
        val primitive = element as? JsonPrimitive
        if (primitive == null || !primitive.isNumber) {
            throw LegacyJsonException(LegacyJsonError.UNSUPPORTED_VERSION)
        }
        val lexical = primitive.asString
        if (!integerPattern.matches(lexical)) {
            throw LegacyJsonException(LegacyJsonError.UNSUPPORTED_VERSION)
        }
        val version = lexical.toIntOrNull()
        if (version != 1 && version != 2 && version != 3) {
            throw LegacyJsonException(LegacyJsonError.UNSUPPORTED_VERSION)
        }
        return version
    }

    private fun validateSchema(root: JsonObject, version: Int) {
        val settings = root.get("settings")
        if (settings !is JsonObject) {
            throw LegacyJsonException(LegacyJsonError.MISSING_COLLECTION)
        }
        for (name in alwaysRequiredCollections) {
            validateCollection(root, name, required = true)
        }
        validateCollection(root, "folders", required = version >= 2)
        validateCollection(root, "propertyDefinitions", required = version >= 2)
        validateCollection(root, "taskLists", required = version >= 3)
    }

    private fun validateCollection(root: JsonObject, name: String, required: Boolean) {
        val element = root.get(name)
        if (element == null) {
            if (required) {
                throw LegacyJsonException(LegacyJsonError.MISSING_COLLECTION)
            }
            return
        }
        if (element !is JsonArray) {
            throw LegacyJsonException(LegacyJsonError.INVALID_COLLECTION)
        }
        if (element.size() > MAX_ITEMS) {
            throw LegacyJsonException(LegacyJsonError.TOO_MANY_ITEMS)
        }
        val ids = HashSet<String>(element.size())
        for (item in element) {
            if (item !is JsonObject) {
                throw LegacyJsonException(LegacyJsonError.INVALID_COLLECTION)
            }
            val idElement = item.get("id")
            val idPrimitive = idElement as? JsonPrimitive
            if (idPrimitive == null || !idPrimitive.isString) {
                throw LegacyJsonException(LegacyJsonError.INVALID_ID)
            }
            val id = idPrimitive.asString
            if (id.isEmpty() || id.length > MAX_ID_LENGTH) {
                throw LegacyJsonException(LegacyJsonError.INVALID_ID)
            }
            if (!ids.add(id)) {
                throw LegacyJsonException(LegacyJsonError.DUPLICATE_ID)
            }
        }
    }
}
