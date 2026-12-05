package com.aymanhussein.personalassistant

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** The three organiser screens: lists, tasks with optional reminders, and the budget. Everything is stored on the phone. */

private fun money(v: Double) = Nlu2.Eval.format(Math.round(v * 100) / 100.0)

private fun dayTime(at: Long) = SimpleDateFormat("EEE d MMM, h:mm a", Locale.US).format(Date(at))

@Composable
private fun PanelScaffold(title: String, onBack: () -> Unit, host: SnackbarHostState, content: @Composable ColumnScope.() -> Unit) {
    Scaffold(
        containerColor = Palette.Background,
        snackbarHost = { SnackbarHost(host) { AppSnackbar(it) } },
        topBar = {
            Row(
                modifier = Modifier.fillMaxWidth().background(Palette.SurfaceDeep).statusBarsPadding().padding(horizontal = Space.half, vertical = Space.half),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) { Icon(AppIcons.ArrowBack, contentDescription = "Back", tint = Palette.Text) }
                Text(title, color = Palette.Text, style = MaterialTheme.typography.titleLarge)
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
            verticalArrangement = Arrangement.spacedBy(Space.x2),
            content = content
        )
    }
}

@Composable
private fun Card(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    Column(
        modifier = modifier.fillMaxWidth().clip(shape).background(Palette.Surface).border(1.dp, Palette.Hairline, shape).padding(Space.x2),
        content = content
    )
}

@Composable
private fun Field(value: String, onChange: (String) -> Unit, hint: String, modifier: Modifier = Modifier, number: Boolean = false) {
    TextField(
        value = value,
        onValueChange = onChange,
        modifier = modifier,
        singleLine = true,
        placeholder = { Text(hint, color = Palette.TextSecondary, style = MaterialTheme.typography.bodyMedium) },
        textStyle = MaterialTheme.typography.bodyMedium,
        keyboardOptions = KeyboardOptions(keyboardType = if (number) KeyboardType.Decimal else KeyboardType.Text),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = Palette.SurfaceHigh,
            unfocusedContainerColor = Palette.SurfaceHigh,
            focusedTextColor = Palette.Text,
            unfocusedTextColor = Palette.Text,
            cursorColor = Palette.Accent,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent
        ),
        shape = RoundedCornerShape(14.dp)
    )
}

@Composable
private fun CheckCircle(done: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(26.dp)
            .clip(CircleShape)
            .background(if (done) Palette.Success else Color.Transparent)
            .border(2.dp, if (done) Palette.Success else Palette.TextSecondary, CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        if (done) Icon(AppIcons.Check, contentDescription = "Done", tint = Color.White, modifier = Modifier.size(16.dp))
    }
}

@Composable
private fun SmallButton(icon: androidx.compose.ui.graphics.vector.ImageVector, desc: String, tint: Color = Palette.TextSecondary, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(40.dp)) {
        Icon(icon, contentDescription = desc, tint = tint, modifier = Modifier.size(22.dp))
    }
}

@Composable
private fun Hint(text: String) {
    Text(text, color = Palette.TextSecondary, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = Space.x1))
}

private fun pickDateTime(c: android.content.Context, onPicked: (Long) -> Unit) {
    val now = Calendar.getInstance()
    DatePickerDialog(c, { _, y, m, d ->
        TimePickerDialog(c, { _, h, mi ->
            val cal = Calendar.getInstance().apply { set(y, m, d, h, mi, 0); set(Calendar.MILLISECOND, 0) }
            onPicked(cal.timeInMillis)
        }, now.get(Calendar.HOUR_OF_DAY) + 1, 0, false).show()
    }, now.get(Calendar.YEAR), now.get(Calendar.MONTH), now.get(Calendar.DAY_OF_MONTH)).show()
}

// ---------------------------------------------------------------- lists

@Composable
fun ListsScreen(chat: ChatViewModel, host: SnackbarHostState) {
    val c = LocalContext.current
    var tick by remember { mutableStateOf(0) }
    val book = remember(tick) { OfflineStore.lists(c) }
    fun save() { OfflineStore.saveLists(c, book); tick++ }
    var newName by remember { mutableStateOf("") }

    PanelScaffold("Lists", { chat.closePanel() }, host) {
        val names = book.lists.keys.filter { it != "tasks" }
        if (names.isEmpty()) Hint("No lists yet. Make one below, or say \"add milk to the list\" in the chat.")
        names.forEach { name ->
            val items = book.lists[name].orEmpty()
            var text by remember(name) { mutableStateOf("") }
            val done = items.count { it.done }
            Card {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(if (name == ListBook.DEFAULT) "List" else name, color = Palette.TextStrong, style = MaterialTheme.typography.titleMedium)
                        Text(
                            if (items.isEmpty()) "Empty" else "$done of ${items.size} done",
                            color = Palette.TextSecondary, style = MaterialTheme.typography.bodySmall
                        )
                    }
                    if (done > 0) TextButton(onClick = {
                        book.lists[name] = items.filter { !it.done }.toMutableList()
                        save()
                    }) { Text("Clear done", color = Palette.Accent) }
                    SmallButton(AppIcons.Delete, "Delete list", Palette.Danger) { book.lists.remove(name); save() }
                }
                if (items.isNotEmpty()) {
                    Spacer(Modifier.height(Space.x1))
                    Box(modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(Palette.SurfaceHigh)) {
                        Box(modifier = Modifier.fillMaxWidth(done.toFloat() / items.size).height(6.dp).clip(CircleShape).background(Palette.Success))
                    }
                }
                items.forEachIndexed { i, e ->
                    Row(modifier = Modifier.fillMaxWidth().padding(top = Space.x1), verticalAlignment = Alignment.CenterVertically) {
                        CheckCircle(e.done) {
                            book.lists[name]!![i] = e.copy(done = !e.done)
                            save()
                        }
                        Text(
                            e.text,
                            color = if (e.done) Palette.TextSecondary else Palette.Text,
                            style = MaterialTheme.typography.bodyLarge,
                            textDecoration = if (e.done) TextDecoration.LineThrough else null,
                            modifier = Modifier.weight(1f).padding(horizontal = Space.x1)
                        )
                        SmallButton(AppIcons.Close, "Remove item") { book.lists[name]!!.removeAt(i); save() }
                    }
                }
                Row(modifier = Modifier.fillMaxWidth().padding(top = Space.x2), verticalAlignment = Alignment.CenterVertically) {
                    Field(text, { text = it }, "Add item", Modifier.weight(1f))
                    Spacer(Modifier.width(Space.x1))
                    SmallButton(AppIcons.Add, "Add", Palette.Accent) {
                        if (text.isNotBlank()) { book.add(name, listOf(text.trim())); text = ""; save() }
                    }
                }
            }
        }
        Card {
            Text("New list", color = Palette.TextStrong, style = MaterialTheme.typography.titleMedium)
            Row(modifier = Modifier.fillMaxWidth().padding(top = Space.x1), verticalAlignment = Alignment.CenterVertically) {
                Field(newName, { newName = it }, "Name, for example Groceries", Modifier.weight(1f))
                Spacer(Modifier.width(Space.x1))
                SmallButton(AppIcons.Add, "Create", Palette.Accent) {
                    val n = newName.trim()
                    if (n.isNotEmpty() && !n.equals("tasks", true)) { book.lists.getOrPut(n) { ArrayList() }; newName = ""; save() }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- tasks

@Composable
fun TasksScreen(chat: ChatViewModel, host: SnackbarHostState) {
    val c = LocalContext.current
    var tick by remember { mutableStateOf(0) }
    val book = remember(tick) { OfflineStore.lists(c) }
    val tasks = book.lists.getOrPut("tasks") { ArrayList() }
    fun save() { OfflineStore.saveLists(c, book); tick++ }
    var text by remember { mutableStateOf("") }
    var pendingAt by remember { mutableStateOf(0L) }

    /** Gives task [i] a reminder at [at], replacing any it had. */
    fun attach(i: Int, at: Long) {
        if (at <= System.currentTimeMillis()) { chat.snack("Pick a time in the future.", SnackKind.Error); return }
        val e = tasks[i]
        Offline.dropReminder(c, e)
        val rid = Offline.linkReminder(c, at, e.text)
        if (rid == null) {
            tasks[i] = e.copy(at = 0, rid = 0)
            chat.snack("Android would not schedule that reminder.", SnackKind.Error)
        } else {
            tasks[i] = e.copy(at = at, rid = rid)
            if (!ReminderReceiver.canPostNotifications(c)) chat.permissionRequests.trySend(PermissionRequest.Notifications)
            else chat.snack("Reminder set for " + dayTime(at), SnackKind.Success)
        }
        save()
    }

    PanelScaffold("Tasks", { chat.closePanel() }, host) {
        val open = tasks.count { !it.done }
        val doneN = tasks.size - open
        Card {
            Text(
                if (tasks.isEmpty()) "Nothing to do" else "$open to do" + if (doneN > 0) ", $doneN done" else "",
                color = Palette.TextStrong, style = MaterialTheme.typography.titleMedium
            )
            Row(modifier = Modifier.fillMaxWidth().padding(top = Space.x1), verticalAlignment = Alignment.CenterVertically) {
                Field(text, { text = it }, "New task", Modifier.weight(1f))
                SmallButton(AppIcons.Alarm, "Add a reminder time", if (pendingAt > 0) Palette.Accent else Palette.TextSecondary) {
                    pickDateTime(c) { pendingAt = it }
                }
                SmallButton(AppIcons.Add, "Add task", Palette.Accent) {
                    val t = text.trim()
                    if (t.isNotEmpty() && book.addTask(t)) {
                        val idx = tasks.lastIndex
                        text = ""
                        val at = pendingAt
                        pendingAt = 0
                        if (at > 0) attach(idx, at) else save()
                    }
                }
            }
            if (pendingAt > 0) {
                Row(
                    modifier = Modifier.padding(top = Space.x1).clip(RoundedCornerShape(10.dp)).background(Palette.SurfaceHigh)
                        .clickable { pendingAt = 0 }.padding(horizontal = Space.x1, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(AppIcons.Alarm, contentDescription = null, tint = Palette.Accent, modifier = Modifier.size(16.dp))
                    Text(dayTime(pendingAt), color = Palette.Text, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = Space.x1))
                    Icon(AppIcons.Close, contentDescription = "Remove time", tint = Palette.TextSecondary, modifier = Modifier.size(14.dp))
                }
            }
        }
        if (tasks.isEmpty()) Hint("Add a task above. Tap the alarm icon first to attach a reminder. You can also say \"add task call dad at 5 pm\" in the chat.")

        val order = tasks.withIndex().sortedWith(compareBy({ it.value.done }, { if (it.value.at > 0) it.value.at else Long.MAX_VALUE }))
        order.forEach { (i, e) ->
            val overdue = e.at > 0 && !e.done && e.at < System.currentTimeMillis()
            Card {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CheckCircle(e.done) {
                        if (!e.done) { Offline.dropReminder(c, e); tasks[i] = e.copy(done = true, at = 0, rid = 0) }
                        else tasks[i] = e.copy(done = false)
                        save()
                    }
                    Column(modifier = Modifier.weight(1f).padding(horizontal = Space.x1)) {
                        Text(
                            e.text,
                            color = if (e.done) Palette.TextSecondary else Palette.Text,
                            style = MaterialTheme.typography.bodyLarge,
                            textDecoration = if (e.done) TextDecoration.LineThrough else null,
                            maxLines = 3, overflow = TextOverflow.Ellipsis
                        )
                        if (e.at > 0 && !e.done) Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(AppIcons.Alarm, contentDescription = null, tint = if (overdue) Palette.Danger else Palette.Accent, modifier = Modifier.size(14.dp))
                            Text(
                                (if (overdue) "Was " else "") + dayTime(e.at),
                                color = if (overdue) Palette.Danger else Palette.TextSecondary,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(start = 4.dp)
                            )
                        }
                    }
                    if (!e.done) SmallButton(AppIcons.Alarm, if (e.at > 0) "Change reminder" else "Add reminder", if (e.at > 0) Palette.Accent else Palette.TextSecondary) {
                        pickDateTime(c) { attach(i, it) }
                    }
                    if (!e.done && e.at > 0) SmallButton(AppIcons.Close, "Remove reminder") {
                        Offline.dropReminder(c, e); tasks[i] = e.copy(at = 0, rid = 0); save()
                    }
                    SmallButton(AppIcons.Delete, "Delete task", Palette.Danger) {
                        Offline.dropReminder(c, e); tasks.removeAt(i); save()
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- budget

@Composable
fun BudgetScreen(chat: ChatViewModel, host: SnackbarHostState) {
    val c = LocalContext.current
    var tick by remember { mutableStateOf(0) }
    val book = remember(tick) { OfflineStore.expenses(c) }
    fun save() { OfflineStore.saveExpenses(c, book); tick++ }
    var period by remember { mutableStateOf("month") }
    var dialog by remember { mutableStateOf<String?>(null) } // "income", "expense" or "balance"

    val now = Calendar.getInstance()
    val since = Nlu2.periodStart(period, now)
    val report = book.report(since)
    val received = book.income(since)

    PanelScaffold("Budget", { chat.closePanel() }, host) {
        Card {
            Text("Balance", color = Palette.TextSecondary, style = MaterialTheme.typography.labelMedium)
            Text(
                if (book.hasBudget()) money(book.balance()) + " EGP" else "Not set",
                color = if (book.balance() < 0) Palette.Danger else Palette.TextStrong,
                style = MaterialTheme.typography.headlineMedium
            )
            Text(
                if (book.hasBudget()) "Set from what you have, then income and spending move it." else "Tell me what you have now, or log income.",
                color = Palette.TextSecondary, style = MaterialTheme.typography.bodySmall
            )
            Row(modifier = Modifier.padding(top = Space.x1), horizontalArrangement = Arrangement.spacedBy(Space.x1)) {
                ActionChip("+ Income", Palette.Success) { dialog = "income" }
                ActionChip("- Expense", Palette.Danger) { dialog = "expense" }
                ActionChip("I have...", Palette.Accent) { dialog = "balance" }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Space.x1)) {
            listOf("today" to "Today", "week" to "Week", "month" to "Month").forEach { (k, label) ->
                Text(
                    label,
                    color = if (period == k) Color.White else Palette.Text,
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.clip(CircleShape).background(if (period == k) Palette.Accent else Palette.SurfaceHigh)
                        .clickable { period = k }.padding(horizontal = Space.x2, vertical = Space.x1)
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Space.x1)) {
            Card(Modifier.weight(1f)) {
                Text("Received", color = Palette.TextSecondary, style = MaterialTheme.typography.labelMedium)
                Text(money(received), color = Palette.Success, style = MaterialTheme.typography.titleLarge)
            }
            Card(Modifier.weight(1f)) {
                Text("Spent", color = Palette.TextSecondary, style = MaterialTheme.typography.labelMedium)
                Text(money(report.total), color = Palette.Danger, style = MaterialTheme.typography.titleLarge)
            }
        }
        Card {
            Text("Spending by category", color = Palette.TextStrong, style = MaterialTheme.typography.titleMedium)
            if (report.byCategory.isEmpty()) Hint("Nothing spent in this period. Say \"spent 50 transport\" in the chat or tap - Expense.")
            val top = report.byCategory.maxOfOrNull { it.second } ?: 1.0
            report.byCategory.forEach { (cat, amount) ->
                Column(modifier = Modifier.padding(top = Space.x1)) {
                    Row {
                        Text(cat, color = Palette.Text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        Text(money(amount) + if (report.total > 0) "  " + Math.round(amount / report.total * 100) + "%" else "", color = Palette.TextSecondary, style = MaterialTheme.typography.bodyMedium)
                    }
                    Box(modifier = Modifier.padding(top = 4.dp).fillMaxWidth().height(8.dp).clip(CircleShape).background(Palette.SurfaceHigh)) {
                        Box(modifier = Modifier.fillMaxWidth((amount / top).toFloat().coerceIn(0.02f, 1f)).height(8.dp).clip(CircleShape).background(Palette.Accent))
                    }
                }
            }
        }
        Card {
            Text("Recent", color = Palette.TextStrong, style = MaterialTheme.typography.titleMedium)
            val recent = book.items.sortedByDescending { it.id }.take(15)
            if (recent.isEmpty()) Hint("No entries yet.")
            recent.forEach { e ->
                Row(modifier = Modifier.fillMaxWidth().padding(top = Space.half), verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text((e.category + if (e.note.isNotBlank()) " " + e.note else "").trim(), color = Palette.Text, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(SimpleDateFormat("d MMM, h:mm a", Locale.US).format(Date(e.at)), color = Palette.TextSecondary, style = MaterialTheme.typography.bodySmall)
                    }
                    Text(
                        (if (e.income) "+" else "-") + money(e.amount),
                        color = if (e.income) Palette.Success else Palette.Danger,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    SmallButton(AppIcons.Close, "Delete entry") { book.remove(e.id); save() }
                }
            }
        }
        Text("Amounts are in Egyptian pounds and stay on this phone.", color = Palette.TextSecondary, style = MaterialTheme.typography.bodySmall)
    }

    dialog?.let { kind ->
        var amount by remember(kind) { mutableStateOf("") }
        var label by remember(kind) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { dialog = null },
            containerColor = Palette.Surface,
            shape = RoundedCornerShape(24.dp),
            title = {
                Text(
                    when (kind) { "income" -> "Money received"; "expense" -> "Money spent"; else -> "What do you have now?" },
                    color = Palette.Text, style = MaterialTheme.typography.titleMedium
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(Space.x1)) {
                    Field(amount, { amount = it }, "Amount in EGP", Modifier.fillMaxWidth(), number = true)
                    if (kind != "balance") Field(label, { label = it }, if (kind == "income") "From, for example salary" else "Category, for example food", Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val v = amount.replace(',', '.').toDoubleOrNull()
                    if (v == null || (v <= 0 && kind != "balance")) {
                        chat.snack("Type an amount.", SnackKind.Error)
                    } else {
                        val first = label.trim().split(" ").firstOrNull().orEmpty().lowercase()
                        val rest = label.trim().split(" ").drop(1).joinToString(" ")
                        when (kind) {
                            "income" -> book.addIncome(v, label.trim(), System.currentTimeMillis())
                            "expense" -> book.add(v, first, rest, System.currentTimeMillis())
                            else -> book.setBalance(v)
                        }
                        dialog = null
                        save()
                    }
                }) { Text("Save", color = Palette.Accent) }
            },
            dismissButton = { TextButton(onClick = { dialog = null }) { Text("Cancel", color = Palette.TextSecondary) } }
        )
    }
}

@Composable
private fun ActionChip(label: String, color: Color, onClick: () -> Unit) {
    Text(
        label,
        color = color,
        style = MaterialTheme.typography.labelLarge,
        modifier = Modifier.clip(CircleShape).border(1.dp, color, CircleShape).clickable(onClick = onClick).padding(horizontal = Space.x2, vertical = Space.x1)
    )
}
