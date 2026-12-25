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

class LegacyTaskMappingTest {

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
        root.add(
            "taskLists",
            JsonArray().apply {
                add(listObject("inbox", ""))
            },
        )
        return root
    }

    private fun listObject(id: String, name: String): JsonObject {
        val list = JsonObject()
        list.addProperty("id", id)
        list.addProperty("name", name)
        return list
    }

    private fun noteObject(id: String): JsonObject {
        val note = JsonObject()
        note.addProperty("id", id)
        note.add("folder", JsonNull.INSTANCE)
        return note
    }

    private fun subtaskObject(
        id: String,
        title: String = "Subtask",
        done: Boolean = false,
    ): JsonObject {
        val subtask = JsonObject()
        subtask.addProperty("id", id)
        subtask.addProperty("title", title)
        subtask.addProperty("done", done)
        return subtask
    }

    private fun taskObject(
        id: String = "task-1",
        title: String = "Task",
        summary: String = "",
        body: String = "",
        status: String = StatusLogic.TODO,
        favorite: Boolean = false,
        done: Boolean = false,
        list: String = "inbox",
        due: String = "",
        deadline: String = "",
        plannedTime: String = "",
        deadlineTime: String = "",
        noteId: String? = null,
        subtasks: List<JsonObject> = emptyList(),
    ): JsonObject {
        val task = JsonObject()
        task.addProperty("id", id)
        task.addProperty("title", title)
        task.addProperty("summary", summary)
        task.addProperty("body", body)
        task.addProperty("status", status)
        task.addProperty("favorite", favorite)
        task.addProperty("done", done)
        task.addProperty("list", list)
        task.addProperty("due", due)
        task.addProperty("deadline", deadline)
        task.addProperty("plannedTime", plannedTime)
        task.addProperty("deadlineTime", deadlineTime)
        if (noteId != null) {
            task.addProperty("noteId", noteId)
        }
        val array = JsonArray()
        for (subtask in subtasks) array.add(subtask)
        task.add("subtasks", array)
        return task
    }

    private fun singleTaskRoot(task: JsonObject): JsonObject {
        val root = baseV3Root()
        root.getAsJsonArray("tasks").add(task)
        return root
    }

    private fun mapRaw(raw: String): LegacyTaskPlan {
        return LegacyTaskMapping.fromV3(LegacySchemaMigration.toV3(LegacyJsonParser.parse(raw)))
    }

    private fun mapRoot(root: JsonObject): LegacyTaskPlan = mapRaw(root.toString())

    private fun expectMappingError(root: JsonObject) {
        try {
            mapRoot(root)
            fail("Expected LegacyTaskMappingException")
        } catch (e: LegacyTaskMappingException) {
            assertEquals("INVALID_LEGACY_TASK_MAPPING", e.message)
        }
    }

    private fun expectMappingErrorNoLeak(root: JsonObject, secret: String) {
        try {
            mapRoot(root)
            fail("Expected LegacyTaskMappingException")
        } catch (e: LegacyTaskMappingException) {
            assertEquals("INVALID_LEGACY_TASK_MAPPING", e.message)
            assertFalse(e.message!!.contains(secret))
            assertFalse(e.message!!.contains("PRIVATE"))
        }
    }

    private fun expectRelationError(root: JsonObject, expected: LegacyRelationError) {
        try {
            mapRoot(root)
            fail("Expected $expected")
        } catch (e: LegacyRelationException) {
            assertEquals(expected, e.error)
            assertEquals(expected.name, e.message)
        }
    }

    private fun assertNoInboxDuplicates(plan: LegacyTaskPlan) {
        val ids = plan.lists.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        assertFalse(ids.contains("inbox"))
    }

    @Test
    fun v1FixtureMapsTaskDoneFitnessLegacyNoteAndFallbackLists() {
        val raw = readResource("v1.json")
        val source = LegacyJsonParser.parse(raw)
        val sourceSnapshot = source.root.toString()
        val migrated = LegacySchemaMigration.toV3(source)
        val plan = LegacyTaskMapping.fromV3(migrated)

        assertEquals(sourceSnapshot, source.root.toString())
        assertEquals(raw, migrated.originalJson)
        assertEquals(raw, source.originalJson)

        assertEquals(1, plan.tasks.size)
        val item = plan.tasks[0]
        assertEquals("task-1", item.legacyId)
        assertEquals(0L, item.task.id)
        assertEquals("模拟任务", item.task.title)
        assertEquals("", item.task.summary)
        assertEquals("", item.task.body)
        assertEquals(StatusLogic.DONE, item.task.status)
        assertEquals("fitness", item.task.listId)
        assertFalse(item.task.starred)
        assertEquals("legacy-free", item.legacyNoteId)
        assertTrue(item.subtasks.isEmpty())

        assertNull(item.task.plannedDate)
        assertNull(item.task.plannedTime)
        assertNull(item.task.deadlineDate)
        assertNull(item.task.deadlineTime)

        assertNoInboxDuplicates(plan)
        assertEquals(
            listOf("body", "mind", "fitness", "nutrition", "sleep", "medical"),
            plan.lists.map { it.id },
        )
        assertEquals(
            listOf("Body", "Mind", "Fitness", "Nutrition", "Sleep", "Medical"),
            plan.lists.map { it.name },
        )
    }

    @Test
    fun v2FixtureMapsAllListStarredTrueAndLegacyNote() {
        val raw = readResource("v2.json")
        val source = LegacyJsonParser.parse(raw)
        val sourceSnapshot = source.root.toString()
        val migrated = LegacySchemaMigration.toV3(source)
        val plan = LegacyTaskMapping.fromV3(migrated)

        assertEquals(sourceSnapshot, source.root.toString())
        assertEquals(raw, migrated.originalJson)

        assertEquals(1, plan.tasks.size)
        val item = plan.tasks[0]
        assertEquals("task-1", item.legacyId)
        assertEquals(0L, item.task.id)
        assertEquals(StatusLogic.DONE, item.task.status)
        assertEquals("all", item.task.listId)
        assertTrue(item.task.starred)
        assertEquals("legacy-free", item.legacyNoteId)
        assertTrue(item.subtasks.isEmpty())
        assertNull(item.task.plannedDate)
        assertNull(item.task.plannedTime)
        assertNull(item.task.deadlineDate)
        assertNull(item.task.deadlineTime)

        assertNoInboxDuplicates(plan)
        val names = plan.lists.associate { it.id to it.name }
        assertEquals("Body", names["body"])
        assertEquals("Mind", names["mind"])
        assertEquals("Fitness", names["fitness"])
        assertEquals("Nutrition", names["nutrition"])
        assertEquals("Sleep", names["sleep"])
        assertEquals("Medical", names["medical"])
        assertEquals("all", names["all"])
    }

    @Test
    fun v2ExpectedV3FixtureMapsDirectlyToSameTaskPlan() {
        val raw = readResource("v2-expected-v3.json")
        val source = LegacyJsonParser.parse(raw)
        val sourceSnapshot = source.root.toString()
        val migrated = LegacySchemaMigration.toV3(source)
        val plan = LegacyTaskMapping.fromV3(migrated)

        assertEquals(sourceSnapshot, source.root.toString())
        assertEquals(raw, migrated.originalJson)

        val item = plan.tasks.single()
        assertEquals("task-1", item.legacyId)
        assertEquals(0L, item.task.id)
        assertEquals("模拟任务", item.task.title)
        assertEquals(StatusLogic.DONE, item.task.status)
        assertEquals("all", item.task.listId)
        assertTrue(item.task.starred)
        assertEquals("legacy-free", item.legacyNoteId)
        assertTrue(item.subtasks.isEmpty())
        assertNull(item.task.plannedDate)
        assertNull(item.task.plannedTime)
        assertNull(item.task.deadlineDate)
        assertNull(item.task.deadlineTime)

        assertNoInboxDuplicates(plan)
        assertEquals(7, plan.lists.size)
        assertEquals("all", plan.lists.last().name)
    }

    @Test
    fun v3MapsAllFourExactStatusesWithDoneIndependentOfSubtasks() {
        val root = baseV3Root()
        root.getAsJsonArray("taskLists").add(listObject("custom", "  My Custom  "))
        val tasks = root.getAsJsonArray("tasks")
        for (status in StatusLogic.STATUSES) {
            val done = status == StatusLogic.DONE
            val subtasks = if (status == StatusLogic.DONE) {
                listOf(subtaskObject("sub", "open", done = false))
            } else {
                listOf(subtaskObject("sub", "closed", done = true))
            }
            tasks.add(
                taskObject(
                    id = "task-$status",
                    status = status,
                    done = done,
                    list = "custom",
                    subtasks = subtasks,
                ),
            )
        }

        val plan = mapRoot(root)
        assertEquals(4, plan.tasks.size)
        assertEquals(
            listOf("todo", "in-progress", "review", "done"),
            plan.tasks.map { it.task.status },
        )
        assertEquals(
            listOf(false, false, false, true),
            plan.tasks.map { it.task.status == StatusLogic.DONE },
        )
        assertTrue(plan.tasks[0].subtasks.single().subtask.done)
        assertFalse(plan.tasks[3].subtasks.single().subtask.done)
        assertNoInboxDuplicates(plan)
        assertEquals("  My Custom  ", plan.lists.single().name)
        assertEquals("custom", plan.lists.single().id)
    }

    @Test
    fun v3AllowsSameLegacySubtaskIdAcrossTasksAndPreservesOrderAndPositions() {
        val root = baseV3Root()
        root.getAsJsonArray("taskLists").add(listObject("all", "all"))
        val tasks = root.getAsJsonArray("tasks")
        tasks.add(
            taskObject(
                id = "t1",
                list = "all",
                subtasks = listOf(
                    subtaskObject("shared", "First shared", done = false),
                    subtaskObject("a2", "A2", done = true),
                ),
            ),
        )
        tasks.add(
            taskObject(
                id = "t2",
                list = "inbox",
                subtasks = listOf(
                    subtaskObject("shared", "Second shared", done = true),
                    subtaskObject("b2", "B2", done = false),
                ),
            ),
        )

        val plan = mapRoot(root)
        assertEquals(listOf("t1", "t2"), plan.tasks.map { it.legacyId })
        assertEquals(listOf("all"), plan.lists.map { it.id })
        assertEquals("all", plan.tasks[0].task.listId)
        assertNull(plan.tasks[1].task.listId)

        assertEquals(listOf("shared", "a2"), plan.tasks[0].subtasks.map { it.legacyId })
        assertEquals(listOf("shared", "b2"), plan.tasks[1].subtasks.map { it.legacyId })
        assertEquals(listOf(0, 1), plan.tasks[0].subtasks.map { it.subtask.position })
        assertEquals(listOf(0, 1), plan.tasks[1].subtasks.map { it.subtask.position })
        assertEquals("First shared", plan.tasks[0].subtasks[0].subtask.title)
        assertEquals("Second shared", plan.tasks[1].subtasks[0].subtask.title)
        assertFalse(plan.tasks[0].subtasks[0].subtask.done)
        assertTrue(plan.tasks[1].subtasks[0].subtask.done)
        assertEquals(0L, plan.tasks[0].subtasks[0].subtask.id)
        assertEquals(0L, plan.tasks[0].subtasks[0].subtask.taskId)
    }

    @Test
    fun v3PreservesExactNoteTitleSummaryBodyLeadingWhitespaceAndLargeChinese() {
        val root = baseV3Root()
        root.getAsJsonArray("notes").add(noteObject("legacy-note"))
        val largeBody = " \t\n" + "汉😀".repeat(50_000) + "\n  "
        assertTrue(largeBody.length >= 150_000)
        root.getAsJsonArray("tasks").add(
            taskObject(
                id = "task-exact",
                title = "  spaced title  ",
                summary = " \n summary 内容 ",
                body = largeBody,
                status = StatusLogic.IN_PROGRESS,
                favorite = true,
                list = "inbox",
                noteId = "legacy-note",
            ),
        )

        val plan = mapRoot(root)
        val item = plan.tasks.single()
        assertEquals("task-exact", item.legacyId)
        assertEquals("legacy-note", item.legacyNoteId)
        assertEquals("  spaced title  ", item.task.title)
        assertEquals(" \n summary 内容 ", item.task.summary)
        assertEquals(largeBody, item.task.body)
        assertTrue(item.task.body.startsWith(" \t\n"))
        assertTrue(item.task.body.endsWith("\n  "))
        assertTrue(item.task.body.contains("汉😀"))
        assertTrue(item.task.starred)
        assertEquals(StatusLogic.IN_PROGRESS, item.task.status)
        assertNull(item.task.listId)
    }

    @Test
    fun v3KeepsDueAndPlannedTimeSeparateFromDeadlineDateAndDeadlineTime() {
        val root = baseV3Root()
        root.getAsJsonArray("tasks").add(
            taskObject(
                due = "2026-12-24",
                plannedTime = "08:30",
                deadline = "2026-12-31",
                deadlineTime = "23:59",
            ),
        )

        val task = mapRoot(root).tasks.single().task
        assertEquals("2026-12-24", task.plannedDate)
        assertEquals("08:30", task.plannedTime)
        assertEquals("2026-12-31", task.deadlineDate)
        assertEquals("23:59", task.deadlineTime)
    }

    @Test
    fun v3ListDisplayNamesFallbackToCategoriesWhileCustomNamesRemainExact() {
        val root = baseV3Root()
        val lists = root.getAsJsonArray("taskLists")
        for (id in listOf("body", "mind", "fitness", "nutrition", "sleep", "medical")) {
            lists.add(listObject(id, ""))
        }
        lists.add(listObject("all", "all"))
        lists.add(listObject("blank-custom", " \t\n"))
        lists.add(listObject("named-custom", "  Custom Name  "))

        val plan = mapRoot(root)
        assertNoInboxDuplicates(plan)
        val byId = plan.lists.associate { it.id to it.name }
        assertEquals("Body", byId["body"])
        assertEquals("Mind", byId["mind"])
        assertEquals("Fitness", byId["fitness"])
        assertEquals("Nutrition", byId["nutrition"])
        assertEquals("Sleep", byId["sleep"])
        assertEquals("Medical", byId["medical"])
        assertEquals("all", byId["all"])
        assertEquals("blank-custom", byId["blank-custom"])
        assertEquals("  Custom Name  ", byId["named-custom"])
    }

    @Test
    fun rejectsUnsupportedStatuses() {
        for (status in listOf("doing", "TODO", "blocked", "", "done ")) {
            expectMappingError(singleTaskRoot(taskObject(status = status, done = false)))
        }
        val missingStatus = taskObject().apply { remove("status") }
        expectMappingError(singleTaskRoot(missingStatus))
        val wrongStatusType = taskObject().apply { add("status", JsonPrimitive(1)) }
        expectMappingError(singleTaskRoot(wrongStatusType))
    }

    @Test
    fun rejectsInconsistentDoneFlags() {
        expectMappingError(
            singleTaskRoot(taskObject(status = StatusLogic.DONE, done = false)),
        )
        for (status in listOf(StatusLogic.TODO, StatusLogic.IN_PROGRESS, StatusLogic.REVIEW)) {
            expectMappingError(singleTaskRoot(taskObject(status = status, done = true)))
        }
    }

    @Test
    fun rejectsMissingOrWrongTitleSummaryBodyAndFavorite() {
        val badStrings = listOf<JsonElement?>(
            null,
            JsonNull.INSTANCE,
            JsonPrimitive(1),
            JsonPrimitive(true),
            JsonArray(),
            JsonObject(),
        )
        for (field in listOf("title", "summary", "body")) {
            for (bad in badStrings) {
                val task = taskObject()
                if (bad == null) task.remove(field) else task.add(field, bad)
                expectMappingError(singleTaskRoot(task))
            }
        }

        val badBooleans = listOf<JsonElement?>(
            null,
            JsonNull.INSTANCE,
            JsonPrimitive("true"),
            JsonPrimitive(1),
            JsonArray(),
            JsonObject(),
        )
        for (bad in badBooleans) {
            val task = taskObject()
            if (bad == null) task.remove("favorite") else task.add("favorite", bad)
            expectMappingError(singleTaskRoot(task))
        }
    }

    @Test
    fun rejectsInvalidDatesInvalidTimesAndTimeWithoutDate() {
        val invalidDateCases = listOf(
            taskObject(due = "2026-02-30"),
            taskObject(due = "2026-13-01"),
            taskObject(due = "2026-1-1"),
            taskObject(due = "20261224"),
            taskObject(deadline = "2026-02-30"),
            taskObject(deadline = "2026-00-10"),
            taskObject(deadline = "2026-12-24T00:00:00"),
        )
        for (task in invalidDateCases) {
            expectMappingError(singleTaskRoot(task))
        }

        val invalidTimeCases = listOf(
            taskObject(due = "2026-12-24", plannedTime = "25:00"),
            taskObject(due = "2026-12-24", plannedTime = "12:60"),
            taskObject(due = "2026-12-24", plannedTime = "9:00"),
            taskObject(deadline = "2026-12-31", deadlineTime = "24:00"),
            taskObject(deadline = "2026-12-31", deadlineTime = "12:99"),
            taskObject(deadline = "2026-12-31", deadlineTime = "9:00"),
        )
        for (task in invalidTimeCases) {
            expectMappingError(singleTaskRoot(task))
        }

        expectMappingError(singleTaskRoot(taskObject(due = "", plannedTime = "09:00")))
        expectMappingError(singleTaskRoot(taskObject(deadline = "", deadlineTime = "09:00")))
        val valid = mapRoot(singleTaskRoot(taskObject(due = "2026-12-24", plannedTime = "09:00"))).tasks.single().task
        assertEquals("2026-12-24", valid.plannedDate)
        assertEquals("09:00", valid.plannedTime)
        assertNull(valid.deadlineDate)
    }

    @Test
    fun rejectsWrongListAndDuplicateSubtaskRelationWithRelationException() {
        expectRelationError(
            singleTaskRoot(taskObject().apply { remove("list") }),
            LegacyRelationError.INVALID_TASK_LIST,
        )
        expectRelationError(
            singleTaskRoot(taskObject(list = "")),
            LegacyRelationError.INVALID_TASK_LIST,
        )
        expectRelationError(
            singleTaskRoot(taskObject().apply { add("list", JsonPrimitive(1)) }),
            LegacyRelationError.INVALID_TASK_LIST,
        )
        expectRelationError(
            singleTaskRoot(taskObject(list = "missing-list")),
            LegacyRelationError.DANGLING_REFERENCE,
        )
        expectRelationError(
            singleTaskRoot(
                taskObject(
                    subtasks = listOf(
                        subtaskObject("dup", "First"),
                        subtaskObject("dup", "Second"),
                    ),
                ),
            ),
            LegacyRelationError.INVALID_SUBTASK,
        )
    }

    @Test
    fun rejectsInvalidVersionAtParserMigrationAndMappingBoundaries() {
        for (version in listOf(0, 4, -1)) {
            val root = baseV3Root()
            root.addProperty("version", version)
            try {
                LegacyJsonParser.parse(root.toString())
                fail("Expected parser rejection for version $version")
            } catch (e: LegacyJsonException) {
                assertEquals(LegacyJsonError.UNSUPPORTED_VERSION, e.error)
            }
            try {
                LegacySchemaMigration.toV3(LegacyJsonDocument(version, root.toString(), root))
                fail("Expected migration rejection for version $version")
            } catch (e: LegacyJsonException) {
                assertEquals(LegacyJsonError.UNSUPPORTED_VERSION, e.error)
            }
        }

        for (fixture in listOf("v1.json", "v2.json")) {
            val doc = LegacyJsonParser.parse(readResource(fixture))
            try {
                LegacyTaskMapping.fromV3(doc)
                fail("Expected mapping rejection for $fixture")
            } catch (e: LegacyTaskMappingException) {
                assertEquals("INVALID_LEGACY_TASK_MAPPING", e.message)
            }
        }
    }

    @Test
    fun mappingAndRelationErrorsDoNotLeakPrivateRawText() {
        val secret = "PRIVATE_TASK_SECRET_9f3a"

        val missingTitle = taskObject(
            summary = secret,
            body = secret,
        ).apply { remove("title") }
        expectMappingErrorNoLeak(singleTaskRoot(missingTitle), secret)

        val badFavorite = taskObject(
            title = secret,
            body = secret,
        ).apply { add("favorite", JsonPrimitive(secret)) }
        expectMappingErrorNoLeak(singleTaskRoot(badFavorite), secret)

        val badStatus = taskObject(
            title = secret,
            body = secret,
            status = secret,
            done = false,
        )
        expectMappingErrorNoLeak(singleTaskRoot(badStatus), secret)

        val badDate = taskObject(
            title = secret,
            body = secret,
            due = "bad-$secret",
        )
        expectMappingErrorNoLeak(singleTaskRoot(badDate), secret)

        val badList = taskObject(
            title = secret,
            body = secret,
            list = "missing-$secret",
        )
        try {
            mapRoot(singleTaskRoot(badList))
            fail("Expected LegacyRelationException")
        } catch (e: LegacyRelationException) {
            assertEquals(LegacyRelationError.DANGLING_REFERENCE, e.error)
            assertFalse(e.message!!.contains(secret))
            assertFalse(e.message!!.contains("PRIVATE"))
        }
    }
}
