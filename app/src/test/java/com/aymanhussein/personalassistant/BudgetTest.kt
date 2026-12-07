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

/** Editing an entry, undoing a delete, and reporting over a date range. */
class ExpenseEditTest {
    private val day = 24L * 60 * 60 * 1000

    @Test fun updateChangesEntryInPlace() {
        val b = ExpenseBook()
        val e = b.add(50.0, "food", "lunch", 10 * day)
        assertTrue(b.update(e.id, 75.0, "transport", "taxi", 11 * day))
        assertEquals(1, b.items.size)
        assertEquals(e.id, b.items[0].id)
        assertEquals(75.0, b.items[0].amount, 0.001)
        assertEquals("transport", b.items[0].category)
        assertEquals("taxi", b.items[0].note)
        assertEquals(11 * day, b.items[0].at)
        // The move is reflected in the range reports, not just in the list.
        assertEquals(0.0, b.report(10 * day, 11 * day).total, 0.001)
        assertEquals(75.0, b.report(11 * day, 12 * day).total, 0.001)
    }

    @Test fun updateKeepsIncomeFlag() {
        val b = ExpenseBook()
        val e = b.addIncome(500.0, "salary", 5 * day)
        assertTrue(b.update(e.id, 600.0, "salary", "", 5 * day))
        assertTrue(b.items[0].income)
        assertEquals(600.0, b.income(0), 0.001)
    }

    @Test fun updateUnknownIdIsRefused() {
        val b = ExpenseBook()
        b.add(10.0, "food", "", 1)
        assertEquals(false, b.update(999, 20.0, "food", "", 1))
    }

    @Test fun restorePutsBackADeletedEntryOnce() {
        val b = ExpenseBook()
        b.setBalance(100.0)
        val e = b.add(30.0, "food", "", 2 * day)
        assertEquals(70.0, b.balance(), 0.001)
        assertTrue(b.remove(e.id))
        assertEquals(100.0, b.balance(), 0.001)
        b.restore(e)
        b.restore(e)
        assertEquals(70.0, b.balance(), 0.001)
        assertEquals(1, b.items.size)
    }

    @Test fun reportAndIncomeStopAtUntil() {
        val b = ExpenseBook()
        b.add(10.0, "food", "", 1 * day)
        b.add(20.0, "food", "", 2 * day)
        b.add(40.0, "food", "", 3 * day)
        b.addIncome(100.0, "salary", 2 * day)
        b.addIncome(200.0, "salary", 4 * day)
        val r = b.report(1 * day, 3 * day)
        assertEquals(30.0, r.total, 0.001)
        assertEquals(2, r.count)
        assertEquals(100.0, b.income(1 * day, 4 * day), 0.001)
        assertEquals(300.0, b.income(0), 0.001)
    }

    @Test fun editedBookSurvivesJson() {
        val b = ExpenseBook()
        val e = b.add(50.0, "food", "lunch", 10 * day)
        b.update(e.id, 75.0, "transport", "taxi", 11 * day)
        b.setBalance(300.0)
        val back = ExpenseBook.fromJson(b.toJson())
        assertEquals(300.0, back.balance(), 0.001)
        assertEquals(1, back.items.size)
        assertEquals("taxi", back.items[0].note)
        assertEquals(75.0, back.items[0].amount, 0.001)
        assertEquals(b.nextId, back.nextId)
    }
}
