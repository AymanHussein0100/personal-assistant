package com.aymanhussein.personalassistant

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build

/** Fires the alarm, then posts the notification. Stays quiet if it is not allowed to post. */
class ReminderReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == ACTION_REMINDER) {
            val id = intent.getLongExtra(EXTRA_ID, 0L)
            val text = intent.getStringExtra(EXTRA_TEXT).orEmpty()
            val fired = ReminderStore.get(context, id)
            ReminderStore.remove(context, id)
            post(context, id, text, late = false)
            if (fired != null) ReminderManager.rollForward(context, fired)
            return
        }
        if (intent.action != ACTION_FIRE) return

        ReminderScheduler.ensureChannel(context)

        if (!canPostNotifications(context)) return

        val openApp = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = Notification.Builder(context, ReminderScheduler.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.notification_title))
            .setContentText(context.getString(R.string.notification_text))
            .setContentIntent(openApp)
            .setAutoCancel(true)
            .build()

        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        try {
            manager.notify(NOTIFICATION_ID, notification)
        } catch (e: SecurityException) {
            // Permission disappeared in the meantime. Nothing to show, nothing to crash.
        }
    }

    companion object {
        const val ACTION_REMINDER = "com.aymanhussein.personalassistant.action.REMINDER"
        const val EXTRA_ID = "id"
        const val EXTRA_TEXT = "text"

        fun canPostNotifications(context: Context): Boolean {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
            return context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        }

        /** Posts one reminder notification. Stays quiet if notifications are not allowed. */
        fun post(context: Context, id: Long, text: String, late: Boolean) {
            ReminderScheduler.ensureChannel(context)
            if (!canPostNotifications(context)) return
            val openApp = PendingIntent.getActivity(
                context, 0, Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val body = if (late) text + " " + context.getString(R.string.reminder_late) else text
            val n = Notification.Builder(context, ReminderScheduler.CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(context.getString(R.string.reminder_title))
                .setContentText(body)
                .setStyle(Notification.BigTextStyle().bigText(body))
                .setCategory(Notification.CATEGORY_REMINDER)
                .setContentIntent(openApp)
                .setAutoCancel(true)
                .build()
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            try {
                manager.notify((id and 0x3fffffff).toInt() + 3000, n)
            } catch (e: SecurityException) {
            }
        }

        const val ACTION_FIRE = "com.aymanhussein.personalassistant.action.FIRE_REMINDER"
        private const val NOTIFICATION_ID = 2001
    }
}
