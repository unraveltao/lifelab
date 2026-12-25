package com.unravel.lifelab.nativeapp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Test

class CollectionLogicTaskPartitionTest {

    private fun task(id: Long, status: String): Task =
        Task(id = id, title = "Task $id", status = status)

    @Test
    fun mixedStatePartitionsDoneBelowOpenPreservingOrder() {
        val tasks = listOf(
            task(1, StatusLogic.TODO),
            task(2, StatusLogic.DONE),
            task(3, StatusLogic.IN_PROGRESS),
            task(4, StatusLogic.DONE),
            task(5, StatusLogic.REVIEW),
        )

        val result = CollectionLogic.partitionTasksByCompletion(tasks)

        assertEquals(listOf(1L, 3L, 5L), result.open.map { it.id })
        assertEquals(listOf(2L, 4L), result.completed.map { it.id })
    }

    @Test
    fun emptyInputProducesEmptyGroups() {
        val result = CollectionLogic.partitionTasksByCompletion(emptyList())

        assertEquals(emptyList<Task>(), result.open)
        assertEquals(emptyList<Task>(), result.completed)
    }

    @Test
    fun allDoneProducesOnlyCompletedGroup() {
        val tasks = listOf(
            task(1, StatusLogic.DONE),
            task(2, StatusLogic.DONE),
        )

        val result = CollectionLogic.partitionTasksByCompletion(tasks)

        assertEquals(emptyList<Task>(), result.open)
        assertEquals(listOf(1L, 2L), result.completed.map { it.id })
    }

    @Test
    fun allOpenProducesOnlyOpenGroup() {
        val tasks = listOf(
            task(1, StatusLogic.TODO),
            task(2, StatusLogic.IN_PROGRESS),
            task(3, StatusLogic.REVIEW),
        )

        val result = CollectionLogic.partitionTasksByCompletion(tasks)

        assertEquals(listOf(1L, 2L, 3L), result.open.map { it.id })
        assertEquals(emptyList<Task>(), result.completed)
    }

    @Test
    fun stableOrderIsPreservedWithinBothGroups() {
        val tasks = listOf(
            task(30, StatusLogic.REVIEW),
            task(10, StatusLogic.DONE),
            task(50, StatusLogic.TODO),
            task(20, StatusLogic.DONE),
            task(40, StatusLogic.IN_PROGRESS),
        )

        val result = CollectionLogic.partitionTasksByCompletion(tasks)

        assertEquals(listOf(30L, 50L, 40L), result.open.map { it.id })
        assertEquals(listOf(10L, 20L), result.completed.map { it.id })
    }

    @Test
    fun reopenedTaskReturnsToOpenGroupAtSourcePosition() {
        val tasks = listOf(
            task(1, StatusLogic.TODO),
            task(2, StatusLogic.DONE),
            task(3, StatusLogic.IN_PROGRESS),
            task(4, StatusLogic.DONE),
            task(5, StatusLogic.REVIEW),
        )
        val reopened = tasks.map {
            if (it.id == 4L) it.copy(status = StatusLogic.TODO) else it
        }

        val result = CollectionLogic.partitionTasksByCompletion(reopened)

        assertEquals(listOf(1L, 3L, 4L, 5L), result.open.map { it.id })
        assertEquals(listOf(2L), result.completed.map { it.id })
    }

    @Test
    fun unknownStatesAreTreatedAsOpen() {
        val tasks = listOf(
            task(1, "unknown-status"),
            task(2, StatusLogic.DONE),
            task(3, ""),
            task(4, "${StatusLogic.DONE}-suffix"),
        )

        val result = CollectionLogic.partitionTasksByCompletion(tasks)

        assertEquals(listOf(1L, 3L, 4L), result.open.map { it.id })
        assertEquals(listOf(2L), result.completed.map { it.id })
    }

    @Test
    fun partitionDoesNotMutateInputAndReturnsNewLists() {
        val source = mutableListOf(
            task(1, StatusLogic.TODO),
            task(2, StatusLogic.DONE),
            task(3, StatusLogic.IN_PROGRESS),
        )
        val snapshot = source.toList()

        val result = CollectionLogic.partitionTasksByCompletion(source)

        assertEquals(snapshot, source)
        assertEquals(source.size, result.open.size + result.completed.size)
        assertEquals(
            source.map { it.id }.toSet(),
            (result.open + result.completed).map { it.id }.toSet(),
        )
        assertNotSame(source, result.open)
        assertNotSame(source, result.completed)
    }
}
