package com.aymanhussein.personalassistant

import android.content.Context
import org.json.JSONObject
import java.time.Duration
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import kotlin.math.ceil

/** What this phone has counted for one model today. These are our own counts, not Google's. */
data class ModelUsage(val model: String, val requests: Int, val promptTokens: Long, val outputTokens: Long, val thoughtTokens: Long, val totalTokens: Long)

data class UsageToday(
    val day: String,
    val perModel: List<ModelUsage>,
    val failedRequests: Int,
    val quotaHits: Int,
    val lastQuotaNote: String?
) {
    val requests: Int get() = perModel.sumOf { it.requests }
    val promptTokens: Long get() = perModel.sumOf { it.promptTokens }
    val outputTokens: Long get() = perModel.sumOf { it.outputTokens }
    val thoughtTokens: Long get() = perModel.sumOf { it.thoughtTokens }
    val totalTokens: Long get() = perModel.sumOf { it.totalTokens }
}

/**
 * Local usage counters (plain preferences: they hold numbers only, no key and no message text).
 * They reset when the local date changes. Google exposes no "remaining quota" call, so none is faked.
 */
object UsageStore {
    private const val FILE = "usage"
    private var appContext: Context? = null

    fun attach(context: Context) {
        appContext = context.applicationContext
    }

    private fun today(): String = java.time.LocalDate.now().toString()

    private fun prefs() = appContext?.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    @Synchronized
    private fun load(): JSONObject {
        val p = prefs() ?: return JSONObject()
        val raw = p.getString("data", null)
        val obj = try { if (raw != null) JSONObject(raw) else JSONObject() } catch (e: Exception) { JSONObject() }
        if (obj.optString("day") != today()) {
            return JSONObject().put("day", today())
        }
        return obj
    }

    @Synchronized
    private fun save(obj: JSONObject) {
        prefs()?.edit()?.putString("data", obj.toString())?.apply()
    }

    @Synchronized
    fun recordSuccess(model: String, usage: JSONObject?) {
        val o = load()
        val models = o.optJSONObject("models") ?: JSONObject()
        val m = models.optJSONObject(model) ?: JSONObject()
        m.put("req", m.optInt("req") + 1)
        if (usage != null) {
            m.put("in", m.optLong("in") + usage.optLong("promptTokenCount"))
            m.put("out", m.optLong("out") + usage.optLong("candidatesTokenCount"))
            m.put("think", m.optLong("think") + usage.optLong("thoughtsTokenCount"))
            m.put("total", m.optLong("total") + usage.optLong("totalTokenCount"))
        }
        models.put(model, m)
        o.put("models", models)
        save(o)
    }

    @Synchronized
    fun recordFailure(quotaNote: String?) {
        val o = load()
        o.put("failed", o.optInt("failed") + 1)
        if (quotaNote != null) {
            o.put("quota", o.optInt("quota") + 1)
            o.put("quotaNote", quotaNote)
            o.put("quotaAt", ZonedDateTime.now().format(DateTimeFormatter.ofPattern("HH:mm")))
        }
        save(o)
    }

    @Synchronized
    fun snapshot(): UsageToday {
        val o = load()
        val models = o.optJSONObject("models") ?: JSONObject()
        val list = models.keys().asSequence().map { k ->
            val m = models.getJSONObject(k)
            ModelUsage(k, m.optInt("req"), m.optLong("in"), m.optLong("out"), m.optLong("think"), m.optLong("total"))
        }.sortedBy { it.model }.toList()
        val note = o.optString("quotaNote").takeIf { it.isNotEmpty() }?.let { n ->
            val at = o.optString("quotaAt")
            if (at.isNotEmpty()) "$n (seen at $at)" else n
        }
        return UsageToday(o.optString("day", today()), list, o.optInt("failed"), o.optInt("quota"), note)
    }

    // ---- 429 quota error parsing ----

    private val timeFmt = DateTimeFormatter.ofPattern("HH:mm")

    /** Next daily-quota reset: Google resets requests-per-day at midnight Pacific time. */
    fun nextPacificMidnight(now: ZonedDateTime): ZonedDateTime {
        val la = ZoneId.of("America/Los_Angeles")
        return now.withZoneSameInstant(la).toLocalDate().plusDays(1).atStartOfDay(la).withZoneSameInstant(now.zone)
    }

    private fun clock(t: ZonedDateTime, now: ZonedDateTime): String =
        if (t.toLocalDate() == now.toLocalDate()) t.format(timeFmt) else "tomorrow " + t.format(timeFmt)

    /** Turns a Gemini 429 body into one short readable line: which limit, and when it resets. */
    fun quotaMessage(body: String, model: String, now: ZonedDateTime = ZonedDateTime.now()): String {
        val err = try { JSONObject(body).optJSONObject("error") } catch (e: Exception) { null }
        val ids = StringBuilder()
        var retrySeconds: Double? = null
        val details = err?.optJSONArray("details")
        if (details != null) {
            for (i in 0 until details.length()) {
                val d = details.optJSONObject(i) ?: continue
                val v = d.optJSONArray("violations")
                if (v != null) for (j in 0 until v.length()) {
                    val x = v.optJSONObject(j) ?: continue
                    ids.append(x.optString("quotaId")).append(' ').append(x.optString("quotaMetric")).append(' ')
                }
                d.optString("retryDelay").takeIf { it.isNotEmpty() }?.let { s ->
                    retrySeconds = s.trim().removeSuffix("s").toDoubleOrNull() ?: retrySeconds
                }
            }
        }
        val msg = err?.optString("message").orEmpty()
        if (retrySeconds == null) {
            Regex("""retry in ([0-9.]+)\s*s""", RegexOption.IGNORE_CASE).find(msg)?.let { retrySeconds = it.groupValues[1].toDoubleOrNull() }
        }
        val idText = (ids.toString() + " " + msg).lowercase()
        val daily = idText.contains("perday") || idText.contains("per_day") || idText.contains("requests per day") || idText.contains("daily")
        val tokens = idText.contains("token")
        val perMinute = idText.contains("perminute") || idText.contains("per_minute") || idText.contains("per minute")
        val limit = when {
            daily -> "daily request limit"
            tokens && perMinute -> "per-minute token limit"
            tokens -> "token limit"
            perMinute -> "per-minute request limit"
            else -> "rate limit"
        }
        val reset = when {
            daily -> "Resets at " + clock(nextPacificMidnight(now), now) + " (your time)."
            retrySeconds != null -> {
                val secs = ceil(retrySeconds!!).toLong().coerceAtLeast(1)
                if (secs < 90) "Try again in about ${secs}s." else "Resets at " + clock(now.plus(Duration.ofSeconds(secs)), now) + "."
            }
            else -> "Google did not say when it resets. Try again later."
        }
        return "Quota used up: the $limit for $model. $reset"
    }
}

/** Free-tier numbers for the panel. Google's own docs do not publish per-model numbers, so these come from trackers. */
object FreeTier {
    const val CHECKED = "3 Dec 2026"
    const val USAGE_URL = "https://aistudio.google.com/usage"
    const val RATE_LIMIT_URL = "https://aistudio.google.com/docs/rate-limits"

    data class Limits(val perMinute: String, val perDay: String, val tokensPerMinute: String)

    private val known = mapOf(
        "gemini-4-hydrogen" to Limits("5", "20", "250,000"),
        "gemini-3.8-flash" to Limits("5", "20", "250,000"),
        "gemini-3.6-flash" to Limits("5", "20", "250,000"),
        "gemini-3.5-flash-lite" to Limits("10 to 15 (sources differ)", "500", "250,000"),
        "gemini-3.1-flash-lite" to Limits("10 to 15 (sources differ)", "500", "250,000")
    )

    fun forModel(model: String): Limits? = known[model]
}
