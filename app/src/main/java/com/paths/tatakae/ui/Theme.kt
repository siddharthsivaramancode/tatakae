package com.paths.tatakae.ui

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.paths.tatakae.R

object Ink {
    val Obsidian = Color(0xFF0A0C0E)
    val Charcoal = Color(0xFF12151A)
    val Hairline = Color(0xFF1F242C)
    val Emerald = Color(0xFF1F513B)
    val Gold = Color(0xFFC5A059)
    val Crimson = Color(0xFF9E1B1B)

    // Emerald and crimson are too dark to read as text on obsidian. These are the same hues, lifted.
    val EmeraldText = Color(0xFF6FAE8F)
    val CrimsonText = Color(0xFFDB6A62)

    val Bone = Color(0xFFE8E6E1)
    val Ash = Color(0xFF969BA3)
}

@OptIn(ExperimentalTextApi::class)
private fun archivo(weight: Int, width: Float) = Font(
    R.font.archivo,
    FontWeight(weight),
    variationSettings = FontVariation.Settings(FontVariation.weight(weight), FontVariation.width(width)),
)

private val Text = FontFamily(archivo(400, 100f), archivo(500, 100f), archivo(600, 100f))
private val Display = FontFamily(archivo(600, 112f), archivo(700, 112f))

object Type {
    val hero = TextStyle(fontFamily = Display, fontWeight = FontWeight(700), fontSize = 30.sp, lineHeight = 33.sp, letterSpacing = (-0.4).sp)
    val title = TextStyle(fontFamily = Display, fontWeight = FontWeight(600), fontSize = 20.sp, lineHeight = 25.sp)
    val body = TextStyle(fontFamily = Text, fontWeight = FontWeight(500), fontSize = 16.sp, lineHeight = 22.sp)
    val small = TextStyle(fontFamily = Text, fontWeight = FontWeight(400), fontSize = 13.sp, lineHeight = 18.sp, fontFeatureSettings = "tnum")
    val micro = TextStyle(fontFamily = Text, fontWeight = FontWeight(600), fontSize = 11.sp, lineHeight = 14.sp, letterSpacing = 1.5.sp, fontFeatureSettings = "tnum")
    val number = TextStyle(fontFamily = Display, fontWeight = FontWeight(600), fontSize = 30.sp, lineHeight = 34.sp, fontFeatureSettings = "tnum")
    val clock = number.copy(fontSize = 52.sp, lineHeight = 56.sp, letterSpacing = (-1).sp)
}

@Composable
fun TatakaeTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Ink.Gold, onPrimary = Ink.Obsidian,
            secondary = Ink.Emerald, onSecondary = Ink.Bone,
            background = Ink.Obsidian, onBackground = Ink.Bone,
            surface = Ink.Charcoal, onSurface = Ink.Bone, onSurfaceVariant = Ink.Ash,
            outline = Ink.Hairline, outlineVariant = Ink.Hairline,
            error = Ink.CrimsonText,
        ),
    ) {
        CompositionLocalProvider(
            LocalContentColor provides Ink.Bone,
            LocalTextStyle provides Type.body,
            LocalIndication provides ripple(color = Ink.Bone),
            LocalTextSelectionColors provides TextSelectionColors(Ink.Gold, Ink.Gold.copy(alpha = .3f)),
            content = content,
        )
    }
}
