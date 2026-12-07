package com.aymanhussein.personalassistant

/**
 * Which account the phone's data belongs to.
 *
 * Everything kept locally is filed under the person it belongs to, so one account's tasks can
 * never show up in another account's screens, even on the same phone with the same install.
 * Data that has never been in an account stays under the plain, ownerless key and only ever
 * moves into an account when the person asks for it.
 */
object Scope {
    /** A stable name for one account in one project: the project ref plus the user id. */
    fun owner(projectUrl: String, userId: String): String? {
        if (userId.isBlank()) return null
        val host = projectUrl.removePrefix("https://").removePrefix("http://").substringBefore("/")
        val ref = host.substringBefore(".supabase.co").ifBlank { host }
        if (ref.isBlank()) return null
        return "$ref:$userId"
    }

    fun listsKey(owner: String?): String = if (owner == null) "lists" else "lists@$owner"

    fun knownKey(owner: String?): String = if (owner == null) "cloud_known_tasks" else "cloud_known_tasks@$owner"

    fun lastSyncKey(owner: String?): String = if (owner == null) "cloud_last_sync" else "cloud_last_sync@$owner"

    /** A sync may only write while the phone is still on the account it started under. */
    fun stillOurs(started: String?, now: String?): Boolean = started != null && started == now
}

/**
 * Moving the phone's own, never-synced tasks into an account. Only ever called because the
 * person asked: tasks recorded before there was an account are his, and handing them to
 * whichever account signs in next would be the app deciding that for him.
 */
object LocalImport {
    data class Moved(val intoAccount: List<Entry>, val count: Int)

    fun move(unowned: List<Entry>, account: List<Entry>): Moved {
        val taken = account.map { CommandParser.normalize(it.text).trim() }.toSet()
        val incoming = ArrayList<Entry>()
        val now = System.currentTimeMillis()
        for (e in unowned) {
            if (CommandParser.normalize(e.text).trim() in taken) continue
            // A fresh identity: the task joins this account as a new row, not as somebody's old one.
            incoming += Entry(e.text, e.done, e.at, e.rid, uuid = "", updatedAt = now, dirty = true)
        }
        return Moved(account + incoming, incoming.size)
    }
}
