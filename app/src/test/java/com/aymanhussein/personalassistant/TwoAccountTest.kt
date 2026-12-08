package com.aymanhussein.personalassistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ServerSocket
import java.util.concurrent.atomic.AtomicInteger

/**
 * Two accounts on one phone, in the order a person actually does it: record tasks signed out,
 * sign in, sign out, sign in as somebody else, with an offline stretch in the middle.
 *
 * These tests run the same code the app runs: the same account keys, the same import step, the
 * same sync, the same request builder. What they prove is that one account's tasks never show
 * up in the other's screens, are never uploaded under the other's account, and that a request
 * can never pair one project with another account's token.
 */
class TwoAccountTest {
    private val projectA = Project("https://aaaa1111.supabase.co", "pub-aaaa")
    private val projectB = Project("https://bbbb2222.supabase.co", "pub-bbbb")
    private val ownerA = Scope.owner(projectA.base, "user-a")!!
    private val ownerB = Scope.owner(projectB.base, "user-b")!!

    private var ids = 0
    private fun nextId() = "row-${++ids}"

    private fun ctxOf(owner: String, p: Project = projectA): CloudContext =
        CloudContext(
            p,
            Cloud.Session(
                "token-" + owner.replace(':', '-'),
                "refresh-" + owner.replace(':', '-'),
                owner.substringAfter(':'),
                owner.replace(':', '-') + "@example.test",
                System.currentTimeMillis() + 3_600_000
            )
        )

    /** A phone and a cloud in memory, filled the same way the app fills them. */
    private class Fake : SyncStore {
        val phone = HashMap<String, String>()
        val knownSets = HashMap<String, MutableList<String>>()
        val cloud = HashMap<String, MutableList<TaskRow>>()
        val sent = HashMap<String, MutableList<TaskRow>>()
        var on: CloudContext? = null
        var switchToDuringPush: CloudContext? = null
        var switchToDuringPull: CloudContext? = null
        private var seq = 0

        private fun ownerOf(ctx: CloudContext) = Scope.owner(ctx.project.base, ctx.session.userId)!!

        fun addLocal(owner: String?, text: String) {
            val key = Scope.listsKey(owner)
            val book = ListBook.fromJson(phone[key])
            book.addTask(text)
            phone[key] = book.toJson()
        }

        fun tasks(owner: String?): List<Entry> = ListBook.fromJson(phone[Scope.listsKey(owner)]).lists["tasks"].orEmpty()
        fun texts(owner: String?): List<String> = tasks(owner).map { it.text }
        fun sentTexts(owner: String): List<String> = sent[owner].orEmpty().map { it.text }
        fun everythingSent(): List<TaskRow> = sent.values.flatten()

        override fun lists(key: String) = ListBook.fromJson(phone[key])
        override fun saveLists(key: String, book: ListBook) {
            phone[key] = book.toJson()
        }

        override fun known(owner: String) = knownSets[owner]?.toList() ?: emptyList()
        override fun setKnown(owner: String, ids: Collection<String>) {
            knownSets[owner] = ids.toMutableList()
        }

        override fun pull(ctx: CloudContext): Pair<List<TaskRow>?, String?> {
            val rows = cloud[ownerOf(ctx)]?.toList() ?: emptyList<TaskRow>()
            switchToDuringPull?.let { on = it; switchToDuringPull = null }
            return rows to null
        }

        override fun push(ctx: CloudContext, rows: List<TaskRow>): Pair<List<TaskRow>?, String?> {
            val owner = ownerOf(ctx)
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

        override fun markDeleted(ctx: CloudContext, ids: List<String>): String? {
            val all = cloud.getOrPut(ownerOf(ctx)) { ArrayList() }
            ids.forEach { id ->
                val i = all.indexOfFirst { it.id == id }
                if (i >= 0) all[i] = all[i].copy(deleted = true)
            }
            return null
        }

        override fun current(): CloudContext? = on
        override fun saveLastSync(owner: String, at: Long) {}
    }

    @Test fun oneAccountsTasksNeverReachAnother() {
        val f = Fake()
        val a = ctxOf(ownerA, projectA)
        val b = ctxOf(ownerB, projectB)

        // Signed out: two tasks recorded on the phone before any account existed.
        f.addLocal(null, "شغل البيت")
        f.addLocal(null, "اشتري لبن")

        // Signs in as A. Nothing is adopted on its own.
        f.on = a
        assertTrue("A's screen must not show tasks that were never imported", f.texts(ownerA).isEmpty())
        assertEquals(null, AccountSync.run(f, a, 10) { nextId() })
        assertTrue("nothing may be uploaded before the import", f.sentTexts(ownerA).isEmpty())

        // He imports them, and only then do they belong to A.
        val moved = LocalImport.move(f.tasks(null), f.tasks(ownerA))
        assertEquals(2, moved.count)
        f.saveLists(Scope.listsKey(ownerA), ListBook().apply { lists["tasks"] = ArrayList(moved.intoAccount) })
        f.saveLists(Scope.listsKey(null), ListBook())
        assertEquals(null, AccountSync.run(f, a, 20) { nextId() })
        assertTrue(f.sentTexts(ownerA).contains("اشتري لبن"))
        assertTrue(f.sentTexts(ownerA).contains("شغل البيت"))

        // A new task under A, made while offline.
        f.addLocal(ownerA, "مكالمة البنك")

        // Signs out. A's tasks are not on the signed-out screen, and A's list is untouched.
        f.on = null
        assertTrue(f.texts(null).isEmpty())
        assertEquals(3, f.texts(ownerA).size)

        // Signs in as B, on another account. B sees nothing of A's, and nothing of A's is sent.
        f.on = b
        assertTrue(f.texts(ownerB).isEmpty())
        assertEquals(null, AccountSync.run(f, b, 30) { nextId() })
        assertTrue("B must upload nothing it does not own", f.sentTexts(ownerB).isEmpty())
        assertTrue(f.cloud[ownerB].orEmpty().isEmpty())

        // B adds one of their own, and it stays B's.
        f.addLocal(ownerB, "B only task")
        assertEquals(null, AccountSync.run(f, b, 40) { nextId() })
        assertEquals(listOf("B only task"), f.sentTexts(ownerB))

        // A comes back: everything is still there, including the offline one, now sent under A.
        f.on = a
        assertEquals(3, f.texts(ownerA).size)
        assertEquals(null, AccountSync.run(f, a, 50) { nextId() })
        assertTrue(f.sentTexts(ownerA).contains("مكالمة البنك"))
        val aTexts = setOf("مكالمة البنك", "اشتري لبن", "شغل البيت")
        assertFalse("A's tasks were uploaded under B", f.sentTexts(ownerB).any { it in aTexts })
        assertTrue("A's tasks showed up on B's screen", f.texts(ownerB).none { it in aTexts })
        assertEquals(listOf("B only task"), f.texts(ownerB))
    }

    @Test fun aSyncPinnedToOneAccountWritesNothingIfThePhoneSwitches() {
        val f = Fake()
        val a = ctxOf(ownerA, projectA)
        val b = ctxOf(ownerB, projectB)
        f.on = a
        f.addLocal(ownerA, "A task")
        // The phone switches to B while the upload is in flight.
        f.switchToDuringPush = b

        val problem = AccountSync.run(f, a, 60) { nextId() }

        assertEquals(AccountSync.ACCOUNT_CHANGED, problem)
        assertEquals(listOf("A task"), f.texts(ownerA))
        assertTrue("the half-finished sync must not have been saved", f.tasks(ownerA)[0].uuid.isEmpty())
        assertTrue(f.texts(ownerB).isEmpty())
    }

    @Test fun aSyncSendsNothingOnceTheProjectChangesUnderIt() {
        val f = Fake()
        val a = ctxOf(ownerA, projectA)
        val otherProject = CloudContext(Project(projectB.base, projectA.key), a.session)
        f.on = a
        f.addLocal(ownerA, "A task")
        // Same person and token, but the phone now points at another project.
        f.switchToDuringPull = otherProject

        val problem = AccountSync.run(f, a, 70) { nextId() }

        assertEquals(AccountSync.ACCOUNT_CHANGED, problem)
        assertTrue("nothing may be sent after the project changed", f.everythingSent().isEmpty())
        assertEquals(listOf("A task"), f.texts(ownerA))
    }

    @Test fun aRequestCarriesItsOwnProjectAndToken() {
        val a = ctxOf(ownerA, projectA)
        val b = ctxOf(ownerB, projectB)

        val r = Cloud.request(a, "GET", "/rest/v1/tasks?select=id", null)
        assertTrue(r.url.startsWith(projectA.base))
        assertEquals("Bearer " + a.session.access, r.headers["Authorization"])
        assertEquals(projectA.key, r.headers["apikey"])

        // The phone now points somewhere else; a request built from A is unchanged.
        val again = Cloud.request(a, "GET", "/rest/v1/tasks?select=id", null)
        assertEquals(r.url, again.url)
        assertEquals(r.headers, again.headers)

        val rb = Cloud.request(b, "GET", "/rest/v1/tasks?select=id", null)
        assertTrue(rb.url.startsWith(projectB.base))
        assertEquals("Bearer " + b.session.access, rb.headers["Authorization"])
        assertFalse(r.url == rb.url)

        // The refresh call uses the pinned project's own address and key, and carries no bearer.
        val refresh = Cloud.authRequest(a.project, "POST", "/auth/v1/token?grant_type=refresh_token", "{}")
        assertTrue(refresh.url.startsWith(projectA.base))
        assertEquals(projectA.key, refresh.headers["apikey"])
        assertNull(refresh.headers["Authorization"])

        // And a context never changes its project: only the session can be swapped.
        val refreshed = a.withSession(a.session.copy(access = "token-new"))
        assertEquals(projectA.base, refreshed.project.base)
        assertTrue(Cloud.sameIdentity(a, refreshed))
    }

    @Test fun projectAddressesAreCheckedProperly() {
        assertNull(Cloud.project("https://evil.supabase.co.attacker.test", "sb_publishable_x").first)
        assertNull(Cloud.project("http://aaaa1111.supabase.co", "sb_publishable_x").first)
        assertNull(Cloud.project("https://user@aaaa1111.supabase.co", "sb_publishable_x").first)
        assertNull(Cloud.project("https://aaaa1111.supabase.co:8443", "sb_publishable_x").first)
        assertNull(Cloud.project("https://supabase.co", "sb_publishable_x").first)
        assertNull(Cloud.project("https://aaaa1111.supabase.co", "").first)
        assertNull(Cloud.project("https://aaaa1111.supabase.co", "sb_secret_nope").first)
        assertEquals("aaaa1111.supabase.co", Cloud.project("https://aaaa1111.supabase.co/", "sb_publishable_x").first?.base?.removePrefix("https://"))
    }

    @Test fun aRedirectIsNeverFollowed() {
        val reached = AtomicInteger(0)
        val target = ServerSocket(0)
        val t1 = Thread {
            try {
                val s = target.accept()
                reached.incrementAndGet()
                s.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: 0\r\n\r\n".toByteArray())
                s.close()
            } catch (e: Exception) {
            }
        }
        t1.isDaemon = true
        t1.start()

        val front = ServerSocket(0)
        val t2 = Thread {
            try {
                val s = front.accept()
                val reader = s.getInputStream().bufferedReader()
                var line = reader.readLine()
                while (line != null && line.isNotEmpty()) line = reader.readLine()
                val body = "HTTP/1.1 302 Found\r\nLocation: http://127.0.0.1:" + target.localPort +
                    "/steal\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                s.getOutputStream().write(body.toByteArray())
                s.getOutputStream().flush()
                s.close()
            } catch (e: Exception) {
            }
        }
        t2.isDaemon = true
        t2.start()

        val reply = Cloud.send(
            Cloud.Request("GET", "http://127.0.0.1:" + front.localPort + "/rest/v1/tasks", mapOf("Authorization" to "Bearer secret"), null)
        )

        assertEquals(302, reply.code)
        Thread.sleep(200)
        assertEquals("a redirect carried the token to another host", 0, reached.get())
        target.close()
        front.close()
    }

    @Test fun aSessionOnlyEverPairsWithItsOwnProject() {
        val a = ctxOf(ownerA, projectA)

        // He signs in on project A.
        var store: String? = SessionBook.put(null, projectA.base, a.session)
        val onA = SessionBook.context(projectA.base, projectA.key, store)
        assertNotNull(onA)
        assertEquals(a.session.access, onA!!.session.access)

        // He then saves a different project. A's token must not be usable there, and a lookalike
        // address must not produce a context at all, so no request can leave with a foreign token.
        assertNull(SessionBook.context(projectB.base, projectB.key, store))
        assertNull(SessionBook.context("https://evil.supabase.co.attacker.test", "pub-x", store))

        // Signing in on B keeps the two apart, each project with its own token.
        val bSession = a.session.copy(access = "token-for-b", refresh = "refresh-for-b")
        store = SessionBook.put(store, projectB.base, bSession)
        val onB = SessionBook.context(projectB.base, projectB.key, store)
        assertNotNull(onB)
        assertEquals(projectB.base, onB!!.project.base)
        assertEquals("token-for-b", onB.session.access)
        assertEquals(a.session.access, SessionBook.context(projectA.base, projectA.key, store)!!.session.access)

        // Signing out of A leaves B's sign-in alone, and the other way round.
        store = SessionBook.remove(store, projectA.base)
        assertNull(SessionBook.context(projectA.base, projectA.key, store))
        assertNotNull(SessionBook.context(projectB.base, projectB.key, store))
    }
}
