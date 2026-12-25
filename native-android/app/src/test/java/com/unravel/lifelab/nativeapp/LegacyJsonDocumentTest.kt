package com.unravel.lifelab.nativeapp

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class LegacyJsonDocumentTest {

    private fun minimalRoot(version: Int): JsonObject {
        val root = JsonObject()
        root.addProperty("version", version)
        root.add("settings", JsonObject())
        root.add("notes", JsonArray())
        root.add("tasks", JsonArray())
        root.add("records", JsonArray())
        root.add("experiments", JsonArray())
        return root
    }

    private fun v2Root(): JsonObject {
        val root = minimalRoot(2)
        root.add("folders", JsonArray())
        root.add("propertyDefinitions", JsonArray())
        return root
    }

    private fun v3Root(): JsonObject {
        val root = v2Root()
        root.addProperty("version", 3)
        root.add("taskLists", JsonArray())
        return root
    }

    private fun expectError(raw: String, expected: LegacyJsonError) {
        try {
            LegacyJsonParser.parse(raw)
            fail("Expected $expected")
        } catch (e: LegacyJsonException) {
            assertEquals(expected, e.error)
        }
    }

    @Test
    fun v1AllowsOptionalCollectionsToBeAbsent() {
        val doc = LegacyJsonParser.parse(minimalRoot(1).toString())
        assertEquals(1, doc.version)
        assertFalse(doc.root.has("folders"))
        assertFalse(doc.root.has("propertyDefinitions"))
        assertFalse(doc.root.has("taskLists"))
    }

    @Test
    fun v2RequiresFoldersAndPropertyDefinitions() {
        expectError(minimalRoot(2).toString(), LegacyJsonError.MISSING_COLLECTION)
        val missingPropertyDefinitions = minimalRoot(2)
        missingPropertyDefinitions.add("folders", JsonArray())
        expectError(missingPropertyDefinitions.toString(), LegacyJsonError.MISSING_COLLECTION)
    }

    @Test
    fun v2AllowsTaskListsToBeAbsent() {
        val doc = LegacyJsonParser.parse(v2Root().toString())
        assertEquals(2, doc.version)
        assertTrue(doc.root.has("folders"))
        assertTrue(doc.root.has("propertyDefinitions"))
        assertFalse(doc.root.has("taskLists"))
    }

    @Test
    fun v3RequiresTaskLists() {
        val missingTaskLists = v2Root()
        missingTaskLists.addProperty("version", 3)
        expectError(missingTaskLists.toString(), LegacyJsonError.MISSING_COLLECTION)
        val doc = LegacyJsonParser.parse(v3Root().toString())
        assertEquals(3, doc.version)
        assertEquals(3, doc.version)
        assertTrue(doc.root.has("taskLists"))
    }

    @Test
    fun v3PreservesArbitraryIdsInAllCollections() {
        val root = v3Root()
        val ids = mapOf(
            "notes" to "note-任意-01",
            "tasks" to "task id with spaces",
            "records" to "rec/42",
            "experiments" to "exp-🚀",
            "folders" to "folder-@#%",
            "propertyDefinitions" to "prop-αβγ",
            "taskLists" to "all",
        )
        for ((collection, id) in ids) {
            val item = JsonObject()
            item.addProperty("id", id)
            root.getAsJsonArray(collection).add(item)
        }
        val doc = LegacyJsonParser.parse(root.toString())
        for ((collection, id) in ids) {
            val parsed = doc.root.getAsJsonArray(collection)[0].asJsonObject
            assertEquals(id, parsed.get("id").asString)
        }
    }

    @Test
    fun bomAndWhitespaceArePreservedInOriginalJson() {
        val body = "  {\n\t\"version\" : 1 ,\r\n \"settings\" : { } ,\n" +
            "\"notes\":[],\"tasks\":[],\"records\":[],\"experiments\":[]," +
            "\"custom\":\"keep-me\"\n}  \n"
        val raw = "\uFEFF$body"
        val doc = LegacyJsonParser.parse(raw)
        assertEquals(raw, doc.originalJson)
        assertEquals(1, doc.version)
        assertEquals("keep-me", doc.root.get("custom").asString)
    }

    @Test
    fun longChineseBodyPayloadIsPreserved() {
        val body = "汉".repeat(150_000)
        val root = minimalRoot(1)
        val note = JsonObject()
        note.addProperty("id", "long-note")
        note.addProperty("title", "短标题")
        note.addProperty("body", body)
        root.getAsJsonArray("notes").add(note)
        val doc = LegacyJsonParser.parse(root.toString())
        val parsed = doc.root.getAsJsonArray("notes")[0].asJsonObject
        assertEquals("短标题", parsed.get("title").asString)
        assertEquals(150_000, parsed.get("body").asString.length)
        assertEquals(body, parsed.get("body").asString)
    }

    @Test
    fun base64AndFalseZeroVersusMissingArePreserved() {
        val root = minimalRoot(1)
        val data = JsonObject()
        data.addProperty("encoded", "YQ==")
        data.addProperty("flag", false)
        data.addProperty("count", 0)
        root.add("data", data)
        val doc = LegacyJsonParser.parse(root.toString())
        val parsedData = doc.root.getAsJsonObject("data")
        assertEquals("YQ==", parsedData.get("encoded").asString)
        assertTrue(parsedData.has("flag"))
        assertFalse(parsedData.get("flag").asBoolean)
        assertTrue(parsedData.has("count"))
        assertEquals(0, parsedData.get("count").asInt)
        assertFalse(parsedData.has("missing"))
    }

    @Test
    fun unknownRootAndDataFieldsArePreserved() {
        val root = minimalRoot(1)
        val unknownRoot = JsonObject()
        unknownRoot.addProperty("label", "root-extra")
        root.add("unknownRoot", unknownRoot)
        val data = JsonObject()
        data.addProperty("mystery", 7)
        data.add("nested", JsonObject().apply { addProperty("deep", true) })
        root.add("data", data)
        val doc = LegacyJsonParser.parse(root.toString())
        assertEquals("root-extra", doc.root.getAsJsonObject("unknownRoot").get("label").asString)
        val parsedData = doc.root.getAsJsonObject("data")
        assertEquals(7, parsedData.get("mystery").asInt)
        assertTrue(parsedData.getAsJsonObject("nested").get("deep").asBoolean)
        assertFalse(doc.root.has("absentUnknown"))
    }

    @Test
    fun recordsAndExperimentsHistoryArePreserved() {
        val root = minimalRoot(1)
        val records = JsonArray()
        records.add(JsonObject().apply {
            addProperty("id", "rec-1")
            addProperty("title", "记录")
            add("history", JsonArray().apply {
                add(JsonObject().apply {
                    addProperty("at", "2026-01-01T10:00:00Z")
                    addProperty("action", "created")
                    add("meta", JsonObject().apply { addProperty("rev", 1) })
                })
            })
        })
        root.add("records", records)
        val experiments = JsonArray()
        experiments.add(JsonObject().apply {
            addProperty("id", "exp-1")
            add("history", JsonArray().apply {
                add(JsonObject().apply {
                    addProperty("at", "2026-02-02")
                    addProperty("change", "updated")
                })
                add(JsonObject().apply {
                    addProperty("at", "2026-02-03")
                    addProperty("change", "archived")
                })
            })
        })
        root.add("experiments", experiments)
        val doc = LegacyJsonParser.parse(root.toString())
        val recordHistory = doc.root.getAsJsonArray("records")[0].asJsonObject
            .getAsJsonArray("history")
        assertEquals(1, recordHistory.size())
        assertEquals("created", recordHistory[0].asJsonObject.get("action").asString)
        assertEquals(1, recordHistory[0].asJsonObject.getAsJsonObject("meta").get("rev").asInt)
        val expHistory = doc.root.getAsJsonArray("experiments")[0].asJsonObject
            .getAsJsonArray("history")
        assertEquals(2, expHistory.size())
        assertEquals("updated", expHistory[0].asJsonObject.get("change").asString)
        assertEquals("archived", expHistory[1].asJsonObject.get("change").asString)
    }

    @Test
    fun missingAlwaysRequiredCollectionIsRejected() {
        val root = minimalRoot(1)
        root.remove("experiments")
        expectError(root.toString(), LegacyJsonError.MISSING_COLLECTION)
    }

    @Test
    fun malformedJsonIsRejected() {
        expectError("{\"version\":1", LegacyJsonError.MALFORMED_JSON)
        expectError("{\"version\":1,\"settings\":{},}", LegacyJsonError.MALFORMED_JSON)
        expectError("", LegacyJsonError.MALFORMED_JSON)
    }

    @Test
    fun nonObjectRootIsRejected() {
        for (raw in listOf("[1,2,3]", "\"text\"", "123", "true", "null")) {
            expectError(raw, LegacyJsonError.ROOT_NOT_OBJECT)
        }
    }

    @Test
    fun trailingContentIsRejected() {
        val raw = minimalRoot(1).toString() + " {}"
        expectError(raw, LegacyJsonError.TRAILING_CONTENT)
    }

    @Test
    fun duplicateObjectMemberAndEscapedAliasAreRejected() {
        expectError("{\"version\":1,\"version\":1}", LegacyJsonError.DUPLICATE_MEMBER)
        val escapedAlias = "{\"version\":1,\"settings\":{},\"notes\":[],\"tasks\":[]," +
            "\"records\":[],\"experiments\":[],\"x\":1,\"\\u0078\":2}"
        expectError(escapedAlias, LegacyJsonError.DUPLICATE_MEMBER)
    }

    @Test
    fun duplicateCollectionIdsAreRejected() {
        val root = minimalRoot(1)
        val notes = root.getAsJsonArray("notes")
        notes.add(JsonObject().apply { addProperty("id", "dup") })
        notes.add(JsonObject().apply { addProperty("id", "dup") })
        expectError(root.toString(), LegacyJsonError.DUPLICATE_ID)
    }

    @Test
    fun emptyAndNumericAndTooLongIdsAreRejected() {
        val emptyId = minimalRoot(1)
        emptyId.getAsJsonArray("notes").add(JsonObject().apply { addProperty("id", "") })
        expectError(emptyId.toString(), LegacyJsonError.INVALID_ID)

        val numericId = minimalRoot(1)
        numericId.getAsJsonArray("notes").add(JsonObject().apply { addProperty("id", 7) })
        expectError(numericId.toString(), LegacyJsonError.INVALID_ID)

        val booleanId = minimalRoot(1)
        booleanId.getAsJsonArray("tasks").add(JsonObject().apply { addProperty("id", true) })
        expectError(booleanId.toString(), LegacyJsonError.INVALID_ID)

        val longId = minimalRoot(1)
        longId.getAsJsonArray("records").add(JsonObject().apply { addProperty("id", "a".repeat(129)) })
        expectError(longId.toString(), LegacyJsonError.INVALID_ID)
    }

    @Test
    fun invalidCollectionTypeIsRejected() {
        val notArray = minimalRoot(1)
        notArray.add("notes", JsonObject())
        expectError(notArray.toString(), LegacyJsonError.INVALID_COLLECTION)

        val nonObjectItem = minimalRoot(1)
        nonObjectItem.getAsJsonArray("tasks").add("not-an-object")
        expectError(nonObjectItem.toString(), LegacyJsonError.INVALID_COLLECTION)

        val foldersNotArray = v2Root()
        foldersNotArray.addProperty("folders", "nope")
        expectError(foldersNotArray.toString(), LegacyJsonError.INVALID_COLLECTION)
    }

    @Test
    fun unsupportedVersionsAreRejected() {
        for (literal in listOf("99", "\"3\"", "3.0", "0", "-1", "true", "null")) {
            val raw = "{\"version\":$literal,\"settings\":{},\"notes\":[],\"tasks\":[]," +
                "\"records\":[],\"experiments\":[],\"folders\":[]," +
                "\"propertyDefinitions\":[],\"taskLists\":[]}"
            expectError(raw, LegacyJsonError.UNSUPPORTED_VERSION)
        }
    }

    @Test
    fun overDepthNestingIsRejected() {
        val raw = "{\"deep\":" + "[".repeat(128) + "]".repeat(128) + "}"
        expectError(raw, LegacyJsonError.DEPTH_EXCEEDED)
    }

    @Test
    fun invalidNumbersAreRejected() {
        val invalidLiterals = listOf("01", "1.", ".5", "+1", "NaN", "Infinity", "1e", "-")
        for (literal in invalidLiterals) {
            val raw = "{\"num\":$literal}"
            try {
                LegacyJsonParser.parse(raw)
                fail("Expected invalid number rejection for $literal")
            } catch (e: LegacyJsonException) {
                assertTrue(
                    "Unexpected error ${e.error} for $literal",
                    e.error == LegacyJsonError.INVALID_NUMBER ||
                        e.error == LegacyJsonError.MALFORMED_JSON,
                )
            }
        }
    }

    @Test
    fun genericExceptionMessageDoesNotLeakFixtureText() {
        val secret = "PRIVATE_SECRET_FIXTURE_TEXT_9f3a"
        val raw = "{\"secret\":\"$secret\",}"
        try {
            LegacyJsonParser.parse(raw)
            fail("Expected malformed JSON rejection")
        } catch (e: LegacyJsonException) {
            assertEquals(LegacyJsonError.MALFORMED_JSON, e.error)
            assertNotNull(e.message)
            assertFalse(e.message!!.contains(secret))
            assertFalse(e.message!!.contains("PRIVATE"))
            assertEquals("MALFORMED_JSON", e.message)
        }
    }
}
