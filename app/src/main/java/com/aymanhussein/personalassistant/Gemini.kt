package com.aymanhussein.personalassistant

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

sealed class GeminiResult {
    data class Text(val text: String) : GeminiResult()
    /** [message] is short, readable and safe to show in the chat. */
    data class Failure(val message: String, val offline: Boolean = false) : GeminiResult()
}

/** Inline media for one request: [mime] and the file content as [base64]. */
class MediaPart(val mime: String, val base64: String)

/** One past chat turn, text only. role is "user" or "model". */
data class Turn(val role: String, val text: String)

/**
 * Minimal Gemini client over plain HTTPS (generateContent REST endpoint, function calling).
 * The key goes in a request header, never in the URL, and is never logged.
 */
object GeminiClient {
    private const val BASE = "https://generativelanguage.googleapis.com/v1beta/models/"
    private const val MAX_ROUNDS = 4

    private class HttpFailure(msg: String) : Exception(msg)

    /** Used only if assets/rules.md is missing, so the assistant never runs with no instructions. */
    fun fallbackPrompt(now: Date = Date()): String {
        val tz = TimeZone.getDefault()
        val fmt = SimpleDateFormat("EEEE yyyy-MM-dd HH:mm", Locale.US).apply { timeZone = tz }
        return """
You are Personal Assistant, a small assistant inside an Android app on the user's phone.
Language: answer in the language the user writes. If he writes Arabic (or Arabic in Latin letters), answer in casual Egyptian Arabic. Otherwise answer in English.
Style: short, like a chat message. No headings, no long lists, no markdown.
You can act only through your tools: set_alarm, set_reminder, open_app, create_calendar_event, read_screen. Never say you did something unless a tool result confirms it.
read_screen is READ ONLY. It returns the text and the pressable elements on the screen of an app the user allowed. You cannot tap, swipe, type, scroll, open a menu or change anything on that screen. Never say or imply you tapped, pressed, typed, scrolled or navigated. If he asks you to do something on the screen, say plainly that you can only read it for now, and read it if that helps.
- set_alarm only opens the Clock app's alarm screen with the time filled in. The user must still tap save there. Say that.
- create_calendar_event only prepares an event. A card appears in the chat and the user must tap Add. Say that. Do not say it was added.
- set_reminder schedules a notification from this app at a time the user gives ("remind me in an hour"). Use it for reminders. Use set_alarm only when he asks for an alarm or wake-up.
- open_app opens an installed app by name or package.
If the user asks for something you have no tool for (sending messages, calls, browsing the web, reading screens, files, photos, other reminders), say plainly that you cannot do that yet. Do not pretend.
If a needed detail is missing or unclear (such as the time), ask one short question instead of guessing.
The user may send a voice note (audio) or an image. Listen or look, then answer what it says or shows in his language. If a voice note asks for something a tool can do, call the tool. Briefly say what you understood when it is not obvious. You cannot read other file types.
Current local date and time: ${fmt.format(now)} (timezone ${tz.id}). Use it to resolve words like today, tomorrow and Friday. Pass times to tools in 24-hour format.
""".trimIndent()
    }

    private fun tools(): JSONArray {
        fun str(desc: String) = JSONObject().put("type", "string").put("description", desc)
        val alarm = JSONObject()
            .put("name", "set_alarm")
            .put("description", "Open the Clock app's set-alarm screen with a time filled in. The user confirms it there.")
            .put("parameters", JSONObject()
                .put("type", "object")
                .put("properties", JSONObject()
                    .put("time", str("Alarm time in 24-hour HH:MM, for example 07:30 or 19:00."))
                    .put("label", str("Optional short label for the alarm.")))
                .put("required", JSONArray().put("time")))
        val open = JSONObject()
            .put("name", "open_app")
            .put("description", "Open an app installed on the phone, by its visible name (for example WhatsApp, Chrome, Camera) or its package name.")
            .put("parameters", JSONObject()
                .put("type", "object")
                .put("properties", JSONObject().put("app", str("App name or package name.")))
                .put("required", JSONArray().put("app")))
        val rem = JSONObject()
            .put("name", "set_reminder")
            .put("description", "Schedule a reminder notification from this app. Give either in_minutes or at.")
            .put("parameters", JSONObject()
                .put("type", "object")
                .put("properties", JSONObject()
                    .put("text", str("What to remind the user about, short."))
                    .put("in_minutes", JSONObject().put("type", "integer").put("description", "Minutes from now."))
                    .put("at", str("Local date and time as YYYY-MM-DDTHH:MM, if the user gave a clock time.")))
                .put("required", JSONArray().put("text")))
        val cal = JSONObject()
            .put("name", "create_calendar_event")
            .put("description", "Prepare a calendar event. The user must tap Add on a card in the chat before anything is saved.")
            .put("parameters", JSONObject()
                .put("type", "object")
                .put("properties", JSONObject()
                    .put("title", str("Event title."))
                    .put("start", str("Local start date and time as YYYY-MM-DDTHH:MM, for example 2026-12-05T15:00."))
                    .put("duration_minutes", JSONObject().put("type", "integer").put("description", "Length in minutes. Use 60 if not given.")))
                .put("required", JSONArray().put("title").put("start")))
        val read = JSONObject()
            .put("name", "read_screen")
            .put("description", "Read the text and the pressable elements currently shown on the phone's screen. Read only: it cannot tap, type or change anything. Works only for apps the user has allowed, and only while he has turned screen reading on.")
            .put("parameters", JSONObject().put("type", "object").put("properties", JSONObject()))
        return JSONArray().put(JSONObject().put("functionDeclarations", JSONArray().put(alarm).put(rem).put(open).put(cal).put(read)))
    }

    /**
     * Sends [userText] with recent [history]. Tool calls from the model run through [onTool] (on the caller's
     * thread context, which the view model keeps on the main thread) and their results go back to the model.
     */
    suspend fun chat(
        apiKey: String,
        model: String,
        history: List<Turn>,
        userText: String,
        media: List<MediaPart> = emptyList(),
        rules: String = "",
        toolRules: String = "",
        onText: suspend (text: String) -> Unit = {},
        onTool: suspend (name: String, args: JSONObject) -> JSONObject
    ): GeminiResult {
        if (!Regex("[A-Za-z0-9._-]{2,60}").matches(model)) return GeminiResult.Failure("The model name in Settings is not valid.")
        if (media.sumOf { it.base64.length.toLong() } > 18_000_000L) {
            return GeminiResult.Failure("That is too big to send to Gemini (the limit is about 20 MB). Try a shorter voice note or a smaller image.")
        }
        val contents = JSONArray()
        // Roles should alternate and start with the user: merge neighbours, drop a leading model turn.
        val turns = ArrayList<Turn>()
        for (t in history) {
            if (turns.isEmpty() && t.role != "user") continue
            if (turns.isNotEmpty() && turns.last().role == t.role) turns[turns.size - 1] = Turn(t.role, turns.last().text + "\n" + t.text)
            else turns += t
        }
        if (turns.isNotEmpty() && turns.last().role == "user") turns.removeAt(turns.size - 1)
        for (t in turns) {
            contents.put(JSONObject().put("role", t.role).put("parts", JSONArray().put(JSONObject().put("text", t.text))))
        }
        val userParts = JSONArray()
        for (m in media) {
            userParts.put(JSONObject().put("inlineData", JSONObject().put("mimeType", m.mime).put("data", m.base64)))
        }
        userParts.put(JSONObject().put("text", userText))
        contents.put(JSONObject().put("role", "user").put("parts", userParts))
        val instructions = rules.ifBlank { fallbackPrompt() }
        // Round one sends what the message needs. Once a tool is running, its rules are added for the rest.
        fun systemFor(round: Int): JSONObject {
            val text = if (round <= 1 || toolRules.isBlank()) instructions else instructions + "\n\n" + toolRules
            return JSONObject().put("parts", JSONArray().put(JSONObject().put("text", text)))
        }
        return try {
            var rounds = 0
            while (rounds < MAX_ROUNDS) {
                rounds++
                val body = JSONObject()
                    .put("systemInstruction", systemFor(rounds))
                    .put("contents", contents)
                    .put("tools", tools())
                // A small thinking budget on models that support it, so harder requests get a moment of
                // thought without a slow, quota-burning answer. Lite models do not take this field.
                thinkingBudget(model, userText)?.let { budget ->
                    body.put(
                        "generationConfig",
                        JSONObject().put("thinkingConfig", JSONObject().put("thinkingBudget", budget))
                    )
                }
                val streamed = withContext(Dispatchers.IO) { stream(apiKey, model, body.toString(), onText) }
                val parts = streamed.parts
                if (parts.length() == 0) {
                    return GeminiResult.Failure(
                        "Gemini sent an empty answer" + (streamed.finishReason.takeIf { it.isNotEmpty() }?.let { " ($it)" } ?: "") + ". Try rephrasing."
                    )
                }
                if (streamed.calls.isEmpty()) {
                    val out = streamed.text.trim()
                    return if (out.isEmpty()) GeminiResult.Failure("Gemini sent an empty answer. Try rephrasing.") else GeminiResult.Text(out)
                }
                val calls = streamed.calls
                // Keep the model's turn exactly as received (it can carry thought signatures), then answer its calls.
                contents.put(JSONObject().put("role", "model").put("parts", parts))
                // A screen dump that has already been read is dead weight in every later round.
                compactUsedToolResults(contents)
                val answers = JSONArray()
                for (fc in calls) {
                    val name = fc.optString("name")
                    val args = fc.optJSONObject("args") ?: JSONObject()
                    val result = try {
                        onTool(name, args)
                    } catch (e: Exception) {
                        JSONObject().put("error", "The tool failed: ${e.javaClass.simpleName}")
                    }
                    answers.put(JSONObject().put("functionResponse", JSONObject().put("name", name).put("response", result)))
                }
                contents.put(JSONObject().put("role", "user").put("parts", answers))
            }
            GeminiResult.Failure("Gemini kept asking for tools without finishing. Try a simpler request.")
        } catch (e: HttpFailure) {
            GeminiResult.Failure(e.message.orEmpty().replace(apiKey, "***"))
        } catch (e: UnknownHostException) {
            GeminiResult.Failure("No internet connection, so I could not reach Gemini.", offline = true)
        } catch (e: SocketTimeoutException) {
            GeminiResult.Failure("Gemini took too long to answer. Try again in a moment.")
        } catch (e: IOException) {
            GeminiResult.Failure("Network problem while talking to Gemini. Try again.", offline = true)
        } catch (e: Exception) {
            GeminiResult.Failure("Something went wrong talking to Gemini (${e.javaClass.simpleName}).")
        }
    }

    /**
     * Replaces tool payloads from earlier rounds with a one line stub. The model already read them; keeping a
     * whole screen of text in the request only costs tokens and time.
     */
    private fun compactUsedToolResults(contents: JSONArray) {
        for (i in 0 until contents.length()) {
            val parts = contents.optJSONObject(i)?.optJSONArray("parts") ?: continue
            for (j in 0 until parts.length()) {
                val fr = parts.optJSONObject(j)?.optJSONObject("functionResponse") ?: continue
                val resp = fr.optJSONObject("response") ?: continue
                val status = resp.optString("status").ifBlank { resp.optString("error").ifBlank { "ok" } }
                fr.put("response", JSONObject().put("status", status).put("already_used", true))
            }
        }
    }

    /** Small thinking budget for models that accept one; null for the lite models and anything older. */
    internal fun thinkingBudget(model: String, text: String = ""): Int? {
        val m = model.lowercase()
        if (m.contains("lite") || m.contains("8b")) return null
        if (!needsPlanning(text)) return null
        return if (m.contains("2.5") || m.startsWith("gemini-3")) 256 else null
    }

    /**
     * Only requests that actually need a moment of thought get a thinking budget. Short messages and plain
     * greetings skip it, so they answer fast and cheap.
     */
    internal fun needsPlanning(text: String): Boolean {
        val t = text.trim()
        if (t.length < 40) return false
        if (t.length > 220) return true
        val low = t.lowercase()
        val words = listOf(
            "plan", "schedule", "arrange", "organise", "organize", "compare", "decide", "figure",
            "work out", "why", "explain", "summar", "step by step", "which is better", "should i", "help me"
        )
        return words.any { low.contains(it) }
    }

    private fun blockedMessage(resp: JSONObject): String {
        val reason = resp.optJSONObject("promptFeedback")?.optString("blockReason").orEmpty()
        return if (reason.isNotEmpty()) "Gemini did not answer that (blocked: $reason)." else "Gemini sent no answer. Try again."
    }

    /** One streamed response: the text so far, the model's parts, any tool calls, and the finish reason. */
    private class Streamed(
        val text: String,
        val parts: JSONArray,
        val calls: List<JSONObject>,
        val finishReason: String
    )

    /**
     * Calls streamGenerateContent with server-sent events. Text goes to [onText] as it arrives, so the chat
     * shows the answer being written instead of a blank wait. Tool calls and usage come from the same stream,
     * so the tool loop behaves exactly as it did with the non-streaming call.
     */
    private suspend fun stream(
        apiKey: String,
        model: String,
        body: String,
        onText: suspend (String) -> Unit
    ): Streamed {
        val conn = (URL("$BASE$model:streamGenerateContent?alt=sse").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = 90_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Accept", "text/event-stream")
            setRequestProperty("x-goog-api-key", apiKey)
        }
        try {
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            if (code !in 200..299) {
                val errText = conn.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                val message = describeError(code, errText, model)
                UsageStore.recordFailure(if (code == 429) message else null)
                throw HttpFailure(message)
            }
            val text = StringBuilder()
            val parts = JSONArray()
            val calls = ArrayList<JSONObject>()
            var finish = ""
            var usage: JSONObject? = null
            conn.inputStream.bufferedReader().use { reader ->
                while (true) {
                    val line = reader.readLine() ?: break
                    if (!line.startsWith("data:")) continue
                    val payload = line.removePrefix("data:").trim()
                    if (payload.isEmpty() || payload == "[DONE]") continue
                    val chunk = try {
                        JSONObject(payload)
                    } catch (e: Exception) {
                        continue
                    }
                    chunk.optJSONObject("usageMetadata")?.let { usage = it }
                    chunk.optJSONObject("promptFeedback")?.optString("blockReason")?.takeIf { it.isNotEmpty() }?.let {
                        throw HttpFailure("Gemini did not answer that (blocked: $it).")
                    }
                    val candidate = chunk.optJSONArray("candidates")?.optJSONObject(0) ?: continue
                    candidate.optString("finishReason").takeIf { it.isNotEmpty() }?.let { finish = it }
                    val chunkParts = candidate.optJSONObject("content")?.optJSONArray("parts") ?: continue
                    var grew = false
                    for (i in 0 until chunkParts.length()) {
                        val p = chunkParts.getJSONObject(i)
                        parts.put(p)
                        val fc = p.optJSONObject("functionCall")
                        if (fc != null) {
                            calls += fc
                        } else if (!p.optBoolean("thought", false)) {
                            val piece = p.optString("text")
                            if (piece.isNotEmpty()) {
                                text.append(piece)
                                grew = true
                            }
                        }
                    }
                    if (grew) onText(text.toString())
                }
            }
            UsageStore.recordSuccess(model, usage)
            return Streamed(text.toString(), parts, calls, finish)
        } finally {
            conn.disconnect()
        }
    }

    private fun describeError(code: Int, body: String, model: String): String {
        val err = try { JSONObject(body).optJSONObject("error") } catch (e: Exception) { null }
        val apiMsg = err?.optString("message").orEmpty()
        val status = err?.optString("status").orEmpty()
        val detail = apiMsg.replace(Regex("\\s+"), " ").take(160)
        return when {
            code == 400 && (apiMsg.contains("API key", ignoreCase = true) || apiMsg.contains("API_KEY")) ->
                "Gemini rejected the API key. Check it in Settings."
            code == 401 || code == 403 ->
                "Gemini refused the key or this model is not allowed for it (HTTP $code). Check the key and model in Settings."
            code == 413 -> "That is too big for Gemini to take in one request. Try a shorter voice note or a smaller image."
            code == 404 -> "Gemini does not know the model \"$model\". Change the model name in Settings."
            code == 429 -> UsageStore.quotaMessage(body, model)
            code == 400 -> "Gemini could not handle that request" + if (detail.isNotEmpty()) ": $detail" else " (HTTP 400)."
            code >= 500 -> "Gemini is having problems right now (HTTP $code). Try again soon."
            else -> "Gemini returned HTTP $code" + if (status.isNotEmpty()) " ($status)." else "."
        }
    }
}
