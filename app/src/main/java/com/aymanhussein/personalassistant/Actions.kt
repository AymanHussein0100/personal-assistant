package com.aymanhussein.personalassistant

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaRecorder
import android.os.Build
import android.provider.AlarmClock
import android.provider.CalendarContract
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/** The things the assistant can do on the phone. Each one is small and checks its own input. */
object DeviceActions {

    /** Builds the Clock app's set-alarm intent. The user confirms in the Clock app. */
    fun alarmIntent(context: Context, hour: Int, minute: Int, label: String?): Intent =
        Intent(AlarmClock.ACTION_SET_ALARM)
            .putExtra(AlarmClock.EXTRA_HOUR, hour)
            .putExtra(AlarmClock.EXTRA_MINUTES, minute)
            .putExtra(AlarmClock.EXTRA_MESSAGE, label?.takeIf { it.isNotBlank() }?.take(60) ?: context.getString(R.string.app_name))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** Accepts "07:30", "7:30", "19:00", "7". Returns hour to minute or null. */
    fun parseTime(raw: String): Pair<Int, Int>? {
        val m = Regex("""^\s*(\d{1,2})(?:\s*[:.]\s*(\d{2}))?\s*$""").find(CommandParser.normalize(raw)) ?: return null
        val h = m.groupValues[1].toInt()
        val min = m.groupValues[2].ifEmpty { "0" }.toInt()
        return if (h in 0..23 && min in 0..59) h to min else null
    }

    data class AppMatch(val label: String, val packageName: String)

    fun launchableApps(context: Context): List<AppMatch> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        @Suppress("DEPRECATION")
        val list = pm.queryIntentActivities(intent, 0)
        return list.map { AppMatch(it.loadLabel(pm).toString(), it.activityInfo.packageName) }
            .filter { it.packageName != context.packageName }
            .distinctBy { it.packageName }
    }

    /** Finds installed launcher apps for a name or package. */
    fun findApps(context: Context, query: String): List<AppMatch> {
        val q = CommandParser.normalize(query).trim()
        if (q.isEmpty()) return emptyList()
        val apps = launchableApps(context)
        apps.filter { it.packageName.equals(query.trim(), ignoreCase = true) }.takeIf { it.isNotEmpty() }?.let { return it }
        val labelOf = { a: AppMatch -> CommandParser.normalize(a.label).trim() }
        apps.filter { labelOf(it) == q }.takeIf { it.isNotEmpty() }?.let { return it }
        apps.filter { labelOf(it).contains(q) || (labelOf(it).length >= 3 && q.contains(labelOf(it))) }
            .takeIf { it.isNotEmpty() }?.let { return it }
        return apps.filter { it.packageName.contains(q.replace(" ", ""), ignoreCase = true) && q.length >= 4 }
    }

    fun launchIntent(context: Context, packageName: String): Intent? =
        context.packageManager.getLaunchIntentForPackage(packageName)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** What happened when the assistant looked for an app to open. Each case gets its own message. */
    sealed class AppOpen {
        data class Ready(val label: String, val intent: Intent) : AppOpen()
        data class Ambiguous(val labels: List<String>) : AppOpen()
        /** Nothing on this phone answers to that name, as far as Android lets the app see. */
        data class NotVisible(val query: String) : AppOpen()
        /** The app is installed but has no screen the assistant may open. */
        data class NoLauncher(val label: String) : AppOpen()
    }

    fun resolveApp(context: Context, query: String): AppOpen {
        val found = findApps(context, query)
        if (found.size > 1) return AppOpen.Ambiguous(found.take(5).map { it.label })
        val single = found.firstOrNull()
        if (single == null) {
            val pkg = query.trim()
            if (pkg.contains('.')) {
                try {
                    val info = context.packageManager.getPackageInfo(pkg, 0)
                    val label = info.applicationInfo?.let { context.packageManager.getApplicationLabel(it).toString() } ?: pkg
                    return AppOpen.NoLauncher(label)
                } catch (e: Exception) {
                    // not installed, or installed but hidden from this app
                }
            }
            return AppOpen.NotVisible(query.trim().take(40))
        }
        val intent = launchIntent(context, single.packageName) ?: return AppOpen.NoLauncher(single.label)
        return AppOpen.Ready(single.label, intent)
    }

    private val startFormats = listOf("yyyy-MM-dd'T'HH:mm", "yyyy-MM-dd'T'HH:mm:ss", "yyyy-MM-dd HH:mm")

    fun parseStart(raw: String): Long? {
        for (f in startFormats) {
            try {
                val fmt = SimpleDateFormat(f, Locale.US).apply { isLenient = false; timeZone = TimeZone.getDefault() }
                return fmt.parse(raw.trim().take(19))?.time ?: continue
            } catch (e: Exception) {
            }
        }
        return null
    }

    fun hasCalendarPermission(context: Context): Boolean =
        context.checkSelfPermission(android.Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED &&
            context.checkSelfPermission(android.Manifest.permission.WRITE_CALENDAR) == PackageManager.PERMISSION_GRANTED

    sealed class InsertResult {
        data class Added(val calendarName: String) : InsertResult()

        /** [kind] says which cause it was, so the app can name it instead of saying "something failed". */
        data class Failed(val kind: FailKind, val detail: String = "") : InsertResult()

        enum class FailKind { NO_PERMISSION, NO_CALENDAR, READ_ONLY, REJECTED, OTHER }
    }

    /** Writes the event into the phone's calendar. Needs READ_CALENDAR and WRITE_CALENDAR. Blocking. */
    fun insertEvent(context: Context, title: String, startMillis: Long, durationMin: Int): InsertResult {
        return try {
            val resolver = context.contentResolver
            var calId: Long? = null
            var calName = ""
            var bestScore = -1
            var calendars = 0
            resolver.query(
                CalendarContract.Calendars.CONTENT_URI,
                arrayOf(
                    CalendarContract.Calendars._ID,
                    CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
                    CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL,
                    CalendarContract.Calendars.IS_PRIMARY,
                    CalendarContract.Calendars.VISIBLE
                ),
                null, null, null
            )?.use { c ->
                while (c.moveToNext()) {
                    calendars++
                    val access = c.getInt(2)
                    if (access < CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR) continue
                    val score = (if (c.getInt(3) == 1) 2 else 0) + (if (c.getInt(4) == 1) 1 else 0)
                    if (score > bestScore) {
                        bestScore = score
                        calId = c.getLong(0)
                        calName = c.getString(1) ?: ""
                    }
                }
            }
            val id = calId ?: return InsertResult.Failed(
                if (calendars == 0) InsertResult.FailKind.NO_CALENDAR else InsertResult.FailKind.READ_ONLY,
                "calendars=$calendars"
            )
            val values = ContentValues().apply {
                put(CalendarContract.Events.CALENDAR_ID, id)
                put(CalendarContract.Events.TITLE, title)
                put(CalendarContract.Events.DTSTART, startMillis)
                put(CalendarContract.Events.DTEND, startMillis + durationMin * 60_000L)
                put(CalendarContract.Events.EVENT_TIMEZONE, TimeZone.getDefault().id)
            }
            val uri = resolver.insert(CalendarContract.Events.CONTENT_URI, values)
            if (uri != null && ContentUris.parseId(uri) > 0) InsertResult.Added(calName)
            else InsertResult.Failed(InsertResult.FailKind.REJECTED, "insert returned no row")
        } catch (e: SecurityException) {
            InsertResult.Failed(InsertResult.FailKind.NO_PERMISSION, e.javaClass.simpleName)
        } catch (e: Exception) {
            InsertResult.Failed(InsertResult.FailKind.OTHER, e.javaClass.simpleName)
        }
    }

    /** Fallback: the Calendar app's own add-event screen, prefilled. No permission needed. */
    fun calendarInsertIntent(title: String, startMillis: Long, durationMin: Int): Intent =
        Intent(Intent.ACTION_INSERT)
            .setData(CalendarContract.Events.CONTENT_URI)
            .putExtra(CalendarContract.Events.TITLE, title)
            .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, startMillis)
            .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, startMillis + durationMin * 60_000L)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}

/** Records a voice note to an AAC .m4a file in app storage. Nothing is uploaded anywhere. */
class VoiceRecorder(private val context: Context) {
    private var recorder: MediaRecorder? = null
    private var file: File? = null
    private var startedAt = 0L

    val isRecording: Boolean get() = recorder != null
    val elapsedMs: Long get() = if (recorder != null) System.currentTimeMillis() - startedAt else 0L

    fun start(): Boolean {
        if (recorder != null) return true
        val dir = File(context.filesDir, "voice").apply { mkdirs() }
        val f = File(dir, "voice-${System.currentTimeMillis()}.m4a")
        val r = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(context) else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }
        return try {
            r.setAudioSource(MediaRecorder.AudioSource.MIC)
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioEncodingBitRate(64_000)
            r.setAudioSamplingRate(44_100)
            r.setMaxDuration(10 * 60 * 1000)
            r.setOutputFile(f.absolutePath)
            r.prepare()
            r.start()
            recorder = r
            file = f
            startedAt = System.currentTimeMillis()
            true
        } catch (e: Exception) {
            try { r.release() } catch (_: Exception) {}
            f.delete()
            false
        }
    }

    /** Stops and returns the file and its duration, or null when it was too short or failed. */
    fun stop(): Pair<File, Long>? {
        val r = recorder ?: return null
        val f = file
        val duration = elapsedMs
        recorder = null
        file = null
        return try {
            r.stop()
            if (f != null && f.exists() && duration >= 500) f to duration else { f?.delete(); null }
        } catch (e: RuntimeException) {
            f?.delete()
            null
        } finally {
            try { r.release() } catch (_: Exception) {}
        }
    }

    fun cancel() {
        val r = recorder ?: return
        val f = file
        recorder = null
        file = null
        try { r.stop() } catch (_: RuntimeException) {}
        try { r.release() } catch (_: Exception) {}
        f?.delete()
    }
}
