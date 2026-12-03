package com.aymanhussein.personalassistant

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat

/**
 * Notifications for the assistant itself: a reply that arrived while he was not looking, and a card that is
 * waiting for his answer. A separate channel from reminders, so one can be muted without the other.
 */
object Notify {
    const val EXTRA_MESSAGE_ID = "open_message_id"
    private const val CHANNEL = "assistant"
    private const val ID_REPLY = 5001
    private const val ID_ANSWER = 5002

    fun ensureChannel(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, context.getString(R.string.notify_channel), NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = context.getString(R.string.notify_channel_description)
                    setShowBadge(true)
                }
            )
        }
    }

    private fun openIntent(context: Context, messageId: Long): PendingIntent = PendingIntent.getActivity(
        context,
        (messageId and 0x7fffffff).toInt(),
        Intent(context, MainActivity::class.java)
            .putExtra(EXTRA_MESSAGE_ID, messageId)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun oneLine(text: String, max: Int = 180): String {
        val flat = text.replace(Regex("\\s+"), " ").trim()
        return if (flat.length > max) flat.take(max - 1) + "…" else flat
    }

    /** A reply finished while the app was not in front. Tapping opens the chat at that message. */
    fun reply(context: Context, text: String, messageId: Long) {
        if (!ReminderReceiver.canPostNotifications(context)) return
        ensureChannel(context)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val body = oneLine(text)
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.notify_reply_title))
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setContentIntent(openIntent(context, messageId))
            .build()
        try {
            nm.notify(ID_REPLY, n)
        } catch (e: Exception) {
        }
    }

    /** Something in the chat is waiting for him: a calendar card, or a decision the assistant needs. */
    fun needsAnswer(context: Context, text: String, messageId: Long) {
        if (!ReminderReceiver.canPostNotifications(context)) return
        ensureChannel(context)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val body = oneLine(text)
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.notify_answer_title))
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setContentIntent(openIntent(context, messageId))
            .build()
        try {
            nm.notify(ID_ANSWER, n)
        } catch (e: Exception) {
        }
    }

    /** Called when he answers, so the "needs an answer" notification does not linger. */
    fun clearAnswer(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        try {
            nm.cancel(ID_ANSWER)
        } catch (e: Exception) {
        }
    }
}
