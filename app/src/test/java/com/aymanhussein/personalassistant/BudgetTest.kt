package com.aymanhussein.personalassistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BudgetTest {
    private fun p(s: String) = Nlu.parse(s)

    @Test fun incomeParsesInEnglishAndArabic() {
        assertEquals(IncomeAdd(5000.0, "salary"), p("got paid 5000 salary"))
        assertEquals(IncomeAdd(200.0, "freelance"), p("received 200 egp from freelance"))
        assertEquals(IncomeAdd(8000.0, "مرتب"), p("قبضت 8000 مرتب"))
        assertEquals(IncomeAdd(300.0, "بابا"), p("استلمت 300 جنيه من بابا"))
        assertEquals(IncomeAdd(8000.0, "المرتب"), p("قبضت المرتب 8000"))
    }

    @Test fun balanceParses() {
        assertEquals(ShowBalance, p("balance"))
        assertEquals(ShowBalance, p("my balance?"))
        assertEquals(ShowBalance, p("معايا كام"))
        assertEquals(ShowBalance, p("رصيدي"))
        assertEquals(SetBalance(3000.0), p("I have 3000 egp"))
        assertEquals(SetBalance(3000.0), p("معايا 3000"))
        assertEquals(SetBalance(1200.0), p("set balance to 1200"))
    }

    @Test fun ordinaryTalkIsNotBudget() {
        assertNull(Nlu2.budget(Span("I have 3 meetings today")))
        assertNull(Nlu2.budget(Span("معايا 5 دقايق")))
    }

    @Test fun balanceMovesWithIncomeAndSpending() {
        val b = ExpenseBook()
        b.setBalance(1000.0)
        b.addIncome(500.0, "salary", 10)
        b.add(200.0, "food", "", 20)
        assertEquals(1300.0, b.balance(), 0.001)
        b.setBalance(900.0)
        assertEquals(900.0, b.balance(), 0.001)
        assertEquals(500.0, b.income(0), 0.001)
        assertEquals(200.0, b.report(0).total, 0.001)
        val back = ExpenseBook.fromJson(b.toJson())
        assertEquals(900.0, back.balance(), 0.001)
        assertTrue(back.items.first { it.category == "salary" }.income)
        assertTrue(back.hasBudget())
    }

    @Test fun spendingReportIgnoresIncome() {
        val b = ExpenseBook()
        b.addIncome(100.0, "gift", 5)
        b.add(30.0, "food", "", 6)
        assertEquals(30.0, b.report(0).total, 0.001)
        assertEquals(1, b.report(0).count)
    }

    @Test fun taskLinkedToReminderSurvivesJson() {
        val book = ListBook()
        assertTrue(book.addTask("call dad", 1_900_000_000_000L, 77L))
        assertTrue(!book.addTask("Call dad"))
        val back = ListBook.fromJson(book.toJson()).lists["tasks"]!!
        assertEquals(1, back.size)
        assertEquals(1_900_000_000_000L, back[0].at)
        assertEquals(77L, back[0].rid)
    }

    @Test fun oldListJsonStillLoads() {
        val back = ListBook.fromJson("""{"list":[{"t":"milk","d":true}]}""").lists["list"]!!
        assertEquals(Entry("milk", true), back[0])
    }
}
