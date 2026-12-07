package com.aymanhussein.personalassistant

import java.util.Calendar

// More offline commands: expenses, calculator, units and currency, quick settings, opening apps, routines.

data class ExpenseAdd(val amount: Double, val category: String, val note: String) : Local()
data class ExpenseReport(val period: String) : Local()
data class IncomeAdd(val amount: Double, val source: String) : Local()
data class SetBalance(val amount: Double) : Local()
object ShowBalance : Local()
object ExpenseUndo : Local()
data class Calc(val expr: String) : Local()
data class Convert(val value: Double, val from: String, val to: String) : Local()
data class SetRate(val code: String, val rate: Double) : Local()
object ShowRates : Local()
data class Torch(val on: Boolean) : Local()
data class Brightness(val percent: Int) : Local()
data class Dnd(val on: Boolean) : Local()
data class Panel(val kind: String) : Local()
data class OpenApp(val query: String) : Local()
data class RoutineDefine(val name: String, val steps: List<String>) : Local()
data class RoutineRun(val name: String) : Local()
object RoutineList : Local()
data class RoutineDelete(val name: String) : Local()

object Nlu2 {
    private const val W0 = "(?<![\\p{L}\\d])"
    private const val W1 = "(?![\\p{L}\\d])"
    private fun rx(p: String) = Regex(p, RegexOption.IGNORE_CASE)

    private val numRe = """(\d+(?:\.\d+)?)"""
    private val moneyWord = """(?:egp|le|l\.e\.?|pounds?|جنيه|جنيها|جنيهات|ج|£|e£)"""

    // ---- expenses ----

    private fun period(t: String): String = when {
        Regex("""(?:today|النهارده|النهارد|انهارده|اليوم)""").containsMatchIn(t) -> "today"
        Regex("""(?:week|الاسبوع|اسبوع)""").containsMatchIn(t) -> "week"
        Regex("""(?:month|الشهر|شهر)""").containsMatchIn(t) -> "month"
        else -> "today"
    }

    /** Money received, setting what he has, and asking for the balance. */
    fun budget(s: Span): Local? {
        val t = s.norm.trim().trimEnd('?', '.', '!').trim()
        if (Regex("""^(?:my\s+|what'?s\s+my\s+|whats\s+my\s+|show\s+(?:my\s+)?)?(?:balance|budget)$""").matches(t) ||
            Regex("""^how much (?:money )?(?:do i have|is left|i have left)(?: left)?$""").matches(t) ||
            Regex("""^(?:معايا كام|معايه كام|كام معايا|فاضل كام|فاضل معايا كام|رصيدي|رصيدي كام|الرصيد|ميزانيتي|الميزانيه|ميزانيه)$""").matches(t)
        ) return ShowBalance
        Regex("""^(?:my\s+balance\s+is|balance\s+is|set\s+(?:my\s+)?balance(?:\s+to)?|balance)\s+$numRe\s*$moneyWord?$""").find(t)?.let { return SetBalance(it.groupValues[1].toDouble()) }
        Regex("""^(?:i\s+have|i\s+got|i\s+have\s+got)\s+$numRe\s*$moneyWord$""").find(t)?.let { return SetBalance(it.groupValues[1].toDouble()) }
        Regex("""^(?:معايا|معايه|رصيدي|الرصيد|رصيدي دلوقتي|معايا دلوقتي)\s+$numRe\s*$moneyWord?$""").find(t)?.let { return SetBalance(it.groupValues[1].toDouble()) }
        Regex("""^(?:i\s+)?(?:got\s+paid|was\s+paid|received|earned|income|salary|deposit(?:ed)?)\s+$numRe\s*$moneyWord?\s*(?:from|for|as|of)?\s*(.*)$""").find(t)?.let { return income(s, it) }
        Regex("""^(?:قبضت|استلمت|دخلني|جالي|جاني)\s+$numRe\s*$moneyWord?\s*(?:من|عن|علي|ع)?\s*(.*)$""").find(t)?.let { return income(s, it) }
        Regex("""^(?:قبضت|استلمت)\s+(?!\d)(\S+)\s+$numRe\s*$moneyWord?$""").find(t)?.let {
            val amount = it.groupValues[2].toDoubleOrNull() ?: return null
            if (amount > 0) return IncomeAdd(amount, it.groupValues[1])
        }
        return null
    }

    private fun income(s: Span, m: MatchResult): Local? {
        val amount = m.groupValues[1].toDoubleOrNull() ?: return null
        if (amount <= 0) return null
        return IncomeAdd(amount, s.slice(m, 2).trim().trim('.', ',', '!'))
    }

    fun expense(s: Span): Local? {
        val t = s.norm.trim()
        if (Regex("""^(?:please\s+)?(?:delete|remove|undo|cancel)\s+(?:the\s+)?last\s+(?:expense|spend|spending)""").containsMatchIn(t) ||
            Regex("""^(?:امسح|الغي|شيل)\s+(?:اخر|آخر)\s+(?:مصروف|مصاريف)""").containsMatchIn(t)
        ) return ExpenseUndo
        if (Regex("""(?:how much\s+(?:did\s+i\s+)?(?:spen[dt]|spending)|my\s+expenses|expenses\s+(?:today|this|so far|report|total)|spending\s+(?:today|this)|show\s+(?:my\s+)?expenses|^expenses$)""").containsMatchIn(t) ||
            Regex("""(?:صرفت كام|صرفت كم|مصاريف(?:ي)?\s*(?:النهارده|انهارده|اليوم|الشهر|الاسبوع)|اعرض\s*(?:ال)?مصاريف|مصاريفي$|^مصاريف$|كام صرفت)""").containsMatchIn(t)
        ) return ExpenseReport(period(t))
        Regex("""^(?:i\s+)?(?:spent|spend|paid|pay|expense|bought for)\s+$numRe\s*$moneyWord?\s*(?:on|for|in|at)?\s*(.*)$""").find(t)?.let {
            return addExpense(s, it)
        }
        Regex("""^(?:صرفت|دفعت|خرجت|مصروف|صرفنا|دفعنا)\s+$numRe\s*$moneyWord?\s*(?:علي|ع|في|ف|ل|عشان|علشان)?\s*(.*)$""").find(t)?.let {
            return addExpense(s, it)
        }
        return null
    }

    private fun addExpense(s: Span, m: MatchResult): Local? {
        val amount = m.groupValues[1].toDoubleOrNull() ?: return null
        if (amount <= 0) return null
        val rest = s.slice(m, 2).trim().trim('.', ',', '!')
        if (rest.isEmpty()) return ExpenseAdd(amount, "other", "")
        val words = rest.split(Regex("\\s+"))
        val cat = words.first().lowercase()
        val note = words.drop(1).joinToString(" ")
        return ExpenseAdd(amount, cat, note)
    }

    // ---- calculator ----

    /** Evaluates + - * / ^ and parentheses. Returns null for anything else, so nothing odd runs. */
    object Eval {
        private class P(val s: String) {
            var i = 0
            fun ws() { while (i < s.length && s[i] == ' ') i++ }
            fun peek(): Char? { ws(); return s.getOrNull(i) }
            fun expr(): Double {
                var v = term()
                while (true) {
                    when (peek()) {
                        '+' -> { i++; v += term() }
                        '-' -> { i++; v -= term() }
                        else -> return v
                    }
                }
            }
            fun term(): Double {
                var v = power()
                while (true) {
                    when (peek()) {
                        '*' -> { i++; v *= power() }
                        '/' -> { i++; val d = power(); if (d == 0.0) throw ArithmeticException(); v /= d }
                        else -> return v
                    }
                }
            }
            fun power(): Double {
                val b = unary()
                if (peek() == '^') { i++; return Math.pow(b, power()) }
                return b
            }
            fun unary(): Double {
                if (peek() == '-') { i++; return -unary() }
                if (peek() == '+') { i++; return unary() }
                return atom()
            }
            fun atom(): Double {
                if (peek() == '(') {
                    i++
                    val v = expr()
                    if (peek() != ')') throw IllegalArgumentException()
                    i++
                    return v
                }
                ws()
                val st = i
                while (i < s.length && (s[i].isDigit() || s[i] == '.')) i++
                if (st == i) throw IllegalArgumentException()
                var v = s.substring(st, i).toDouble()
                if (peek() == '%') { i++; v /= 100.0 }
                return v
            }
        }

        fun eval(expr: String): Double? = try {
            val p = P(expr)
            val v = p.expr()
            if (p.peek() != null || v.isNaN() || v.isInfinite()) null else v
        } catch (e: Exception) {
            null
        }

        fun format(v: Double): String {
            if (v == Math.rint(v) && Math.abs(v) < 1e15) return v.toLong().toString()
            val s = "%.6f".format(java.util.Locale.US, v)
            return s.trimEnd('0').trimEnd('.')
        }
    }

    private val calcPrefix = Regex("""^(?:please\s+)?(?:calc|calculate|compute|what is|what's|whats|how much is|solve|احسب|احسبلي|حاسبه|كام|يساوي كام|هو|ايه)\s+""")

    fun calc(s: Span): Local? {
        var t = s.norm.trim().trimEnd('?', '=', '.', '!', ' ')
        var hadPrefix = false
        calcPrefix.find(t)?.let { t = t.substring(it.range.last + 1); hadPrefix = true }
        t = Regex("""$numRe\s*(?:%|percent|٪|بالمائه|فالمائه)\s*(?:of|من)\s*""").replace(t) { "(" + it.groupValues[1] + "/100)*" }
        t = t.replace("×", "*").replace("÷", "/")
        t = Regex("""(?<=\d)\s*x\s*(?=\d)""").replace(t, "*")
        val words = listOf(
            "multiplied by" to "*", "times" to "*", "ضرب" to "*", "divided by" to "/", "over" to "/", "تقسيم" to "/",
            "plus" to "+", "زائد" to "+", "زايد" to "+", "minus" to "-", "ناقص" to "-",
            "to the power of" to "^", "power" to "^", "اس" to "^"
        )
        for ((w, op) in words) t = Regex("""$W0$w$W1""").replace(t, " $op ")
        if (!Regex("""^[0-9.+\-*/^() %]+$""").matches(t)) return null
        val numbers = Regex("""\d+(?:\.\d+)?""").findAll(t).count()
        val hasOp = Regex("""[+\-*/^]""").containsMatchIn(t.trim().trimStart('-')) || t.contains('%')
        if (!hadPrefix && !(hasOp && numbers >= 2)) return null
        if (Eval.eval(t) == null && !(hadPrefix && hasOp)) return null
        return Calc(t.trim())
    }

    // ---- units and currency ----

    data class Unit(val dim: String, val factor: Double)

    val units: Map<String, Unit> = mapOf(
        "m" to Unit("length", 1.0), "km" to Unit("length", 1000.0), "cm" to Unit("length", 0.01),
        "mm" to Unit("length", 0.001), "mile" to Unit("length", 1609.344), "ft" to Unit("length", 0.3048),
        "inch" to Unit("length", 0.0254), "yard" to Unit("length", 0.9144),
        "kg" to Unit("mass", 1.0), "g" to Unit("mass", 0.001), "lb" to Unit("mass", 0.45359237), "oz" to Unit("mass", 0.028349523),
        "l" to Unit("volume", 1.0), "ml" to Unit("volume", 0.001), "gallon" to Unit("volume", 3.785411784),
        "kmh" to Unit("speed", 1 / 3.6), "mph" to Unit("speed", 0.44704),
        "c" to Unit("temp", 1.0), "f" to Unit("temp", 1.0), "k" to Unit("temp", 1.0),
        "usd" to Unit("money", 1.0), "eur" to Unit("money", 1.0), "gbp" to Unit("money", 1.0),
        "sar" to Unit("money", 1.0), "aed" to Unit("money", 1.0), "kwd" to Unit("money", 1.0), "egp" to Unit("money", 1.0)
    )

    private val aliases: List<Pair<String, String>> = listOf(
        "kilometers?|kilometres?|km|كيلومتر|كيلو متر|كم" to "km",
        "centimeters?|centimetres?|cm|سنتيمتر|سم" to "cm",
        "millimeters?|millimetres?|mm|مليمتر|ملم" to "mm",
        "meters?|metres?|m|متر|امتار" to "m",
        "miles?|mi|ميل|اميال" to "mile",
        "feet|foot|ft|قدم|اقدام" to "ft",
        "inch(?:es)?|in|بوصه|انش" to "inch",
        "yards?|yd|ياردة|ياردات" to "yard",
        "kilograms?|kilos?|kg|كيلوجرام|كيلو جرام|كجم|كيلو" to "kg",
        "grams?|g|جرام|غرام|جم" to "g",
        "pounds?|lbs?|رطل|ارطال" to "lb",
        "ounces?|oz|اوقيه|اونصه" to "oz",
        "liters?|litres?|l|لتر|لترات" to "l",
        "milliliters?|millilitres?|ml|ملي لتر|مللتر" to "ml",
        "gallons?|جالون" to "gallon",
        "km/h|kmh|kph|كم/س|كيلو في الساعه" to "kmh",
        "mph|ميل في الساعه" to "mph",
        "celsius|centigrade|c|°c|مئويه|درجه مئويه|سيلزيوس" to "c",
        "fahrenheit|f|°f|فهرنهايت|فهرنهيت" to "f",
        "kelvin|k|كلفن" to "k",
        "usd|us dollars?|dollars?|bucks|دولار|دولارات|دولار امريكي" to "usd",
        "eur|euros?|يورو" to "eur",
        "gbp|sterling|british pounds?|استرليني|جنيه استرليني|جنيه استرلينى" to "gbp",
        "sar|riyals?|saudi riyals?|ريال|ريال سعودي|ريالات" to "sar",
        "aed|dirhams?|درهم|دراهم" to "aed",
        "kwd|kuwaiti dinars?|دينار|دينار كويتي" to "kwd",
        "egp|le|l\\.e|egyptian pounds?|جنيه|جنيها|جنيهات|جنية" to "egp"
    )

    fun unitKey(word: String): String? {
        val w = Nlu.mapNorm(Nlu.fold(word)).trim().trim('.', '?', '!').removePrefix("ال")
        if (w.isEmpty()) return null
        for ((p, key) in aliases) if (Regex("^(?:$p)$").matches(w)) return key
        return null
    }

    fun convert(s: Span): Local? {
        var t = s.norm.trim().trimEnd('?', '.', '!')
        // "100 دولار لجنيه" and "5 كم لميل": the preposition is stuck to the unit word.
        t = t.split(" ").joinToString(" ") { tok ->
            val cut = listOf("بال", "لل", "ل", "ب").firstOrNull { p ->
                tok.length > p.length + 1 && tok.startsWith(p) && unitKey(tok.substring(p.length)) != null
            }
            if (cut != null) cut + " " + tok.substring(cut.length) else tok
        }
        Regex("""^(?:please\s+)?(?:convert|how much is|what is|what's|حول|حولي|كام|يساوي كام|تحويل)?\s*$numRe\s*([\p{L}°/. ]+?)\s+(?:to|in|into|ل|لل|الي|الى|ب|بال|equals?)\s+([\p{L}°/. ]+?)$""").find(t)?.let {
            val v = it.groupValues[1].toDoubleOrNull() ?: return null
            val from = unitKey(it.groupValues[2]) ?: return null
            val to = unitKey(it.groupValues[3]) ?: return null
            return Convert(v, from, to)
        }
        return null
    }

    /** Converts between units of one kind. Money goes through [ratesEgp], pounds Egyptian per one unit. */
    fun doConvert(v: Double, from: String, to: String, ratesEgp: Map<String, Double>): Double? {
        val a = units[from] ?: return null
        val b = units[to] ?: return null
        if (a.dim != b.dim) return null
        if (a.dim == "temp") {
            val c = when (from) { "c" -> v; "f" -> (v - 32) * 5 / 9; else -> v - 273.15 }
            return when (to) { "c" -> c; "f" -> c * 9 / 5 + 32; else -> c + 273.15 }
        }
        if (a.dim == "money") {
            val fromRate = if (from == "egp") 1.0 else ratesEgp[from] ?: return null
            val toRate = if (to == "egp") 1.0 else ratesEgp[to] ?: return null
            return v * fromRate / toRate
        }
        return v * a.factor / b.factor
    }

    fun rates(s: Span): Local? {
        val t = s.norm.trim()
        if (Regex("""^(?:show|list|see|اعرض|وريني|عرض)?\s*(?:my\s+|saved\s+)?(?:exchange\s+rates?|currency\s+rates?|rates|اسعار العمله|اسعار العملات|الاسعار)\s*[?.!]*$""").containsMatchIn(t)) return ShowRates
        Regex("""^(?:set|update|change|edit)\s+(?:the\s+)?([\p{L} ]+?)\s+rate\s*(?:to|=|is)?\s*$numRe(?:\s*$moneyWord)?$""").find(t)?.let {
            val code = unitKey(it.groupValues[1]) ?: return null
            if (units[code]?.dim != "money" || code == "egp") return null
            return SetRate(code, it.groupValues[2].toDouble())
        }
        Regex("""^(?:set|update)?\s*1\s*([\p{L} ]+?)\s*(?:=|equals?|is)\s*$numRe\s*$moneyWord$""").find(t)?.let {
            val code = unitKey(it.groupValues[1]) ?: return null
            if (units[code]?.dim != "money" || code == "egp") return null
            return SetRate(code, it.groupValues[2].toDouble())
        }
        Regex("""^(?:اظبط|غير|حط|عدل|خلي)\s+سعر\s+([\p{L} ]+?)\s*(?:ب|=|ل|بقي|يبقي)?\s*$numRe\s*(?:$moneyWord)?$""").find(t)?.let {
            val code = unitKey(it.groupValues[1]) ?: return null
            if (units[code]?.dim != "money" || code == "egp") return null
            return SetRate(code, it.groupValues[2].toDouble())
        }
        return null
    }

    // ---- quick settings ----

    fun quick(s: Span): Local? {
        val t = s.norm.trim().trimEnd('.', '!', '?')
        val offWords = Regex("""(?:off|disable|stop|طفي|اطفي|اقفل|وقف|الغي|فك)""")
        // flashlight
        if (Regex("""(?:flash\s*light|torch|فلاش|كشاف|الكشاف|بطاريه الموبايل)""").containsMatchIn(t) &&
            Regex("""^(?:please\s+)?(?:turn|switch|put|set)?\s*(?:on|off)?\s*(?:the\s+|my\s+)?(?:flash\s*light|torch)\s*(?:on|off)?$|^(?:شغل|افتح|نور|طفي|اطفي|اقفل|وقف)\s*(?:ال)?(?:فلاش|كشاف)""").containsMatchIn(t)
        ) return Torch(!offWords.containsMatchIn(t))
        // brightness
        Regex("""(?:brightness|سطوع|السطوع|الاضاءه|اضاءه)""").find(t)?.let {
            val n = Regex("""(\d{1,3})""").find(t)?.groupValues?.get(1)?.toInt()
            val p = when {
                n != null -> n.coerceIn(0, 100)
                Regex("""(?:max|full|highest|high|اعلي|عالي|اقصي)""").containsMatchIn(t) -> 100
                Regex("""(?:min|lowest|low|dim|واطي|اقل|ادني)""").containsMatchIn(t) -> 5
                Regex("""(?:half|نص)""").containsMatchIn(t) -> 50
                else -> return null
            }
            return Brightness(p)
        }
        // silent / do not disturb
        val dndOn = Regex("""^(?:please\s+)?(?:turn on|switch on|enable|set|put)?\s*(?:my\s+phone\s+)?(?:to\s+)?(?:do not disturb|dnd|silent|silent mode|mute|mute (?:the )?phone|quiet mode|silence (?:the )?(?:phone|notifications))$|^(?:خلي|حط|شغل|فعل)?\s*(?:الموبايل|التليفون)?\s*(?:ع|علي)\s*(?:ال)?صامت$|^(?:سكت|اسكت|كتم|اكتم)\s*(?:ال)?(?:موبايل|تليفون|اشعارات|الاشعارات|صوت)?$|^(?:عدم الازعاج|بلاش ازعاج|وضع صامت|وضع الصمت|شغل عدم الازعاج)$""")
        val dndOff = Regex("""^(?:please\s+)?(?:turn off|switch off|disable|unmute|exit)\s*(?:the\s+|my\s+)?(?:do not disturb|dnd|silent(?: mode)?|mute|quiet mode)?(?:\s+mode)?$|^(?:sound on|normal mode|ring mode)$|^(?:الغي|اقفل|فك|طفي|اطفي)\s*(?:ال)?(?:صامت|عدم الازعاج|كتم|وضع الصمت)$|^(?:ارجع|رجع)\s*(?:ال)?صوت$|^(?:الغي|فك)\s*(?:ال)?كتم$""")
        if (dndOff.containsMatchIn(t)) return Dnd(false)
        if (dndOn.containsMatchIn(t)) return Dnd(true)
        if (Regex("""^(?:turn on|turn off|toggle|open)?\s*(?:the\s+)?wi-?fi(?: settings)?$|^(?:افتح|شغل|اقفل)?\s*(?:ال)?واي\s*فاي$""").containsMatchIn(t)) return Panel("wifi")
        if (Regex("""^(?:turn on|turn off|toggle|open)?\s*(?:the\s+)?bluetooth(?: settings)?$|^(?:افتح|شغل|اقفل)?\s*(?:ال)?بلوتوث$""").containsMatchIn(t)) return Panel("bluetooth")
        return null
    }

    // ---- open apps and routines ----

    fun open(s: Span): Local? {
        val t = s.norm.trim()
        Regex("""^(?:please\s+)?(?:open|launch|start|run)\s+(?:the\s+)?(?:app\s+)?(.+?)(?:\s+app)?\s*[.!]*$""").find(t)?.let {
            val q = s.slice(it, 1)
            if (q.isNotBlank() && q.split(" ").size <= 4) return OpenApp(q)
        }
        Regex("""^(?:افتح|افتحلي|شغل|فتح)\s+(?:تطبيق\s+|برنامج\s+|لعبه\s+)?(.+)$""").find(t)?.let {
            val q = s.slice(it, 1)
            if (q.isNotBlank() && q.split(" ").size <= 4) return OpenApp(q)
        }
        return null
    }

    fun routineName(raw: String): String {
        var n = Nlu.mapNorm(Nlu.fold(raw)).trim()
        n = Regex("""^(?:run|start|launch|activate|turn on|شغل|فعل|ابدا|روتين|routine)\s+""").replace(n, "")
        n = Regex("""^(?:the\s+|my\s+|ال)""").replace(n, "")
        n = Regex("""\s+(?:routine|روتين)$""").replace(n, "")
        n = Regex("""^(?:routine|روتين)\s+""").replace(n, "")
        return n.trim().trim(':', '.', '!', '?')
    }

    fun routines(s: Span, names: Collection<String>): Local? {
        val t = s.norm.trim()
        Regex("""^(?:please\s+)?(?:create|make|define|add|new|save)\s+(?:a\s+)?(?:new\s+)?routine\s+(.+?)\s*[:=]\s*(.+)$""").find(t)?.let {
            return define(s, it)
        }
        Regex("""^(?:اعمل|اعملي|عمل|سجل|ضيف|اكتب)\s+روتين\s+(.+?)\s*[:=]\s*(.+)$""").find(t)?.let {
            return define(s, it)
        }
        if (Regex("""^(?:show|list|see|اعرض|وريني|عرض)?\s*(?:my\s+|all\s+)?(?:routines|الروتينات|روتيناتي|روتين)\s*[?.!]*$""").containsMatchIn(t)) return RoutineList
        Regex("""^(?:delete|remove|امسح|شيل|احذف)\s+(?:routine\s+|روتين\s+)(.+)$""").find(t)?.let {
            return RoutineDelete(routineName(s.slice(it, 1)))
        }
        if (names.isNotEmpty()) {
            val me = routineName(s.fold)
            val hit = names.firstOrNull { it == me }
            if (hit != null) return RoutineRun(hit)
        }
        return null
    }

    private fun define(s: Span, m: MatchResult): Local? {
        val name = routineName(s.slice(m, 1))
        val steps = s.slice(m, 2).split(Regex("""\s*(?:,|،|;|\bthen\b|\band then\b|\band\b|\s+و\s+|\s+وبعدين\s+|\s+بعدين\s+|\s+وبعد كده\s+)\s*""", RegexOption.IGNORE_CASE))
            .map { it.trim().trim('.', '!') }.filter { it.isNotEmpty() }
        if (name.isEmpty() || steps.isEmpty()) return null
        return RoutineDefine(name, steps)
    }

    // ---- "5 minutes before the event" ----

    /**
     * A distance from an event. [minutes] is always positive; [after] says which side of the event it is on.
     * [needsBase] is true when the phrase points at something ("before it", "قبلها") and so cannot be read
     * as a plain delay from now.
     */
    data class Offset(val minutes: Int, val after: Boolean, val phrase: String, val needsBase: Boolean)

    private val offsetNums = mapOf(
        "one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5, "six" to 6, "seven" to 7, "eight" to 8,
        "nine" to 9, "ten" to 10, "twelve" to 12, "fifteen" to 15, "twenty" to 20, "thirty" to 30, "forty" to 40, "sixty" to 60,
        "واحد" to 1, "اتنين" to 2, "تلات" to 3, "ثلاث" to 3, "تلاته" to 3, "اربع" to 4, "اربعه" to 4,
        "خمس" to 5, "خمسه" to 5, "ست" to 6, "سته" to 6, "سبع" to 7, "سبعه" to 7, "تمن" to 8, "تمانيه" to 8,
        "تسع" to 9, "تسعه" to 9, "عشر" to 10, "عشره" to 10, "خمستاشر" to 15, "عشرين" to 20, "تلاتين" to 30, "اربعين" to 40
    )
    private val offsetNumRe = offsetNums.keys.sortedByDescending { it.length }.joinToString("|")
    private const val OFF_UNIT = "(?:minutes?|mins?|hours?|hrs?|days?|weeks?|دقيقه|دقايق|دقائق|ساعه|ساعات|يوم|ايام|اسبوع|اسابيع)"

    /** A length of time, with no capture groups: "5 minutes", "half an hour", "بـ5 دقايق", "يومين". */
    private val AMT = "(?:(?:نص|نصف)\\s*ساعه|half\\s*(?:an\\s*)?hour|(?:ب)?ربع\\s*ساعه|(?:a\\s+)?quarter\\s*(?:of\\s*)?(?:an\\s*)?hour|ساعتين|two\\s*hours?|دقيقتين|يومين|اسبوعين|(?:ب\u0640?)?(?:an|a|one|$offsetNumRe|\\d+)?\\s*$OFF_UNIT)"

    // "قبلها" is spelled before "قبل" so the longer word wins the alternation.
    private val DIR_BEFORE = "(?:before|ahead\\s+of|prior\\s+to|early|قبلها|قبله|قبل)"
    private val DIR_AFTER = "(?:after|later|بعدها|بعده|بعد)"
    private val DIR_OBJ = "(?:\\s+(?:the\\s+event|the\\s+game\\s+event|it)|\\s*(?:الحدث|الايفنت|اللعبه|الميعاد|الموعد))?"

    /** Minutes in a matched length of time, or null when it cannot be read. */
    private fun amountMinutes(raw: String): Int? {
        var t = raw.trim()
        // "بـ5 دقايق" and "بساعه": the preposition is stuck to the front.
        t = Regex("^ب\u0640?\\s*").replace(t, "")
        if (Regex("^(?:نص|نصف|half)").containsMatchIn(t)) return 30
        if (Regex("^(?:ب)?(?:ربع|quarter)").containsMatchIn(t)) return 15
        if (t.contains("ساعتين") || Regex("^two\\s*hours?").containsMatchIn(t)) return 120
        if (t.contains("دقيقتين")) return 2
        if (t.contains("يومين")) return 2880
        if (t.contains("اسبوعين")) return 20160
        val m = Regex("^((?:an|a|one|$offsetNumRe|\\d+))?\\s*($OFF_UNIT)").find(t) ?: return null
        val word = m.groupValues[1]
        val n = when {
            word.isEmpty() || word == "a" || word == "an" || word == "one" -> 1
            word.all { it.isDigit() } -> word.toInt()
            else -> offsetNums[word] ?: return null
        }
        val u = m.groupValues[2]
        val mult = when {
            u.startsWith("hour") || u.startsWith("ساع") -> 60
            u.startsWith("day") || u.startsWith("يوم") || u.startsWith("ايا") -> 1440
            u.startsWith("week") || u.startsWith("اسب") -> 10080
            else -> 1
        }
        val total = n * mult
        return if (total > 0) total else null
    }

    /**
     * "15 minutes before", "قبلها بـ5 دقايق", "قبل الحدث بـ10 دقايق", "بعدها بنص ساعة", "a day before".
     * Returns the offset and cuts it out, or null when there is none.
     */
    fun takeOffset(s: Span): Offset? {
        // Direction first, then the amount: "قبلها بـ5 دقايق", "ahead of half an hour".
        s.take(rx("""$W0($DIR_BEFORE|$DIR_AFTER)$DIR_OBJ\s*(?:ب\u0640?)?\s*($AMT)$W1"""))?.let { m ->
            val dir = m.groupValues[1].lowercase()
            val minutes = amountMinutes(m.groupValues[2]) ?: return null
            val isAfter = dir.startsWith("بعد") || dir == "after" || dir == "later"
            val points = Regex("""(?:الحدث|الايفنت|اللعبه|الميعاد|الموعد|\bit\b|the\s+event|the\s+game\s+event)""").containsMatchIn(m.value.lowercase())
            val needsBase = !isAfter || points || dir == "بعدها" || dir == "بعده"
            return Offset(minutes, isAfter, m.value.trim(), needsBase)
        }
        // Amount first, then the direction: "5 minutes before", "10 دقايق قبلها".
        s.take(rx("""$W0($AMT)\s*($DIR_BEFORE|$DIR_AFTER)(?:\s+(?:the\s+event|the\s+game\s+event|it))?$W1"""))?.let { m ->
            val dir = m.groupValues[2].lowercase()
            val minutes = amountMinutes(m.groupValues[1]) ?: return null
            val isAfter = dir.startsWith("بعد") || dir == "after" || dir == "later"
            return Offset(minutes, isAfter, m.value.trim(), true)
        }
        return null
    }

    /** True for "event reminder" style phrasing, which defaults to 15 minutes before. */
    fun isEventPhrase(s: Span): Boolean = s.has(rx("""$W0(?:event reminder|game event|ايفنت|الايفنت|حدث اللعبه)$W1"""))

    /** Boundaries for "today", "this week", "this month". */
    fun periodStart(period: String, now: Calendar): Long {
        val c = (now.clone() as Calendar).apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        when (period) {
            "week" -> c.add(Calendar.DAY_OF_YEAR, -((c.get(Calendar.DAY_OF_WEEK) - Calendar.SATURDAY + 7) % 7)) // weeks start on Saturday
            "month" -> c.set(Calendar.DAY_OF_MONTH, 1)
        }
        return c.timeInMillis
    }
}
