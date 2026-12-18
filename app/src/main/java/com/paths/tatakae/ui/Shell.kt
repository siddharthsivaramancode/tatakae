package com.paths.tatakae.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.paths.tatakae.MainActivity
import com.paths.tatakae.data.Store

private val tabs = listOf(
    Triple(MainActivity.TAB_HOME, "Home", Glyphs.Home),
    Triple(MainActivity.TAB_PLAN, "Plan", Glyphs.Plan),
    Triple(MainActivity.TAB_HABITS, "Habits", Glyphs.Habits),
    Triple(MainActivity.TAB_EREN, "Eren", Glyphs.Eren),
    Triple(MainActivity.TAB_LIMITS, "Limits", Glyphs.Limits),
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Shell(tab: Int, onTab: (Int) -> Unit) {
    val state by Store.state.collectAsStateWithLifecycle()
    val now = rememberNow()
    // Catches midnight and the end of a focus block while the app is open.
    LaunchedEffect(now) { Store.refresh() }
    val holder = rememberSaveableStateHolder()

    Column(Modifier.fillMaxSize().background(Ink.Obsidian)) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            holder.SaveableStateProvider(tab) {
                when (tab) {
                    MainActivity.TAB_HABITS -> HabitsScreen(state)
                    MainActivity.TAB_FOCUS -> FocusScreen(state, now) { onTab(MainActivity.TAB_HOME) }
                    MainActivity.TAB_PLAN -> PlanScreen(state, now)
                    MainActivity.TAB_EREN -> ErenScreen(state, now)
                    MainActivity.TAB_STATS -> StatsScreen(state, now) { onTab(MainActivity.TAB_HOME) }
                    MainActivity.TAB_LIMITS -> LimitsScreen(state)
                    else -> HomeScreen(state, now, onTab)
                }
            }
        }
        // The bar steps aside for the keyboard, so typing screens get the room.
        if (!WindowInsets.isImeVisible) Row(
            Modifier.fillMaxWidth().drawBehind { drawRect(Ink.Hairline, size = Size(size.width, 1.dp.toPx())) }
                .navigationBarsPadding().height(64.dp)
        ) {
            tabs.forEach { (i, label, icon) ->
                val on = i == tab
                val color = if (on) Ink.Gold else Ink.Ash
                Column(
                    Modifier.weight(1f).fillMaxHeight()
                        .clickable(role = Role.Tab) { onTab(i) }
                        .semantics { selected = on }
                        .drawBehind { if (on) drawRect(Ink.Gold, size = Size(size.width, 1.dp.toPx())) else drawRect(Color.Transparent) },
                    Arrangement.spacedBy(5.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
                ) {
                    Glyph(icon, color)
                    Micro(label, color = color)
                }
            }
        }
    }
}
