package com.paths.tatakae.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private val roots = listOf(Offset(-.06f, .34f), Offset(-.06f, .40f), Offset(-.06f, .45f), Offset(-.05f, .49f))
private val tips = listOf(Offset(-.50f, -.40f), Offset(-.47f, -.16f), Offset(-.40f, .06f), Offset(-.31f, .25f))

/** Two folded wings under the light of the Coordinate. Drawn around the centre of the canvas. */
@Composable
fun Emblem(modifier: Modifier, light: Color = Ink.Gold, strength: Float = 1f, rays: Boolean = true) = Canvas(modifier) {
    val unit = size.minDimension * .62f
    val c = Offset(size.width / 2, size.height * .54f)
    if (rays) rays(Offset(c.x, c.y + unit * .42f), size.maxDimension * .95f, light, strength)
    wing(c, unit, 1f, Ink.Bone, strength)
    wing(c, unit, -1f, light, strength)
}

/** Light branching up from a single point, brightest on the centre axis. */
fun DrawScope.rays(origin: Offset, reach: Float, color: Color, strength: Float) {
    val count = 17
    for (i in 0 until count) {
        val t = i / (count - 1f) * 2 - 1
        val angle = (-PI / 2 + t * 1.25).toFloat()
        val falloff = 1 - t * t * .8f
        val end = origin + Offset(cos(angle), sin(angle)) * (reach * (if (i % 2 == 0) 1f else .72f))
        drawLine(
            Brush.linearGradient(listOf(color.copy(alpha = .55f * falloff * strength), Color.Transparent), origin, end),
            origin, end, strokeWidth = (if (i == count / 2) 2.dp else 1.dp).toPx(), cap = StrokeCap.Round,
        )
    }
}

private fun DrawScope.wing(c: Offset, unit: Float, side: Float, color: Color, strength: Float) {
    fun p(x: Float, y: Float) = Offset(c.x + side * x * unit, c.y + y * unit)
    roots.zip(tips).forEach { (r, t) ->
        val a = p(r.x, r.y)
        val b = p(t.x, t.y)
        val blade = Path().apply {
            moveTo(a.x, a.y)
            val c1 = p(r.x - .02f, r.y - .30f); val c2 = p(t.x + .16f, t.y + .16f)
            cubicTo(c1.x, c1.y, c2.x, c2.y, b.x, b.y)
            val c3 = p(t.x, t.y + .20f); val c4 = p(t.x + .10f, r.y - .06f)
            cubicTo(c3.x, c3.y, c4.x, c4.y, a.x, a.y)
            close()
        }
        drawPath(blade, Brush.linearGradient(listOf(color.copy(alpha = .30f * strength), color.copy(alpha = .06f * strength)), b, a))
        drawPath(blade, color.copy(alpha = .75f * strength), style = Stroke(1.dp.toPx()))
    }
}
