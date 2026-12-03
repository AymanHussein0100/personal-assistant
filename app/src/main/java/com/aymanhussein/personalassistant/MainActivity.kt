package com.aymanhussein.personalassistant

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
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
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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

    override fun onDestroy() {
        chat.startActivityHandler = null
        super.onDestroy()
    }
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
                // Same behaviour as v0.1: point at the exact-alarm screen, the inexact alarm still fires.
                try {
                    context.startActivity(
                        Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:" + context.packageName))
                    )
                } catch (e: Exception) {
                }
            }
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
                        stringResource(R.string.header_status, Updater.installedVersion(context)),
                        color = Palette.TextSecondary, fontSize = 12.sp
                    )
                }
                Box {
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.menu), tint = Palette.TextSecondary)
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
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
            MessageList(chat, modifier = Modifier.weight(1f))
            InputBar(chat)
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
private fun MessageList(chat: ChatViewModel, modifier: Modifier) {
    val listState = rememberLazyListState()
    val count = chat.messages.size
    val lastText = chat.messages.lastOrNull()?.text
    LaunchedEffect(count, lastText) {
        if (count > 0) listState.animateScrollToItem(count - 1)
    }
    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxWidth(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        items(chat.messages, key = { it.id }) { msg -> Bubble(msg) }
    }
}

@Composable
private fun Bubble(msg: ChatMessage) {
    val mine = msg.fromUser
    val shape = RoundedCornerShape(
        topStart = 18.dp, topEnd = 18.dp,
        bottomStart = if (mine) 18.dp else 4.dp,
        bottomEnd = if (mine) 4.dp else 18.dp
    )
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (mine) Alignment.End else Alignment.Start
    ) {
        Box(
            modifier = Modifier
                .widthIn(max = 300.dp)
                .clip(shape)
                .background(if (mine) Palette.Accent else Palette.Surface)
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            if (msg.thinking) {
                ThinkingDots()
            } else {
                Text(
                    msg.text,
                    color = if (mine) Color.White else Palette.Text,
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
private fun InputBar(chat: ChatViewModel) {
    var input by rememberSaveable { mutableStateOf("") }
    fun submit() {
        if (input.isNotBlank()) {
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
        verticalAlignment = Alignment.CenterVertically
    ) {
        TextField(
            value = input,
            onValueChange = { input = it },
            modifier = Modifier.weight(1f),
            placeholder = { Text(stringResource(R.string.input_hint), color = Palette.TextSecondary) },
            shape = RoundedCornerShape(24.dp),
            maxLines = 4,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = { submit() }),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = Palette.Surface,
                unfocusedContainerColor = Palette.Surface,
                focusedTextColor = Palette.Text,
                unfocusedTextColor = Palette.Text,
                cursorColor = Palette.Accent,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent
            )
        )
        IconButton(onClick = { chat.micTapped() }) {
            Text("🎤", fontSize = 22.sp, textAlign = TextAlign.Center)
        }
        IconButton(
            onClick = { submit() },
            modifier = Modifier.clip(CircleShape).background(Palette.Accent)
        ) {
            Icon(Icons.AutoMirrored.Filled.Send, contentDescription = stringResource(R.string.send), tint = Color.White)
        }
    }
}
