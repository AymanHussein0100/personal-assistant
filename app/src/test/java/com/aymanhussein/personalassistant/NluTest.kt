package com.aymanhussein.personalassistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.util.Calendar

class NluTest {
    /** Friday 4 December 2026, 13:00 local. */
    private fun now() = Calendar.getInstance().apply {
        clear(); set(2026, Calendar.DECEMBER, 4, 13, 0, 0)
    }

    private fun p(text: String): Local? = Nlu.parse(text, now())

    private fun at(ms: Long): Calendar = Calendar.getInstance().apply { timeInMillis = ms }

    private fun remind(text: String): Local.Remind {
        val r = p(text)
        assertTrue("expected a reminder for: $text but got $r", r is Local.Remind)
        return r as Local.Remind
    }

    private fun minutesAhead(r: Local.Remind) = (r.at - now().timeInMillis) / 60_000

    // ---- reminders ----

    @Test fun reminderInAnHourEnglish() {
        val r = remind("remind me in an hour to call mom")
        assertEquals(60, minutesAhead(r)); assertEquals("call mom", r.text); assertEquals("", r.repeat)
    }

    @Test fun reminderRelativeVariants() {
        assertEquals(30, minutesAhead(remind("remind me to drink water in 30 minutes")))
        assertEquals(120, minutesAhead(remind("remind me in 2 hours to stretch")))
        assertEquals(90, minutesAhead(remind("remind me in an hour and a half to eat")))
        assertEquals(30, minutesAhead(remind("remind me in half an hour")))
    }

    @Test fun reminderRelativeArabic() {
        val r = remind("فكرني بعد ساعة اكلم ماما")
        assertEquals(60, minutesAhead(r)); assertEquals("اكلم ماما", r.text)
        assertEquals(120, minutesAhead(remind("فكرني بعد ساعتين اشرب ميه")))
        assertEquals(20, minutesAhead(remind("فكرني بعد ٢٠ دقيقة")))
        assertEquals(30, minutesAhead(remind("فكرني بعد نص ساعة اطلع")))
        assertEquals(180, minutesAhead(remind("فكرني بعد تلات ساعات")))
    }

    @Test fun reminderAtClockTime() {
        val r = remind("remind me at 5 pm to buy bread")
        assertEquals(17, at(r.at).get(Calendar.HOUR_OF_DAY)); assertEquals("buy bread", r.text)
        val t = remind("remind me tomorrow at 9 am to call the bank")
        val c = at(t.at)
        assertEquals(5, c.get(Calendar.DAY_OF_MONTH)); assertEquals(9, c.get(Calendar.HOUR_OF_DAY))
        assertEquals("call the bank", t.text)
    }

    @Test fun reminderTomorrowArabic() {
        val r = remind("فكرني بكرة الساعة 9 الصبح اروح البنك")
        val c = at(r.at)
        assertEquals(5, c.get(Calendar.DAY_OF_MONTH)); assertEquals(9, c.get(Calendar.HOUR_OF_DAY))
        assertEquals("اروح البنك", r.text)
    }

    @Test fun reminderWithoutAmPmPicksNextOccurrence() {
        val r = remind("remind me at 5 to leave") // now is 13:00, so 17:00 today
        assertEquals(17, at(r.at).get(Calendar.HOUR_OF_DAY)); assertEquals(4, at(r.at).get(Calendar.DAY_OF_MONTH))
        assertTrue(r.guessed)
    }

    @Test fun reminderDailyEnglishAndArabic() {
        val r = remind("remind me every day at 7 am to take my medicine")
        assertEquals("daily", r.repeat); assertEquals(7, at(r.at).get(Calendar.HOUR_OF_DAY))
        assertEquals(5, at(r.at).get(Calendar.DAY_OF_MONTH)) // 7 am already passed today
        assertEquals("take my medicine", r.text)
        val a = remind("فكرني كل يوم الساعة 7 الصبح آخد الدوا")
        assertEquals("daily", a.repeat); assertEquals(7, at(a.at).get(Calendar.HOUR_OF_DAY))
        assertEquals("آخد الدوا", a.text)
    }

    @Test fun reminderWeeklyOnADay() {
        val r = remind("remind me every monday at 8 am to check the schedule")
        assertEquals("weekly:" + Calendar.MONDAY, r.repeat)
        val c = at(r.at)
        assertEquals(Calendar.MONDAY, c.get(Calendar.DAY_OF_WEEK)); assertEquals(8, c.get(Calendar.HOUR_OF_DAY))
        val a = remind("فكرني كل يوم الخميس الساعة 6 المغرب اتصل بالجوهري")
        assertEquals("weekly:" + Calendar.THURSDAY, a.repeat)
        assertEquals(18, at(a.at).get(Calendar.HOUR_OF_DAY))
    }

    @Test fun reminderEveryFewHours() {
        val r = remind("remind me every 2 hours to drink water")
        assertEquals("every:120", r.repeat); assertEquals(120, minutesAhead(r))
        assertEquals("every:120", remind("فكرني كل ساعتين اشرب ميه").repeat)
    }

    @Test fun reminderWithoutATimeAsks() {
        assertTrue(p("remind me to call mom") is Local.RemindNoTime)
        assertTrue(p("فكرني اكلم ماما") is Local.RemindNoTime)
    }

    @Test fun reminderManagement() {
        assertEquals(Local.ListReminders, p("show my reminders"))
        assertEquals(Local.ListReminders, p("اعرض التذكيرات"))
        assertEquals(Local.CancelReminder(2, false), p("cancel reminder 2"))
        assertEquals(Local.CancelReminder(null, true), p("cancel all reminders"))
        assertEquals(Local.CancelReminder(1, false), p("الغي التذكير 1"))
    }

    // ---- alarms ----

    @Test fun alarmStillWorksAndRepeats() {
        val a = p("wake me at 7 am") as Local.Alarm
        assertEquals(7, a.hour); assertTrue(a.days.isEmpty())
        val d = p("wake me every day at 6:30 am") as Local.Alarm
        assertEquals(6, d.hour); assertEquals(30, d.minute); assertEquals(7, d.days.size)
        val w = p("صحيني كل يوم الاتنين الساعة 6 الصبح") as Local.Alarm
        assertEquals(listOf(Calendar.MONDAY), w.days)
        assertTrue(p("نبهني الساعة") is Local.AlarmNoTime)
    }

    // ---- timer, stopwatch ----

    @Test fun timers() {
        assertEquals(Local.Timer(600), p("timer 10 minutes"))
        assertEquals(Local.Timer(90), p("set a timer for 90 seconds"))
        assertEquals(Local.Timer(3600), p("set a timer for an hour"))
        assertEquals(Local.Timer(600), p("تايمر 10 دقايق"))
        assertEquals(Local.Timer(7200), p("اعمل تايمر ساعتين"))
        assertEquals(Local.TimerNoDuration, p("set a timer"))
    }

    @Test fun stopwatch() {
        assertEquals(Local.Stopwatch("start"), p("start the stopwatch"))
        assertEquals(Local.Stopwatch("stop"), p("stop stopwatch"))
        assertEquals(Local.Stopwatch("lap"), p("stopwatch lap"))
        assertEquals(Local.Stopwatch("start"), p("ابدأ ستوب ووتش"))
        assertEquals(Local.Stopwatch("stop"), p("وقف الستوب ووتش"))
        assertEquals(Local.Stopwatch("toggle"), p("stopwatch"))
    }

    // ---- countdown ----

    @Test fun countdownQuestions() {
        assertEquals(Local.Countdown, p("how many days until discharge?"))
        assertEquals(Local.Countdown, p("army countdown"))
        assertEquals(Local.Countdown, p("كام يوم باقي على التسريح"))
        assertEquals(Local.Countdown, p("باقي كام يوم"))
        assertEquals(Local.SetEndDate(LocalDate.of(2027, 5, 20)), p("set discharge date 2027-05-20"))
    }

    @Test fun countdownMath() {
        val l = Countdown.left(LocalDate.of(2026, 12, 4), LocalDate.of(2027, 5, 15))
        assertEquals(162, l.days); assertEquals(23, l.weeks); assertEquals(1, l.weekDays)
        assertEquals(11, l.periods); assertEquals(8, l.periodDays)
        assertEquals(0, Countdown.left(LocalDate.of(2027, 6, 1), LocalDate.of(2027, 5, 15)).days)
    }

    // ---- lists ----

    @Test fun listAddEnglish() {
        assertEquals(Local.ListAdd(null, listOf("milk")), p("add milk to the list"))
        assertEquals(Local.ListAdd(null, listOf("milk", "eggs")), p("add milk and eggs to my list"))
        assertEquals(Local.ListAdd("shopping", listOf("bread")), p("add bread to the shopping list"))
        assertEquals(Local.ListAdd("tasks", listOf("call dad")), p("add task call dad"))
    }

    @Test fun listAddArabic() {
        assertEquals(Local.ListAdd(null, listOf("لبن")), p("ضيف لبن للقايمة"))
        assertEquals(Local.ListAdd(null, listOf("لبن")), p("ضيف لبن ع القايمة"))
        assertEquals(Local.ListAdd(null, listOf("لبن", "عيش")), p("ضيف لبن و عيش على القايمة"))
        assertEquals(Local.ListAdd("tasks", listOf("اكلم بابا")), p("ضيف مهمة اكلم بابا"))
    }

    @Test fun listShowTickRemoveClear() {
        assertEquals(Local.ListShow(null), p("show the list"))
        assertEquals(Local.ListShow(null), p("what's on the list?"))
        assertEquals(Local.ListShow("tasks"), p("show tasks"))
        assertEquals(Local.ListShow(null), p("اعرض القايمة"))
        assertEquals(Local.ListShow("tasks"), p("مهامي"))
        assertEquals(Local.ListTick(null, "milk"), p("tick milk"))
        assertEquals(Local.ListTick(null, "milk"), p("mark milk as done"))
        assertEquals(Local.ListTick(null, "لبن"), p("شطب لبن"))
        assertEquals(Local.ListTick(null, "لبن"), p("خلصت لبن من القايمة"))
        assertEquals(Local.ListRemove(null, "milk"), p("remove milk from the list"))
        assertEquals(Local.ListRemove(null, "لبن"), p("شيل لبن من القايمة"))
        assertEquals(Local.ListClear(null, false), p("clear the list"))
        assertEquals(Local.ListClear(null, false), p("امسح القايمة"))
        assertEquals(Local.ListClear(null, true), p("clear done items"))
    }

    @Test fun listBookOperations() {
        val b = ListBook()
        b.add(null, listOf("milk", "eggs", "bread"))
        b.add(null, listOf("Milk")) // no duplicate
        assertEquals(3, b.lists["list"]!!.size)
        val h = b.find(null, "eggs") as ListBook.Hit.Found
        b.tick(h)
        assertTrue(b.lists["list"]!![1].done)
        assertTrue(b.find(null, "cheese") is ListBook.Hit.None)
        assertEquals(1, b.clear(null, true))
        val h2 = b.find("list", "1") as ListBook.Hit.Found
        assertEquals("milk", b.remove(h2).text)
        val back = ListBook.fromJson(b.toJson())
        assertEquals(listOf("bread"), back.lists["list"]!!.map { it.text })
    }

    @Test fun arabicSpellingsMatchInLists() {
        val b = ListBook()
        b.add(null, listOf("أرز"))
        assertTrue(b.find(null, "ارز") is ListBook.Hit.Found)
    }

    // ---- notes ----

    @Test fun notesParse() {
        assertEquals(Local.NoteAdd("the door code is 4411"), p("note: the door code is 4411"))
        assertEquals(Local.NoteAdd("buy a charger"), p("take a note that buy a charger"))
        assertEquals(Local.NoteAdd("كود الباب 4411"), p("اكتب ملاحظة: كود الباب ٤٤١١"))
        assertEquals(Local.NoteSearch("door"), p("search notes for door"))
        assertEquals(Local.NoteSearch("كود"), p("دور في النوتس عن كود"))
        assertEquals(Local.NoteShow, p("show notes"))
        assertEquals(Local.NoteShow, p("اعرض الملاحظات"))
        assertEquals(Local.NoteDelete(3), p("delete note 3"))
    }

    @Test fun noteBookSearchAndPersist() {
        val b = NoteBook()
        b.add("the door code is 4411", 1)
        b.add("buy a phone charger", 2)
        assertEquals(1, b.search("door code").size)
        assertEquals(1, b.search("CHARGER").size)
        assertEquals(0, b.search("door charger").size)
        val back = NoteBook.fromJson(b.toJson())
        assertEquals(2, back.notes.size); assertEquals(3, back.nextId)
        assertNotNull(back.delete(1)); assertNull(back.delete(1))
    }

    // ---- stopwatch state, repeat rule ----

    @Test fun stopwatchStateKeepsTimeAcrossStops() {
        var s = StopwatchState().start(1_000)
        s = s.lap(4_000)
        s = s.stop(6_000)
        assertEquals(5_000, s.elapsed(99_999))
        s = s.start(10_000)
        assertEquals(7_000, s.elapsed(12_000))
        assertEquals(listOf(3_000L), s.laps)
        assertEquals(s.elapsed(20_000), StopwatchState.fromJson(s.toJson()).elapsed(20_000))
    }

    @Test fun repeatRuleRollsForward() {
        val start = now().timeInMillis
        val day = 86_400_000L
        assertEquals(start + day, RepeatRule.next(start, "daily", start + 1000))
        assertEquals(start + 7 * day, RepeatRule.next(start, "weekly:" + Calendar.FRIDAY, start + 1000))
        assertEquals(start + 2 * 3_600_000L, RepeatRule.next(start, "every:120", start + 1000))
        // phone was off for three days: the next fire is in the future, not three missed ones
        assertTrue(RepeatRule.next(start, "daily", start + 3 * day + 5000) > start + 3 * day + 5000)
    }

    // ---- routing: what is NOT an offline command goes to the AI ----

    @Test fun unknownThingsFallThrough() {
        assertNull(p("what is the capital of France?"))
        assertNull(p("ازيك عامل ايه"))
        assertNull(p("write me a poem about cats"))
        assertNull(p("explain how a list comprehension works in python"))
    }

    @Test fun helpIsRecognised() {
        assertEquals(Local.Help, p("help"))
        assertEquals(Local.Help, p("تعمل ايه"))
    }
}
