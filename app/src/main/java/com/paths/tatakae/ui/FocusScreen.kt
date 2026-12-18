package com.paths.tatakae.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import com.paths.tatakae.data.*
import com.paths.tatakae.service.Alarms

@Composable
fun FocusScreen(state: AppState, now: Long, onBack: () -> Unit) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val timer = state.focus
    val left = timer.left(now)
    var custom by rememberSaveable { mutableStateOf(timer.minutes != 25 && timer.minutes != 50) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }

    fun set(change: (FocusTimer) -> FocusTimer) {
        Store.update { it.copy(focus = change(it.focus)) }
        Alarms.scheduleFocus(context)
    }

    Page("Tatakae Focus", onBack) {
        Box(Modifier.fillMaxWidth().padding(vertical = 18.dp), Alignment.Center) {
            Ring(if (timer.idle) 0f else 1 - left / (timer.minutes * 60_000f), Ink.Gold, Modifier.size(272.dp), 6.dp) {
                Emblem(Modifier.fillMaxSize().padding(34.dp), strength = .22f)
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(clock(left), style = Type.clock, maxLines = 1)
                    Micro(if (timer.running) "Fight" else if (timer.idle) "Ready" else "Paused", color = if (timer.running) Ink.Gold else Ink.Ash)
                }
            }
        }
        if (timer.idle) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(25, 50).forEach { m ->
                    Choice("$m min", !custom && timer.minutes == m, Modifier.weight(1f)) { custom = false; set { FocusTimer(m) } }
                }
                Choice("Custom", custom, Modifier.weight(1f)) { custom = true }
            }
            if (custom) Stepper("${timer.minutes} min", "length") { step ->
                set { FocusTimer((it.minutes + step * 5).coerceIn(10, 180)) }
            }
        }
        val full = Modifier.fillMaxWidth()
        if (timer.running) {
            Action("Pause", full, Tone.Line) {
                set { t -> if (t.running) t.copy(endsAt = null, pausedLeft = t.left(System.currentTimeMillis())) else t }
            }
        } else {
            Action(if (timer.idle) "Begin" else "Resume", full) {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                if (Build.VERSION.SDK_INT >= 33) ask.launch(Manifest.permission.POST_NOTIFICATIONS)
                set { t -> System.currentTimeMillis().let { t.copy(endsAt = it + t.left(it), pausedLeft = null) } }
            }
        }
        if (!timer.idle) Action("Abandon", full, Tone.Danger) { set { FocusTimer(it.minutes) } }

        val habit = state.habits.firstOrNull { it.id == FOCUS_HABIT_ID }
        Text(
            when {
                habit == null -> "The Deep Work habit was deleted, so finishing a block checks nothing off."
                habit.id in state.doneIds -> "${habit.title} is checked off for today."
                else -> "Finishing a block checks off ${habit.title}."
            },
            color = Ink.Ash, style = Type.small,
        )
    }
}
