package com.aymanhussein.personalassistant

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject

/** Reminders that post a real notification (separate from the Clock app's alarms). Kept in preferences so they survive a reboot. */
object ReminderStore {
    private const val FILE = "reminders"

    data class Item(val id: Long, val at: Long, val text: String, val repeat: String = "")

    private fun prefs(c: Context) = c.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    @Synchronized
    fun all(c: Context): List<Item> {
        val raw = prefs(c).getString("list", null) ?: return emptyList()
        return try {
            val a = JSONArray(raw)
            (0 until a.length()).map { val o = a.getJSONObject(it); Item(o.getLong("id"), o.getLong("at"), o.getString("text"), o.optString("repeat")) }
        } catch (e: Exception) {
            emptyList()
        }
    }

    @Synchronized
    private fun save(c: Context, items: List<Item>) {
        val a = JSONArray()
        items.forEach { a.put(JSONObject().put("id", it.id).put("at", it.at).put("text", it.text).put("repeat", it.repeat)) }
        prefs(c).edit().putString("list", a.toString()).apply()
    }

    @Synchronized
    fun add(c: Context, at: Long, text: String, repeat: String = ""): Item {
        val item = Item(System.currentTimeMillis() * 1000 + (0..999).random(), at, text, repeat)
        save(c, all(c) + item)
        return item
    }

    @Synchronized
    fun remove(c: Context, id: Long) = save(c, all(c).filter { it.id != id })

    @Synchronized
    fun get(c: Context, id: Long): Item? = all(c).firstOrNull { it.id == id }
}

object ReminderManager {
    data class Scheduled(val exact: Boolean)

    private fun pending(c: Context, id: Long, text: String): PendingIntent =
        PendingIntent.getBroadcast(
            c,
            (id and 0x7fffffff).toInt(),
            Intent(c, ReminderReceiver::class.java)
                .setAction(ReminderReceiver.ACTION_REMINDER)
                .setData(Uri.parse("pa-reminder://$id"))
                .putExtra(ReminderReceiver.EXTRA_ID, id)
                .putExtra(ReminderReceiver.EXTRA_TEXT, text),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    fun schedule(c: Context, item: ReminderStore.Item): Scheduled {
        val am = c.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = pending(c, item.id, item.text)
        if (am.canScheduleExactAlarmsCompat()) {
            try {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, item.at, pi)
                return Scheduled(true)
            } catch (e: SecurityException) {
            }
        }
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, item.at, pi)
        return Scheduled(false)
    }

    fun cancel(c: Context, item: ReminderStore.Item) {
        val am = c.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        am.cancel(pending(c, item.id, item.text))
        ReminderStore.remove(c, item.id)
    }

    /** Puts the next round of a repeating reminder in place after one fired. */
    fun rollForward(c: Context, fired: ReminderStore.Item) {
        if (fired.repeat.isEmpty()) return
        val next = RepeatRule.next(fired.at, fired.repeat, System.currentTimeMillis())
        schedule(c, ReminderStore.add(c, next, fired.text, fired.repeat))
    }

    /** After a reboot or an app update: put the future reminders back, and show the ones that came due while the phone was off. */
    fun restoreAll(c: Context) {
        val now = System.currentTimeMillis()
        for (item in ReminderStore.all(c)) {
            if (item.at > now) schedule(c, item)
            else {
                ReminderStore.remove(c, item.id)
                if (now - item.at < 24 * 60 * 60 * 1000L) ReminderReceiver.post(c, item.id, item.text, late = true)
                rollForward(c, item)
            }
        }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            ReminderManager.restoreAll(context)
            CountdownWidget.refresh(context)
        }
    }
}
