package com.aymanhussein.personalassistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What the app sends to Gemini before and after v1.0, measured in approximate tokens.
 * The numbers are printed so the release report can quote them; the asserts keep the rules honest.
 */
class PromptBudgetTest {

    private val markdown: String = javaClass.classLoader!!.getResource("rules.md")!!.readText()

    private val profile = Profile(
        name = "أيمن",
        work = "مطور أندرويد في شركة صغيرة",
        day = "بيشتغل من البيت، بيصحى متأخر، وبينام بعد نص الليل",
        tone = "مصري بسيط، ردود قصيرة، من غير رسميات",
        autoHandle = "لو طلب حاجة واضحة نفذها على طول",
        remember = "بيكره الرسايل الطويلة. معاذ صاحبه وبيلعبوا فالورانت. بيروح الجيم تلات مرات في الأسبوع."
    )

    private fun filled(): String = markdown
        .replace("{{NOW}}", "Thursday 2026-12-03 23:30")
        .replace("{{TZ}}", "Africa/Cairo")
        .replace("{{VERSION}}", "1.0")

    /** A plausible conversation: fifteen short exchanges, the same content in both versions. */
    private fun history(): List<Turn> = (1..20).map { i ->
        if (i % 2 == 1) Turn("user", "سؤال رقم $i عن الشغل واليوم، وكلام عادي شوية عن الخروجات.")
        else Turn("model", "رد قصير رقم $i، سطر أو اتنين على الأكثر.")
    }

    private val messages = mapOf(
        "greeting" to "صباح الخير",
        "alarm" to "صحيني 7 الصبح",
        "planning" to "عايز أخطط للويكند، حاجة قريبة من المترو ومش غالية، وفكرني بكرة"
    )

    /** v0.9 and earlier: whole rules file, whole profile, last ten turns. */
    private fun oldPrompt(message: String, history: List<Turn>): String =
        ProfileStore.block(profile) + "\n\n" + filled() + "\n\n" + history.takeLast(10).joinToString("\n") { it.text }

    /** v1.0: core rules plus the sections this message needs, a short card, six turns and a summary. */
    private fun newPrompt(message: String, history: List<Turn>, profileOn: Boolean): String {
        val (summary, recent) = PromptPlan.window(history)
        val instructions = PromptPlan.compose(
            markdown = filled(),
            message = message,
            profileCard = if (profileOn) ProfileStore.card(profile) else "",
            conversationSummary = summary
        )
        return instructions + "\n\n" + recent.joinToString("\n") { it.text }
    }

    @Test fun printsTheBudgetBeforeAndAfter() {
        val history = history()
        println("prompt budget, approximate tokens (chars/4)")
        println("case | before | after (profile off) | after (profile on)")
        for ((name, msg) in messages) {
            val before = PromptPlan.estimateTokens(oldPrompt(msg, history))
            val afterOff = PromptPlan.estimateTokens(newPrompt(msg, history, profileOn = false))
            val afterOn = PromptPlan.estimateTokens(newPrompt(msg, history, profileOn = true))
            println("$name | $before | $afterOff | $afterOn")
        }
        val card = ProfileStore.card(profile)
        println("profile card: ${card.length} chars, ${PromptPlan.estimateTokens(card)} tokens")
        println("full profile: ${ProfileStore.block(profile).length} chars")
        println("rules file: ${filled().length} chars")
        val (summary, recent) = PromptPlan.window(history)
        println("window: ${recent.size} turns sent, summary ${summary.length} chars")
        assertTrue(card.length <= 300)
        assertTrue(summary.length <= PromptPlan.SUMMARY_CHARS)
        assertEquals(6, recent.size)
    }

    @Test fun greetingCarriesNoToolSections() {
        val prompt = newPrompt("صباح الخير", history(), profileOn = false)
        assertFalse(prompt.contains("## set_alarm"))
        assertFalse(prompt.contains("## Tool loop"))
        assertTrue(prompt.contains("## Language and tone"))
        assertFalse(prompt.contains("About him"))
    }

    @Test fun anAlarmMessageCarriesOnlyTheAlarmSection() {
        val prompt = newPrompt("صحيني 7 الصبح", history(), profileOn = true)
        assertTrue(prompt.contains("## set_alarm"))
        assertTrue(prompt.contains("## Tool loop"))
        assertFalse(prompt.contains("## create_calendar_event"))
        assertFalse(prompt.contains("## read_screen"))
        assertTrue(prompt.contains("About him, short:"))
    }

    @Test fun theFullProfileNeverGoesEvenWhenHeAsksForIt() {
        for (msg in listOf("فكرني أشتري حاجة بكرة", "إيه اللي في البروفايل بتاعي؟", "what do you know about me, show my profile")) {
            val p = newPrompt(msg, history(), profileOn = true)
            assertTrue(p.contains("About him, short:"))
            assertFalse(p.contains("## About him"))
            assertFalse(p.contains("Handle without asking"))
            assertFalse(p.contains("Remember:"))
        }
    }

    @Test fun profileOffSendsNoProfileText() {
        val p = newPrompt("what is in my profile", history(), profileOn = false)
        assertFalse(p.contains("About him"))
    }

    @Test fun oldTurnsCollapseIntoAShortSummary() {
        val (summary, recent) = PromptPlan.window(history())
        assertTrue(summary.isNotBlank())
        assertTrue(summary.contains("he said"))
        assertTrue(recent.last().text.startsWith("رد قصير رقم 20"))
    }
}
