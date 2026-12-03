package com.aymanhussein.personalassistant

import android.app.Application
import android.content.ActivityNotFoundException
import android.content.Intent
import android.media.MediaPlayer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.util.concurrent.atomic.AtomicLong

data class Attachment(val uri: String, val name: String, val mime: String, val sizeBytes: Long) {
    val isImage: Boolean get() = mime.startsWith("image/")
}

data class VoiceNote(val path: String, val durationMs: Long)

enum class EventState { PENDING, ADDED, CANCELLED, FAILED }

data class EventProposal(val title: String, val startMillis: Long, val durationMin: Int, val state: EventState = EventState.PENDING)

data class ChatMessage(
    val id: Long,
    val text: String,
    val fromUser: Boolean,
    val timeMillis: Long = System.currentTimeMillis(),
    val thinking: Boolean = false,
    val attachment: Attachment? = null,
    val voice: VoiceNote? = null,
    val event: EventProposal? = null
)

enum class Screen { Chat, Settings }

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

    var screen by mutableStateOf(Screen.Chat)
        private set
    var hasKey by mutableStateOf(SecureStore.hasKey(app))
        private set
    var model by mutableStateOf(SecureStore.getModel(app))
        private set
    var settingsNote by mutableStateOf<String?>(null)
        private set

    var pendingAttachment by mutableStateOf<Attachment?>(null)
        private set
    var recording by mutableStateOf(false)
        private set
    var recordingMs by mutableStateOf(0L)
        private set
    var playingId by mutableStateOf<Long?>(null)
        private set

    private val recorder = VoiceRecorder(app)
    private var tickJob: Job? = null
    private var player: MediaPlayer? = null
    private val aiHistory = ArrayList<Turn>()

    /** Bumped after every AI call so the usage panel redraws. */
    var usageTick by mutableStateOf(0)
        private set

    /** Set by the activity so the Clock and other apps open from a foreground context. */
    var startActivityHandler: ((Intent) -> Unit)? = null

    init {
        UsageStore.attach(app)
        File(app.filesDir, "voice").listFiles()?.forEach { it.delete() } // chat history is not saved, so old notes go too
        messages += ChatMessage(ids.incrementAndGet(), app.getString(R.string.chat_welcome), fromUser = false)
    }

    private fun ctx(): Application = getApplication()

    private fun launch(intent: Intent) {
        val handler = startActivityHandler
        if (handler != null) handler(intent) else ctx().startActivity(intent)
    }

    fun postAgent(text: String) {
        messages += ChatMessage(ids.incrementAndGet(), text, fromUser = false)
    }

    // ---- navigation and settings ----

    fun openSettings() {
        settingsNote = null
        usageTick++
        screen = Screen.Settings
    }

    fun closeSettings() {
        screen = Screen.Chat
    }

    fun saveKey(raw: String): Boolean {
        val err = SecureStore.saveKey(ctx(), raw)
        hasKey = SecureStore.hasKey(ctx())
        settingsNote = err ?: ctx().getString(R.string.settings_key_saved)
        return err == null
    }

    fun removeKey() {
        SecureStore.clearKey(ctx())
        hasKey = SecureStore.hasKey(ctx())
        aiHistory.clear()
        settingsNote = ctx().getString(R.string.settings_key_removed)
    }

    fun saveModel(raw: String) {
        val err = SecureStore.saveModel(ctx(), raw)
        model = SecureStore.getModel(ctx())
        settingsNote = err ?: ctx().getString(R.string.settings_model_saved, model)
    }

    // ---- sending ----

    fun attach(a: Attachment?) {
        pendingAttachment = a
    }

    fun send(raw: String) {
        val text = raw.trim()
        val att = pendingAttachment
        if (text.isEmpty() && att == null) return
        pendingAttachment = null
        messages += ChatMessage(ids.incrementAndGet(), text, fromUser = true, attachment = att)
        if (att != null) postAgent(ctx().getString(R.string.media_not_yet))
        if (text.isNotEmpty()) respond(text)
    }

    private fun respond(text: String) {
        val thinkingId = ids.incrementAndGet()
        messages += ChatMessage(thinkingId, "", fromUser = false, thinking = true)
        viewModelScope.launch {
            val reply = if (SecureStore.hasKey(ctx())) aiReply(text) else localReply(text, aiDown = null)
            val i = messages.indexOfFirst { it.id == thinkingId }
            val msg = ChatMessage(thinkingId, reply, fromUser = false)
            if (i >= 0) messages[i] = msg else messages += msg
        }
    }

    private suspend fun aiReply(text: String): String {
        val key = SecureStore.getKey(ctx()) ?: return localReply(text, aiDown = null)
        val result = GeminiClient.chat(key, SecureStore.getModel(ctx()), aiHistory.takeLast(10).toList(), text) { name, args ->
            withContext(Dispatchers.Main) { runTool(name, args) }
        }
        usageTick++
        return when (result) {
            is GeminiResult.Text -> {
                aiHistory += Turn("user", text)
                aiHistory += Turn("model", result.text)
                while (aiHistory.size > 20) aiHistory.removeAt(0)
                result.text
            }
            is GeminiResult.Failure -> localReply(text, aiDown = result.message)
        }
    }

    /** Offline rules. With [aiDown] set, the AI was tried and failed, and that reason is shown. */
    private fun localReply(text: String, aiDown: String?): String {
        val c = ctx()
        return when (val cmd = CommandParser.parse(text)) {
            is Command.SetAlarm -> {
                val label = CommandParser.format12h(cmd.hour, cmd.minute)
                try {
                    launch(DeviceActions.alarmIntent(c, cmd.hour, cmd.minute, null))
                    val note = if (cmd.guessedPeriod) " " + c.getString(R.string.alarm_guess_note) else ""
                    val prefix = if (aiDown != null) aiDown + "\n\n" + c.getString(R.string.ai_down_local_alarm) + " " else ""
                    prefix + c.getString(R.string.alarm_opened, label) + note
                } catch (e: ActivityNotFoundException) {
                    c.getString(R.string.alarm_no_clock)
                } catch (e: SecurityException) {
                    c.getString(R.string.alarm_blocked)
                }
            }
            Command.AlarmWithoutTime -> aiDown ?: c.getString(R.string.alarm_need_time)
            Command.Unknown -> aiDown ?: c.getString(R.string.no_brain)
        }
    }

    // ---- tools the AI can call (run on the main thread) ----

    private fun runTool(name: String, args: JSONObject): JSONObject {
        val c = ctx()
        return when (name) {
            "set_alarm" -> {
                val t = DeviceActions.parseTime(args.optString("time"))
                    ?: return JSONObject().put("error", "time must be HH:MM in 24-hour format")
                try {
                    launch(DeviceActions.alarmIntent(c, t.first, t.second, args.optString("label")))
                    JSONObject().put("status", "clock_alarm_screen_opened")
                        .put("time", "%02d:%02d".format(t.first, t.second))
                        .put("note", "The user still has to tap save in the Clock app. Nothing is saved yet.")
                } catch (e: ActivityNotFoundException) {
                    JSONObject().put("error", "no clock app on this phone can set alarms")
                } catch (e: SecurityException) {
                    JSONObject().put("error", "Android refused to open the clock app")
                }
            }
            "open_app" -> {
                val q = args.optString("app")
                val found = DeviceActions.findApps(c, q)
                when {
                    found.isEmpty() -> JSONObject().put("error", "no installed app matches \"" + q.take(40) + "\"")
                    found.size > 1 -> JSONObject().put("error", "several apps match, ask which one")
                        .put("candidates", org.json.JSONArray(found.take(5).map { it.label }))
                    else -> {
                        val intent = DeviceActions.launchIntent(c, found[0].packageName)
                        if (intent == null) JSONObject().put("error", "that app cannot be opened directly")
                        else try {
                            launch(intent)
                            JSONObject().put("status", "launch_requested").put("app", found[0].label)
                        } catch (e: Exception) {
                            JSONObject().put("error", "Android did not let the app open")
                        }
                    }
                }
            }
            "create_calendar_event" -> {
                val title = args.optString("title").trim().take(120)
                val start = DeviceActions.parseStart(args.optString("start"))
                val dur = args.optInt("duration_minutes", 60).coerceIn(1, 1440)
                when {
                    title.isEmpty() -> JSONObject().put("error", "title is missing")
                    start == null -> JSONObject().put("error", "start must be YYYY-MM-DDTHH:MM local time")
                    else -> {
                        messages += ChatMessage(ids.incrementAndGet(), "", fromUser = false, event = EventProposal(title, start, dur))
                        JSONObject().put("status", "awaiting_user_confirmation_in_chat")
                            .put("note", "A card with Add and Cancel buttons is shown. Nothing is in the calendar yet.")
                    }
                }
            }
            else -> JSONObject().put("error", "unknown tool")
        }
    }

    private fun setEventState(id: Long, state: EventState) {
        val i = messages.indexOfFirst { it.id == id }
        if (i >= 0) {
            val m = messages[i]
            m.event?.let { messages[i] = m.copy(event = it.copy(state = state)) }
        }
    }

    fun cancelEvent(id: Long) {
        setEventState(id, EventState.CANCELLED)
        postAgent(ctx().getString(R.string.event_cancelled))
    }

    /** Called when the user taps Add and calendar permission is already granted or was just granted. */
    fun addEvent(id: Long) {
        val ev = messages.firstOrNull { it.id == id }?.event ?: return
        if (ev.state != EventState.PENDING) return
        viewModelScope.launch {
            val r = withContext(Dispatchers.IO) { DeviceActions.insertEvent(ctx(), ev.title, ev.startMillis, ev.durationMin) }
            when (r) {
                is DeviceActions.InsertResult.Added -> {
                    setEventState(id, EventState.ADDED)
                    postAgent(ctx().getString(R.string.event_added, ev.title, r.calendarName.ifEmpty { "calendar" }))
                }
                is DeviceActions.InsertResult.Failed -> {
                    setEventState(id, EventState.FAILED)
                    openCalendarFallback(ev, r.reason)
                }
            }
        }
    }

    fun eventPermissionDenied(id: Long) {
        val ev = messages.firstOrNull { it.id == id }?.event ?: return
        setEventState(id, EventState.FAILED)
        openCalendarFallback(ev, ctx().getString(R.string.event_no_permission))
    }

    private fun openCalendarFallback(ev: EventProposal, reason: String) {
        try {
            launch(DeviceActions.calendarInsertIntent(ev.title, ev.startMillis, ev.durationMin))
            postAgent(ctx().getString(R.string.event_fallback_opened, reason))
        } catch (e: Exception) {
            postAgent(ctx().getString(R.string.event_failed, reason))
        }
    }

    // ---- voice notes ----

    fun startRecording(): Boolean {
        if (recording) return true
        if (!recorder.start()) {
            postAgent(ctx().getString(R.string.record_failed))
            return false
        }
        recording = true
        recordingMs = 0
        tickJob = viewModelScope.launch {
            while (isActive && recording) {
                recordingMs = recorder.elapsedMs
                delay(200)
            }
        }
        return true
    }

    fun stopRecordingAndSend() {
        if (!recording) return
        recording = false
        tickJob?.cancel()
        val r = recorder.stop()
        if (r == null) {
            postAgent(ctx().getString(R.string.record_too_short))
            return
        }
        messages += ChatMessage(ids.incrementAndGet(), "", fromUser = true, voice = VoiceNote(r.first.absolutePath, r.second))
        postAgent(ctx().getString(R.string.voice_not_yet))
    }

    fun cancelRecording() {
        if (!recording) return
        recording = false
        tickJob?.cancel()
        recorder.cancel()
    }

    /** The app left the screen: never keep the microphone open in the background. */
    fun onAppStopped() {
        if (recording) {
            cancelRecording()
            postAgent(ctx().getString(R.string.record_cancelled_background))
        }
        stopPlayback()
    }

    fun togglePlay(msg: ChatMessage) {
        val v = msg.voice ?: return
        if (playingId == msg.id) {
            stopPlayback()
            return
        }
        stopPlayback()
        try {
            val p = MediaPlayer()
            p.setDataSource(v.path)
            p.prepare()
            p.setOnCompletionListener { stopPlayback() }
            p.start()
            player = p
            playingId = msg.id
        } catch (e: Exception) {
            postAgent(ctx().getString(R.string.play_failed))
        }
    }

    private fun stopPlayback() {
        try { player?.release() } catch (_: Exception) {}
        player = null
        playingId = null
    }

    override fun onCleared() {
        recorder.cancel()
        stopPlayback()
        super.onCleared()
    }

    // ---- updater ----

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
