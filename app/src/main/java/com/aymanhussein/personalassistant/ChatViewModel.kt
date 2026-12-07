package com.aymanhussein.personalassistant

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.provider.Settings
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

data class Attachment(val path: String, val name: String, val mime: String, val sizeBytes: Long) {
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
    val streaming: Boolean = false,
    val attachment: Attachment? = null,
    val voice: VoiceNote? = null,
    val event: EventProposal? = null,
    /** True when the text came from Gemini, so it can go back into the AI conversation history. */
    val ai: Boolean = false,
    /**
     * True only for a message of his that was actually sent to Gemini. Messages the phone handled itself
     * (budget, tasks, reminders...) stay false, and so do messages saved before this flag existed, so none
     * of them can come back as chat history in a later request.
     */
    val cloud: Boolean = false
)

enum class Screen { Chat, Settings, Permissions, Allowlist, Profile, Threads, Lists, Tasks, Budget }

enum class SnackKind { Success, Error, Info }

enum class SnackAction { OpenSettings, OpenNotificationSettings, OpenExactAlarmSettings, UndoClear, OpenAppDetails, OpenInstallSettings, OpenPermissions, OpenAllowlist, UndoDeleteThread }

data class SnackEvent(val message: String, val kind: SnackKind, val action: SnackAction? = null, val actionLabel: String? = null)

enum class PermissionRequest { Notifications }

/** A voice note or image waiting for the user to say whether it may go to Gemini. */
data class PendingSend(val messageId: Long, val voice: Boolean)

/** A screen the model asked to see, waiting for his yes before any of it leaves the phone. */
data class ScreenConsent(val app: String, val preview: String)

/** State of the self-updater, shown as a banner above the chat. */
sealed class UpdateUi {
    object Hidden : UpdateUi()
    object Checking : UpdateUi()
    data class Available(val info: UpdateInfo) : UpdateUi()
    data class Downloading(val info: UpdateInfo, val percent: Int) : UpdateUi()
    data class ReadyToInstall(val info: UpdateInfo, val apk: File) : UpdateUi()
    /** The "install unknown apps" permission is missing. */
    data class NeedsPermission(val info: UpdateInfo, val apk: File) : UpdateUi()
}

class ChatViewModel(app: Application) : AndroidViewModel(app) {
    private val ids = AtomicLong(System.currentTimeMillis())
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
    var mediaConsent by mutableStateOf(SecureStore.mediaConsent(app))
        private set
    var pendingMedia by mutableStateOf<PendingSend?>(null)
        private set

    /** A read screen waiting for his answer. Nothing goes to the model until he taps Send. */
    var screenPending by mutableStateOf<ScreenConsent?>(null)
        private set
    private var screenAnswer: CompletableDeferred<Boolean>? = null

    /** Whether a short profile card may travel with a message. Off until he turns it on. */
    var profileSend by mutableStateOf(SecureStore.profileSend(app))
        private set

    var pendingAttachment by mutableStateOf<Attachment?>(null)
        private set
    var recording by mutableStateOf(false)
        private set
    var recordingMs by mutableStateOf(0L)
        private set
    /** The finger is still on the mic button. */
    var recordHolding by mutableStateOf(false)
        private set
    /** Slid up: recording goes on hands-free until he taps Send or the bin. */
    var recordLocked by mutableStateOf(false)
        private set
    /** Slid far enough left that letting go deletes the recording. */
    var recordWillCancel by mutableStateOf(false)
        private set
    var playingId by mutableStateOf<Long?>(null)
        private set

    /** Transient feedback about the app itself. The UI shows each one as a styled snackbar. */
    val snacks = Channel<SnackEvent>(Channel.BUFFERED)
    val permissionRequests = Channel<PermissionRequest>(Channel.BUFFERED)

    /** Bumped after every AI call so the usage panel redraws. */
    var usageTick by mutableStateOf(0)
        private set

    private val recorder = VoiceRecorder(app)
    private var tickJob: Job? = null
    private var player: MediaPlayer? = null
    private val aiHistory = ArrayList<Turn>()
    private var clearedBackup: List<ChatMessage>? = null
    private var notificationTestPending = false

    /** Set by the activity so the Clock and other apps open from a foreground context. */
    var startActivityHandler: ((Intent) -> Unit)? = null

    /** True while the chat is actually on screen. Notifications are only posted when it is not. */
    var appInForeground by mutableStateOf(false)
        private set

    /** A message the user tapped a notification for; the chat scrolls to it once and clears it. */
    var pendingScrollId by mutableStateOf<Long?>(null)
        private set

    fun onAppStarted() {
        appInForeground = true
        Notify.clearAnswer(ctx())
    }

    fun openFromNotification(intent: Intent?) {
        val id = intent?.getLongExtra(Notify.EXTRA_MESSAGE_ID, 0L) ?: 0L
        if (id <= 0L) return
        screen = Screen.Chat
        pendingScrollId = id
    }

    fun clearPendingScroll() {
        pendingScrollId = null
    }

    /** Every conversation, newest first. */
    var threads by mutableStateOf<List<ChatThread>>(emptyList())
        private set

    /** The thread the chat screen is showing. */
    var activeThreadId by mutableStateOf("")
        private set

    private var deletedThread: Pair<ChatThread, List<ChatMessage>>? = null
    private val scrollByThread = HashMap<String, Int>()

    init {
        UsageStore.attach(app)
        bootstrapThreads()
        rebuildHistory()
        cleanOrphans()
    }

    /**
     * Loads the saved conversations. A single saved chat from an older version becomes the first thread,
     * so nothing he already wrote is lost.
     */
    private fun bootstrapThreads() {
        val c = ctx()
        var list = ThreadsStore.loadThreads(c)
        if (list.isEmpty()) {
            val legacy = ChatStore.loadLegacy(c)
            val firstUser = legacy.firstOrNull { it.fromUser && it.text.isNotBlank() }
            val now = System.currentTimeMillis()
            val id = "t" + now
            val t = ChatThread(
                id = id,
                title = firstUser?.text?.trim()?.take(42)?.ifBlank { null } ?: lctx().getString(R.string.thread_untitled),
                createdAt = now,
                updatedAt = legacy.lastOrNull()?.timeMillis ?: now,
                preview = previewOf(legacy)
            )
            ThreadsStore.saveMessages(c, id, legacy)
            list = listOf(t)
            ThreadsStore.saveThreads(c, list)
            if (ChatStore.legacyFile(c).exists()) ChatStore.legacyFile(c).delete()
        }
        threads = list.sortedByDescending { it.updatedAt }
        val saved = ThreadsStore.activeId(c)
        val active = list.firstOrNull { it.id == saved } ?: threads.firstOrNull()
        if (active != null) {
            activeThreadId = active.id
            ThreadsStore.setActive(c, active.id)
            messages += ThreadsStore.loadMessages(c, active.id)
        }
    }

    private fun previewOf(messages: List<ChatMessage>): String {
        val last = messages.lastOrNull { !it.thinking } ?: return ""
        return when {
            last.voice != null -> lctx().getString(R.string.preview_voice)
            last.attachment?.isImage == true -> lctx().getString(R.string.preview_image)
            last.event != null -> lctx().getString(R.string.preview_event)
            last.text.isNotBlank() -> last.text.trim().replace(Regex("\\s+"), " ").take(70)
            else -> ""
        }
    }

    // ---- conversations ----

    fun openThreads() {
        screen = Screen.Threads
    }

    fun closeThreads() {
        screen = Screen.Chat
    }

    fun newChat() {
        saveScroll()
        commit()
        val now = System.currentTimeMillis()
        val id = "t" + now
        val t = ChatThread(id, lctx().getString(R.string.thread_untitled), now, now)
        threads = (listOf(t) + threads).sortedByDescending { it.updatedAt }
        ThreadsStore.saveThreads(ctx(), threads)
        ThreadsStore.saveMessages(ctx(), id, emptyList())
        activeThreadId = id
        ThreadsStore.setActive(ctx(), id)
        messages.clear()
        aiHistory.clear()
        stopPlayback()
        screen = Screen.Chat
    }

    fun switchTo(id: String) {
        if (id == activeThreadId) {
            screen = Screen.Chat
            return
        }
        saveScroll()
        commit()
        activeThreadId = id
        ThreadsStore.setActive(ctx(), id)
        messages.clear()
        messages += ThreadsStore.loadMessages(ctx(), id)
        rebuildHistory()
        screen = Screen.Chat
    }

    fun renameThread(id: String, title: String) {
        val clean = title.trim().take(60)
        if (clean.isEmpty()) return
        threads = threads.map { if (it.id == id) it.copy(title = clean) else it }
        ThreadsStore.saveThreads(ctx(), threads)
        snack(lctx().getString(R.string.thread_renamed), SnackKind.Success)
    }

    /** Deletes a conversation after the UI asks. Kept in memory so the Snackbar can undo it. */
    fun deleteThread(id: String) {
        val t = threads.firstOrNull { it.id == id } ?: return
        val msgs = ThreadsStore.loadMessages(ctx(), id)
        deletedThread = t to msgs
        val remaining = threads.filterNot { it.id == id }
        threads = remaining
        ThreadsStore.saveThreads(ctx(), threads)
        ThreadsStore.deleteMessages(ctx(), id)
        if (id == activeThreadId) {
            val next = remaining.firstOrNull()
            if (next != null) {
                activeThreadId = next.id
                ThreadsStore.setActive(ctx(), next.id)
                messages.clear()
                messages += ThreadsStore.loadMessages(ctx(), next.id)
                rebuildHistory()
            } else {
                activeThreadId = ""
                messages.clear()
                aiHistory.clear()
                newChat()
            }
        }
        snack(lctx().getString(R.string.thread_deleted), SnackKind.Info, SnackAction.UndoDeleteThread, lctx().getString(R.string.undo))
    }

    /** Titles a new conversation from its first message. Only ever fills the placeholder title. */
    private fun autoTitle(text: String, att: Attachment?) {
        val id = activeThreadId
        if (id.isEmpty()) return
        val current = threads.firstOrNull { it.id == id } ?: return
        if (current.title != lctx().getString(R.string.thread_untitled)) return
        val title = when {
            text.isNotBlank() -> text.trim().replace(Regex("\\s+"), " ").take(42)
            att?.isImage == true -> lctx().getString(R.string.preview_image)
            att != null -> att.name.take(42)
            else -> return
        }
        threads = threads.map { if (it.id == id) it.copy(title = title) else it }
        ThreadsStore.saveThreads(ctx(), threads)
    }

    private fun undoDeleteThread() {
        val (t, msgs) = deletedThread ?: return
        deletedThread = null
        ThreadsStore.saveMessages(ctx(), t.id, msgs)
        threads = (threads + t).sortedByDescending { it.updatedAt }
        ThreadsStore.saveThreads(ctx(), threads)
    }

    fun scrollFor(id: String): Int = scrollByThread[id] ?: threads.firstOrNull { it.id == id }?.scroll ?: 0

    fun rememberScroll(id: String, index: Int) {
        if (id.isEmpty()) return
        scrollByThread[id] = index
        threads = threads.map { if (it.id == id) it.copy(scroll = index) else it }
        ThreadsStore.saveThreads(ctx(), threads)
    }

    private fun saveScroll() {
        // The list reports its own position on dispose; this is only a safety net for leaving the screen.
    }

    private fun ctx(): Application = getApplication()

    /** Strings for the interface: the same context, resolved in the language he picked. */
    private fun lctx(): Context = AppLang.localized(getApplication())

    /** Bumped whenever the interface language changes, so every screen redraws. */
    var langVersion by mutableStateOf(0)
        private set

    fun setLanguage(value: String) {
        AppLang.set(getApplication(), value)
        langVersion++
    }

    private fun launch(intent: Intent) {
        val handler = startActivityHandler
        if (handler != null) handler(intent) else ctx().startActivity(intent)
    }

    // ---------------------------------------------------------- cloud account

    var cloudConfigured by mutableStateOf(false)
        private set
    var cloudEmail by mutableStateOf("")
        private set
    var cloudBusy by mutableStateOf(false)
        private set
    var cloudLastSync by mutableStateOf(0L)
        private set

    /** Tasks on this phone that are not in the account yet. Never moved in without him asking. */
    var localOnlyTasks by mutableStateOf(0)
        private set

    private fun cloudPrefs() = getApplication<Application>().getSharedPreferences("offline", Context.MODE_PRIVATE)

    fun refreshCloudNow() {
        val app = getApplication<Application>()
        cloudConfigured = Cloud.isConfigured(app)
        cloudEmail = Cloud.session(app)?.email ?: ""
        val owner = Cloud.ownerKey(app)
        cloudLastSync = cloudPrefs().getLong(Scope.lastSyncKey(owner), 0L)
        localOnlyTasks = if (owner == null) 0 else (OfflineStore.listsUnowned(app).lists["tasks"]?.size ?: 0)
    }

    fun saveCloudProject(url: String, key: String): String? {
        val err = Cloud.save(getApplication(), url, key)
        refreshCloudNow()
        return err
    }

    fun signInCloud(email: String, password: String) {
        if (cloudBusy) return
        if (email.isBlank() || password.isEmpty()) {
            snack(lctx().getString(R.string.account_need_details), SnackKind.Error)
            return
        }
        cloudBusy = true
        viewModelScope.launch(Dispatchers.IO) {
            val err = Cloud.signIn(getApplication(), email.trim(), password)
            withContext(Dispatchers.Main) {
                cloudBusy = false
                refreshCloudNow()
                if (err == null) {
                    snack(lctx().getString(R.string.account_signed_in_as, cloudEmail), SnackKind.Success)
                    syncCloud(manual = true)
                } else {
                    snack(err, SnackKind.Error)
                }
            }
        }
    }

    fun signUpCloud(email: String, password: String) {
        if (cloudBusy) return
        if (email.isBlank() || password.isEmpty()) {
            snack(lctx().getString(R.string.account_need_details), SnackKind.Error)
            return
        }
        cloudBusy = true
        viewModelScope.launch(Dispatchers.IO) {
            val err = Cloud.signUp(getApplication(), email.trim(), password)
            withContext(Dispatchers.Main) {
                cloudBusy = false
                refreshCloudNow()
                if (err == null) {
                    snack(lctx().getString(R.string.account_signed_in_as, cloudEmail), SnackKind.Success)
                    syncCloud(manual = true)
                } else {
                    snack(err, SnackKind.Error)
                }
            }
        }
    }

    fun signOutCloud() {
        viewModelScope.launch(Dispatchers.IO) {
            Cloud.signOut(getApplication())
            withContext(Dispatchers.Main) {
                refreshCloudNow()
                snack(lctx().getString(R.string.account_signed_out), SnackKind.Info)
            }
        }
    }

    /**
     * Moves the tasks that were recorded before there was an account into the signed-in one.
     * Only runs because he tapped it: those tasks are his, and the app never decides on its own
     * to hand them to whichever account signs in next.
     */
    fun importLocalTasks() {
        val app = getApplication<Application>()
        val owner = Cloud.ownerKey(app)
        if (owner == null) {
            snack(lctx().getString(R.string.account_need_sign_in), SnackKind.Error)
            return
        }
        val unowned = OfflineStore.listsUnowned(app)
        val theirs = OfflineStore.listsAt(app, Scope.listsKey(owner))
        val moved = LocalImport.move(unowned.lists["tasks"].orEmpty(), theirs.lists["tasks"].orEmpty())
        theirs.lists["tasks"] = ArrayList(moved.intoAccount)
        OfflineStore.saveListsAt(app, Scope.listsKey(owner), theirs)
        unowned.lists.remove("tasks")
        OfflineStore.saveListsAt(app, Scope.listsKey(null), unowned)
        refreshCloudNow()
        snack(lctx().getString(R.string.account_imported, moved.count), SnackKind.Success)
        syncCloud(manual = true)
    }

    /**
     * Syncs the Tasks list with the signed-in account's own project. The session and the account
     * are pinned when the sync starts, so a sign-out or a different sign-in while it runs cannot
     * make it read, send or file anything under the wrong person.
     */
    fun syncCloud(manual: Boolean = false) {
        if (cloudBusy) return
        val app = getApplication<Application>()
        val owner = Cloud.ownerKey(app)
        val session = Cloud.freshSession(app)
        if (owner == null || session == null || !Cloud.isConfigured(app)) {
            if (manual) snack(lctx().getString(R.string.account_need_sign_in), SnackKind.Error)
            return
        }
        cloudBusy = true
        viewModelScope.launch(Dispatchers.IO) {
            val problem = try {
                AccountSync.run(AndroidSyncStore(app, session), owner, System.currentTimeMillis()) {
                    java.util.UUID.randomUUID().toString()
                }
            } catch (e: Exception) {
                e.message ?: "Sync failed."
            }
            withContext(Dispatchers.Main) {
                cloudBusy = false
                refreshCloudNow()
                when {
                    problem == AccountSync.ACCOUNT_CHANGED ->
                        snack(lctx().getString(R.string.account_changed_mid_sync), SnackKind.Error)
                    problem != null -> snack(problem, SnackKind.Error)
                    manual -> snack(lctx().getString(R.string.account_synced), SnackKind.Success)
                }
            }
        }
    }

    private class AndroidSyncStore(private val app: Application, private val session: Cloud.Session) : SyncStore {
        override fun lists(key: String) = OfflineStore.listsAt(app, key)
        override fun saveLists(key: String, book: ListBook) {
            OfflineStore.saveListsAt(app, key, book)
        }
        override fun known(owner: String) = Cloud.known(app, owner)
        override fun setKnown(owner: String, ids: Collection<String>) = Cloud.setKnown(app, owner, ids)
        override fun pull(owner: String) = Cloud.pullTasks(app, session)
        override fun push(owner: String, rows: List<TaskRow>) = Cloud.pushTasks(app, session, rows)
        override fun markDeleted(owner: String, ids: List<String>) = Cloud.markDeleted(app, session, ids)
        override fun currentOwner(): String? = Cloud.ownerKey(app)
        override fun saveLastSync(owner: String, at: Long) {
            app.getSharedPreferences("offline", Context.MODE_PRIVATE).edit()
                .putLong(Scope.lastSyncKey(owner), at).apply()
        }
    }

    fun snack(message: String, kind: SnackKind = SnackKind.Info, action: SnackAction? = null, label: String? = null) {
        snacks.trySend(SnackEvent(message, kind, action, label))
    }

    private fun commit() {
        val copy = messages.toList()
        val id = activeThreadId
        if (id.isNotEmpty()) {
            val preview = previewOf(copy)
            val last = copy.lastOrNull()?.timeMillis ?: System.currentTimeMillis()
            threads = threads.map {
                if (it.id == id) it.copy(preview = preview, updatedAt = last) else it
            }.sortedByDescending { it.updatedAt }
            ThreadsStore.saveThreads(ctx(), threads)
        }
        viewModelScope.launch(Dispatchers.IO) { ThreadsStore.saveMessages(ctx(), id, copy) }
    }

    private fun add(m: ChatMessage) {
        messages += m
        commit()
    }

    fun postAgent(text: String) = add(ChatMessage(ids.incrementAndGet(), text, fromUser = false))

    private fun rebuildHistory() {
        aiHistory.clear()
        aiHistory += HistoryRestore.build(messages)
        while (aiHistory.size > 20) aiHistory.removeAt(0)
    }

    /** Removes saved voice notes and attachments that no chat message points to any more. */
    /** Deletes voice notes and attachments that no conversation points at any more. */
    private fun cleanOrphans() {
        val ids = threads.map { it.id }
        viewModelScope.launch(Dispatchers.IO) {
            val used = HashSet<String>()
            val c = ctx()
            for (id in ids) {
                ThreadsStore.loadMessages(c, id).forEach { m ->
                    m.voice?.let { used += it.path }
                    m.attachment?.let { used += it.path }
                }
            }
            listOf("voice", "attachments").forEach { dir ->
                File(c.filesDir, dir).listFiles()?.forEach { f -> if (f.absolutePath !in used) f.delete() }
            }
        }
    }

    // ---- menu actions ----

    fun clearChat() {
        if (messages.isEmpty()) return
        clearedBackup = messages.toList()
        messages.clear()
        aiHistory.clear()
        stopPlayback()
        ThreadsStore.saveMessages(ctx(), activeThreadId, emptyList())
        snack(lctx().getString(R.string.snack_chat_cleared), SnackKind.Info, SnackAction.UndoClear, lctx().getString(R.string.undo))
    }

    private fun undoClear() {
        val b = clearedBackup ?: return
        clearedBackup = null
        messages.clear()
        messages += b
        rebuildHistory()
        commit()
    }

    fun handleAction(a: SnackAction) {
        val c = ctx()
        when (a) {
            SnackAction.OpenSettings -> openSettings()
            SnackAction.UndoClear -> undoClear()
            SnackAction.OpenNotificationSettings -> openSystemScreen(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, c.packageName)
            )
            SnackAction.OpenExactAlarmSettings ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    openSystemScreen(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:" + c.packageName)))
                }
            SnackAction.OpenAppDetails -> AppPermissions.intentFor(c, PermTarget.Calendar)?.let { openSystemScreen(it) }
            SnackAction.OpenInstallSettings -> AppPermissions.intentFor(c, PermTarget.InstallApps)?.let { openSystemScreen(it) }
            SnackAction.OpenPermissions -> openPermissions()
            SnackAction.OpenAllowlist -> openAllowlist()
            SnackAction.UndoDeleteThread -> undoDeleteThread()
        }
    }

    private fun openSystemScreen(intent: Intent) {
        try {
            launch(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            snack(lctx().getString(R.string.snack_no_settings_screen), SnackKind.Error)
        }
    }

    // ---- navigation and settings ----

    fun openSettings() {
        usageTick++
        screen = Screen.Settings
    }

    fun closeSettings() {
        screen = Screen.Chat
    }

    fun openPanel(s: Screen) {
        screen = s
    }

    fun closePanel() {
        screen = Screen.Chat
    }

    fun openPermissions() {
        screen = Screen.Permissions
    }

    fun closePermissions() {
        screen = Screen.Settings
    }

    // ---- profile ----

    var profile by mutableStateOf(ProfileStore.load(app))
        private set

    fun openProfile() {
        profile = ProfileStore.load(ctx())
        screen = Screen.Profile
    }

    fun closeProfile() {
        screen = Screen.Settings
    }

    fun saveProfile(p: Profile) {
        ProfileStore.save(ctx(), p)
        profile = ProfileStore.load(ctx())
        snack(lctx().getString(R.string.profile_saved), SnackKind.Success)
    }

    fun clearProfile() {
        ProfileStore.clear(ctx())
        profile = Profile()
        snack(lctx().getString(R.string.profile_cleared), SnackKind.Info)
    }

    fun openAllowlist() {
        screen = Screen.Allowlist
    }

    fun closeAllowlist() {
        screen = Screen.Settings
    }

    // ---- screen reading (read only) ----

    /** True while the accessibility service is running. Refreshed by the chat screen. */
    var screenReadingOn by mutableStateOf(ScreenReading.isOn())
        private set

    /** Bumped when the allowlist changes so the list redraws. */
    var allowlistTick by mutableStateOf(0)
        private set

    fun refreshScreenReading() {
        val on = ScreenReading.isOn()
        if (on != screenReadingOn) screenReadingOn = on
    }

    fun stopScreenReading() {
        ScreenReading.service?.disableNow()
        screenReadingOn = false
        snack(lctx().getString(R.string.snack_screen_stopped), SnackKind.Info)
    }

    fun allowedPackages(): Set<String> = ScreenAllowlist.allowed(ctx())

    fun setAppAllowed(packageName: String, allowed: Boolean) {
        ScreenAllowlist.setAllowed(ctx(), packageName, allowed)
        allowlistTick++
    }

    fun saveKey(raw: String): Boolean {
        val err = SecureStore.saveKey(ctx(), raw)
        hasKey = SecureStore.hasKey(ctx())
        if (err == null) snack(lctx().getString(R.string.settings_key_saved), SnackKind.Success)
        else snack(err, SnackKind.Error)
        return err == null
    }

    fun removeKey() {
        SecureStore.clearKey(ctx())
        hasKey = SecureStore.hasKey(ctx())
        aiHistory.clear()
        snack(lctx().getString(R.string.settings_key_removed), SnackKind.Info)
    }

    fun saveModel(raw: String) {
        val err = SecureStore.saveModel(ctx(), raw)
        model = SecureStore.getModel(ctx())
        if (err == null) snack(lctx().getString(R.string.settings_model_saved, model), SnackKind.Success)
        else snack(err, SnackKind.Error)
    }

    /** Turns the short profile card on or off. The full profile never travels unless he asks for it. */
    fun updateProfileSend(on: Boolean) {
        profileSend = on
        SecureStore.setProfileSend(ctx(), on)
    }

    /** His answer to "send this screen to Gemini?". A timeout counts as no. */
    fun screenDecision(send: Boolean) {
        val d = screenAnswer ?: return
        screenAnswer = null
        screenPending = null
        if (!d.isCompleted) d.complete(send)
    }

    fun updateMediaConsent(allowed: Boolean) {
        SecureStore.setMediaConsent(ctx(), allowed)
        mediaConsent = allowed
        snack(lctx().getString(if (allowed) R.string.snack_media_on else R.string.snack_media_off), SnackKind.Info)
    }

    fun notifyCopied() = snack(lctx().getString(R.string.snack_copied), SnackKind.Success)

    // ---- attachments ----

    fun pickAttachment(uri: Uri) {
        val c = ctx()
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { copyIntoApp(uri) }
            when (result) {
                is Attachment -> {
                    pendingAttachment?.let { File(it.path).delete() }
                    pendingAttachment = result
                }
                is String -> snack(result, SnackKind.Error)
            }
        }
    }

    /** Copies the picked file into app storage (the picker's access ends with the session). Returns Attachment or an error text. */
    private fun copyIntoApp(uri: Uri): Any {
        val c = ctx()
        var name = "file"
        var size = 0L
        try {
            c.contentResolver.query(uri, null, null, null, null)?.use { cur ->
                if (cur.moveToFirst()) {
                    val n = cur.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val s = cur.getColumnIndex(OpenableColumns.SIZE)
                    if (n >= 0) name = cur.getString(n) ?: name
                    if (s >= 0 && !cur.isNull(s)) size = cur.getLong(s)
                }
            }
        } catch (e: Exception) {
        }
        val limit = 25L * 1024 * 1024
        if (size > limit) return c.getString(R.string.snack_file_too_large)
        val mime = c.contentResolver.getType(uri) ?: "application/octet-stream"
        val dir = File(c.filesDir, "attachments").apply { mkdirs() }
        val safe = name.replace(Regex("[^A-Za-z0-9._-]"), "_").takeLast(60)
        val out = File(dir, "${System.currentTimeMillis()}-$safe")
        return try {
            var total = 0L
            c.contentResolver.openInputStream(uri)?.use { input ->
                out.outputStream().use { o ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > limit) { out.delete(); return c.getString(R.string.snack_file_too_large) }
                        o.write(buf, 0, n)
                    }
                }
            } ?: return c.getString(R.string.snack_file_unreadable)
            Attachment(out.absolutePath, name, mime, total)
        } catch (e: Exception) {
            out.delete()
            c.getString(R.string.snack_file_unreadable)
        }
    }

    fun removeAttachment() {
        pendingAttachment?.let { File(it.path).delete() }
        pendingAttachment = null
    }

    // ---- sending ----

    fun send(raw: String) {
        val text = raw.trim()
        val att = pendingAttachment
        if (text.isEmpty() && att == null) return
        pendingAttachment = null
        val msg = ChatMessage(ids.incrementAndGet(), text, fromUser = true, attachment = att)
        val wasEmpty = messages.none { it.fromUser }
        add(msg)
        if (wasEmpty) autoTitle(text, att)
        when {
            att == null -> respond(text)
            att.isImage && !hasKey -> {
                postAgent(lctx().getString(R.string.media_needs_key_image))
                if (text.isNotEmpty()) respond(text)
            }
            att.isImage -> requestMediaSend(msg, voice = false)
            else -> {
                postAgent(lctx().getString(R.string.file_not_supported))
                if (text.isNotEmpty()) respond(text)
            }
        }
    }

    /**
     * Offline first. The rule parser gets every message; only what it cannot read goes to Gemini, and only
     * when there is a key and a connection. Otherwise the reply says plainly why nothing smarter ran.
     */
    private fun respond(text: String) {
        withThinking(null) { onText ->
            val c = ctx()
            val ar = Nlu.hasArabic(text)
            val cmd = Nlu.parse(text, routineNames = RoutineStore.all(c).keys)
            when {
                cmd != null -> runOffline(cmd, ar, aiOk = SecureStore.hasKey(c) && Offline.isOnline(c)).let { (reply, tryAi) ->
                    if (tryAi) aiReply(text, emptyList(), text, onText) else reply to false
                }
                !SecureStore.hasKey(c) -> c.getString(if (ar) R.string.no_key_unknown_ar else R.string.no_key_unknown) to false
                !Offline.isOnline(c) -> c.getString(if (ar) R.string.offline_unknown_ar else R.string.offline_unknown) to false
                else -> aiReply(text, emptyList(), text, onText)
            }
        }
    }

    /** Runs one offline command and carries out what Android needs from the chat: Clock intent, permission asks. */
    private fun runOffline(cmd: Local, ar: Boolean, aiOk: Boolean = false): Pair<String, Boolean> {
        val c = ctx()
        val r = try {
            Offline.handle(c, cmd, ar)
        } catch (e: Exception) {
            return c.getString(R.string.generic_error) to false
        }
        // A guess like "open X" for an app that is not there is handed to Gemini when it can answer.
        if (r.fallThrough && aiOk) return "" to true
        var text = r.text
        r.intent?.let {
            try {
                launch(it)
            } catch (e: ActivityNotFoundException) {
                text = c.getString(R.string.alarm_no_clock)
            } catch (e: SecurityException) {
                text = c.getString(R.string.alarm_blocked)
            }
        }
        if (r.askNotifications) permissionRequests.trySend(PermissionRequest.Notifications)
        r.approximateAt?.let {
            snack(c.getString(R.string.snack_reminder_inexact, it), SnackKind.Info, SnackAction.OpenExactAlarmSettings, c.getString(R.string.allow))
        } ?: r.snack?.let { snack(it, SnackKind.Success) }
        return text to false
    }

    /**
     * Shows the thinking bubble, runs [block], then swaps in the reply. Text that streams in replaces the
     * dots as it arrives, and the bubble shows elapsed seconds if the wait runs long.
     */
    private fun withThinking(label: String?, block: suspend (onText: suspend (String) -> Unit) -> Pair<String, Boolean>) {
        val thinkingId = ids.incrementAndGet()
        messages += ChatMessage(thinkingId, label.orEmpty(), fromUser = false, thinking = true)
        val startedAt = System.currentTimeMillis()
        val onText: suspend (String) -> Unit = { partial ->
            withContext(Dispatchers.Main) {
                val i = messages.indexOfFirst { it.id == thinkingId }
                if (i >= 0 && partial.isNotBlank()) {
                    messages[i] = messages[i].copy(text = partial, thinking = false, streaming = true)
                }
            }
        }
        viewModelScope.launch {
            val ticker = launch {
                while (isActive) {
                    delay(1000)
                    val i = messages.indexOfFirst { it.id == thinkingId }
                    if (i >= 0 && messages[i].thinking) {
                        val secs = ((System.currentTimeMillis() - startedAt) / 1000).toInt()
                        val base = label?.takeIf { it.isNotBlank() } ?: lctx().getString(R.string.thinking)
                        messages[i] = messages[i].copy(text = lctx().getString(R.string.thinking_elapsed, base, secs))
                    }
                }
            }
            val (reply, fromAi) = try {
                block(onText)
            } catch (e: Exception) {
                lctx().getString(R.string.generic_error) to false
            }
            ticker.cancel()
            val i = messages.indexOfFirst { it.id == thinkingId }
            val m = ChatMessage(thinkingId, reply, fromUser = false, ai = fromAi)
            if (i >= 0) messages[i] = m else messages += m
            commit()
            if (!appInForeground && fromAi && reply.isNotBlank()) Notify.reply(lctx(), reply, thinkingId)
        }
    }

    /** Returns the reply text and whether it came from Gemini. */
    private suspend fun aiReply(
        text: String,
        media: List<MediaPart>,
        historyText: String,
        onText: suspend (String) -> Unit = {}
    ): Pair<String, Boolean> {
        val key = SecureStore.getKey(ctx()) ?: return localReply(text, aiDown = null) to false
        // A short window word for word, the rest as a few lines, so a long chat costs no more than a short one.
        val (summary, recent) = PromptPlan.window(aiHistory)
        val instructions = Rules.prompt(
            ctx(),
            message = text,
            media = media.isNotEmpty(),
            summary = summary
        )
        val result = GeminiClient.chat(
            key,
            SecureStore.getModel(ctx()),
            recent,
            text,
            media,
            instructions,
            Rules.toolSections(ctx(), media.isNotEmpty()),
            onText
        ) { name, args ->
            withContext(Dispatchers.Main) { runTool(name, args) }
        }
        usageTick++
        return when (result) {
            is GeminiResult.Text -> {
                withContext(Dispatchers.Main) { markLastUserCloud() }
                aiHistory += Turn("user", historyText)
                aiHistory += Turn("model", result.text)
                while (aiHistory.size > 20) aiHistory.removeAt(0)
                result.text to true
            }
            is GeminiResult.Failure -> {
                if (result.offline) snack(lctx().getString(R.string.snack_no_internet), SnackKind.Error)
                val local = if (media.isEmpty() && text.isNotEmpty()) localReply(text, aiDown = result.message) else result.message
                local to false
            }
        }
    }

    /** The message he just sent went to Gemini, so it may be part of the saved AI history. */
    private fun markLastUserCloud() {
        val i = messages.indexOfLast { it.fromUser }
        if (i >= 0 && !messages[i].cloud) {
            messages[i] = messages[i].copy(cloud = true)
            commit()
        }
    }

    /** Used when Gemini is not available for a message the rule parser did not understand. */
    private fun localReply(text: String, aiDown: String?): String {
        val c = ctx()
        val cmd = Nlu.parse(text, routineNames = RoutineStore.all(c).keys)
        if (cmd != null) return (if (aiDown != null) aiDown + "\n\n" else "") + runOffline(cmd, Nlu.hasArabic(text)).first
        return aiDown ?: c.getString(R.string.no_key_unknown)
    }

    // ---- sending voice notes and images to Gemini (with the user's say-so) ----

    private fun requestMediaSend(msg: ChatMessage, voice: Boolean) {
        if (mediaConsent) runMedia(msg, voice) else pendingMedia = PendingSend(msg.id, voice)
    }

    fun mediaDecision(sendThis: Boolean, remember: Boolean) {
        val p = pendingMedia ?: return
        pendingMedia = null
        if (remember && sendThis) updateMediaConsent(true)
        val msg = messages.firstOrNull { it.id == p.messageId }
        if (sendThis && msg != null) runMedia(msg, p.voice)
        else postAgent(lctx().getString(R.string.media_kept_local))
    }

    private fun runMedia(msg: ChatMessage, voice: Boolean) {
        val c = ctx()
        val label = c.getString(if (voice) R.string.listening else R.string.looking)
        withThinking(label) { onText ->
            val prepared = withContext(Dispatchers.IO) { prepareMedia(msg, voice) }
            when (prepared) {
                is String -> prepared to false
                is MediaPart -> {
                    val caption = msg.text
                    val prompt = when {
                        voice -> c.getString(R.string.prompt_voice)
                        caption.isNotEmpty() -> c.getString(R.string.prompt_image_caption, caption)
                        else -> c.getString(R.string.prompt_image)
                    }
                    aiReply(prompt, listOf(prepared), if (voice) "[voice note]" else "[image] $caption", onText)
                }
                else -> c.getString(R.string.generic_error) to false
            }
        }
    }

    /** Reads and encodes the media. Returns a MediaPart, or a readable error String. */
    private fun prepareMedia(msg: ChatMessage, voice: Boolean): Any {
        val c = ctx()
        return try {
            if (voice) {
                val f = File(msg.voice?.path ?: return c.getString(R.string.media_missing))
                if (!f.exists()) return c.getString(R.string.media_missing)
                if (f.length() > 12L * 1024 * 1024) return c.getString(R.string.media_too_large)
                MediaPart("audio/m4a", Base64.encodeToString(f.readBytes(), Base64.NO_WRAP))
            } else {
                val att = msg.attachment ?: return c.getString(R.string.media_missing)
                val bytes = encodeImage(att.path) ?: return c.getString(R.string.image_unreadable)
                MediaPart("image/jpeg", Base64.encodeToString(bytes, Base64.NO_WRAP))
            }
        } catch (e: OutOfMemoryError) {
            c.getString(R.string.media_too_large)
        } catch (e: Exception) {
            c.getString(R.string.media_missing)
        }
    }

    /** Downscales to at most 1568 px on the long side and re-encodes as JPEG, which keeps requests small. */
    private fun encodeImage(path: String): ByteArray? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 1568) sample *= 2
        var bmp = BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        val longSide = maxOf(bmp.width, bmp.height)
        if (longSide > 1568) {
            val scale = 1568f / longSide
            bmp = Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt().coerceAtLeast(1), (bmp.height * scale).toInt().coerceAtLeast(1), true)
        }
        val rotation = try {
            when (ExifInterface(path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        } catch (e: Exception) {
            0f
        }
        if (rotation != 0f) {
            bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(rotation) }, true)
        }
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, 85, out)
        return out.toByteArray()
    }

    // ---- tools the AI can call (run on the main thread) ----

    private suspend fun runTool(name: String, args: JSONObject): JSONObject {
        val c = ctx()
        return when (name) {
            "set_alarm" -> {
                val t = DeviceActions.parseTime(args.optString("time"))
                    ?: return JSONObject().put("error", "time must be HH:MM in 24-hour format")
                try {
                    launch(DeviceActions.alarmIntent(c, t.first, t.second, args.optString("label")))
                    snack(c.getString(R.string.snack_alarm_opened, CommandParser.format12h(t.first, t.second)), SnackKind.Success)
                    JSONObject().put("status", "clock_alarm_screen_opened")
                        .put("time", "%02d:%02d".format(t.first, t.second))
                        .put("note", "The user still has to tap save in the Clock app. Nothing is saved yet.")
                } catch (e: ActivityNotFoundException) {
                    JSONObject().put("error", "no clock app on this phone can set alarms")
                } catch (e: SecurityException) {
                    JSONObject().put("error", "Android refused to open the clock app")
                }
            }
            "set_reminder" -> scheduleReminder(args)
            "open_app" -> openAppTool(args.optString("app"))
            "read_screen" -> readScreenTool()
            "create_calendar_event" -> {
                val title = args.optString("title").trim().take(120)
                val start = DeviceActions.parseStart(args.optString("start"))
                val dur = args.optInt("duration_minutes", 60).coerceIn(1, 1440)
                when {
                    title.isEmpty() -> JSONObject().put("error", "title is missing")
                    start == null -> JSONObject().put("error", "start must be YYYY-MM-DDTHH:MM local time")
                    else -> {
                        val cardId = ids.incrementAndGet()
                        add(ChatMessage(cardId, "", fromUser = false, event = EventProposal(title, start, dur)))
                        if (!appInForeground) Notify.needsAnswer(c, c.getString(R.string.notify_answer_event, title), cardId)
                        JSONObject().put("status", "awaiting_user_confirmation_in_chat")
                            .put("note", "A card with Add and Cancel buttons is shown. Nothing is in the calendar yet.")
                    }
                }
            }
            else -> JSONObject().put("error", "unknown tool")
        }
    }

    /**
     * Reads the screen of an allowed app. Read only: this never presses, types or scrolls, and it says so
     * plainly when screen reading is off or the app in front is not allowed.
     */
    private suspend fun readScreenTool(): JSONObject {
        val c = ctx()
        val svc = ScreenReading.service
        if (svc == null) {
            postAgent(c.getString(R.string.screen_off_message))
            snack(c.getString(R.string.snack_screen_off), SnackKind.Error, SnackAction.OpenPermissions, c.getString(R.string.check_permissions))
            return JSONObject().put("status", "already_told_user")
                .put("error", "screen reading is off")
                .put("note", "The chat already tells the user to turn screen reading on. Do not repeat it, and do not claim you read anything.")
        }
        val snap = svc.snapshot()
        if (snap == null || snap.packageName.isEmpty()) {
            postAgent(c.getString(R.string.screen_none_message))
            snack(c.getString(R.string.snack_screen_none), SnackKind.Error)
            return JSONObject().put("status", "already_told_user")
                .put("error", "there was no screen to read")
                .put("note", "The chat already says there was no screen to read. Do not claim you read anything.")
        }
        if (!ScreenAllowlist.isAllowed(c, snap.packageName)) {
            postAgent(c.getString(R.string.screen_not_allowed, snap.appLabel))
            snack(c.getString(R.string.snack_screen_not_allowed, snap.appLabel), SnackKind.Error, SnackAction.OpenAllowlist, c.getString(R.string.choose_apps))
            return JSONObject().put("status", "already_told_user")
                .put("error", "that app is not on the allowed list")
                .put("app", snap.appLabel)
                .put("note", "The chat already asks the user to allow that app. Do not claim you read anything.")
        }
        // What the dialog shows is exactly what is sent: one string, no cut.
        val shown = snap.asModelText()
        // Per read: the text only goes back to the model if he says so here.
        val allow = withTimeoutOrNull(90_000) {
            val answer = CompletableDeferred<Boolean>()
            screenAnswer = answer
            screenPending = ScreenConsent(snap.appLabel, shown)
            answer.await()
        } ?: false
        if (!allow) {
            screenAnswer = null
            screenPending = null
            return JSONObject().put("status", "declined_by_user")
                .put("error", "he did not agree to send this screen to the model")
                .put("note", "Say plainly that you cannot see the screen without his OK, in one line. Do not ask again in this turn.")
        }
        return JSONObject().put("status", "ok")
            .put("app", snap.appLabel)
            .put("package", snap.packageName)
            .put("truncated", snap.truncated)
            .put("read_only_note", "You can only read this. You cannot tap, type or scroll.")
            .put("screen", shown)
    }

    /** Opens an app and says what happened in the user's own words, never a generic failure. */
    private fun openAppTool(q: String): JSONObject {
        val c = ctx()
        return when (val r = DeviceActions.resolveApp(c, q)) {
            is DeviceActions.AppOpen.Ambiguous -> JSONObject().put("error", "several apps match, ask which one")
                .put("candidates", org.json.JSONArray(r.labels))
            is DeviceActions.AppOpen.NotVisible -> {
                postAgent(c.getString(R.string.app_not_visible, r.query))
                snack(c.getString(R.string.snack_app_not_visible, r.query), SnackKind.Error, SnackAction.OpenPermissions, c.getString(R.string.check_permissions))
                JSONObject().put("status", "already_told_user")
                    .put("error", "no app visible to this app matches that name")
                    .put("note", "The chat already shows this to the user. Do not repeat it.")
            }
            is DeviceActions.AppOpen.NoLauncher -> {
                postAgent(c.getString(R.string.app_no_launcher, r.label))
                JSONObject().put("status", "already_told_user")
                    .put("error", "the app is installed but has no screen that can be opened")
                    .put("note", "The chat already shows this to the user. Do not repeat it.")
            }
            is DeviceActions.AppOpen.Ready -> try {
                launch(r.intent)
                snack(c.getString(R.string.snack_app_opened, r.label), SnackKind.Success)
                JSONObject().put("status", "launch_requested").put("app", r.label)
            } catch (e: ActivityNotFoundException) {
                refusedApp(r.label, c.getString(R.string.reason_activity_not_found))
            } catch (e: SecurityException) {
                refusedApp(r.label, c.getString(R.string.reason_security))
            } catch (e: Exception) {
                refusedApp(r.label, e.javaClass.simpleName)
            }
        }
    }

    /** The app is there but Android would not start it. Says so plainly instead of failing silently. */
    private fun refusedApp(label: String, reason: String): JSONObject {
        val c = ctx()
        postAgent(c.getString(R.string.app_refused, label, reason))
        return JSONObject().put("status", "already_told_user")
            .put("error", "Android refused to open it: $reason")
            .put("note", "The chat already shows this to the user. Do not repeat it.")
    }

    private fun scheduleReminder(args: JSONObject): JSONObject {
        val c = ctx()
        val text = args.optString("text").trim().take(200)
        if (text.isEmpty()) return JSONObject().put("error", "text is missing")
        val now = System.currentTimeMillis()
        val at: Long = when {
            args.has("in_minutes") && !args.isNull("in_minutes") -> {
                val m = args.optLong("in_minutes", -1)
                if (m < 1 || m > 60L * 24 * 366) return JSONObject().put("error", "in_minutes must be between 1 and 527040")
                now + m * 60_000L
            }
            args.optString("at").isNotEmpty() ->
                DeviceActions.parseStart(args.optString("at")) ?: return JSONObject().put("error", "at must be YYYY-MM-DDTHH:MM local time")
            else -> return JSONObject().put("error", "give in_minutes or at")
        }
        if (at <= now + 5_000) return JSONObject().put("error", "that time is already in the past")
        val item = ReminderStore.add(c, at, text)
        val scheduled = try {
            ReminderManager.schedule(c, item)
        } catch (e: Exception) {
            ReminderStore.remove(c, item.id)
            return JSONObject().put("error", "Android would not schedule the reminder")
        }
        val whenText = SimpleDateFormat("HH:mm", Locale.getDefault()).format(java.util.Date(at))
        val notifOk = ReminderReceiver.canPostNotifications(c)
        if (!notifOk) {
            permissionRequests.trySend(PermissionRequest.Notifications)
            postAgent(c.getString(R.string.reminder_notifications_missing))
        }
        when {
            !scheduled.exact -> {
                postAgent(c.getString(R.string.reminder_exact_missing, whenText))
                snack(c.getString(R.string.snack_reminder_inexact, whenText), SnackKind.Info, SnackAction.OpenExactAlarmSettings, c.getString(R.string.allow))
            }
            notifOk -> snack(c.getString(R.string.snack_reminder_set, whenText), SnackKind.Success)
        }
        return JSONObject().put("status", "reminder_scheduled")
            .put("fires_at", SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(java.util.Date(at)))
            .put("precision", if (scheduled.exact) "exact" else "approximate_may_be_a_few_minutes_late")
            .put("notification_permission", if (notifOk) "granted" else "not_granted_yet_user_is_being_asked")
    }

    fun onNotificationPermissionResult(granted: Boolean) {
        val c = ctx()
        if (!granted) {
            notificationTestPending = false
            snack(c.getString(R.string.snack_notifications_blocked), SnackKind.Error, SnackAction.OpenNotificationSettings, c.getString(R.string.open_settings))
            return
        }
        if (notificationTestPending) {
            notificationTestPending = false
            runNotificationTest()
        } else {
            snack(c.getString(R.string.snack_notifications_on), SnackKind.Success)
        }
    }

    fun runNotificationTest() {
        val c = ctx()
        if (!ReminderReceiver.canPostNotifications(c)) {
            notificationTestPending = true
            permissionRequests.trySend(PermissionRequest.Notifications)
            return
        }
        val r = ReminderScheduler.schedule(c)
        if (r.needsExactAlarmSetup) snack(r.message, SnackKind.Info, SnackAction.OpenExactAlarmSettings, c.getString(R.string.allow))
        else snack(r.message, SnackKind.Success)
    }

    // ---- calendar cards ----

    private fun setEventState(id: Long, state: EventState) {
        val i = messages.indexOfFirst { it.id == id }
        if (i >= 0) {
            val m = messages[i]
            m.event?.let { messages[i] = m.copy(event = it.copy(state = state)) }
            commit()
        }
    }

    fun cancelEvent(id: Long) {
        Notify.clearAnswer(ctx())
        setEventState(id, EventState.CANCELLED)
        postAgent(lctx().getString(R.string.event_cancelled))
    }

    /** Called when the user taps Add and calendar permission is already granted or was just granted. */
    fun addEvent(id: Long) {
        Notify.clearAnswer(ctx())
        val ev = messages.firstOrNull { it.id == id }?.event ?: return
        if (ev.state != EventState.PENDING) return
        viewModelScope.launch {
            val r = withContext(Dispatchers.IO) { DeviceActions.insertEvent(ctx(), ev.title, ev.startMillis, ev.durationMin) }
            when (r) {
                is DeviceActions.InsertResult.Added -> {
                    setEventState(id, EventState.ADDED)
                    postAgent(lctx().getString(R.string.event_added, ev.title, r.calendarName.ifEmpty { "calendar" }))
                    snack(lctx().getString(R.string.snack_event_added), SnackKind.Success)
                }
                is DeviceActions.InsertResult.Failed -> {
                    setEventState(id, EventState.FAILED)
                    when (r.kind) {
                        DeviceActions.InsertResult.FailKind.NO_PERMISSION -> calendarPermissionMissing()
                        DeviceActions.InsertResult.FailKind.NO_CALENDAR ->
                            openCalendarFallback(ev, lctx().getString(R.string.calendar_none_found))
                        DeviceActions.InsertResult.FailKind.READ_ONLY ->
                            openCalendarFallback(ev, lctx().getString(R.string.calendar_all_read_only))
                        else -> openCalendarFallback(ev, lctx().getString(R.string.calendar_rejected))
                    }
                }
            }
        }
    }

    fun eventPermissionDenied(id: Long) {
        Notify.clearAnswer(ctx())
        val ev = messages.firstOrNull { it.id == id }?.event ?: return
        setEventState(id, EventState.FAILED)
        calendarPermissionMissing()
    }

    /** Says which permission is missing and offers the screen where it can be turned on. */
    private fun calendarPermissionMissing() {
        val c = ctx()
        postAgent(c.getString(R.string.calendar_permission_missing))
        snack(c.getString(R.string.snack_calendar_blocked), SnackKind.Error, SnackAction.OpenAppDetails, c.getString(R.string.open_permission_screen))
    }

    private fun openCalendarFallback(ev: EventProposal, reason: String) {
        try {
            launch(DeviceActions.calendarInsertIntent(ev.title, ev.startMillis, ev.durationMin))
            postAgent(lctx().getString(R.string.event_fallback_opened, reason))
        } catch (e: Exception) {
            postAgent(lctx().getString(R.string.event_failed, reason))
        }
    }

    // ---- voice notes ----

    fun micDenied() {
        val c = ctx()
        postAgent(c.getString(R.string.mic_denied))
        snack(c.getString(R.string.snack_mic_blocked), SnackKind.Error, SnackAction.OpenAppDetails, c.getString(R.string.open_permission_screen))
    }

    fun startRecording(): Boolean {
        if (recording) return true
        if (!recorder.start()) {
            snack(lctx().getString(R.string.record_failed), SnackKind.Error)
            return false
        }
        recording = true
        recordingMs = 0
        recordHolding = false
        recordLocked = false
        recordWillCancel = false
        tickJob = viewModelScope.launch {
            while (isActive && recording) {
                recordingMs = recorder.elapsedMs
                delay(200)
            }
        }
        return true
    }

    fun holdStarted() { if (recording) recordHolding = true }

    fun setWillCancel(v: Boolean) { recordWillCancel = v }

    fun lockRecording() {
        if (!recording) return
        recordLocked = true
        recordHolding = false
        recordWillCancel = false
    }

    /** The finger came up. Cancel if he slid to the bin, drop it if it was a tap, otherwise send. */
    fun releaseHold(cancel: Boolean) {
        if (!recording) return
        val held = recorder.elapsedMs
        if (cancel) {
            cancelRecording()
            snack(lctx().getString(R.string.record_deleted), SnackKind.Info)
        } else if (held < 1000) {
            cancelRecording()
            snack(lctx().getString(R.string.record_hold_hint), SnackKind.Info)
        } else stopRecordingAndSend()
    }

    fun micAllowed() = snack(lctx().getString(R.string.record_hold_hint), SnackKind.Info)

    fun stopRecordingAndSend() {
        if (!recording) return
        recording = false
        recordHolding = false
        recordLocked = false
        recordWillCancel = false
        tickJob?.cancel()
        val r = recorder.stop()
        if (r == null) {
            snack(lctx().getString(R.string.record_too_short), SnackKind.Info)
            return
        }
        val msg = ChatMessage(ids.incrementAndGet(), "", fromUser = true, voice = VoiceNote(r.first.absolutePath, r.second))
        add(msg)
        if (hasKey) requestMediaSend(msg, voice = true) else postAgent(lctx().getString(R.string.media_needs_key_voice))
    }

    fun cancelRecording() {
        if (!recording) return
        recording = false
        recordHolding = false
        recordLocked = false
        recordWillCancel = false
        tickJob?.cancel()
        recorder.cancel()
    }

    /** The app left the screen: never keep the microphone open in the background. */
    fun onAppStopped() {
        appInForeground = false
        if (recording) {
            cancelRecording()
            snack(lctx().getString(R.string.record_cancelled_background), SnackKind.Info)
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
            snack(lctx().getString(R.string.play_failed), SnackKind.Error)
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
        val c = ctx()
        if (manual) update = UpdateUi.Checking
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { Updater.checkLatest(c) }
            when (result) {
                is UpdateCheck.Available -> update = UpdateUi.Available(result.info)
                is UpdateCheck.UpToDate -> {
                    update = UpdateUi.Hidden
                    if (manual) snack(c.getString(R.string.update_up_to_date, result.installed), SnackKind.Success)
                }
                is UpdateCheck.Failed -> {
                    update = UpdateUi.Hidden
                    if (manual) snack(c.getString(R.string.update_failed, result.message), SnackKind.Error)
                }
            }
        }
    }

    fun downloadUpdate(info: UpdateInfo) {
        val c = ctx()
        update = UpdateUi.Downloading(info, 0)
        viewModelScope.launch {
            try {
                val apk = withContext(Dispatchers.IO) {
                    Updater.download(c, info) { pct -> update = UpdateUi.Downloading(info, pct) }
                }
                install(info, apk)
            } catch (e: Exception) {
                update = UpdateUi.Hidden
                snack(c.getString(R.string.update_download_failed, e.message ?: e.javaClass.simpleName), SnackKind.Error)
            }
        }
    }

    fun install(info: UpdateInfo, apk: File) {
        val c = ctx()
        if (!Updater.canInstall(c)) {
            update = UpdateUi.NeedsPermission(info, apk)
            return
        }
        if (Updater.launchInstaller(c, apk)) {
            update = UpdateUi.ReadyToInstall(info, apk)
        } else {
            update = UpdateUi.Hidden
            snack(c.getString(R.string.update_install_failed), SnackKind.Error)
        }
    }

    fun openInstallSettings() {
        if (!Updater.openInstallPermissionSettings(ctx())) {
            snack(lctx().getString(R.string.update_settings_missing), SnackKind.Error)
        }
    }

    fun dismissUpdate() {
        update = UpdateUi.Hidden
    }
}
