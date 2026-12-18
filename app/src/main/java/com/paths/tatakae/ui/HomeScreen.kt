package com.paths.tatakae.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.paths.tatakae.MainActivity
import com.paths.tatakae.R
import com.paths.tatakae.eren.erenLine
import com.paths.tatakae.data.*
import com.paths.tatakae.service.TIKTOK
import java.time.format.DateTimeFormatter
import java.util.Locale

private val dateFormat = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.ENGLISH)

@Composable
fun HomeScreen(state: AppState, now: Long, onTab: (Int) -> Unit) {
    val context = LocalContext.current
    var access by remember { mutableStateOf(Triple(false, false, false)) }
    LifecycleResumeEffect(Unit) {
        access = Triple(Permissions.accessibility(context), Permissions.usage(context), Permissions.overlay(context))
        onPauseOrDispose { }
    }
    val ready = access.toList().all { it }

    val scroll = rememberScrollState()
    Column(Modifier.fillMaxSize().verticalScroll(scroll)) {
        Box(Modifier.fillMaxWidth().height(440.dp).clipToBounds()) {
            // The scene scrolls slower than the page, which gives it depth.
            Backdrop(R.drawable.paths, Modifier.fillMaxWidth().aspectRatio(.75f).graphicsLayer { translationY = scroll.value * .4f })
            Motes(Modifier.fillMaxSize())
            Emblem(Modifier.statusBarsPadding().padding(start = 12.dp, top = 8.dp).size(56.dp), strength = 1.2f, rays = false)
            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(200.dp).background(Brush.verticalGradient(listOf(Color.Transparent, Ink.Obsidian))))
            Column(Modifier.align(Alignment.BottomStart).padding(horizontal = ScreenPad).padding(bottom = 6.dp)) {
                Micro(state.date.format(dateFormat), color = Ink.Gold)
                Spacer(Modifier.height(6.dp))
                Text(if (state.paused) "Not today" else "Keep Moving Forward", style = Type.hero)
            }
        }
        Column(
            Modifier.padding(horizontal = ScreenPad).padding(top = Gap, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(Gap),
        ) {
            if (state.paused) PausedPanel()
            if (!ready && !state.paused) Diagnostics(access)
            if (!state.paused) FeedPanel(state, now, onTab)
            ErenPanel(erenLine(state, now)) { onTab(MainActivity.TAB_EREN) }
            NextPanel(state) { onTab(MainActivity.TAB_PLAN) }
            TodayPanel(state) { onTab(MainActivity.TAB_HABITS) }
            Row(horizontalArrangement = Arrangement.spacedBy(Gap)) {
                val focus = if (state.focus.idle) "Begin a block" else clock(state.focus.left(now))
                Tile("Focus", focus, Glyphs.Focus, Modifier.weight(1f)) { onTab(MainActivity.TAB_FOCUS) }
                Tile("Stats", "Review the week", Glyphs.Stats, Modifier.weight(1f)) { onTab(MainActivity.TAB_STATS) }
            }
            StrictPanel(state)
            if (ready) Diagnostics(access)
        }
    }
}

@Composable
private fun FeedPanel(state: AppState, now: Long, onTab: (Int) -> Unit) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val status = state.feedStatus(now)
    val locked = status == FeedStatus.NEEDS_HABIT || status == FeedStatus.SPENT
    Panel(border = if (locked) Ink.Crimson.copy(alpha = .7f) else Ink.Emerald) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Micro("TikTok feed", Modifier.weight(1f))
            Micro("${state.sessionsLeft}/$SESSIONS_PER_DAY sessions left")
        }
        Spacer(Modifier.height(10.dp))
        Text(
            when (status) {
                FeedStatus.ACTIVE -> clock(state.sessionLeft(now))
                FeedStatus.READY -> "Unlocked"
                else -> "Locked"
            },
            color = if (locked) Ink.CrimsonText else Ink.Bone, style = Type.number,
        )
        Text(
            when (status) {
                FeedStatus.ACTIVE -> "The feed closes when this reaches zero."
                FeedStatus.READY -> "Session ${state.sessionsUsed + 1} is earned. It runs for 30 minutes without pausing."
                FeedStatus.SPENT -> "Both sessions are spent. Resets in ${clock(untilMidnight(now))}."
                FeedStatus.NEEDS_HABIT -> (state.sessionsUsed + 1 - state.doneCount).let { n ->
                    "Complete $n ${if (n == 1) "habit" else "habits"} to unlock session ${state.sessionsUsed + 1}."
                }
            },
            color = Ink.Ash, style = Type.small,
        )
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            repeat(SESSIONS_PER_DAY) { i ->
                val color = when {
                    i < state.sessionsUsed -> if (status == FeedStatus.ACTIVE && i == state.sessionsUsed - 1) Ink.Gold else Ink.Crimson
                    i < state.doneCount -> Ink.EmeraldText
                    else -> Ink.Hairline
                }
                Box(Modifier.weight(1f).height(3.dp).background(color))
            }
        }
        val full = Modifier.fillMaxWidth()
        when (status) {
            FeedStatus.READY -> {
                Spacer(Modifier.height(16.dp))
                Action("Start 30 minutes", full) {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    Store.update { Rules.startSession(it, System.currentTimeMillis()) }
                }
            }
            FeedStatus.ACTIVE -> context.packageManager.getLaunchIntentForPackage(TIKTOK)?.let { launch ->
                Spacer(Modifier.height(16.dp))
                Action("Open TikTok", full, Tone.Line) { context.startActivity(launch) }
            }
            FeedStatus.NEEDS_HABIT -> {
                Spacer(Modifier.height(16.dp))
                Action("Go to habits", full, Tone.Line, icon = Glyphs.Arrow) { onTab(MainActivity.TAB_HABITS) }
            }
            FeedStatus.SPENT -> Unit
        }
    }
}

@Composable
private fun PausedPanel() {
    val haptics = LocalHapticFeedback.current
    Panel(border = Ink.Gold.copy(alpha = .5f)) {
        Micro("Everything is paused", color = Ink.Gold)
        Spacer(Modifier.height(8.dp))
        Text("Rest", style = Type.number)
        Text("No blocks, no reminders. Your streak is safe. Come back when you are ready.", color = Ink.Ash, style = Type.small)
        Spacer(Modifier.height(16.dp))
        Action("Resume", Modifier.fillMaxWidth(), Tone.Line) {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            Store.update(Rules::resume)
        }
    }
}

@Composable
private fun ErenPanel(line: String, onOpen: () -> Unit) = Panel(onClick = onOpen) {
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        ErenAvatar(64.dp)
        Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
            Micro("Eren", color = Ink.EmeraldText)
            Text(line)
        }
        Glyph(Glyphs.Arrow, Ink.Ash, size = 18.dp)
    }
}

@Composable
private fun NextPanel(state: AppState, onOpen: () -> Unit) {
    val haptics = LocalHapticFeedback.current
    val task = state.nextTask
    Panel(onClick = onOpen) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
                val left = state.tasksToday.count { !it.done }
                Micro(if (task == null) "Plan" else "Next of $left")
                Text(task?.title ?: if (state.tasksToday.isEmpty()) "Nothing planned today" else "Today's plan is done")
                if (task != null) Text(
                    listOfNotNull(task.start?.let(::timeOfDay), span(task.minutes.toLong()), state.goals.firstOrNull { it.id == task.goalId }?.title).joinToString("  ·  "),
                    color = Ink.Ash, style = Type.small, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            if (task == null) Glyph(Glyphs.Arrow, Ink.Ash, size = 18.dp)
            else IconAction(Glyphs.Check, "Finish ${task.title}", Modifier.border(1.dp, Ink.Hairline, Corner)) {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                Store.update { Rules.toggleTask(it, task.id, System.currentTimeMillis()) }
            }
        }
    }
}

@Composable
private fun Tile(label: String, text: String, icon: ImageVector, modifier: Modifier, onClick: () -> Unit) = Panel(modifier, onClick) {
    Glyph(icon, Ink.Gold)
    Spacer(Modifier.height(14.dp))
    Micro(label)
    Text(text, style = Type.small.copy(color = Ink.Bone))
}

@Composable
private fun TodayPanel(state: AppState, onOpen: () -> Unit) = Panel(onClick = onOpen) {
    Row(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
        val done = state.dueToday.count { it.id in state.doneIds }
        Ring(state.progress, Ink.EmeraldText, Modifier.size(76.dp)) {
            Text("$done/${state.dueToday.size}", style = Type.title.copy(fontFeatureSettings = "tnum"))
        }
        Column(Modifier.weight(1f)) {
            Micro("Habits today")
            Text(if (done == state.dueToday.size && done > 0) "All kept" else "${state.dueToday.size - done} remaining")
        }
        Column(horizontalAlignment = Alignment.End) {
            Micro("Streak")
            Text("${state.streak}", color = Ink.Gold, style = Type.number)
        }
    }
}

@Composable
private fun StrictPanel(state: AppState) {
    val haptics = LocalHapticFeedback.current
    var confirm by remember { mutableStateOf(false) }
    Panel(border = if (state.strict) Ink.Crimson else Ink.Hairline) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Glyph(Glyphs.Lock, if (state.strict) Ink.CrimsonText else Ink.Ash)
            Column(Modifier.weight(1f)) {
                Text("Strict Mode")
                Text(
                    if (state.strict) "Rules are locked until midnight." else "Lock every rule until midnight.",
                    color = Ink.Ash, style = Type.small,
                )
            }
            Toggle(state.strict, "Strict Mode", Ink.Crimson, enabled = !state.strict) { confirm = true }
        }
    }
    if (confirm) Sheet("Lock until midnight", { confirm = false }, Ink.Crimson) {
        Text(
            "You cannot add, edit or delete habits, raise or remove app limits, uncover short video, or change quiet windows. There is no way to switch this off early.",
            color = Ink.Ash,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Action("Cancel", Modifier.weight(1f), Tone.Line) { confirm = false }
            Action("Lock rules", Modifier.weight(1f), Tone.Alarm) {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                Store.update { it.copy(strictDay = it.day) }
                confirm = false
            }
        }
    }
}

@Composable
private fun Diagnostics(access: Triple<Boolean, Boolean, Boolean>) {
    val context = LocalContext.current
    Panel {
        Micro("Setup")
        Spacer(Modifier.height(6.dp))
        DiagnosticRow("Accessibility Service", "Sees the feed and covers it", access.first) { Permissions.openAccessibility(context) }
        DiagnosticRow("Usage Access", "Measures time in limited apps", access.second) { Permissions.openUsage(context) }
        DiagnosticRow("Display Over Other Apps", "Opens this app from the shield", access.third) { Permissions.openOverlay(context) }
    }
}

@Composable
private fun DiagnosticRow(name: String, why: String, on: Boolean, onFix: () -> Unit) = Row(
    Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(vertical = 6.dp),
    Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f)) {
        Text(name)
        Text(why, color = Ink.Ash, style = Type.small)
    }
    val pill = RoundedCornerShape(6.dp)
    Box(
        Modifier.clip(pill).background((if (on) Ink.Emerald else Ink.Crimson).copy(alpha = .35f))
            .border(1.dp, if (on) Ink.Emerald else Ink.Crimson, pill).padding(horizontal = 9.dp, vertical = 5.dp)
    ) { Micro(if (on) "On" else "Off", color = if (on) Ink.EmeraldText else Ink.CrimsonText) }
    IconAction(Glyphs.Arrow, "Open $name settings", onClick = onFix)
}
