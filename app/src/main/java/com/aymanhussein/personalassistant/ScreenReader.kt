package com.aymanhussein.personalassistant

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Rect
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import androidx.core.app.NotificationCompat

/** One thing on the screen that can be pressed, typed into or toggled. Read only: nothing here taps. */
data class ScreenElement(val label: String, val type: String, val bounds: String)

/** What the service could see on one screen. */
data class ScreenSnapshot(
    val packageName: String,
    val appLabel: String,
    val texts: List<String>,
    val elements: List<ScreenElement>,
    val truncated: Boolean
) {
    /** A compact, deduplicated form for the model. Kept small on purpose. */
    fun asModelText(): String {
        val b = StringBuilder()
        b.append("App: ").append(appLabel).append(" (").append(packageName).append(")\n")
        b.append("Screen text:\n")
        if (texts.isEmpty()) b.append("(no readable text)\n") else texts.forEach { b.append("- ").append(it).append('\n') }
        b.append("Pressable or editable elements:\n")
        if (elements.isEmpty()) b.append("(none)\n") else elements.forEach { b.append("- [").append(it.type).append("] ").append(it.label).append(" at ").append(it.bounds).append('\n') }
        if (truncated) b.append("(The screen was long, so the end of it was cut off.)\n")
        return b.toString().trim()
    }
}

/** The apps the user has let the service read. Empty by default: nothing is readable until he opts in. */
object ScreenAllowlist {
    private const val PREFS = "screen_allow"

    fun allowed(context: Context): Set<String> =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getStringSet("packages", emptySet())?.toSet() ?: emptySet()

    fun isAllowed(context: Context, pkg: String): Boolean = pkg in allowed(context)

    fun setAllowed(context: Context, pkg: String, on: Boolean) {
        val now = allowed(context).toMutableSet()
        if (on) now += pkg else now -= pkg
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putStringSet("packages", now).apply()
    }
}

/** Tracks whether the user has switched the service on, and holds the live service while it runs. */
object ScreenReading {
    @Volatile
    var service: ScreenReaderService? = null
        private set

    fun isOn(): Boolean = service != null

    /** True when Android lists the service as enabled, even if it has not connected yet. */
    fun isEnabled(context: Context): Boolean {
        if (service != null) return true
        val am = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager ?: return false
        if (!am.isEnabled) return false
        return am.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK).any {
            it.resolveInfo?.serviceInfo?.packageName == context.packageName &&
                it.resolveInfo?.serviceInfo?.name == ScreenReaderService::class.java.name
        }
    }

    internal fun attach(s: ScreenReaderService) {
        service = s
    }

    internal fun detach(s: ScreenReaderService) {
        if (service === s) service = null
    }
}

/**
 * Read-only screen reader. It collects the text and the pressable elements of the app the user chose in
 * Settings, and nothing else. It has no tap, swipe or type path: the service never calls performAction.
 */
class ScreenReaderService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        ScreenReading.attach(this)
        postNotification()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Events are only used to know which app is in front. Nothing is stored from them.
        val pkg = event?.packageName?.toString() ?: return
        if (!ScreenAllowlist.isAllowed(this, pkg)) return
    }

    override fun onInterrupt() {}

    override fun onUnbind(intent: Intent?): Boolean {
        finish()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        finish()
        super.onDestroy()
    }

    /** Called by the in-app Stop button and by the notification action. */
    fun disableNow() {
        try {
            disableSelf()
        } catch (e: Exception) {
            finish()
        }
    }

    private fun finish() {
        ScreenReading.detach(this)
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        try {
            nm?.cancel(NOTIFICATION_ID)
        } catch (e: Exception) {
        }
    }

    private fun postNotification() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, getString(R.string.screen_channel), NotificationManager.IMPORTANCE_LOW).apply {
                    description = getString(R.string.screen_channel_description)
                    setShowBadge(false)
                }
            )
        }
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stop = PendingIntent.getBroadcast(
            this, 1, Intent(this, ScreenStopReceiver::class.java).setAction(ScreenStopReceiver.ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val n: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.screen_notification_title))
            .setContentText(getString(R.string.screen_notification_text))
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(open)
            .addAction(0, getString(R.string.screen_stop), stop)
            .build()
        try {
            nm.notify(NOTIFICATION_ID, n)
        } catch (e: Exception) {
        }
    }

    /** Reads the screen in front, or null when there is nothing to read. */
    fun snapshot(): ScreenSnapshot? {
        val root = try {
            rootInActiveWindow
        } catch (e: Exception) {
            null
        } ?: return null
        val pkg = root.packageName?.toString().orEmpty()
        val label = try {
            val pm = packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
        } catch (e: Exception) {
            pkg
        }
        val texts = LinkedHashSet<String>()
        val elements = LinkedHashMap<String, ScreenElement>()
        var seen = 0
        var truncated = false
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        while (queue.isNotEmpty()) {
            val n = queue.removeFirst()
            if (seen++ >= MAX_NODES) {
                truncated = true
                break
            }
            val raw = (n.text?.toString()?.takeIf { it.isNotBlank() } ?: n.contentDescription?.toString())
            val label2 = raw?.replace(Regex("\\s+"), " ")?.trim().orEmpty()
            if (label2.isNotEmpty() && label2.length <= 160) {
                if (n.isClickable || n.isEditable || n.isCheckable || n.isScrollable) {
                    val key = label2 + "|" + typeOf(n)
                    if (key !in elements && elements.size < MAX_ELEMENTS) {
                        val r = Rect()
                        n.getBoundsInScreen(r)
                        elements[key] = ScreenElement(label2, typeOf(n), "${r.left},${r.top} ${r.width()}x${r.height()}")
                    } else if (key !in elements) {
                        truncated = true
                    }
                } else if (texts.size < MAX_TEXTS) {
                    texts += label2
                } else {
                    truncated = true
                }
            }
            for (i in 0 until n.childCount) {
                n.getChild(i)?.let { queue.add(it) }
            }
        }
        return ScreenSnapshot(pkg, label, texts.toList(), elements.values.toList(), truncated)
    }

    private fun typeOf(n: AccessibilityNodeInfo): String {
        val cls = n.className?.toString().orEmpty()
        return when {
            n.isEditable -> "text field"
            n.isCheckable -> "checkbox"
            cls.contains("Button", ignoreCase = true) -> "button"
            cls.contains("EditText", ignoreCase = true) -> "text field"
            n.isScrollable -> "scrollable list"
            else -> cls.substringAfterLast('.').ifEmpty { "element" }
        }
    }

    companion object {
        private const val CHANNEL_ID = "screen_reading"
        private const val NOTIFICATION_ID = 4001
        private const val MAX_NODES = 700
        private const val MAX_TEXTS = 120
        private const val MAX_ELEMENTS = 80
    }
}

/** The Stop action on the notification, so screen reading can be turned off without opening the app. */
class ScreenStopReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action == ACTION_STOP) {
            ScreenReading.service?.disableNow()
        }
    }

    companion object {
        const val ACTION_STOP = "com.aymanhussein.personalassistant.action.STOP_SCREEN_READING"
    }
}
