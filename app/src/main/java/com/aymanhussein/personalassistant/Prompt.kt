package com.aymanhussein.personalassistant

/**
 * Decides what actually goes to Gemini for one message. Plain Kotlin with no Android imports, so the
 * prompt size can be measured in a unit test without a phone.
 *
 * The rules file is split into sections. The core sections always go; a tool's section goes only when that
 * tool is plausibly in play, either because his words point at it or because the model already called it in
 * this turn. The profile is a short card, and only when he turned sending on.
 */
object PromptPlan {

    /** Sent with every message, whatever he says. */
    private val CORE = setOf(
        "Language and tone",
        "Read intent before acting",
        "Never claim what you did not do",
        "When you cannot do something",
        "Never"
    )

    /** Words that mean a tool is probably needed. Arabic and English, lowercase. */
    private val TOOL_WORDS = linkedMapOf(
        "set_alarm" to listOf("alarm", "wake me", "wake up at", "منبه", "الارم", "صحيني", "اصحيني", "أصحى"),
        "set_reminder" to listOf("remind", "reminder", "نبهني", "فكرني", "تذكير", "افتكرني", "فكرّني"),
        "create_calendar_event" to listOf(
            "calendar", "event", "meeting", "appointment", "موعد", "ميعاد", "اجتماع", "كالندر", "التقويم", "أجندة"
        ),
        "open_app" to listOf("open ", "افتح", "شغل ", "launch"),
        "read_screen" to listOf("screen", "شاشة", "الشاشه", "الشاشة", "اللي قدامي", "اللي على الشاشة")
    )

    /** Words that mean personal context helps. A greeting or a plain command has none of these. */
    private val PROFILE_WORDS = listOf(
        "my ", " me ", "me,", "i'm", "i am", "remind", "calendar", "schedule", "plan", "planning", "book ",
        "tomorrow", "tonight", "weekend", "day off", "ليا", "عني", "عندي", "معايا", "نبهني", "فكرني", "مواعيد",
        "ميعادي", "بكرة", "النهاردة", "النهارده", "خطة", "خطط", "يومي", "شغلي", "أنا", "انا "
    )

    /** Words that ask for the whole profile back, not a card. */
    private val FULL_PROFILE_WORDS = listOf(
        "profile", "بروفايل", "اللي كتبته", "اللي كتبت", "what do you know about me", "بتعرف عني",
        "بتعرف عني ايه", "بتعرف عني إيه", "remember about me", "ملفي"
    )

    /** Rough token count: English and Arabic both land near four characters per token. */
    fun estimateTokens(text: String): Int = if (text.isEmpty()) 0 else text.length / 4 + 1

    /** Splits the rules file on "## " headings. Returns the text before the first heading and the sections. */
    fun sections(markdown: String): Pair<String, List<Pair<String, String>>> {
        val preamble = StringBuilder()
        val out = ArrayList<Pair<String, String>>()
        var heading: String? = null
        val body = StringBuilder()
        fun flush() {
            val h = heading
            if (h != null) out += h to body.toString().trim()
            body.setLength(0)
        }
        for (line in markdown.lines()) {
            if (line.startsWith("## ")) {
                flush()
                heading = line.removePrefix("## ").trim()
            } else if (heading == null) {
                preamble.append(line).append("\n")
            } else {
                body.append(line).append("\n")
            }
        }
        flush()
        return preamble.toString().trim() to out
    }

    private fun hits(text: String, words: List<String>): Boolean {
        val low = " " + text.lowercase().replace(Regex("\\s+"), " ") + " "
        return words.any { low.contains(it) }
    }

    /** Which tools this message probably needs, judged from his words alone. */
    fun toolsFor(text: String): Set<String> =
        TOOL_WORDS.filterValues { words -> hits(text, words) }.keys.toSet()

    /** True when the message is the kind where who he is changes the answer. */
    fun needsProfile(text: String): Boolean = hits(text, PROFILE_WORDS)

    /** True when he is asking what the app knows about him. */
    fun wantsFullProfile(text: String): Boolean = hits(text, FULL_PROFILE_WORDS)

    /**
     * The instruction block for one message.
     * [profileCard] is the short card, [fullProfile] the whole thing (used only when he asks),
     * [conversationSummary] a few lines about older turns, [toolsInPlay] tools already called this turn.
     */
    fun compose(
        markdown: String,
        message: String,
        toolsInPlay: Set<String> = emptySet(),
        profileCard: String = "",
        fullProfile: String = "",
        conversationSummary: String = "",
        media: Boolean = false
    ): String {
        val (preamble, all) = sections(markdown)
        val tools = toolsFor(message) + toolsInPlay
        val sb = StringBuilder()
        if (preamble.isNotBlank()) sb.append(preamble).append("\n")
        val about = if (fullProfile.isNotBlank() && wantsFullProfile(message)) fullProfile else profileCard
        if (about.isNotBlank()) sb.append("\n").append(about).append("\n")
        if (conversationSummary.isNotBlank()) {
            sb.append("\n## Earlier in this chat\n").append(conversationSummary).append("\n")
        }
        for ((heading, body) in all) {
            val keep = heading in CORE ||
                heading in tools ||
                (heading == "Tool loop" && tools.isNotEmpty()) ||
                (heading == "Screen, voice, images" && (media || "read_screen" in tools))
            if (keep && body.isNotBlank()) sb.append("\n## ").append(heading).append("\n").append(body).append("\n")
        }
        return sb.toString().trim()
    }

    /** Only the tool sections, for the rounds after a tool has been called. */
    fun toolOnly(markdown: String, media: Boolean = false): String {
        val (_, all) = sections(markdown)
        val sb = StringBuilder()
        for ((heading, body) in all) {
            val keep = heading in TOOL_WORDS.keys || heading == "Tool loop" ||
                (heading == "Screen, voice, images" && media)
            if (keep && body.isNotBlank()) sb.append("\n## ").append(heading).append("\n").append(body).append("\n")
        }
        return sb.toString().trim()
    }

    /** How many turns go back to the model word for word. */
    const val WINDOW = 6

    /** How many older turns get folded into the summary. */
    private const val SUMMARY_TURNS = 12

    /** The summary never grows past this, so a long chat costs the same as a short one. */
    const val SUMMARY_CHARS = 600

    /** A few short lines for the turns that no longer fit in the window. Newest lines win. */
    fun summarize(turns: List<Turn>): String {
        val lines = ArrayList<String>()
        for (t in turns) {
            val text = t.text.replace(Regex("\\s+"), " ").trim()
            if (text.isEmpty()) continue
            lines += if (t.role == "user") "- he said: ${text.take(90)}" else "- you answered: ${text.take(70)}"
        }
        val kept = ArrayList<String>()
        var total = 0
        for (line in lines.asReversed()) {
            if (total + line.length + 1 > SUMMARY_CHARS) break
            kept.add(0, line)
            total += line.length + 1
        }
        return kept.joinToString("\n")
    }

    /** The turns to send, plus a summary of the ones that dropped out of the window. */
    fun window(history: List<Turn>, size: Int = WINDOW): Pair<String, List<Turn>> {
        if (history.size <= size) return "" to history
        val older = history.dropLast(size)
        val recent = history.takeLast(size)
        return summarize(older.takeLast(SUMMARY_TURNS)) to recent
    }
}
