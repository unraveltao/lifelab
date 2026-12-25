package com.unravel.lifelab.nativeapp

import com.google.gson.JsonArray
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class LegacySchemaMigrationTest {

    private fun readResource(name: String): String {
        val stream = javaClass.getResourceAsStream("/legacy-fixtures/$name")
            ?: throw AssertionError("Missing resource legacy-fixtures/$name")
        return stream.use { it.reader(Charsets.UTF_8).readText() }
    }

    private fun parseResource(name: String): LegacyJsonDocument {
        return LegacyJsonParser.parse(readResource(name))
    }

    private fun baseV1(): JsonObject {
        val root = JsonObject()
        root.addProperty("version", 1)
        root.add("settings", JsonObject())
        root.add("notes", JsonArray())
        root.add("tasks", JsonArray())
        root.add("records", JsonArray())
        root.add("experiments", JsonArray())
        return root
    }

    private fun baseV2(): JsonObject {
        val root = baseV1()
        root.addProperty("version", 2)
        root.add("folders", JsonArray())
        root.add("propertyDefinitions", JsonArray())
        return root
    }

    @Test
    fun v1FixtureMigratesToExpectedV3WithFullEqualityAndKeyValues() {
        val raw = readResource("v1.json")
        val doc = LegacyJsonParser.parse(raw)
        val migrated = LegacySchemaMigration.toV3(doc)
        val expected = parseResource("v1-expected-v3.json")

        assertEquals(3, migrated.version)
        assertEquals(expected.root, migrated.root)
        assertEquals(raw, migrated.originalJson)

        val migratedFolders = migrated.root.getAsJsonArray("folders")
        assertEquals("topic-medical", migratedFolders[5].asJsonObject.get("id").asString)
        assertEquals("1970-01-01T00:00:00.000Z", migratedFolders[0].asJsonObject.get("date").asString)

        val note = migrated.root.getAsJsonArray("notes")[0].asJsonObject
        assertEquals("legacy-medical", note.get("id").asString)
        assertEquals("模拟原文\n第二行", note.get("body").asString)
        assertEquals("2026-12-24T00:00:00.000Z", note.get("date").asString)
        assertEquals(
            "YQ==",
            note.getAsJsonArray("attachments")[0].asJsonObject.get("data").asString,
        )

        val record = migrated.root.getAsJsonArray("records")[0].asJsonObject
        assertEquals("record-1", record.get("id").asString)
        assertEquals(0, record.getAsJsonObject("metrics").get("mood").asInt)

        val experiment = migrated.root.getAsJsonArray("experiments")[0].asJsonObject
        assertEquals("lab-1", experiment.get("id").asString)
        assertEquals(1, experiment.getAsJsonArray("history").size())
        assertEquals(
            "旧计划",
            experiment.getAsJsonArray("history")[0].asJsonObject.get("plan").asString,
        )
        assertEquals(1, experiment.getAsJsonArray("observations").size())
    }

    @Test
    fun v2FixtureMigratesToExpectedV3WithFullEqualityAndKeyValues() {
        val raw = readResource("v2.json")
        val doc = LegacyJsonParser.parse(raw)
        val migrated = LegacySchemaMigration.toV3(doc)
        val expected = parseResource("v2-expected-v3.json")

        assertEquals(3, migrated.version)
        assertEquals(expected.root, migrated.root)
        assertEquals(raw, migrated.originalJson)

        val task = migrated.root.getAsJsonArray("tasks")[0].asJsonObject
        assertEquals("task-1", task.get("id").asString)
        assertEquals("all", task.get("list").asString)
        assertTrue(task.get("favorite").asBoolean)
        assertEquals("done", task.get("status").asString)

        val listIds = migrated.root.getAsJsonArray("taskLists").map {
            it.asJsonObject.get("id").asString
        }
        assertTrue(listIds.contains("all"))
        assertTrue(listIds.contains("inbox"))

        val record = migrated.root.getAsJsonArray("records")[0].asJsonObject
        assertEquals(0, record.getAsJsonObject("metrics").get("mood").asInt)
        val note = migrated.root.getAsJsonArray("notes")[0].asJsonObject
        assertEquals(
            "YQ==",
            note.getAsJsonArray("attachments")[0].asJsonObject.get("data").asString,
        )
    }

    @Test
    fun v3MigrationReturnsDeepCopyWithoutChangingContent() {
        val raw = readResource("v2-expected-v3.json")
        val doc = LegacyJsonParser.parse(raw)
        val originalSnapshot = doc.root.toString()
        val migrated = LegacySchemaMigration.toV3(doc)

        assertEquals(3, migrated.version)
        assertEquals(doc.root, migrated.root)
        assertNotSame(doc.root, migrated.root)
        assertNotSame(
            doc.root.getAsJsonObject("settings"),
            migrated.root.getAsJsonObject("settings"),
        )
        assertNotSame(
            doc.root.getAsJsonArray("notes"),
            migrated.root.getAsJsonArray("notes"),
        )
        assertEquals(raw, migrated.originalJson)

        migrated.root.getAsJsonObject("settings").addProperty("theme", "changed")
        migrated.root.getAsJsonArray("notes").remove(0)
        assertEquals(originalSnapshot, doc.root.toString())
        assertEquals("meadow", doc.root.getAsJsonObject("settings").get("theme").asString)
        assertEquals(2, doc.root.getAsJsonArray("notes").size())
    }

    @Test
    fun rawOriginalBomAndWhitespaceArePreservedExactlyForAllVersions() {
        val raws = listOf(
            1 to "\uFEFF  {\r\n\t\"version\" : 1 ,\n \"settings\" : { } ,\n" +
                "\"notes\":[],\"tasks\":[],\"records\":[],\"experiments\":[]," +
                "\"custom\":\"keep-v1\"\n}  \n",
            2 to "\uFEFF  {\r\n\t\"version\" : 2 ,\n \"settings\" : { } ,\n" +
                "\"folders\":[],\"propertyDefinitions\":[]," +
                "\"notes\":[],\"tasks\":[],\"records\":[],\"experiments\":[]," +
                "\"custom\":\"keep-v2\"\n}  \n",
            3 to "\uFEFF  {\r\n\t\"version\" : 3 ,\n \"settings\" : { } ,\n" +
                "\"folders\":[],\"propertyDefinitions\":[],\"taskLists\":[{\"id\":\"inbox\"}]," +
                "\"notes\":[],\"tasks\":[],\"records\":[],\"experiments\":[]," +
                "\"custom\":\"keep-v3\"\n}  \n",
        )
        for ((version, raw) in raws) {
            val doc = LegacyJsonParser.parse(raw)
            assertEquals(version, doc.version)
            assertEquals(raw, doc.originalJson)
            val migrated = LegacySchemaMigration.toV3(doc)
            assertEquals(3, migrated.version)
            assertEquals(raw, migrated.originalJson)
            assertTrue(migrated.originalJson.startsWith("\uFEFF"))
            assertTrue(migrated.originalJson.endsWith("}  \n"))
            assertEquals("keep-v$version", migrated.root.get("custom").asString)
        }
    }

    @Test
    fun sourceRootIsUnaffectedByMigrationAndMutatedResult() {
        for (fixture in listOf("v1.json", "v2.json")) {
            val raw = readResource(fixture)
            val doc = LegacyJsonParser.parse(raw)
            val sourceSnapshot = doc.root.toString()

            val migrated = LegacySchemaMigration.toV3(doc)
            assertEquals(sourceSnapshot, doc.root.toString())

            migrated.root.addProperty("mutated", true)
            migrated.root.getAsJsonObject("settings").addProperty("theme", "mutated")
            migrated.root.getAsJsonArray("notes").remove(0)
            migrated.root.getAsJsonArray("tasks").add(JsonObject().apply {
                addProperty("id", "injected")
            })

            assertEquals(sourceSnapshot, doc.root.toString())
            assertEquals(doc.version, doc.root.get("version").asInt)
            assertFalse(doc.root.has("mutated"))
            assertEquals("meadow", doc.root.getAsJsonObject("settings").get("theme").asString)
            assertEquals(2, doc.root.getAsJsonArray("notes").size())
            assertEquals(1, doc.root.getAsJsonArray("tasks").size())
        }
    }

    @Test
    fun v1TopicIdCollisionRetainsExistingFolderAndGeneratesDashSuffix() {
        val root = baseV1()
        root.add("folders", JsonArray().apply {
            add(JsonObject().apply {
                addProperty("id", "topic-medical")
                addProperty("category", "medical")
                addProperty("name", "existing medical")
                addProperty("date", "2026-01-01T00:00:00.000Z")
                add("parent", JsonNull.INSTANCE)
            })
            add(JsonObject().apply {
                addProperty("id", "topic-body")
                addProperty("category", "body")
                addProperty("name", "existing body")
                addProperty("date", "2026-01-01T00:00:00.000Z")
                add("parent", JsonNull.INSTANCE)
            })
        })

        val migrated = LegacySchemaMigration.toV3(LegacyJsonParser.parse(root.toString()))
        val folders = migrated.root.getAsJsonArray("folders").map { it.asJsonObject }

        val generatedMedical = folders.first {
            it.get("category").asString == "medical" && it.has("defaultTopic")
        }
        assertEquals("topic-medical-", generatedMedical.get("id").asString)

        val generatedBody = folders.first {
            it.get("category").asString == "body" && it.has("defaultTopic")
        }
        assertEquals("topic-body-", generatedBody.get("id").asString)

        val existingMedical = folders.first { it.get("id").asString == "topic-medical" }
        assertEquals("existing medical", existingMedical.get("name").asString)
        assertEquals("2026-01-01T00:00:00.000Z", existingMedical.get("date").asString)
        assertEquals("topic-medical-", existingMedical.get("parent").asString)
        assertFalse(existingMedical.has("defaultTopic"))

        val existingBody = folders.first { it.get("id").asString == "topic-body" }
        assertEquals("existing body", existingBody.get("name").asString)
        assertEquals("topic-body-", existingBody.get("parent").asString)
    }

    @Test
    fun invalidV1CategoryIsRejectedWithGenericMessageAndNoSecretLeak() {
        val secret = "PRIVATE_CATEGORY_SECRET_9f3a"
        val root = baseV1()
        root.getAsJsonArray("notes").add(JsonObject().apply {
            addProperty("id", "note-bad")
            addProperty("category", "bad-$secret")
            add("folder", JsonNull.INSTANCE)
            addProperty("title", secret)
            addProperty("body", secret)
        })
        try {
            LegacySchemaMigration.toV3(LegacyJsonParser.parse(root.toString()))
            fail("Expected invalid category rejection")
        } catch (e: LegacyMigrationException) {
            assertEquals(LegacyMigrationError.INVALID_CATEGORY, e.error)
            assertNotNull(e.message)
            assertEquals("INVALID_CATEGORY", e.message)
            assertFalse(e.message!!.contains(secret))
            assertFalse(e.message!!.contains("PRIVATE"))
        }

        val folderRoot = baseV1()
        folderRoot.add("folders", JsonArray().apply {
            add(JsonObject().apply {
                addProperty("id", "folder-bad")
                addProperty("category", "bad-$secret")
                add("parent", JsonNull.INSTANCE)
            })
        })
        try {
            LegacySchemaMigration.toV3(LegacyJsonParser.parse(folderRoot.toString()))
            fail("Expected invalid folder category rejection")
        } catch (e: LegacyMigrationException) {
            assertEquals(LegacyMigrationError.INVALID_CATEGORY, e.error)
            assertEquals("INVALID_CATEGORY", e.message)
            assertFalse(e.message!!.contains(secret))
        }
    }

    @Test
    fun wrongDoneIsRejectedWithGenericMessageAndNoSecretLeak() {
        val secret = "PRIVATE_DONE_SECRET_9f3a"
        for (badDone in listOf<Any>("true", 1, "yes")) {
            val root = baseV1()
            root.getAsJsonArray("tasks").add(JsonObject().apply {
                addProperty("id", "task-bad")
                addProperty("category", "fitness")
                addProperty("title", secret)
                add("done", if (badDone is Int) {
                    com.google.gson.JsonPrimitive(badDone)
                } else {
                    com.google.gson.JsonPrimitive(badDone as String)
                })
            })
            try {
                LegacySchemaMigration.toV3(LegacyJsonParser.parse(root.toString()))
                fail("Expected invalid done rejection for $badDone")
            } catch (e: LegacyMigrationException) {
                assertEquals(LegacyMigrationError.INVALID_DONE, e.error)
                assertNotNull(e.message)
                assertEquals("INVALID_DONE", e.message)
                assertFalse(e.message!!.contains(secret))
                assertFalse(e.message!!.contains("PRIVATE"))
            }
        }
    }

    @Test
    fun unknownDataIsPreservedInMigratedRootAndRawOriginal() {
        val raw = "\uFEFF  {\n" +
            "\"version\" : 1,\n" +
            "\"settings\":{\"theme\":\"meadow\",\"unknownSetting\":true},\n" +
            "\"notes\":[{\"id\":\"n1\",\"category\":\"body\",\"folder\":null," +
            "\"title\":\"t\",\"body\":\"b\",\"date\":\"2026-01-01T00:00:00.000Z\"," +
            "\"customNote\":{\"a\":1}}],\n" +
            "\"tasks\":[],\n" +
            "\"records\":[{\"id\":\"r1\",\"customRecord\":\"keep\"}],\n" +
            "\"experiments\":[],\n" +
            "\"unknownRoot\":{\"label\":\"root-extra\"},\n" +
            "\"data\":{\"mystery\":7,\"nested\":{\"deep\":true}}\n" +
            "}  \n"

        val doc = LegacyJsonParser.parse(raw)
        val migrated = LegacySchemaMigration.toV3(doc)

        assertEquals(raw, migrated.originalJson)
        assertEquals("root-extra", migrated.root.getAsJsonObject("unknownRoot").get("label").asString)
        assertEquals(7, migrated.root.getAsJsonObject("data").get("mystery").asInt)
        assertTrue(
            migrated.root.getAsJsonObject("data").getAsJsonObject("nested").get("deep").asBoolean,
        )
        assertTrue(migrated.root.getAsJsonObject("settings").get("unknownSetting").asBoolean)
        val note = migrated.root.getAsJsonArray("notes")[0].asJsonObject
        assertEquals(1, note.getAsJsonObject("customNote").get("a").asInt)
        assertEquals("2026-01-01T00:00:00.000Z", note.get("date").asString)
        assertEquals(
            "keep",
            migrated.root.getAsJsonArray("records")[0].asJsonObject.get("customRecord").asString,
        )
    }

    @Test
    fun v2ArbitraryTaskListIdsLikeAllAndStarArePreserved() {
        val root = baseV2()
        val tasks = root.getAsJsonArray("tasks")
        for ((index, listId) in listOf("all", "star", "*").withIndex()) {
            tasks.add(JsonObject().apply {
                addProperty("id", "task-$index")
                addProperty("category", "body")
                addProperty("list", listId)
                addProperty("done", false)
                addProperty("important", false)
                add("subtasks", JsonArray())
            })
        }
        val migrated = LegacySchemaMigration.toV3(LegacyJsonParser.parse(root.toString()))

        val listIds = migrated.root.getAsJsonArray("taskLists").map {
            it.asJsonObject.get("id").asString
        }
        assertTrue(listIds.contains("inbox"))
        assertTrue(listIds.contains("all"))
        assertTrue(listIds.contains("star"))
        assertTrue(listIds.contains("*"))
        for ((index, listId) in listOf("all", "star", "*").withIndex()) {
            assertEquals(
                listId,
                migrated.root.getAsJsonArray("tasks")[index].asJsonObject.get("list").asString,
            )
        }
    }

    @Test
    fun migrationIsRepeatableAndInMemoryOnly() {
        for (fixture in listOf("v1.json", "v2.json")) {
            val raw = readResource(fixture)
            val first = LegacySchemaMigration.toV3(LegacyJsonParser.parse(raw))
            val second = LegacySchemaMigration.toV3(LegacyJsonParser.parse(raw))
            assertEquals(first.root, second.root)
            assertEquals(first.originalJson, second.originalJson)
            assertEquals(raw, second.originalJson)
            assertFalse(first.root.has("database"))
            assertFalse(first.root.has("db"))
        }
    }
}
