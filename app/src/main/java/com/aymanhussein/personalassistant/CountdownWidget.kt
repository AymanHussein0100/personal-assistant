package com.aymanhussein.personalassistant

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import java.time.LocalDate

/** The home-screen countdown. Everything it shows is worked out on the phone from one saved date. */
class CountdownWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        for (id in ids) manager.updateAppWidget(id, views(context))
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            Intent.ACTION_DATE_CHANGED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED -> refresh(context)
        }
    }

    companion object {
        fun views(context: Context): RemoteViews {
            val left = Countdown.left(LocalDate.now(), Countdown.endDate(context))
            val v = RemoteViews(context.packageName, R.layout.widget_countdown)
            v.setTextViewText(R.id.widget_days, left.days.toString())
            v.setTextViewText(
                R.id.widget_detail,
                context.getString(R.string.widget_detail, left.weeks, left.weekDays, left.periods, left.periodDays)
            )
            val open = PendingIntent.getActivity(
                context, 0, Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            v.setOnClickPendingIntent(R.id.widget_root, open)
            return v
        }

        fun refresh(context: Context) {
            val m = AppWidgetManager.getInstance(context)
            val ids = m.getAppWidgetIds(ComponentName(context, CountdownWidget::class.java))
            for (id in ids) m.updateAppWidget(id, views(context))
        }
    }
}
