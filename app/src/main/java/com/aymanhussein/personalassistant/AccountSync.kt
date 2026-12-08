package com.aymanhussein.personalassistant

/**
 * The storage a sync needs. The app fills it from the phone's preferences and the person's own
 * Supabase project; the tests fill it from a fake phone and a fake cloud, so the same flow runs
 * in both places.
 *
 * Every remote call takes the pinned [CloudContext], which carries the project, the key and the
 * token together. Nothing here reads the current project or session for a request.
 */
interface SyncStore {
    fun lists(key: String): ListBook
    fun saveLists(key: String, book: ListBook)
    fun known(owner: String): List<String>
    fun setKnown(owner: String, ids: Collection<String>)
    fun pull(ctx: CloudContext): Pair<List<TaskRow>?, String?>
    fun push(ctx: CloudContext, rows: List<TaskRow>): Pair<List<TaskRow>?, String?>
    fun markDeleted(ctx: CloudContext, ids: List<String>): String?

    /** The project and account the phone is on right now, or null when signed out. */
    fun current(): CloudContext?

    fun saveLastSync(owner: String, at: Long)
}

/**
 * One sync for one account, end to end: read the account's rows, merge them with that account's
 * local list, send up what changed, then write the result back under the same account's key.
 *
 * The context is pinned for the whole run: the rows are read, sent and filed under that project
 * and that person, and nothing is sent or written once the phone is on a different project or a
 * different account.
 */
object AccountSync {
    const val ACCOUNT_CHANGED = "account changed during the sync"

    fun run(store: SyncStore, ctx: CloudContext, now: Long, newId: () -> String): String? {
        val owner = Scope.owner(ctx.project.base, ctx.session.userId) ?: return ACCOUNT_CHANGED
        if (!stillCurrent(store, ctx)) return ACCOUNT_CHANGED

        val (remote, pullError) = store.pull(ctx)
        if (remote == null) return pullError ?: "Could not read the cloud."

        val key = Scope.listsKey(owner)
        val book = store.lists(key)
        val step = TaskSync.syncStep(book.lists["tasks"].orEmpty(), remote, store.known(owner), now, newId)

        // Nothing is sent unless the pinned project and account are still the ones on the phone.
        if (step.upserts.isNotEmpty() && !stillCurrent(store, ctx)) return ACCOUNT_CHANGED
        var items = step.items
        val (server, pushError) = store.push(ctx, step.upserts)
        if (server == null) return pushError ?: "Could not send."
        val byId = server.associateBy { it.id }
        items = items.map { e -> byId[e.uuid]?.let { e.copy(dirty = false, updatedAt = it.updatedAt) } ?: e }

        if (step.deletes.isNotEmpty()) {
            if (!stillCurrent(store, ctx)) return ACCOUNT_CHANGED
            store.markDeleted(ctx, step.deletes)?.let { return it }
        }

        // Last gate before anything local is written.
        if (!stillCurrent(store, ctx)) return ACCOUNT_CHANGED

        book.lists["tasks"] = ArrayList(items)
        store.saveLists(key, book)
        val ids = (store.known(owner) - step.deletes.toSet()) + items.map { it.uuid }
        store.setKnown(owner, ids.filter { it.isNotEmpty() }.distinct())
        store.saveLastSync(owner, now)
        return null
    }

    private fun stillCurrent(store: SyncStore, ctx: CloudContext): Boolean =
        Cloud.sameIdentity(ctx, store.current())
}
