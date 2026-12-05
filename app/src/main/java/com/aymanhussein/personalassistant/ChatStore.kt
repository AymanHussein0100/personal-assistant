package com.aymanhussein.personalassistant

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Message serialization. Used for each thread's file, and for the single legacy chat.json that older
 * versions wrote, which is migrated into the first thread.
 */
object ChatStore {
    private const val MAX_MESSAGES = 300

    internal fun encode(messages: List<ChatMessage>): String {
        val arr = JSONArray()
        messages.filter { !it.thinking }.takeLast(MAX_MESSAGES).forEach { m ->
            val o = JSONObject()
                .put("id", m.id).put("text", m.text).put("user", m.fromUser).put("time", m.timeMillis).put("ai", m.ai).put("cloud", m.cloud)
            m.attachment?.let { o.put("att", JSONObject().put("path", it.path).put("name", it.name).put("mime", it.mime).put("size", it.sizeBytes)) }
            m.voice?.let { o.put("voice", JSONObject().put("path", it.path).put("dur", it.durationMs)) }
            m.event?.let { o.put("event", JSONObject().put("title", it.title).put("start", it.startMillis).put("dur", it.durationMin).put("state", it.state.name)) }
            arr.put(o)
        }
        return arr.toString()
    }

    internal fun decode(text: String): List<ChatMessage> {
        val arr = JSONArray(text)
        return (0 until arr.length()).mapNotNull { i ->
            try {
                val o = arr.getJSONObject(i)
                val att = o.optJSONObject("att")?.let { Attachment(it.getString("path"), it.getString("name"), it.getString("mime"), it.optLong("size")) }
                val voice = o.optJSONObject("voice")?.let { VoiceNote(it.getString("path"), it.optLong("dur")) }
                val ev = o.optJSONObject("event")?.let {
                    EventProposal(it.getString("title"), it.getLong("start"), it.optInt("dur", 60),
                        try { EventState.valueOf(it.optString("state")) } catch (e: Exception) { EventState.PENDING })
                }
                ChatMessage(
                    id = o.getLong("id"), text = o.optString("text"), fromUser = o.optBoolean("user"),
                    timeMillis = o.optLong("time"), attachment = att?.takeIf { File(it.path).exists() },
                    voice = voice?.takeIf { File(it.path).exists() }, event = ev, ai = o.optBoolean("ai"), cloud = o.optBoolean("cloud", false)
                )
            } catch (e: Exception) {
                null
            }
        }
    }

    /** The single chat file written before conversations existed. Read once for the migration. */
    fun legacyFile(c: Context) = File(c.filesDir, "chat.json")

    fun loadLegacy(c: Context): List<ChatMessage> {
        val f = legacyFile(c)
        if (!f.exists()) return emptyList()
        return try {
            decode(f.readText())
        } catch (e: Exception) {
            emptyList()
        }
    }

    /** Kept for the migration only. New saves go through ThreadsStore. */
    fun saveLegacy(c: Context, messages: List<ChatMessage>) {
        try {
            legacyFile(c).writeText(encode(messages))
        } catch (e: Exception) {
        }
    }
}
