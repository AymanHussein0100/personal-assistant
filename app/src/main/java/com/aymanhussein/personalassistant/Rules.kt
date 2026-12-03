package com.aymanhussein.personalassistant

import android.content.Context
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * The assistant's instructions live in assets/rules.md so they can be tuned without touching Kotlin.
 * The file is read once and cached; the date and version placeholders are filled on every request.
 */
object Rules {
    private const val ASSET = "rules.md"

    @Volatile
    private var cached: String? = null

    fun template(context: Context): String {
        cached?.let { return it }
        val text = try {
            context.assets.open(ASSET).bufferedReader().use { it.readText() }
        } catch (e: Exception) {
            ""
        }
        cached = text
        return text
    }

    /** Pure substitution, so it can be checked by a unit test without Android. */
    fun fill(template: String, now: Date, tz: TimeZone, version: String): String {
        val fmt = SimpleDateFormat("EEEE yyyy-MM-dd HH:mm", Locale.US).apply { timeZone = tz }
        return template
            .replace("{{NOW}}", fmt.format(now))
            .replace("{{TZ}}", tz.id)
            .replace("{{VERSION}}", version)
    }

    /** The rules as sent to the model. Falls back to the built-in text if the asset is missing. */
    fun prompt(context: Context): String {
        val filled = fill(template(context), Date(), TimeZone.getDefault(), Updater.installedVersion(context))
        val rules = filled.ifBlank { GeminiClient.fallbackPrompt() }
        // The profile goes ahead of the rules so the assistant reads who it is talking to first.
        val profile = ProfileStore.promptBlock(context)
        return if (profile.isBlank()) rules else profile + "\n\n" + rules
    }
}
