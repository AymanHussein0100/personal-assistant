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

    private fun filled(context: Context): String {
        val text = fill(template(context), Date(), TimeZone.getDefault(), Updater.installedVersion(context))
        return text.ifBlank { GeminiClient.fallbackPrompt() }
    }

    /**
     * The rules as sent for one message: the core sections always, a tool's section only when that tool is in
     * play, and the profile only when he turned it on and the message needs it.
     */
    fun prompt(
        context: Context,
        message: String = "",
        media: Boolean = false,
        toolsInPlay: Set<String> = emptySet(),
        summary: String = ""
    ): String {
        val sending = SecureStore.profileSend(context)
        val profile = if (sending) ProfileStore.load(context) else Profile()
        val card = if (sending) ProfileStore.card(profile) else ""
        val full = if (sending) ProfileStore.block(profile) else ""
        return PromptPlan.compose(
            markdown = filled(context),
            message = message,
            toolsInPlay = toolsInPlay,
            profileCard = card,
            fullProfile = full,
            conversationSummary = summary,
            media = media
        )
    }

    /** Every tool section, added from the second round on, once a tool is actually being called. */
    fun toolSections(context: Context, media: Boolean = false): String =
        PromptPlan.toolOnly(filled(context), media)
}
