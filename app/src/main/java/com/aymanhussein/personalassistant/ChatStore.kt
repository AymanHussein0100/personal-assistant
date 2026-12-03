package com.aymanhussein.personalassistant

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Saves the chat to one JSON file in app storage so it survives restarts. Thinking placeholders are never saved. */
object ChatStore {
    private const val MAX_MESSAGES = 300

    private fun file(c: Context) = File(c.filesDir, "chat.json")

    @Synchronized
    fun save(c: Context, messages: List<ChatMessage>) {
        val arr = JSONArray()
        messages.filter { !it.thinking }.takeLast(MAX_MESSAGES).forEach { m ->
            val o = JSONObject()
                .put("id", m.id).put("text", m.text).put("user", m.fromUser).put("time", m.timeMillis).put("ai", m.ai)
            m.attachment?.let { o.put("att", JSONObject().put("path", it.path).put("name", it.name).put("mime", it.mime).put("size", it.sizeBytes)) }
            m.voice?.let { o.put("voice", JSONObject().put("path", it.path).put("dur", it.durationMs)) }
            m.event?.let { o.put("event", JSONObject().put("title", it.title).put("start", it.startMillis).put("dur", it.durationMin).put("state", it.state.name)) }
            arr.put(o)
        }
        try {
            val tmp = File(c.filesDir, "chat.json.tmp")
            tmp.writeText(arr.toString())
            if (!tmp.renameTo(file(c))) {
                file(c).writeText(arr.toString())
                tmp.delete()
            }
        } catch (e: Exception) {
        }
    }

    @Synchronized
    fun load(c: Context): List<ChatMessage> {
        val f = file(c)
        if (!f.exists()) return emptyList()
        return try {
            val arr = JSONArray(f.readText())
            (0 until arr.length()).mapNotNull { i ->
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
                        voice = voice?.takeIf { File(it.path).exists() }, event = ev, ai = o.optBoolean("ai")
                    )
                } catch (e: Exception) {
                    null
                }
            }
        } catch (e: Exception) {
            emptyList()
        }
    }
}
