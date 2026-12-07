package com.aymanhussein.personalassistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

/**
 * "5 minutes before the event" style reminders. A fixed Monday, 7 December 2026, 2:00 PM stands in for "now",
 * so the expected times below are readable.
 */
class OffsetTest {
    private fun now(): Calendar = Calendar.getInstance().apply {
        clear()
        set(2026, Calendar.DECEMBER, 7, 14, 0, 0)
    }

    private fun p(text: String): Local? = Nlu.parse(text, now())

    private fun remind(text: String): Local.Remind {
        val r = p(text)
        assertTrue("$text => $r", r is Local.Remind)
        return r as Local.Remind
    }

    private fun hour(r: Local.Remind) = Calendar.getInstance().apply { timeInMillis = r.at }.get(Calendar.HOUR_OF_DAY)
    private fun minute(r: Local.Remind) = Calendar.getInstance().apply { timeInMillis = r.at }.get(Calendar.MINUTE)
    private fun day(r: Local.Remind) = Calendar.getInstance().apply { timeInMillis = r.at }.get(Calendar.DAY_OF_MONTH)

    // ---- Arabic: before ----

    @Test fun hisSentenceEventFirst() {
        val r = remind("عندي حدث ف الساعه 3 فكرني قبلها ب 5 دقايق")
        assertEquals(5, r.lead)
        assertEquals(14, hour(r)); assertEquals(55, minute(r))
    }

    @Test fun hisSentenceReminderFirst() {
        val r = remind("فكرني قبلها ب خمس دقايق عندي حدث الساعه 3")
        assertEquals(5, r.lead)
        assertEquals(14, hour(r)); assertEquals(55, minute(r))
    }

    @Test fun attachedPreposition() {
        val r = remind("فكرني قبلها بـ5 دقايق الساعه 3")
        assertEquals(5, r.lead); assertEquals(55, minute(r))
    }

    @Test fun beforeTheClockWithAmountAfter() {
        // The amount comes after the clock, which used to drop the offset and fire at 3 exactly.
        val r = remind("فكرني قبل الساعه 3 بـ 5 دقايق")
        assertEquals(5, r.lead)
        assertEquals(14, hour(r)); assertEquals(55, minute(r))
    }

    @Test fun beforeTheEventWord() {
        val r = remind("فكرني قبل الحدث بـ10 دقايق الساعه 8 بالليل")
        assertEquals(10, r.lead)
        assertEquals(19, hour(r)); assertEquals(50, minute(r))
    }

    @Test fun halfAnHourBefore() {
        val r = remind("فكرني قبلها بنص ساعه الساعه 6")
        assertEquals(30, r.lead)
        assertEquals(17, hour(r)); assertEquals(30, minute(r))
    }

    @Test fun quarterHourBefore() {
        val r = remind("فكرني بربع ساعه قبل الساعه 8 بالليل")
        assertEquals(15, r.lead)
        assertEquals(19, hour(r)); assertEquals(45, minute(r))
    }

    @Test fun anHourBefore() {
        val r = remind("فكرني قبلها بساعه الساعه 9")
        assertEquals(60, r.lead)
        assertEquals(20, hour(r))
    }

    @Test fun wordNumberBefore() {
        val r = remind("فكرني قبلها بخمس دقايق الساعه 3")
        assertEquals(5, r.lead); assertEquals(55, minute(r))
    }

    @Test fun amountThenDirection() {
        val r = remind("فكرني 10 دقايق قبل الساعه 7")
        assertEquals(10, r.lead)
        assertEquals(18, hour(r)); assertEquals(50, minute(r))
    }

    @Test fun aDayBeforeLandsInThePastToday() {
        // 9 am tomorrow minus a day is 9 am today, which has gone by: the app must say so, not set it.
        val r = p("فكرني قبلها بيوم الساعه 9 الصبح")
        assertTrue("$r", r is Local.RemindPast)
        assertEquals(1440, (r as Local.RemindPast).lead)
    }

    // ---- Arabic: after, and plain delays ----

    @Test fun afterTheEvent() {
        val r = remind("فكرني بعدها بـ5 دقايق الساعه 3")
        assertEquals(-5, r.lead)
        assertEquals(15, hour(r)); assertEquals(5, minute(r))
    }

    @Test fun bareAfterIsStillADelayFromNow() {
        val r = remind("فكرني بعد 5 دقايق")
        assertEquals(0, r.lead)
        assertEquals(14, hour(r)); assertEquals(5, minute(r))
    }

    @Test fun afterSomethingUnknownAsksForTheTime() {
        assertTrue(p("فكرني بعدها بنص ساعه") is Local.RemindNoBaseTime)
    }

    // ---- Arabic: no event time at all ----

    @Test fun beforeWithNoEventTimeAsksInsteadOfGuessing() {
        val r = p("فكرني قبلها ب 5 دقايق")
        assertTrue("$r", r is Local.RemindNoBaseTime)
        assertTrue((r as Local.RemindNoBaseTime).offset.contains("5"))
    }

    @Test fun beforeTheEventWithNoTimeAsks() {
        assertTrue(p("فكرني قبل الحدث بـ10 دقايق") is Local.RemindNoBaseTime)
    }

    // ---- English ----

    @Test fun englishBefore() {
        val r = remind("remind me 5 minutes before 3 pm")
        assertEquals(5, r.lead)
        assertEquals(14, hour(r)); assertEquals(55, minute(r))
    }

    @Test fun englishHalfAnHourBefore() {
        val r = remind("remind me half an hour before 8 pm")
        assertEquals(30, r.lead)
        assertEquals(19, hour(r)); assertEquals(30, minute(r))
    }

    @Test fun englishAnHourBefore() {
        val r = remind("remind me an hour before 9 pm")
        assertEquals(60, r.lead); assertEquals(20, hour(r))
    }

    @Test fun englishAfter() {
        val r = remind("remind me 10 minutes after 3 pm")
        assertEquals(-10, r.lead)
        assertEquals(15, hour(r)); assertEquals(10, minute(r))
    }

    @Test fun englishDayBeforeLandsInThePast() {
        assertTrue(p("remind me a day before at 9 am") is Local.RemindPast)
    }

    @Test fun englishNoEventTimeAsks() {
        assertTrue(p("remind me 5 minutes before the event") is Local.RemindNoBaseTime)
    }

    @Test fun englishTooCloseForTheOffset() {
        val late = Calendar.getInstance().apply { clear(); set(2026, Calendar.DECEMBER, 4, 20, 50, 0) }
        assertTrue(Nlu.parse("remind me 15 minutes before 9 pm", late) is Local.RemindPast)
    }

    // ---- with a task name and a repeat ----

    @Test fun keepsTheTaskName() {
        val r = remind("remind me call dad 10 minutes before 8 pm")
        assertEquals(10, r.lead)
        assertTrue(r.text.contains("call dad"))
        assertEquals(19, hour(r)); assertEquals(50, minute(r))
    }

    @Test fun weeklyEventWithOffsetStillRepeats() {
        val r = remind("فكرني قبل 15 دقيقة من الساعة 9 بالليل كل يوم السبت ايفنت Kingshot")
        assertEquals(15, r.lead)
        assertEquals("weekly:" + Calendar.SATURDAY, r.repeat)
        assertEquals(Calendar.SATURDAY, Calendar.getInstance().apply { timeInMillis = r.at }.get(Calendar.DAY_OF_WEEK))
        assertEquals(20, hour(r)); assertEquals(45, minute(r))
    }

    @Test fun plainReminderIsUntouched() {
        val r = remind("remind me at 3 pm to call dad")
        assertEquals(0, r.lead)
        assertEquals(15, hour(r)); assertEquals(0, minute(r))
        assertEquals("call dad", r.text)
    }

    @Test fun tomorrowWithOffset() {
        val r = remind("remind me 15 minutes before 9 am tomorrow")
        assertEquals(15, r.lead)
        assertEquals(8, day(r)); assertEquals(8, hour(r)); assertEquals(45, minute(r))
    }
}
