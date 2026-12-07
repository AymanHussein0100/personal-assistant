package com.aymanhussein.personalassistant

import java.time.LocalDate
import java.util.Calendar

/**
 * What the offline command layer understood. No AI, no network, no Android classes, so every rule here is
 * covered by plain unit tests in Arabic and English.
 */
sealed class Local {
    /** A Clock-app alarm. [days] uses Calendar.SUNDAY..SATURDAY and is empty for a one-time alarm. */
    data class Alarm(val hour: Int, val minute: Int, val guessed: Boolean, val days: List<Int> = emptyList()) : Local()
    object AlarmNoTime : Local()

    /**
     * [repeat] is "" for once, "daily", "weekly:<Calendar day>" or "every:<minutes>". [lead] is how many minutes
     * from the event the reminder sits: positive before it, negative after it, 0 when it is the event itself.
     */
    data class Remind(val text: String, val at: Long, val repeat: String, val guessed: Boolean, val lead: Int = 0) : Local()
    data class RemindNoTime(val text: String) : Local()
    /** "5 minutes before" with no event time anywhere: [offset] is the phrase he used, for the reply. */
    data class RemindNoBaseTime(val offset: String) : Local()
    /** The event is closer than the offset, so the reminder time would already have gone by. */
    data class RemindPast(val text: String, val eventAt: Long, val lead: Int) : Local()
    object ListReminders : Local()
    data class CancelReminder(val number: Int?, val all: Boolean) : Local()

    data class Timer(val seconds: Int) : Local()
    object TimerNoDuration : Local()
    data class Stopwatch(val action: String) : Local()

    object Countdown : Local()
    data class SetEndDate(val date: LocalDate) : Local()

    data class ListAdd(val list: String?, val items: List<String>) : Local()
    data class ListShow(val list: String?) : Local()
    data class ListTick(val list: String?, val item: String) : Local()
    data class ListRemove(val list: String?, val item: String) : Local()
    data class ListClear(val list: String?, val onlyDone: Boolean) : Local()

    data class NoteAdd(val text: String) : Local()
    data class NoteSearch(val query: String) : Local()
    object NoteShow : Local()
    data class NoteDelete(val id: Int) : Local()

    object Help : Local()
}

/**
 * The same text in three forms of equal length, so a match found in one can be cut out of all of them:
 * [text] keeps the spelling and capital letters he typed, [fold] is lowercased for matching, and [norm]
 * also folds alef, yeh and ta-marbuta spellings together.
 */
class Span(raw: String) {
    var text: String = Nlu.fold(raw)
        private set
    var fold: String = text.lowercase()
        private set
    var norm: String = Nlu.mapNorm(fold)
        private set

    fun take(re: Regex): MatchResult? {
        val m = re.find(norm) ?: return null
        text = text.removeRange(m.range)
        fold = fold.removeRange(m.range)
        norm = norm.removeRange(m.range)
        return m
    }

    /** Like [take], but the match must start exactly at [pos]. */
    fun takeAt(pos: Int, re: Regex): MatchResult? {
        if (pos < 0 || pos > norm.length) return null
        val m = re.find(norm.substring(pos)) ?: return null
        if (m.range.first != 0) return null
        val r = pos until pos + m.value.length
        text = text.removeRange(r)
        fold = fold.removeRange(r)
        norm = norm.removeRange(r)
        return m
    }

    fun has(re: Regex): Boolean = re.containsMatchIn(norm)

    /** The original-spelling text of a group inside a match found on [norm]. */
    fun slice(m: MatchResult, group: Int): String {
        val r = m.groups[group]?.range ?: return ""
        return text.substring(r.first, r.last + 1).trim()
    }
}

object Nlu {
    /** ASCII digits and plain punctuation, nothing removed, so positions stay aligned with what he typed. */
    fun fold(input: String): String {
        val sb = StringBuilder()
        for (ch in input.trim()) {
            when {
                ch in '\u0660'..'\u0669' -> sb.append('0' + (ch - '\u0660'))
                ch in '\u06F0'..'\u06F9' -> sb.append('0' + (ch - '\u06F0'))
                ch == '\u060C' || ch == '\u061F' || ch == '\u061B' -> sb.append(' ')
                ch == '\u2019' || ch == '\u2018' -> sb.append('\'')
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    /** For text that is shown back: no diacritics, no tatweel. */
    fun plain(s: String): String = s.filter { it !in '\u064B'..'\u0652' && it != '\u0640' }

    /** Same length as [folded]: one spelling for alef, yeh and ta-marbuta. */
    fun mapNorm(folded: String): String {
        val sb = StringBuilder(folded.length)
        for (ch in folded) {
            sb.append(
                when (ch) {
                    '\u0623', '\u0625', '\u0622' -> '\u0627'
                    '\u0649' -> '\u064A'
                    '\u0629' -> '\u0647'
                    else -> ch
                }
            )
        }
        return sb.toString()
    }

    fun hasArabic(text: String): Boolean = text.any { it in '\u0600'..'\u06FF' }

    // Word edges that also work for Arabic letters.
    private const val W0 = "(?<![\\p{L}\\d])"
    private const val W1 = "(?![\\p{L}\\d])"

    private fun rx(p: String) = Regex(p, RegexOption.IGNORE_CASE)

    // ---- weekdays ----

    private val dayNamesEn = listOf(
        "sunday" to Calendar.SUNDAY, "monday" to Calendar.MONDAY, "tuesday" to Calendar.TUESDAY,
        "wednesday" to Calendar.WEDNESDAY, "thursday" to Calendar.THURSDAY, "friday" to Calendar.FRIDAY,
        "saturday" to Calendar.SATURDAY
    )
    private val dayNamesAr = listOf(
        "احد" to Calendar.SUNDAY, "اتنين" to Calendar.MONDAY, "اثنين" to Calendar.MONDAY,
        "تلات" to Calendar.TUESDAY, "ثلاث" to Calendar.TUESDAY, "اربع" to Calendar.WEDNESDAY,
        "خميس" to Calendar.THURSDAY, "جمعه" to Calendar.FRIDAY, "سبت" to Calendar.SATURDAY
    )
    private val dayEnRe = dayNamesEn.joinToString("|") { it.first }
    private val dayArRe = dayNamesAr.joinToString("|") { it.first }

    private fun dayOf(word: String): Int? {
        dayNamesEn.firstOrNull { word.startsWith(it.first) }?.let { return it.second }
        val w = word.removePrefix("ال")
        dayNamesAr.firstOrNull { w.startsWith(it.first) }?.let { return it.second }
        return null
    }

    // ---- durations ----

    private val numWords = mapOf(
        "one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5, "six" to 6, "seven" to 7, "eight" to 8,
        "nine" to 9, "ten" to 10, "fifteen" to 15, "twenty" to 20, "thirty" to 30, "forty" to 40, "sixty" to 60,
        "واحد" to 1, "تلات" to 3, "ثلاث" to 3, "تلاته" to 3, "ثلاثه" to 3, "اربع" to 4, "اربعه" to 4,
        "خمس" to 5, "خمسه" to 5, "ست" to 6, "سته" to 6, "سبع" to 7, "سبعه" to 7, "تمن" to 8, "تمانيه" to 8,
        "ثمان" to 8, "ثمانيه" to 8, "تسع" to 9, "تسعه" to 9, "عشر" to 10, "عشره" to 10, "خمستاشر" to 15,
        "عشرين" to 20, "تلاتين" to 30, "ثلاثين" to 30, "اربعين" to 40
    )
    private val numWordRe = numWords.keys.sortedByDescending { it.length }.joinToString("|")
    private const val UNIT = "(seconds?|secs?|minutes?|mins?|hours?|hrs?|ثانيه|ثواني|ثوان|دقيقه|دقايق|دقائق|ساعه|ساعات)"
    private const val PRE = "(?:(?:in|after|for|within)\\s+|(?:بعد|لمده|لمدة|خلال|كل)\\s+)?"

    private fun unitSeconds(u: String): Int = when {
        u.startsWith("sec") || u.startsWith("ثان") || u.startsWith("ثوا") -> 1
        u.startsWith("min") || u.startsWith("دق") -> 60
        else -> 3600
    }

    /** Finds a length of time like "in 2 hours", "بعد ساعتين", "نص ساعة" and cuts it out. Returns seconds. */
    fun takeDuration(s: Span, allowBareUnit: Boolean = true): Int? {
        s.take(rx(PRE + W0 + "(\\d+(?:\\.\\d+)?)\\s*" + UNIT + W1))?.let {
            val n = it.groupValues[1].toDouble()
            val unit = it.groupValues[2]
            return (n * unitSeconds(unit)).toInt()
        }
        s.take(rx(PRE + W0 + "($numWordRe)\\s+" + UNIT + W1))?.let {
            return (numWords[it.groupValues[1]] ?: return null) * unitSeconds(it.groupValues[2])
        }
        val specials = listOf(
            "an hour and a half" to 5400, "ساعه و?نص" to 5400, "ساعه و?ربع" to 4500,
            "half an hour" to 1800, "half hour" to 1800, "(?:نص|نصف) ساعه" to 1800,
            "quarter of an hour" to 900, "quarter hour" to 900, "ربع ساعه" to 900, "(?:ثلث|تلت) ساعه" to 1200,
            "ساعتين" to 7200, "دقيقتين" to 120, "ثانيتين" to 2
        )
        for ((p, secs) in specials) {
            if (s.take(rx(PRE + W0 + p + W1)) != null) return secs
        }
        if (allowBareUnit) {
            val bare = listOf(
                "an hour" to 3600, "one hour" to 3600, "ساعه" to 3600, "a minute" to 60, "one minute" to 60,
                "دقيقه" to 60
            )
            for ((p, secs) in bare) {
                if (s.take(rx(PRE + W0 + p + W1)) != null) return secs
            }
        }
        return null
    }

    // ---- clock times ----

    data class Clock(val hour: Int, val minute: Int, val guessed: Boolean)

    private val pmWords = "pm|p\\.m\\.?|م|مساء|مساءا|العصر|عصرا|الضهر|ضهرا|الظهر|ظهرا|بالليل|الليل|ليلا|الليله|المغرب|العشاء|tonight|afternoon|evening"
    private val amWords = "am|a\\.m\\.?|ص|صباحا|الصبح|صباح|الفجر|فجرا|بالنهار|morning"
    private val clockFull = rx("(?:(?:at|@|الساعه|ساعه)\\s*)?$W0(\\d{1,2})\\s*[:.]\\s*(\\d{2})(?!\\d)")
    private val clockAt = rx("(?:(?:at|@|الساعه|ساعه)\\s*)(\\d{1,2})$W1(?!\\s*[:.]\\d)")
    private val clockPeriod = rx("$W0(\\d{1,2})\\s*(?:$pmWords|$amWords)$W1")

    private val pmLong = pmWords.replace("|م|", "|")
    private val amLong = amWords.replace("|ص|", "|")
    private val halfRe = Regex("^\\s*(?:و\\s*نص|ونص|and a half|and half)$W1")
    private val quarterRe = Regex("^\\s*(?:و\\s*ربع|وربع|and a quarter)$W1")
    private val toQuarterRe = Regex("^\\s*(?:الا ربع)$W1")

    /** Finds "at 5 pm", "الساعة ٧ الصبح", "6:30", "7 ونص" and cuts it out. */
    fun takeClock(s: Span, now: Calendar): Clock? {
        val m = s.take(clockFull) ?: s.take(clockAt) ?: s.take(clockPeriod) ?: return null
        val pos = m.range.first
        var hour = m.groupValues[1].toInt()
        var minute = m.groupValues.getOrNull(2)?.takeIf { it.isNotEmpty() }?.toInt() ?: 0
        if (s.takeAt(pos, halfRe) != null) minute = 30
        else if (s.takeAt(pos, quarterRe) != null) minute = 15
        else if (s.takeAt(pos, toQuarterRe) != null) { minute = 45; hour = (hour + 23) % 24 }
        if (hour > 23 || minute > 59) return null
        // The period word can be inside the match ("9 pm"), right after it, or anywhere in the sentence.
        var period: Boolean? = null
        if (rx("(?:$pmWords)$").containsMatchIn(m.value.trim())) period = true
        else if (rx("(?:$amWords)$").containsMatchIn(m.value.trim())) period = false
        if (period == null && s.takeAt(pos, rx("^\\s*(?:$pmWords)$W1")) != null) period = true
        else if (period == null && s.takeAt(pos, rx("^\\s*(?:$amWords)$W1")) != null) period = false
        if (period == null) {
            if (s.take(rx("$W0(?:$pmLong)$W1")) != null) period = true
            else if (s.take(rx("$W0(?:$amLong)$W1")) != null) period = false
        }
        if (hour > 12 || hour == 0) return Clock(hour, minute, false)
        return when (period) {
            true -> Clock(if (hour == 12) 12 else hour + 12, minute, false)
            false -> Clock(if (hour == 12) 0 else hour, minute, false)
            null -> Clock(hour, minute, true) // the caller picks the next time this hour comes around
        }
    }

    /** The next moment [c] happens after [now], on [dayOffset] days from today when given. */
    fun nextClockTime(c: Clock, now: Calendar, dayOffset: Int?): Long {
        fun at(h: Int, m: Int, plusDays: Int): Calendar = (now.clone() as Calendar).apply {
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            set(Calendar.HOUR_OF_DAY, h); set(Calendar.MINUTE, m)
            add(Calendar.DAY_OF_YEAR, plusDays)
        }
        val limit = now.timeInMillis + 5_000
        if (dayOffset != null) {
            val h = if (c.guessed) { // no am/pm and a specific day: the daytime reading
                if (c.hour in 1..6) c.hour + 12 else c.hour % 24
            } else c.hour
            return at(h, c.minute, dayOffset).timeInMillis
        }
        if (c.guessed) {
            val am = at(c.hour % 12, c.minute, 0).timeInMillis
            val pm = at(c.hour % 12 + 12, c.minute, 0).timeInMillis
            return listOf(am, pm).firstOrNull { it > limit } ?: at(c.hour % 12, c.minute, 1).timeInMillis
        }
        val today = at(c.hour, c.minute, 0).timeInMillis
        return if (today > limit) today else at(c.hour, c.minute, 1).timeInMillis
    }

    // ---- repeats and days ----

    private val repDailyRe = rx("$W0(?:every\\s*day|each\\s*day|daily|everyday|كل\\s*يوم|يوميا|كل\\s*صبح|كل\\s*ليله)$W1")
    private val repWeeklyDayEn = rx("$W0(?:every|each)\\s*($dayEnRe)$W1")
    private val repWeeklyDayAr = rx("${W0}كل\\s*(?:يوم\\s*)?((?:ال)?(?:$dayArRe)(?:اء)?)$W1")
    private val repWeekRe = rx("$W0(?:every\\s*week|weekly|كل\\s*اسبوع|اسبوعيا)$W1")
    private val repEveryRe = rx("$W0(?:every|each|كل)\\s*(\\d+|$numWordRe)?\\s*$UNIT$W1")

    /** Returns "daily", "weekly:<day>", "weekly:" (same weekday as the first fire), "every:<minutes>" or null. */
    fun takeRepeat(s: Span): String? {
        s.take(repWeeklyDayEn)?.let { return "weekly:" + (dayOf(it.groupValues[1]) ?: return null) }
        s.take(repWeeklyDayAr)?.let { return "weekly:" + (dayOf(it.groupValues[1]) ?: return null) }
        s.take(repWeekRe)?.let { return "weekly:" }
        s.take(repDailyRe)?.let { return "daily" }
        s.take(repEveryRe)?.let {
            val n = it.groupValues[1].let { g -> if (g.isEmpty()) 1 else g.toIntOrNull() ?: numWords[g] ?: 1 }
            val secs = unitSeconds(it.groupValues[2]) * n
            val minutes = secs / 60
            if (minutes >= 5) return "every:$minutes"
            return null
        }
        // "كل ساعتين"
        s.take(rx("${W0}كل\\s*ساعتين$W1"))?.let { return "every:120" }
        return null
    }

    private val tomorrowRe = rx("$W0(?:tomorrow|بكره|بكرا|بكرة|غدا)$W1")
    private val dayAfterRe = rx("$W0(?:day after tomorrow|بعد بكره|بعد بكرا)$W1")
    private val todayRe = rx("$W0(?:today|tonight|النهارده|النهارد|انهارده|اليوم|الليله)$W1")
    private val weekdayEn = rx("$W0(?:on|next|this)\\s*($dayEnRe)$W1")
    private val weekdayAr = rx("${W0}يوم\\s*((?:ال)?(?:$dayArRe)(?:اء)?)$W1")
    private val isoDateRe = rx("$W0(\\d{4})-(\\d{2})-(\\d{2})$W1")

    /** Days from today, from words like "tomorrow", "بكرة", "on monday", "يوم الخميس" or an ISO date. */
    fun takeDayOffset(s: Span, now: Calendar): Int? {
        s.take(dayAfterRe)?.let { return 2 }
        s.take(tomorrowRe)?.let { return 1 }
        s.take(isoDateRe)?.let {
            val d = runCatching { LocalDate.of(it.groupValues[1].toInt(), it.groupValues[2].toInt(), it.groupValues[3].toInt()) }.getOrNull()
                ?: return null
            val today = LocalDate.of(now.get(Calendar.YEAR), now.get(Calendar.MONTH) + 1, now.get(Calendar.DAY_OF_MONTH))
            return (d.toEpochDay() - today.toEpochDay()).toInt()
        }
        (s.take(weekdayEn) ?: s.take(weekdayAr))?.let {
            val dow = dayOf(it.groupValues[1]) ?: return null
            val diff = (dow - now.get(Calendar.DAY_OF_WEEK) + 7) % 7
            return diff // today counts when the time is still ahead; the caller bumps a week if not
        }
        s.take(todayRe)?.let { return 0 }
        return null
    }

    /** First fire time for a repeat rule, from a clock time. */
    fun firstWithRepeat(rule: String, c: Clock, now: Calendar): Long {
        fun on(dow: Int?): Long {
            val h = if (c.guessed) { if (c.hour in 1..6) c.hour + 12 else c.hour % 24 } else c.hour
            for (i in 0..7) {
                val cal = (now.clone() as Calendar).apply {
                    set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
                    set(Calendar.HOUR_OF_DAY, h); set(Calendar.MINUTE, c.minute)
                    add(Calendar.DAY_OF_YEAR, i)
                }
                if (cal.timeInMillis > now.timeInMillis + 5_000 && (dow == null || cal.get(Calendar.DAY_OF_WEEK) == dow)) return cal.timeInMillis
            }
            return now.timeInMillis + 86_400_000L
        }
        return when {
            rule == "daily" -> if (c.guessed) nextClockTime(c, now, null) else on(null)
            rule.startsWith("weekly:") -> on(rule.removePrefix("weekly:").toIntOrNull())
            else -> on(null)
        }
    }

    // ---- the parser ----

    private val remindWords = rx("$W0(?:remind(?:\\s*me)?|reminder|فكرني|فكرنى|ذكرني|افتكرني|فكرلي|ذكرلي)$W1")

    private fun clean(text: String): String =
        text.trim().trim('.', ',', '!', '?', '-', ':', ';', '"', '\'').trim()

    fun parse(raw: String, now: Calendar = Calendar.getInstance(), routineNames: Collection<String> = emptyList()): Local? {
        if (raw.isBlank()) return null
        val input = raw.trim()
        val s0 = Span(input)
        val n = s0.norm.trim()

        // Help
        if (Regex("^(?:help|what can you do|what do you do|commands|اوامر|الاوامر|مساعده|ساعدني|تعمل ايه|بتعمل ايه|ايه اللي تعرفه|تقدر تعمل ايه)\\s*[?!.]*$").containsMatchIn(n)) return Local.Help

        stopwatch(s0)?.let { return it }
        timer(Span(input))?.let { return it }
        countdown(Span(input), now)?.let { return it }
        Nlu2.budget(Span(input))?.let { return it }
        Nlu2.expense(Span(input))?.let { return it }
        Nlu2.routines(Span(input), routineNames)?.let { return it }
        reminder(Span(input), now)?.let { return it }
        notes(Span(input))?.let { return it }
        lists(Span(input))?.let { return it }
        Nlu2.rates(Span(input))?.let { return it }
        Nlu2.quick(Span(input))?.let { return it }
        Nlu2.convert(Span(input))?.let { return it }
        Nlu2.calc(Span(input))?.let { return it }
        alarm(input, now)?.let { return it }
        return Nlu2.open(Span(input))
    }

    private fun stopwatch(s: Span): Local? {
        if (!s.has(rx("(?:stop\\s*watch|ستوب\\s*وو?تش|ستوب\\s*واتش|كرونو|ساعه\\s*ايقاف)"))) return null
        val t = Regex("(?:stop\\s*watch|ستوب\\s*وو?تش|ستوب\\s*واتش|كرونو|ساعه\\s*ايقاف)").replace(s.norm, " ")
        val action = when {
            Regex("(?:lap|لاب)").containsMatchIn(t) -> "lap"
            Regex("(?:reset|clear|صفر|امسح)").containsMatchIn(t) -> "reset"
            Regex("(?:stop|pause|end|وقف|اوقف|خلص)").containsMatchIn(t) -> "stop"
            Regex("(?:start|begin|ابدا|ابدء|ابتدي|شغل|run)").containsMatchIn(t) -> "start"
            Regex("(?:how long|check|show|elapsed|كام|وريني|اعرض|شوف)").containsMatchIn(t) -> "show"
            else -> "toggle"
        }
        return Local.Stopwatch(action)
    }

    private fun timer(s: Span): Local? {
        if (!s.has(rx("$W0(?:timer|تايمر|مؤقت|موقت|عداد تنازلي|countdown timer)$W1"))) return null
        val secs = takeDuration(s, allowBareUnit = true)
        return if (secs != null && secs > 0) Local.Timer(secs) else Local.TimerNoDuration
    }

    private fun countdown(s: Span, now: Calendar): Local? {
        val t = s.norm
        val setWord = Regex("$W0(?:set|change|update|edit|make|غير|عدل|اظبط|حط|خلي)$W1").containsMatchIn(t)
        val target = Regex("(?:discharge|countdown|army|service end|تسريح|التسريح|سريح|الجيش|التجنيد|العداد)").containsMatchIn(t)
        val days = Regex("(?:days? left|days? remaining|how many days|باقي كام يوم|كام يوم باقي|ايام باقيه|كام يوم)").containsMatchIn(t)
        if (setWord && target) {
            val m = isoDateRe.find(t)
            if (m != null) {
                val d = runCatching { LocalDate.of(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt()) }.getOrNull()
                if (d != null) return Local.SetEndDate(d)
            }
        }
        if (target && !Regex("(?:remind|فكرني|ذكرني)").containsMatchIn(t)) return Local.Countdown
        if (days && Regex("(?:left|remaining|باقي|باقيه)").containsMatchIn(t) && !Regex("(?:remind|فكرني)").containsMatchIn(t)) return Local.Countdown
        return null
    }

    private fun reminder(s: Span, now: Calendar): Local? {
        val t = s.norm
        // Managing reminders
        if (Regex("^(?:show|list|see|view|اعرض|وريني|عرض|شوف)?\\s*(?:me\\s*)?(?:all\\s*)?(?:my\\s*)?(?:reminders|التذكيرات|تذكيراتي|التنبيهات)\\s*[?!.]*$").containsMatchIn(t.trim()) ||
            Regex("^what(?:'s| is| are)\\s*(?:my\\s*)?(?:reminders|upcoming reminders)").containsMatchIn(t.trim())
        ) return Local.ListReminders
        Regex("(?:cancel|delete|remove|clear|الغي|امسح|شيل|احذف)\\s*(?:all\\s*(?:my\\s*)?|كل\\s*)?(?:reminder|reminders|التذكير|تذكير|التذكيرات)\\s*#?(\\d+)?").find(t)?.let {
            val all = it.value.contains("all") || it.value.contains("كل") || it.value.contains("reminders") || it.value.contains("التذكيرات")
            val num = it.groupValues[1].toIntOrNull()
            return Local.CancelReminder(num, all && num == null)
        }
        Regex("(?:الغي|امسح|شيل|cancel)\\s*(?:التذكير|reminder)\\s*(?:رقم)?\\s*(\\d+)").find(t)?.let {
            return Local.CancelReminder(it.groupValues[1].toInt(), false)
        }

        val eventPhrase = Nlu2.isEventPhrase(s)
        if (s.take(remindWords) == null) return null

        val repeat = takeRepeat(s)
        var secs: Int? = null
        var clock: Clock? = null
        var day: Int? = null
        var lead = 0
        if (repeat == null || !repeat.startsWith("every:")) {
            // A clock time first, so "at 5 pm" is not mistaken for a length of time, and so "tonight" still
            // tells the clock it is the evening before the day word is cut out.
            clock = takeClock(s, now)
            day = takeDayOffset(s, now)
            // The offset is read after the clock, so "قبل الساعة 3 بـ5 دقايق" still finds its amount once the
            // time itself has been taken out. An offset only ever moves the event time; on its own it is not a
            // delay from now unless he said "after" with nothing to point at.
            val offset = Nlu2.takeOffset(s)
            when {
                offset != null && clock != null -> lead = if (offset.after) -offset.minutes else offset.minutes
                offset != null && offset.after && !offset.needsBase -> secs = offset.minutes * 60
                offset != null -> return Local.RemindNoBaseTime(offset.phrase)
                eventPhrase -> lead = 15
            }
            if (offset == null && clock == null && repeat == null) secs = takeDuration(s)
        }
        // leftover words that belong to the time phrase, not the message
        s.take(rx("^\\s*(?:to|that|about|اني|اني|ان|انو|اعمل|علشان|عشان)$W1"))
        var text = s.text
        text = plain(text).replace(Regex("\\s+"), " ")
        text = Regex("^\\s*(?:to|that|about|please|me|اني|ان|انو)\\s+", RegexOption.IGNORE_CASE).replace(text.trim(), "")
        text = Regex("\\s+(?:please|plz|لو سمحت)\\s*$", RegexOption.IGNORE_CASE).replace(text, "")
        text = Regex("^\\s*(?:at|on|in|for|الساعه|الساعة|يوم|بعد)\\s+", RegexOption.IGNORE_CASE).replace(text, "")
        text = Regex("\\s+(?:at|on|in|for|الساعه|الساعة|يوم|بعد)\\s*$", RegexOption.IGNORE_CASE).replace(text, "")
        text = Regex("^\\s*(?:من|of)\\s+(?=(?:الحدث|الايفنت|اللعبه|kingshot|\\p{L}))", RegexOption.IGNORE_CASE).replace(text, "")
        text = Regex("\\s+(?:ف|في|ع|على|علي|ب)\\s*$").replace(text, "")
        text = clean(text)

        val ms = now.timeInMillis
        val leadMs = lead * 60_000L
        if (lead != 0 && clock != null && (repeat == null || !repeat.startsWith("every:"))) {
            val label = text.ifEmpty { "Event" }
            if (repeat != null) {
                val rule = if (repeat == "weekly:") {
                    "weekly:" + if (day != null) ((now.get(Calendar.DAY_OF_WEEK) - 1 + day) % 7 + 1) else now.get(Calendar.DAY_OF_WEEK)
                } else repeat
                var ev = firstWithRepeat(rule, clock, now)
                var guard = 0
                while (ev - leadMs <= ms + 5_000 && guard++ < 10) ev = RepeatRule.next(ev, rule, ev)
                return Local.Remind(label, ev - leadMs, rule, clock.guessed, lead)
            }
            val ev = nextClockTime(clock, now, day)
            // Saying nothing would set a reminder for a moment that has already gone by, so say so instead.
            if (ev - leadMs <= ms + 5_000) return Local.RemindPast(label, ev, lead)
            return Local.Remind(label, ev - leadMs, "", clock.guessed && day == null, lead)
        }
        return when {
            repeat != null && repeat.startsWith("every:") -> {
                val mins = repeat.removePrefix("every:").toInt()
                Local.Remind(text.ifEmpty { "Reminder" }, ms + mins * 60_000L, repeat, false)
            }
            repeat != null -> {
                val c = clock ?: return Local.RemindNoTime(text)
                val rule = if (repeat == "weekly:") {
                    "weekly:" + if (day != null) ((now.get(Calendar.DAY_OF_WEEK) - 1 + day) % 7 + 1) else now.get(Calendar.DAY_OF_WEEK)
                } else repeat
                Local.Remind(text.ifEmpty { "Reminder" }, firstWithRepeat(rule, c, now), rule, c.guessed)
            }
            secs != null && secs > 0 -> Local.Remind(text.ifEmpty { "Reminder" }, ms + secs * 1000L, "", false)
            clock != null -> {
                var at = nextClockTime(clock, now, day)
                if (day != null && at <= ms + 5_000) at += 7 * 86_400_000L // "on monday" said on a Monday evening
                Local.Remind(text.ifEmpty { "Reminder" }, at, "", clock.guessed && day == null)
            }
            else -> Local.RemindNoTime(text)
        }
    }

    private fun splitItems(raw: String): List<String> =
        raw.split(Regex("\\s*(?:,|،|\\band\\b|\\s+و\\s+|\\+|\\n)\\s*", RegexOption.IGNORE_CASE))
            .map { clean(it) }.filter { it.isNotEmpty() }

    private fun listName(raw: String?): String? {
        var n = raw?.trim().orEmpty()
        n = Regex("^(?:the|my|our|ال|بتاعتي)\\s+", RegexOption.IGNORE_CASE).replace(n, "").trim()
        n = Regex("\\s+(?:list|todo|to-do|قايمه|لسته|ليسته)$", RegexOption.IGNORE_CASE).replace(n, "").trim()
        n = clean(n).lowercase()
        if (n.isEmpty() || n == "list" || n == "the" || n == "my") return null
        if (n == "task" || n == "tasks" || n == "todo" || n == "to-do" || n == "to do" || n == "مهام" || n == "المهام") return "tasks"
        return n
    }

    /** "show tasks" means the tasks list even when no name came before the word. */
    private fun named(name: String?, keyword: String): String? =
        listName(name) ?: if (keyword.lowercase() in setOf("tasks", "todo", "to-do")) "tasks" else null

    private const val LIST_AR = "(?:ال|ل)?(?:قايمه|قائمه|ليسته|لسته)"

    private fun lists(s: Span): Local? {
        val t = s.norm.trim()
        val f = s.fold.trim()
        fun g(m: MatchResult, i: Int) = s.slice(m, i)

        // add: "add milk and eggs to the shopping list"
        Regex("^(?:please\\s+)?(?:add|put|append)\\s+(.+?)\\s+(?:to|on|onto|into|in)\\s+(?:the\\s+|my\\s+|our\\s+)?(?:(.+?)\\s+)?(list|todo|to-do|tasks)\\s*[.!]*$").find(t)?.let {
            return Local.ListAdd(named(g(it, 2), it.groupValues[3]), splitItems(g(it, 1)))
        }
        Regex("^(?:please\\s+)?(?:add|new|create)\\s+(?:a\\s+)?(?:task|todo|to-do)\\s*[:\\-]?\\s*(.+)$").find(t)?.let {
            return Local.ListAdd("tasks", splitItems(g(it, 1)))
        }
        Regex("^(?:ضيف|اضيف|زود|حط|سجل|اكتب)\\s+(.+?)\\s+(?:ل|ف|في|ع|علي|الي|الي)?\\s*$LIST_AR\\s*(.*)$").find(t)?.let {
            return Local.ListAdd(listName(g(it, 2)), splitItems(g(it, 1)))
        }
        Regex("^(?:ضيف|اضيف|زود|اعمل|سجل)\\s+(?:مهمه|مهمة)\\s*[:\\-]?\\s*(.+)$").find(t)?.let {
            return Local.ListAdd("tasks", splitItems(g(it, 1)))
        }

        // clear
        if (Regex("^(?:please\\s+)?(?:clear|remove|delete)\\s+(?:all\\s+)?(?:the\\s+|my\\s+)?(?:done|completed|finished|ticked)(?:\\s+items)?(?:\\s+(?:from|in|on)\\s+(?:the\\s+|my\\s+)?(?:.+?\\s+)?(?:list|todo))?$").containsMatchIn(t) ||
            Regex("^(?:امسح|شيل)\\s+(?:اللي|الي|ال)\\s*(?:خلص|خلصان|اتعمل)").containsMatchIn(t)
        ) return Local.ListClear(null, true)
        Regex("^(?:please\\s+)?(?:clear|empty|wipe|delete)\\s+(?:the\\s+|my\\s+|our\\s+)?(?:(.+?)\\s+)?(list|todo|tasks)\\s*[.!]*$").find(t)?.let {
            return Local.ListClear(named(g(it, 1), it.groupValues[2]), false)
        }
        Regex("^(?:امسح|فضي|افضي|احذف|امسحلي)\\s*$LIST_AR\\s*(.*)$").find(t)?.let {
            return Local.ListClear(listName(g(it, 1)), false)
        }

        // remove one item
        Regex("^(?:please\\s+)?(?:remove|delete|take off|drop)\\s+(.+?)\\s+(?:from|off)\\s+(?:the\\s+|my\\s+)?(?:(.+?)\\s+)?(?:list|todo|tasks)\\s*[.!]*$").find(t)?.let {
            return Local.ListRemove(listName(g(it, 2)), clean(g(it, 1)))
        }
        Regex("^(?:شيل|امسح|احذف|امسحلي|شيلي)\\s+(.+?)\\s+(?:من)\\s*$LIST_AR\\s*(.*)$").find(t)?.let {
            return Local.ListRemove(listName(g(it, 2)), clean(g(it, 1)))
        }

        // tick off
        Regex("^(?:please\\s+)?(?:tick(?:\\s+off)?|check\\s+off|cross\\s+off)\\s+(.+?)(?:\\s+(?:on|from|in)\\s+(?:the\\s+|my\\s+)?(?:(.+?)\\s+)?(?:list|todo|tasks))?\\s*[.!]*$").find(t)?.let {
            return Local.ListTick(listName(g(it, 2)), clean(g(it, 1)))
        }
        Regex("^(?:please\\s+)?(?:mark|finish|complete|done(?:\\s+with)?)\\s+(.+?)(?:\\s+as)?(?:\\s+done|\\s+complete|\\s+finished)?\\s+(?:on|from|in)\\s+(?:the\\s+|my\\s+)?(?:(.+?)\\s+)?(?:list|todo|tasks)\\s*[.!]*$").find(t)?.let {
            return Local.ListTick(listName(g(it, 2)), clean(g(it, 1)))
        }
        Regex("^(?:please\\s+)?(?:mark|finish|complete)\\s+(.+?)\\s+(?:as\\s+)?(?:done|complete|completed|finished)\\s*[.!]*$").find(t)?.let {
            return Local.ListTick(null, clean(g(it, 1)))
        }
        Regex("^(?:شطب|اشطب|شطبلي|علم\\s+علي|علمي\\s+علي)\\s+(.+?)(?:\\s+(?:من|ف|في)\\s*$LIST_AR\\s*(.*))?$").find(t)?.let {
            return Local.ListTick(listName(g(it, 2)), clean(g(it, 1)))
        }
        Regex("^(?:خلصت|خلص|تم|عملت|اشتريت)\\s+(.+?)\\s+(?:من|ف|في)\\s*$LIST_AR\\s*(.*)$").find(t)?.let {
            return Local.ListTick(listName(g(it, 2)), clean(g(it, 1)))
        }

        // show
        Regex("^(?:please\\s+)?(?:show|view|see|display|open|read|get)\\s*(?:me\\s*)?(?:the\\s+|my\\s+|our\\s+)?(?:(.+?)\\s+)?(list|todo|tasks)\\s*[?.!]*$").find(t)?.let {
            return Local.ListShow(named(g(it, 1), it.groupValues[2]))
        }
        Regex("^what(?:'s| is)\\s+on\\s+(?:the\\s+|my\\s+|our\\s+)?(?:(.+?)\\s+)?(?:list|todo)\\s*[?.!]*$").find(t)?.let {
            return Local.ListShow(listName(g(it, 1)))
        }
        Regex("^(?:the\\s+|my\\s+|our\\s+)?(?:(.+?)\\s+)?(list|tasks|todo|to-do)\\s*[?.!]*$").find(t)?.let {
            val name = g(it, 1)
            if (name.split(" ").size <= 2) return Local.ListShow(named(name, it.groupValues[2]))
        }
        Regex("^(?:اعرض|اعرضلي|وريني|عرض|اقرا|شوف|هاتلي)\\s*(?:لي)?\\s*$LIST_AR\\s*(.*)$").find(t)?.let {
            return Local.ListShow(listName(g(it, 1)))
        }
        Regex("^(?:فيه ايه|ايه اللي)\\s*(?:ف|في)\\s*$LIST_AR\\s*(.*?)\\s*[?]*$").find(t)?.let {
            return Local.ListShow(listName(g(it, 1)))
        }
        if (Regex("^(?:مهامي|المهام|قايمتي|ليستتي|لستتي|قايمه المهام)\\s*[?!.]*$").containsMatchIn(t)) {
            return Local.ListShow(if (t.contains("مهام")) "tasks" else null)
        }
        return null
    }

    private fun notes(s: Span): Local? {
        val t = s.norm.trim()
        fun g(m: MatchResult, i: Int) = s.slice(m, i)

        Regex("^(?:please\\s+)?(?:delete|remove)\\s+note\\s*#?\\s*(\\d+)\\s*$").find(t)?.let { return Local.NoteDelete(it.groupValues[1].toInt()) }
        Regex("^(?:امسح|شيل|احذف)\\s+(?:ال)?(?:ملاحظه|نوته|ملحوظه)\\s*(?:رقم)?\\s*#?(\\d+)\\s*$").find(t)?.let { return Local.NoteDelete(it.groupValues[1].toInt()) }

        Regex("^(?:please\\s+)?(?:search|find|look\\s+(?:up|through)|look)\\s*(?:in\\s+|through\\s+)?(?:my\\s+)?notes?\\s*(?:for|about|on)?\\s+(.+)$").find(t)?.let {
            return Local.NoteSearch(clean(g(it, 1)))
        }
        Regex("^(?:دور|ابحث|دورلي|لاقي|هات)\\s*(?:ف|في|عن)?\\s*(?:ال)?(?:نوتس|نوتات|ملاحظات|ملاحظاتي|نوتاتي)\\s*(?:عن|علي|بتاعه|فيها)?\\s+(.+)$").find(t)?.let {
            return Local.NoteSearch(clean(g(it, 1)))
        }
        Regex("^(?:what\\s+(?:did\\s+i\\s+write|notes\\s+do\\s+i\\s+have)\\s+(?:about|on)\\s+)(.+?)\\s*[?]*$").find(t)?.let {
            return Local.NoteSearch(clean(g(it, 1)))
        }

        if (Regex("^(?:please\\s+)?(?:show|list|see|view|open|display|read)?\\s*(?:me\\s*)?(?:all\\s*)?(?:my\\s*)?notes?\\s*[?.!]*$").containsMatchIn(t) ||
            Regex("^(?:اعرض|وريني|عرض|شوف|اقرا)?\\s*(?:ال)?(?:نوتس|نوتات|ملاحظات|ملاحظاتي|نوتاتي)\\s*[?.!]*$").containsMatchIn(t)
        ) return Local.NoteShow

        Regex("^(?:please\\s+)?(?:add|take|save|make|write|create|jot\\s+down|new)?\\s*(?:a\\s+|an\\s+)?(?:quick\\s+)?note\\s*(?:to\\s+self\\s*)?(?:that|about|:|-)?\\s*:?\\s*(.+)$").find(t)?.let {
            val body = clean(g(it, 1))
            if (body.isNotEmpty() && !Regex("^(?:to|on|in|from|for)\\s").containsMatchIn(t.substringAfter("note").trim())) return Local.NoteAdd(body)
        }
        Regex("^(?:اكتب|اكتبلي|سجل|سجلي|ضيف|احفظ|دون|دونلي)\\s*(?:لي|ليا)?\\s*(?:ملاحظه|نوته|ملحوظه)\\s*[:\\-]?\\s*(?:ان|اني|انو)?\\s*(.+)$").find(t)?.let {
            return Local.NoteAdd(clean(g(it, 1)))
        }
        Regex("^(?:ملاحظه|نوته|ملحوظه)\\s*[:\\-]\\s*(.+)$").find(t)?.let { return Local.NoteAdd(clean(g(it, 1))) }
        return null
    }

    private fun alarm(input: String, now: Calendar): Local? {
        val cmd = CommandParser.parse(input, now)
        return when (cmd) {
            is Command.SetAlarm -> {
                val s = Span(input)
                val rep = takeRepeat(s)
                val days = when {
                    rep == "daily" -> (1..7).toList()
                    rep != null && rep.startsWith("weekly:") -> listOfNotNull(rep.removePrefix("weekly:").toIntOrNull())
                    else -> emptyList()
                }
                Local.Alarm(cmd.hour, cmd.minute, cmd.guessedPeriod, days)
            }
            Command.AlarmWithoutTime -> Local.AlarmNoTime
            Command.Unknown -> null
        }
    }
}

/** Repeating reminders: what time comes next after one fired. */
object RepeatRule {
    fun next(prevAt: Long, rule: String, now: Long): Long {
        if (rule.isEmpty()) return prevAt
        if (rule.startsWith("every:")) {
            val step = (rule.removePrefix("every:").toLongOrNull() ?: 60L).coerceAtLeast(5) * 60_000L
            var t = prevAt + step
            if (t <= now) t += ((now - t) / step + 1) * step
            return t
        }
        val days = if (rule == "daily") 1 else 7
        val cal = Calendar.getInstance().apply { timeInMillis = prevAt }
        var guard = 0
        do {
            cal.add(Calendar.DAY_OF_YEAR, days)
            guard++
        } while (cal.timeInMillis <= now && guard < 4000)
        return cal.timeInMillis
    }
}
