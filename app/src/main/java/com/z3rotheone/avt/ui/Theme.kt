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
import com.z3rotheone.avt.Side

object Toolz {
    // Black with a little red in it.
    val Bg = Color(0xFF0A0708)
    val Panel = Color(0xFF1B1214)
    val PanelHigh = Color(0xFF2D1F22)
    val Line = Color(0xFF4B363A)

    // The app's own red.
    val Red = Color(0xFFFF5C65)
    val OnRed = Color(0xFF2A0306)
    val RedDeep = Color(0xFF5A0E17)
    val RedSoft = Color(0xFFFFC9CC)
    val Playhead = Color(0xFFFF3440)

    /** For the buttons that finish a job. White reads well on all of it. */
    val RedFill = Brush.linearGradient(listOf(Color(0xFFE5262F), Color(0xFF8E0A16)))

    /** Behind every screen: red at the top, running down into black. */
    val Backdrop = Brush.verticalGradient(
        0f to Color(0xFF7A0C18), 0.24f to Color(0xFF45070F), 0.6f to Color(0xFF15080A), 1f to Color(0xFF070405)
    )

    // The audio tools are purple.
    val Purple = Color(0xFFA974FF)
    val PurpleDeep = Color(0xFF4A2F7A)
    val PurpleSoft = Color(0xFFD9C6FF)
    val OnPurple = Color(0xFF1D0B3A)

    val Text = Color(0xFFF8F2F3)
    val TextDim = Color(0xFFBBABAE)
    val WaveIdle = Color(0xFF5E5058)
    val Good = Color(0xFF63D98C)
}

/** One side's own colour, for its tools, sliders and picked choices. [fill] is the same as a gradient. */
class Tint(val main: Color, val on: Color, val soft: Color, val deep: Color, val fill: Brush)

private val audio = Tint(
    Toolz.Purple, Toolz.OnPurple, Toolz.PurpleSoft, Toolz.PurpleDeep,
    Brush.linearGradient(listOf(Color(0xFFBF93FF), Color(0xFF8A56F0)))
)
private val video = Tint(
    Color.White, Color(0xFF1A1315), Color.White, Color(0xFF4B4549),
    Brush.linearGradient(listOf(Color.White, Color(0xFFC9C1C4)))
)
private val pics = Tint(
    Toolz.Red, Toolz.OnRed, Toolz.RedSoft, Toolz.RedDeep,
    Brush.linearGradient(listOf(Color(0xFFFF7078), Color(0xFFD92430)))
)

/** Audio tools are purple, video tools are white, and picture tools are the red of the app. */
val Side.tint: Tint
    get() = when (this) {
        Side.AUDIO -> audio
        Side.VIDEO -> video
        Side.PICS -> pics
    }

private val scheme = darkColorScheme(
    primary = Toolz.Red,
    onPrimary = Toolz.OnRed,
    primaryContainer = Toolz.RedDeep,
    onPrimaryContainer = Toolz.RedSoft,
    secondary = Toolz.RedSoft,
    onSecondary = Toolz.OnRed,
    secondaryContainer = Toolz.RedDeep,
    onSecondaryContainer = Toolz.RedSoft,
    tertiary = Toolz.Red,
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
    // Red means AVT here, so trouble is amber.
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

/** Gives everything inside the colour of its side of the app. */
@Composable
fun SideTheme(side: Side, content: @Composable () -> Unit) {
    val t = side.tint
    MaterialTheme(
        colorScheme = scheme.copy(
            primary = t.main, onPrimary = t.on, primaryContainer = t.deep, onPrimaryContainer = t.soft,
            secondary = t.soft, onSecondary = t.on, secondaryContainer = t.deep, onSecondaryContainer = t.soft,
            tertiary = t.main
        ),
        content = content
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
