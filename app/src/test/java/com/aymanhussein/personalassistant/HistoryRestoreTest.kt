package com.aymanhussein.personalassistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoryRestoreTest {
    private fun user(id: Long, t: String, cloud: Boolean = false) = ChatMessage(id, t, fromUser = true, cloud = cloud)
    private fun local(id: Long, t: String) = ChatMessage(id, t, fromUser = false)
    private fun gemini(id: Long, t: String) = ChatMessage(id, t, fromUser = false, ai = true)

    private fun chat(): List<ChatMessage> {
        val l = ArrayList<ChatMessage>()
        var id = 1L
        // Local commands with private values, plenty of them so the older ones fall into the summary.
        repeat(12) { i ->
            l += user(id++, "spent ${900 + i} on secretclinic"); l += local(id++, "Logged ${900 + i} EGP")
            l += user(id++, "add task call lawyer about divorce $i"); l += local(id++, "Added task")
        }
        l += user(id++, "got paid 77777 salary"); l += local(id++, "Logged income")
        l += user(id++, "tell me a joke", cloud = true); l += gemini(id++, "Why did the chicken cross the road?")
        return l
    }

    @Test fun localCommandsAreNeverRestored() {
        val turns = HistoryRestore.build(chat())
        assertEquals(listOf("tell me a joke", "Why did the chicken cross the road?"), turns.map { it.text })
    }

    @Test fun nothingLocalReachesWhatGeminiWouldGet() {
        val turns = HistoryRestore.build(chat())
        // A next unrelated request: this is what the app sends as history and summary.
        val (summary, recent) = PromptPlan.window(turns, size = 1)
        val sent = summary + "\n" + recent.joinToString("\n") { it.text }
        for (secret in listOf("secretclinic", "lawyer", "divorce", "77777", "spent", "salary", "900")) {
            assertFalse("leaked: $secret", sent.contains(secret))
        }
        assertTrue(sent.contains("joke"))
    }

    @Test fun legacyMessagesWithoutTheFlagAreExcluded() {
        val old = ChatStore.decode("""[{"id":1,"text":"spent 50 food","user":true,"time":1,"ai":false},{"id":2,"text":"Logged","user":false,"time":2,"ai":false},{"id":3,"text":"hello","user":true,"time":3,"ai":false},{"id":4,"text":"hi there","user":false,"time":4,"ai":true}]""")
        assertTrue(HistoryRestore.build(old).isEmpty())
    }

    @Test fun flagSurvivesSaving() {
        val back = ChatStore.decode(ChatStore.encode(listOf(user(1, "q", cloud = true), user(2, "spent 5 food"))))
        assertTrue(back[0].cloud)
        assertFalse(back[1].cloud)
    }
}
