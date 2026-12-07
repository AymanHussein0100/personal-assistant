package com.aymanhussein.personalassistant

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** Lists and tasks. Plain data and rules, so they are tested without a phone. */
/** [at] and [rid] link a task to a reminder: the time it fires and the reminder id. Both are 0 when there is none. */
data class Entry(
    val text: String,
    val done: Boolean = false,
    val at: Long = 0,
    val rid: Long = 0,
    /** Stable id shared with the cloud, empty until the item has ever been synced. */
    val uuid: String = "",
    /** When this item last changed here. Sync compares it with the cloud copy. */
    val updatedAt: Long = 0,
    /** Changed on this phone since the last sync, so it goes up whatever the clocks say. */
    val dirty: Boolean = false
)

class ListBook(val lists: LinkedHashMap<String, MutableList<Entry>> = LinkedHashMap()) {

    fun add(list: String?, items: List<String>): String {
        val name = list ?: DEFAULT
        val l = lists.getOrPut(name) { ArrayList() }
        items.forEach { item -> if (l.none { same(it.text, item) }) l += Entry(item) }
        return name
    }

    sealed class Hit {
        data class Found(val list: String, val index: Int) : Hit()
        object None : Hit()
        data class Many(val options: List<String>) : Hit()
    }

    private fun same(a: String, b: String) = CommandParser.normalize(a).trim() == CommandParser.normalize(b).trim()

    /** Finds an item by its number or by a word from it, in the named list or in all of them. */
    fun find(list: String?, query: String): Hit {
        val q = CommandParser.normalize(query).trim()
        val scope = if (list != null) listOfNotNull(lists[list]?.let { list to it }) else lists.map { it.key to it.value }
        val num = q.removePrefix("#").toIntOrNull()
        if (num != null && list != null) {
            val l = lists[list] ?: return Hit.None
            return if (num in 1..l.size) Hit.Found(list, num - 1) else Hit.None
        }
        val exact = ArrayList<Hit.Found>()
        val partial = ArrayList<Hit.Found>()
        for ((name, l) in scope) l.forEachIndexed { i, e ->
            val t = CommandParser.normalize(e.text).trim()
            if (t == q) exact += Hit.Found(name, i) else if (q.isNotEmpty() && (t.contains(q) || q.contains(t) && t.length >= 3)) partial += Hit.Found(name, i)
        }
        val pool = if (exact.isNotEmpty()) exact else partial
        return when {
            pool.isEmpty() -> Hit.None
            pool.size == 1 -> pool[0]
            pool.map { it.list to it.index }.distinct().size == 1 -> pool[0]
            else -> Hit.Many(pool.map { lists[it.list]!![it.index].text })
        }
    }

    /** Adds a task, optionally linked to a reminder. Same wording as an existing open task is not added twice. */
    fun addTask(text: String, at: Long = 0, rid: Long = 0): Boolean {
        val l = lists.getOrPut("tasks") { ArrayList() }
        if (l.any { !it.done && same(it.text, text) }) return false
        l += Entry(text, false, at, rid, updatedAt = System.currentTimeMillis(), dirty = true)
        return true
    }

    fun tick(h: Hit.Found): Entry {
        val l = lists[h.list]!!
        val e = l[h.index].copy(done = true, updatedAt = System.currentTimeMillis(), dirty = true)
        l[h.index] = e
        return e
    }

    fun remove(h: Hit.Found): Entry = lists[h.list]!!.removeAt(h.index)

    fun clear(list: String?, onlyDone: Boolean): Int {
        var n = 0
        val targets = if (list != null) listOfNotNull(lists[list]) else lists.values.toList()
        for (l in targets) {
            val before = l.size
            if (onlyDone) l.removeAll { it.done } else l.clear()
            n += before - l.size
        }
        lists.entries.removeAll { it.value.isEmpty() }
        return n
    }

    fun toJson(): String {
        val o = JSONObject()
        for ((name, l) in lists) {
            val a = JSONArray()
            l.forEach {
                a.put(
                    JSONObject().put("t", it.text).put("d", it.done).put("a", it.at).put("r", it.rid)
                        .put("u", it.uuid).put("up", it.updatedAt).put("dy", it.dirty)
                )
            }
            o.put(name, a)
        }
        return o.toString()
    }

    companion object {
        const val DEFAULT = "list"

        fun fromJson(raw: String?): ListBook {
            val book = ListBook()
            if (raw.isNullOrBlank()) return book
            try {
                val o = JSONObject(raw)
                for (name in o.keys()) {
                    val a = o.getJSONArray(name)
                    val l = ArrayList<Entry>()
                    for (i in 0 until a.length()) {
                        val e = a.getJSONObject(i)
                        l += Entry(
                            e.getString("t"), e.optBoolean("d"), e.optLong("a"), e.optLong("r"),
                            e.optString("u"), e.optLong("up"), e.optBoolean("dy")
                        )
                    }
                    book.lists[name] = l
                }
            } catch (e: Exception) {
            }
            return book
        }
    }
}

data class Note(val id: Int, val text: String, val at: Long)

class NoteBook(val notes: MutableList<Note> = ArrayList(), var nextId: Int = 1) {
    fun add(text: String, at: Long): Note {
        val n = Note(nextId++, text, at)
        notes += n
        return n
    }

    /** Every word of the query has to appear in the note. Arabic spellings are folded together. */
    fun search(query: String): List<Note> {
        val words = CommandParser.normalize(query).split(Regex("\\s+")).filter { it.isNotBlank() }
        if (words.isEmpty()) return emptyList()
        return notes.filter { n ->
            val t = CommandParser.normalize(n.text)
            words.all { t.contains(it) }
        }.sortedByDescending { it.at }
    }

    fun delete(id: Int): Note? {
        val i = notes.indexOfFirst { it.id == id }
        return if (i >= 0) notes.removeAt(i) else null
    }

    fun toJson(): String {
        val a = JSONArray()
        notes.forEach { a.put(JSONObject().put("id", it.id).put("t", it.text).put("at", it.at)) }
        return JSONObject().put("next", nextId).put("notes", a).toString()
    }

    companion object {
        fun fromJson(raw: String?): NoteBook {
            if (raw.isNullOrBlank()) return NoteBook()
            return try {
                val o = JSONObject(raw)
                val a = o.getJSONArray("notes")
                val list = ArrayList<Note>()
                for (i in 0 until a.length()) {
                    val n = a.getJSONObject(i)
                    list += Note(n.getInt("id"), n.getString("t"), n.getLong("at"))
                }
                NoteBook(list, o.optInt("next", (list.maxOfOrNull { it.id } ?: 0) + 1))
            } catch (e: Exception) {
                NoteBook()
            }
        }
    }
}

/** A stopwatch that keeps running while the app is closed: it stores when it started, not a counter. */
data class StopwatchState(
    val running: Boolean = false,
    val startedAt: Long = 0,
    val accumulated: Long = 0,
    val laps: List<Long> = emptyList()
) {
    fun elapsed(now: Long): Long = accumulated + if (running) now - startedAt else 0
    fun start(now: Long) = if (running) this else copy(running = true, startedAt = now)
    fun stop(now: Long) = if (!running) this else copy(running = false, accumulated = elapsed(now), startedAt = 0)
    fun lap(now: Long) = if (!running) this else copy(laps = laps + elapsed(now))
    fun reset() = StopwatchState()

    fun toJson(): String = JSONObject().put("r", running).put("s", startedAt).put("a", accumulated)
        .put("l", JSONArray(laps)).toString()

    companion object {
        fun fromJson(raw: String?): StopwatchState {
            if (raw.isNullOrBlank()) return StopwatchState()
            return try {
                val o = JSONObject(raw)
                val l = o.optJSONArray("l")
                StopwatchState(o.optBoolean("r"), o.optLong("s"), o.optLong("a"), (0 until (l?.length() ?: 0)).map { l!!.getLong(it) })
            } catch (e: Exception) {
                StopwatchState()
            }
        }

        fun format(ms: Long): String {
            val total = ms / 1000
            val h = total / 3600
            val m = total % 3600 / 60
            val s = total % 60
            val tenth = ms % 1000 / 100
            return if (h > 0) "%d:%02d:%02d.%d".format(h, m, s, tenth) else "%02d:%02d.%d".format(m, s, tenth)
        }
    }
}

/** The countdown to the end of service. Dates in, numbers out. */
object Countdown {
    val DEFAULT_END: LocalDate = LocalDate.of(2027, 5, 15)
    const val PERIOD_DAYS = 14

    data class Left(val days: Long, val weeks: Long, val weekDays: Long, val periods: Long, val periodDays: Long)

    fun left(today: LocalDate, end: LocalDate): Left {
        val d = ChronoUnit.DAYS.between(today, end).coerceAtLeast(0)
        return Left(d, d / 7, d % 7, d / PERIOD_DAYS, d % PERIOD_DAYS)
    }

    fun endDate(c: Context): LocalDate =
        try {
            LocalDate.parse(c.getSharedPreferences("offline", Context.MODE_PRIVATE).getString("end_date", null) ?: DEFAULT_END.toString())
        } catch (e: Exception) {
            DEFAULT_END
        }

    fun setEndDate(c: Context, d: LocalDate) {
        c.getSharedPreferences("offline", Context.MODE_PRIVATE).edit().putString("end_date", d.toString()).apply()
    }
}

/** Where the lists, notes and stopwatch live: private preferences on the phone, never sent anywhere. */
object OfflineStore {
    private fun p(c: Context) = c.getSharedPreferences("offline", Context.MODE_PRIVATE)

    /**
     * Lists belong to the account that is signed in, so two accounts on one phone never see each
     * other's. Signed out, this is the phone's own data, which is never handed to an account
     * unless the person imports it.
     */
    @Synchronized fun listsAt(c: Context, key: String) = ListBook.fromJson(p(c).getString(key, null))
    @Synchronized fun lists(c: Context) = listsAt(c, Scope.listsKey(Cloud.ownerKey(c)))
    @Synchronized fun listsUnowned(c: Context) = listsAt(c, Scope.listsKey(null))
    @Synchronized fun saveListsAt(c: Context, key: String, b: ListBook) {
        p(c).edit().putString(key, b.toJson()).apply()
    }
    @Synchronized fun saveLists(c: Context, b: ListBook) = saveListsAt(c, Scope.listsKey(Cloud.ownerKey(c)), b)
    @Synchronized fun notes(c: Context) = NoteBook.fromJson(p(c).getString("notes", null))
    @Synchronized fun saveNotes(c: Context, b: NoteBook) = p(c).edit().putString("notes", b.toJson()).apply()
    @Synchronized fun expenses(c: Context) = ExpenseBook.fromJson(p(c).getString("expenses", null))
    @Synchronized fun saveExpenses(c: Context, b: ExpenseBook) = p(c).edit().putString("expenses", b.toJson()).apply()
    @Synchronized fun stopwatch(c: Context) = StopwatchState.fromJson(p(c).getString("stopwatch", null))
    @Synchronized fun saveStopwatch(c: Context, s: StopwatchState) = p(c).edit().putString("stopwatch", s.toJson()).apply()
}

data class Expense(val id: Int, val amount: Double, val category: String, val note: String, val at: Long, val income: Boolean = false)

/** The expense log. Amounts are in Egyptian pounds, the only currency it tracks. */
class ExpenseBook(val items: MutableList<Expense> = ArrayList(), var nextId: Int = 1, var offset: Double = 0.0) {
    fun add(amount: Double, category: String, note: String, at: Long): Expense {
        val e = Expense(nextId++, amount, category.ifBlank { "other" }, note, at)
        items += e
        return e
    }

    fun addIncome(amount: Double, source: String, at: Long): Expense {
        val e = Expense(nextId++, amount, source.ifBlank { "income" }, "", at, true)
        items += e
        return e
    }

    fun remove(id: Int): Boolean = items.removeAll { it.id == id }

    /** Puts an entry back, for undoing a delete. */
    fun restore(e: Expense) {
        if (items.none { it.id == e.id }) items += e
    }

    /** Changes an entry in place, keeping its id and its place in the log. */
    fun update(id: Int, amount: Double, category: String, note: String, at: Long): Boolean {
        val i = items.indexOfFirst { it.id == id }
        if (i < 0) return false
        items[i] = items[i].copy(amount = amount, category = category.ifBlank { "other" }, note = note, at = at)
        return true
    }

    /** Money received since [since]. */
    fun income(since: Long, until: Long = Long.MAX_VALUE): Double =
        items.filter { it.income && it.at >= since && it.at < until }.sumOf { it.amount }

    /** What he has now: the balance he set, plus all income, minus all spending. */
    fun balance(): Double = offset + items.filter { it.income }.sumOf { it.amount } - items.filter { !it.income }.sumOf { it.amount }

    fun setBalance(target: Double) { offset += target - balance() }

    fun hasBudget(): Boolean = offset != 0.0 || items.any { it.income }

    fun undo(): Expense? = items.maxByOrNull { it.id }?.also { items.remove(it) }

    data class Report(val total: Double, val count: Int, val byCategory: List<Pair<String, Double>>)

    fun report(since: Long, until: Long = Long.MAX_VALUE): Report {
        val pick = items.filter { !it.income && it.at >= since && it.at < until }
        val by = pick.groupBy { CommandParser.normalize(it.category) }
            .map { (_, v) -> v.first().category to v.sumOf { it.amount } }
            .sortedByDescending { it.second }
        return Report(pick.sumOf { it.amount }, pick.size, by)
    }

    fun toJson(): String {
        val a = JSONArray()
        items.forEach { a.put(JSONObject().put("id", it.id).put("a", it.amount).put("c", it.category).put("n", it.note).put("t", it.at).put("i", it.income)) }
        return JSONObject().put("next", nextId).put("o", offset).put("items", a).toString()
    }

    companion object {
        fun fromJson(raw: String?): ExpenseBook {
            if (raw.isNullOrBlank()) return ExpenseBook()
            return try {
                val o = JSONObject(raw)
                val a = o.getJSONArray("items")
                val l = ArrayList<Expense>()
                for (i in 0 until a.length()) {
                    val e = a.getJSONObject(i)
                    l += Expense(e.getInt("id"), e.getDouble("a"), e.getString("c"), e.optString("n"), e.getLong("t"), e.optBoolean("i"))
                }
                ExpenseBook(l, o.optInt("next", (l.maxOfOrNull { it.id } ?: 0) + 1), o.optDouble("o", 0.0))
            } catch (e: Exception) {
                ExpenseBook()
            }
        }
    }
}

/** Routines are named lists of plain commands. Running one runs each step through the same parser. */
object RoutineStore {
    private fun p(c: Context) = c.getSharedPreferences("offline", Context.MODE_PRIVATE)

    @Synchronized fun all(c: Context): LinkedHashMap<String, List<String>> {
        val out = LinkedHashMap<String, List<String>>()
        try {
            val o = JSONObject(p(c).getString("routines", "{}") ?: "{}")
            for (k in o.keys()) {
                val a = o.getJSONArray(k)
                out[k] = (0 until a.length()).map { a.getString(it) }
            }
        } catch (e: Exception) {
        }
        return out
    }

    @Synchronized fun save(c: Context, map: Map<String, List<String>>) {
        val o = JSONObject()
        map.forEach { (k, v) -> o.put(k, JSONArray(v)) }
        p(c).edit().putString("routines", o.toString()).apply()
    }
}

/** Saved exchange rates, in Egyptian pounds per one unit of the currency, with the day each was saved. */
object RateStore {
    data class Rate(val egp: Double, val at: Long)

    private fun p(c: Context) = c.getSharedPreferences("offline", Context.MODE_PRIVATE)

    @Synchronized fun all(c: Context): Map<String, Rate> {
        val out = LinkedHashMap<String, Rate>()
        try {
            val o = JSONObject(p(c).getString("rates", "{}") ?: "{}")
            for (k in o.keys()) out[k] = Rate(o.getJSONObject(k).getDouble("r"), o.getJSONObject(k).optLong("t"))
        } catch (e: Exception) {
        }
        return out
    }

    @Synchronized fun set(c: Context, code: String, rate: Double, at: Long) {
        val m = LinkedHashMap(all(c)); m[code] = Rate(rate, at)
        val o = JSONObject()
        m.forEach { (k, v) -> o.put(k, JSONObject().put("r", v.egp).put("t", v.at)) }
        p(c).edit().putString("rates", o.toString()).apply()
    }
}
