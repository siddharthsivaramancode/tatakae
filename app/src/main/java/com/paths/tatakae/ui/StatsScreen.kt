package com.paths.tatakae.ui

import android.content.Context
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.paths.tatakae.data.*
import com.paths.tatakae.service.TIKTOK
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

private const val WEEKS = 12
private const val NO_DATA = "No data"
private val dayFormat = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)
private val shortFormat = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
private val OtherApps = Ink.Ash.copy(alpha = .6f)

private fun mins(m: Int) = span(m.toLong())
private fun days(n: Int) = if (n == 1) "day" else "days"

private class AppNames(val all: Map<String, String> = emptyMap(), val limitable: Map<String, String> = emptyMap())

@Composable
fun StatsScreen(state: AppState, now: Long, onBack: () -> Unit) {
    val context = LocalContext.current
    val today = Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()).toLocalDate()
    var range by rememberSaveable { mutableIntStateOf(7) }
    var access by remember { mutableStateOf(true) }
    LifecycleResumeEffect(Unit) {
        access = Permissions.usage(context)
        onPauseOrDispose { }
    }
    val period = remember(today, range) { Stats.last(today, range) }
    val names = appNames(context, state, today)
    val grow = remember { Animatable(0f) }
    LaunchedEffect(Unit) { grow.animateTo(1f, tween(600)) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding()
            .padding(horizontal = ScreenPad).padding(top = 16.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(Gap),
    ) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            IconAction(Glyphs.Arrow, "Back", Modifier.offset(x = (-12).dp).rotate(180f), onClick = onBack)
            Text("Stats", Modifier.weight(1f), style = Type.hero)
        }
        if (!access) Panel(border = Ink.Crimson, onClick = { Permissions.openUsage(context) }) {
            Text("Usage Access is off", color = Ink.CrimsonText)
            Text("Screen time is not being measured. Tap to open settings.", color = Ink.Ash, style = Type.small)
        }
        ReviewPanel(state, today, names)
        Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (n in listOf(7, 30)) {
                Choice("$n days", n == range, Modifier.weight(1f).heightIn(min = 48.dp).semantics { selected = n == range }) { range = n }
            }
        }
        ScreenTimePanel(state, period, today) { grow.value }
        SavedPanel(state, period, today)
        TopAppsPanel(state, period, names.all) { grow.value }
        Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(Gap)) {
            val best = remember(state) { Stats.bestStreak(state) }
            Tile("Streak", "${state.streak}", days(state.streak), Modifier.weight(1f), Ink.Gold)
            Tile("Best streak", "$best", days(best), Modifier.weight(1f))
        }
        Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(Gap)) {
            val shields = remember(state, period) { Stats.shields(state, period) }
            val tasks = remember(state, period) { Stats.tasksDone(state, period) }
            Tile("Shield came up", shields?.toString() ?: NO_DATA, "in $range days", Modifier.weight(1f))
            Tile("Tasks finished", "$tasks", "in $range days", Modifier.weight(1f))
        }
        HabitsPanel(state, period, today) { grow.value }
        GridPanel(state, today) { grow.value }
    }
}

/** Labels come from the package manager, so they are read off the main thread. */
@Composable
private fun appNames(context: Context, state: AppState, today: LocalDate): AppNames {
    val packages = remember(state.screen, today) {
        Stats.last(today, 30).days.flatMap { state.screen[it.toString()]?.apps?.keys.orEmpty() }.toSet()
    }
    val names by produceState(AppNames(), packages) {
        value = withContext(Dispatchers.IO) {
            val all = packages.associateWith { Apps.label(context, it) }
            AppNames(all, all - Apps.exempt(context))
        }
    }
    return names
}

@Composable
private fun ReviewPanel(state: AppState, today: LocalDate, names: AppNames) = Panel {
    val review = remember(state, today) { Stats.review(state, today) }
    val p = review.period
    Row(verticalAlignment = Alignment.CenterVertically) {
        Micro("Weekly review", Modifier.weight(1f), Ink.Gold)
        Micro("${p.from.format(shortFormat)} to ${p.to.format(shortFormat)}")
    }
    Spacer(Modifier.height(10.dp))
    if (review.empty) {
        Text("Nothing was recorded that week.", color = Ink.Ash, style = Type.small)
    } else {
        ReviewFacts(review)
        Stats.suggestion(state, review, names.limitable)?.let { next ->
            Spacer(Modifier.height(12.dp))
            Box(Modifier.fillMaxWidth().height(1.dp).background(Ink.Hairline))
            Spacer(Modifier.height(12.dp))
            Micro("Next step")
            Spacer(Modifier.height(4.dp))
            Text(next)
        }
    }
}

@Composable
private fun ReviewFacts(review: WeekReview) {
    Fact("Habits kept", if (review.due == 0) NO_DATA else "${review.kept} of ${review.due}")
    Fact("Screen time a day", review.trend.total?.let(::mins) ?: NO_DATA)
    Fact("TikTok a day", review.trend.tiktok?.let(::mins) ?: NO_DATA)
    Fact("Shield came up", review.shields?.toString() ?: NO_DATA)
    Fact("Tasks finished", "${review.tasks}")
    val best = review.strongest
    val worst = review.weakest
    when {
        best == null -> Fact("Strongest habit", "Not enough days")
        worst == null -> Fact("Every ranked habit", "${(best.ratio * 100).toInt()}% kept")
        else -> {
            Fact("Strongest", best.habit.title, "${best.kept}/${best.due}")
            Fact("Weakest", worst.habit.title, "${worst.kept}/${worst.due}")
        }
    }
}

@Composable
private fun Fact(label: String, value: String, count: String? = null) = Row(
    Modifier.fillMaxWidth().heightIn(min = 30.dp).semantics(mergeDescendants = true) { },
    Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
) {
    Text(label, color = Ink.Ash, style = Type.small)
    Text(
        value, Modifier.weight(1f), textAlign = TextAlign.End, maxLines = 1, overflow = TextOverflow.Ellipsis,
        style = Type.body.copy(fontFeatureSettings = "tnum"),
    )
    if (count != null) Text(count, color = Ink.Ash, style = Type.small)
}

@Composable
private fun Tile(label: String, value: String, note: String, modifier: Modifier, color: Color = Ink.Bone) =
    Panel(modifier.fillMaxHeight()) {
        Micro(label)
        Spacer(Modifier.height(4.dp))
        Text(value, color = if (value == NO_DATA) Ink.Ash else color, style = if (value == NO_DATA) Type.title else Type.number)
        Text(note, color = Ink.Ash, style = Type.small)
    }

private fun change(m: Int) = when {
    m == 0 -> "no change"
    m > 0 -> "${mins(m)} a day more"
    else -> "${mins(-m)} a day less"
}

@Composable
private fun ScreenTimePanel(state: AppState, period: Period, today: LocalDate, grow: () -> Float) = Panel {
    val trend = remember(state, period, today) { Stats.trend(state, period, today) }
    var picked by remember(period) { mutableStateOf<LocalDate?>(null) }
    val bar = trend.bars.firstOrNull { it.date == picked }
    val total = if (bar == null) trend.total else bar.day?.total
    val tiktok = if (bar == null) trend.tiktok else bar.day?.tiktok
    Micro(if (bar == null) "Screen time, daily average" else if (bar.date == today) "Today so far" else bar.date.format(dayFormat))
    Spacer(Modifier.height(4.dp))
    Text(total?.let(::mins) ?: NO_DATA, color = if (total == null) Ink.Ash else Ink.Bone, style = Type.number)
    Text(
        when {
            bar != null -> if (bar.day == null) "Nothing was measured on this day." else "Tap the bar again for the average."
            trend.fullDays == 0 -> "The average starts after the first full day."
            else -> "From ${trend.fullDays} full ${days(trend.fullDays)}. Today is left out."
        },
        color = Ink.Ash, style = Type.small,
    )
    Spacer(Modifier.height(14.dp))
    Bars(trend.bars, today, picked, grow) { picked = if (it == picked) null else it }
    Spacer(Modifier.height(12.dp))
    Key(Ink.Gold, "TikTok", tiktok?.let(::mins) ?: NO_DATA)
    Key(OtherApps, "Other apps", if (total != null && tiktok != null) mins(total - tiktok) else NO_DATA)
    if (trend.bars.any { it.day == null }) Text("A dot marks a day with no data.", Modifier.padding(top = 4.dp), Ink.Ash, style = Type.small)
    Spacer(Modifier.height(12.dp))
    Micro("Against the ${period.days.size} days before")
    Spacer(Modifier.height(4.dp))
    val all = trend.totalChange
    val tik = trend.tiktokChange
    Text(
        if (all == null || tik == null) "Not enough earlier days to compare." else "All apps: ${change(all)}\nTikTok: ${change(tik)}",
        color = if (all == null) Ink.Ash else Ink.Bone, style = Type.small,
    )
}

@Composable
private fun Key(color: Color, label: String, value: String) = Row(
    Modifier.fillMaxWidth().heightIn(min = 24.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
) {
    Box(Modifier.size(10.dp).clip(RoundedCornerShape(3.dp)).background(color))
    Text(label, Modifier.weight(1f), style = Type.small)
    Text(value, style = Type.small)
}

private fun DrawScope.column(x: Float, width: Float, top: Float, bottom: Float, color: Color, round: Boolean) {
    if (bottom <= top) return
    val r = if (round) CornerRadius(minOf(4.dp.toPx(), width / 2, bottom - top)) else CornerRadius.Zero
    drawPath(Path().apply { addRoundRect(RoundRect(Rect(x, top, x + width, bottom), topLeft = r, topRight = r)) }, color)
}

@Composable
private fun Bars(bars: List<ScreenBar>, today: LocalDate, picked: LocalDate?, grow: () -> Float, onPick: (LocalDate) -> Unit) {
    val measurer = rememberTextMeasurer()
    val axis = Type.small.copy(color = Ink.Ash, fontSize = Type.micro.fontSize)
    val pick by rememberUpdatedState(onPick)
    val gutterDp = 30.dp
    // An even number of hours keeps the half-way line on a whole hour.
    val hours = ((bars.maxOf { it.day?.total ?: 0 } + 119) / 120 * 2).coerceAtLeast(2)
    val described = remember(bars) {
        bars.joinToString(". ", "Screen time by day. ") { b ->
            "${b.date.format(dayFormat)}: " + (b.day?.let { "${mins(it.total)}, TikTok ${mins(it.tiktok)}" } ?: "no data")
        }
    }
    Canvas(
        Modifier.fillMaxWidth().height(172.dp)
            .semantics { contentDescription = described }
            .pointerInput(bars) {
                val gutter = gutterDp.toPx()
                detectTapGestures { at ->
                    if (at.x >= gutter) bars.getOrNull(((at.x - gutter) / ((size.width - gutter) / bars.size)).toInt())?.let { pick(it.date) }
                }
            }
    ) {
        val gutter = gutterDp.toPx()
        val base = size.height - 22.dp.toPx()
        val plot = base - 8.dp.toPx()
        for (h in listOf(0, hours / 2, hours)) {
            val y = base - plot * h / hours
            drawLine(Ink.Hairline, Offset(gutter, y), Offset(size.width, y), 1.dp.toPx())
            val text = measurer.measure("${h}h", axis)
            drawText(text, topLeft = Offset(0f, y - text.size.height / 2))
        }
        val slot = (size.width - gutter) / bars.size
        val width = minOf(24.dp.toPx(), slot - 2.dp.toPx())
        val scale = plot / (hours * 60) * grow()
        bars.forEachIndexed { i, bar ->
            val center = gutter + slot * (i + .5f)
            val x = center - width / 2
            val dim = if (picked == null || picked == bar.date) 1f else .4f
            val day = bar.day
            if (day == null) {
                drawCircle(Ink.Ash.copy(alpha = .6f * dim), 1.5.dp.toPx(), Offset(center, base - 6.dp.toPx()))
            } else {
                val top = base - day.total * scale
                val split = base - day.tiktok * scale
                val lower = if (day.tiktok > 0) split - 2.dp.toPx() else base
                val others = lower > top
                column(x, width, split, base, Ink.Gold.copy(alpha = dim), round = !others)
                if (others) column(x, width, top, lower, OtherApps.copy(alpha = OtherApps.alpha * dim), round = true)
            }
            // Weekly marks count back from today, so the last label is always today.
            if (bars.size <= 7 || (bars.lastIndex - i) % 7 == 0) {
                val label = if (bars.size <= 7) dayLetter(bar.date.dayOfWeek.value) else "${bar.date.dayOfMonth}"
                val text = measurer.measure(label, if (bar.date == today) axis.copy(color = Ink.Gold) else axis)
                val left = (center - text.size.width / 2).coerceAtMost(size.width - text.size.width)
                drawText(text, topLeft = Offset(left, size.height - text.size.height))
            }
        }
    }
}

@Composable
private fun SavedPanel(state: AppState, period: Period, today: LocalDate) = Panel {
    val saved = remember(state, period, today) { Stats.saved(state, period, today) }
    val minutes = (saved as? Saved.Ready)?.minutes
    Micro(if (minutes != null && minutes < 0) "TikTok over baseline" else "TikTok time saved")
    Spacer(Modifier.height(4.dp))
    Text(
        if (minutes == null) "Not yet" else mins(abs(minutes)),
        color = if (minutes == null) Ink.Ash else Ink.Bone, style = Type.number,
    )
    Text(
        when (saved) {
            is Saved.Measuring -> "The baseline is your first ${Stats.BASELINE_DAYS} full days. ${saved.days} measured so far."
            is Saved.Ready ->
                if (saved.minutes == null) "Baseline set at ${mins(saved.baseline)} a day. No full day after it in this range."
                else "Over ${saved.days} full ${days(saved.days)}, against a baseline of ${mins(saved.baseline)} a day."
        },
        color = Ink.Ash, style = Type.small,
    )
}

@Composable
private fun TopAppsPanel(state: AppState, period: Period, names: Map<String, String>, grow: () -> Float) = Panel {
    val apps = remember(state, period) { Stats.topApps(state, period) }
    Micro("Top apps, ${period.days.size} days")
    Spacer(Modifier.height(8.dp))
    if (apps.isEmpty()) Text("No app time measured in this range.", color = Ink.Ash, style = Type.small)
    apps.forEach { app ->
        Meter(names[app.pkg] ?: app.pkg, mins(app.minutes), app.minutes / apps[0].minutes.toFloat(), if (app.pkg == TIKTOK) Ink.Gold else OtherApps, grow)
    }
}

@Composable
private fun HabitsPanel(state: AppState, period: Period, today: LocalDate, grow: () -> Float) = Panel {
    val stats = remember(state, period, today) { Stats.habits(state, period, today) }
    Micro("Habit consistency, ${period.days.size} days")
    Spacer(Modifier.height(8.dp))
    if (stats.isEmpty()) Text("No habits to measure.", color = Ink.Ash, style = Type.small)
    stats.forEach { s ->
        Meter(s.habit.title, if (s.due == 0) NO_DATA else "${s.kept} of ${s.due} ${days(s.due)}", s.ratio, Ink.EmeraldText, grow)
    }
}

@Composable
private fun Meter(label: String, value: String, share: Float, color: Color, grow: () -> Float) = Column(
    Modifier.fillMaxWidth().padding(vertical = 7.dp).semantics(mergeDescendants = true) { },
    verticalArrangement = Arrangement.spacedBy(6.dp),
) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = Type.small)
        Text(value, color = Ink.Ash, style = Type.small)
    }
    Canvas(Modifier.fillMaxWidth().height(6.dp)) {
        val r = CornerRadius(3.dp.toPx())
        drawRoundRect(Ink.Hairline, cornerRadius = r)
        if (share > 0) drawRoundRect(color, size = Size(size.width * share * grow(), size.height), cornerRadius = r)
    }
}

private class GridDay(val date: LocalDate, val kept: Int, val due: Int, val ratio: Float?)

@Composable
private fun GridPanel(state: AppState, today: LocalDate, grow: () -> Float) = Panel {
    val grid = remember(state, today) {
        val first = today.with(DayOfWeek.MONDAY).minusWeeks(WEEKS - 1L)
        Period(first, today).days.map { d ->
            val r = state.history[d.toString()]
            // A day with nothing due has no result to show.
            GridDay(d, r?.done?.size ?: 0, r?.due ?: 0, if (r == null || r.due == 0) null else (r.done.size / r.due.toFloat()).coerceAtMost(1f))
        }
    }
    var picked by remember { mutableStateOf<LocalDate?>(null) }
    val recorded = grid.count { it.ratio != null }
    val full = grid.count { it.ratio == 1f }
    val summary = "All habits kept on $full of $recorded recorded ${days(recorded)}"
    Micro("Last $WEEKS weeks")
    Spacer(Modifier.height(4.dp))
    val shown = grid.firstOrNull { it.date == picked }
    Text(
        if (shown == null) summary
        else shown.date.format(dayFormat) + if (shown.ratio == null) ": no data" else ": ${shown.kept} of ${shown.due} kept",
        style = Type.small,
    )
    Spacer(Modifier.height(12.dp))
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
        Column(Modifier.width(14.dp)) {
            for (d in 1..7) Box(Modifier.height(24.dp), Alignment.CenterStart) { if (d % 2 == 1) Micro(dayLetter(d)) }
        }
        Canvas(
            Modifier.weight(1f).height(168.dp)
                .semantics { contentDescription = "Habit grid, $WEEKS weeks. $summary" }
                .pointerInput(grid) {
                    detectTapGestures { at ->
                        val week = (at.x * WEEKS / size.width).toInt().coerceIn(0, WEEKS - 1)
                        val row = (at.y * 7 / size.height).toInt().coerceIn(0, 6)
                        picked = grid.getOrNull(week * 7 + row)?.date.takeIf { it != picked }
                    }
                }
        ) {
            val slot = Size(size.width / WEEKS, size.height / 7)
            val gap = 3.dp.toPx()
            val line = 1.dp.toPx()
            val r = CornerRadius(4.dp.toPx())
            grid.forEachIndexed { i, day ->
                val at = Offset(slot.width * (i / 7) + gap / 2, slot.height * (i % 7) + gap / 2)
                val cell = Size(slot.width - gap, slot.height - gap)
                val inset = Offset(at.x + line / 2, at.y + line / 2)
                val inner = Size(cell.width - line, cell.height - line)
                if (day.ratio == null) drawRoundRect(Ink.Hairline, inset, inner, r, Stroke(line))
                else drawRoundRect(heat(day.ratio), at, cell, r, alpha = grow())
                if (day.date == picked) drawRoundRect(Ink.Gold, inset, inner, r, Stroke(line * 1.5f))
            }
        }
    }
    Spacer(Modifier.height(12.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Swatch(NO_DATA, null)
        Swatch("None", 0f)
        Swatch("Some", .5f)
        Swatch("All", 1f)
    }
}

private fun heat(ratio: Float) = if (ratio == 0f) Ink.Hairline else lerp(Ink.Emerald, Ink.EmeraldText, ratio)

@Composable
private fun Swatch(label: String, ratio: Float?) = Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
    val shape = RoundedCornerShape(3.dp)
    Box(Modifier.size(12.dp).clip(shape).then(if (ratio == null) Modifier.border(1.dp, Ink.Hairline, shape) else Modifier.background(heat(ratio))))
    Text(label, color = Ink.Ash, style = Type.small)
}
