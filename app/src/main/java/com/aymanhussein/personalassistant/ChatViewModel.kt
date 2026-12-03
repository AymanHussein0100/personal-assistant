package com.aymanhussein.personalassistant

import android.app.Application
import android.content.ActivityNotFoundException
import android.content.Intent
import android.provider.AlarmClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicLong

data class ChatMessage(
    val id: Long,
    val text: String,
    val fromUser: Boolean,
    val timeMillis: Long = System.currentTimeMillis(),
    val thinking: Boolean = false
)

/** State of the self-updater, shown as a banner above the chat. */
sealed class UpdateUi {
    object Hidden : UpdateUi()
    object Checking : UpdateUi()
    data class Available(val info: UpdateInfo) : UpdateUi()
    data class Downloading(val info: UpdateInfo, val percent: Int) : UpdateUi()
    data class ReadyToInstall(val info: UpdateInfo, val apk: File) : UpdateUi()
    /** The "install unknown apps" permission is missing. */
    data class NeedsPermission(val info: UpdateInfo, val apk: File) : UpdateUi()
    data class Note(val message: String) : UpdateUi()
}

class ChatViewModel(app: Application) : AndroidViewModel(app) {
    private val ids = AtomicLong(0)
    val messages = mutableStateListOf<ChatMessage>()
    var update by mutableStateOf<UpdateUi>(UpdateUi.Hidden)
        private set
    private var checkedOnLaunch = false

    /** Set by the activity so the Clock app opens from a foreground context. */
    var startActivityHandler: ((Intent) -> Unit)? = null

    init {
        messages += ChatMessage(
            ids.incrementAndGet(),
            app.getString(R.string.chat_welcome),
            fromUser = false
        )
    }

    fun send(raw: String) {
        val text = raw.trim()
        if (text.isEmpty()) return
        messages += ChatMessage(ids.incrementAndGet(), text, fromUser = true)
        val thinkingId = ids.incrementAndGet()
        messages += ChatMessage(thinkingId, "", fromUser = false, thinking = true)
        viewModelScope.launch {
            delay(650) // a short beat so the thinking state is visible; there is no model behind it
            val reply = handle(text)
            val i = messages.indexOfFirst { it.id == thinkingId }
            if (i >= 0) messages[i] = ChatMessage(thinkingId, reply, fromUser = false)
        }
    }

    private fun handle(text: String): String {
        val ctx = getApplication<Application>()
        return when (val cmd = CommandParser.parse(text)) {
            is Command.SetAlarm -> {
                val label = CommandParser.format12h(cmd.hour, cmd.minute)
                val intent = Intent(AlarmClock.ACTION_SET_ALARM)
                    .putExtra(AlarmClock.EXTRA_HOUR, cmd.hour)
                    .putExtra(AlarmClock.EXTRA_MINUTES, cmd.minute)
                    .putExtra(AlarmClock.EXTRA_MESSAGE, ctx.getString(R.string.app_name))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                try {
                    val handler = startActivityHandler
                    if (handler != null) handler(intent) else ctx.startActivity(intent)
                    val note = if (cmd.guessedPeriod) " " + ctx.getString(R.string.alarm_guess_note) else ""
                    ctx.getString(R.string.alarm_opened, label) + note
                } catch (e: ActivityNotFoundException) {
                    ctx.getString(R.string.alarm_no_clock)
                } catch (e: SecurityException) {
                    ctx.getString(R.string.alarm_blocked)
                }
            }
            Command.AlarmWithoutTime -> ctx.getString(R.string.alarm_need_time)
            Command.Unknown -> ctx.getString(R.string.no_brain)
        }
    }

    fun micTapped() {
        val ctx = getApplication<Application>()
        messages += ChatMessage(ids.incrementAndGet(), ctx.getString(R.string.mic_coming_soon), fromUser = false)
    }

    fun checkOnLaunch() {
        if (checkedOnLaunch) return
        checkedOnLaunch = true
        checkForUpdate(manual = false)
    }

    fun checkForUpdate(manual: Boolean) {
        if (update is UpdateUi.Checking || update is UpdateUi.Downloading) return
        val ctx = getApplication<Application>()
        if (manual) update = UpdateUi.Checking
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { Updater.checkLatest(ctx) }
            update = when (result) {
                is UpdateCheck.Available -> UpdateUi.Available(result.info)
                is UpdateCheck.UpToDate ->
                    if (manual) UpdateUi.Note(ctx.getString(R.string.update_up_to_date, result.installed)) else UpdateUi.Hidden
                is UpdateCheck.Failed ->
                    if (manual) UpdateUi.Note(ctx.getString(R.string.update_failed, result.message)) else UpdateUi.Hidden
            }
        }
    }

    fun downloadUpdate(info: UpdateInfo) {
        val ctx = getApplication<Application>()
        update = UpdateUi.Downloading(info, 0)
        viewModelScope.launch {
            try {
                val apk = withContext(Dispatchers.IO) {
                    Updater.download(ctx, info) { pct -> update = UpdateUi.Downloading(info, pct) }
                }
                install(info, apk)
            } catch (e: Exception) {
                update = UpdateUi.Note(ctx.getString(R.string.update_download_failed, e.message ?: e.javaClass.simpleName))
            }
        }
    }

    fun install(info: UpdateInfo, apk: File) {
        val ctx = getApplication<Application>()
        if (!Updater.canInstall(ctx)) {
            update = UpdateUi.NeedsPermission(info, apk)
            return
        }
        update = if (Updater.launchInstaller(ctx, apk)) {
            UpdateUi.ReadyToInstall(info, apk)
        } else {
            UpdateUi.Note(ctx.getString(R.string.update_install_failed))
        }
    }

    fun openInstallSettings() {
        val ctx = getApplication<Application>()
        if (!Updater.openInstallPermissionSettings(ctx)) {
            update = UpdateUi.Note(ctx.getString(R.string.update_settings_missing))
        }
    }

    fun dismissUpdate() {
        update = UpdateUi.Hidden
    }
}
