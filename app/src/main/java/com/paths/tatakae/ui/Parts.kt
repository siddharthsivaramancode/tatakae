package com.paths.tatakae.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.paths.tatakae.data.dayLetter
import kotlinx.coroutines.delay
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

val Corner = RoundedCornerShape(12.dp)
val ScreenPad = 20.dp
val Gap = 14.dp

/** Wall clock that ticks on the second. */
@Composable
fun rememberNow(): Long {
    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            delay(1000 - System.currentTimeMillis() % 1000)
            value = System.currentTimeMillis()
        }
    }
    return now
}

fun clock(ms: Long): String {
    val s = (ms + 999) / 1000
    return if (s >= 3600) "%02d:%02d:%02d".format(Locale.ROOT, s / 3600, s / 60 % 60, s % 60)
    else "%02d:%02d".format(Locale.ROOT, s / 60, s % 60)
}

fun untilMidnight(now: Long): Long {
    val zone = ZoneId.systemDefault()
    val at = Instant.ofEpochMilli(now).atZone(zone)
    return Duration.between(at, at.toLocalDate().plusDays(1).atStartOfDay(zone)).toMillis()
}

fun timeOfDay(minute: Int) = "%02d:%02d".format(Locale.ROOT, minute / 60, minute % 60)

fun span(minutes: Long) = if (minutes >= 60) "${minutes / 60}h ${minutes % 60}m" else "${minutes}m"

fun daysLabel(days: Set<Int>) = when {
    days.size == 7 -> "Every day"
    days == (1..5).toSet() -> "Weekdays"
    days == setOf(6, 7) -> "Weekends"
    else -> days.sorted().joinToString(" ") { DayOfWeek.of(it).getDisplayName(TextStyle.SHORT, Locale.ENGLISH) }
}

@Composable
fun Micro(text: String, modifier: Modifier = Modifier, color: Color = Ink.Ash) =
    Text(text.uppercase(), modifier, color, style = Type.micro)

@Composable
fun Panel(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    border: Color = Ink.Hairline,
    content: @Composable ColumnScope.() -> Unit,
) = Column(
    modifier.fillMaxWidth().clip(Corner).background(Ink.Charcoal).border(1.dp, border, Corner)
        .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
        .padding(16.dp),
    content = content,
)

/** A scrolling tab with the shared margins. */
@Composable
fun Page(title: String, onBack: (() -> Unit)? = null, action: @Composable (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding().padding(horizontal = ScreenPad).padding(top = 16.dp, bottom = 28.dp),
    verticalArrangement = Arrangement.spacedBy(Gap),
) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) IconAction(Glyphs.Back, "Back", Modifier.offset(x = (-12).dp), onClick = onBack)
        Text(title, Modifier.weight(1f), style = Type.hero)
        action?.invoke()
    }
    content()
}

enum class Tone(val fill: Color, val line: Color, val ink: Color) {
    Solid(Ink.Emerald, Ink.Emerald, Ink.Bone),
    Line(Color.Transparent, Ink.Hairline, Ink.Bone),
    Danger(Color.Transparent, Ink.Crimson, Ink.CrimsonText),
    Alarm(Ink.Crimson, Ink.Crimson, Ink.Bone),
}

@Composable
fun Action(text: String, modifier: Modifier = Modifier, tone: Tone = Tone.Solid, enabled: Boolean = true, icon: ImageVector? = null, onClick: () -> Unit) {
    val ink = if (enabled) tone.ink else Ink.Ash
    Row(
        modifier.heightIn(min = 50.dp).clip(Corner)
            .background(if (enabled) tone.fill else Color.Transparent)
            .border(1.dp, if (enabled) tone.line else Ink.Hairline, Corner)
            .clickable(enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally), Alignment.CenterVertically,
    ) {
        Text(text, Modifier.weight(1f, fill = false), ink, textAlign = TextAlign.Center, style = Type.body)
        if (icon != null) Glyph(icon, ink, size = 18.dp)
    }
}

@Composable
fun IconAction(icon: ImageVector, label: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) = Box(
    modifier.size(48.dp).clip(Corner).clickable(enabled, role = Role.Button, onClick = onClick),
    Alignment.Center,
) { Glyph(icon, if (enabled) Ink.Bone else Ink.Ash.copy(alpha = .4f), label = label) }

@Composable
fun Ring(progress: Float, color: Color, modifier: Modifier = Modifier, stroke: Dp = 5.dp, content: @Composable () -> Unit = {}) {
    val sweep by animateFloatAsState(progress.coerceIn(0f, 1f), tween(700), label = "ring")
    Box(modifier, Alignment.Center) {
        Canvas(Modifier.matchParentSize()) {
            val w = stroke.toPx()
            val box = Size(size.width - w, size.height - w)
            drawArc(Ink.Hairline, 0f, 360f, false, Offset(w / 2, w / 2), box, style = Stroke(w))
            if (sweep > 0f) drawArc(color, -90f, 360 * sweep, false, Offset(w / 2, w / 2), box, style = Stroke(w, cap = StrokeCap.Round))
        }
        content()
    }
}

/** Square-edged switch in the app's own materials. */
@Composable
fun Toggle(on: Boolean, label: String, color: Color = Ink.Emerald, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    val x by animateFloatAsState(if (on) 1f else 0f, tween(180), label = "toggle")
    Box(
        Modifier.size(width = 52.dp, height = 48.dp)
            .toggleable(on, enabled = enabled, role = Role.Switch, onValueChange = onChange)
            .semantics { contentDescription = label },
        Alignment.Center,
    ) {
        Box(
            Modifier.size(48.dp, 28.dp).clip(RoundedCornerShape(8.dp)).background(if (on) color else Ink.Obsidian)
                .border(1.dp, if (on) color else Ink.Ash.copy(alpha = .5f), RoundedCornerShape(8.dp)),
            Alignment.CenterStart,
        ) {
            Box(Modifier.offset(x = 5.dp + 20.dp * x).size(18.dp).clip(RoundedCornerShape(5.dp)).background(if (on) Ink.Bone else Ink.Ash))
        }
    }
}

@Composable
fun Choice(text: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) = Box(
    modifier.heightIn(min = 46.dp).clip(Corner)
        .background(if (selected) Ink.Emerald else Color.Transparent)
        .border(1.dp, if (selected) Ink.Emerald else Ink.Hairline, Corner)
        .clickable(role = Role.RadioButton, onClick = onClick).padding(horizontal = 4.dp),
    Alignment.Center,
) { Text(text, color = if (selected) Ink.Bone else Ink.Ash, maxLines = 1, style = Type.small.copy(fontWeight = Type.body.fontWeight)) }

@Composable
fun DayPicker(days: Set<Int>, onChange: (Set<Int>) -> Unit) = Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) {
    for (d in 1..7) Choice(dayLetter(d), d in days, Modifier.weight(1f)) {
        // At least one day stays selected.
        (if (d in days) days - d else days + d).takeIf { it.isNotEmpty() }?.let(onChange)
    }
}

@Composable
fun Stepper(value: String, label: String, modifier: Modifier = Modifier, onStep: (Int) -> Unit) = Row(
    modifier.fillMaxWidth().clip(Corner).border(1.dp, Ink.Hairline, Corner).padding(4.dp),
    Arrangement.SpaceBetween, Alignment.CenterVertically,
) {
    IconAction(Glyphs.Minus, "Decrease $label") { onStep(-1) }
    Text(value, style = Type.title.copy(fontFeatureSettings = "tnum"), maxLines = 1)
    IconAction(Glyphs.Plus, "Increase $label") { onStep(1) }
}

/** Hour and minute steppers for a minute of the day. */
@Composable
fun TimePick(minute: Int, label: String, onChange: (Int) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Micro(label)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Stepper("%02d".format(Locale.ROOT, minute / 60), "$label hour", Modifier.weight(1f)) { onChange((minute + it * 60 + 1440) % 1440) }
        Stepper("%02d".format(Locale.ROOT, minute % 60), "$label minute", Modifier.weight(1f)) {
            onChange(minute / 60 * 60 + (minute % 60 + it * 5 + 60) % 60)
        }
    }
}

@Composable
fun Field(value: String, hint: String, modifier: Modifier = Modifier, icon: ImageVector? = null, onChange: (String) -> Unit) = BasicTextField(
    value, onChange, modifier.fillMaxWidth(), singleLine = true,
    textStyle = Type.body.copy(color = Ink.Bone), cursorBrush = SolidColor(Ink.Gold),
    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
    decorationBox = { inner ->
        Row(
            Modifier.heightIn(min = 50.dp).clip(Corner).background(Ink.Obsidian).border(1.dp, Ink.Hairline, Corner).padding(horizontal = 14.dp),
            Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
        ) {
            if (icon != null) Glyph(icon, Ink.Ash, size = 18.dp)
            Box(Modifier.weight(1f)) {
                if (value.isEmpty()) Text(hint, color = Ink.Ash, maxLines = 1, overflow = TextOverflow.Ellipsis)
                inner()
            }
        }
    },
)

/** Flat modal used for every editor and confirmation. */
@Composable
fun Sheet(title: String, onClose: () -> Unit, border: Color = Ink.Hairline, content: @Composable ColumnScope.() -> Unit) =
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.padding(ScreenPad).imePadding().fillMaxWidth().clip(Corner).background(Ink.Charcoal).border(1.dp, border, Corner)
                .verticalScroll(rememberScrollState()).padding(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(Gap),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f), style = Type.title)
                IconAction(Glyphs.Close, "Close", Modifier.offset(x = 12.dp), onClick = onClose)
            }
            content()
        }
    }

@Composable
fun IconActionCell(icon: ImageVector, label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) = Box(
    modifier.height(46.dp).clip(RoundedCornerShape(8.dp)).background(if (selected) Ink.Emerald else Color.Transparent)
        .border(1.dp, if (selected) Ink.Emerald else Ink.Hairline, RoundedCornerShape(8.dp))
        .clickable(role = Role.RadioButton, onClick = onClick),
    Alignment.Center,
) { Glyph(icon, if (selected) Ink.Bone else Ink.Ash, size = 20.dp, label = "$label icon") }
