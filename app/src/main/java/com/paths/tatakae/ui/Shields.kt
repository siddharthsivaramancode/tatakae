package com.paths.tatakae.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.paths.tatakae.MainActivity
import com.paths.tatakae.R
import com.paths.tatakae.data.*

sealed interface BlockReason {
    data class Cap(val minutes: Int) : BlockReason
    data class Quiet(val title: String, val end: Int) : BlockReason
}

@Composable
private fun ShieldFrame(@DrawableRes art: Int = R.drawable.wall, content: @Composable ColumnScope.() -> Unit) = Box(
    Modifier.fillMaxSize().background(Ink.Obsidian).drawBehind {
        val h = 2.dp.toPx()
        drawRect(Ink.Crimson, Offset(0f, size.height - h), Size(size.width, h))
    }
) {
    Backdrop(art, Modifier.fillMaxWidth().fillMaxHeight(.72f))
    Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(.62f).background(Brush.verticalGradient(0f to Color.Transparent, .45f to Ink.Obsidian)))
    // The tree fills the centre of its scene, so the wings move to the corner there.
    val corner = art == R.drawable.paths
    Emblem(Modifier.align(if (corner) Alignment.TopStart else Alignment.TopCenter).padding(start = if (corner) 12.dp else 0.dp, top = 40.dp).size(60.dp), strength = 1.1f, rays = false)
    Column(
        Modifier.align(Alignment.BottomCenter).padding(horizontal = 24.dp).padding(bottom = 28.dp),
        Arrangement.spacedBy(Gap), Alignment.CenterHorizontally, content,
    )
}

@Composable
private fun Stat(label: String, value: String, modifier: Modifier, color: Color = Ink.Bone) =
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, color = color, style = Type.number, maxLines = 1)
        Micro(label)
    }

@Composable
fun FeedShield(onOpen: (Int) -> Unit) {
    val state by Store.state.collectAsStateWithLifecycle()
    val now = rememberNow()
    ShieldFrame(R.drawable.paths) {
        Micro("Feed locked", color = Ink.CrimsonText)
        Text("You are free — don't waste it on the feed", style = Type.hero, textAlign = TextAlign.Center)
        Row(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
            Stat("Sessions left", "${state.sessionsLeft}/$SESSIONS_PER_DAY", Modifier.weight(1f), Ink.Gold)
            Stat("Until midnight", clock(untilMidnight(now)), Modifier.weight(1f))
        }
        val full = Modifier.fillMaxWidth()
        when (state.feedStatus(now)) {
            FeedStatus.NEEDS_HABIT -> Action("Complete a habit to unlock", full) { onOpen(MainActivity.TAB_HABITS) }
            FeedStatus.SPENT -> Action("Open Tatakae", full, Tone.Line) { onOpen(MainActivity.TAB_HOME) }
            else -> Action("Start a session", full) { onOpen(MainActivity.TAB_HOME) }
        }
    }
}

@Composable
fun BlockShield(app: String, reason: BlockReason, onLeave: () -> Unit) {
    val now = rememberNow()
    ShieldFrame {
        Micro(app, color = Ink.CrimsonText)
        Text(
            if (reason is BlockReason.Cap) "If you don't fight, you can't win" else "Don't be a slave to the algorithm",
            style = Type.hero, textAlign = TextAlign.Center,
        )
        Row(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
            when (reason) {
                is BlockReason.Cap -> {
                    Stat("Daily cap spent", span(reason.minutes.toLong()), Modifier.weight(1f), Ink.Gold)
                    Stat("Until midnight", clock(untilMidnight(now)), Modifier.weight(1f))
                }
                is BlockReason.Quiet -> Stat("${reason.title} until", timeOfDay(reason.end), Modifier.weight(1f), Ink.Gold)
            }
        }
        Action("Leave", Modifier.fillMaxWidth().navigationBarsPadding(), Tone.Line, onClick = onLeave)
    }
}

val Surface.label get() = when (this) {
    Surface.TIKTOK_FRIENDS -> "TikTok Friends tab"
    Surface.TIKTOK_SEARCH -> "TikTok search"
    Surface.INSTAGRAM_REELS -> "Instagram Reels"
    Surface.YOUTUBE_SHORTS -> "YouTube Shorts"
}

@Composable
fun SurfaceShield(surface: Surface, onLeave: () -> Unit) = ShieldFrame {
    Micro(surface.label, color = Ink.CrimsonText)
    Text("Don't be a slave to the algorithm", style = Type.hero, textAlign = TextAlign.Center)
    Text("Only this part is closed. The rest of the app is open.", color = Ink.Ash, style = Type.small, textAlign = TextAlign.Center)
    Action("Leave", Modifier.fillMaxWidth(), Tone.Line, onClick = onLeave)
}
