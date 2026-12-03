package com.aymanhussein.personalassistant

import android.content.Context
import org.json.JSONObject
import java.io.File

/** What the user wrote about himself. Local only: one JSON file in the app's private storage. */
data class Profile(
    val name: String = "",
    val work: String = "",
    val day: String = "",
    val tone: String = "",
    val autoHandle: String = "",
    val remember: String = ""
) {
    val isEmpty: Boolean
        get() = listOf(name, work, day, tone, autoHandle, remember).all { it.isBlank() }
}

object ProfileStore {
    private const val FILE = "profile.json"

    /** Room for about 400 tokens. Beyond this the block is cut at a sentence, never mid-word. */
    private const val MAX_CHARS = 1500

    private fun file(context: Context) = File(context.filesDir, FILE)

    fun load(context: Context): Profile {
        val f = file(context)
        if (!f.exists()) return Profile()
        return try {
            val j = JSONObject(f.readText())
            Profile(
                name = j.optString("name"),
                work = j.optString("work"),
                day = j.optString("day"),
                tone = j.optString("tone"),
                autoHandle = j.optString("auto_handle"),
                remember = j.optString("remember")
            )
        } catch (e: Exception) {
            Profile()
        }
    }

    fun save(context: Context, p: Profile) {
        val j = JSONObject()
            .put("name", p.name.trim())
            .put("work", p.work.trim())
            .put("day", p.day.trim())
            .put("tone", p.tone.trim())
            .put("auto_handle", p.autoHandle.trim())
            .put("remember", p.remember.trim())
        try {
            file(context).writeText(j.toString())
        } catch (e: Exception) {
        }
    }

    fun clear(context: Context) {
        try {
            file(context).delete()
        } catch (e: Exception) {
        }
    }

    /**
     * The profile as a short block for the prompt, or "" when he has not filled anything in.
     * Pure apart from reading the file, so the truncation rule is easy to check.
     */
    fun block(p: Profile): String {
        if (p.isEmpty) return ""
        val lines = ArrayList<String>()
        if (p.name.isNotBlank()) lines += "Name: ${p.name.trim()}"
        if (p.work.isNotBlank()) lines += "What he does: ${p.work.trim()}"
        if (p.day.isNotBlank()) lines += "His usual day: ${p.day.trim()}"
        if (p.tone.isNotBlank()) lines += "How he likes to be spoken to: ${p.tone.trim()}"
        if (p.autoHandle.isNotBlank()) lines += "Handle without asking: ${p.autoHandle.trim()}"
        if (p.remember.isNotBlank()) lines += "Remember: ${p.remember.trim()}"
        val body = StringBuilder()
        for (line in lines) {
            val next = if (body.isEmpty()) line else "\n" + line
            if (body.length + next.length > MAX_CHARS) {
                val room = MAX_CHARS - body.length
                if (room > 40) {
                    val cut = line.take(room - 1)
                    val stop = maxOf(cut.lastIndexOf(". "), cut.lastIndexOf("، "), cut.lastIndexOf(" "))
                    body.append(if (body.isEmpty()) "" else "\n").append(cut.take(if (stop > 20) stop + 1 else cut.length)).append(" …")
                }
                break
            }
            body.append(next)
        }
        return "## About him\nHe wrote this himself. Use it quietly; never read it back to him.\n" + body.toString().trim()
    }

    fun promptBlock(context: Context): String = block(load(context))

    /** Room for the card: a few lines, never the whole profile. */
    private const val CARD_CHARS = 300

    /**
     * The short card that may travel with an ordinary message: who he is in one or two lines.
     * Everything longer stays on the phone unless he asks for it.
     */
    fun card(p: Profile): String {
        if (p.isEmpty) return ""
        val bits = ArrayList<String>()
        if (p.name.isNotBlank()) bits += p.name.trim()
        if (p.work.isNotBlank()) bits += "works as " + p.work.trim()
        if (p.tone.isNotBlank()) bits += "likes: " + p.tone.trim()
        if (p.day.isNotBlank()) bits += "usual day: " + p.day.trim()
        val head = "About him, short: "
        var body = bits.joinToString("; ")
        val room = CARD_CHARS - head.length
        if (body.length > room) {
            val cut = body.take(room - 1)
            val stop = maxOf(cut.lastIndexOf(". "), cut.lastIndexOf("، "), cut.lastIndexOf("; "), cut.lastIndexOf(" "))
            body = cut.take(if (stop > 20) stop else cut.length).trimEnd() + " …"
        }
        return head + body
    }

    fun cardFor(context: Context): String = card(load(context))
}
