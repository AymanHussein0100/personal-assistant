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
    data class Failure(val message: String) : GeminiResult()
}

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

    fun systemPrompt(now: Date = Date()): String {
        val tz = TimeZone.getDefault()
        val fmt = SimpleDateFormat("EEEE yyyy-MM-dd HH:mm", Locale.US).apply { timeZone = tz }
        return """
You are Personal Assistant, a small assistant inside an Android app on the user's phone.
Language: answer in the language the user writes. If he writes Arabic (or Arabic in Latin letters), answer in casual Egyptian Arabic. Otherwise answer in English.
Style: short, like a chat message. No headings, no long lists, no markdown.
You can act only through your tools: set_alarm, open_app, create_calendar_event. Never say you did something unless a tool result confirms it.
- set_alarm only opens the Clock app's alarm screen with the time filled in. The user must still tap save there. Say that.
- create_calendar_event only prepares an event. A card appears in the chat and the user must tap Add. Say that. Do not say it was added.
- open_app opens an installed app by name or package.
If the user asks for something you have no tool for (sending messages, calls, browsing the web, reading screens, files, photos, other reminders), say plainly that you cannot do that yet. Do not pretend.
If a needed detail is missing or unclear (such as the time), ask one short question instead of guessing.
You cannot see images, voice notes or files in this version.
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
        return JSONArray().put(JSONObject().put("functionDeclarations", JSONArray().put(alarm).put(open).put(cal)))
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
        onTool: suspend (name: String, args: JSONObject) -> JSONObject
    ): GeminiResult {
        if (!Regex("[A-Za-z0-9._-]{2,60}").matches(model)) return GeminiResult.Failure("The model name in Settings is not valid.")
        val contents = JSONArray()
        for (t in history) {
            contents.put(JSONObject().put("role", t.role).put("parts", JSONArray().put(JSONObject().put("text", t.text))))
        }
        contents.put(JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", userText))))
        val system = JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemPrompt())))
        return try {
            var rounds = 0
            while (rounds < MAX_ROUNDS) {
                rounds++
                val body = JSONObject()
                    .put("systemInstruction", system)
                    .put("contents", contents)
                    .put("tools", tools())
                val resp = withContext(Dispatchers.IO) { post(apiKey, model, body.toString()) }
                val candidate = resp.optJSONArray("candidates")?.optJSONObject(0)
                    ?: return GeminiResult.Failure(blockedMessage(resp))
                val content = candidate.optJSONObject("content")
                val parts = content?.optJSONArray("parts")
                if (parts == null || parts.length() == 0) {
                    return GeminiResult.Failure(
                        "Gemini sent an empty answer" + (candidate.optString("finishReason").takeIf { it.isNotEmpty() }?.let { " ($it)" } ?: "") + ". Try rephrasing."
                    )
                }
                val calls = ArrayList<JSONObject>()
                val text = StringBuilder()
                for (i in 0 until parts.length()) {
                    val p = parts.getJSONObject(i)
                    val fc = p.optJSONObject("functionCall")
                    if (fc != null) calls += fc
                    else if (!p.optBoolean("thought", false)) text.append(p.optString("text"))
                }
                if (calls.isEmpty()) {
                    val out = text.toString().trim()
                    return if (out.isEmpty()) GeminiResult.Failure("Gemini sent an empty answer. Try rephrasing.") else GeminiResult.Text(out)
                }
                // Keep the model's turn exactly as received (it can carry thought signatures), then answer its calls.
                contents.put(JSONObject().put("role", "model").put("parts", parts))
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
            GeminiResult.Failure("No internet connection, so I could not reach Gemini.")
        } catch (e: SocketTimeoutException) {
            GeminiResult.Failure("Gemini took too long to answer. Try again in a moment.")
        } catch (e: IOException) {
            GeminiResult.Failure("Network problem while talking to Gemini. Try again.")
        } catch (e: Exception) {
            GeminiResult.Failure("Something went wrong talking to Gemini (${e.javaClass.simpleName}).")
        }
    }

    private fun blockedMessage(resp: JSONObject): String {
        val reason = resp.optJSONObject("promptFeedback")?.optString("blockReason").orEmpty()
        return if (reason.isNotEmpty()) "Gemini did not answer that (blocked: $reason)." else "Gemini sent no answer. Try again."
    }

    private fun post(apiKey: String, model: String, body: String): JSONObject {
        val conn = (URL("$BASE$model:generateContent").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = 60_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("x-goog-api-key", apiKey)
        }
        try {
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code in 200..299) {
                val json = JSONObject(text)
                UsageStore.recordSuccess(model, json.optJSONObject("usageMetadata"))
                return json
            }
            val message = describeError(code, text, model)
            UsageStore.recordFailure(if (code == 429) message else null)
            throw HttpFailure(message)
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
            code == 404 -> "Gemini does not know the model \"$model\". Change the model name in Settings."
            code == 429 -> UsageStore.quotaMessage(body, model)
            code == 400 -> "Gemini could not handle that request" + if (detail.isNotEmpty()) ": $detail" else " (HTTP 400)."
            code >= 500 -> "Gemini is having problems right now (HTTP $code). Try again soon."
            else -> "Gemini returned HTTP $code" + if (status.isNotEmpty()) " ($status)." else "."
        }
    }
}
