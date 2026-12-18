package com.paths.tatakae

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.paths.tatakae.data.*
import com.paths.tatakae.ui.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate

/** Renders every screen to build/screens, so layout can be reviewed without a phone. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h780dp-xxhdpi", application = App::class)
class Screens {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    private val today = LocalDate.now()
    private val now = System.currentTimeMillis()
    private fun d(back: Long) = today.minusDays(back).toString()

    private val sample = AppState(
        history = (1L..80L).filter { it % 9 != 0L }.associate { d(it) to DayRecord(defaultHabits.take((it % 4).toInt() + 1).map { h -> h.id }.toSet(), 4) } +
            (d(0) to DayRecord(setOf("workout", "read"), 4)),
        goals = listOf(Goal("g1", "Ship the studio site", "Show the work to real clients", "claude"), Goal("g2", "Win DECA", "Partner role play under time")),
        tasks = listOf(
            Task("1", "Bake lighting for the city model", d(0), "g1", 16 * 60, 60, source = "claude"),
            Task("2", "Run two role plays out loud", d(0), "g2", 16 * 60 + 30, 45),
            Task("3", "Reply to the landing page review", d(1), "g1", null, 20, source = "eren"),
            Task("4", "Read the case brief", d(0), "g2", 9 * 60, 30, doneAt = now),
        ),
        screen = (0L..20L).associate { d(it) to ScreenDay(200 + (it * 37 % 160).toInt(), 40 + (it * 23 % 90).toInt(), mapOf("com.instagram.android" to 50, "com.google.android.youtube" to 70), (it * 5 % 11).toInt()) },
        syncedAt = now - 3_600_000, syncContext = "You are building a studio site and preparing for DECA.",
    ).rolledTo(today)

    private fun shot(name: String, state: AppState = sample, content: @Composable () -> Unit) {
        Store.update { state }
        rule.mainClock.autoAdvance = false
        rule.setContent { TatakaeTheme { Box(Modifier.fillMaxSize().background(Ink.Obsidian)) { content() } } }
        repeat(6) { rule.mainClock.advanceTimeBy(500); Thread.sleep(60) }
        val out = File("build/screens").apply { mkdirs() }
        val view = rule.activity.window.decorView
        val image = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { view.draw(Canvas(image)) }
        File(out, "$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun home() = shot("home") { Shell(MainActivity.TAB_HOME) {} }
    @Test @Config(qualifiers = "w360dp-h1560dp-xxhdpi") fun homeTall() = shot("home_tall") { Shell(MainActivity.TAB_HOME) {} }
    @Test @Config(qualifiers = "w360dp-h1560dp-xxhdpi") fun statsTall() = shot("stats_tall") { Shell(MainActivity.TAB_STATS) {} }
    @Test fun paused() = shot("paused", Rules.pause(sample)) { Shell(MainActivity.TAB_HOME) {} }
    @Test fun plan() = shot("plan") { Shell(MainActivity.TAB_PLAN) {} }
    @Test fun habits() = shot("habits") { Shell(MainActivity.TAB_HABITS) {} }
    @Test fun eren() = shot("eren") { Shell(MainActivity.TAB_EREN) {} }
    @Test fun focus() = shot("focus") { Shell(MainActivity.TAB_FOCUS) {} }
    @Test fun limits() = shot("limits") { Shell(MainActivity.TAB_LIMITS) {} }
    @Test fun stats() = shot("stats") { Shell(MainActivity.TAB_STATS) {} }
    @Test fun feedShield() = shot("shield_feed") { Box(Modifier.fillMaxWidth().fillMaxHeight(.86f)) { FeedShield {} } }
    @Test fun capShield() = shot("shield_cap") { BlockShield("Instagram", BlockReason.Cap(30)) {} }
    @Test fun reelsShield() = shot("shield_reels") { Box(Modifier.fillMaxHeight(.88f)) { SurfaceShield(Surface.INSTAGRAM_REELS) {} } }
}
