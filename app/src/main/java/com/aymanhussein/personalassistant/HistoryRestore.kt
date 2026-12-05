package com.aymanhussein.personalassistant

/**
 * Rebuilds the AI conversation history from saved messages after a restart or a switch of conversation.
 * Only what already went to Gemini comes back: his messages marked [ChatMessage.cloud] and Gemini's own
 * replies to them. Commands the phone handled by itself, and anything saved before the flag existed, stay out.
 */
object HistoryRestore {
    fun build(messages: List<ChatMessage>, maxTurns: Int = 20): List<Turn> {
        val out = ArrayList<Turn>()
        var lastUserKept = false
        for (m in messages.takeLast(30)) {
            if (m.fromUser) {
                lastUserKept = m.cloud
                if (!m.cloud) continue
                when {
                    m.voice != null -> out += Turn("user", "[voice note]")
                    m.attachment?.isImage == true -> out += Turn("user", "[image] " + m.text)
                    m.text.isNotEmpty() -> out += Turn("user", m.text)
                    else -> lastUserKept = false
                }
            } else if (m.ai && m.text.isNotEmpty() && lastUserKept) {
                out += Turn("model", m.text)
                lastUserKept = false
            }
        }
        while (out.size > maxTurns) out.removeAt(0)
        return out
    }
}
