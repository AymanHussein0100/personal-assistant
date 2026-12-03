package com.aymanhussein.personalassistant

import java.util.Calendar

/** What the local command layer decided about a typed message. */
sealed class Command {
    /** A clear alarm request with a concrete time. */
    data class SetAlarm(val hour: Int, val minute: Int, val guessedPeriod: Boolean) : Command()

    /** Looks like an alarm request but no time could be read. */
    object AlarmWithoutTime : Command()

    /** Not something the local layer understands. */
    object Unknown : Command()
}

/** Tiny rule-based parser. No AI, no network: it only recognises alarm requests in Arabic and English. */
object CommandParser {

    private val alarmWords = listOf(
        "منبه", "المنبه", "نبهني", "نبهنى", "صحيني", "صحياني", "صحيلي", "صحني", "فوقني", "فوقنى",
        "alarm", "wake me", "wake up", "wakeup"
    )

    private val pmWords = listOf(
        "pm", "p.m", "م", "مساء", "مساءا", "العصر", "الضهر", "الظهر", "بالليل", "الليل", "المغرب", "العشاء"
    )
    private val amWords = listOf("am", "a.m", "ص", "صباحا", "الصبح", "صباح", "الفجر", "بالنهار")

    fun normalize(input: String): String {
        val sb = StringBuilder()
        for (ch in input.lowercase()) {
            when {
                ch in '\u0660'..'\u0669' -> sb.append('0' + (ch - '\u0660'))
                ch in '\u06F0'..'\u06F9' -> sb.append('0' + (ch - '\u06F0'))
                ch in '\u064B'..'\u0652' || ch == '\u0640' -> Unit // diacritics, tatweel
                ch == '\u0623' || ch == '\u0625' || ch == '\u0622' -> sb.append('\u0627')
                ch == '\u0649' -> sb.append('\u064A') // alef maqsura -> yeh, so "نبهنى" == "نبهني"
                ch == '\u0629' -> sb.append('\u0647')
                ch == '\u060C' || ch == '\u061F' -> sb.append(' ')
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    fun parse(input: String, now: Calendar = Calendar.getInstance()): Command {
        val text = normalize(input)
        val hasAlarmWord = alarmWords.any { text.contains(normalize(it)) }
        if (!hasAlarmWord) return Command.Unknown

        // "in 30 minutes" / "بعد 20 دقيقة" / "after 2 hours" / "بعد ساعتين"
        relative(text, now)?.let { return it }

        val clock = Regex("""(?<!\d)(\d{1,2})\s*[:.]\s*(\d{2})(?!\d)""").find(text)
        val hour: Int
        val minute: Int
        val tail: String
        if (clock != null) {
            hour = clock.groupValues[1].toInt()
            minute = clock.groupValues[2].toInt()
            tail = text.substring(clock.range.last + 1)
        } else {
            val bare = Regex("""(?<![\d:.])(\d{1,2})(?![\d:.])""").find(text)
                ?: return Command.AlarmWithoutTime
            hour = bare.groupValues[1].toInt()
            minute = 0
            tail = text.substring(bare.range.last + 1)
            // "half past" style: "7 ونص" / "7 and a half"
            if (Regex("""^\s*(و\s*نص|ونص|and a half|and half)""").containsMatchIn(tail)) {
                return finish(hour, 30, text, tail, now)
            }
            if (Regex("""^\s*(و\s*ربع|وربع|and a quarter)""").containsMatchIn(tail)) {
                return finish(hour, 15, text, tail, now)
            }
        }
        return finish(hour, minute, text, tail, now)
    }

    private fun finish(hour: Int, minute: Int, text: String, tail: String, now: Calendar): Command {
        if (hour > 23 || minute > 59) return Command.AlarmWithoutTime
        // Look at the words right after the number first, then anywhere in the sentence.
        val near = tail.take(14)
        val period = periodIn(near) ?: periodIn(text)
        if (hour > 12 || hour == 0) return Command.SetAlarm(hour, minute, false)
        return when (period) {
            Period.PM -> Command.SetAlarm(if (hour == 12) 12 else hour + 12, minute, false)
            Period.AM -> Command.SetAlarm(if (hour == 12) 0 else hour, minute, false)
            null -> {
                // No AM/PM given: pick the next time that hour comes around.
                val nowMinutes = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)
                val am = (hour % 12) * 60 + minute
                val pm = am + 12 * 60
                val pick = listOf(am, pm).firstOrNull { it > nowMinutes } ?: am
                Command.SetAlarm(pick / 60, pick % 60, true)
            }
        }
    }

    private enum class Period { AM, PM }

    private fun periodIn(s: String): Period? {
        val tokens = Regex("""[a-z.]+|[\u0600-\u06FF]+""").findAll(s).map { it.value }.toList()
        val pm = pmWords.map { normalize(it) }
        val am = amWords.map { normalize(it) }
        for (t in tokens) {
            if (t in pm) return Period.PM
            if (t in am) return Period.AM
        }
        return null
    }

    private fun relative(text: String, now: Calendar): Command? {
        val inEn = Regex("""(?:in|after)\s+(\d{1,3})\s*(minutes?|mins?|hours?|hrs?)""").find(text)
        val inAr = Regex("""بعد\s+(\d{1,3})\s*(دقيقه|دقايق|دقائق|ساعه|ساعات|ساعة)""").find(text)
        var minutes: Int? = null
        if (inEn != null) {
            val n = inEn.groupValues[1].toInt()
            minutes = if (inEn.groupValues[2].startsWith("h")) n * 60 else n
        } else if (inAr != null) {
            val n = inAr.groupValues[1].toInt()
            minutes = if (inAr.groupValues[2].startsWith("ساع")) n * 60 else n
        } else {
            when {
                Regex("""بعد\s+ساعتين""").containsMatchIn(text) -> minutes = 120
                Regex("""بعد\s+(نص|نصف)\s+ساعه""").containsMatchIn(text) -> minutes = 30
                Regex("""بعد\s+ساعه""").containsMatchIn(text) -> minutes = 60
                Regex("""(in|after) an hour""").containsMatchIn(text) -> minutes = 60
                Regex("""(in|after) half an hour""").containsMatchIn(text) -> minutes = 30
            }
        }
        if (minutes == null || minutes <= 0) return null
        val target = (now.clone() as Calendar).apply { add(Calendar.MINUTE, minutes) }
        return Command.SetAlarm(target.get(Calendar.HOUR_OF_DAY), target.get(Calendar.MINUTE), false)
    }

    fun format12h(hour: Int, minute: Int): String {
        val h12 = if (hour % 12 == 0) 12 else hour % 12
        val suffix = if (hour < 12) "AM" else "PM"
        return "%d:%02d %s".format(h12, minute, suffix)
    }
}
