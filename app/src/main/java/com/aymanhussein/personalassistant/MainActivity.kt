package com.aymanhussein.personalassistant

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DrawerState
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.rememberDrawerState
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarData
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SnackbarVisuals
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

class MainActivity : ComponentActivity() {
    private val chat: ChatViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        chat.startActivityHandler = { intent -> startActivity(intent) }
        chat.openFromNotification(intent)
        chat.checkOnLaunch()
        setContent {
            // The whole interface follows the chosen language: strings, text direction and date formats.
            val lang = chat.langVersion
            val base = LocalContext.current
            val localized = remember(lang) { AppLang.localized(base) }
            val conf = remember(lang) { localized.resources.configuration }
            val rtl = remember(lang) { AppLang.isArabic(base) }
            CompositionLocalProvider(
                LocalContext provides localized,
                LocalConfiguration provides conf,
                LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr
            ) {
                AppTheme {
                    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) {
                        ChatScreen(chat)
                        IntroGate()
                    }
                }
            }
        }
    }

    override fun attachBaseContext(newBase: android.content.Context) {
        // Start the activity in the language he picked, so activity-level strings match the screens.
        super.attachBaseContext(AppLang.localized(newBase))
    }

    override fun onStart() {
        super.onStart()
        chat.onAppStarted()
        chat.refreshCloudNow()
        if (Cloud.isSignedIn(this)) chat.syncCloud()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        chat.openFromNotification(intent)
    }

    override fun onStop() {
        chat.onAppStopped()
        super.onStop()
    }

    override fun onDestroy() {
        chat.startActivityHandler = null
        super.onDestroy()
    }
}

private fun humanSize(bytes: Long): String = when {
    bytes <= 0 -> ""
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "${bytes / 1024} KB"
    else -> "%.1f MB".format(bytes / 1048576.0)
}

private fun clockText(ms: Long): String {
    val s = (ms / 1000).toInt()
    return "%d:%02d".format(s / 60, s % 60)
}

/** Snackbar content: the message, its kind (for the icon) and the single action. */
private class AppSnackVisuals(
    override val message: String,
    override val actionLabel: String?,
    val kind: SnackKind
) : SnackbarVisuals {
    override val withDismissAction: Boolean = false
    override val duration: SnackbarDuration = if (actionLabel != null) SnackbarDuration.Long else SnackbarDuration.Short
}

@Composable
internal fun AppSnackbar(data: SnackbarData) {
    val visuals = data.visuals as? AppSnackVisuals
    val kind = visuals?.kind ?: SnackKind.Info
    val (icon, tint) = when (kind) {
        SnackKind.Success -> AppIcons.CheckCircle to Palette.Success
        SnackKind.Error -> AppIcons.Error to Palette.Danger
        SnackKind.Info -> AppIcons.Info to Palette.Accent
    }
    Surface(
        modifier = Modifier.padding(horizontal = Space.x2, vertical = Space.x1).fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = Palette.SurfaceHigh,
        shadowElevation = 6.dp
    ) {
        Row(
            modifier = Modifier.padding(start = Space.x2, top = Space.x1, bottom = Space.x1, end = Space.x1),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(24.dp))
            Text(
                data.visuals.message,
                color = Palette.Text,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f).padding(horizontal = Space.x2)
            )
            TextButton(onClick = { data.performAction() }) {
                Text(data.visuals.actionLabel ?: stringResource(R.string.ok), color = Palette.Accent, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
private fun ChatScreen(chat: ChatViewModel) {
    val context = LocalContext.current
    val snackbarHost = remember { SnackbarHostState() }

    // Show each snackbar one after another; the action does what the event asked for.
    LaunchedEffect(Unit) {
        for (e in chat.snacks) {
            snackbarHost.currentSnackbarData?.dismiss()
            val label = e.actionLabel ?: if (e.action != null) context.getString(R.string.open_settings) else null
            val r = snackbarHost.showSnackbar(AppSnackVisuals(e.message, label, e.kind))
            if (r == SnackbarResult.ActionPerformed && e.action != null) chat.handleAction(e.action)
        }
    }

    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        chat.onNotificationPermissionResult(granted)
    }
    LaunchedEffect(Unit) {
        for (req in chat.permissionRequests) {
            if (req == PermissionRequest.Notifications && android.os.Build.VERSION.SDK_INT >= 33) {
                notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    LaunchedEffect(Unit) {
        while (true) {
            chat.refreshScreenReading()
            delay(1500)
        }
    }

    chat.pendingMedia?.let { MediaConsentDialog(chat) }

    if (chat.screen == Screen.Lists || chat.screen == Screen.Tasks || chat.screen == Screen.Budget) {
        BackHandler { chat.closePanel() }
        when (chat.screen) {
            Screen.Lists -> ListsScreen(chat, snackbarHost)
            Screen.Tasks -> TasksScreen(chat, snackbarHost)
            else -> BudgetScreen(chat, snackbarHost)
        }
        return
    }

    if (chat.screen == Screen.Profile) {
        BackHandler { chat.closeProfile() }
        ProfileScreen(chat, snackbarHost)
        return
    }

    if (chat.screen == Screen.Allowlist) {
        BackHandler { chat.closeAllowlist() }
        AllowlistScreen(chat, snackbarHost)
        return
    }

    if (chat.screen == Screen.Permissions) {
        BackHandler { chat.closePermissions() }
        PermissionsScreen(chat, snackbarHost)
        return
    }

    if (chat.screen == Screen.Settings) {
        BackHandler { chat.closeSettings() }
        SettingsScreen(chat, snackbarHost)
        return
    }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) chat.pickAttachment(uri)
    }
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) chat.micAllowed() else chat.micDenied()
    }
    var eventForPermission by remember { mutableStateOf<Long?>(null) }
    val calendarPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        val id = eventForPermission
        eventForPermission = null
        if (id != null) {
            if (result.values.all { it }) chat.addEvent(id) else chat.eventPermissionDenied(id)
        }
    }

    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val drawerScope = rememberCoroutineScope()
    var aboutOpen by remember { mutableStateOf(false) }
    var managing by remember { mutableStateOf<ChatThread?>(null) }
    var managingTitle by remember { mutableStateOf("") }
    var confirmDelete by remember { mutableStateOf<ChatThread?>(null) }
    val activeTitle = chat.threads.firstOrNull { it.id == chat.activeThreadId }?.title
        ?: stringResource(R.string.thread_untitled)

    BackHandler(enabled = drawerState.isOpen) { drawerScope.launch { drawerState.close() } }

    if (aboutOpen) AboutDialog { aboutOpen = false }

    chat.screenPending?.let { pending ->
        AlertDialog(
            onDismissRequest = { chat.screenDecision(false) },
            containerColor = Palette.SurfaceHigh,
            shape = RoundedCornerShape(24.dp),
            title = { Text(stringResource(R.string.screen_send_title, pending.app), color = Palette.TextStrong, style = MaterialTheme.typography.titleMedium) },
            text = {
                Column {
                    Text(stringResource(R.string.screen_send_body), color = Palette.TextSecondary, style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(Space.x1))
                    Box(Modifier.fillMaxWidth().heightIn(max = 280.dp).verticalScroll(rememberScrollState())) {
                        Text(pending.preview, color = Palette.Text, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { chat.screenDecision(true) }) {
                    Text(stringResource(R.string.screen_send_yes), color = Palette.Accent)
                }
            },
            dismissButton = {
                TextButton(onClick = { chat.screenDecision(false) }) {
                    Text(stringResource(R.string.screen_send_no), color = Palette.TextSecondary)
                }
            }
        )
    }

    managing?.let { thread ->
        AlertDialog(
            onDismissRequest = { managing = null },
            containerColor = Palette.SurfaceHigh,
            title = { Text(stringResource(R.string.manage_thread_title), color = Palette.Text) },
            text = {
                Column {
                    OutlinedTextField(
                        value = managingTitle,
                        onValueChange = { managingTitle = it },
                        singleLine = true,
                        colors = fieldColors()
                    )
                    Text(
                        stringResource(R.string.manage_thread_hint),
                        color = Palette.TextSecondary,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = Space.x1)
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    chat.renameThread(thread.id, managingTitle)
                    managing = null
                }) { Text(stringResource(R.string.rename_save), color = Palette.Accent) }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        managing = null
                        confirmDelete = thread
                    }) { Text(stringResource(R.string.delete_thread), color = Palette.Danger) }
                    TextButton(onClick = { managing = null }) { Text(stringResource(R.string.event_cancel), color = Palette.TextSecondary) }
                }
            }
        )
    }

    confirmDelete?.let { thread ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            containerColor = Palette.SurfaceHigh,
            title = { Text(stringResource(R.string.delete_thread_title), color = Palette.Text) },
            text = { Text(stringResource(R.string.delete_thread_body, thread.title), color = Palette.TextSecondary) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = null
                    chat.deleteThread(thread.id)
                }) { Text(stringResource(R.string.delete_thread), color = Palette.Danger) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = null }) { Text(stringResource(R.string.event_cancel), color = Palette.TextSecondary) }
            }
        )
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        gesturesEnabled = true,
        scrimColor = Color.Black.copy(alpha = 0.55f),
        drawerContent = {
            DrawerContent(
                chat = chat,
                close = { drawerScope.launch { drawerState.close() } },
                onAbout = { aboutOpen = true },
                onManage = { t ->
                    managingTitle = t.title
                    managing = t
                }
            )
        }
    ) {
    Scaffold(
        containerColor = Palette.Background,
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Palette.Background)
                    .statusBarsPadding()
                    .padding(horizontal = Space.half, vertical = Space.half),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { drawerScope.launch { drawerState.open() } }) {
                    Icon(AppIcons.Menu, contentDescription = stringResource(R.string.drawer_open), tint = Palette.Text)
                }
                Column(modifier = Modifier.weight(1f).padding(start = Space.half)) {
                    Text(
                        activeTitle,
                        color = Palette.TextStrong,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        stringResource(
                            if (chat.hasKey) R.string.header_status_ai else R.string.header_status_no_ai,
                            Updater.installedVersion(context)
                        ),
                        color = Palette.TextSecondary, style = MaterialTheme.typography.bodySmall
                    )
                }
                IconButton(onClick = { chat.newChat() }) {
                    Icon(AppIcons.Send, contentDescription = stringResource(R.string.new_chat), tint = Palette.TextSecondary)
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
        ) {
            UpdateBanner(chat)
            ScreenReadingBar(chat)
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                if (chat.messages.isEmpty()) {
                    EmptyState(chat)
                } else {
                    key(chat.activeThreadId) {
                    MessageList(
                        chat,
                        modifier = Modifier.fillMaxSize(),
                        onAddEvent = { id ->
                            if (DeviceActions.hasCalendarPermission(context)) chat.addEvent(id)
                            else {
                                eventForPermission = id
                                calendarPermission.launch(arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR))
                            }
                        }
                    )
                    }
                }
                SnackbarHost(snackbarHost, modifier = Modifier.align(Alignment.BottomCenter)) { AppSnackbar(it) }
            }
            PendingAttachmentChip(chat)
            InputBar(
                chat,
                onPickFile = { filePicker.launch(arrayOf("*/*")) },
                onMic = {
                    val ok = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                    if (!ok) micPermission.launch(Manifest.permission.RECORD_AUDIO)
                    ok
                }
            )
        }
    }
    }
}

@Composable
private fun MediaConsentDialog(chat: ChatViewModel) {
    AlertDialog(
        onDismissRequest = { chat.mediaDecision(sendThis = false, remember = false) },
        containerColor = Palette.Surface,
        shape = RoundedCornerShape(24.dp),
        title = { Text(stringResource(R.string.consent_title), color = Palette.Text, style = MaterialTheme.typography.titleMedium) },
        text = { Text(stringResource(R.string.consent_body), color = Palette.TextSecondary, style = MaterialTheme.typography.bodyMedium) },
        confirmButton = {
            Column(horizontalAlignment = Alignment.End) {
                TextButton(onClick = { chat.mediaDecision(sendThis = true, remember = true) }) {
                    Text(stringResource(R.string.consent_always), color = Palette.Accent)
                }
                TextButton(onClick = { chat.mediaDecision(sendThis = true, remember = false) }) {
                    Text(stringResource(R.string.consent_once), color = Palette.Accent)
                }
                TextButton(onClick = { chat.mediaDecision(sendThis = false, remember = false) }) {
                    Text(stringResource(R.string.consent_no), color = Palette.TextSecondary)
                }
            }
        }
    )
}

@Composable
private fun EmptyState(chat: ChatViewModel) {
    Box(modifier = Modifier.fillMaxSize().background(Palette.ScreenShade)) {
        Box(modifier = Modifier.fillMaxSize().background(Palette.EmptyGlow))
        Column(
        modifier = Modifier.fillMaxSize().padding(Space.x3),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier.size(72.dp).clip(CircleShape).background(Palette.Accent),
            contentAlignment = Alignment.Center
        ) { Icon(AppIcons.SmartToy, contentDescription = null, tint = Color.White, modifier = Modifier.size(40.dp)) }
        Spacer(Modifier.height(Space.x2))
        Text(stringResource(R.string.empty_title), color = Palette.TextStrong, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Spacer(Modifier.height(Space.x1))
        Text(
            stringResource(if (chat.hasKey) R.string.empty_body_ai else R.string.empty_body_no_ai),
            color = Palette.TextSecondary, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(Space.x3))
        val suggestions = listOf(R.string.suggest_reminder, R.string.suggest_countdown, R.string.suggest_list, R.string.suggest_timer) + if (chat.hasKey) listOf(R.string.suggest_open) else emptyList()
        suggestions.forEach { res ->
            val text = stringResource(res)
            Surface(
                modifier = Modifier.padding(vertical = Space.half).clip(RoundedCornerShape(20.dp)).border(1.dp, Palette.Hairline, RoundedCornerShape(20.dp)).clickable { chat.send(text) },
                shape = RoundedCornerShape(20.dp),
                color = Palette.SurfaceElevated
            ) {
                Text(text, color = Palette.Text, style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(horizontal = Space.x2, vertical = 12.dp))
            }
        }
        if (!chat.hasKey) {
            Spacer(Modifier.height(Space.x1))
            TextButton(onClick = { chat.openSettings() }) { Text(stringResource(R.string.empty_add_key), color = Palette.Accent) }
        }
        }
    }
}

@Composable
private fun UpdateBanner(chat: ChatViewModel) {
    val state = chat.update
    if (state is UpdateUi.Hidden) return
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Palette.Surface)
            .padding(horizontal = Space.x2, vertical = Space.x1),
        verticalArrangement = Arrangement.spacedBy(Space.half)
    ) {
        when (state) {
            is UpdateUi.Checking -> BannerText(stringResource(R.string.update_checking))
            is UpdateUi.Available -> {
                BannerText(stringResource(R.string.update_available, state.info.version))
                Row {
                    TextButton(onClick = { chat.downloadUpdate(state.info) }) { Text(stringResource(R.string.update_download), color = Palette.Accent) }
                    TextButton(onClick = { chat.dismissUpdate() }) { Text(stringResource(R.string.dismiss), color = Palette.TextSecondary) }
                }
            }
            is UpdateUi.Downloading -> {
                BannerText(stringResource(R.string.update_downloading, state.info.version, state.percent))
                LinearProgressIndicator(progress = { state.percent / 100f }, modifier = Modifier.fillMaxWidth(), color = Palette.Accent)
            }
            is UpdateUi.ReadyToInstall -> {
                BannerText(stringResource(R.string.update_ready, state.info.version))
                Row {
                    TextButton(onClick = { chat.install(state.info, state.apk) }) { Text(stringResource(R.string.update_install_again), color = Palette.Accent) }
                    TextButton(onClick = { chat.dismissUpdate() }) { Text(stringResource(R.string.dismiss), color = Palette.TextSecondary) }
                }
            }
            is UpdateUi.NeedsPermission -> {
                BannerText(stringResource(R.string.update_needs_permission))
                Row {
                    TextButton(onClick = { chat.openInstallSettings() }) { Text(stringResource(R.string.update_open_settings), color = Palette.Accent) }
                    TextButton(onClick = { chat.install(state.info, state.apk) }) { Text(stringResource(R.string.update_try_again), color = Palette.Accent) }
                }
            }
            UpdateUi.Hidden -> Unit
        }
    }
}

@Composable
private fun BannerText(text: String) {
    Text(text, color = Palette.Text, style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun MessageList(chat: ChatViewModel, modifier: Modifier, onAddEvent: (Long) -> Unit) {
    val threadId = chat.activeThreadId
    val listState = remember(threadId) { LazyListState(chat.scrollFor(threadId)) }
    val count = chat.messages.size
    val lastText = chat.messages.lastOrNull()?.text
    val reduce = LocalReduceMotion.current
    var restored by remember(threadId) { mutableStateOf(false) }
    // Each conversation reopens where he left it. Only new messages pull the list down.
    LaunchedEffect(count, lastText, threadId) {
        if (!restored) {
            restored = true
            return@LaunchedEffect
        }
        if (count > 0) {
            if (reduce) listState.scrollToItem(count - 1) else listState.animateScrollToItem(count - 1)
        }
    }
    DisposableEffect(threadId) {
        onDispose { chat.rememberScroll(threadId, listState.firstVisibleItemIndex) }
    }
    // A notification tap asks for one specific message instead of the newest one.
    LaunchedEffect(chat.pendingScrollId) {
        val id = chat.pendingScrollId ?: return@LaunchedEffect
        val index = chat.messages.indexOfFirst { it.id == id }
        if (index >= 0) listState.scrollToItem(index)
        chat.clearPendingScroll()
    }
    LazyColumn(
        state = listState,
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = Space.x3, vertical = Space.x3),
        verticalArrangement = Arrangement.spacedBy(Space.x1 + Space.half)
    ) {
        items(chat.messages, key = { it.id }) { msg ->
            val bubble = @Composable {
                Bubble(msg, playing = chat.playingId == msg.id, onPlay = { chat.togglePlay(msg) },
                    onAddEvent = { onAddEvent(msg.id) }, onCancelEvent = { chat.cancelEvent(msg.id) },
                    onCopied = { chat.notifyCopied() })
            }
            // Only messages that arrive while the screen is open move in. A restored chat just appears.
            val openedAt = remember { System.currentTimeMillis() }
            if (msg.timeMillis > openedAt - 1200) {
                val appear = remember(msg.id) { MutableTransitionState(false).apply { targetState = true } }
                val d = motionMillis(220)
                AnimatedVisibility(
                    visibleState = appear,
                    enter = fadeIn(tween(d)) + slideInVertically(tween(d)) { it / 5 }
                ) { bubble() }
            } else {
                bubble()
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Bubble(
    msg: ChatMessage, playing: Boolean, onPlay: () -> Unit,
    onAddEvent: () -> Unit, onCancelEvent: () -> Unit, onCopied: () -> Unit
) {
    val context = LocalContext.current
    val mine = msg.fromUser
    val fill: Brush = if (mine) Palette.AccentBrush else SolidColor(Palette.Surface)
    val textColor = if (mine) Color.White else Palette.Text
    val tail = 6.dp
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (mine) Alignment.End else Alignment.Start
    ) {
        Box(modifier = Modifier.padding(start = if (mine) 0.dp else tail, end = if (mine) tail else 0.dp)) {
            Column(
                modifier = Modifier
                    .widthIn(max = 296.dp)
                    .drawBehind {
                        val r = 16.dp.toPx()
                        val small = 4.dp.toPx()
                        val t = 6.dp.toPx()
                        val rr = RoundRect(
                            0f, 0f, size.width, size.height,
                            topLeftCornerRadius = CornerRadius(r), topRightCornerRadius = CornerRadius(r),
                            bottomRightCornerRadius = CornerRadius(if (mine) small else r),
                            bottomLeftCornerRadius = CornerRadius(if (mine) r else small)
                        )
                        drawPath(Path().apply { addRoundRect(rr) }, fill)
                        val tailPath = Path().apply {
                            if (mine) {
                                moveTo(size.width - small, size.height - 12.dp.toPx())
                                lineTo(size.width + t, size.height)
                                lineTo(size.width - 10.dp.toPx(), size.height)
                            } else {
                                moveTo(small, size.height - 12.dp.toPx())
                                lineTo(-t, size.height)
                                lineTo(10.dp.toPx(), size.height)
                            }
                            close()
                        }
                        drawPath(tailPath, fill)
                    }
                    .combinedClickable(
                        onClick = {},
                        onLongClick = {
                            if (msg.text.isNotEmpty()) {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("message", msg.text))
                                onCopied()
                            }
                        }
                    )
                    .padding(horizontal = 12.dp, vertical = Space.x1),
                verticalArrangement = Arrangement.spacedBy(Space.x1)
            ) {
                if (msg.thinking) ThinkingRow(msg.text)
                msg.attachment?.let { AttachmentContent(it, textColor) }
                msg.voice?.let { VoiceContent(it, playing, onPlay) }
                msg.event?.let { EventCard(it, onAddEvent, onCancelEvent) }
                if (msg.text.isNotEmpty() && !msg.thinking) {
                    Text(
                        msg.text,
                        color = textColor,
                        style = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content)
                    )
                }
            }
        }
        if (!msg.thinking && !msg.streaming) {
            Text(
                DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(msg.timeMillis)),
                color = Palette.TextSecondary,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(top = Space.half, start = Space.x1, end = Space.x1)
            )
        }
    }
}

@Composable
private fun Thumbnail(path: String, maxSizePx: Int, modifier: Modifier) {
    var bitmap by remember(path) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(path) {
        bitmap = withContext(Dispatchers.IO) {
            try {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(path, bounds)
                var sample = 1
                while (bounds.outWidth / sample > maxSizePx * 2 || bounds.outHeight / sample > maxSizePx * 2) sample *= 2
                BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
            } catch (e: Exception) {
                null
            }
        }
    }
    val bmp = bitmap
    if (bmp != null) {
        Image(bitmap = bmp, contentDescription = null, contentScale = ContentScale.Crop, modifier = modifier)
    } else {
        Box(modifier = modifier.background(Palette.SurfaceDeep), contentAlignment = Alignment.Center) {
            Icon(AppIcons.Image, contentDescription = null, tint = Palette.TextSecondary)
        }
    }
}

@Composable
private fun AttachmentContent(a: Attachment, textColor: Color) {
    if (a.isImage) {
        Thumbnail(a.path, 600, Modifier.size(width = 224.dp, height = 160.dp).clip(RoundedCornerShape(12.dp)))
    } else {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.x1)) {
            Icon(AppIcons.Description, contentDescription = null, tint = textColor, modifier = Modifier.size(32.dp))
            Column {
                Text(a.name, color = textColor, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val size = humanSize(a.sizeBytes)
                if (size.isNotEmpty()) Text(size, color = textColor.copy(alpha = 0.7f), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun VoiceContent(v: VoiceNote, playing: Boolean, onPlay: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.x1)) {
        Box(
            modifier = Modifier.size(40.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.22f)).clickable(onClick = onPlay),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                if (playing) AppIcons.Pause else AppIcons.PlayArrow,
                contentDescription = stringResource(if (playing) R.string.pause else R.string.play),
                tint = Color.White
            )
        }
        Column {
            Text(stringResource(R.string.voice_note), color = Color.White, style = MaterialTheme.typography.bodyMedium)
            Text(clockText(v.durationMs), color = Color.White.copy(alpha = 0.75f), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun EventCard(e: EventProposal, onAdd: () -> Unit, onCancel: () -> Unit) {
    val whenText = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(e.startMillis))
    Column(verticalArrangement = Arrangement.spacedBy(Space.half)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.x1)) {
            Icon(AppIcons.Event, contentDescription = null, tint = Palette.Accent)
            Text(e.title, color = Palette.Text, style = MaterialTheme.typography.titleMedium.copy(textDirection = TextDirection.Content))
        }
        Text(whenText + " · " + stringResource(R.string.event_minutes, e.durationMin), color = Palette.TextSecondary, style = MaterialTheme.typography.bodySmall)
        when (e.state) {
            EventState.PENDING -> Row(horizontalArrangement = Arrangement.spacedBy(Space.x1), verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = onAdd, colors = ButtonDefaults.buttonColors(containerColor = Palette.Accent)) { Text(stringResource(R.string.event_add)) }
                TextButton(onClick = onCancel) { Text(stringResource(R.string.event_cancel), color = Palette.TextSecondary) }
            }
            EventState.ADDED -> Text(stringResource(R.string.event_state_added), color = Palette.Success, style = MaterialTheme.typography.bodySmall)
            EventState.CANCELLED -> Text(stringResource(R.string.event_state_cancelled), color = Palette.TextSecondary, style = MaterialTheme.typography.bodySmall)
            EventState.FAILED -> Text(stringResource(R.string.event_state_failed), color = Palette.TextSecondary, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun PendingAttachmentChip(chat: ChatViewModel) {
    val a = chat.pendingAttachment ?: return
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Palette.SurfaceDeep)
            .padding(start = Space.x1, end = Space.x1, top = Space.x1),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(16.dp))
                .background(Palette.Surface)
                .padding(start = Space.x1, top = Space.x1, bottom = Space.x1, end = Space.half),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.x1)
        ) {
            if (a.isImage) Thumbnail(a.path, 120, Modifier.size(40.dp).clip(RoundedCornerShape(8.dp)))
            else Icon(AppIcons.Description, contentDescription = null, tint = Palette.TextSecondary, modifier = Modifier.size(32.dp))
            Column(modifier = Modifier.widthIn(max = 220.dp)) {
                Text(a.name, color = Palette.Text, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val size = humanSize(a.sizeBytes)
                if (size.isNotEmpty()) Text(size, color = Palette.TextSecondary, style = MaterialTheme.typography.bodySmall)
            }
            IconButton(onClick = { chat.removeAttachment() }) {
                Icon(AppIcons.Close, contentDescription = stringResource(R.string.remove_attachment), tint = Palette.TextSecondary)
            }
        }
    }
}

/** The thinking, listening or looking state: pulsing dots and an optional label. */
@Composable
private fun ThinkingRow(label: String) {
    val reduce = LocalReduceMotion.current
    val transition = rememberInfiniteTransition(label = "thinking")
    Row(
        horizontalArrangement = Arrangement.spacedBy(Space.half + 1.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(vertical = Space.half)
    ) {
        for (i in 0 until 3) {
            val a by transition.animateFloat(
                initialValue = if (reduce) 0.7f else 0.25f, targetValue = if (reduce) 0.7f else 1f,
                animationSpec = infiniteRepeatable(tween(620, delayMillis = i * 130), RepeatMode.Reverse),
                label = "dot$i"
            )
            val dotScale by transition.animateFloat(
                initialValue = if (reduce) 1f else 0.82f, targetValue = 1f,
                animationSpec = infiniteRepeatable(tween(620, delayMillis = i * 130), RepeatMode.Reverse),
                label = "dotScale$i"
            )
            Box(modifier = Modifier.size(8.dp).scale(dotScale).alpha(a).clip(CircleShape).background(Palette.TextSecondary))
        }
        if (label.isNotEmpty()) {
            Text(label, color = Palette.TextSecondary, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = Space.x1))
        }
    }
}

/** A 48dp round button with a visible pressed state (slight shrink and a darker fill). */
@Composable
private fun RoundActionButton(icon: ImageVector, description: String, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val reduce = LocalReduceMotion.current
    val pressScale by animateFloatAsState(
        targetValue = if (pressed) 0.9f else 1f,
        animationSpec = if (reduce) tween(0) else spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessMedium),
        label = "press"
    )
    Box(
        modifier = Modifier
            .size(48.dp)
            .scale(pressScale)
            .clip(CircleShape)
            .background(if (pressed) Palette.AccentSoft else Palette.Accent)
            .clickable(interactionSource = source, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = description, tint = Color.White, modifier = Modifier.size(24.dp))
    }
}

/** The round button on the right of the composer. It morphs between the mic and the send arrow. */
@Composable
private fun SendMicButton(send: Boolean, holding: Boolean, description: String, gesture: Modifier, onClick: (() -> Unit)?) {
    val source = remember { MutableInteractionSource() }
    val pressedByTap by source.collectIsPressedAsState()
    val pressed = pressedByTap || holding
    val reduce = LocalReduceMotion.current
    val pressScale by animateFloatAsState(
        targetValue = if (holding && !reduce) 1.35f else if (pressed) 0.9f else 1f,
        animationSpec = if (reduce) tween(0) else spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessMedium),
        label = "sendPress"
    )
    val d = motionMillis(160)
    Box(
        modifier = Modifier
            .size(48.dp)
            .then(gesture)
            .scale(pressScale)
            .clip(CircleShape)
            .background(if (pressed) Palette.AccentSoft else Palette.Accent)
            .then(if (onClick != null) Modifier.clickable(interactionSource = source, indication = null, onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center
    ) {
        AnimatedContent(
            targetState = send,
            transitionSpec = {
                (scaleIn(tween(d), initialScale = 0.7f) + fadeIn(tween(d))) togetherWith
                    (scaleOut(tween(d), targetScale = 0.7f) + fadeOut(tween(d)))
            },
            label = "micToSend"
        ) { isSend ->
            Icon(
                if (isSend) AppIcons.Send else AppIcons.Mic,
                contentDescription = description,
                tint = Color.White,
                modifier = Modifier.size(24.dp)
            )
        }
    }
}

@Composable
private fun InputBar(chat: ChatViewModel, onPickFile: () -> Unit, onMic: () -> Boolean) {
    var input by rememberSaveable { mutableStateOf("") }
    val canSend = input.isNotBlank() || chat.pendingAttachment != null
    fun submit() {
        if (canSend) {
            chat.send(input)
            input = ""
        }
    }
    val sendMode = chat.recordLocked || canSend
    val haptic = LocalHapticFeedback.current
    // Press and hold to record, slide left to delete, slide up to lock. Only when there is nothing typed to send.
    val holdGesture = if (!canSend && !chat.recordLocked) Modifier.pointerInput(Unit) {
        val cancelPx = 80.dp.toPx()
        val lockPx = 70.dp.toPx()
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            if (!onMic() || !chat.startRecording()) {
                waitForUpOrCancellation()
                return@awaitEachGesture
            }
            chat.holdStarted()
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            var armed = false
            var locked = false
            var done = false
            try {
                while (true) {
                    val ch = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                    if (ch.changedToUp() || !ch.pressed) break
                    val dx = ch.position.x - down.position.x
                    val dy = ch.position.y - down.position.y
                    if (dy < -lockPx && -dy > -dx) { locked = true; break }
                    val now = dx < -cancelPx
                    if (now != armed) {
                        armed = now
                        chat.setWillCancel(now)
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    }
                }
                done = true
            } finally {
                // Gesture torn down without a clean end: never leave the mic open.
                if (!done) chat.cancelRecording()
            }
            if (locked) {
                chat.lockRecording()
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            } else chat.releaseHold(armed)
        }
    } else Modifier
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Palette.Background)
            .navigationBarsPadding()
            .padding(horizontal = Space.x2, vertical = Space.x1)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(26.dp))
                .background(Palette.SurfaceHigh)
                .border(1.dp, Palette.Hairline, RoundedCornerShape(26.dp))
                .padding(Space.half),
            verticalAlignment = Alignment.Bottom
        ) {
            if (chat.recording) {
                RecordingPill(chat, Modifier.weight(1f))
            } else {
                IconButton(onClick = onPickFile) {
                    Icon(AppIcons.AttachFile, contentDescription = stringResource(R.string.attach), tint = Palette.TextSecondary)
                }
                TextField(
                    value = input,
                    onValueChange = { input = it },
                    modifier = Modifier.weight(1f),
                    placeholder = { Text(stringResource(R.string.input_hint), color = Palette.TextSecondary, style = MaterialTheme.typography.bodyLarge) },
                    textStyle = MaterialTheme.typography.bodyLarge,
                    maxLines = 5,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { submit() }),
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        focusedTextColor = Palette.Text,
                        unfocusedTextColor = Palette.Text,
                        cursorColor = Palette.Accent,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent
                    )
                )
                Spacer(modifier = Modifier.size(Space.half))
            }
            SendMicButton(
                send = sendMode,
                holding = chat.recordHolding,
                description = stringResource(if (sendMode) R.string.send else R.string.record),
                gesture = holdGesture,
                onClick = when {
                    chat.recordLocked -> ({ chat.stopRecordingAndSend() })
                    canSend -> ({ submit() })
                    else -> null
                }
            )
        }
    }
}

@Composable
private fun RecordingPill(chat: ChatViewModel, modifier: Modifier) {
    val reduce = LocalReduceMotion.current
    val transition = rememberInfiniteTransition(label = "rec")
    val pulse by transition.animateFloat(
        initialValue = 0.3f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "recdot"
    )
    val a = if (reduce) 1f else pulse
    val armed = chat.recordWillCancel
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(28.dp))
            .background(if (armed) Palette.Danger.copy(alpha = 0.18f) else Palette.Surface)
            .padding(horizontal = Space.half, vertical = Space.half),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (chat.recordLocked) {
            IconButton(onClick = { chat.cancelRecording() }) {
                Icon(AppIcons.Delete, contentDescription = stringResource(R.string.record_cancel), tint = Palette.Danger)
            }
        } else {
            Box(modifier = Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                Icon(AppIcons.Delete, contentDescription = null, tint = Palette.Danger, modifier = Modifier.size(if (armed) 30.dp else 24.dp))
            }
        }
        Box(modifier = Modifier.size(10.dp).alpha(a).clip(CircleShape).background(Palette.Danger))
        Text(clockText(chat.recordingMs), color = Palette.Text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = Space.x1))
        Text(
            stringResource(
                when {
                    chat.recordLocked -> R.string.recording_hint_locked
                    armed -> R.string.recording_hint_cancel
                    else -> R.string.recording_hint
                }
            ),
            color = if (armed) Palette.Danger else Palette.TextSecondary,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(start = Space.x2).weight(1f)
        )
    }
}

@Composable
private fun SettingsScreen(chat: ChatViewModel, snackbarHost: SnackbarHostState) {
    val context = LocalContext.current
    var keyInput by rememberSaveable { mutableStateOf("") }
    var modelInput by rememberSaveable { mutableStateOf(chat.model) }
    var confirmClearChat by remember { mutableStateOf(false) }
    @Suppress("UNUSED_VARIABLE") val tick = chat.usageTick // read so the panel redraws after each AI call
    val usage = UsageStore.snapshot()
    val limits = FreeTier.forModel(chat.model)

    fun openUrl(url: String) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            chat.snack(context.getString(R.string.no_browser), SnackKind.Error)
        }
    }

    if (confirmClearChat) {
        AlertDialog(
            onDismissRequest = { confirmClearChat = false },
            containerColor = Palette.SurfaceHigh,
            title = { Text(stringResource(R.string.clear_chat_title), color = Palette.Text) },
            text = { Text(stringResource(R.string.clear_chat_body), color = Palette.TextSecondary) },
            confirmButton = {
                TextButton(onClick = { confirmClearChat = false; chat.clearChat() }) {
                    Text(stringResource(R.string.menu_clear_chat), color = Palette.Danger)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmClearChat = false }) { Text(stringResource(R.string.event_cancel), color = Palette.TextSecondary) }
            }
        )
    }

    Scaffold(
        containerColor = Palette.Background,
        snackbarHost = { SnackbarHost(snackbarHost) { AppSnackbar(it) } },
        topBar = {
            Row(
                modifier = Modifier.fillMaxWidth().background(Palette.SurfaceDeep).statusBarsPadding().padding(horizontal = Space.half, vertical = Space.half),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { chat.closeSettings() }) {
                    Icon(AppIcons.ArrowBack, contentDescription = stringResource(R.string.back), tint = Palette.Text)
                }
                Text(stringResource(R.string.menu_settings), color = Palette.Text, style = MaterialTheme.typography.titleLarge)
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(Space.x2),
            verticalArrangement = Arrangement.spacedBy(Space.x1 + Space.half)
        ) {
            PermissionsLink(AppIcons.Lock, R.string.permissions_title, R.string.permissions_link_help) { chat.openPermissions() }
            PermissionsLink(AppIcons.Description, R.string.profile_title, R.string.profile_link_help) { chat.openProfile() }
            Spacer(Modifier.height(Space.x1))
            SectionTitle(stringResource(R.string.settings_language_title))
            Text(stringResource(R.string.settings_language_help), color = Palette.TextSecondary, style = MaterialTheme.typography.bodySmall)
            @Suppress("UNUSED_VARIABLE") val langTick = chat.langVersion
            Row(horizontalArrangement = Arrangement.spacedBy(Space.x1)) {
                val current = AppLang.setting(context)
                listOf(
                    "system" to R.string.lang_system,
                    "en" to R.string.lang_english,
                    "ar" to R.string.lang_arabic
                ).forEach { (key, label) ->
                    val on = current == key
                    Text(
                        stringResource(label),
                        color = if (on) Color.White else Palette.Text,
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(if (on) Palette.Accent else Palette.SurfaceHigh)
                            .clickable { chat.setLanguage(key) }
                            .padding(horizontal = Space.x2, vertical = Space.x1)
                    )
                }
            }
            Spacer(Modifier.height(Space.x1))
            AccountSection(chat)
            Spacer(Modifier.height(Space.x1))
            SectionTitle(stringResource(R.string.settings_app_title))
            SettingsAction(AppIcons.SystemUpdate, R.string.menu_check_update) { chat.checkForUpdate(manual = true) }
            SettingsAction(AppIcons.Notifications, R.string.settings_test_notification) { chat.runNotificationTest() }
            SettingsAction(AppIcons.Delete, R.string.menu_clear_chat, danger = true) { confirmClearChat = true }
            Spacer(Modifier.height(Space.x1))
            SectionTitle(stringResource(R.string.settings_key_title))
            Text(stringResource(R.string.settings_key_help), color = Palette.TextSecondary, style = MaterialTheme.typography.bodySmall)
            Text(
                stringResource(if (chat.hasKey) R.string.settings_key_present else R.string.settings_key_absent),
                color = if (chat.hasKey) Palette.Success else Palette.TextSecondary, style = MaterialTheme.typography.labelLarge
            )
            OutlinedTextField(
                value = keyInput,
                onValueChange = { keyInput = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text(stringResource(R.string.settings_key_field)) },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                colors = fieldColors()
            )
            Row(horizontalArrangement = Arrangement.spacedBy(Space.x1)) {
                Button(onClick = { if (chat.saveKey(keyInput)) keyInput = "" }, colors = ButtonDefaults.buttonColors(containerColor = Palette.Accent)) {
                    Text(stringResource(R.string.settings_save))
                }
                if (chat.hasKey) {
                    OutlinedButton(onClick = { chat.removeKey() }) { Text(stringResource(R.string.settings_remove), color = Palette.Danger) }
                }
            }
            TextButton(onClick = { openUrl("https://aistudio.google.com/apikey") }) { Text(stringResource(R.string.settings_get_key), color = Palette.Accent) }

            OutlinedTextField(
                value = modelInput,
                onValueChange = { modelInput = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text(stringResource(R.string.settings_model_field)) },
                colors = fieldColors()
            )
            OutlinedButton(onClick = { chat.saveModel(modelInput); modelInput = SecureStore.getModel(context) }) {
                Text(stringResource(R.string.settings_model_save), color = Palette.Text)
            }

            Spacer(Modifier.height(Space.x1))
            SectionTitle(stringResource(R.string.settings_privacy_title))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f).padding(end = Space.x2)) {
                    Text(stringResource(R.string.settings_profile_send_title), color = Palette.Text, style = MaterialTheme.typography.bodyLarge)
                    Text(stringResource(R.string.settings_profile_send_help), color = Palette.TextSecondary, style = MaterialTheme.typography.bodySmall)
                }
                Switch(
                    checked = chat.profileSend,
                    onCheckedChange = { chat.updateProfileSend(it) },
                    colors = SwitchDefaults.colors(checkedTrackColor = Palette.Accent)
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f).padding(end = Space.x2)) {
                    Text(stringResource(R.string.settings_media_title), color = Palette.Text, style = MaterialTheme.typography.bodyLarge)
                    Text(stringResource(R.string.settings_media_help), color = Palette.TextSecondary, style = MaterialTheme.typography.bodySmall)
                }
                Switch(
                    checked = chat.mediaConsent,
                    onCheckedChange = { chat.updateMediaConsent(it) },
                    colors = SwitchDefaults.colors(checkedTrackColor = Palette.Accent)
                )
            }

            Spacer(Modifier.height(Space.x1))
            SectionTitle(stringResource(R.string.usage_title))
            Text(stringResource(R.string.usage_help), color = Palette.TextSecondary, style = MaterialTheme.typography.bodySmall)
            UsageRow(stringResource(R.string.usage_requests), usage.requests.toString())
            usage.perModel.forEach { m ->
                Text("  ${m.model}: ${m.requests}", color = Palette.TextSecondary, style = MaterialTheme.typography.bodySmall)
            }
            UsageRow(stringResource(R.string.usage_in), "%,d".format(usage.promptTokens))
            UsageRow(stringResource(R.string.usage_out), "%,d".format(usage.outputTokens))
            if (usage.thoughtTokens > 0) UsageRow(stringResource(R.string.usage_think), "%,d".format(usage.thoughtTokens))
            UsageRow(stringResource(R.string.usage_total), "%,d".format(usage.totalTokens))
            UsageRow(stringResource(R.string.usage_failed), usage.failedRequests.toString())
            Text(
                usage.lastQuotaNote ?: stringResource(R.string.usage_no_quota_hit),
                color = if (usage.lastQuotaNote != null) Palette.Danger else Palette.TextSecondary, style = MaterialTheme.typography.bodyMedium
            )
            Text(
                stringResource(R.string.usage_reset_note, UsageStore.nextPacificMidnight(java.time.ZonedDateTime.now()).format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"))),
                color = Palette.TextSecondary, style = MaterialTheme.typography.bodySmall
            )

            Spacer(Modifier.height(Space.x1))
            SectionTitle(stringResource(R.string.limits_title, chat.model))
            if (limits != null) {
                UsageRow(stringResource(R.string.limits_rpd), limits.perDay)
                UsageRow(stringResource(R.string.limits_rpm), limits.perMinute)
                UsageRow(stringResource(R.string.limits_tpm), limits.tokensPerMinute)
                Text(stringResource(R.string.limits_label, FreeTier.CHECKED), color = Palette.TextSecondary, style = MaterialTheme.typography.bodySmall)
            } else {
                Text(stringResource(R.string.limits_unknown, FreeTier.CHECKED), color = Palette.TextSecondary, style = MaterialTheme.typography.bodyMedium)
            }
            TextButton(onClick = { openUrl(FreeTier.USAGE_URL) }) { Text(stringResource(R.string.usage_open_ai_studio), color = Palette.Accent) }
            TextButton(onClick = { openUrl(FreeTier.RATE_LIMIT_URL) }) { Text(stringResource(R.string.usage_open_limits_doc), color = Palette.Accent) }
        }
    }
}

/** How a conversation's last use reads: a clock time today, "Yesterday", or a date. */
private fun threadTime(ms: Long): String {
    val now = java.util.Calendar.getInstance()
    val then = java.util.Calendar.getInstance().apply { timeInMillis = ms }
    val sameDay = now.get(java.util.Calendar.YEAR) == then.get(java.util.Calendar.YEAR) &&
        now.get(java.util.Calendar.DAY_OF_YEAR) == then.get(java.util.Calendar.DAY_OF_YEAR)
    val yesterday = now.get(java.util.Calendar.YEAR) == then.get(java.util.Calendar.YEAR) &&
        now.get(java.util.Calendar.DAY_OF_YEAR) == then.get(java.util.Calendar.DAY_OF_YEAR) + 1
    return when {
        sameDay -> java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(Date(ms))
        yesterday -> "Yesterday"
        else -> java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(Date(ms))
    }
}

@Composable
private fun ProfileScreen(chat: ChatViewModel, snackbarHost: SnackbarHostState) {
    val start = chat.profile
    var name by rememberSaveable { mutableStateOf(start.name) }
    var work by rememberSaveable { mutableStateOf(start.work) }
    var day by rememberSaveable { mutableStateOf(start.day) }
    var tone by rememberSaveable { mutableStateOf(start.tone) }
    var autoHandle by rememberSaveable { mutableStateOf(start.autoHandle) }
    var rememberMore by rememberSaveable { mutableStateOf(start.remember) }
    var confirmClear by remember { mutableStateOf(false) }
    val draft = Profile(name, work, day, tone, autoHandle, rememberMore)

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            containerColor = Palette.SurfaceHigh,
            title = { Text(stringResource(R.string.profile_clear_title), color = Palette.Text) },
            text = { Text(stringResource(R.string.profile_clear_body), color = Palette.TextSecondary) },
            confirmButton = {
                TextButton(onClick = {
                    confirmClear = false
                    chat.clearProfile()
                    name = ""; work = ""; day = ""; tone = ""; autoHandle = ""; rememberMore = ""
                }) { Text(stringResource(R.string.profile_clear), color = Palette.Danger) }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text(stringResource(R.string.event_cancel), color = Palette.TextSecondary) }
            }
        )
    }

    Scaffold(
        containerColor = Palette.Background,
        snackbarHost = { SnackbarHost(snackbarHost) { AppSnackbar(it) } },
        topBar = {
            Row(
                modifier = Modifier.fillMaxWidth().background(Palette.SurfaceDeep).statusBarsPadding().padding(horizontal = Space.half, vertical = Space.half),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { chat.closeProfile() }) {
                    Icon(AppIcons.ArrowBack, contentDescription = stringResource(R.string.back), tint = Palette.Text)
                }
                Text(stringResource(R.string.profile_title), color = Palette.Text, style = MaterialTheme.typography.titleLarge)
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(Space.x2),
            verticalArrangement = Arrangement.spacedBy(Space.x1)
        ) {
            Text(stringResource(R.string.profile_help), color = Palette.TextSecondary, style = MaterialTheme.typography.bodySmall)
            Text(stringResource(R.string.profile_examples), color = Palette.TextSecondary, style = MaterialTheme.typography.bodySmall)
            ProfileField(R.string.profile_name, R.string.profile_name_hint, name) { name = it }
            ProfileField(R.string.profile_work, R.string.profile_work_hint, work) { work = it }
            ProfileField(R.string.profile_day, R.string.profile_day_hint, day) { day = it }
            ProfileField(R.string.profile_tone, R.string.profile_tone_hint, tone) { tone = it }
            ProfileField(R.string.profile_auto, R.string.profile_auto_hint, autoHandle) { autoHandle = it }
            ProfileField(R.string.profile_remember, R.string.profile_remember_hint, rememberMore) { rememberMore = it }
            Row(horizontalArrangement = Arrangement.spacedBy(Space.x1)) {
                Button(
                    onClick = { chat.saveProfile(draft) },
                    colors = ButtonDefaults.buttonColors(containerColor = Palette.Accent)
                ) { Text(stringResource(R.string.profile_save)) }
                if (!start.isEmpty) {
                    OutlinedButton(onClick = { confirmClear = true }) {
                        Text(stringResource(R.string.profile_clear), color = Palette.Danger)
                    }
                }
            }
            if (!start.isEmpty) {
                Spacer(Modifier.height(Space.x1))
                SectionTitle(stringResource(R.string.profile_summary_title))
                Text(
                    ProfileStore.block(start),
                    color = Palette.TextSecondary,
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
}

@Composable
private fun ProfileField(label: Int, hint: Int, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        modifier = Modifier.fillMaxWidth(),
        label = { Text(stringResource(label)) },
        placeholder = { Text(stringResource(hint), color = Palette.TextSecondary) },
        minLines = 2,
        maxLines = 6,
        colors = fieldColors()
    )
}

@Composable
private fun IntroGate() {
    var visible by remember { mutableStateOf(true) }
    if (!visible) return
    IntroOverlay { visible = false }
}

/** The short in-app intro: the mark settles, then the chat fades in behind it. Tap anywhere to skip. */
@Composable
private fun IntroOverlay(onDone: () -> Unit) {
    val reduce = LocalReduceMotion.current
    val fade = remember { Animatable(if (reduce) 1f else 0f) }
    val markScale = remember { Animatable(if (reduce) 1f else 0.82f) }
    var done by remember { mutableStateOf(false) }
    fun finish() {
        if (!done) {
            done = true
            onDone()
        }
    }
    LaunchedEffect(Unit) {
        if (reduce) {
            delay(320)
            finish()
            return@LaunchedEffect
        }
        launch { markScale.animateTo(1f, spring(dampingRatio = 0.62f, stiffness = Spring.StiffnessMediumLow)) }
        fade.animateTo(1f, tween(200))
        delay(560)
        fade.animateTo(0f, tween(220))
        finish()
    }
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Palette.Background)
            .clickable(interactionSource = interaction, indication = null) { finish() },
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                modifier = Modifier
                    .size(88.dp)
                    .scale(markScale.value)
                    .alpha(fade.value)
                    .clip(CircleShape)
                    .background(Palette.AccentBrush),
                contentAlignment = Alignment.Center
            ) {
                Icon(AppIcons.SmartToy, contentDescription = null, tint = Color.White, modifier = Modifier.size(48.dp))
            }
            Spacer(Modifier.height(Space.x2))
            Text(
                stringResource(R.string.app_name),
                color = Palette.TextStrong,
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.alpha(fade.value)
            )
            Text(
                stringResource(R.string.intro_tagline),
                color = Palette.TextSecondary,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.alpha(fade.value).padding(top = Space.half)
            )
        }
    }
}

@Composable
private fun ScreenReadingBar(chat: ChatViewModel) {
    if (!chat.screenReadingOn) return
    Row(
        modifier = Modifier.fillMaxWidth().background(Palette.SurfaceHigh).padding(horizontal = Space.x2, vertical = Space.half),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(AppIcons.Lock, contentDescription = null, tint = Palette.Accent, modifier = Modifier.size(20.dp))
        Column(modifier = Modifier.weight(1f).padding(horizontal = Space.x1)) {
            Text(stringResource(R.string.screen_indicator_title), color = Palette.Text, style = MaterialTheme.typography.labelLarge)
            Text(stringResource(R.string.screen_indicator_help), color = Palette.TextSecondary, style = MaterialTheme.typography.bodySmall)
        }
        TextButton(onClick = { chat.stopScreenReading() }) {
            Text(stringResource(R.string.screen_stop), color = Palette.Danger, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun AllowlistScreen(chat: ChatViewModel, snackbarHost: SnackbarHostState) {
    val context = LocalContext.current
    var tick by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            tick++
            delay(1200)
        }
    }
    @Suppress("UNUSED_VARIABLE") val refresh = tick
    @Suppress("UNUSED_VARIABLE") val changes = chat.allowlistTick
    val allowed = chat.allowedPackages()
    val apps = remember { DeviceActions.launchableApps(context).sortedBy { it.label.lowercase() } }
    val readingOn = AppPermissions.accessibility(context) == PermState.GRANTED

    fun openAccessibilitySettings() {
        val intent = AppPermissions.intentFor(context, PermTarget.Accessibility)
        if (intent == null) {
            chat.snack(context.getString(R.string.perm_no_screen), SnackKind.Error)
            return
        }
        try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            chat.snack(context.getString(R.string.snack_no_settings_screen), SnackKind.Error)
        }
    }

    Scaffold(
        containerColor = Palette.Background,
        snackbarHost = { SnackbarHost(snackbarHost) { AppSnackbar(it) } },
        topBar = {
            Row(
                modifier = Modifier.fillMaxWidth().background(Palette.SurfaceDeep).statusBarsPadding().padding(horizontal = Space.half, vertical = Space.half),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { chat.closeAllowlist() }) {
                    Icon(AppIcons.ArrowBack, contentDescription = stringResource(R.string.back), tint = Palette.Text)
                }
                Text(stringResource(R.string.screen_reading_title), color = Palette.Text, style = MaterialTheme.typography.titleLarge)
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding).navigationBarsPadding(),
            contentPadding = PaddingValues(Space.x2),
            verticalArrangement = Arrangement.spacedBy(Space.half)
        ) {
            item {
                Text(stringResource(R.string.screen_reading_help), color = Palette.TextSecondary, style = MaterialTheme.typography.bodySmall)
            }
            if (!readingOn) {
                item {
                    Surface(color = Palette.SurfaceHigh, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(Space.x2)) {
                            Text(stringResource(R.string.screen_reading_off), color = Palette.Danger, style = MaterialTheme.typography.bodyMedium)
                            Text(stringResource(R.string.screen_reading_off_help), color = Palette.TextSecondary, style = MaterialTheme.typography.bodySmall)
                            TextButton(onClick = { openAccessibilitySettings() }) {
                                Text(stringResource(R.string.screen_reading_open_settings), color = Palette.Accent, style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                }
            }
            item {
                Text(
                    if (allowed.isEmpty()) stringResource(R.string.screen_reading_none_allowed)
                    else stringResource(R.string.screen_reading_allowed_count, allowed.size),
                    color = Palette.Text, style = MaterialTheme.typography.labelLarge
                )
            }
            items(apps) { app ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = Space.half),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = Space.x2)) {
                        Text(app.label, color = Palette.Text, style = MaterialTheme.typography.bodyLarge)
                        Text(app.packageName, color = Palette.TextSecondary, style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(
                        checked = app.packageName in allowed,
                        onCheckedChange = { chat.setAppAllowed(app.packageName, it) },
                        colors = SwitchDefaults.colors(checkedTrackColor = Palette.Accent)
                    )
                }
            }
        }
    }
}

@Composable
private fun PermissionsLink(icon: ImageVector, title: Int, help: Int, onClick: () -> Unit) {
    Surface(
        color = Palette.SurfaceHigh,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick)
    ) {
        Row(modifier = Modifier.padding(Space.x2), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = Palette.Accent, modifier = Modifier.size(24.dp))
            Column(modifier = Modifier.weight(1f).padding(horizontal = Space.x2)) {
                Text(stringResource(title), color = Palette.Text, style = MaterialTheme.typography.bodyLarge)
                Text(stringResource(help), color = Palette.TextSecondary, style = MaterialTheme.typography.bodySmall)
            }
            Icon(AppIcons.ChevronRight, contentDescription = null, tint = Palette.TextSecondary, modifier = Modifier.size(24.dp))
        }
    }
}

private data class PermRow(
    val target: PermTarget?,
    val icon: ImageVector,
    val title: Int,
    val why: Int,
    val state: PermState
)

@Composable
private fun PermissionsScreen(chat: ChatViewModel, snackbarHost: SnackbarHostState) {
    val context = LocalContext.current
    // Android owns these switches, so the screen re-reads them while it is open instead of remembering them.
    var tick by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            tick++
            delay(900)
        }
    }
    @Suppress("UNUSED_VARIABLE") val refresh = tick

    fun deniedSnack() = chat.snack(
        context.getString(R.string.perm_refused_snack),
        SnackKind.Error,
        SnackAction.OpenAppDetails,
        context.getString(R.string.open_permission_screen)
    )

    fun openScreen(target: PermTarget) {
        val intent = AppPermissions.intentFor(context, target)
        if (intent == null) {
            chat.snack(context.getString(R.string.perm_no_screen), SnackKind.Error)
            return
        }
        try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            chat.snack(context.getString(R.string.snack_no_settings_screen), SnackKind.Error)
        }
    }

    val notificationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        tick++
        if (!granted) deniedSnack()
    }
    val calendarLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        tick++
        if (!result.values.all { it }) deniedSnack()
    }
    val micLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        tick++
        if (!granted) deniedSnack()
    }

    fun act(row: PermRow) {
        val target = row.target ?: return
        when {
            target == PermTarget.Calendar && row.state == PermState.DENIED ->
                calendarLauncher.launch(arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR))
            target == PermTarget.Microphone && row.state == PermState.DENIED ->
                micLauncher.launch(Manifest.permission.RECORD_AUDIO)
            target == PermTarget.Notifications && row.state == PermState.DENIED && android.os.Build.VERSION.SDK_INT >= 33 ->
                notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            else -> openScreen(target)
        }
    }

    val rows = listOf(
        PermRow(PermTarget.Notifications, AppIcons.Notifications, R.string.perm_notifications, R.string.perm_notifications_why, AppPermissions.notifications(context)),
        PermRow(PermTarget.ExactAlarms, AppIcons.Alarm, R.string.perm_exact, R.string.perm_exact_why, AppPermissions.exactAlarms(context)),
        PermRow(PermTarget.Calendar, AppIcons.CalendarToday, R.string.perm_calendar, R.string.perm_calendar_why, AppPermissions.calendar(context)),
        PermRow(PermTarget.Microphone, AppIcons.Mic, R.string.perm_mic, R.string.perm_mic_why, AppPermissions.microphone(context)),
        PermRow(PermTarget.InstallApps, AppIcons.SystemUpdate, R.string.perm_install, R.string.perm_install_why, AppPermissions.installApps(context)),
        PermRow(PermTarget.Accessibility, AppIcons.Lock, R.string.perm_accessibility, R.string.perm_accessibility_why, AppPermissions.accessibility(context)),
        PermRow(null, AppIcons.CameraAlt, R.string.perm_camera, R.string.perm_camera_why, PermState.NOT_NEEDED),
        PermRow(null, AppIcons.Tune, R.string.perm_system_settings, R.string.perm_system_settings_why, PermState.NOT_NEEDED)
    )

    Scaffold(
        containerColor = Palette.Background,
        snackbarHost = { SnackbarHost(snackbarHost) { AppSnackbar(it) } },
        topBar = {
            Row(
                modifier = Modifier.fillMaxWidth().background(Palette.SurfaceDeep).statusBarsPadding().padding(horizontal = Space.half, vertical = Space.half),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { chat.closePermissions() }) {
                    Icon(AppIcons.ArrowBack, contentDescription = stringResource(R.string.back), tint = Palette.Text)
                }
                Text(stringResource(R.string.permissions_title), color = Palette.Text, style = MaterialTheme.typography.titleLarge)
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(Space.x2),
            verticalArrangement = Arrangement.spacedBy(Space.x1)
        ) {
            Text(stringResource(R.string.permissions_help), color = Palette.TextSecondary, style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(Space.half))
            rows.forEach { row -> PermissionRow(row, onClick = { act(row) }) }
            Spacer(Modifier.height(Space.x1))
            PermissionsLink(AppIcons.Lock, R.string.screen_reading_title, R.string.screen_reading_link_help) { chat.openAllowlist() }
            Spacer(Modifier.height(Space.x1))
            Text(stringResource(R.string.permissions_footer), color = Palette.TextSecondary, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun PermissionRow(row: PermRow, onClick: () -> Unit) {
    val (stateText, stateColor) = when (row.state) {
        PermState.GRANTED -> stringResource(R.string.perm_state_granted) to Palette.Success
        PermState.DENIED -> stringResource(R.string.perm_state_denied) to Palette.Danger
        PermState.NOT_NEEDED -> stringResource(R.string.perm_state_not_needed) to Palette.TextSecondary
        PermState.UNAVAILABLE -> stringResource(R.string.perm_state_unavailable) to Palette.TextSecondary
    }
    Surface(color = Palette.SurfaceHigh, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(Space.x2)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(row.icon, contentDescription = null, tint = Palette.TextSecondary, modifier = Modifier.size(24.dp))
                Column(modifier = Modifier.weight(1f).padding(horizontal = Space.x2)) {
                    Text(stringResource(row.title), color = Palette.Text, style = MaterialTheme.typography.bodyLarge)
                    Text(stringResource(row.why), color = Palette.TextSecondary, style = MaterialTheme.typography.bodySmall)
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = Space.half),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(stateText, color = stateColor, style = MaterialTheme.typography.labelLarge)
                if (row.target != null) {
                    TextButton(onClick = onClick) {
                        Text(
                            stringResource(if (row.state == PermState.DENIED) R.string.perm_action_allow else R.string.perm_action_open),
                            color = Palette.Accent,
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, color = Palette.Text, style = MaterialTheme.typography.titleMedium)
}

@Composable
private fun UsageRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = Palette.Text, style = MaterialTheme.typography.bodyMedium)
        Text(value, color = Palette.Text, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun fieldColors() = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
    focusedTextColor = Palette.Text,
    unfocusedTextColor = Palette.Text,
    focusedBorderColor = Palette.Accent,
    unfocusedBorderColor = Palette.TextSecondary,
    focusedLabelColor = Palette.Accent,
    unfocusedLabelColor = Palette.TextSecondary,
    cursorColor = Palette.Accent
)

/** A row in the drawer that opens a screen. */
@Composable
private fun DrawerItem(icon: ImageVector, label: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = Space.x2, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = Palette.TextSecondary, modifier = Modifier.size(22.dp))
        Text(
            label,
            color = Palette.Text,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.padding(start = Space.x2)
        )
    }
}

/** A row in Settings that runs an action straight away. */
@Composable
private fun SettingsAction(icon: ImageVector, label: Int, danger: Boolean = false, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = Space.x1, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = if (danger) Palette.Danger else Palette.TextSecondary,
            modifier = Modifier.size(22.dp)
        )
        Text(
            stringResource(label),
            color = if (danger) Palette.Danger else Palette.Text,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f).padding(start = Space.x2)
        )
        Icon(AppIcons.ChevronRight, contentDescription = null, tint = Palette.TextSecondary, modifier = Modifier.size(18.dp))
    }
}

/** The side panel: new chat, conversations, then profile, settings and about. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DrawerContent(
    chat: ChatViewModel,
    close: () -> Unit,
    onAbout: () -> Unit,
    onManage: (ChatThread) -> Unit
) {
    ModalDrawerSheet(
        drawerContainerColor = Palette.SurfaceDeep,
        drawerShape = RoundedCornerShape(topEnd = 24.dp, bottomEnd = 24.dp),
        modifier = Modifier.widthIn(max = 320.dp).fillMaxHeight()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = Space.x1)
        ) {
            Row(
                modifier = Modifier.padding(start = Space.x2, top = Space.x2, bottom = Space.x2),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier.size(36.dp).clip(CircleShape).background(Palette.Accent),
                    contentAlignment = Alignment.Center
                ) { Icon(AppIcons.SmartToy, contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp)) }
                Column(modifier = Modifier.padding(start = Space.x2)) {
                    Text(stringResource(R.string.app_name), color = Palette.TextStrong, style = MaterialTheme.typography.titleMedium)
                    Text(
                        stringResource(
                            if (chat.hasKey) R.string.header_status_ai else R.string.header_status_no_ai,
                            Updater.installedVersion(LocalContext.current)
                        ),
                        color = Palette.TextSecondary,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Palette.Accent)
                    .clickable { chat.newChat(); close() }
                    .padding(horizontal = Space.x2, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(AppIcons.Send, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
                Text(
                    stringResource(R.string.new_chat),
                    color = Color.White,
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.padding(start = Space.x2)
                )
            }

            DrawerLink(AppIcons.TaskBox, stringResource(R.string.drawer_tasks)) { chat.openPanel(Screen.Tasks); close() }
            DrawerLink(AppIcons.Wallet, stringResource(R.string.drawer_budget)) { chat.openPanel(Screen.Budget); close() }
            DrawerLink(AppIcons.ListIcon, stringResource(R.string.drawer_lists)) { chat.openPanel(Screen.Lists); close() }

            Text(
                stringResource(R.string.drawer_chats),
                color = Palette.TextSecondary,
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.padding(start = Space.x2, top = Space.x2, bottom = Space.half)
            )

            LazyColumn(modifier = Modifier.weight(1f), contentPadding = PaddingValues(vertical = Space.half)) {
                items(chat.threads, key = { it.id }) { t ->
                    val active = t.id == chat.activeThreadId
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 2.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (active) Palette.SurfaceHigh else Color.Transparent)
                            .combinedClickable(
                                onClick = { chat.switchTo(t.id); close() },
                                onLongClick = { onManage(t) }
                            )
                            .padding(horizontal = Space.x2, vertical = Space.x1)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                t.title.ifBlank { stringResource(R.string.thread_untitled) },
                                color = if (active) Palette.TextStrong else Palette.Text,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Text(threadTime(t.updatedAt), color = Palette.TextSecondary, style = MaterialTheme.typography.labelSmall)
                        }
                        Text(
                            t.preview.ifBlank { stringResource(R.string.thread_no_messages) },
                            color = Palette.TextSecondary,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Text(
                stringResource(R.string.drawer_hint),
                color = Palette.TextSecondary,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(horizontal = Space.x2, vertical = Space.half)
            )

            Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(Palette.Hairline).padding(vertical = Space.half))

            DrawerItem(AppIcons.Description, stringResource(R.string.profile_title)) { chat.openProfile(); close() }
            DrawerItem(AppIcons.Settings, stringResource(R.string.menu_settings)) { chat.openSettings(); close() }
            DrawerItem(AppIcons.Info, stringResource(R.string.menu_about)) { onAbout(); close() }
            Spacer(Modifier.height(Space.x1))
        }
    }
}

/** What this app is and where it comes from. */
@Composable
private fun AboutDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Palette.SurfaceHigh,
        shape = RoundedCornerShape(24.dp),
        title = { Text(stringResource(R.string.app_name), color = Palette.TextStrong, style = MaterialTheme.typography.titleMedium) },
        text = {
            Column {
                Text(
                    stringResource(R.string.about_version, Updater.installedVersion(context)),
                    color = Palette.TextSecondary,
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(Modifier.height(Space.x1))
                Text(stringResource(R.string.about_body), color = Palette.Text, style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(Space.x1))
                Text(stringResource(R.string.about_data), color = Palette.TextSecondary, style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.about_close), color = Palette.Accent) }
        },
        dismissButton = {
            TextButton(onClick = {
                try {
                    context.startActivity(
                        Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/AymanHussein0100/personal-assistant"))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                } catch (e: Exception) {
                    // no browser: the dialog still says what this is
                }
            }) { Text(stringResource(R.string.about_repo), color = Palette.TextSecondary) }
        }
    )
}

@Composable
private fun DrawerLink(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = Space.half)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = Space.x2, vertical = Space.x1 + 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = Palette.TextSecondary, modifier = Modifier.size(22.dp))
        Text(label, color = Palette.Text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = Space.x2))
    }
}
