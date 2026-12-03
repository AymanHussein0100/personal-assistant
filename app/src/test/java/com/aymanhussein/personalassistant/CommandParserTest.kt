package com.aymanhussein.personalassistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class CommandParserTest {
    private fun at(h: Int, m: Int) = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, h); set(Calendar.MINUTE, m)
    }

    private fun alarm(text: String, now: Calendar = at(13, 0)): Command.SetAlarm {
        val c = CommandParser.parse(text, now)
        assertTrue("expected alarm for: $text but got $c", c is Command.SetAlarm)
        return c as Command.SetAlarm
    }

    @Test fun englishWithAmPm() {
        val a = alarm("wake me at 7 am")
        assertEquals(7, a.hour); assertEquals(0, a.minute); assertEquals(false, a.guessedPeriod)
        assertEquals(19, alarm("set an alarm for 7:30 pm").hour)
        assertEquals(30, alarm("set an alarm for 7:30 pm").minute)
        assertEquals(0, alarm("alarm at 12 am").hour)
        assertEquals(12, alarm("alarm at 12 pm").hour)
    }

    @Test fun twentyFourHour() {
        val a = alarm("alarm at 18:45")
        assertEquals(18, a.hour); assertEquals(45, a.minute)
    }

    @Test fun arabicDigitsAndWords() {
        val a = alarm("نبهني الساعة ٧ الصبح")
        assertEquals(7, a.hour); assertEquals(false, a.guessedPeriod)
        assertEquals(19, alarm("صحياني الساعة 7 بالليل").hour)
        assertEquals(6, alarm("اظبط منبه الساعة ٦ ونص ص").hour)
        assertEquals(30, alarm("اظبط منبه الساعة ٦ ونص ص").minute)
        assertEquals(15, alarm("منبه ٣ العصر").hour)
    }

    @Test fun noPeriodPicksNextOccurrence() {
        val a = alarm("wake me at 7", at(13, 0))
        assertEquals(19, a.hour); assertEquals(true, a.guessedPeriod)
        val b = alarm("wake me at 7", at(22, 0))
        assertEquals(7, b.hour)
    }

    @Test fun relative() {
        val a = alarm("wake me in 30 minutes", at(13, 10))
        assertEquals(13, a.hour); assertEquals(40, a.minute)
        val b = alarm("نبهني بعد ساعتين", at(13, 10))
        assertEquals(15, b.hour); assertEquals(10, b.minute)
    }

    @Test fun notCommands() {
        assertEquals(Command.Unknown, CommandParser.parse("let's meet at 7"))
        assertEquals(Command.Unknown, CommandParser.parse("hello"))
        assertEquals(Command.Unknown, CommandParser.parse("ازيك"))
        assertEquals(Command.AlarmWithoutTime, CommandParser.parse("set an alarm"))
        assertEquals(Command.AlarmWithoutTime, CommandParser.parse("نبهني"))
    }
}

class QuotaMessageTest {
    private val now = java.time.ZonedDateTime.of(2026, 12, 3, 13, 0, 0, 0, java.time.ZoneId.of("Africa/Cairo"))

    @Test fun dailyQuotaShowsPacificMidnight() {
        val body = """{"error":{"code":429,"message":"You exceeded your current quota","status":"RESOURCE_EXHAUSTED","details":[{"@type":"type.googleapis.com/google.rpc.QuotaFailure","violations":[{"quotaMetric":"generativelanguage.googleapis.com/generate_content_free_tier_requests","quotaId":"GenerateRequestsPerDayPerProjectPerModel-FreeTier"}]},{"@type":"type.googleapis.com/google.rpc.RetryInfo","retryDelay":"34s"}]}}"""
        val m = UsageStore.quotaMessage(body, "gemini-test", now)
        assertTrue(m, m.contains("daily request limit"))
        // Dec 4 00:00 in Los Angeles is 10:00 in Cairo (UTC+2, PST UTC-8), which is tomorrow for the user.
        assertTrue(m, m.contains("tomorrow 10:00"))
    }

    @Test fun perMinuteUsesRetryDelay() {
        val body = """{"error":{"code":429,"message":"Quota exceeded. Please retry in 34.2s.","status":"RESOURCE_EXHAUSTED","details":[{"@type":"type.googleapis.com/google.rpc.QuotaFailure","violations":[{"quotaId":"GenerateRequestsPerMinutePerProjectPerModel-FreeTier"}]},{"@type":"type.googleapis.com/google.rpc.RetryInfo","retryDelay":"34s"}]}}"""
        val m = UsageStore.quotaMessage(body, "gemini-test", now)
        assertTrue(m, m.contains("per-minute request limit"))
        assertTrue(m, m.contains("35s") || m.contains("34s"))
    }

    @Test fun unknownBodyStillReadable() {
        val m = UsageStore.quotaMessage("not json", "gemini-test", now)
        assertTrue(m, m.startsWith("Quota used up"))
    }
}
