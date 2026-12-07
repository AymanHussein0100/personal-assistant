package com.aymanhussein.personalassistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskSyncTest {
    private var n = 0
    private fun id() = "new-${++n}"

    private fun local(text: String, done: Boolean = false, uuid: String = "", updatedAt: Long = 0) =
        Entry(text, done, 0, 0, uuid, updatedAt)

    @Test fun newerCloudCopyWins() {
        val plan = TaskSync.merge(
            local = listOf(local("buy milk", false, "a", 100)),
            remote = listOf(TaskRow("a", "buy milk", true, 0, 0, false, 200)),
            now = 1000, newId = ::id
        )
        assertEquals(1, plan.items.size)
        assertTrue(plan.items[0].done)
        assertEquals(1, plan.updated)
        assertTrue(plan.upserts.isEmpty())
    }

    @Test fun olderCloudCopyIsIgnoredAndLocalIsPushed() {
        val plan = TaskSync.merge(
            local = listOf(local("call dad", true, "a", 300)),
            remote = listOf(TaskRow("a", "call dad", false, 0, 0, false, 200)),
            now = 1000, newId = ::id
        )
        assertTrue(plan.items[0].done)
        assertEquals(1, plan.upserts.size)
        assertEquals("a", plan.upserts[0].id)
    }

    @Test fun cloudOnlyTaskIsAddedLocally() {
        val plan = TaskSync.merge(
            local = emptyList(),
            remote = listOf(TaskRow("b", "pay bill", false, 5, 7, false, 400)),
            now = 1000, newId = ::id
        )
        assertEquals(1, plan.added)
        assertEquals("pay bill", plan.items[0].text)
        assertEquals(5L, plan.items[0].at)
        assertEquals(7L, plan.items[0].rid)
        assertEquals("b", plan.items[0].uuid)
        assertTrue(plan.upserts.isEmpty())
    }

    @Test fun deletedInCloudIsRemovedHere() {
        val plan = TaskSync.merge(
            local = listOf(local("old task", false, "a", 100)),
            remote = listOf(TaskRow("a", "old task", false, 0, 0, true, 500)),
            now = 1000, newId = ::id
        )
        assertEquals(0, plan.items.size)
        assertEquals(1, plan.removed)
    }

    @Test fun aTaskDeletedHereIsReportedAsGone() {
        val items = listOf(local("kept", false, "b", 100))
        assertEquals(listOf("a"), TaskSync.goneIds(listOf("a", "b"), items))
        assertTrue(TaskSync.goneIds(emptyList(), items).isEmpty())
    }

    @Test fun aLocalChangeAlwaysGoesUp() {
        // The phone clock is behind the server, so the stamp alone would lose this edit.
        val plan = TaskSync.merge(
            local = listOf(local("buy milk", true, "a", 50).copy(dirty = true)),
            remote = listOf(TaskRow("a", "buy milk", false, 0, 0, false, 900)),
            now = 1000, newId = ::id
        )
        assertTrue(plan.items[0].done)
        assertEquals(1, plan.upserts.size)
        assertTrue(plan.upserts[0].done)
    }

    @Test fun unsyncedTaskGetsAnIdAndIsSentUp() {
        val plan = TaskSync.merge(
            local = listOf(local("new thing")),
            remote = emptyList(), now = 5000, newId = ::id
        )
        assertEquals(1, plan.upserts.size)
        assertEquals("new-1", plan.items[0].uuid)
        assertEquals(5000L, plan.items[0].updatedAt)
        assertEquals("new-1", plan.upserts[0].id)
    }

    @Test fun nothingToDoWhenBothSidesAgree() {
        val plan = TaskSync.merge(
            local = listOf(local("same", false, "a", 100)),
            remote = listOf(TaskRow("a", "same", false, 0, 0, false, 100)),
            now = 1000, newId = ::id
        )
        assertTrue(plan.upserts.isEmpty())
        assertEquals(0, plan.added + plan.updated + plan.removed)
    }

    @Test fun localTasksSurviveTheJsonRoundTripWithTheirIds() {
        val book = ListBook()
        book.addTask("water the plants")
        val e = book.lists["tasks"]!![0]
        book.lists["tasks"]!![0] = e.copy(uuid = "abc", updatedAt = 42)
        val back = ListBook.fromJson(book.toJson())
        assertEquals("abc", back.lists["tasks"]!![0].uuid)
        assertEquals(42L, back.lists["tasks"]!![0].updatedAt)
        assertEquals("water the plants", back.lists["tasks"]!![0].text)
    }
}
