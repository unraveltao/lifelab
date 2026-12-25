package com.unravel.lifelab.nativeapp

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.google.gson.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.time.Instant

class LegacyNoteMappingTest {

    private fun readResource(name: String): String {
        val stream = javaClass.getResourceAsStream("/legacy-fixtures/$name")
            ?: throw AssertionError("Missing resource legacy-fixtures/$name")
        return stream.use { it.reader(Charsets.UTF_8).readText() }
    }

    private fun baseV3Root(): JsonObject {
        val root = JsonObject()
        root.addProperty("version", 3)
        root.add("settings", JsonObject())
        root.add("folders", JsonArray())
        root.add("notes", JsonArray())
        root.add("tasks", JsonArray())
        root.add("records", JsonArray())
        root.add("experiments", JsonArray())
        root.add("propertyDefinitions", JsonArray())
        root.add("taskLists", JsonArray().apply {
            add(JsonObject().apply { addProperty("id", "inbox") })
        })
        return root
    }

    private fun noteObject(
        id: String = "legacy-note",
        title: String = "Title",
        body: String = "Body",
        favorite: Boolean = false,
        date: String = "2026-12-24T00:00:00.000Z",
        folder: String? = null,
    ): JsonObject {
        val note = JsonObject()
        note.addProperty("id", id)
        note.addProperty("title", title)
        note.addProperty("body", body)
        note.addProperty("favorite", favorite)
        note.addProperty("date", date)
        if (folder == null) {
            note.add("folder", JsonNull.INSTANCE)
        } else {
            note.addProperty("folder", folder)
        }
        return note
    }

    private fun singleNoteRoot(note: JsonObject): JsonObject {
        val root = baseV3Root()
        root.getAsJsonArray("notes").add(note)
        return root
    }

    private fun folderObject(
        id: String,
        name: String,
        parent: String? = null,
        defaultTopic: String? = null,
    ): JsonObject {
        val folder = JsonObject()
        folder.addProperty("id", id)
        folder.addProperty("name", name)
        if (parent == null) {
            folder.add("parent", JsonNull.INSTANCE)
        } else {
            folder.addProperty("parent", parent)
        }
        if (defaultTopic != null) {
            folder.addProperty("defaultTopic", defaultTopic)
        }
        return folder
    }

    private fun mapRoot(root: JsonObject): LegacyNotePlan {
        return LegacyNoteMapping.fromV3(
            LegacySchemaMigration.toV3(LegacyJsonParser.parse(root.toString())),
        )
    }

    private fun noteWithField(field: String, value: JsonElement?): JsonObject {
        val note = noteObject()
        if (value == null) {
            note.remove(field)
        } else {
            note.add(field, value)
        }
        return note
    }

    private fun expectMappingError(root: JsonObject) {
        try {
            mapRoot(root)
            fail("Expected LegacyNoteMappingException")
        } catch (e: LegacyNoteMappingException) {
            assertEquals("INVALID_LEGACY_NOTE_MAPPING", e.message)
        }
    }

    private fun expectMappingErrorNoLeak(root: JsonObject, secret: String) {
        try {
            mapRoot(root)
            fail("Expected LegacyNoteMappingException")
        } catch (e: LegacyNoteMappingException) {
            assertEquals("INVALID_LEGACY_NOTE_MAPPING", e.message)
            assertFalse(e.message!!.contains(secret))
            assertFalse(e.message!!.contains("PRIVATE"))
        }
    }

    private fun assertDefaultTopics(plan: LegacyNotePlan) {
        val folders = plan.folders.associateBy { it.id }
        val expectedNames = mapOf(
            "topic-body" to "Body",
            "topic-mind" to "Mind",
            "topic-fitness" to "Fitness",
            "topic-nutrition" to "Nutrition",
            "topic-sleep" to "Sleep",
            "topic-medical" to "Medical",
        )
        for ((id, name) in expectedNames) {
            val folder = folders.getValue(id)
            assertEquals(name, folder.name)
            assertNull(folder.parentId)
        }
        val medicalFolder = folders.getValue("medical-folder")
        assertEquals("模拟档案", medicalFolder.name)
        assertEquals("topic-medical", medicalFolder.parentId)
    }

    @Test
    fun v1FixtureMapsExactNotesFoldersAndPreservesSourceAndRaw() {
        val raw = readResource("v1.json")
        val source = LegacyJsonParser.parse(raw)
        val sourceSnapshot = source.root.toString()

        val migrated = LegacySchemaMigration.toV3(source)
        val expected = LegacyJsonParser.parse(readResource("v1-expected-v3.json"))
        assertEquals(expected.root, migrated.root)
        assertEquals(raw, migrated.originalJson)
        assertEquals(raw, source.originalJson)
        assertEquals(sourceSnapshot, source.root.toString())

        val plan = LegacyNoteMapping.fromV3(migrated)
        assertEquals(sourceSnapshot, source.root.toString())
        assertEquals(raw, migrated.originalJson)
        assertEquals(raw, source.originalJson)

        assertDefaultTopics(plan)
        assertEquals(listOf("legacy-medical", "legacy-free"), plan.notes.map { it.legacyId })

        val medical = plan.notes[0].note
        assertEquals(0L, medical.id)
        assertEquals("模拟体检", medical.title)
        assertEquals("模拟原文\n第二行", medical.body)
        assertEquals(
            Instant.parse("2026-12-24T00:00:00.000Z").toEpochMilli(),
            medical.updatedAt,
        )
        assertEquals("medical-folder", medical.folderId)
        assertFalse(medical.starred)

        val free = plan.notes[1].note
        assertEquals(0L, free.id)
        assertEquals("旧笔记", free.title)
        assertEquals("示例", free.body)
        assertEquals(
            Instant.parse("2026-12-24T00:00:00.000Z").toEpochMilli(),
            free.updatedAt,
        )
        assertEquals("topic-body", free.folderId)
        assertFalse(free.starred)

        assertTrue(raw.contains("\"YQ==\""))
        val migratedMedical = migrated.root.getAsJsonArray("notes")[0].asJsonObject
        assertEquals(
            "YQ==",
            migratedMedical.getAsJsonArray("attachments")[0].asJsonObject.get("data").asString,
        )
    }

    @Test
    fun v2FixtureMapsExactNotesFoldersAndPreservesSourceAndRaw() {
        val raw = readResource("v2.json")
        val source = LegacyJsonParser.parse(raw)
        val sourceSnapshot = source.root.toString()

        val migrated = LegacySchemaMigration.toV3(source)
        assertEquals(raw, migrated.originalJson)
        assertEquals(raw, source.originalJson)
        assertEquals(sourceSnapshot, source.root.toString())

        val plan = LegacyNoteMapping.fromV3(migrated)
        assertEquals(sourceSnapshot, source.root.toString())
        assertEquals(raw, migrated.originalJson)

        assertDefaultTopics(plan)
        assertEquals(listOf("legacy-medical", "legacy-free"), plan.notes.map { it.legacyId })

        val medical = plan.notes[0].note
        assertEquals(0L, medical.id)
        assertEquals("模拟体检", medical.title)
        assertEquals("模拟原文\n第二行", medical.body)
        assertEquals(
            Instant.parse("2026-12-24T00:00:00.000Z").toEpochMilli(),
            medical.updatedAt,
        )
        assertEquals("medical-folder", medical.folderId)
        assertFalse(medical.starred)

        val free = plan.notes[1].note
        assertEquals(0L, free.id)
        assertEquals("旧笔记", free.title)
        assertEquals("示例", free.body)
        assertEquals(
            Instant.parse("2026-12-24T00:00:00.000Z").toEpochMilli(),
            free.updatedAt,
        )
        assertEquals("topic-body", free.folderId)
        assertFalse(free.starred)

        assertTrue(raw.contains("\"YQ==\""))
        val migratedMedical = migrated.root.getAsJsonArray("notes")[0].asJsonObject
        assertEquals(
            "YQ==",
            migratedMedical.getAsJsonArray("attachments")[0].asJsonObject.get("data").asString,
        )
    }

    @Test
    fun expectedV3FixtureMapsDirectlyWithExactMetadata() {
        val raw = readResource("v1-expected-v3.json")
        val source = LegacyJsonParser.parse(raw)
        val sourceSnapshot = source.root.toString()

        val migrated = LegacySchemaMigration.toV3(source)
        val plan = LegacyNoteMapping.fromV3(migrated)

        assertEquals(sourceSnapshot, source.root.toString())
        assertEquals(raw, migrated.originalJson)
        assertEquals(raw, source.originalJson)
        assertDefaultTopics(plan)
        assertEquals(listOf("legacy-medical", "legacy-free"), plan.notes.map { it.legacyId })
        assertEquals(0L, plan.notes[0].note.id)
        assertEquals("medical-folder", plan.notes[0].note.folderId)
        assertEquals(0L, plan.notes[1].note.id)
        assertEquals("topic-body", plan.notes[1].note.folderId)
        assertTrue(raw.contains("\"YQ==\""))
    }

    @Test
    fun v3AllowsNullFolderEmptyTitleAndBodyAndFavoriteTrue() {
        val note = noteObject(
            title = "",
            body = "",
            favorite = true,
            date = "2026-12-24T00:00:00.000Z",
            folder = null,
        )
        val plan = mapRoot(singleNoteRoot(note))

        assertEquals(1, plan.notes.size)
        val mapped = plan.notes[0]
        assertEquals("legacy-note", mapped.legacyId)
        assertEquals(0L, mapped.note.id)
        assertEquals("", mapped.note.title)
        assertEquals("", mapped.note.body)
        assertTrue(mapped.note.starred)
        assertNull(mapped.note.folderId)
        assertEquals(
            Instant.parse("2026-12-24T00:00:00.000Z").toEpochMilli(),
            mapped.note.updatedAt,
        )
    }

    @Test
    fun v3PreservesExactWhitespaceAndLargeChineseEmojiBody() {
        val body = " \t\n" + "汉😀".repeat(50_000) + "\n  "
        assertTrue(body.length >= 150_000)
        val note = noteObject(
            title = "  spaced title  ",
            body = body,
            favorite = true,
            date = "2026-12-24T00:00:00.000Z",
            folder = null,
        )
        val plan = mapRoot(singleNoteRoot(note))
        val mapped = plan.notes[0].note

        assertEquals("  spaced title  ", mapped.title)
        assertEquals(body, mapped.body)
        assertTrue(mapped.body.startsWith(" \t\n"))
        assertTrue(mapped.body.endsWith("\n  "))
        assertTrue(mapped.body.contains("汉😀"))
        assertTrue(mapped.starred)
    }

    @Test
    fun offsetTimestampIsConvertedToExactInstantEpoch() {
        val root = baseV3Root()
        root.getAsJsonArray("notes").add(
            noteObject(
                id = "offset-plus",
                date = "2026-12-24T08:30:00+08:00",
            ),
        )
        root.getAsJsonArray("notes").add(
            noteObject(
                id = "offset-minus",
                date = "2026-12-24T00:30:00-05:00",
            ),
        )
        val plan = mapRoot(root)

        assertEquals(
            Instant.parse("2026-12-24T00:30:00Z").toEpochMilli(),
            plan.notes[0].note.updatedAt,
        )
        assertEquals(
            Instant.parse("2026-12-24T05:30:00Z").toEpochMilli(),
            plan.notes[1].note.updatedAt,
        )
    }

    @Test
    fun blankCustomFolderNameFallsBackToIdAndNonblankWhitespaceIsPreserved() {
        val root = baseV3Root()
        root.add(
            "folders",
            JsonArray().apply {
                add(folderObject(id = "blank-folder", name = " \t\n"))
                add(folderObject(id = "keep-folder", name = "  Keep Me  ", parent = "blank-folder"))
            },
        )
        val plan = mapRoot(root)
        val folders = plan.folders.associateBy { it.id }

        assertEquals("blank-folder", folders.getValue("blank-folder").name)
        assertNull(folders.getValue("blank-folder").parentId)
        assertEquals("  Keep Me  ", folders.getValue("keep-folder").name)
        assertEquals("blank-folder", folders.getValue("keep-folder").parentId)
    }

    @Test
    fun rejectsVersionOtherThan3() {
        for (fixture in listOf("v1.json", "v2.json")) {
            val doc = LegacyJsonParser.parse(readResource(fixture))
            assertTrue(doc.version != 3)
            try {
                LegacyNoteMapping.fromV3(doc)
                fail("Expected version rejection for $fixture")
            } catch (e: LegacyNoteMappingException) {
                assertEquals("INVALID_LEGACY_NOTE_MAPPING", e.message)
            }
        }
        val raw = readResource("v1-expected-v3.json")
        for (version in listOf(0, 4, -1)) {
            try {
                LegacyNoteMapping.fromV3(LegacyJsonDocument(version, raw, JsonObject()))
                fail("Expected version rejection for $version")
            } catch (e: LegacyNoteMappingException) {
                assertEquals("INVALID_LEGACY_NOTE_MAPPING", e.message)
            }
        }
    }

    @Test
    fun rejectsMissingOrWrongTitleAndBody() {
        val badValues = listOf<JsonElement?>(
            null,
            JsonNull.INSTANCE,
            JsonPrimitive(1),
            JsonPrimitive(true),
            JsonArray(),
            JsonObject(),
        )
        for (field in listOf("title", "body")) {
            for (bad in badValues) {
                expectMappingError(singleNoteRoot(noteWithField(field, bad)))
            }
        }
    }

    @Test
    fun rejectsMissingOrWrongFavoriteAndDate() {
        val badFavorites = listOf<JsonElement?>(
            null,
            JsonNull.INSTANCE,
            JsonPrimitive("true"),
            JsonPrimitive(1),
            JsonArray(),
            JsonObject(),
        )
        for (bad in badFavorites) {
            expectMappingError(singleNoteRoot(noteWithField("favorite", bad)))
        }

        val badDates = listOf<JsonElement?>(
            null,
            JsonNull.INSTANCE,
            JsonPrimitive(123),
            JsonPrimitive(true),
            JsonArray(),
            JsonObject(),
        )
        for (bad in badDates) {
            expectMappingError(singleNoteRoot(noteWithField("date", bad)))
        }
    }

    @Test
    fun rejectsMalformedAndOverflowDates() {
        val badDates = listOf(
            "not-a-date",
            "2026-13-01T00:00:00Z",
            "2026-12-24T25:00:00Z",
            "2026-12-24",
            "999999999999-01-01T00:00:00Z",
            "+1000000000-01-01T00:00:00Z",
        )
        for (date in badDates) {
            expectMappingError(singleNoteRoot(noteObject(date = date)))
        }
    }

    @Test
    fun rejectsDanglingFolderWithoutLeakingRawData() {
        val secret = "PRIVATE_FOLDER_SECRET_9f3a"
        val note = noteObject(
            title = secret,
            body = secret,
            folder = "missing-$secret",
        )
        try {
            mapRoot(singleNoteRoot(note))
            fail("Expected dangling folder rejection")
        } catch (e: LegacyRelationException) {
            assertEquals(LegacyRelationError.DANGLING_REFERENCE, e.error)
            assertFalse(e.message!!.contains(secret))
            assertFalse(e.message!!.contains("PRIVATE"))
        } catch (e: LegacyNoteMappingException) {
            assertEquals("INVALID_LEGACY_NOTE_MAPPING", e.message)
            assertFalse(e.message!!.contains(secret))
            assertFalse(e.message!!.contains("PRIVATE"))
        }
    }

    @Test
    fun mappingErrorsDoNotLeakRawNoteContentOrSecret() {
        val secret = "PRIVATE_MAPPING_SECRET_9f3a"

        val missingTitle = noteObject(body = secret).apply { remove("title") }
        expectMappingErrorNoLeak(singleNoteRoot(missingTitle), secret)

        val missingBody = noteObject(title = secret).apply { remove("body") }
        expectMappingErrorNoLeak(singleNoteRoot(missingBody), secret)

        val badFavorite = noteObject(title = secret, body = secret).apply {
            add("favorite", JsonPrimitive(secret))
        }
        expectMappingErrorNoLeak(singleNoteRoot(badFavorite), secret)

        val badDate = noteObject(title = secret, body = secret, date = "bad-$secret")
        expectMappingErrorNoLeak(singleNoteRoot(badDate), secret)
    }
}
