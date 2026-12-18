package com.paths.tatakae.ui

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** One icon family: 24dp grid, 1.5dp stroke, round caps. */
object Glyphs {
    private fun glyph(name: String, path: String) = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).addPath(
        pathData = addPathNodes(path),
        stroke = SolidColor(Color.White),
        strokeLineWidth = 1.5f,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round,
    ).build()

    val Home = glyph("home", "M4 10.5 L12 4 L20 10.5 V20 H14.5 V14 H9.5 V20 H4 Z")
    val Habits = glyph("habits", "M4 6.5 L5.5 8 L8.5 5 M4 16.5 L5.5 18 L8.5 15 M12 6.5 H20 M12 16.5 H20")
    val Focus = glyph("focus", "M12 5 A8 8 0 1 1 11.99 5 Z M12 9 V13 L14.5 14.5 M9.5 2 H14.5")
    val Limits = glyph("limits", "M7 3 H17 V21 H7 Z M10 12 H14 M11 18 H13")
    val Plan = glyph("plan", "M4 5.5 H20 V20 H4 Z M4 10 H20 M8.5 3 V7 M15.5 3 V7 M8 15 H13")
    val Back = glyph("back", "M19 12 H5 M10.5 6.5 L5 12 L10.5 17.5")
    val Stats = glyph("stats", "M4 20 H20 M6.5 16 V11 M12 16 V5 M17.5 16 V8.5")
    val Eren = glyph("eren", "M5 20 C5 16.5 7 15.5 7 11 C7 6.5 9 4 12 3.5 C15 4 17 6.5 17 11 C17 15.5 19 16.5 19 20 M9.8 11 C9.8 8.8 10.6 7.8 12 7.4 C13.4 7.8 14.2 8.8 14.2 11 C14.2 13.5 13.2 14.6 12 14.6 C10.8 14.6 9.8 13.5 9.8 11 Z")
    val Check = glyph("check", "M5.5 12.5 L10 17 L18.5 7.5")
    val Plus = glyph("plus", "M12 5 V19 M5 12 H19")
    val Minus = glyph("minus", "M5 12 H19")
    val Close = glyph("close", "M6 6 L18 18 M18 6 L6 18")
    val Edit = glyph("edit", "M4 20 L5 15.5 L16 4.5 L19.5 8 L8.5 19 Z M13.5 7 L17 10.5")
    val Lock = glyph("lock", "M5 11 H19 V20 H5 Z M8 11 V8 A4 4 0 0 1 16 8 V11")
    val Arrow = glyph("arrow", "M5 12 H19 M13.5 6.5 L19 12 L13.5 17.5")
    val Moon = glyph("moon", "M19.5 14.5 A8 8 0 1 1 9.5 4.5 A6.5 6.5 0 0 0 19.5 14.5 Z")
    val Search = glyph("search", "M10.5 4.5 A6 6 0 1 1 10.49 4.5 Z M15 15 L20 20")

    val habit = linkedMapOf(
        "strength" to glyph("strength", "M8 12 H16 M5.5 7.5 H8 V16.5 H5.5 Z M16 7.5 H18.5 V16.5 H16 Z M3 10 V14 M21 10 V14"),
        "focus" to Focus,
        "book" to glyph("book", "M12 6.5 C10 5 7 4.5 4 5 V18 C7 17.5 10 18 12 19.5 C14 18 17 17.5 20 18 V5 C17 4.5 14 5 12 6.5 Z M12 6.5 V19.5"),
        "drop" to glyph("drop", "M12 3.5 C15 7.5 18 10.5 18 14.5 A6 6 0 0 1 6 14.5 C6 10.5 9 7.5 12 3.5 Z"),
        "moon" to Moon,
        "run" to glyph("run", "M3 13 H7 L10 5 L14 19 L17 13 H21"),
        "pen" to Edit,
        "mark" to glyph("mark", "M12 3.5 L20.5 12 L12 20.5 L3.5 12 Z"),
    )

    fun forHabit(key: String) = habit[key] ?: habit.getValue("mark")
}

@Composable
fun Glyph(icon: ImageVector, tint: Color, modifier: Modifier = Modifier, size: Dp = 22.dp, label: String? = null) =
    Icon(icon, label, modifier.size(size), tint)
