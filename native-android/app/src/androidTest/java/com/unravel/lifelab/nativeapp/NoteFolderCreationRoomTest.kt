package com.unravel.lifelab.nativeapp

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NoteFolderCreationRoomTest {

    private fun openDb(): LifeDatabase = Room.inMemoryDatabaseBuilder(
        InstrumentationRegistry.getInstrumentation().targetContext,
        LifeDatabase::class.java
    ).build()

    @Test
    fun createRootAndChildUsesStableIdsAndParentChecks() = runBlocking {
        val db = openDb()
        try {
            val rootResult = db.createNoteFolder("  Root  ", null)
            assertTrue(rootResult is NoteFolderCreateResult.Created)
            val root = (rootResult as NoteFolderCreateResult.Created).folder
            assertEquals("Root", root.name)
            assertNull(root.parentId)
            assertTrue(root.id.isNotBlank())
            assertTrue(db.noteFolderDao().exists(root.id))

            val childResult = db.createNoteFolder("Child", root.id)
            assertTrue(childResult is NoteFolderCreateResult.Created)
            val child = (childResult as NoteFolderCreateResult.Created).folder
            assertNotEquals(root.id, child.id)
            assertEquals(root.id, child.parentId)
            assertEquals(
                setOf(root.id, child.id),
                db.noteFolderDao().observeAll().first().map { it.id }.toSet()
            )

            val secondRoot = db.createNoteFolder("Root", null) as NoteFolderCreateResult.Created
            assertNotEquals(root.id, secondRoot.folder.id)
        } finally {
            db.close()
        }
    }

    @Test
    fun blankNameAndMissingParentWriteNothing() = runBlocking {
        val db = openDb()
        try {
            db.createNoteFolder("Root", null)
            val before = db.noteFolderDao().observeAll().first()
            assertEquals(NoteFolderCreateResult.BlankName, db.createNoteFolder("   ", null))
            assertEquals(
                NoteFolderCreateResult.InvalidParent,
                db.createNoteFolder("Child", "missing-parent")
            )
            assertEquals(before, db.noteFolderDao().observeAll().first())
        } finally {
            db.close()
        }
    }

    @Test
    fun parentDisappearingBeforeCreationLeavesNoChild() = runBlocking {
        val db = openDb()
        try {
            val root = (db.createNoteFolder("Root", null) as NoteFolderCreateResult.Created).folder
            db.noteFolderDao().delete(NoteFolder(root.id, root.name, root.parentId))
            val before = db.noteFolderDao().observeAll().first()
            assertEquals(
                NoteFolderCreateResult.InvalidParent,
                db.createNoteFolder("Child", root.id)
            )
            assertEquals(before, db.noteFolderDao().observeAll().first())
        } finally {
            db.close()
        }
    }

    @Test
    fun insertFailureReturnsFailedAndWritesNothing() = runBlocking {
        val db = openDb()
        try {
            val first = db.createNoteFolder("First", null) { "fixed-id" }
            assertTrue(first is NoteFolderCreateResult.Created)
            val before = db.noteFolderDao().observeAll().first()
            assertEquals(
                NoteFolderCreateResult.Failed,
                db.createNoteFolder("Second", null) { "fixed-id" }
            )
            assertEquals(before, db.noteFolderDao().observeAll().first())
        } finally {
            db.close()
        }
    }
}
