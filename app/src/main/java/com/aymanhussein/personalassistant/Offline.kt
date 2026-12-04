package com.aymanhussein.personalassistant

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.provider.AlarmClock
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** What running one offline command produced: the reply, and the Android side effects the chat has to carry out. */
data class OfflineResult(
    val text: String,
    val intent: Intent? = null,
    val askNotifications: Boolean = false,
    /** Set to the time text when Android would only allow an approximate reminder. */
    val approximateAt: String? = null,
    val snack: String? = null
)

/**
 * Runs the commands the rule parser understood, on the phone, with nothing leaving it. Replies come back in
 * Arabic when the message was in Arabic, English otherwise.
 */
object Offline {

    fun isOnline(c: Context): Boolean {
        val cm = c.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
        val caps = try { cm.getNetworkCapabilities(cm.activeNetwork) } catch (e: SecurityException) { return true }
        return caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    }

    private fun t(ar: Boolean, en: String, arText: String) = if (ar) arText else en

    fun helpText(ar: Boolean): String = t(
        ar,
        "I work without internet. Try:\n" +
            "- remind me in an hour to call mom\n" +
            "- remind me every day at 7 to take my medicine\n" +
            "- wake me at 6:30 am (opens the Clock app), or every day at 6:30\n" +
            "- timer 10 minutes, start stopwatch, lap, stop stopwatch\n" +
            "- how many days until discharge\n" +
            "- add milk to the list, show the list, tick milk, clear the list\n" +
            "- add task call dad, show tasks\n" +
            "- note: the code is 4411, search notes for code\n" +
            "- show reminders, cancel reminder 2\n" +
            "Anything else goes to Gemini, only if you added a key and have internet.",
        "بشتغل من غير نت. جرب:\n" +
            "- فكرني بعد ساعة أكلم ماما\n" +
            "- فكرني كل يوم الساعة 7 آخد الدوا\n" +
            "- صحيني الساعة 6:30 الصبح (بيفتح تطبيق الساعة)، أو كل يوم 6:30\n" +
            "- تايمر 10 دقايق، ابدأ ستوب ووتش، لاب، وقف ستوب ووتش\n" +
            "- كام يوم باقي على التسريح\n" +
            "- ضيف لبن للقايمة، اعرض القايمة، شطب لبن، امسح القايمة\n" +
            "- ضيف مهمة أكلم بابا، مهامي\n" +
            "- اكتب ملاحظة: كود الباب 4411، دور في النوتس عن كود\n" +
            "- اعرض التذكيرات، الغي التذكير 2\n" +
            "أي حاجة تانية بتروح لـGemini، بس لو ضفت مفتاح وفيه نت."
    )

    private val timeFmt = SimpleDateFormat("HH:mm", Locale.US)
    private val dateFmt = SimpleDateFormat("EEE d MMM", Locale.US)

    fun whenText(at: Long, now: Long, ar: Boolean): String {
        val a = Calendar.getInstance().apply { timeInMillis = at }
        val n = Calendar.getInstance().apply { timeInMillis = now }
        val dayDiff = (a.get(Calendar.YEAR) * 366 + a.get(Calendar.DAY_OF_YEAR)) - (n.get(Calendar.YEAR) * 366 + n.get(Calendar.DAY_OF_YEAR))
        val time = timeFmt.format(Date(at))
        return when (dayDiff) {
            0 -> t(ar, "today $time", "النهاردة $time")
            1 -> t(ar, "tomorrow $time", "بكرة $time")
            else -> dateFmt.format(Date(at)) + " " + time
        }
    }

    private fun dayName(dow: Int, ar: Boolean): String {
        val en = listOf("", "Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday")
        val arNames = listOf("", "الأحد", "الاتنين", "التلات", "الأربع", "الخميس", "الجمعة", "السبت")
        return (if (ar) arNames else en).getOrElse(dow) { "" }
    }

    fun repeatText(rule: String, ar: Boolean): String = when {
        rule == "daily" -> t(ar, "every day", "كل يوم")
        rule.startsWith("weekly:") -> t(ar, "every ", "كل ") + dayName(rule.removePrefix("weekly:").toIntOrNull() ?: 0, ar)
        rule.startsWith("every:") -> t(ar, "every ", "كل ") + durationText((rule.removePrefix("every:").toIntOrNull() ?: 0) * 60, ar)
        else -> ""
    }

    fun durationText(secs: Int, ar: Boolean): String {
        val h = secs / 3600
        val m = secs % 3600 / 60
        val s = secs % 60
        val parts = ArrayList<String>()
        if (h > 0) parts += t(ar, "$h h", "$h ساعة")
        if (m > 0) parts += t(ar, "$m min", "$m دقيقة")
        if (s > 0 || parts.isEmpty()) parts += t(ar, "$s s", "$s ثانية")
        return parts.joinToString(if (ar) " و " else " ")
    }

    fun handle(c: Context, cmd: Local, ar: Boolean, now: Calendar = Calendar.getInstance()): OfflineResult = when (cmd) {
        is Local.Alarm -> alarm(c, cmd, ar)
        Local.AlarmNoTime -> OfflineResult(t(ar, c.getString(R.string.alarm_need_time), "ده شكله منبه بس مفهمتش الساعة كام. جرب: صحيني الساعة 7:30 الصبح."))
        is Local.Remind -> remind(c, cmd, ar, now.timeInMillis)
        is Local.RemindNoTime -> OfflineResult(
            t(
                ar,
                "When should I remind you? Try: remind me in an hour to call mom, or remind me every day at 7 to take my medicine.",
                "أفكرك امتى؟ جرب: فكرني بعد ساعة أكلم ماما، أو فكرني كل يوم الساعة 7 آخد الدوا."
            )
        )
        Local.ListReminders -> listReminders(c, ar, now.timeInMillis)
        is Local.CancelReminder -> cancelReminder(c, cmd, ar, now.timeInMillis)
        is Local.Timer -> timer(c, cmd, ar, now.timeInMillis)
        Local.TimerNoDuration -> OfflineResult(t(ar, "How long? Try: timer 10 minutes.", "لمدة قد إيه؟ جرب: تايمر 10 دقايق."))
        is Local.Stopwatch -> stopwatch(c, cmd, ar, now.timeInMillis)
        Local.Countdown -> countdown(c, ar)
        is Local.SetEndDate -> {
            Countdown.setEndDate(c, cmd.date)
            CountdownWidget.refresh(c)
            OfflineResult(t(ar, "End of service set to ${cmd.date}.\n", "اتحدد تاريخ التسريح ${cmd.date}.\n") + countdown(c, ar).text)
        }
        is Local.ListAdd -> listAdd(c, cmd, ar)
        is Local.ListShow -> listShow(c, cmd.list, ar)
        is Local.ListTick -> listTick(c, cmd, ar)
        is Local.ListRemove -> listRemove(c, cmd, ar)
        is Local.ListClear -> listClear(c, cmd, ar)
        is Local.NoteAdd -> noteAdd(c, cmd, ar, now.timeInMillis)
        is Local.NoteSearch -> noteSearch(c, cmd, ar)
        Local.NoteShow -> noteShow(c, ar)
        is Local.NoteDelete -> noteDelete(c, cmd, ar)
        Local.Help -> OfflineResult(helpText(ar))
    }

    // ---- alarms and reminders ----

    private fun alarm(c: Context, a: Local.Alarm, ar: Boolean): OfflineResult {
        val intent = DeviceActions.alarmIntent(c, a.hour, a.minute, null)
        if (a.days.isNotEmpty()) intent.putExtra(AlarmClock.EXTRA_DAYS, ArrayList(a.days))
        val label = CommandParser.format12h(a.hour, a.minute)
        val rep = when {
            a.days.size == 7 -> t(ar, ", every day", "، كل يوم")
            a.days.isNotEmpty() -> t(ar, ", every " + a.days.joinToString("/") { dayName(it, false) }, "، كل " + a.days.joinToString("/") { dayName(it, true) })
            else -> ""
        }
        val note = if (a.guessed) " " + t(ar, c.getString(R.string.alarm_guess_note), "افترضت أقرب ميعاد، لو قصدك التاني قول ص أو م.") else ""
        return OfflineResult(
            t(ar, "Opening the Clock app with an alarm for $label$rep. Confirm it there.", "بفتح تطبيق الساعة بمنبه $label$rep. أكد من هناك.") + note,
            intent = intent,
            snack = c.getString(R.string.snack_alarm_opened, label)
        )
    }

    private fun schedule(c: Context, at: Long, text: String, repeat: String): Pair<ReminderManager.Scheduled?, Boolean> {
        val item = ReminderStore.add(c, at, text, repeat)
        return try {
            ReminderManager.schedule(c, item) to ReminderReceiver.canPostNotifications(c)
        } catch (e: Exception) {
            ReminderStore.remove(c, item.id)
            null to ReminderReceiver.canPostNotifications(c)
        }
    }

    private fun remind(c: Context, r: Local.Remind, ar: Boolean, now: Long): OfflineResult {
        val (sched, notifOk) = schedule(c, r.at, r.text, r.repeat)
        if (sched == null) return OfflineResult(t(ar, "Android would not schedule that reminder.", "أندرويد رفض يجدول التذكير ده."))
        val whenT = whenText(r.at, now, ar)
        val rep = if (r.repeat.isNotEmpty()) " (" + repeatText(r.repeat, ar) + ")" else ""
        val sb = StringBuilder(t(ar, "Reminder set for $whenT$rep: ${r.text}", "ظبطت التذكير $whenT$rep: ${r.text}"))
        if (r.guessed) sb.append("\n").append(t(ar, "No am/pm given, so I picked the next time that hour comes around.", "مقلتش ص ولا م، فاخترت أقرب ميعاد."))
        if (!sched.exact) sb.append("\n").append(t(ar, c.getString(R.string.reminder_exact_missing, whenT), "أندرويد مش مسمحلي بميعاد دقيق، فممكن يتأخر كام دقيقة. فعّل \"المنبهات والتذكيرات\" للتطبيق من إعدادات أندرويد."))
        if (!notifOk) sb.append("\n").append(t(ar, c.getString(R.string.reminder_notifications_missing), "الإشعارات مقفولة للتطبيق، فالتذكير هيتضبط بس مش هيظهر حاجة. أندرويد هيسألك دلوقتي."))
        return OfflineResult(
            sb.toString(),
            askNotifications = !notifOk,
            approximateAt = if (!sched.exact) whenT else null,
            snack = if (sched.exact && notifOk) c.getString(R.string.snack_reminder_set, whenT) else null
        )
    }

    private fun upcoming(c: Context): List<ReminderStore.Item> = ReminderStore.all(c).sortedBy { it.at }

    private fun listReminders(c: Context, ar: Boolean, now: Long): OfflineResult {
        val items = upcoming(c)
        if (items.isEmpty()) return OfflineResult(t(ar, "No reminders waiting.", "مفيش تذكيرات مستنية."))
        val body = items.mapIndexed { i, it ->
            val rep = if (it.repeat.isNotEmpty()) " (" + repeatText(it.repeat, ar) + ")" else ""
            "${i + 1}. ${whenText(it.at, now, ar)}$rep: ${it.text}"
        }.joinToString("\n")
        return OfflineResult(t(ar, "Reminders:\n", "التذكيرات:\n") + body + "\n" + t(ar, "Say cancel reminder 1 to remove one.", "قول الغي التذكير 1 علشان تشيل واحد."))
    }

    private fun cancelReminder(c: Context, cmd: Local.CancelReminder, ar: Boolean, now: Long): OfflineResult {
        val items = upcoming(c)
        if (items.isEmpty()) return OfflineResult(t(ar, "No reminders to cancel.", "مفيش تذكيرات تتلغي."))
        if (cmd.all) {
            items.forEach { ReminderManager.cancel(c, it) }
            return OfflineResult(t(ar, "Cancelled all ${items.size} reminders.", "لغيت ${items.size} تذكير."))
        }
        val n = cmd.number
        if (n == null || n !in 1..items.size) {
            return OfflineResult(t(ar, "Which one? Say show reminders, then cancel reminder 1.", "أنهي واحد؟ قول اعرض التذكيرات وبعدين الغي التذكير 1."))
        }
        val it = items[n - 1]
        ReminderManager.cancel(c, it)
        return OfflineResult(t(ar, "Cancelled: ${it.text} (${whenText(it.at, now, false)}).", "لغيت: ${it.text} (${whenText(it.at, now, true)})."))
    }

    // ---- timer and stopwatch ----

    private fun timer(c: Context, tm: Local.Timer, ar: Boolean, now: Long): OfflineResult {
        val at = now + tm.seconds * 1000L
        val dur = durationText(tm.seconds, ar)
        val (sched, notifOk) = schedule(c, at, t(ar, "Timer finished: $dur", "التايمر خلص: $dur"), "")
        if (sched == null) return OfflineResult(t(ar, "Android would not start that timer.", "أندرويد رفض يشغل التايمر."))
        val sb = StringBuilder(t(ar, "Timer started for $dur. It rings at ${SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(at))}.", "شغلت تايمر $dur. هيرن الساعة ${SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(at))}."))
        if (!sched.exact) sb.append("\n").append(t(ar, "Android only allows an approximate time here, so it can be late by a few minutes. Allow \"Alarms & reminders\" for this app in Android settings.", "أندرويد مش مسمحلي بميعاد دقيق، فممكن يتأخر كام دقيقة. فعّل \"المنبهات والتذكيرات\" للتطبيق."))
        if (!notifOk) sb.append("\n").append(t(ar, "Notifications are off for this app, so nothing would appear. Android is asking now.", "الإشعارات مقفولة، فمش هيظهر حاجة. أندرويد هيسألك دلوقتي."))
        return OfflineResult(sb.toString(), askNotifications = !notifOk, approximateAt = if (!sched.exact) "timer" else null)
    }

    private fun stopwatch(c: Context, cmd: Local.Stopwatch, ar: Boolean, now: Long): OfflineResult {
        var s = OfflineStore.stopwatch(c)
        fun f(ms: Long) = StopwatchState.format(ms)
        val text: String
        when (cmd.action) {
            "start" -> {
                if (s.running) text = t(ar, "Already running: ${f(s.elapsed(now))}", "شغال بالفعل: ${f(s.elapsed(now))}")
                else {
                    s = if (s.accumulated > 0) s.start(now) else StopwatchState().start(now)
                    text = t(ar, "Stopwatch started.", "الستوب ووتش اشتغل.")
                }
            }
            "stop" -> {
                if (!s.running) text = t(ar, "It is not running. Last time: ${f(s.elapsed(now))}", "مش شغال. آخر وقت: ${f(s.elapsed(now))}")
                else {
                    s = s.stop(now)
                    text = t(ar, "Stopped at ${f(s.accumulated)}.", "وقفت على ${f(s.accumulated)}.") + lapsText(s, ar)
                }
            }
            "lap" -> {
                if (!s.running) text = t(ar, "Start the stopwatch first.", "ابدأ الستوب ووتش الأول.")
                else {
                    s = s.lap(now)
                    text = t(ar, "Lap ${s.laps.size}: ${f(s.laps.last())}", "لاب ${s.laps.size}: ${f(s.laps.last())}")
                }
            }
            "reset" -> {
                s = s.reset()
                text = t(ar, "Stopwatch reset.", "صفّرت الستوب ووتش.")
            }
            "show" -> text = showWatch(s, ar, now)
            else -> { // toggle
                if (!s.running && s.accumulated == 0L) {
                    s = s.start(now)
                    text = t(ar, "Stopwatch started.", "الستوب ووتش اشتغل.")
                } else text = showWatch(s, ar, now)
            }
        }
        OfflineStore.saveStopwatch(c, s)
        return OfflineResult(text)
    }

    private fun showWatch(s: StopwatchState, ar: Boolean, now: Long): String {
        val state = if (s.running) t(ar, "running", "شغال") else t(ar, "stopped", "واقف")
        return t(ar, "Stopwatch $state: ${StopwatchState.format(s.elapsed(now))}", "الستوب ووتش $state: ${StopwatchState.format(s.elapsed(now))}") + lapsText(s, ar)
    }

    private fun lapsText(s: StopwatchState, ar: Boolean): String =
        if (s.laps.isEmpty()) "" else "\n" + s.laps.mapIndexed { i, l -> t(ar, "Lap ", "لاب ") + (i + 1) + ": " + StopwatchState.format(l) }.joinToString("\n")

    // ---- countdown ----

    fun countdownText(left: Countdown.Left, end: LocalDate, ar: Boolean): String {
        if (left.days == 0L) return t(ar, "Today is the day. Service ends today ($end).", "النهاردة يوم التسريح ($end).")
        return t(
            ar,
            "${left.days} days left until $end.\n${left.weeks} weeks and ${left.weekDays} days.\n${left.periods} periods of ${Countdown.PERIOD_DAYS} days and ${left.periodDays} days.",
            "باقي ${left.days} يوم على التسريح ($end).\n${left.weeks} أسبوع و${left.weekDays} يوم.\n${left.periods} فترة من ${Countdown.PERIOD_DAYS} يوم + ${left.periodDays} يوم."
        )
    }

    private fun countdown(c: Context, ar: Boolean): OfflineResult {
        val end = Countdown.endDate(c)
        CountdownWidget.refresh(c)
        return OfflineResult(countdownText(Countdown.left(LocalDate.now(), end), end, ar))
    }

    // ---- lists ----

    private fun render(name: String, items: List<Entry>, ar: Boolean): String {
        val title = if (name == ListBook.DEFAULT) t(ar, "List", "القايمة") else if (name == "tasks") t(ar, "Tasks", "المهام") else name
        val open = items.count { !it.done }
        val body = items.mapIndexed { i, e -> "${i + 1}. ${if (e.done) "[x]" else "[ ]"} ${e.text}" }.joinToString("\n")
        return t(ar, "$title ($open open):\n$body", "$title ($open لسه):\n$body")
    }

    private fun listAdd(c: Context, cmd: Local.ListAdd, ar: Boolean): OfflineResult {
        if (cmd.items.isEmpty()) return OfflineResult(t(ar, "What should I add? Try: add milk to the list.", "أضيف إيه؟ جرب: ضيف لبن للقايمة."))
        val book = OfflineStore.lists(c)
        val name = book.add(cmd.list, cmd.items)
        OfflineStore.saveLists(c, book)
        return OfflineResult(t(ar, "Added ${cmd.items.joinToString(", ")}.\n", "ضفت ${cmd.items.joinToString("، ")}.\n") + render(name, book.lists[name]!!, ar))
    }

    private fun listShow(c: Context, list: String?, ar: Boolean): OfflineResult {
        val book = OfflineStore.lists(c)
        val names = if (list != null) listOf(list) else book.lists.keys.toList()
        val shown = names.filter { book.lists[it]?.isNotEmpty() == true }
        if (shown.isEmpty()) return OfflineResult(t(ar, "Nothing there yet. Try: add milk to the list.", "لسه فاضية. جرب: ضيف لبن للقايمة."))
        return OfflineResult(shown.joinToString("\n\n") { render(it, book.lists[it]!!, ar) })
    }

    private fun hitMessage(h: ListBook.Hit, query: String, ar: Boolean): String? = when (h) {
        ListBook.Hit.None -> t(ar, "I could not find \"$query\" on the list.", "مش لاقي \"$query\" في القايمة.")
        is ListBook.Hit.Many -> t(ar, "Which one: ${h.options.joinToString(", ")}?", "أنهي واحد: ${h.options.joinToString("، ")}؟")
        is ListBook.Hit.Found -> null
    }

    private fun listTick(c: Context, cmd: Local.ListTick, ar: Boolean): OfflineResult {
        val book = OfflineStore.lists(c)
        val h = book.find(cmd.list, cmd.item)
        hitMessage(h, cmd.item, ar)?.let { return OfflineResult(it) }
        h as ListBook.Hit.Found
        val e = book.tick(h)
        OfflineStore.saveLists(c, book)
        return OfflineResult(t(ar, "Ticked off ${e.text}.\n", "شطبت ${e.text}.\n") + render(h.list, book.lists[h.list]!!, ar))
    }

    private fun listRemove(c: Context, cmd: Local.ListRemove, ar: Boolean): OfflineResult {
        val book = OfflineStore.lists(c)
        val h = book.find(cmd.list, cmd.item)
        hitMessage(h, cmd.item, ar)?.let { return OfflineResult(it) }
        h as ListBook.Hit.Found
        val e = book.remove(h)
        val left = book.lists[h.list].orEmpty()
        if (left.isEmpty()) book.lists.remove(h.list)
        OfflineStore.saveLists(c, book)
        return OfflineResult(t(ar, "Removed ${e.text}.", "شيلت ${e.text}.") + if (left.isEmpty()) "" else "\n" + render(h.list, left, ar))
    }

    private fun listClear(c: Context, cmd: Local.ListClear, ar: Boolean): OfflineResult {
        val book = OfflineStore.lists(c)
        val n = book.clear(cmd.list, cmd.onlyDone)
        OfflineStore.saveLists(c, book)
        return OfflineResult(
            if (cmd.onlyDone) t(ar, "Cleared $n finished items.", "مسحت $n حاجة خلصانة.") else t(ar, "Cleared $n items.", "مسحت $n عنصر.")
        )
    }

    // ---- notes ----

    private fun noteLine(n: Note) = "#${n.id}  ${SimpleDateFormat("d MMM", Locale.US).format(Date(n.at))}  ${n.text}"

    private fun noteAdd(c: Context, cmd: Local.NoteAdd, ar: Boolean, now: Long): OfflineResult {
        val book = OfflineStore.notes(c)
        val n = book.add(cmd.text, now)
        OfflineStore.saveNotes(c, book)
        return OfflineResult(t(ar, "Saved note #${n.id}: ${n.text}", "حفظت ملاحظة #${n.id}: ${n.text}"))
    }

    private fun noteSearch(c: Context, cmd: Local.NoteSearch, ar: Boolean): OfflineResult {
        val found = OfflineStore.notes(c).search(cmd.query)
        if (found.isEmpty()) return OfflineResult(t(ar, "No note mentions \"${cmd.query}\".", "مفيش ملاحظة فيها \"${cmd.query}\"."))
        return OfflineResult(t(ar, "${found.size} found:\n", "لقيت ${found.size}:\n") + found.take(15).joinToString("\n") { noteLine(it) })
    }

    private fun noteShow(c: Context, ar: Boolean): OfflineResult {
        val all = OfflineStore.notes(c).notes.sortedByDescending { it.at }
        if (all.isEmpty()) return OfflineResult(t(ar, "No notes yet. Try: note: buy a charger.", "مفيش ملاحظات لسه. جرب: ملاحظة: اشتري شاحن."))
        val more = if (all.size > 15) "\n" + t(ar, "...and ${all.size - 15} older. Search to find them.", "...و${all.size - 15} أقدم. دور عليهم بالبحث.") else ""
        return OfflineResult(all.take(15).joinToString("\n") { noteLine(it) } + more)
    }

    private fun noteDelete(c: Context, cmd: Local.NoteDelete, ar: Boolean): OfflineResult {
        val book = OfflineStore.notes(c)
        val n = book.delete(cmd.id)
        OfflineStore.saveNotes(c, book)
        return OfflineResult(if (n == null) t(ar, "There is no note #${cmd.id}.", "مفيش ملاحظة #${cmd.id}.") else t(ar, "Deleted note #${n.id}.", "مسحت ملاحظة #${n.id}."))
    }
}
