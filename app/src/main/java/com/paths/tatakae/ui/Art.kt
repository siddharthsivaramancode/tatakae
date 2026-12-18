package com.paths.tatakae.ui

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.paths.tatakae.R
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

@Composable
fun Backdrop(@DrawableRes art: Int, modifier: Modifier) =
    Image(painterResource(art), null, modifier, Alignment.TopCenter, ContentScale.Crop)

@Composable
fun ErenAvatar(size: Dp, modifier: Modifier = Modifier) = Box(
    modifier.size(size).clip(Corner).border(1.dp, Ink.Hairline, Corner),
) {
    Image(painterResource(R.drawable.figure), null, Modifier.size(size).scale(1.45f), contentScale = ContentScale.Crop)
}

private class Mote(val x: Float, val y: Float, val size: Float, val phase: Float, val laps: Int)

/** Sparks of light rising off the sand. */
@Composable
fun Motes(modifier: Modifier) {
    val motes = remember {
        val r = Random(4)
        List(22) { Mote(r.nextFloat(), r.nextFloat(), .6f + r.nextFloat() * 1.1f, r.nextFloat(), 1 + r.nextInt(2)) }
    }
    val t by rememberInfiniteTransition(label = "motes").animateFloat(0f, 1f, infiniteRepeatable(tween(26_000, easing = LinearEasing)), label = "rise")
    Canvas(modifier) {
        motes.forEach { m ->
            val life = (m.phase + t * m.laps) % 1f
            val x = m.x * size.width + sin((life * 2 + m.phase) * 2 * PI).toFloat() * 10.dp.toPx()
            val y = size.height * (.95f - life * .75f * (.5f + m.y / 2))
            drawCircle(Ink.Gold, m.size.dp.toPx(), Offset(x, y), alpha = sin(life * PI).toFloat() * .65f)
        }
    }
}
