package com.aymanhussein.personalassistant

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

class MainActivity : ComponentActivity() {
    private val chat: ChatViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        chat.startActivityHandler = { intent -> startActivity(intent) }
        chat.checkOnLaunch()
        setContent {
            AppTheme { ChatScreen(chat) }
        }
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

private fun readAttachment(context: android.content.Context, uri: Uri): Attachment {
    var name = "file"
    var size = 0L
    try {
        context.contentResolver.query(uri, null, null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val n = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val s = c.getColumnIndex(OpenableColumns.SIZE)
                if (n >= 0) name = c.getString(n) ?: name
                if (s >= 0 && !c.isNull(s)) size = c.getLong(s)
            }
        }
    } catch (e: Exception) {
    }
    val mime = context.contentResolver.getType(uri) ?: "application/octet-stream"
    return Attachment(uri.toString(), name, mime, size)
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

@Composable
private fun ChatScreen(chat: ChatViewModel) {
    val context = LocalContext.current
    var menuOpen by remember { mutableStateOf(false) }
    var notificationStatus by remember { mutableStateOf<String?>(null) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        notificationStatus = if (granted) {
            ReminderScheduler.schedule(context).message
        } else {
            context.getString(R.string.status_permission_denied)
        }
    }

    fun runNotificationTest() {
        val needsPermission = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        if (needsPermission) {
            permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            val result = ReminderScheduler.schedule(context)
            notificationStatus = result.message
            if (result.needsExactAlarmSetup && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                try {
                    context.startActivity(
                        Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:" + context.packageName))
                    )
                } catch (e: Exception) {
                }
            }
        }
    }

    if (chat.screen == Screen.Settings) {
        BackHandler { chat.closeSettings() }
        SettingsScreen(chat)
        return
    }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) chat.attach(readAttachment(context, uri))
    }
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) chat.startRecording() else chat.postAgent(context.getString(R.string.mic_denied))
    }
    var eventForPermission by remember { mutableStateOf<Long?>(null) }
    val calendarPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        val id = eventForPermission
        eventForPermission = null
        if (id != null) {
            if (result.values.all { it }) chat.addEvent(id) else chat.eventPermissionDenied(id)
        }
    }

    Scaffold(
        containerColor = Palette.Background,
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Palette.SurfaceDeep)
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier.size(36.dp).clip(CircleShape).background(Palette.Accent),
                    contentAlignment = Alignment.Center
                ) { Text("🤖", fontSize = 18.sp) }
                Column(modifier = Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(
                        stringResource(R.string.app_name),
                        color = Palette.Text, fontWeight = FontWeight.SemiBold, fontSize = 16.sp
                    )
                    Text(
                        stringResource(
                            if (chat.hasKey) R.string.header_status_ai else R.string.header_status_no_ai,
                            Updater.installedVersion(context)
                        ),
                        color = Palette.TextSecondary, fontSize = 12.sp
                    )
                }
                Box {
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.menu), tint = Palette.TextSecondary)
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.menu_settings)) },
                            onClick = { menuOpen = false; chat.openSettings() }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.menu_check_update)) },
                            onClick = { menuOpen = false; chat.checkForUpdate(manual = true) }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.schedule_button)) },
                            onClick = { menuOpen = false; runNotificationTest() }
                        )
                    }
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
            notificationStatus?.let { msg ->
                Text(
                    msg,
                    color = Palette.TextSecondary, fontSize = 12.sp,
                    modifier = Modifier.fillMaxWidth().background(Palette.Surface).padding(horizontal = 16.dp, vertical = 6.dp)
                )
            }
            MessageList(
                chat,
                modifier = Modifier.weight(1f),
                onAddEvent = { id ->
                    if (DeviceActions.hasCalendarPermission(context)) chat.addEvent(id)
                    else {
                        eventForPermission = id
                        calendarPermission.launch(arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR))
                    }
                }
            )
            PendingAttachmentChip(chat)
            InputBar(
                chat,
                onPickFile = { filePicker.launch(arrayOf("*/*")) },
                onMic = {
                    if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) chat.startRecording()
                    else micPermission.launch(Manifest.permission.RECORD_AUDIO)
                }
            )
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
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        when (state) {
            is UpdateUi.Checking -> BannerText(stringResource(R.string.update_checking))
            is UpdateUi.Available -> {
                BannerText(stringResource(R.string.update_available, state.info.version))
                Row {
                    TextButton(onClick = { chat.downloadUpdate(state.info) }) { Text(stringResource(R.string.update_download)) }
                    TextButton(onClick = { chat.dismissUpdate() }) { Text(stringResource(R.string.dismiss), color = Palette.TextSecondary) }
                }
            }
            is UpdateUi.Downloading -> {
                BannerText(stringResource(R.string.update_downloading, state.info.version, state.percent))
                LinearProgressIndicator(
                    progress = { state.percent / 100f },
                    modifier = Modifier.fillMaxWidth(),
                    color = Palette.Accent
                )
            }
            is UpdateUi.ReadyToInstall -> {
                BannerText(stringResource(R.string.update_ready, state.info.version))
                Row {
                    TextButton(onClick = { chat.install(state.info, state.apk) }) { Text(stringResource(R.string.update_install_again)) }
                    TextButton(onClick = { chat.dismissUpdate() }) { Text(stringResource(R.string.dismiss), color = Palette.TextSecondary) }
                }
            }
            is UpdateUi.NeedsPermission -> {
                BannerText(stringResource(R.string.update_needs_permission))
                Row {
                    TextButton(onClick = { chat.openInstallSettings() }) { Text(stringResource(R.string.update_open_settings)) }
                    TextButton(onClick = { chat.install(state.info, state.apk) }) { Text(stringResource(R.string.update_try_again)) }
                }
            }
            is UpdateUi.Note -> {
                BannerText(state.message)
                TextButton(onClick = { chat.dismissUpdate() }) { Text(stringResource(R.string.dismiss), color = Palette.TextSecondary) }
            }
            UpdateUi.Hidden -> Unit
        }
    }
}

@Composable
private fun BannerText(text: String) {
    Text(text, color = Palette.Text, fontSize = 14.sp)
}

@Composable
private fun MessageList(chat: ChatViewModel, modifier: Modifier, onAddEvent: (Long) -> Unit) {
    val listState = rememberLazyListState()
    val count = chat.messages.size
    val lastText = chat.messages.lastOrNull()?.text
    LaunchedEffect(count, lastText) {
        if (count > 0) listState.animateScrollToItem(count - 1)
    }
    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        items(chat.messages, key = { it.id }) { msg ->
            Bubble(msg, playing = chat.playingId == msg.id, onPlay = { chat.togglePlay(msg) },
                onAddEvent = { onAddEvent(msg.id) }, onCancelEvent = { chat.cancelEvent(msg.id) })
        }
    }
}

@Composable
private fun Bubble(msg: ChatMessage, playing: Boolean, onPlay: () -> Unit, onAddEvent: () -> Unit, onCancelEvent: () -> Unit) {
    val mine = msg.fromUser
    val shape = RoundedCornerShape(
        topStart = 18.dp, topEnd = 18.dp,
        bottomStart = if (mine) 18.dp else 4.dp,
        bottomEnd = if (mine) 4.dp else 18.dp
    )
    val textColor = if (mine) Color.White else Palette.Text
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (mine) Alignment.End else Alignment.Start
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 300.dp)
                .clip(shape)
                .background(if (mine) Palette.Accent else Palette.Surface)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (msg.thinking) {
                ThinkingDots()
            }
            msg.attachment?.let { AttachmentContent(it, textColor) }
            msg.voice?.let { VoiceContent(it, playing, onPlay) }
            msg.event?.let { EventCard(it, onAddEvent, onCancelEvent) }
            if (msg.text.isNotEmpty()) {
                Text(
                    msg.text,
                    color = textColor,
                    fontSize = 15.sp,
                    lineHeight = 21.sp,
                    style = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Content)
                )
            }
        }
        if (!msg.thinking) {
            Text(
                DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(msg.timeMillis)),
                color = Palette.TextSecondary,
                fontSize = 11.sp,
                modifier = Modifier.padding(top = 2.dp, start = 6.dp, end = 6.dp)
            )
        }
    }
}

@Composable
private fun Thumbnail(uri: String, maxSizePx: Int, modifier: Modifier) {
    val context = LocalContext.current
    var bitmap by remember(uri) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(uri) {
        bitmap = withContext(Dispatchers.IO) {
            try {
                val u = Uri.parse(uri)
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(u)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                var sample = 1
                while (bounds.outWidth / sample > maxSizePx * 2 || bounds.outHeight / sample > maxSizePx * 2) sample *= 2
                val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                context.contentResolver.openInputStream(u)?.use { BitmapFactory.decodeStream(it, null, opts) }?.asImageBitmap()
            } catch (e: Exception) {
                null
            }
        }
    }
    val bmp = bitmap
    if (bmp != null) {
        Image(bitmap = bmp, contentDescription = null, contentScale = ContentScale.Crop, modifier = modifier)
    } else {
        Box(modifier = modifier.background(Palette.SurfaceDeep), contentAlignment = Alignment.Center) { Text("🖼", fontSize = 20.sp) }
    }
}

@Composable
private fun AttachmentContent(a: Attachment, textColor: Color) {
    if (a.isImage) {
        Thumbnail(a.uri, 600, Modifier.size(width = 220.dp, height = 160.dp).clip(RoundedCornerShape(12.dp)))
    } else {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("📄", fontSize = 24.sp)
            Column {
                Text(a.name, color = textColor, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val size = humanSize(a.sizeBytes)
                if (size.isNotEmpty()) Text(size, color = textColor.copy(alpha = 0.7f), fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun VoiceContent(v: VoiceNote, playing: Boolean, onPlay: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(
            modifier = Modifier.size(38.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.22f)),
            contentAlignment = Alignment.Center
        ) {
            IconButton(onClick = onPlay, modifier = Modifier.size(38.dp)) {
                Text(if (playing) "⏸" else "▶", fontSize = 16.sp, color = Color.White)
            }
        }
        Column {
            Text(stringResource(R.string.voice_note), color = Color.White, fontSize = 14.sp)
            Text(clockText(v.durationMs), color = Color.White.copy(alpha = 0.75f), fontSize = 12.sp)
        }
    }
}

@Composable
private fun EventCard(e: EventProposal, onAdd: () -> Unit, onCancel: () -> Unit) {
    val whenText = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(e.startMillis))
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("📅 " + e.title, color = Palette.Text, fontWeight = FontWeight.SemiBold, fontSize = 15.sp,
            style = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Content))
        Text(whenText + " · " + stringResource(R.string.event_minutes, e.durationMin), color = Palette.TextSecondary, fontSize = 13.sp)
        when (e.state) {
            EventState.PENDING -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onAdd, colors = ButtonDefaults.buttonColors(containerColor = Palette.Accent)) {
                    Text(stringResource(R.string.event_add))
                }
                TextButton(onClick = onCancel) { Text(stringResource(R.string.event_cancel), color = Palette.TextSecondary) }
            }
            EventState.ADDED -> Text(stringResource(R.string.event_state_added), color = Palette.TextSecondary, fontSize = 13.sp)
            EventState.CANCELLED -> Text(stringResource(R.string.event_state_cancelled), color = Palette.TextSecondary, fontSize = 13.sp)
            EventState.FAILED -> Text(stringResource(R.string.event_state_failed), color = Palette.TextSecondary, fontSize = 13.sp)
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
            .padding(start = 12.dp, end = 12.dp, top = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(14.dp))
                .background(Palette.Surface)
                .padding(start = 8.dp, top = 6.dp, bottom = 6.dp, end = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (a.isImage) Thumbnail(a.uri, 120, Modifier.size(40.dp).clip(RoundedCornerShape(8.dp)))
            else Text("📄", fontSize = 24.sp)
            Column(modifier = Modifier.widthIn(max = 220.dp)) {
                Text(a.name, color = Palette.Text, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val size = humanSize(a.sizeBytes)
                if (size.isNotEmpty()) Text(size, color = Palette.TextSecondary, fontSize = 11.sp)
            }
            IconButton(onClick = { chat.attach(null) }, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.remove_attachment), tint = Palette.TextSecondary)
            }
        }
    }
}

/** The "thinking" state: three dots that pulse one after another. */
@Composable
private fun ThinkingDots() {
    val transition = rememberInfiniteTransition(label = "thinking")
    Row(
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(vertical = 5.dp)
    ) {
        for (i in 0 until 3) {
            val a by transition.animateFloat(
                initialValue = 0.25f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = tween(500, delayMillis = i * 160),
                    repeatMode = RepeatMode.Reverse
                ),
                label = "dot$i"
            )
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .alpha(a)
                    .clip(CircleShape)
                    .background(Palette.TextSecondary)
            )
        }
    }
}

@Composable
private fun InputBar(chat: ChatViewModel, onPickFile: () -> Unit, onMic: () -> Unit) {
    var input by rememberSaveable { mutableStateOf("") }
    val canSend = input.isNotBlank() || chat.pendingAttachment != null
    fun submit() {
        if (canSend) {
            chat.send(input)
            input = ""
        }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Palette.SurfaceDeep)
            .navigationBarsPadding()
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        if (chat.recording) {
            RecordingPill(chat, Modifier.weight(1f))
        } else {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(26.dp))
                    .background(Palette.Surface),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onPickFile) {
                    Text("📎", fontSize = 20.sp)
                }
                TextField(
                    value = input,
                    onValueChange = { input = it },
                    modifier = Modifier.weight(1f),
                    placeholder = { Text(stringResource(R.string.input_hint), color = Palette.TextSecondary) },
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
            }
        }
        Spacer(modifier = Modifier.size(8.dp))
        val showSend = chat.recording || canSend
        Box(
            modifier = Modifier.size(48.dp).clip(CircleShape).background(Palette.Accent),
            contentAlignment = Alignment.Center
        ) {
            IconButton(
                onClick = {
                    when {
                        chat.recording -> chat.stopRecordingAndSend()
                        canSend -> submit()
                        else -> onMic()
                    }
                },
                modifier = Modifier.size(48.dp)
            ) {
                if (showSend) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = stringResource(R.string.send), tint = Color.White)
                } else {
                    Text("🎤", fontSize = 22.sp)
                }
            }
        }
    }
}

@Composable
private fun RecordingPill(chat: ChatViewModel, modifier: Modifier) {
    val transition = rememberInfiniteTransition(label = "rec")
    val a by transition.animateFloat(
        initialValue = 0.3f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "recdot"
    )
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(26.dp))
            .background(Palette.Surface)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = { chat.cancelRecording() }) {
            Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.record_cancel), tint = Palette.Danger)
        }
        Box(modifier = Modifier.size(10.dp).alpha(a).clip(CircleShape).background(Palette.Danger))
        Text(
            clockText(chat.recordingMs),
            color = Palette.Text, fontSize = 16.sp,
            modifier = Modifier.padding(start = 8.dp)
        )
        Text(
            stringResource(R.string.recording_hint),
            color = Palette.TextSecondary, fontSize = 12.sp,
            modifier = Modifier.padding(start = 12.dp)
        )
    }
}

@Composable
private fun SettingsScreen(chat: ChatViewModel) {
    val context = LocalContext.current
    var keyInput by rememberSaveable { mutableStateOf("") }
    var modelInput by rememberSaveable { mutableStateOf(chat.model) }
    // Read so the panel redraws after each AI call.
    @Suppress("UNUSED_VARIABLE") val tick = chat.usageTick
    val usage = UsageStore.snapshot()
    val limits = FreeTier.forModel(chat.model)

    fun openUrl(url: String) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            chat.postAgent(context.getString(R.string.no_browser))
        }
    }

    Scaffold(
        containerColor = Palette.Background,
        topBar = {
            Row(
                modifier = Modifier.fillMaxWidth().background(Palette.SurfaceDeep).statusBarsPadding().padding(horizontal = 4.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = { chat.closeSettings() }) { Text("←", color = Palette.Text, fontSize = 22.sp) }
                Text(stringResource(R.string.menu_settings), color = Palette.Text, fontWeight = FontWeight.SemiBold, fontSize = 18.sp)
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
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            SectionTitle(stringResource(R.string.settings_key_title))
            Text(stringResource(R.string.settings_key_help), color = Palette.TextSecondary, fontSize = 13.sp)
            Text(
                stringResource(if (chat.hasKey) R.string.settings_key_present else R.string.settings_key_absent),
                color = if (chat.hasKey) Palette.Text else Palette.TextSecondary, fontSize = 14.sp, fontWeight = FontWeight.Medium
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
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { if (chat.saveKey(keyInput)) keyInput = "" },
                    colors = ButtonDefaults.buttonColors(containerColor = Palette.Accent)
                ) { Text(stringResource(R.string.settings_save)) }
                if (chat.hasKey) {
                    OutlinedButton(onClick = { chat.removeKey() }) { Text(stringResource(R.string.settings_remove), color = Palette.Danger) }
                }
            }
            TextButton(onClick = { openUrl("https://aistudio.google.com/apikey") }) { Text(stringResource(R.string.settings_get_key)) }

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
            chat.settingsNote?.let { Text(it, color = Palette.Text, fontSize = 13.sp) }

            Spacer(Modifier.height(8.dp))
            SectionTitle(stringResource(R.string.usage_title))
            Text(stringResource(R.string.usage_help), color = Palette.TextSecondary, fontSize = 13.sp)
            UsageRow(stringResource(R.string.usage_requests), usage.requests.toString())
            usage.perModel.forEach { m ->
                Text("  ${m.model}: ${m.requests}", color = Palette.TextSecondary, fontSize = 12.sp)
            }
            UsageRow(stringResource(R.string.usage_in), "%,d".format(usage.promptTokens))
            UsageRow(stringResource(R.string.usage_out), "%,d".format(usage.outputTokens))
            if (usage.thoughtTokens > 0) UsageRow(stringResource(R.string.usage_think), "%,d".format(usage.thoughtTokens))
            UsageRow(stringResource(R.string.usage_total), "%,d".format(usage.totalTokens))
            UsageRow(stringResource(R.string.usage_failed), usage.failedRequests.toString())
            Text(
                usage.lastQuotaNote ?: stringResource(R.string.usage_no_quota_hit),
                color = if (usage.lastQuotaNote != null) Palette.Danger else Palette.TextSecondary, fontSize = 13.sp
            )
            Text(
                stringResource(R.string.usage_reset_note, UsageStore.nextPacificMidnight(java.time.ZonedDateTime.now()).format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"))),
                color = Palette.TextSecondary, fontSize = 12.sp
            )

            Spacer(Modifier.height(8.dp))
            SectionTitle(stringResource(R.string.limits_title, chat.model))
            if (limits != null) {
                UsageRow(stringResource(R.string.limits_rpd), limits.perDay)
                UsageRow(stringResource(R.string.limits_rpm), limits.perMinute)
                UsageRow(stringResource(R.string.limits_tpm), limits.tokensPerMinute)
                Text(stringResource(R.string.limits_label, FreeTier.CHECKED), color = Palette.TextSecondary, fontSize = 12.sp)
            } else {
                Text(stringResource(R.string.limits_unknown, FreeTier.CHECKED), color = Palette.TextSecondary, fontSize = 13.sp)
            }
            TextButton(onClick = { openUrl(FreeTier.USAGE_URL) }) { Text(stringResource(R.string.usage_open_ai_studio)) }
            TextButton(onClick = { openUrl(FreeTier.RATE_LIMIT_URL) }) { Text(stringResource(R.string.usage_open_limits_doc)) }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, color = Palette.Text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
}

@Composable
private fun UsageRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = Palette.Text, fontSize = 14.sp)
        Text(value, color = Palette.Text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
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
