package com.paths.tatakae.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.paths.tatakae.data.*
import com.paths.tatakae.service.Alarms
import java.util.UUID

@Composable
fun HabitsScreen(state: AppState) {
    var editing by remember { mutableStateOf<Habit?>(null) }
    Page("Habits", action = {
        if (state.strict) Glyph(Glyphs.Lock, Ink.CrimsonText, label = "Locked by Strict Mode")
        else IconAction(Glyphs.Plus, "Add habit", Modifier.border(1.dp, Ink.Hairline, Corner)) {
            editing = Habit(UUID.randomUUID().toString(), "")
        }
    }) {
        Summary(state)
        if (state.strict) Text("Strict Mode is on. Habits can be checked off but not changed.", color = Ink.CrimsonText, style = Type.small)
        val (due, rest) = state.habits.partition { it in state.dueToday }
        due.forEach { HabitRow(it, it.id in state.doneIds, state.strict) { editing = it } }
        if (state.habits.isEmpty()) Text("No habits yet. Add one to earn a session.", color = Ink.Ash)
        if (rest.isNotEmpty()) {
            Micro("Not due today", Modifier.padding(top = 10.dp))
            rest.forEach { HabitRow(it, it.id in state.doneIds, state.strict) { editing = it } }
        }
    }
    editing?.let { HabitEditor(it, isNew = state.habits.none { h -> h.id == it.id }) { editing = null } }
}

@Composable
private fun Summary(state: AppState) = Panel {
    Row(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
        Ring(state.progress, Ink.EmeraldText, Modifier.size(92.dp), 6.dp) {
            Text("${(state.progress * 100).toInt()}%", style = Type.title.copy(fontFeatureSettings = "tnum"))
        }
        Column(Modifier.weight(1f)) {
            Micro("Daily streak")
            Text("${state.streak}", color = Ink.Gold, style = Type.number)
            Text(if (state.streak == 1) "day" else "days", color = Ink.Ash, style = Type.small)
        }
    }
    Spacer(Modifier.height(18.dp))
    Micro("Last 7 days")
    Spacer(Modifier.height(8.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (back in 6L downTo 0L) {
            val day = state.date.minusDays(back)
            val ratio = state.ratio(day)
            val color by animateColorAsState(if (ratio == 0f) Ink.Hairline else lerp(Ink.Emerald, Ink.EmeraldText, ratio), label = "heat")
            Column(
                Modifier.weight(1f).semantics(mergeDescendants = true) { contentDescription = "$day, ${(ratio * 100).toInt()} percent" },
                Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally,
            ) {
                Box(Modifier.fillMaxWidth().height(26.dp).clip(RoundedCornerShape(4.dp)).background(color))
                Micro(dayLetter(day.dayOfWeek.value), color = if (back == 0L) Ink.Gold else Ink.Ash)
            }
        }
    }
}

@Composable
private fun HabitRow(habit: Habit, done: Boolean, strict: Boolean, onEdit: () -> Unit) {
    val haptics = LocalHapticFeedback.current
    Row(
        Modifier.fillMaxWidth().clip(Corner).background(Ink.Charcoal)
            .border(1.dp, if (done) Ink.Emerald else Ink.Hairline, Corner)
            .toggleable(done, role = Role.Checkbox) {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                Store.update { s -> Rules.toggleHabit(s, habit.id) }
            }
            .padding(start = 16.dp, end = 6.dp).heightIn(min = 72.dp),
        Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
    ) {
        val fill by animateColorAsState(if (done) Ink.Emerald else Ink.Obsidian, label = "check")
        val box = RoundedCornerShape(7.dp)
        Box(Modifier.size(26.dp).clip(box).background(fill).border(1.dp, if (done) Ink.EmeraldText else Ink.Ash.copy(alpha = .6f), box), Alignment.Center) {
            if (done) Glyph(Glyphs.Check, Ink.Bone, size = 18.dp)
        }
        Column(Modifier.weight(1f).padding(vertical = 12.dp)) {
            Text(habit.title, color = if (done) Ink.Ash else Ink.Bone)
            Text(
                daysLabel(habit.days) + (habit.reminder?.let { "  ·  ${timeOfDay(it)}" } ?: ""),
                color = Ink.Ash, style = Type.small,
            )
        }
        Glyph(Glyphs.forHabit(habit.icon), if (done) Ink.EmeraldText else Ink.Gold)
        if (strict) Spacer(Modifier.width(2.dp)) else IconAction(Glyphs.Edit, "Edit ${habit.title}", onClick = onEdit)
    }
}

@Composable
private fun HabitEditor(original: Habit, isNew: Boolean, onClose: () -> Unit) {
    val context = LocalContext.current
    var habit by remember { mutableStateOf(original) }
    var denied by remember { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { denied = !it }
    Sheet(if (isNew) "New habit" else "Edit habit", onClose) {
        Field(habit.title, "Name") { habit = habit.copy(title = it.take(60)) }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) {
            Glyphs.habit.forEach { (key, icon) ->
                val on = key == habit.icon
                IconActionCell(icon, key, on, Modifier.weight(1f)) { habit = habit.copy(icon = key) }
            }
        }
        Micro("Repeat on")
        DayPicker(habit.days) { habit = habit.copy(days = it) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Reminder", Modifier.weight(1f))
            Toggle(habit.reminder != null, "Reminder") { on ->
                habit = habit.copy(reminder = if (on) 18 * 60 else null)
                if (on && Build.VERSION.SDK_INT >= 33) ask.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        habit.reminder?.let { r -> TimePick(r, "Remind at") { habit = habit.copy(reminder = it) } }
        if (denied && habit.reminder != null) {
            Text("Notifications are off for this app, so the reminder will not show.", color = Ink.CrimsonText, style = Type.small)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (!isNew) Action("Delete", Modifier.weight(1f), Tone.Danger) {
                if (Store.update { Rules.deleteHabit(it, habit.id) }.habits.none { it.id == habit.id }) Alarms.cancelReminder(context, habit.id)
                onClose()
            }
            Action("Save", Modifier.weight(1f), enabled = habit.title.isNotBlank()) {
                val saved = habit.copy(title = habit.title.trim())
                if (saved in Store.update { Rules.saveHabit(it, saved) }.habits) Alarms.scheduleReminder(context, saved)
                onClose()
            }
        }
    }
}
