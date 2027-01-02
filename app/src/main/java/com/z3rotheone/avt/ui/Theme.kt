package com.z3rotheone.avt.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Black, white and the grays between. The only other colours in the app are in your own files. */
object Toolz {
    val Bg = Color(0xFF090909)
    val Panel = Color(0xFF191919)
    val PanelHigh = Color(0xFF313131)
    val Line = Color(0xFF4C4C4C)

    /** Groups of controls that sit straight on the backdrop. See-through, so they show up on any part of it. */
    val Block = Color.White.copy(alpha = 0.09f)

    /** Behind every screen: gray at the top, running down into black. */
    val Backdrop = Brush.verticalGradient(
        0f to Color(0xFF4A4A4C), 0.2f to Color(0xFF272728), 0.55f to Color(0xFF0E0E0E), 1f to Color(0xFF040404)
    )

    // What you press and what is picked.
    val Main = Color.White
    val OnMain = Color(0xFF141414)
    val MainDeep = Color(0xFF4A4A4C)
    val MainFill = Brush.linearGradient(listOf(Color.White, Color(0xFFC6C6C8)))

    // Sound waves: what has played, what is still to come, and what has been left out.
    val WaveDone = Color.White
    val Wave = Color(0xFF979799)
    val WaveIdle = Color(0xFF565658)

    val Text = Color(0xFFF5F5F5)
    val TextDim = Color(0xFFB6B6B8)
}

private val scheme = darkColorScheme(
    primary = Toolz.Main,
    onPrimary = Toolz.OnMain,
    primaryContainer = Toolz.MainDeep,
    onPrimaryContainer = Toolz.Main,
    secondary = Toolz.Main,
    onSecondary = Toolz.OnMain,
    secondaryContainer = Toolz.MainDeep,
    onSecondaryContainer = Toolz.Main,
    tertiary = Toolz.Main,
    background = Toolz.Bg,
    onBackground = Toolz.Text,
    surface = Toolz.Bg,
    onSurface = Toolz.Text,
    surfaceVariant = Toolz.PanelHigh,
    onSurfaceVariant = Toolz.TextDim,
    surfaceContainerLowest = Toolz.Bg,
    surfaceContainerLow = Toolz.Panel,
    surfaceContainer = Toolz.Panel,
    surfaceContainerHigh = Toolz.Panel,
    surfaceContainerHighest = Toolz.PanelHigh,
    outline = Toolz.Line,
    outlineVariant = Toolz.Line,
    // Trouble is the one thing that should stand out from all the black and white.
    error = Color(0xFFFFB45C),
    onError = Color(0xFF331B00)
)

private val type = Typography().run {
    copy(
        headlineMedium = headlineMedium.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
        titleLarge = titleLarge.copy(fontWeight = FontWeight.SemiBold),
        titleMedium = titleMedium.copy(fontWeight = FontWeight.SemiBold),
        labelLarge = labelLarge.copy(fontWeight = FontWeight.SemiBold)
    )
}

/** Digits that all take the same width, so running times don't jiggle. */
val Digits = TextStyle(fontFeatureSettings = "tnum")

@Composable
fun AvtTheme(content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = scheme,
    typography = type,
    shapes = Shapes(
        small = RoundedCornerShape(10.dp),
        medium = RoundedCornerShape(16.dp),
        large = RoundedCornerShape(20.dp),
        extraLarge = RoundedCornerShape(26.dp)
    ),
    content = content
)
