package com.aymanhussein.personalassistant

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings

/** The state of one permission, as Android reports it right now. */
enum class PermState { GRANTED, DENIED, NOT_NEEDED, UNAVAILABLE }

/** A system screen the app can open for a permission. */
enum class PermTarget { Notifications, ExactAlarms, Calendar, Microphone, InstallApps, Accessibility, AppDetails }

/**
 * Reads the real permission state from Android. Nothing here caches a value: the screens call it
 * again every time they come back to the foreground, so what is shown is what Android says.
 */
object AppPermissions {

    private fun granted(context: Context, permission: String): Boolean =
        context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    fun notifications(context: Context): PermState {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (!granted(context, Manifest.permission.POST_NOTIFICATIONS)) return PermState.DENIED
        }
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return PermState.UNAVAILABLE
        return if (nm.areNotificationsEnabled()) PermState.GRANTED else PermState.DENIED
    }

    fun exactAlarms(context: Context): PermState {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return PermState.NOT_NEEDED
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return PermState.UNAVAILABLE
        return if (am.canScheduleExactAlarms()) PermState.GRANTED else PermState.DENIED
    }

    fun calendar(context: Context): PermState =
        if (granted(context, Manifest.permission.READ_CALENDAR) && granted(context, Manifest.permission.WRITE_CALENDAR)) {
            PermState.GRANTED
        } else {
            PermState.DENIED
        }

    fun microphone(context: Context): PermState =
        if (granted(context, Manifest.permission.RECORD_AUDIO)) PermState.GRANTED else PermState.DENIED

    /** Screen reading: on only when the user switched the service on in Android's accessibility settings. */
    fun accessibility(context: Context): PermState =
        if (ScreenReading.isEnabled(context)) PermState.GRANTED else PermState.DENIED

    fun installApps(context: Context): PermState = try {
        if (context.packageManager.canRequestPackageInstalls()) PermState.GRANTED else PermState.DENIED
    } catch (e: Exception) {
        PermState.UNAVAILABLE
    }

    /** Runtime permissions that can be asked for in place, without leaving the app. */
    fun canAskInApp(target: PermTarget): Boolean =
        target == PermTarget.Calendar || target == PermTarget.Microphone || target == PermTarget.Notifications

    /**
     * The exact system screen for a permission, or null when this Android version has no such screen.
     * Runtime permissions that were refused for good are changed on the app's own permissions page.
     */
    fun intentFor(context: Context, target: PermTarget): Intent? {
        val pkg = Uri.parse("package:" + context.packageName)
        return when (target) {
            PermTarget.Notifications ->
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            PermTarget.ExactAlarms ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, pkg)
                } else null
            PermTarget.InstallApps -> Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, pkg)
            PermTarget.Accessibility -> Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
            PermTarget.Calendar, PermTarget.Microphone, PermTarget.AppDetails ->
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg)
        }
    }
}
