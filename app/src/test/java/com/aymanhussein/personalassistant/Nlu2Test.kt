package com.aymanhussein.personalassistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class Nlu2Test {
    /** Friday 4 December 2026, 13:00 local. */
    private fun now() = Calendar.getInstance().apply { clear(); set(2026, Calendar.DECEMBER, 4, 13, 0, 0) }
    private fun p(text: String, routines: Collection<String> = emptyList()): Local? = Nlu.parse(text, now(), routines)
    private fun at(ms: Long): Calendar = Calendar.getInstance().apply { timeInMillis = ms }

    // ---- expenses ----

    @Test fun expensesEnglish() {
        assertEquals(ExpenseAdd(50.0, "transport", ""), p("spent 50 transport"))
        assertEquals(ExpenseAdd(30.0, "lunch", "at work"), p("spent 30 on lunch at work"))
        assertEquals(ExpenseAdd(12.5, "coffee", ""), p("paid 12.5 egp for coffee"))
        assertEquals(ExpenseReport("today"), p("how much did I spend today?"))
        assertEquals(ExpenseReport("month"), p("expenses this month"))
        assertEquals(ExpenseUndo, p("delete last expense"))
    }

    @Test fun expensesArabic() {
        assertEquals(ExpenseAdd(50.0, "مواصلات", ""), p("صرفت 50 مواصلات"))
        assertEquals(ExpenseAdd(50.0, "مواصلات", ""), p("صرفت ٥٠ جنيه على مواصلات"))
        assertEquals(ExpenseAdd(30.0, "اكل", ""), p("دفعت 30 في اكل"))
        assertEquals(ExpenseReport("today"), p("مصاريف النهاردة"))
        assertEquals(ExpenseReport("month"), p("صرفت كام الشهر ده"))
        assertEquals(ExpenseUndo, p("امسح اخر مصروف"))
    }

    @Test fun expenseBookTotalsByCategory() {
        val b = ExpenseBook()
        val day = 86_400_000L
        val n = now().timeInMillis
        b.add(50.0, "transport", "", n)
        b.add(20.0, "Transport", "", n)
        b.add(30.0, "food", "", n)
        b.add(100.0, "food", "", n - 3 * day) // earlier this month
        val today = b.report(Nlu2.periodStart("today", now()))
        assertEquals(100.0, today.total, 0.001); assertEquals(3, today.count)
        assertEquals("transport", today.byCategory.first().first); assertEquals(70.0, today.byCategory.first().second, 0.001)
        assertEquals(200.0, b.report(Nlu2.periodStart("month", now())).total, 0.001)
        assertEquals(4, ExpenseBook.fromJson(b.toJson()).items.size)
        // Undo takes back the most recently logged expense, which is the 100 he added last.
        assertEquals(100.0, b.undo()!!.amount, 0.001)
        assertEquals(3, b.items.size)
    }

    // ---- calculator ----

    private fun calc(text: String): Double {
        val c = p(text)
        assertTrue("expected calc for: $text but got $c", c is Calc)
        return Nlu2.Eval.eval((c as Calc).expr)!!
    }

    @Test fun calculator() {
        assertEquals(63.0, calc("12 * 5 + 3"), 1e-9)
        assertEquals(63.0, calc("calculate 12 x 5 + 3"), 1e-9)
        assertEquals(30.0, calc("what is 15% of 200"), 1e-9)
        assertEquals(25.0, calc("100 divided by 4"), 1e-9)
        assertEquals(63.0, calc("كام 12 ضرب 5 زائد 3"), 1e-9)
        assertEquals(8.0, calc("احسب 2 اس 3"), 1e-9)
        assertEquals(9.0, calc("(1+2)*3"), 1e-9)
        assertEquals("63", Nlu2.Eval.format(63.0)); assertEquals("0.333333", Nlu2.Eval.format(1.0 / 3))
        assertNull(Nlu2.Eval.eval("1/0")); assertNull(Nlu2.Eval.eval("2+"))
    }

    @Test fun calculatorDoesNotStealOtherThings() {
        assertNull(p("what is the capital of France"))
        assertNull(p("what is 5 apples"))
        assertTrue(p("remind me in 5 minutes") is Local.Remind)
        assertEquals(Local.Timer(600), p("timer 10 minutes"))
    }

    // ---- units and currency ----

    @Test fun conversionsParse() {
        assertEquals(Convert(5.0, "km", "mile"), p("convert 5 km to miles"))
        assertEquals(Convert(100.0, "usd", "egp"), p("100 usd to egp"))
        assertEquals(Convert(100.0, "usd", "egp"), p("حول 100 دولار لجنيه"))
        assertEquals(Convert(70.0, "kg", "lb"), p("how much is 70 kg in pounds"))
        assertEquals(Convert(30.0, "c", "f"), p("convert 30 celsius to fahrenheit"))
        assertNull(p("5 apples to oranges"))
    }

    @Test fun conversionMath() {
        val none = emptyMap<String, Double>()
        assertEquals(3.10686, Nlu2.doConvert(5.0, "km", "mile", none)!!, 1e-4)
        assertEquals(86.0, Nlu2.doConvert(30.0, "c", "f", none)!!, 1e-9)
        assertEquals(-17.7778, Nlu2.doConvert(0.0, "f", "c", none)!!, 1e-3)
        assertNull(Nlu2.doConvert(5.0, "km", "kg", none))
        assertNull(Nlu2.doConvert(100.0, "usd", "egp", none)) // no saved rate: no made-up number
        assertEquals(5050.0, Nlu2.doConvert(100.0, "usd", "egp", mapOf("usd" to 50.5))!!, 1e-9)
        assertEquals(100.0, Nlu2.doConvert(50.0, "eur", "usd", mapOf("usd" to 50.0, "eur" to 100.0))!!, 1e-9)
    }

    @Test fun rates() {
        assertEquals(SetRate("usd", 50.5), p("set usd rate 50.5"))
        assertEquals(SetRate("usd", 50.5), p("اظبط سعر الدولار 50.5"))
        assertEquals(SetRate("eur", 55.0), p("set euro rate to 55"))
        assertEquals(ShowRates, p("show rates"))
        assertEquals(ShowRates, p("اعرض الاسعار"))
    }

    // ---- quick settings ----

    @Test fun quickSettings() {
        assertEquals(Torch(true), p("turn on the flashlight"))
        assertEquals(Torch(false), p("turn off flashlight"))
        assertEquals(Torch(true), p("شغل الكشاف"))
        assertEquals(Torch(false), p("طفي الفلاش"))
        assertEquals(Brightness(50), p("set brightness to 50"))
        assertEquals(Brightness(100), p("brightness max"))
        assertEquals(Brightness(30), p("السطوع 30"))
        assertEquals(Dnd(true), p("silent mode"))
        assertEquals(Dnd(true), p("خلي الموبايل ع الصامت"))
        assertEquals(Dnd(false), p("turn off silent mode"))
        assertEquals(Dnd(false), p("الغي الصامت"))
        assertEquals(Panel("wifi"), p("wifi"))
        assertEquals(Panel("bluetooth"), p("افتح البلوتوث"))
    }

    // ---- open apps and routines ----

    @Test fun openApps() {
        assertEquals(OpenApp("whatsapp"), p("open whatsapp"))
        assertEquals(OpenApp("Wild Rift"), p("launch Wild Rift"))
        assertEquals(OpenApp("واتساب"), p("افتح واتساب"))
        assertEquals(OpenApp("Kingshot"), p("افتح لعبة Kingshot"))
        assertTrue(p("open the list") is Local.ListShow)
    }

    @Test fun routinesDefineRunDelete() {
        val d = p("create routine game mode: open Wild Rift, silent mode") as RoutineDefine
        assertEquals("game mode", d.name); assertEquals(listOf("open Wild Rift", "silent mode"), d.steps)
        val a = p("اعمل روتين game mode: افتح Wild Rift و صامت") as RoutineDefine
        assertEquals("game mode", a.name); assertEquals(2, a.steps.size)
        assertEquals(RoutineRun("game mode"), p("game mode", listOf("game mode")))
        assertEquals(RoutineRun("game mode"), p("run game mode routine", listOf("game mode")))
        assertEquals(RoutineRun("game mode"), p("شغل روتين game mode", listOf("game mode")))
        assertNull(p("game mode"))
        assertEquals(RoutineList, p("show routines"))
        assertEquals(RoutineDelete("game mode"), p("delete routine game mode"))
    }

    // ---- event reminders: a reminder N minutes before a time he enters ----

    @Test fun eventReminderOneTime() {
        val r = p("remind me 15 minutes before 9 pm to join the Kingshot event") as Local.Remind
        val c = at(r.at)
        assertEquals(20, c.get(Calendar.HOUR_OF_DAY)); assertEquals(45, c.get(Calendar.MINUTE))
        assertEquals(15, r.lead); assertEquals("", r.repeat)
    }

    @Test fun eventReminderWeeklyReusable() {
        val r = p("remind me 15 minutes before 9 pm every saturday Kingshot event") as Local.Remind
        assertEquals("weekly:" + Calendar.SATURDAY, r.repeat)
        val c = at(r.at)
        assertEquals(Calendar.SATURDAY, c.get(Calendar.DAY_OF_WEEK))
        assertEquals(20, c.get(Calendar.HOUR_OF_DAY)); assertEquals(45, c.get(Calendar.MINUTE))
        assertTrue(r.text.contains("Kingshot", ignoreCase = true))
    }

    @Test fun eventReminderArabic() {
        val r = p("فكرني قبل 15 دقيقة من الساعة 9 بالليل كل يوم السبت ايفنت Kingshot") as Local.Remind
        assertEquals("weekly:" + Calendar.SATURDAY, r.repeat)
        assertEquals(20, at(r.at).get(Calendar.HOUR_OF_DAY)); assertEquals(45, at(r.at).get(Calendar.MINUTE))
        val q = p("فكرني بربع ساعة قبل الساعة 8 بالليل") // quarter hour before
        assertTrue(q is Local.Remind)
        assertEquals(15, (q as Local.Remind).lead)
    }

    @Test fun eventPhraseDefaultsToFifteen() {
        val r = p("event reminder Kingshot at 9 pm") as Local.Remind
        assertEquals(15, r.lead); assertEquals(20, at(r.at).get(Calendar.HOUR_OF_DAY)); assertEquals(45, at(r.at).get(Calendar.MINUTE))
    }

    @Test fun eventTooLateTodayIsRefusedNotSilentlyMoved() {
        // 8:50 pm, event at 9 pm, 15 minutes before it has already gone by.
        val late = Calendar.getInstance().apply { clear(); set(2026, Calendar.DECEMBER, 4, 20, 50, 0) }
        val r = Nlu.parse("remind me 15 minutes before 9 pm to join", late)
        assertTrue(r is Local.RemindPast)
        assertEquals(15, (r as Local.RemindPast).lead)
    }
}
