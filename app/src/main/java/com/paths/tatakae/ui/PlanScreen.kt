package com.paths.tatakae.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.paths.tatakae.MainActivity
import com.paths.tatakae.data.*
import com.paths.tatakae.service.Alarms
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

private val monthYear = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH)
private val longDay = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.ENGLISH)
private val shortDay = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)
private val Gutter = 48.dp

private fun localTime(ms: Long): LocalDateTime = LocalDateTime.ofInstant(Instant.ofEpochMilli(ms), ZoneId.systemDefault())

private val LocalDateTime.minuteOfDay get() = hour * 60 + minute

private fun dayName(date: LocalDate, today: LocalDate, format: DateTimeFormatter = shortDay) = when (date) {
    today -> "Today"
    today.plusDays(1) -> "Tomorrow"
    today.minusDays(1) -> "Yesterday"
    else -> date.format(format)
}

private fun sourceTag(source: String) = when (source) {
    "claude" -> "From Claude"
    "eren" -> "From Eren"
    else -> null
}

private fun canNotify(context: Context) = Build.VERSION.SDK_INT < 33 ||
    context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

@Composable
fun PlanScreen(state: AppState, now: Long) {
    val context = LocalContext.current
    val today = state.date
    // Null follows today, so the screen moves on by itself at midnight.
    var picked by rememberSaveable { mutableStateOf<String?>(null) }
    val day = picked?.let(LocalDate::parse) ?: today
    var openGoal by remember { mutableStateOf<String?>(null) }
    var editTask by remember { mutableStateOf<Task?>(null) }
    var editGoal by remember { mutableStateOf<Goal?>(null) }

    fun pick(date: LocalDate) { picked = date.toString().takeIf { date != today } }
    fun newTask(goalId: String? = null) {
        editTask = Task(UUID.randomUUID().toString(), "", maxOf(day, today).toString(), goalId)
    }

    Page("Plan", action = {
        IconAction(Glyphs.Plus, "Add task", Modifier.border(1.dp, Ink.Hairline, Corner)) { newTask() }
    }) {
        WeekStrip(state, day, ::pick)
        if (!state.focus.idle) FocusBanner(state.focus, now) {
            context.startActivity(MainActivity.intent(context, MainActivity.TAB_FOCUS))
        }
        DayPlan(state, day, localTime(now).minuteOfDay) { editTask = it }
        Goals(state, onAdd = { editGoal = Goal(UUID.randomUUID().toString(), "") }) { openGoal = it }
        state.syncedAt?.let { at ->
            val time = localTime(at)
            Text("Last sync: ${dayName(time.toLocalDate(), today)}, ${timeOfDay(time.minuteOfDay)}", color = Ink.Ash, style = Type.small)
        }
    }

    // Order matters: an editor opened from the goal sheet has to sit above it.
    state.goals.firstOrNull { it.id == openGoal }?.let { goal ->
        GoalSheet(state, goal, onTask = { editTask = it }, onAdd = { newTask(goal.id) }, onEdit = { editGoal = goal }) { openGoal = null }
    }
    editTask?.let { t -> key(t.id) { TaskEditor(state, t, isNew = state.tasks.none { it.id == t.id }) { editTask = null } } }
    editGoal?.let { g -> key(g.id) { GoalEditor(g, isNew = state.goals.none { it.id == g.id }) { editGoal = null } } }
}

@Composable
private fun WeekStrip(state: AppState, selected: LocalDate, onPick: (LocalDate) -> Unit) = Column {
    val today = state.date
    Row(verticalAlignment = Alignment.CenterVertically) {
        Micro(selected.format(monthYear), Modifier.weight(1f))
        if (selected != today) Box(
            Modifier.heightIn(min = 48.dp).clip(Corner).clickable(role = Role.Button) { onPick(today) }.padding(horizontal = 12.dp),
            Alignment.Center,
        ) { Micro("Today", color = Ink.Gold) }
        IconAction(Glyphs.Back, "Previous week") { onPick(selected.minusWeeks(1)) }
        IconAction(Glyphs.Arrow, "Next week", Modifier.offset(x = 12.dp)) { onPick(selected.plusWeeks(1)) }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        PlanLogic.week(selected).forEach { date ->
            val tasks = PlanLogic.tasksOn(state, date)
            val open = tasks.count { !it.done }
            val on = date == selected
            val ink = if (date == today) Ink.Gold else if (on) Ink.Bone else Ink.Ash
            val label = buildString {
                append(date.format(longDay))
                if (date == today) append(", today")
                append(if (tasks.isEmpty()) ", no tasks" else ", $open of ${tasks.size} tasks open")
            }
            Column(
                Modifier.weight(1f).clip(Corner).background(if (on) Ink.Charcoal else Color.Transparent)
                    .border(1.dp, if (!on) Color.Transparent else if (date == today) Ink.Gold else Ink.Ash, Corner)
                    .selectable(on, role = Role.Tab) { onPick(date) }
                    .semantics { contentDescription = label }
                    .padding(vertical = 10.dp),
                Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally,
            ) {
                Micro(dayLetter(date.dayOfWeek.value), Modifier.clearAndSetSemantics { }, color = ink)
                Text("${date.dayOfMonth}", Modifier.clearAndSetSemantics { }, ink, style = Type.body.copy(fontFeatureSettings = "tnum"), maxLines = 1)
                Box(
                    Modifier.size(width = 14.dp, height = 2.dp)
                        .background(if (tasks.isEmpty()) Color.Transparent else if (open > 0) Ink.Gold else Ink.EmeraldText)
                )
            }
        }
    }
}

@Composable
private fun FocusBanner(focus: FocusTimer, now: Long, onOpen: () -> Unit) = Panel(onClick = onOpen) {
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Glyph(Glyphs.Focus, Ink.Gold)
        Column(Modifier.weight(1f)) {
            Micro(if (focus.running) "Focus running" else "Focus paused")
            Text(clock(focus.left(now)), style = Type.title.copy(fontFeatureSettings = "tnum"))
        }
        Glyph(Glyphs.Arrow, Ink.Ash, label = "Open focus timer")
    }
}

@Composable
private fun DayPlan(state: AppState, day: LocalDate, minute: Int, onEdit: (Task) -> Unit) {
    val today = state.date
    val isToday = day == today
    val tasks = PlanLogic.tasksOn(state, day)
    val (timed, loose) = tasks.partition { it.start != null }

    Text(dayName(day, today, longDay), Modifier.padding(top = 6.dp), style = Type.title)
    if (tasks.isEmpty()) {
        Panel {
            Text(if (day < today) "Nothing was planned" else "Nothing planned")
            if (day >= today) Text("Add a task with the plus button.", color = Ink.Ash, style = Type.small)
        }
        return
    }
    Panel {
        Row {
            Figure("Planned", span(PlanLogic.planned(tasks)), Modifier.weight(1f))
            Figure("Left", span(PlanLogic.left(tasks)), Modifier.weight(1f))
            Figure("Done", "${tasks.count { it.done }}/${tasks.size}", Modifier.weight(.8f))
        }
    }
    if (timed.isNotEmpty()) Column {
        val line = if (isToday) PlanLogic.nowIndex(timed, minute) else -1
        timed.forEachIndexed { i, task ->
            if (i == line) NowLine(minute)
            key(task.id) {
                val clashes = PlanLogic.clashes(task, timed)
                val start = task.start ?: 0
                Row(
                    Modifier.height(IntrinsicSize.Min).drawBehind {
                        val x = Gutter.toPx()
                        val wide = clashes.isNotEmpty()
                        drawLine(if (wide) Ink.Gold else Ink.Hairline, Offset(x, 0f), Offset(x, size.height), (if (wide) 2.dp else 1.dp).toPx())
                    }
                ) {
                    Text(
                        timeOfDay(start), Modifier.width(Gutter).padding(top = 18.dp),
                        if (task.done) Ink.Ash else Ink.Bone, style = Type.small, maxLines = 1, softWrap = false,
                    )
                    TaskRow(
                        state, task, Modifier.padding(start = 10.dp, top = 4.dp, bottom = 4.dp), focus = isToday,
                        detail = "Until ${timeOfDay((start + task.minutes) % 1440)}",
                        clash = clashes.firstOrNull()?.let { "Overlaps ${it.title}" + if (clashes.size > 1) " and ${clashes.size - 1} more" else "" },
                        onEdit = { onEdit(task) },
                    )
                }
            }
        }
        if (line == timed.size) NowLine(minute)
    }
    if (loose.isNotEmpty()) {
        Micro("Any time", Modifier.padding(top = 4.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            loose.forEach { key(it.id) { TaskRow(state, it, focus = isToday) { onEdit(it) } } }
        }
    }
}

@Composable
private fun Figure(label: String, value: String, modifier: Modifier) = Column(modifier) {
    Micro(label)
    Text(value, style = Type.title.copy(fontFeatureSettings = "tnum"), maxLines = 1)
}

@Composable
private fun NowLine(minute: Int) = Row(
    Modifier.fillMaxWidth().padding(vertical = 4.dp).semantics(mergeDescendants = true) { contentDescription = "Now" },
    verticalAlignment = Alignment.CenterVertically,
) {
    Text(timeOfDay(minute), Modifier.width(Gutter), Ink.Gold, style = Type.small, maxLines = 1, softWrap = false)
    Box(Modifier.size(width = 1.dp, height = 9.dp).background(Ink.Gold))
    Box(Modifier.weight(1f).height(1.dp).background(Ink.Gold))
}

@Composable
private fun Check(done: Boolean, label: String, onToggle: () -> Unit) {
    val haptics = LocalHapticFeedback.current
    val fill by animateColorAsState(if (done) Ink.Emerald else Ink.Obsidian, label = "check")
    val box = RoundedCornerShape(7.dp)
    Box(
        Modifier.size(48.dp).clip(Corner).toggleable(done, role = Role.Checkbox) {
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onToggle()
        }.semantics { contentDescription = label },
        Alignment.Center,
    ) {
        Box(Modifier.size(26.dp).clip(box).background(fill).border(1.dp, if (done) Ink.EmeraldText else Ink.Ash.copy(alpha = .6f), box), Alignment.Center) {
            if (done) Glyph(Glyphs.Check, Ink.Bone, size = 18.dp)
        }
    }
}

@Composable
private fun TaskRow(
    state: AppState,
    task: Task,
    modifier: Modifier = Modifier,
    focus: Boolean = false,
    detail: String? = null,
    clash: String? = null,
    showGoal: Boolean = true,
    onEdit: () -> Unit,
) = Row(
    modifier.fillMaxWidth().clip(Corner).background(Ink.Charcoal).border(1.dp, if (task.done) Ink.Emerald else Ink.Hairline, Corner)
        .clickable(onClickLabel = "Edit", onClick = onEdit).padding(horizontal = 4.dp).heightIn(min = 60.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Check(task.done, task.title) { Store.update { Rules.toggleTask(it, task.id, System.currentTimeMillis()) } }
    Column(Modifier.weight(1f).padding(start = 4.dp, top = 10.dp, bottom = 10.dp, end = 4.dp)) {
        Text(
            task.title, color = if (task.done) Ink.Ash else Ink.Bone, maxLines = 3, overflow = TextOverflow.Ellipsis,
            textDecoration = if (task.done) TextDecoration.LineThrough else null,
        )
        Text(listOfNotNull(detail, span(task.minutes.toLong())).joinToString("  ·  "), color = Ink.Ash, style = Type.small)
        if (showGoal) state.goals.firstOrNull { it.id == task.goalId }?.let {
            Text(it.title, color = Ink.Ash, style = Type.small, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (clash != null) Text(clash, color = Ink.Gold, style = Type.small, maxLines = 2, overflow = TextOverflow.Ellipsis)
        val tags = listOfNotNull("Carried".takeIf { PlanLogic.carried(state, task) }, sourceTag(task.source))
        if (tags.isNotEmpty()) Micro(tags.joinToString("  ·  "), Modifier.padding(top = 4.dp))
    }
    if (focus && !task.done) FocusStart(state, task)
}

@Composable
private fun FocusStart(state: AppState, task: Task) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    IconAction(Glyphs.Focus, "Start ${task.minutes.coerceIn(FOCUS_RANGE)} minute focus on ${task.title}", enabled = state.focus.idle) {
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        if (!canNotify(context)) ask.launch(Manifest.permission.POST_NOTIFICATIONS)
        Store.update { PlanLogic.startFocus(it, task, System.currentTimeMillis()) }
        Alarms.scheduleFocus(context)
    }
}

@Composable
private fun Goals(state: AppState, onAdd: () -> Unit, onOpen: (String) -> Unit) {
    Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Goals", Modifier.weight(1f), style = Type.title)
        IconAction(Glyphs.Plus, "Add goal", Modifier.border(1.dp, Ink.Hairline, Corner), onClick = onAdd)
    }
    if (state.goals.isEmpty()) Panel {
        Text("No goals yet")
        Text("Add one, then attach tasks to it.", color = Ink.Ash, style = Type.small)
    }
    state.goals.forEach { goal ->
        key(goal.id) {
            Panel(onClick = { onOpen(goal.id) }) {
                sourceTag(goal.source)?.let { Micro(it, Modifier.padding(bottom = 4.dp)) }
                Text(goal.title)
                if (goal.why.isNotBlank()) Text(goal.why, color = Ink.Ash, style = Type.small, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(12.dp))
                GoalProgress(PlanLogic.goalTasks(state, goal.id))
                PlanLogic.nextStep(state, goal.id)?.let {
                    Spacer(Modifier.height(10.dp))
                    Micro("Next")
                    Text(it.title, style = Type.small, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun GoalProgress(tasks: List<Task>) {
    if (tasks.isEmpty()) return Text("No tasks yet", color = Ink.Ash, style = Type.small)
    val done = tasks.count { it.done }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f).height(3.dp).background(Ink.Hairline)) {
            Box(Modifier.fillMaxWidth(done / tasks.size.toFloat()).fillMaxHeight().background(Ink.EmeraldText))
        }
        Text("$done/${tasks.size}", color = Ink.Ash, style = Type.small)
    }
}

@Composable
private fun GoalSheet(state: AppState, goal: Goal, onTask: (Task) -> Unit, onAdd: () -> Unit, onEdit: () -> Unit, onClose: () -> Unit) =
    Sheet(goal.title, onClose) {
        val tasks = PlanLogic.goalTasks(state, goal.id)
        sourceTag(goal.source)?.let { Micro(it) }
        if (goal.why.isNotBlank()) Text(goal.why, color = Ink.Ash)
        GoalProgress(tasks)
        if (tasks.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            tasks.forEach { t ->
                key(t.id) {
                    val at = dayName(LocalDate.parse(t.day), state.date) + (t.start?.let { " ${timeOfDay(it)}" } ?: "")
                    TaskRow(state, t, detail = at, showGoal = false) { onTask(t) }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Action("Edit goal", Modifier.weight(1f), Tone.Line, onClick = onEdit)
            Action("Add task", Modifier.weight(1f), onClick = onAdd)
        }
    }

@Composable
private fun TaskEditor(state: AppState, original: Task, isNew: Boolean, onClose: () -> Unit) {
    val context = LocalContext.current
    val today = state.date
    var task by remember { mutableStateOf(original) }
    var allowed by remember { mutableStateOf(canNotify(context)) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it }
    val day = LocalDate.parse(task.day)
    val earliest = minOf(today, LocalDate.parse(original.day))
    fun move(to: LocalDate) { task = task.copy(day = maxOf(to, earliest).toString()) }

    Sheet(if (isNew) "New task" else "Edit task", onClose) {
        Field(task.title, "What needs doing") { task = task.copy(title = it.take(120)) }

        Micro("Day")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Choice("Today", day == today, Modifier.weight(1f)) { move(today) }
            Choice("Tomorrow", day == today.plusDays(1), Modifier.weight(1f)) { move(today.plusDays(1)) }
        }
        Stepper(day.format(shortDay), "day") { move(day.plusDays(it.toLong())) }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Start time", Modifier.weight(1f))
            Toggle(task.start != null, "Start time") { on ->
                task = if (on) task.copy(start = PlanLogic.suggestedStart(day, LocalDateTime.now())) else task.copy(start = null, remind = false)
            }
        }
        task.start?.let { start ->
            TimePick(start, "Starts at") { task = task.copy(start = it) }
            PlanLogic.clashes(task, PlanLogic.tasksOn(state, day)).firstOrNull()?.let {
                Text("Overlaps ${it.title} at ${timeOfDay(it.start ?: 0)}.", color = Ink.Gold, style = Type.small)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Remind me at the start", Modifier.weight(1f))
                Toggle(task.remind, "Remind me at the start") { on ->
                    task = task.copy(remind = on)
                    if (on && !allowed && Build.VERSION.SDK_INT >= 33) ask.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
            if (task.remind && !allowed) {
                Text("Notifications are off for this app, so the reminder will not show.", color = Ink.CrimsonText, style = Type.small)
            } else if (task.remind && !task.done && PlanLogic.reminderAt(task, LocalDateTime.now()) == null) {
                Text("That time has passed, so no reminder will show.", color = Ink.Ash, style = Type.small)
            }
        }

        Micro("Duration")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(15, 30, 60, 90).forEach { m -> Choice("$m", task.minutes == m, Modifier.weight(1f)) { task = task.copy(minutes = m) } }
        }
        Stepper("${task.minutes} min", "duration") { task = task.copy(minutes = PlanLogic.stepMinutes(task.minutes, it)) }

        if (state.goals.isNotEmpty()) {
            Micro("Goal")
            GoalPick(state.goals, task.goalId) { task = task.copy(goalId = it) }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (!isNew) Action("Delete", Modifier.weight(1f), Tone.Danger) {
                Store.update { Rules.deleteTask(it, task.id) }
                onClose()
            }
            Action("Save", Modifier.weight(1f), enabled = task.title.isNotBlank()) {
                val saved = task.copy(title = task.title.trim())
                Store.update { PlanLogic.saveEdit(it, saved) }
                onClose()
            }
        }
    }
}

/** Collapsed to the current goal. Goal titles are too long for a row of choices. */
@Composable
private fun GoalPick(goals: List<Goal>, selected: String?, onPick: (String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val options = listOf<Pair<String?, String>>(null to "No goal") + goals.map { it.id to it.title }
    val current = options.firstOrNull { it.first == selected } ?: options.first()
    Column(Modifier.fillMaxWidth().clip(Corner).border(1.dp, Ink.Hairline, Corner)) {
        (if (open) options else listOf(current)).forEach { option ->
            val on = option == current
            Row(
                Modifier.fillMaxWidth().heightIn(min = 50.dp)
                    .clickable(onClickLabel = if (open) "Choose" else "Change goal", role = if (open) Role.RadioButton else Role.Button) {
                        if (open) onPick(option.first)
                        open = !open
                    }
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
            ) {
                Text(option.second, Modifier.weight(1f), if (on) Ink.Bone else Ink.Ash, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (!open) Micro("Change") else if (on) Glyph(Glyphs.Check, Ink.Gold, size = 18.dp, label = "Selected")
            }
        }
    }
}

@Composable
private fun GoalEditor(original: Goal, isNew: Boolean, onClose: () -> Unit) {
    var goal by remember { mutableStateOf(original) }
    Sheet(if (isNew) "New goal" else "Edit goal", onClose) {
        Field(goal.title, "Goal") { goal = goal.copy(title = it.take(80)) }
        Field(goal.why, "Why it matters") { goal = goal.copy(why = it.take(200)) }
        if (!isNew) Text("Deleting a goal keeps its tasks.", color = Ink.Ash, style = Type.small)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (!isNew) Action("Delete", Modifier.weight(1f), Tone.Danger) {
                Store.update { Rules.deleteGoal(it, goal.id) }
                onClose()
            }
            Action("Save", Modifier.weight(1f), enabled = goal.title.isNotBlank()) {
                val saved = goal.copy(title = goal.title.trim(), why = goal.why.trim())
                Store.update { Rules.saveGoal(it, saved) }
                onClose()
            }
        }
    }
}
