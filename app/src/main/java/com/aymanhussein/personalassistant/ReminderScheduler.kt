package com.aymanhussein.personalassistant

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent

/**
 * Schedules the single test reminder this version ships with.
 * Nothing here throws at the caller: every failure comes back as a message.
 */
object ReminderScheduler {

    const val CHANNEL_ID = "reminders"
    const val DELAY_MILLIS = 10_000L
    private const val REQUEST_CODE = 1001

    data class Result(val message: String, val needsExactAlarmSetup: Boolean)

    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.channel_reminders),
                NotificationManager.IMPORTANCE_HIGH
            )
            channel.description = context.getString(R.string.channel_reminders_description)
            manager.createNotificationChannel(channel)
        }
    }

    fun schedule(context: Context): Result {
        ensureChannel(context)
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val triggerAt = System.currentTimeMillis() + DELAY_MILLIS
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            REQUEST_CODE,
            Intent(context, ReminderReceiver::class.java).setAction(ReminderReceiver.ACTION_FIRE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val exactAllowed = alarmManager.canScheduleExactAlarmsCompat()

        if (exactAllowed) {
            try {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pendingIntent)
                return Result(context.getString(R.string.status_scheduled_exact), false)
            } catch (e: SecurityException) {
                // Permission was revoked between the check and the call; fall through to the inexact path.
            }
        }

        return try {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pendingIntent)
            if (exactAllowed) {
                Result(context.getString(R.string.status_scheduled_inexact_fallback), false)
            } else {
                Result(context.getString(R.string.status_scheduled_inexact), true)
            }
        } catch (e: Exception) {
            Result(
                context.getString(R.string.status_schedule_failed, e.message ?: e.javaClass.simpleName),
                false
            )
        }
    }
}

/** Exact alarms only became a user-granted permission in Android 12 (API 31). */
fun AlarmManager.canScheduleExactAlarmsCompat(): Boolean =
    android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.S || canScheduleExactAlarms()
