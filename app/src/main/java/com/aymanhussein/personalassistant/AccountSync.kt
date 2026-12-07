package com.aymanhussein.personalassistant

/**
 * The storage a sync needs. The app fills it from the phone's preferences and the person's own
 * Supabase project; the tests fill it from a fake phone and a fake cloud, so the same flow runs
 * in both places.
 */
interface SyncStore {
    fun lists(key: String): ListBook
    fun saveLists(key: String, book: ListBook)
    fun known(owner: String): List<String>
    fun setKnown(owner: String, ids: Collection<String>)
    fun pull(owner: String): Pair<List<TaskRow>?, String?>
    fun push(owner: String, rows: List<TaskRow>): Pair<List<TaskRow>?, String?>
    fun markDeleted(owner: String, ids: List<String>): String?

    /** The account the phone is on right now, which may have changed since the sync started. */
    fun currentOwner(): String?

    fun saveLastSync(owner: String, at: Long)
}

/**
 * One sync for one account, end to end: read the account's rows, merge them with that account's
 * local list, send up what changed, then write the result back under the same account's key.
 *
 * The account is pinned for the whole run: the rows are read, sent and filed under [owner] and
 * nowhere else, and if the phone is no longer on that account at the end nothing local is
 * written. Another account's tasks are never in scope here, because they live under another key.
 */
object AccountSync {
    const val ACCOUNT_CHANGED = "account changed during the sync"

    fun run(store: SyncStore, owner: String, now: Long, newId: () -> String): String? {
        val (remote, pullError) = store.pull(owner)
        if (remote == null) return pullError ?: "Could not read the cloud."

        val key = Scope.listsKey(owner)
        val book = store.lists(key)
        val step = TaskSync.syncStep(book.lists["tasks"].orEmpty(), remote, store.known(owner), now, newId)

        var items = step.items
        val (server, pushError) = store.push(owner, step.upserts)
        if (server == null) return pushError ?: "Could not send."
        val byId = server.associateBy { it.id }
        items = items.map { e -> byId[e.uuid]?.let { e.copy(dirty = false, updatedAt = it.updatedAt) } ?: e }

        if (step.deletes.isNotEmpty()) {
            store.markDeleted(owner, step.deletes)?.let { return it }
        }

        // Last gate before anything is written: the phone must still be on this account.
        if (!Scope.stillOurs(owner, store.currentOwner())) return ACCOUNT_CHANGED

        book.lists["tasks"] = ArrayList(items)
        store.saveLists(key, book)
        val ids = (store.known(owner) - step.deletes.toSet()) + items.map { it.uuid }
        store.setKnown(owner, ids.filter { it.isNotEmpty() }.distinct())
        store.saveLastSync(owner, now)
        return null
    }
}
