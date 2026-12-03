package com.aymanhussein.personalassistant

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** One conversation. [preview] is the last message, trimmed; [scroll] is where he left the list. */
data class ChatThread(
    val id: String,
    val title: String,
    val createdAt: Long,
    val updatedAt: Long,
    val preview: String = "",
    val scroll: Int = 0
)

/**
 * Conversations on disk: one index file, one JSON file per thread, and the active thread id in prefs.
 * Nothing here leaves the phone.
 */
object ThreadsStore {
    private const val INDEX = "threads.json"
    private const val PREFS = "threads_prefs"

    private fun dir(c: Context) = File(c.filesDir, "threads").apply { mkdirs() }
    private fun messageFile(c: Context, id: String) = File(dir(c), "$id.json")
    private fun indexFile(c: Context) = File(c.filesDir, INDEX)

    @Synchronized
    fun loadThreads(c: Context): List<ChatThread> {
        val f = indexFile(c)
        if (!f.exists()) return emptyList()
        return try {
            val arr = JSONArray(f.readText())
            (0 until arr.length()).mapNotNull { i ->
                try {
                    val o = arr.getJSONObject(i)
                    ChatThread(
                        id = o.getString("id"),
                        title = o.optString("title"),
                        createdAt = o.optLong("created"),
                        updatedAt = o.optLong("updated"),
                        preview = o.optString("preview"),
                        scroll = o.optInt("scroll")
                    )
                } catch (e: Exception) {
                    null
                }
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    @Synchronized
    fun saveThreads(c: Context, threads: List<ChatThread>) {
        val arr = JSONArray()
        threads.forEach { t ->
            arr.put(
                JSONObject()
                    .put("id", t.id).put("title", t.title)
                    .put("created", t.createdAt).put("updated", t.updatedAt)
                    .put("preview", t.preview).put("scroll", t.scroll)
            )
        }
        try {
            val tmp = File(c.filesDir, "$INDEX.tmp")
            tmp.writeText(arr.toString())
            if (!tmp.renameTo(indexFile(c))) {
                indexFile(c).writeText(arr.toString())
                tmp.delete()
            }
        } catch (e: Exception) {
        }
    }

    fun loadMessages(c: Context, id: String): List<ChatMessage> {
        val f = messageFile(c, id)
        if (!f.exists()) return emptyList()
        return try {
            ChatStore.decode(f.readText())
        } catch (e: Exception) {
            emptyList()
        }
    }

    @Synchronized
    fun saveMessages(c: Context, id: String, messages: List<ChatMessage>) {
        if (id.isEmpty()) return
        try {
            val tmp = File(dir(c), "$id.json.tmp")
            tmp.writeText(ChatStore.encode(messages))
            if (!tmp.renameTo(messageFile(c, id))) {
                messageFile(c, id).writeText(ChatStore.encode(messages))
                tmp.delete()
            }
        } catch (e: Exception) {
        }
    }

    fun deleteMessages(c: Context, id: String) {
        try {
            messageFile(c, id).delete()
        } catch (e: Exception) {
        }
    }

    fun activeId(c: Context): String? = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("active", null)

    fun setActive(c: Context, id: String) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("active", id).apply()
    }
}
