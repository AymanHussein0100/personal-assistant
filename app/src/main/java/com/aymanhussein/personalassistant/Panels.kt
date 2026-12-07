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
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.util.Calendar
import java.util.Date

/**
 * The organiser screens: lists, tasks with optional reminders, and the budget.
 * Every string goes through resources so the whole screen follows the app language, and every row
 * uses start/end padding so it mirrors correctly in Arabic.
 */

private fun money(v: Double) = Nlu2.Eval.format(Math.round(v * 100) / 100.0)

private fun dayTime(c: android.content.Context, at: Long) = AppLang.dateFormat(c, "EEE d MMM, h:mm a").format(Date(at))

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
                IconButton(onClick = onBack) { Icon(AppIcons.ArrowBack, contentDescription = stringResource(R.string.back), tint = Palette.Text) }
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
private fun Field(
    value: String,
    onChange: (String) -> Unit,
    hint: String,
    modifier: Modifier = Modifier,
    number: Boolean = false,
    password: Boolean = false
) {
    TextField(
        value = value,
        onValueChange = onChange,
        modifier = modifier,
        singleLine = true,
        placeholder = { Text(hint, color = Palette.TextSecondary, style = MaterialTheme.typography.bodyMedium) },
        textStyle = MaterialTheme.typography.bodyMedium,
        keyboardOptions = KeyboardOptions(keyboardType = if (number) KeyboardType.Decimal else KeyboardType.Text),
        visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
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
private fun SmallButton(icon: androidx.compose.ui.graphics.vector.ImageVector, desc: String, tint: Color = Palette.TextSecondary, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(40.dp)) {
        Icon(icon, contentDescription = desc, tint = tint, modifier = Modifier.size(22.dp))
    }
}

@Composable
private fun Hint(text: String) {
    Text(text, color = Palette.TextSecondary, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = Space.x1))
}

@Composable
private fun Bar(fraction: Float, color: Color) {
    Box(modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(Palette.SurfaceHigh)) {
        Box(modifier = Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).height(6.dp).clip(CircleShape).background(color))
    }
}

@Composable
private fun Chip(label: String, color: Color, selected: Boolean = false, onClick: () -> Unit) {
    Text(
        label,
        color = if (selected) Color.White else color,
        style = MaterialTheme.typography.labelLarge,
        modifier = Modifier
            .clip(CircleShape)
            .background(if (selected) Palette.Accent else Color.Transparent)
            .border(1.dp, if (selected) Palette.Accent else color, CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = Space.x2, vertical = Space.x1)
    )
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
    // Keyed on the account as well as the tick, so signing in or out re-reads the right data.
    val owner = Cloud.ownerKey(c)
    val bookKey = remember(tick, owner) { Scope.listsKey(owner) }
    val book = remember(tick, owner) { OfflineStore.listsAt(c, bookKey) }
    fun save() {
        OfflineStore.saveListsAt(c, bookKey, book)
        tick++
    }
    var newName by remember { mutableStateOf("") }
    val showDone = remember { mutableStateMapOf<String, Boolean>() }

    PanelScaffold(stringResource(R.string.lists_title), { chat.closePanel() }, host) {
        val names = book.lists.keys.filter { it != "tasks" && book.lists[it]?.isNotEmpty() == true }
        if (names.isEmpty()) Hint(stringResource(R.string.lists_empty))

        names.forEach { name ->
            val items = book.lists[name].orEmpty()
            val openIdx = items.indices.filter { !items[it].done }
            val doneIdx = items.indices.filter { items[it].done }
            var text by remember(name) { mutableStateOf("") }
            val heading = if (name == ListBook.DEFAULT) stringResource(R.string.lists_default_name) else name
            val expanded = showDone[name] ?: false

            Card {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(heading, color = Palette.TextStrong, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            stringResource(R.string.lists_done_of, doneIdx.size, items.size),
                            color = Palette.TextSecondary, style = MaterialTheme.typography.bodySmall
                        )
                    }
                    if (doneIdx.isNotEmpty()) {
                        SmallButton(AppIcons.Check, stringResource(R.string.lists_clear_done), Palette.TextSecondary) {
                            book.lists[name] = items.filter { !it.done }.toMutableList()
                            save()
                        }
                    }
                    SmallButton(AppIcons.Delete, stringResource(R.string.lists_delete_list), Palette.Danger) {
                        book.lists.remove(name)
                        save()
                    }
                }
                Spacer(Modifier.height(Space.x1))
                Bar(if (items.isEmpty()) 0f else doneIdx.size.toFloat() / items.size, Palette.Success)

                openIdx.forEach { i ->
                    val e = items[i]
                    Row(modifier = Modifier.fillMaxWidth().padding(top = Space.half), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = false,
                            onCheckedChange = {
                                book.lists[name]!![i] = e.copy(done = true)
                                save()
                            },
                            colors = CheckboxDefaults.colors(checkedColor = Palette.Success, uncheckedColor = Palette.TextSecondary)
                        )
                        Text(
                            e.text,
                            color = Palette.Text,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.weight(1f).padding(end = Space.x1)
                        )
                        SmallButton(AppIcons.Close, stringResource(R.string.lists_remove_item)) {
                            book.lists[name]!!.removeAt(i)
                            save()
                        }
                    }
                }

                if (doneIdx.isNotEmpty()) {
                    TextButton(onClick = { showDone[name] = !expanded }) {
                        Text(
                            stringResource(if (expanded) R.string.lists_hide_done else R.string.lists_show_done, doneIdx.size),
                            color = Palette.Accent, style = MaterialTheme.typography.labelLarge
                        )
                    }
                    if (expanded) doneIdx.forEach { i ->
                        val e = items[i]
                        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = true,
                                onCheckedChange = {
                                    book.lists[name]!![i] = e.copy(done = false)
                                    save()
                                },
                                colors = CheckboxDefaults.colors(checkedColor = Palette.Success, uncheckedColor = Palette.TextSecondary)
                            )
                            Text(
                                e.text,
                                color = Palette.TextSecondary,
                                style = MaterialTheme.typography.bodyLarge,
                                textDecoration = TextDecoration.LineThrough,
                                modifier = Modifier.weight(1f).padding(end = Space.x1)
                            )
                            SmallButton(AppIcons.Close, stringResource(R.string.lists_remove_item)) {
                                book.lists[name]!!.removeAt(i)
                                save()
                            }
                        }
                    }
                }

                Row(modifier = Modifier.fillMaxWidth().padding(top = Space.x1), verticalAlignment = Alignment.CenterVertically) {
                    Field(text, { text = it }, stringResource(R.string.lists_add_hint), Modifier.weight(1f))
                    Spacer(Modifier.width(Space.half))
                    SmallButton(AppIcons.Add, stringResource(R.string.lists_add_hint), Palette.Accent) {
                        if (text.isNotBlank()) {
                            book.add(name, listOf(text.trim()))
                            text = ""
                            save()
                        }
                    }
                }
            }
        }

        Card {
            Text(stringResource(R.string.lists_new), color = Palette.TextStrong, style = MaterialTheme.typography.titleMedium)
            Row(modifier = Modifier.fillMaxWidth().padding(top = Space.x1), verticalAlignment = Alignment.CenterVertically) {
                Field(newName, { newName = it }, stringResource(R.string.lists_name_hint), Modifier.weight(1f))
                Spacer(Modifier.width(Space.half))
                SmallButton(AppIcons.Add, stringResource(R.string.lists_create), Palette.Accent) {
                    val n = newName.trim()
                    if (n.isNotEmpty() && !n.equals("tasks", true)) {
                        book.lists.getOrPut(n) { ArrayList() }
                        newName = ""
                        save()
                    }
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
    // Keyed on the account as well as the tick, so signing in or out re-reads the right data.
    val owner = Cloud.ownerKey(c)
    val bookKey = remember(tick, owner) { Scope.listsKey(owner) }
    val book = remember(tick, owner) { OfflineStore.listsAt(c, bookKey) }
    val tasks = book.lists.getOrPut("tasks") { ArrayList() }
    fun save() {
        OfflineStore.saveListsAt(c, bookKey, book)
        tick++
    }
    var text by remember { mutableStateOf("") }
    var pendingAt by remember { mutableStateOf(0L) }
    val lc = AppLang.localized(c)

    fun attach(i: Int, at: Long) {
        if (at <= System.currentTimeMillis()) {
            chat.snack(lc.getString(R.string.tasks_pick_future), SnackKind.Error)
            return
        }
        val e = tasks[i]
        Offline.dropReminder(c, e)
        val rid = Offline.linkReminder(c, at, e.text)
        if (rid == null) {
            tasks[i] = e.copy(at = 0, rid = 0)
            chat.snack(lc.getString(R.string.tasks_no_schedule), SnackKind.Error)
        } else {
            tasks[i] = e.copy(at = at, rid = rid)
            if (!ReminderReceiver.canPostNotifications(c)) chat.permissionRequests.trySend(PermissionRequest.Notifications)
            else chat.snack(lc.getString(R.string.tasks_reminder_set, dayTime(c, at)), SnackKind.Success)
        }
        save()
    }

    PanelScaffold(stringResource(R.string.tasks_title), { chat.closePanel() }, host) {
        val open = tasks.count { !it.done }
        val doneN = tasks.size - open
        Card {
            Text(
                when {
                    tasks.isEmpty() -> stringResource(R.string.tasks_nothing)
                    doneN > 0 -> stringResource(R.string.tasks_summary_done, open, doneN)
                    else -> stringResource(R.string.tasks_summary, open)
                },
                color = Palette.TextStrong, style = MaterialTheme.typography.titleMedium
            )
            Row(modifier = Modifier.fillMaxWidth().padding(top = Space.x1), verticalAlignment = Alignment.CenterVertically) {
                Field(text, { text = it }, stringResource(R.string.tasks_new_hint), Modifier.weight(1f))
                SmallButton(AppIcons.Alarm, stringResource(R.string.tasks_add_reminder), if (pendingAt > 0) Palette.Accent else Palette.TextSecondary) {
                    pickDateTime(c) { pendingAt = it }
                }
                SmallButton(AppIcons.Add, stringResource(R.string.tasks_add), Palette.Accent) {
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
                    Text(dayTime(c, pendingAt), color = Palette.Text, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = Space.x1))
                    Icon(AppIcons.Close, contentDescription = stringResource(R.string.tasks_remove_time), tint = Palette.TextSecondary, modifier = Modifier.size(14.dp))
                }
            }
        }
        if (tasks.isEmpty()) Hint(stringResource(R.string.tasks_empty))

        val order = tasks.withIndex().sortedWith(compareBy({ it.value.done }, { if (it.value.at > 0) it.value.at else Long.MAX_VALUE }))
        order.forEach { (i, e) ->
            val overdue = e.at > 0 && !e.done && e.at < System.currentTimeMillis()
            Card {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = e.done,
                        onCheckedChange = {
                            if (!e.done) {
                                Offline.dropReminder(c, e)
                                tasks[i] = e.copy(done = true, at = 0, rid = 0)
                            } else tasks[i] = e.copy(done = false)
                            save()
                        },
                        colors = CheckboxDefaults.colors(checkedColor = Palette.Success, uncheckedColor = Palette.TextSecondary)
                    )
                    Column(modifier = Modifier.weight(1f).padding(end = Space.x1)) {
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
                                if (overdue) stringResource(R.string.tasks_was, dayTime(c, e.at)) else dayTime(c, e.at),
                                color = if (overdue) Palette.Danger else Palette.TextSecondary,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(start = 4.dp)
                            )
                        }
                    }
                    if (!e.done) SmallButton(
                        AppIcons.Alarm,
                        stringResource(if (e.at > 0) R.string.tasks_change_reminder else R.string.tasks_add_reminder),
                        if (e.at > 0) Palette.Accent else Palette.TextSecondary
                    ) { pickDateTime(c) { attach(i, it) } }
                    if (!e.done && e.at > 0) SmallButton(AppIcons.Close, stringResource(R.string.tasks_remove_reminder)) {
                        Offline.dropReminder(c, e)
                        tasks[i] = e.copy(at = 0, rid = 0)
                        save()
                    }
                    SmallButton(AppIcons.Delete, stringResource(R.string.tasks_delete), Palette.Danger) {
                        Offline.dropReminder(c, e)
                        tasks.removeAt(i)
                        save()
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
    fun save() {
        OfflineStore.saveExpenses(c, book)
        tick++
    }
    var monthOffset by remember { mutableStateOf(0) }
    var dialog by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf<Expense?>(null) }
    var deleted by remember { mutableStateOf<Expense?>(null) }

    val monthStart = monthStart(monthOffset)
    val monthEnd = monthEnd(monthOffset)
    val currentMonth = monthOffset == 0
    // The month is the only period. Entries are counted on the day he records them.
    val report = book.report(monthStart, monthEnd)
    val received = book.income(monthStart, monthEnd)

    val monthTotal = report.total
    val monthIncome = received
    val todayStart = Nlu2.periodStart("today", Calendar.getInstance())
    val todaySpent = book.report(todayStart, todayStart + 24L * 60 * 60 * 1000).total
    val left = if (book.hasBudget()) book.balance() else monthIncome - monthTotal
    val daysLeft = daysLeftInMonth()

    // The categories he uses most, offered as one-tap choices when adding a new expense.
    val common = book.items.filter { !it.income }
        .groupBy { CommandParser.normalize(it.category) }
        .entries.sortedByDescending { it.value.size }.take(4)
        .map { it.value.first().category }

    PanelScaffold(stringResource(R.string.budget_title), { chat.closePanel() }, host) {
        Card {
            Text(stringResource(R.string.budget_balance), color = Palette.TextSecondary, style = MaterialTheme.typography.labelMedium)
            Text(
                if (book.hasBudget()) money(book.balance()) + " EGP" else stringResource(R.string.budget_not_set),
                color = if (book.hasBudget() && book.balance() < 0) Palette.Danger else Palette.TextStrong,
                style = MaterialTheme.typography.headlineMedium
            )
            Text(
                stringResource(if (book.hasBudget()) R.string.budget_help_set else R.string.budget_help_unset),
                color = Palette.TextSecondary, style = MaterialTheme.typography.bodySmall
            )
            if (currentMonth && todaySpent > 0) {
                Text(
                    stringResource(R.string.budget_today_spent, money(todaySpent)),
                    color = Palette.TextSecondary, style = MaterialTheme.typography.bodySmall
                )
            }
            Row(modifier = Modifier.padding(top = Space.x1), horizontalArrangement = Arrangement.spacedBy(Space.x1)) {
                Chip(stringResource(R.string.budget_income_add), Palette.Success) { dialog = "income" }
                Chip(stringResource(R.string.budget_expense_add), Palette.Danger) { dialog = "expense" }
                Chip(stringResource(R.string.budget_i_have), Palette.Accent) { dialog = "balance" }
            }
        }

        if (book.hasBudget() || book.items.isNotEmpty()) {
            Card {
                Text(stringResource(R.string.budget_left), color = Palette.TextSecondary, style = MaterialTheme.typography.labelMedium)
                Text(
                    if (left > 0) money(left) + " EGP" else stringResource(R.string.budget_left_none),
                    color = if (left > 0) Palette.TextStrong else Palette.Danger,
                    style = MaterialTheme.typography.headlineSmall
                )
                if (left > 0 && daysLeft > 0) {
                    Text(
                        stringResource(R.string.budget_left_per_day, money(left / daysLeft), daysLeft),
                        color = Palette.TextSecondary, style = MaterialTheme.typography.bodySmall
                    )
                    Spacer(Modifier.height(Space.x1))
                    val spentShare = if (monthIncome > 0) (monthTotal / monthIncome).toFloat() else if (book.hasBudget()) 0.5f else 0f
                    Bar(1f - spentShare.coerceIn(0f, 1f), if (spentShare > 0.85f) Palette.Danger else Palette.Success)
                }
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            SmallButton(AppIcons.ArrowBack, stringResource(R.string.budget_prev_month)) { monthOffset-- }
            Text(
                AppLang.dateFormat(c, "MMMM yyyy").format(Date(monthStart)),
                color = Palette.TextStrong, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f)
            )
            if (!currentMonth) SmallButton(AppIcons.ChevronRight, stringResource(R.string.budget_next_month)) { monthOffset++ }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Space.x1)) {
            Card(Modifier.weight(1f)) {
                Text(stringResource(R.string.budget_received), color = Palette.TextSecondary, style = MaterialTheme.typography.labelMedium)
                Text(money(received), color = Palette.Success, style = MaterialTheme.typography.titleLarge)
            }
            Card(Modifier.weight(1f)) {
                Text(stringResource(R.string.budget_spent), color = Palette.TextSecondary, style = MaterialTheme.typography.labelMedium)
                Text(money(report.total), color = Palette.Danger, style = MaterialTheme.typography.titleLarge)
            }
        }

        Card {
            Text(stringResource(R.string.budget_by_category), color = Palette.TextStrong, style = MaterialTheme.typography.titleMedium)
            if (report.byCategory.isEmpty()) Hint(stringResource(R.string.budget_none_spent))
            val top = report.byCategory.maxOfOrNull { it.second } ?: 1.0
            report.byCategory.forEach { (cat, amount) ->
                Column(modifier = Modifier.padding(top = Space.x1)) {
                    Row {
                        Text(cat, color = Palette.Text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        Text(
                            money(amount) + if (report.total > 0) "  " + Math.round(amount / report.total * 100) + "%" else "",
                            color = Palette.TextSecondary, style = MaterialTheme.typography.bodyMedium
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Bar((amount / top).toFloat(), Palette.Accent)
                }
            }
        }

        deleted?.let { gone ->
            Card {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.budget_deleted, money(gone.amount)),
                        color = Palette.Text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = {
                        book.restore(gone)
                        deleted = null
                        save()
                    }) { Text(stringResource(R.string.undo), color = Palette.Accent) }
                }
            }
        }

        Card {
            Text(stringResource(R.string.budget_recent), color = Palette.TextStrong, style = MaterialTheme.typography.titleMedium)
            val recent = book.items.sortedByDescending { it.at }.take(40)
            if (recent.isEmpty()) Hint(stringResource(R.string.budget_no_entries))
            var lastDay = ""
            recent.forEach { e ->
                val day = AppLang.dateFormat(c, "yyyyMMdd").format(Date(e.at))
                if (day != lastDay) {
                    lastDay = day
                    val dayTotal = book.items.filter { !it.income && AppLang.dateFormat(c, "yyyyMMdd").format(Date(it.at)) == day }.sumOf { it.amount }
                    Row(modifier = Modifier.fillMaxWidth().padding(top = Space.x2), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            dayHeading(c, e.at),
                            color = Palette.TextStrong, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f)
                        )
                        if (dayTotal > 0) Text(stringResource(R.string.budget_today_total, money(dayTotal)), color = Palette.TextSecondary, style = MaterialTheme.typography.labelMedium)
                    }
                }
                Row(modifier = Modifier.fillMaxWidth().padding(top = Space.half), verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f).clickable { editing = e }) {
                        Text(
                            (e.category + if (e.note.isNotBlank()) " " + e.note else "").trim(),
                            color = Palette.Text, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            AppLang.dateFormat(c, "h:mm a").format(Date(e.at)),
                            color = Palette.TextSecondary, style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Text(
                        (if (e.income) "+" else "-") + money(e.amount),
                        color = if (e.income) Palette.Success else Palette.Danger,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    SmallButton(AppIcons.Delete, stringResource(R.string.budget_delete_entry)) {
                        book.remove(e.id)
                        deleted = e
                        save()
                    }
                }
            }
        }
        Text(stringResource(R.string.budget_local_note), color = Palette.TextSecondary, style = MaterialTheme.typography.bodySmall)
    }

    when (dialog) {
        "balance" -> BalanceDialog(
            onDismiss = { dialog = null },
            onSave = { v ->
                book.setBalance(v)
                dialog = null
                save()
            }
        )
        "income", "expense" -> EntryDialog(
            title = stringResource(if (dialog == "income") R.string.budget_dialog_income else R.string.budget_dialog_expense),
            income = dialog == "income",
            initial = null,
            common = if (dialog == "expense") common else emptyList(),
            onDismiss = { dialog = null },
            onSave = { amount, category, note ->
                if (dialog == "income") book.addIncome(amount, category, System.currentTimeMillis())
                else book.add(amount, category, note, System.currentTimeMillis())
                dialog = null
                save()
            }
        )
    }

    editing?.let { e ->
        EntryDialog(
            title = stringResource(R.string.budget_edit_title),
            income = e.income,
            initial = e,
            common = if (e.income) emptyList() else common,
            onDismiss = { editing = null },
            onSave = { amount, category, note ->
                book.update(e.id, amount, category, note, e.at)
                editing = null
                save()
            }
        )
    }
}

@Composable
private fun BalanceDialog(onDismiss: () -> Unit, onSave: (Double) -> Unit) {
    var amount by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Palette.Surface,
        shape = RoundedCornerShape(24.dp),
        title = { Text(stringResource(R.string.budget_dialog_balance), color = Palette.Text, style = MaterialTheme.typography.titleMedium) },
        text = { Field(amount, { amount = it }, stringResource(R.string.budget_amount), Modifier.fillMaxWidth(), number = true) },
        confirmButton = {
            TextButton(onClick = { parseAmount(amount)?.let(onSave) }) {
                Text(stringResource(R.string.budget_save), color = Palette.Accent)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.event_cancel), color = Palette.TextSecondary) } }
    )
}

private fun parseAmount(raw: String): Double? {
    val v = raw.trim().replace(',', '.').toDoubleOrNull() ?: return null
    return if (v < 0) null else v
}

@Composable
private fun dayHeading(c: android.content.Context, at: Long): String {
    val day = AppLang.dateFormat(c, "yyyyMMdd").format(Date(at))
    val today = AppLang.dateFormat(c, "yyyyMMdd").format(Date())
    val yesterday = AppLang.dateFormat(c, "yyyyMMdd").format(Date(System.currentTimeMillis() - 86_400_000L))
    return when (day) {
        today -> stringResource(R.string.budget_today)
        yesterday -> stringResource(R.string.budget_yesterday)
        else -> AppLang.dateFormat(c, "EEE d MMM").format(Date(at))
    }
}

@Composable
private fun EntryDialog(
    title: String,
    income: Boolean,
    initial: Expense?,
    common: List<String>,
    onDismiss: () -> Unit,
    onSave: (Double, String, String) -> Unit
) {
    var amount by remember(initial) { mutableStateOf(initial?.let { money(it.amount) } ?: "") }
    var category by remember(initial) { mutableStateOf(initial?.category ?: "") }
    var note by remember(initial) { mutableStateOf(initial?.note ?: "") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Palette.Surface,
        shape = RoundedCornerShape(24.dp),
        title = { Text(title, color = Palette.Text, style = MaterialTheme.typography.titleMedium) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Space.x1)) {
                Field(amount, { amount = it }, stringResource(R.string.budget_amount), Modifier.fillMaxWidth(), number = true)
                Field(
                    category, { category = it },
                    stringResource(if (income) R.string.budget_from_hint else R.string.budget_category_hint),
                    Modifier.fillMaxWidth()
                )
                if (!income) Field(note, { note = it }, stringResource(R.string.budget_note_hint), Modifier.fillMaxWidth())
                if (common.isNotEmpty()) {
                    Text(stringResource(R.string.budget_common), color = Palette.TextSecondary, style = MaterialTheme.typography.labelMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(Space.half)) {
                        common.take(3).forEach { cat -> Chip(cat, Palette.Accent) { category = cat } }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val v = parseAmount(amount) ?: return@TextButton
                if (v <= 0 && !income) return@TextButton
                onSave(v, category.trim(), note.trim())
            }) { Text(stringResource(R.string.budget_save), color = Palette.Accent) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.event_cancel), color = Palette.TextSecondary) } }
    )
}

private fun monthStart(offset: Int): Long = (Calendar.getInstance().apply {
    set(Calendar.DAY_OF_MONTH, 1); set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    add(Calendar.MONTH, offset)
}).timeInMillis

private fun monthEnd(offset: Int): Long = (Calendar.getInstance().apply {
    set(Calendar.DAY_OF_MONTH, 1); set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    add(Calendar.MONTH, offset + 1)
}).timeInMillis

/** Days left in this month, counting today. */
private fun daysLeftInMonth(): Int {
    val now = Calendar.getInstance()
    val last = (now.clone() as Calendar).apply { set(Calendar.DAY_OF_MONTH, getActualMaximum(Calendar.DAY_OF_MONTH)) }
    return last.get(Calendar.DAY_OF_MONTH) - now.get(Calendar.DAY_OF_MONTH) + 1
}

/**
 * The account and sync block on the Settings screen. Everything here is optional: the app
 * works signed out, and signing in only adds syncing to his own Supabase project.
 */
@Composable
internal fun AccountSection(chat: ChatViewModel) {
    val c = LocalContext.current
    LaunchedEffect(Unit) { chat.refreshCloudNow() }
    Column(Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.settings_account_title), color = Palette.TextStrong, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(Space.half))
        Text(stringResource(R.string.account_help), color = Palette.TextSecondary, style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(Space.x1))

        if (!chat.cloudConfigured) {
            var url by remember { mutableStateOf("") }
            var key by remember { mutableStateOf("") }
            val saved = stringResource(R.string.account_project_saved)
            Field(url, { url = it }, stringResource(R.string.account_url), Modifier.fillMaxWidth())
            Spacer(Modifier.height(Space.x1))
            Field(key, { key = it }, stringResource(R.string.account_key), Modifier.fillMaxWidth())
            Spacer(Modifier.height(Space.x1))
            Chip(stringResource(R.string.account_save), Palette.Accent) {
                val err = chat.saveCloudProject(url, key)
                chat.snack(err ?: saved, if (err == null) SnackKind.Success else SnackKind.Error)
            }
        } else if (chat.cloudEmail.isEmpty()) {
            var email by remember { mutableStateOf("") }
            var password by remember { mutableStateOf("") }
            Field(email, { email = it }, stringResource(R.string.account_email), Modifier.fillMaxWidth())
            Spacer(Modifier.height(Space.x1))
            Field(password, { password = it }, stringResource(R.string.account_password), Modifier.fillMaxWidth(), password = true)
            Spacer(Modifier.height(Space.x1))
            Row(horizontalArrangement = Arrangement.spacedBy(Space.x1)) {
                Chip(stringResource(R.string.account_sign_in), Palette.Accent) { chat.signInCloud(email, password) }
                Chip(stringResource(R.string.account_sign_up), Palette.Text) { chat.signUpCloud(email, password) }
            }
        } else {
            Text(stringResource(R.string.account_signed_in_as, chat.cloudEmail), color = Palette.Text, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(Space.x1))
            Row(horizontalArrangement = Arrangement.spacedBy(Space.x1)) {
                Chip(
                    if (chat.cloudBusy) stringResource(R.string.account_syncing) else stringResource(R.string.account_sync_now),
                    Palette.Accent
                ) { chat.syncCloud(manual = true) }
                Chip(stringResource(R.string.account_sign_out), Palette.TextSecondary) { chat.signOutCloud() }
            }
            Spacer(Modifier.height(Space.x1))
            Text(
                if (chat.cloudLastSync > 0)
                    stringResource(R.string.account_last_sync, AppLang.dateFormat(c, "d MMM, h:mm a").format(Date(chat.cloudLastSync)))
                else stringResource(R.string.account_never_synced),
                color = Palette.TextSecondary, style = MaterialTheme.typography.bodySmall
            )
            if (chat.localOnlyTasks > 0) {
                Spacer(Modifier.height(Space.x1))
                Text(
                    stringResource(R.string.account_local_only, chat.localOnlyTasks),
                    color = Palette.Text, style = MaterialTheme.typography.bodyMedium
                )
                Spacer(Modifier.height(Space.half))
                Chip(stringResource(R.string.account_import), Palette.Accent) { chat.importLocalTasks() }
            }
        }
    }
}
