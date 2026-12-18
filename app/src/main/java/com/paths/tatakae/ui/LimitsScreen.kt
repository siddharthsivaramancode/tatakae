package com.paths.tatakae.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.paths.tatakae.data.*
import com.paths.tatakae.service.TIKTOK
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

@Composable
fun LimitsScreen(state: AppState) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var apps by remember { mutableStateOf<List<InstalledApp>?>(null) }
    var usage by remember { mutableStateOf(emptyMap<String, Long>()) }
    var access by remember { mutableStateOf(true) }
    var query by rememberSaveable { mutableStateOf("") }
    var app by remember { mutableStateOf<InstalledApp?>(null) }
    var window by remember { mutableStateOf<QuietWindow?>(null) }

    LaunchedEffect(Unit) { apps = withContext(Dispatchers.IO) { Apps.installed(context) } }
    LifecycleResumeEffect(Unit) {
        val job = scope.launch {
            while (isActive) {
                access = Permissions.usage(context)
                if (access) usage = withContext(Dispatchers.IO) { Usage.today(context) }
                delay(30_000)
            }
        }
        onPauseOrDispose { job.cancel() }
    }

    val shown = apps.orEmpty().filter { it.label.contains(query.trim(), ignoreCase = true) }
    val (limited, free) = shown.partition { it.pkg in state.limits }
    val byUse = free.sortedByDescending { (usage[it.pkg] ?: 0) / 60_000 }

    LazyColumn(
        Modifier.fillMaxSize().statusBarsPadding().imePadding(),
        contentPadding = PaddingValues(start = ScreenPad, end = ScreenPad, top = 16.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(Gap),
    ) {
        item {
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("App Limits", Modifier.weight(1f), style = Type.hero)
                if (state.strict) Glyph(Glyphs.Lock, Ink.CrimsonText, label = "Locked by Strict Mode")
            }
        }
        if (!access) item {
            Panel(border = Ink.Crimson, onClick = { Permissions.openUsage(context) }) {
                Text("Usage Access is off", color = Ink.CrimsonText)
                Text("Daily caps cannot be measured without it. Tap to open settings.", color = Ink.Ash, style = Type.small)
            }
        }
        item {
            Panel {
                Micro("Always covered")
                Spacer(Modifier.height(6.dp))
                Surface.entries.forEach { surface ->
                    val on = surface in state.surfaces
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(surface.label, Modifier.weight(1f))
                        Toggle(on, surface.label, enabled = !(state.strict && on)) { v -> Store.update { Rules.setSurface(it, surface, v) } }
                    }
                }
                Text("The TikTok tabs open during a session. The rest of each app always stays open.", color = Ink.Ash, style = Type.small)
            }
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Micro("Quiet windows", Modifier.weight(1f))
                IconAction(Glyphs.Plus, "Add quiet window") {
                    window = QuietWindow(UUID.randomUUID().toString(), "", 22 * 60, 6 * 60)
                }
            }
            if (state.quiet.isEmpty()) Text("Set hours when every app below with a cap stays closed.", color = Ink.Ash, style = Type.small)
        }
        items(state.quiet, key = { it.id }) { w ->
            Panel(onClick = { if (!state.strict) window = w }) {
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Glyph(Glyphs.Moon, Ink.Gold)
                    Column(Modifier.weight(1f)) {
                        Text(w.title)
                        Text(daysLabel(w.days), color = Ink.Ash, style = Type.small)
                    }
                    Text("${timeOfDay(w.start)} – ${timeOfDay(w.end)}", style = Type.body.copy(fontFeatureSettings = "tnum"))
                }
            }
        }
        item {
            Spacer(Modifier.height(6.dp))
            Field(query, "Search apps", icon = Glyphs.Search) { query = it }
        }
        if ("TikTok".contains(query.trim(), ignoreCase = true)) item {
            Panel {
                Text("TikTok")
                Text("${span((usage[TIKTOK] ?: 0) / 60_000)} today. The feed runs on earned sessions and messages stay open, so it takes no cap.", color = Ink.Ash, style = Type.small)
            }
        }
        if (limited.isNotEmpty()) {
            item { Micro("Capped") }
            items(limited, key = { it.pkg }) { AppRow(it, usage[it.pkg] ?: 0, state.limits[it.pkg]) { app = it } }
        }
        item { Micro(if (apps == null) "Loading apps" else if (byUse.isEmpty() && limited.isEmpty()) "No apps match" else "No cap") }
        items(byUse, key = { it.pkg }) { AppRow(it, usage[it.pkg] ?: 0, null) { app = it } }
    }

    app?.let { LimitEditor(it, state) { app = null } }
    window?.let { QuietEditor(it, isNew = state.quiet.none { q -> q.id == it.id }) { window = null } }
}

@Composable
private fun AppRow(app: InstalledApp, used: Long, cap: Int?, onClick: () -> Unit) {
    val spent = cap != null && used >= cap * 60_000L
    Column(
        Modifier.fillMaxWidth().clip(Corner).background(Ink.Charcoal).border(1.dp, if (spent) Ink.Crimson else Ink.Hairline, Corner)
            .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Image(remember(app.pkg) { app.icon.asImageBitmap() }, null, Modifier.size(36.dp))
            Column(Modifier.weight(1f)) {
                Text(app.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${span(used / 60_000)} today", color = Ink.Ash, style = Type.small)
            }
            if (cap != null) Text(span(cap.toLong()), color = if (spent) Ink.CrimsonText else Ink.Gold, style = Type.body.copy(fontFeatureSettings = "tnum"))
            else Glyph(Glyphs.Plus, Ink.Ash, size = 18.dp)
        }
        if (cap != null) {
            Spacer(Modifier.height(12.dp))
            Box(Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)).background(Ink.Hairline)) {
                Box(Modifier.fillMaxWidth((used / (cap * 60_000f)).coerceIn(0f, 1f)).fillMaxHeight().background(if (spent) Ink.Crimson else Ink.EmeraldText))
            }
        }
    }
}

@Composable
private fun LimitEditor(app: InstalledApp, state: AppState, onClose: () -> Unit) {
    val old = state.limits[app.pkg]
    var minutes by remember { mutableIntStateOf(old ?: 30) }
    val blocked = state.strict && old != null && minutes > old
    Sheet(app.label, onClose) {
        Micro("Daily cap")
        Stepper(span(minutes.toLong()), "cap") { minutes = (minutes + it * 5).coerceIn(5, 600) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(15, 30, 60, 120).forEach { m -> Choice(span(m.toLong()), minutes == m, Modifier.weight(1f)) { minutes = m } }
        }
        if (state.strict) Text(
            if (old == null) "Strict Mode is on. This cap cannot be raised or removed until midnight."
            else "Strict Mode is on. This cap can only be lowered.",
            color = Ink.CrimsonText, style = Type.small,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (old != null && !state.strict) Action("Remove", Modifier.weight(1f), Tone.Danger) {
                Store.update { Rules.setLimit(it, app.pkg, null) }; onClose()
            }
            Action("Set cap", Modifier.weight(1f), enabled = !blocked) {
                Store.update { Rules.setLimit(it, app.pkg, minutes) }; onClose()
            }
        }
    }
}

@Composable
private fun QuietEditor(original: QuietWindow, isNew: Boolean, onClose: () -> Unit) {
    var w by remember { mutableStateOf(original) }
    Sheet(if (isNew) "New quiet window" else "Edit quiet window", onClose) {
        Field(w.title, "Name, such as Sleep or Study") { w = w.copy(title = it.take(24)) }
        TimePick(w.start, "From") { w = w.copy(start = it) }
        TimePick(w.end, "Until") { w = w.copy(end = it) }
        Micro("Repeat on")
        DayPicker(w.days) { w = w.copy(days = it) }
        if (w.start == w.end) Text("Start and end must differ.", color = Ink.CrimsonText, style = Type.small)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (!isNew) Action("Delete", Modifier.weight(1f), Tone.Danger) { Store.update { Rules.deleteQuiet(it, w.id) }; onClose() }
            Action("Save", Modifier.weight(1f), enabled = w.start != w.end) {
                Store.update { Rules.saveQuiet(it, w.copy(title = w.title.trim().ifEmpty { "Quiet" })) }; onClose()
            }
        }
    }
}
