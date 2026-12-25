package com.unravel.lifelab.nativeapp

import com.google.gson.JsonArray
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.fail
import org.junit.Test

class LegacyRelationsTest {

    private fun baseRoot(version: Int): JsonObject {
        val root = JsonObject()
        root.addProperty("version", version)
        root.add("settings", JsonObject())
        root.add("notes", JsonArray())
        root.add("tasks", JsonArray())
        root.add("records", JsonArray())
        root.add("experiments", JsonArray())
        if (version >= 2) {
            root.add("folders", JsonArray())
            root.add("propertyDefinitions", JsonArray())
        }
        if (version >= 3) {
            root.add("taskLists", JsonArray())
        }
        return root
    }

    private fun folder(id: String, parent: String?, category: String? = null): JsonObject {
        val obj = JsonObject()
        obj.addProperty("id", id)
        if (parent == null) obj.add("parent", JsonNull.INSTANCE) else obj.addProperty("parent", parent)
        if (category != null) obj.addProperty("category", category)
        return obj
    }

    private fun note(
        id: String,
        folder: String? = null,
        includeFolder: Boolean = true,
        category: String? = null,
    ): JsonObject {
        val obj = JsonObject()
        obj.addProperty("id", id)
        if (includeFolder) {
            if (folder == null) obj.add("folder", JsonNull.INSTANCE) else obj.addProperty("folder", folder)
        }
        if (category != null) obj.addProperty("category", category)
        return obj
    }

    private fun subtask(id: String, title: String = "Subtask", done: Boolean = false): JsonObject {
        val obj = JsonObject()
        obj.addProperty("id", id)
        obj.addProperty("title", title)
        obj.addProperty("done", done)
        return obj
    }

    private fun task(
        id: String,
        list: String? = "inbox",
        noteId: String? = null,
        subtasks: JsonArray = JsonArray(),
        includeList: Boolean = true,
        includeSubtasks: Boolean = true,
    ): JsonObject {
        val obj = JsonObject()
        obj.addProperty("id", id)
        if (includeList) {
            if (list == null) obj.add("list", JsonNull.INSTANCE) else obj.addProperty("list", list)
        }
        if (noteId != null) obj.addProperty("noteId", noteId)
        if (includeSubtasks) obj.add("subtasks", subtasks)
        return obj
    }

    private fun definition(id: String, type: String? = null): JsonObject {
        val obj = JsonObject()
        obj.addProperty("id", id)
        if (type != null) obj.addProperty("type", type)
        return obj
    }

    private fun arrayOf(vararg items: JsonObject): JsonArray {
        val array = JsonArray()
        for (item in items) array.add(item)
        return array
    }

    private fun validate(root: JsonObject) {
        LegacyRelations.validate(LegacyJsonParser.parse(root.toString()))
    }

    private fun expectRelationError(root: JsonObject, expected: LegacyRelationError) {
        try {
            validate(root)
            fail("Expected $expected")
        } catch (e: LegacyRelationException) {
            assertEquals(expected, e.error)
        }
    }

    private fun v1RootWithFolders(): JsonObject {
        val root = baseRoot(1)
        root.add("folders", arrayOf(folder("folder-medical", null, "medical")))
        root.add(
            "notes",
            arrayOf(
                note("legacy-medical", "folder-medical", category = "medical"),
                note("legacy-free", null, includeFolder = false, category = "body"),
            ),
        )
        root.add(
            "tasks",
            arrayOf(
                task(
                    "task-1",
                    noteId = "legacy-free",
                    includeList = false,
                    subtasks = arrayOf(subtask("sub-1", "Check", true)),
                ),
            ),
        )
        root.add("records", arrayOf(JsonObject().apply { addProperty("id", "record-1") }))
        root.add("experiments", arrayOf(JsonObject().apply { addProperty("id", "experiment-1") }))
        return root
    }

    private fun chainRoot(count: Int, closeCycle: Boolean): JsonObject {
        val root = baseRoot(2)
        val folders = root.getAsJsonArray("folders")
        if (!closeCycle) {
            for (i in count - 1 downTo 1) folders.add(folder("f$i", "f${i - 1}"))
            folders.add(folder("f0", null))
        } else {
            for (i in 0 until count) {
                val parent = if (i == count - 1) "f0" else "f${i + 1}"
                folders.add(folder("f$i", parent))
            }
        }
        return root
    }

    @Test
    fun v1ValidWithFoldersPassesAndRetainsRecordsAndExperiments() {
        val root = v1RootWithFolders()
        val doc = LegacyJsonParser.parse(root.toString())
        LegacyRelations.validate(doc)
        assertEquals(1, doc.root.getAsJsonArray("folders").size())
        assertEquals(2, doc.root.getAsJsonArray("notes").size())
        assertEquals("record-1", doc.root.getAsJsonArray("records")[0].asJsonObject.get("id").asString)
        assertEquals("experiment-1", doc.root.getAsJsonArray("experiments")[0].asJsonObject.get("id").asString)
    }

    @Test
    fun v1ValidWithoutFoldersPasses() {
        val root = baseRoot(1)
        root.add(
            "notes",
            arrayOf(
                note("legacy-medical", includeFolder = false, category = "medical"),
                note("legacy-free", null, includeFolder = false, category = "body"),
            ),
        )
        root.add(
            "tasks",
            arrayOf(task("task-1", noteId = "legacy-free", includeList = false)),
        )
        validate(root)
    }

    @Test
    fun v2ValidWithNullableFolderAndRelationPropertyPasses() {
        val root = baseRoot(2)
        root.add(
            "folders",
            arrayOf(
                folder("f-root", null),
                folder("f-child", "f-root"),
            ),
        )
        root.add(
            "propertyDefinitions",
            arrayOf(
                definition("rel", "relation"),
                definition("label", "text"),
            ),
        )
        val noteNull = note("n1", null)
        noteNull.add("properties", JsonObject().apply { addProperty("label", "hello") })
        val noteLinked = note("n2", "f-child")
        noteLinked.add("properties", JsonObject().apply { addProperty("rel", "n1") })
        root.add("notes", arrayOf(noteNull, noteLinked))
        root.add(
            "tasks",
            arrayOf(
                task(
                    "t1",
                    list = "all",
                    noteId = "n1",
                    subtasks = arrayOf(subtask("s1")),
                ),
            ),
        )
        validate(root)
    }

    @Test
    fun v3ValidLinksAndReusedSubtaskIdsAcrossTasksPass() {
        val root = baseRoot(3)
        root.add(
            "taskLists",
            arrayOf(
                JsonObject().apply { addProperty("id", "inbox") },
                JsonObject().apply { addProperty("id", "all") },
            ),
        )
        root.add(
            "folders",
            arrayOf(
                folder("f1", null),
                folder("f2", "f1"),
            ),
        )
        root.add(
            "propertyDefinitions",
            arrayOf(definition("rel", "relation")),
        )
        val n1 = note("n1", null)
        val n2 = note("n2", "f1")
        n2.add("properties", JsonObject().apply { addProperty("rel", "n1") })
        root.add("notes", arrayOf(n1, n2))
        root.add(
            "tasks",
            arrayOf(
                task(
                    "t1",
                    list = "inbox",
                    noteId = "n1",
                    subtasks = arrayOf(subtask("shared-sub"), subtask("t1-only")),
                ),
                task(
                    "t2",
                    list = "all",
                    noteId = "n2",
                    subtasks = arrayOf(subtask("shared-sub"), subtask("t2-only")),
                ),
            ),
        )
        validate(root)
    }

    @Test
    fun danglingParentIsRejected() {
        val root = baseRoot(2)
        root.getAsJsonArray("folders").add(folder("child", "missing-parent"))
        expectRelationError(root, LegacyRelationError.DANGLING_REFERENCE)
    }

    @Test
    fun selfCycleIsRejected() {
        val root = baseRoot(2)
        root.getAsJsonArray("folders").add(folder("self", "self"))
        expectRelationError(root, LegacyRelationError.CYCLE)
    }

    @Test
    fun multiNodeCycleIsRejected() {
        val root = baseRoot(2)
        root.add(
            "folders",
            arrayOf(
                folder("a", "b"),
                folder("b", "c"),
                folder("c", "a"),
            ),
        )
        expectRelationError(root, LegacyRelationError.CYCLE)
    }

    @Test
    fun v1CrossCategoryFolderParentIsRejected() {
        val root = baseRoot(1)
        root.add(
            "folders",
            arrayOf(
                folder("parent", null, "medical"),
                folder("child", "parent", "body"),
            ),
        )
        expectRelationError(root, LegacyRelationError.CATEGORY_MISMATCH)
    }

    @Test
    fun v1CrossCategoryNoteFolderIsRejected() {
        val root = baseRoot(1)
        root.add("folders", arrayOf(folder("folder-medical", null, "medical")))
        root.add("notes", arrayOf(note("note-body", "folder-medical", category = "body")))
        expectRelationError(root, LegacyRelationError.CATEGORY_MISMATCH)
    }

    @Test
    fun missingV3InboxIsRejected() {
        val root = baseRoot(3)
        root.getAsJsonArray("taskLists").add(JsonObject().apply { addProperty("id", "all") })
        expectRelationError(root, LegacyRelationError.INVALID_TASK_LIST)
    }

    @Test
    fun danglingV3TaskListIsRejected() {
        val root = baseRoot(3)
        root.add(
            "taskLists",
            arrayOf(
                JsonObject().apply { addProperty("id", "inbox") },
                JsonObject().apply { addProperty("id", "all") },
            ),
        )
        root.getAsJsonArray("tasks").add(task("t1", list = "missing-list"))
        expectRelationError(root, LegacyRelationError.DANGLING_REFERENCE)
    }

    @Test
    fun danglingTaskNoteIdIsRejected() {
        val root = baseRoot(2)
        root.getAsJsonArray("tasks").add(task("t1", list = "inbox", noteId = "missing-note"))
        expectRelationError(root, LegacyRelationError.DANGLING_REFERENCE)
    }

    @Test
    fun danglingRelationPropertyValueIsRejected() {
        val root = baseRoot(2)
        root.add("propertyDefinitions", arrayOf(definition("rel", "relation")))
        val n1 = note("n1", null)
        n1.add("properties", JsonObject().apply { addProperty("rel", "missing-note") })
        root.getAsJsonArray("notes").add(n1)
        expectRelationError(root, LegacyRelationError.DANGLING_REFERENCE)
    }

    @Test
    fun missingSubtaskIdIsRejected() {
        val root = baseRoot(2)
        val badSubtask = JsonObject().apply {
            addProperty("title", "No id")
            addProperty("done", false)
        }
        root.getAsJsonArray("tasks").add(task("t1", subtasks = arrayOf(badSubtask)))
        expectRelationError(root, LegacyRelationError.INVALID_SUBTASK)
    }

    @Test
    fun wrongTypeSubtaskIdIsRejected() {
        val root = baseRoot(2)
        val badSubtask = JsonObject().apply {
            addProperty("id", 42)
            addProperty("title", "Numeric id")
            addProperty("done", false)
        }
        root.getAsJsonArray("tasks").add(task("t1", subtasks = arrayOf(badSubtask)))
        expectRelationError(root, LegacyRelationError.INVALID_SUBTASK)
    }

    @Test
    fun duplicateSubtaskIdIsRejected() {
        val root = baseRoot(2)
        root.getAsJsonArray("tasks").add(
            task("t1", subtasks = arrayOf(subtask("dup"), subtask("dup", "Other"))),
        )
        expectRelationError(root, LegacyRelationError.INVALID_SUBTASK)
    }

    @Test
    fun blankSubtaskTitleIsRejected() {
        val root = baseRoot(2)
        root.getAsJsonArray("tasks").add(
            task("t1", subtasks = arrayOf(subtask("s1", "   "))),
        )
        expectRelationError(root, LegacyRelationError.INVALID_SUBTASK)
    }

    @Test
    fun longAcyclicChainOf5000DoesNotOverflow() {
        val root = chainRoot(5000, closeCycle = false)
        validate(root)
    }

    @Test
    fun longChainWithCycleAtFarEndIsRejected() {
        val root = chainRoot(5000, closeCycle = true)
        expectRelationError(root, LegacyRelationError.CYCLE)
    }

    @Test
    fun relationExceptionMessageDoesNotLeakRawSecret() {
        val secret = "PRIVATE_RELATION_SECRET_9f3a"
        val root = baseRoot(2)
        root.getAsJsonArray("notes").add(note("n1", "missing-$secret"))
        try {
            validate(root)
            fail("Expected dangling reference")
        } catch (e: LegacyRelationException) {
            assertEquals(LegacyRelationError.DANGLING_REFERENCE, e.error)
            assertNotNull(e.message)
            assertFalse(e.message!!.contains(secret))
            assertFalse(e.message!!.contains("PRIVATE"))
            assertEquals("DANGLING_REFERENCE", e.message)
        }
    }
}
