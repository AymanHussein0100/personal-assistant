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
    val snack: String? = null,
    /** True when the command was only a guess (like "open X" for an app that is not there), so Gemini may still try. */
    val fallThrough: Boolean = false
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
            "- remind me 15 minutes before 9 pm every Saturday Kingshot event\n" +
            "- spent 50 transport, expenses today, expenses this month\n" +
            "- got paid 5000 salary, I have 3000, balance (also: the Budget, Tasks and Lists screens in the menu)\n" +
            "- 12 * 5 + 3, 15% of 200, convert 5 km to miles, 100 usd to egp (set usd rate 50.5 first)\n" +
            "- flashlight on, silent mode, brightness 50, open WhatsApp\n" +
            "- create routine game mode: open Wild Rift, silent mode (then just say: game mode)\n" +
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
            "- فكرني قبل 15 دقيقة من الساعة 9 بالليل كل سبت ايفنت Kingshot\n" +
            "- صرفت 50 مواصلات، مصاريف النهاردة، مصاريف الشهر\n" +
            "- 12 * 5 + 3، 15% من 200، حول 5 كم لميل، 100 دولار لجنيه (اظبط سعر usd 50.5 الأول)\n" +
            "- شغل الكشاف، صامت، سطوع 50، افتح واتساب\n" +
            "- اعمل روتين game mode: افتح Wild Rift، صامت (وبعدها قول: game mode)\n" +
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
        is Local.RemindNoBaseTime -> OfflineResult(
            t(
                ar,
                "I read \"${cmd.offset}\" as the offset, but I did not catch the time of the event. Tell me both, like: remind me 5 minutes before 3 pm.",
                "فهمت إنك عايز تذكير ${cmd.offset}، بس مش لاقي ميعاد الحدث. قولي الميعاد كمان، مثلاً: فكرني قبل الساعة 3 بـ5 دقايق."
            )
        )
        is Local.RemindPast -> OfflineResult(
            t(
                ar,
                "The event is ${whenText(cmd.eventAt, now.timeInMillis, false)}, which is less than ${Math.abs(cmd.lead)} minutes from now, so a reminder ${if (cmd.lead < 0) "after" else "before"} it would be in the past. I set nothing. If you meant tomorrow, say the day too.",
                "الحدث ${whenText(cmd.eventAt, now.timeInMillis, true)}، وأقل من ${Math.abs(cmd.lead)} دقيقة من دلوقتي، فتذكير ${if (cmd.lead < 0) "بعد" else "قبل"} الميعاد كان هيبقى في الماضي. مضبطتش حاجة. لو قصدك بكرة قولي اليوم كمان."
            )
        )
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
        is IncomeAdd -> incomeAdd(c, cmd, ar, now)
        is SetBalance -> setBalance(c, cmd, ar)
        ShowBalance -> showBalance(c, ar, now)
        is ExpenseAdd -> expenseAdd(c, cmd, ar, now)
        is ExpenseReport -> expenseReport(c, cmd, ar, now)
        ExpenseUndo -> expenseUndo(c, ar)
        is Calc -> calc(cmd, ar)
        is Convert -> convert(c, cmd, ar)
        is SetRate -> setRate(c, cmd, ar, now.timeInMillis)
        ShowRates -> showRates(c, ar)
        is Torch -> torch(c, cmd, ar)
        is Brightness -> brightness(c, cmd, ar)
        is Dnd -> dnd(c, cmd, ar)
        is Panel -> panel(cmd, ar)
        is OpenApp -> openApp(c, cmd, ar)
        is RoutineDefine -> routineDefine(c, cmd, ar)
        is RoutineRun -> routineRun(c, cmd, ar, now)
        RoutineList -> routineList(c, ar)
        is RoutineDelete -> routineDelete(c, cmd, ar)
    }

    // ---- expenses ----

    private fun money(v: Double) = Nlu2.Eval.format(Math.round(v * 100) / 100.0)

    private fun incomeAdd(c: Context, cmd: IncomeAdd, ar: Boolean, now: Calendar): OfflineResult {
        val book = OfflineStore.expenses(c)
        val e = book.addIncome(cmd.amount, cmd.source, now.timeInMillis)
        OfflineStore.saveExpenses(c, book)
        return OfflineResult(t(ar, "Logged income ${money(e.amount)} EGP (${e.category}).\nBalance: ${money(book.balance())} EGP.", "سجلت دخل ${money(e.amount)} جنيه (${e.category}).\nالرصيد: ${money(book.balance())} جنيه."))
    }

    private fun setBalance(c: Context, cmd: SetBalance, ar: Boolean): OfflineResult {
        val book = OfflineStore.expenses(c)
        book.setBalance(cmd.amount)
        OfflineStore.saveExpenses(c, book)
        return OfflineResult(t(ar, "Balance set to ${money(cmd.amount)} EGP. Income and spending now move it.", "ظبطت الرصيد ${money(cmd.amount)} جنيه. الدخل والمصاريف هتغيّره."))
    }

    private fun showBalance(c: Context, ar: Boolean, now: Calendar): OfflineResult {
        val book = OfflineStore.expenses(c)
        if (!book.hasBudget() && book.items.isEmpty()) return OfflineResult(t(ar, "No budget yet. Try: I have 3000, got paid 5000 salary, spent 50 transport. The Budget screen is in the menu.", "لسه مفيش ميزانية. جرب: معايا 3000، قبضت 5000 مرتب، صرفت 50 مواصلات. شاشة الميزانية في القايمة."))
        val since = Nlu2.periodStart("month", now)
        val r = book.report(since)
        val lines = r.byCategory.take(5).joinToString("\n") { "- ${it.first}: ${money(it.second)}" }
        val head = if (book.hasBudget()) t(ar, "Balance: ${money(book.balance())} EGP\n", "الرصيد: ${money(book.balance())} جنيه\n") else ""
        return OfflineResult(
            head + t(ar, "This month: received ${money(book.income(since))}, spent ${money(r.total)} EGP", "الشهر ده: قبضت ${money(book.income(since))}، صرفت ${money(r.total)} جنيه") +
                (if (lines.isNotEmpty()) "\n$lines" else "")
        )
    }

    private fun expenseAdd(c: Context, cmd: ExpenseAdd, ar: Boolean, now: Calendar): OfflineResult {
        val book = OfflineStore.expenses(c)
        val e = book.add(cmd.amount, cmd.category, cmd.note, now.timeInMillis)
        OfflineStore.saveExpenses(c, book)
        val today = book.report(Nlu2.periodStart("today", now)).total
        val what = (e.category + if (e.note.isNotBlank()) " " + e.note else "").trim()
        val bal = if (book.hasBudget()) t(ar, "\nBalance: ${money(book.balance())} EGP.", "\nالرصيد: ${money(book.balance())} جنيه.") else ""
        return OfflineResult(t(ar, "Logged ${money(e.amount)} EGP, $what.\nToday so far: ${money(today)} EGP.$bal", "سجلت ${money(e.amount)} جنيه، $what.\nمصاريف النهاردة لحد دلوقتي: ${money(today)} جنيه.$bal"))
    }

    private fun expenseReport(c: Context, cmd: ExpenseReport, ar: Boolean, now: Calendar): OfflineResult {
        val book = OfflineStore.expenses(c)
        val r = book.report(Nlu2.periodStart(cmd.period, now))
        val label = when (cmd.period) {
            "month" -> t(ar, "This month", "الشهر ده")
            "week" -> t(ar, "This week", "الأسبوع ده")
            else -> t(ar, "Today", "النهاردة")
        }
        if (r.count == 0) return OfflineResult(t(ar, "$label: nothing logged. Try: spent 50 transport.", "$label: مفيش مصاريف متسجلة. جرب: صرفت 50 مواصلات."))
        val lines = r.byCategory.joinToString("\n") { "- ${it.first}: ${money(it.second)}" }
        val month = if (cmd.period != "month") "\n" + t(ar, "This month: ", "الشهر ده: ") + money(book.report(Nlu2.periodStart("month", now)).total) + " EGP" else ""
        return OfflineResult(t(ar, "$label: ${money(r.total)} EGP in ${r.count} entries.\n$lines$month", "$label: ${money(r.total)} جنيه في ${r.count} مصروف.\n$lines$month"))
    }

    private fun expenseUndo(c: Context, ar: Boolean): OfflineResult {
        val book = OfflineStore.expenses(c)
        val e = book.undo() ?: return OfflineResult(t(ar, "No expenses to remove.", "مفيش مصاريف تتمسح."))
        OfflineStore.saveExpenses(c, book)
        return OfflineResult(t(ar, "Removed ${money(e.amount)} EGP, ${e.category}.", "مسحت ${money(e.amount)} جنيه، ${e.category}."))
    }

    // ---- calculator, units, currency ----

    private fun calc(cmd: Calc, ar: Boolean): OfflineResult {
        val v = Nlu2.Eval.eval(cmd.expr) ?: return OfflineResult(t(ar, "I could not work that out. Try: 12 * 5 + 3.", "مقدرتش أحسبها. جرب: 12 * 5 + 3."))
        return OfflineResult("${cmd.expr.replace("*", " x ").replace(Regex("\\s+"), " ").trim()} = ${Nlu2.Eval.format(Math.round(v * 1e6) / 1e6)}")
    }

    private fun convert(c: Context, cmd: Convert, ar: Boolean): OfflineResult {
        val rates = RateStore.all(c)
        val a = Nlu2.units[cmd.from]!!
        val b = Nlu2.units[cmd.to]!!
        if (a.dim != b.dim) return OfflineResult(t(ar, "I cannot convert ${cmd.from} to ${cmd.to}, they measure different things.", "مينفعش أحول ${cmd.from} لـ${cmd.to}، دول حاجتين مختلفين."))
        if (a.dim == "money") {
            val missing = listOf(cmd.from, cmd.to).filter { it != "egp" && rates[it] == null }
            if (missing.isNotEmpty()) {
                val code = missing.first()
                return OfflineResult(t(ar, "I have no saved rate for ${code.uppercase()}. Tell me one, like: set $code rate 50.5 (pounds per 1 ${code.uppercase()}).", "معنديش سعر محفوظ لـ${code.uppercase()}. قولي سعره، زي: اظبط سعر $code 50.5 (بالجنيه لكل 1 ${code.uppercase()})."))
            }
        }
        val out = Nlu2.doConvert(cmd.value, cmd.from, cmd.to, rates.mapValues { it.value.egp }) ?: return OfflineResult(t(ar, "I could not convert that.", "مقدرتش أحول ده."))
        val line = "${Nlu2.Eval.format(cmd.value)} ${cmd.from.uppercase()} = ${Nlu2.Eval.format(Math.round(out * 10000) / 10000.0)} ${cmd.to.uppercase()}"
        if (a.dim != "money") return OfflineResult(line)
        val used = listOf(cmd.from, cmd.to).filter { it != "egp" }.joinToString(", ") { code ->
            val r = rates[code]!!
            "1 ${code.uppercase()} = ${Nlu2.Eval.format(r.egp)} EGP (${SimpleDateFormat("d MMM", Locale.US).format(Date(r.at))})"
        }
        return OfflineResult(line + "\n" + t(ar, "Saved rate: $used. Change it with: set usd rate 50.5", "السعر المحفوظ: $used. غيره بـ: اظبط سعر usd 50.5"))
    }

    private fun setRate(c: Context, cmd: SetRate, ar: Boolean, now: Long): OfflineResult {
        RateStore.set(c, cmd.code, cmd.rate, now)
        return OfflineResult(t(ar, "Saved: 1 ${cmd.code.uppercase()} = ${Nlu2.Eval.format(cmd.rate)} EGP. I will use it until you change it.", "حفظت: 1 ${cmd.code.uppercase()} = ${Nlu2.Eval.format(cmd.rate)} جنيه. هستخدمه لحد ما تغيره."))
    }

    private fun showRates(c: Context, ar: Boolean): OfflineResult {
        val r = RateStore.all(c)
        if (r.isEmpty()) return OfflineResult(t(ar, "No rates saved yet. Say: set usd rate 50.5", "مفيش أسعار محفوظة. قول: اظبط سعر usd 50.5"))
        return OfflineResult(t(ar, "Saved rates (EGP per 1):\n", "الأسعار المحفوظة (جنيه لكل 1):\n") + r.entries.joinToString("\n") { "${it.key.uppercase()}: ${Nlu2.Eval.format(it.value.egp)} (${SimpleDateFormat("d MMM yyyy", Locale.US).format(Date(it.value.at))})" })
    }

    // ---- quick settings: only what Android allows, and what is missing is said plainly ----

    private fun torch(c: Context, cmd: Torch, ar: Boolean): OfflineResult {
        return try {
            val cm = c.getSystemService(Context.CAMERA_SERVICE) as android.hardware.camera2.CameraManager
            val id = cm.cameraIdList.firstOrNull {
                cm.getCameraCharacteristics(it).get(android.hardware.camera2.CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            } ?: return OfflineResult(t(ar, "This phone has no flashlight I can reach.", "التليفون ده مفيهوش فلاش أقدر أوصله."))
            cm.setTorchMode(id, cmd.on)
            OfflineResult(if (cmd.on) t(ar, "Flashlight on.", "الكشاف اشتغل.") else t(ar, "Flashlight off.", "الكشاف اتقفل."))
        } catch (e: Exception) {
            OfflineResult(t(ar, "Android would not let me switch the flashlight (${e.javaClass.simpleName}).", "أندرويد مرضيش يشغل الكشاف."))
        }
    }

    private fun brightness(c: Context, cmd: Brightness, ar: Boolean): OfflineResult {
        if (!android.provider.Settings.System.canWrite(c)) {
            val i = Intent(android.provider.Settings.ACTION_MANAGE_WRITE_SETTINGS, android.net.Uri.parse("package:" + c.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            return OfflineResult(
                t(ar, "Changing brightness needs the \"Modify system settings\" permission, and Android only lets you grant it yourself. Opening that screen now: switch it on for this app, then ask again.", "تغيير السطوع محتاج إذن \"تعديل إعدادات النظام\"، وأندرويد بيخليك إنت بس تديه. بفتحلك الشاشة دلوقتي: فعله للتطبيق وبعدين اطلب تاني."),
                intent = i
            )
        }
        return try {
            val r = c.contentResolver
            android.provider.Settings.System.putInt(r, android.provider.Settings.System.SCREEN_BRIGHTNESS_MODE, android.provider.Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
            android.provider.Settings.System.putInt(r, android.provider.Settings.System.SCREEN_BRIGHTNESS, (cmd.percent * 255 / 100).coerceIn(1, 255))
            OfflineResult(t(ar, "Brightness set to ${cmd.percent}%.", "السطوع بقى ${cmd.percent}%."))
        } catch (e: Exception) {
            OfflineResult(t(ar, "Android would not change the brightness.", "أندرويد مرضيش يغير السطوع."))
        }
    }

    private fun dnd(c: Context, cmd: Dnd, ar: Boolean): OfflineResult {
        val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
        if (!nm.isNotificationPolicyAccessGranted) {
            val i = Intent(android.provider.Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            return OfflineResult(
                t(ar, "Silent mode needs \"Do Not Disturb access\" for this app, and Android only lets you grant it yourself. Opening that screen now: switch it on for Personal Assistant, then ask again.", "الصامت محتاج إذن \"الوصول لعدم الإزعاج\" للتطبيق، وأندرويد بيخليك إنت بس تديه. بفتحلك الشاشة: فعله للتطبيق وبعدين اطلب تاني."),
                intent = i
            )
        }
        nm.setInterruptionFilter(if (cmd.on) android.app.NotificationManager.INTERRUPTION_FILTER_ALARMS else android.app.NotificationManager.INTERRUPTION_FILTER_ALL)
        return OfflineResult(
            if (cmd.on) t(ar, "Silent on. Only alarms can make a sound.", "الصامت اشتغل. المنبهات بس هترن.")
            else t(ar, "Sound is back on.", "الصوت رجع.")
        )
    }

    private fun panel(cmd: Panel, ar: Boolean): OfflineResult {
        val i = if (cmd.kind == "wifi") {
            if (android.os.Build.VERSION.SDK_INT >= 29) Intent(android.provider.Settings.Panel.ACTION_INTERNET_CONNECTIVITY) else Intent(android.provider.Settings.ACTION_WIFI_SETTINGS)
        } else Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS)
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return OfflineResult(
            t(ar, "Android does not let apps switch Wi-Fi or Bluetooth on or off. Opening the screen where you can.", "أندرويد مبيخليش التطبيقات تشغل أو تقفل الواي فاي أو البلوتوث. بفتحلك الشاشة اللي تقدر منها."),
            intent = i
        )
    }

    // ---- opening apps and routines ----

    private val appAliases = mapOf(
        "واتساب" to "whatsapp", "واتس اب" to "whatsapp", "واتس" to "whatsapp", "يوتيوب" to "youtube", "فيسبوك" to "facebook",
        "فيس بوك" to "facebook", "انستجرام" to "instagram", "انستا" to "instagram", "تيك توك" to "tiktok", "تليجرام" to "telegram",
        "ماسنجر" to "messenger", "كروم" to "chrome", "جوجل" to "google", "جيميل" to "gmail", "خرايط" to "maps", "الخرايط" to "maps",
        "كاميرا" to "camera", "الكاميرا" to "camera", "الساعه" to "clock", "الاعدادات" to "settings", "اعدادات" to "settings",
        "الصور" to "photos", "المعرض" to "gallery", "الاله الحاسبه" to "calculator", "الحاسبه" to "calculator", "فودافون" to "vodafone",
        "سبوتيفاي" to "spotify", "نتفلكس" to "netflix", "تويتر" to "twitter", "ديسكورد" to "discord", "ستيم" to "steam"
    )

    private fun openApp(c: Context, cmd: OpenApp, ar: Boolean): OfflineResult {
        val key = CommandParser.normalize(cmd.query).trim()
        val query = appAliases[key] ?: appAliases.entries.firstOrNull { key == it.key.let { k -> CommandParser.normalize(k) } }?.value ?: cmd.query
        return when (val r = DeviceActions.resolveApp(c, query)) {
            is DeviceActions.AppOpen.Ready -> OfflineResult(t(ar, "Opening ${r.label}.", "بفتح ${r.label}."), intent = r.intent, snack = c.getString(R.string.snack_app_opened, r.label))
            is DeviceActions.AppOpen.Ambiguous -> OfflineResult(t(ar, "Which one: ${r.labels.joinToString(", ")}?", "أنهي واحد: ${r.labels.joinToString("، ")}؟"))
            is DeviceActions.AppOpen.NotVisible -> OfflineResult(t(ar, c.getString(R.string.app_not_visible, r.query), "مش شايف تطبيق اسمه \"${r.query}\" على التليفون ده. يا إما مش متسطب يا إما أندرويد مخبيه عني."), fallThrough = true)
            is DeviceActions.AppOpen.NoLauncher -> OfflineResult(t(ar, c.getString(R.string.app_no_launcher, r.label), "${r.label} متسطب بس مفيهوش شاشة أقدر أفتحها."))
        }
    }

    private fun routineDefine(c: Context, cmd: RoutineDefine, ar: Boolean): OfflineResult {
        val bad = cmd.steps.filter { step ->
            val p = Nlu.parse(step)
            p == null || p is RoutineRun || p is RoutineDefine
        }
        if (bad.isNotEmpty()) return OfflineResult(
            t(ar, "I did not save \"${cmd.name}\". I do not understand these steps: ${bad.joinToString(", ")}. Steps are normal commands, like: open Wild Rift, silent mode, flashlight on.", "مسجلتش \"${cmd.name}\". مفهمتش الخطوات دي: ${bad.joinToString("، ")}. الخطوات أوامر عادية زي: افتح Wild Rift، صامت، شغل الكشاف.")
        )
        val all = RoutineStore.all(c)
        all[cmd.name] = cmd.steps
        RoutineStore.save(c, all)
        return OfflineResult(t(ar, "Saved routine \"${cmd.name}\":\n", "حفظت الروتين \"${cmd.name}\":\n") + cmd.steps.mapIndexed { i, s -> "${i + 1}. $s" }.joinToString("\n") + "\n" + t(ar, "Run it by saying: ${cmd.name}", "شغله بإنك تقول: ${cmd.name}"))
    }

    private fun routineRun(c: Context, cmd: RoutineRun, ar: Boolean, now: Calendar): OfflineResult {
        val steps = RoutineStore.all(c)[cmd.name] ?: return OfflineResult(t(ar, "No routine called \"${cmd.name}\".", "مفيش روتين اسمه \"${cmd.name}\"."))
        val lines = ArrayList<String>()
        var intent: Intent? = null
        var opened = 0
        var notif = false
        var snack: String? = null
        for (step in steps) {
            val p = Nlu.parse(step, now)
            if (p == null || p is RoutineRun || p is RoutineDefine) { lines += t(ar, "Skipped: $step", "عديت: $step"); continue }
            val r = handle(c, p, ar, now)
            lines += r.text
            r.intent?.let { intent = it; opened++ }
            notif = notif || r.askNotifications
            snack = r.snack ?: snack
        }
        if (opened > 1) lines += t(ar, "Android lets me open one screen at a time, so I opened the last one.", "أندرويد بيخليني أفتح شاشة واحدة بس، فتحت آخر واحدة.")
        return OfflineResult(t(ar, "Routine \"${cmd.name}\":\n", "الروتين \"${cmd.name}\":\n") + lines.joinToString("\n"), intent = intent, askNotifications = notif, snack = snack)
    }

    private fun routineList(c: Context, ar: Boolean): OfflineResult {
        val all = RoutineStore.all(c)
        if (all.isEmpty()) return OfflineResult(t(ar, "No routines yet. Try: create routine game mode: open Wild Rift, silent mode", "مفيش روتينات لسه. جرب: اعمل روتين game mode: افتح Wild Rift، صامت"))
        return OfflineResult(all.entries.joinToString("\n\n") { "${it.key}:\n" + it.value.mapIndexed { i, s -> "${i + 1}. $s" }.joinToString("\n") })
    }

    private fun routineDelete(c: Context, cmd: RoutineDelete, ar: Boolean): OfflineResult {
        val all = RoutineStore.all(c)
        if (all.remove(cmd.name) == null) return OfflineResult(t(ar, "No routine called \"${cmd.name}\".", "مفيش روتين اسمه \"${cmd.name}\"."))
        RoutineStore.save(c, all)
        return OfflineResult(t(ar, "Deleted routine \"${cmd.name}\".", "مسحت الروتين \"${cmd.name}\"."))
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

    /** Sets a one-time reminder for a task and returns its id, or null when Android would not schedule it. */
    fun linkReminder(c: Context, at: Long, text: String): Long? {
        val item = ReminderStore.add(c, at, text, "")
        return try {
            ReminderManager.schedule(c, item)
            item.id
        } catch (e: Exception) {
            ReminderStore.remove(c, item.id)
            null
        }
    }

    /** A task is done or gone: its reminder should not fire any more. */
    fun dropReminder(c: Context, e: Entry) {
        if (e.rid == 0L) return
        ReminderStore.get(c, e.rid)?.let { ReminderManager.cancel(c, it) }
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
        if (r.lead > 0) sb.append("\n").append(t(ar, "That is ${r.lead} minutes before the event.", "ده قبل الميعاد بـ${r.lead} دقيقة."))
        else if (r.lead < 0) sb.append("\n").append(t(ar, "That is ${-r.lead} minutes after the event.", "ده بعد الميعاد بـ${-r.lead} دقيقة."))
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
        val body = items.mapIndexed { i, e ->
            val due = if (e.at > 0 && !e.done) "  (" + SimpleDateFormat("d MMM HH:mm", Locale.US).format(Date(e.at)) + ")" else ""
            "${i + 1}. ${if (e.done) "[x]" else "[ ]"} ${e.text}$due"
        }.joinToString("\n")
        return t(ar, "$title ($open open):\n$body", "$title ($open لسه):\n$body")
    }

    private fun listAdd(c: Context, cmd: Local.ListAdd, ar: Boolean): OfflineResult {
        if (cmd.items.isEmpty()) return OfflineResult(t(ar, "What should I add? Try: add milk to the list.", "أضيف إيه؟ جرب: ضيف لبن للقايمة."))
        val book = OfflineStore.lists(c)
        var linked: String? = null
        val name = if (cmd.list == "tasks") {
            // "add task call dad at 5 pm" also sets a reminder, using the same time rules as "remind me".
            for (item in cmd.items) {
                val prefix = if (item.any { it in '\u0600'..'\u06FF' }) "فكرني " else "remind me "
                val r = if (cmd.items.size == 1) Nlu.parse(prefix + item) as? Local.Remind else null
                if (r != null && r.repeat.isEmpty() && r.at > System.currentTimeMillis() && r.text.isNotBlank()) {
                    val rid = linkReminder(c, r.at, r.text)
                    if (rid != null) { book.addTask(r.text, r.at, rid); linked = whenText(r.at, System.currentTimeMillis(), ar); continue }
                }
                book.addTask(item)
            }
            "tasks"
        } else book.add(cmd.list, cmd.items)
        OfflineStore.saveLists(c, book)
        val extra = linked?.let { t(ar, "Reminder set for $it.\n", "ظبطت تذكير $it.\n") } ?: ""
        return OfflineResult(t(ar, "Added ${cmd.items.joinToString(", ")}.\n", "ضفت ${cmd.items.joinToString("، ")}.\n") + extra + render(name, book.lists[name]!!, ar))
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
        dropReminder(c, e)
        OfflineStore.saveLists(c, book)
        return OfflineResult(t(ar, "Ticked off ${e.text}.\n", "شطبت ${e.text}.\n") + render(h.list, book.lists[h.list]!!, ar))
    }

    private fun listRemove(c: Context, cmd: Local.ListRemove, ar: Boolean): OfflineResult {
        val book = OfflineStore.lists(c)
        val h = book.find(cmd.list, cmd.item)
        hitMessage(h, cmd.item, ar)?.let { return OfflineResult(it) }
        h as ListBook.Hit.Found
        val e = book.remove(h)
        dropReminder(c, e)
        val left = book.lists[h.list].orEmpty()
        if (left.isEmpty()) book.lists.remove(h.list)
        OfflineStore.saveLists(c, book)
        return OfflineResult(t(ar, "Removed ${e.text}.", "شيلت ${e.text}.") + if (left.isEmpty()) "" else "\n" + render(h.list, left, ar))
    }

    private fun listClear(c: Context, cmd: Local.ListClear, ar: Boolean): OfflineResult {
        val book = OfflineStore.lists(c)
        val doomed = (if (cmd.list != null) listOfNotNull(book.lists[cmd.list]) else book.lists.values.toList()).flatten().filter { !cmd.onlyDone || it.done }
        doomed.forEach { dropReminder(c, it) }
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
