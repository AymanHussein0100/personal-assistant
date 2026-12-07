package com.aymanhussein.personalassistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Two accounts on one phone, in the order a person actually does it: record tasks signed out,
 * sign in, sign out, sign in as somebody else, with an offline stretch in the middle.
 *
 * These tests run the same code the app runs: the same account keys, the same import step, the
 * same sync. What they prove is that one account's tasks never show up in the other's screens
 * and are never uploaded under the other's account.
 */
class TwoAccountTest {
    private val project = "https://abcd1234.supabase.co"
    private val ownerA = Scope.owner(project, "user-a")!!
    private val ownerB = Scope.owner(project, "user-b")!!

    private var ids = 0
    private fun nextId() = "row-${++ids}"

    /** A phone and a cloud in memory, filled the same way the app fills them. */
    private class Fake : SyncStore {
        val phone = HashMap<String, String>()
        val knownSets = HashMap<String, MutableList<String>>()
        val cloud = HashMap<String, MutableList<TaskRow>>()
        val sent = HashMap<String, MutableList<TaskRow>>()
        var on: String? = null
        var switchToDuringPush: String? = null
        private var seq = 0

        fun addLocal(owner: String?, text: String) {
            val key = Scope.listsKey(owner)
            val book = ListBook.fromJson(phone[key])
            book.addTask(text)
            phone[key] = book.toJson()
        }

        fun tasks(owner: String?): List<Entry> = ListBook.fromJson(phone[Scope.listsKey(owner)]).lists["tasks"].orEmpty()
        fun texts(owner: String?): List<String> = tasks(owner).map { it.text }
        fun sentTexts(owner: String): List<String> = sent[owner].orEmpty().map { it.text }

        override fun lists(key: String) = ListBook.fromJson(phone[key])
        override fun saveLists(key: String, book: ListBook) {
            phone[key] = book.toJson()
        }

        override fun known(owner: String) = knownSets[owner]?.toList() ?: emptyList()
        override fun setKnown(owner: String, ids: Collection<String>) {
            knownSets[owner] = ids.toMutableList()
        }

        override fun pull(owner: String) = (cloud[owner]?.toList() ?: emptyList<TaskRow>()) to null

        override fun push(owner: String, rows: List<TaskRow>): Pair<List<TaskRow>?, String?> {
            val all = cloud.getOrPut(owner) { ArrayList() }
            sent.getOrPut(owner) { ArrayList() }.addAll(rows)
            val back = rows.map { r ->
                seq++
                val stored = r.copy(updatedAt = 1000L + seq)
                val i = all.indexOfFirst { it.id == r.id }
                if (i >= 0) all[i] = stored else all += stored
                stored
            }
            switchToDuringPush?.let { on = it; switchToDuringPush = null }
            return back to null
        }

        override fun markDeleted(owner: String, ids: List<String>): String? {
            val all = cloud.getOrPut(owner) { ArrayList() }
            ids.forEach { id ->
                val i = all.indexOfFirst { it.id == id }
                if (i >= 0) all[i] = all[i].copy(deleted = true)
            }
            return null
        }

        override fun currentOwner() = on
        override fun saveLastSync(owner: String, at: Long) {}
    }

    @Test fun oneAccountsTasksNeverReachAnother() {
        val f = Fake()
        // Signed out: two tasks recorded on the phone before any account existed.
        f.addLocal(null, "شغل البيت")
        f.addLocal(null, "اشتري لبن")

        // Signs in as A. Nothing is adopted on its own.
        f.on = ownerA
        assertTrue("A's screen must not show tasks that were never imported", f.texts(ownerA).isEmpty())
        assertEquals(null, AccountSync.run(f, ownerA, 10) { nextId() })
        assertTrue("nothing may be uploaded before the import", f.sentTexts(ownerA).isEmpty())

        // He imports them, and only then do they belong to A.
        val moved = LocalImport.move(f.tasks(null), f.tasks(ownerA))
        assertEquals(2, moved.count)
        f.saveLists(Scope.listsKey(ownerA), ListBook().apply { lists["tasks"] = ArrayList(moved.intoAccount) })
        f.saveLists(Scope.listsKey(null), ListBook())
        assertEquals(null, AccountSync.run(f, ownerA, 20) { nextId() })
        assertTrue(f.sentTexts(ownerA).contains("اشتري لبن"))
        assertTrue(f.sentTexts(ownerA).contains("شغل البيت"))

        // A new task under A, made while offline.
        f.addLocal(ownerA, "مكالمة البنك")

        // Signs out. A's tasks are not on the signed-out screen, and A's list is untouched.
        f.on = null
        assertTrue(f.texts(null).isEmpty())
        assertEquals(3, f.texts(ownerA).size)

        // Signs in as B. B sees nothing of A's, and nothing of A's is sent under B.
        f.on = ownerB
        assertTrue(f.texts(ownerB).isEmpty())
        assertEquals(null, AccountSync.run(f, ownerB, 30) { nextId() })
        assertTrue("B must upload nothing it does not own", f.sentTexts(ownerB).isEmpty())
        assertTrue(f.cloud[ownerB].orEmpty().isEmpty())

        // B adds one of their own, and it stays B's.
        f.addLocal(ownerB, "B only task")
        assertEquals(null, AccountSync.run(f, ownerB, 40) { nextId() })
        assertEquals(listOf("B only task"), f.sentTexts(ownerB))

        // A comes back: everything is still there, including the offline one, now sent under A.
        f.on = ownerA
        assertEquals(3, f.texts(ownerA).size)
        assertEquals(null, AccountSync.run(f, ownerA, 50) { nextId() })
        assertTrue(f.sentTexts(ownerA).contains("مكالمة البنك"))
        val aTexts = setOf("مكالمة البنك", "اشتري لبن", "شغل البيت")
        assertFalse("A's tasks were uploaded under B", f.sentTexts(ownerB).any { it in aTexts })
        assertTrue("A's tasks showed up on B's screen", f.texts(ownerB).none { it in aTexts })
        assertEquals(listOf("B only task"), f.texts(ownerB))
    }

    @Test fun aSyncPinnedToOneAccountWritesNothingIfThePhoneSwitches() {
        val f = Fake()
        f.on = ownerA
        f.addLocal(ownerA, "A task")
        // The phone switches to B while the upload is in flight.
        f.switchToDuringPush = ownerB

        val problem = AccountSync.run(f, ownerA, 60) { nextId() }

        assertEquals(AccountSync.ACCOUNT_CHANGED, problem)
        assertEquals(listOf("A task"), f.texts(ownerA))
        assertTrue("the half-finished sync must not have been saved", f.tasks(ownerA)[0].uuid.isEmpty())
        assertTrue(f.texts(ownerB).isEmpty())
    }

    @Test fun theAccountKeyTiesTasksToAProjectAndAUser() {
        val other = Scope.owner("https://zzzz9999.supabase.co", "user-a")
        assertTrue(Scope.owner(project, "user-a") != other)
        assertTrue(Scope.owner(project, "user-a") != Scope.owner(project, "user-b"))
        assertEquals(null, Scope.owner(project, ""))
        assertEquals("lists", Scope.listsKey(null))
        assertTrue(Scope.listsKey(ownerA).endsWith(ownerA))
        assertTrue(Scope.listsKey(ownerA) != Scope.listsKey(ownerB))
    }
}
