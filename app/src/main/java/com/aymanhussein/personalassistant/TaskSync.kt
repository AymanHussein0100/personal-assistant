package com.aymanhussein.personalassistant

/** One task row as it lives in the cloud. */
data class TaskRow(
    val id: String,
    val text: String,
    val done: Boolean,
    val dueAt: Long,
    val reminderId: Long,
    val deleted: Boolean,
    val updatedAt: Long
)

/**
 * Two-way merge for the Tasks list. Pure, so it is tested without a phone or a network.
 * It takes what is on the phone and what came down from the cloud and says what the phone
 * should hold and what still has to go up. A change made here always goes up; otherwise the
 * later change wins, compared by [Entry.updatedAt]. Nothing is dropped because it exists on
 * only one side.
 */
object TaskSync {
    data class Plan(
        val items: List<Entry>,
        val upserts: List<TaskRow>,
        val added: Int,
        val updated: Int,
        val removed: Int
    )

    fun merge(local: List<Entry>, remote: List<TaskRow>, now: Long, newId: () -> String): Plan {
        val items = local.toMutableList()
        val remoteById = remote.associateBy { it.id }
        var added = 0
        var updated = 0
        var removed = 0

        for (row in remote) {
            val i = items.indexOfFirst { it.uuid == row.id }
            if (i < 0) {
                if (!row.deleted) {
                    items += Entry(row.text, row.done, row.dueAt, row.reminderId, row.id, row.updatedAt)
                    added++
                }
            } else if (row.deleted) {
                items.removeAt(i)
                removed++
            } else if (!items[i].dirty && row.updatedAt > items[i].updatedAt) {
                items[i] = Entry(row.text, row.done, row.dueAt, row.reminderId, row.id, row.updatedAt)
                updated++
            }
        }

        val upserts = ArrayList<TaskRow>()
        items.toList().forEachIndexed { index, e ->
            if (e.uuid.isEmpty()) {
                val id = newId()
                val stamp = if (e.updatedAt == 0L) now else e.updatedAt
                items[index] = e.copy(uuid = id, updatedAt = stamp, dirty = true)
                upserts += TaskRow(id, e.text, e.done, e.at, e.rid, false, stamp)
            } else if (e.dirty) {
                upserts += TaskRow(e.uuid, e.text, e.done, e.at, e.rid, false, e.updatedAt)
            } else {
                val remoteRow = remoteById[e.uuid]
                if (remoteRow == null || e.updatedAt > remoteRow.updatedAt) {
                    upserts += TaskRow(e.uuid, e.text, e.done, e.at, e.rid, false, e.updatedAt)
                }
            }
        }

        return Plan(items, upserts, added, updated, removed)
    }

    /** What one sync step should do, end to end. */
    data class Step(
        val items: List<Entry>,
        val upserts: List<TaskRow>,
        val deletes: List<String>,
        val added: Int,
        val updated: Int,
        val removed: Int
    )

    /**
     * One full sync step against one account's rows: merge, then work out which tasks were
     * deleted here and must be deleted there. Only ever called with the rows of the account
     * that owns the local list, which is what keeps two accounts apart.
     */
    fun syncStep(local: List<Entry>, remote: List<TaskRow>, known: List<String>, now: Long, newId: () -> String): Step {
        val plan = merge(local, remote, now, newId)
        val gone = goneIds(known, plan.items)
        val upserts = plan.upserts.filter { row -> gone.none { it == row.id } }
        return Step(plan.items, upserts, gone, plan.added, plan.updated, plan.removed)
    }

    /** Tasks that used to be in the cloud and are no longer on this phone: they were deleted here. */
    fun goneIds(known: Collection<String>, items: List<Entry>): List<String> =
        known.filter { id -> items.none { it.uuid == id } }
}
