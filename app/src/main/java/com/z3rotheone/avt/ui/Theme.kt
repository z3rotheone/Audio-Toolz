package com.z3rotheone.avt.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.z3rotheone.avt.Side

object Toolz {
    val Bg = Color(0xFF1B1B1F)
    val Panel = Color(0xFF26262C)
    val PanelHigh = Color(0xFF33333B)
    val Line = Color(0xFF44444F)
    val Purple = Color(0xFFA974FF)
    val PurpleDeep = Color(0xFF4A2F7A)
    val PurpleSoft = Color(0xFFD9C6FF)
    val OnPurple = Color(0xFF1D0B3A)
    val Text = Color(0xFFF2F0F7)
    val TextDim = Color(0xFFB0ADBC)
    val WaveIdle = Color(0xFF5A5866)
}

/** One side's own colour, for its tools, sliders and picked choices. */
class Tint(val main: Color, val on: Color, val soft: Color, val deep: Color)

/** Audio is purple and video is white. Pics sits in between. */
val Side.tint: Tint
    get() = when (this) {
        Side.AUDIO -> Tint(Toolz.Purple, Toolz.OnPurple, Toolz.PurpleSoft, Toolz.PurpleDeep)
        Side.VIDEO -> Tint(Color.White, Color(0xFF17171B), Color.White, Color(0xFF4D4D57))
        Side.PICS -> Tint(Toolz.PurpleSoft, Toolz.OnPurple, Color(0xFFEADFFF), Color(0xFF4A4163))
    }

private val scheme = darkColorScheme(
    primary = Toolz.Purple,
    onPrimary = Toolz.OnPurple,
    primaryContainer = Toolz.PurpleDeep,
    onPrimaryContainer = Toolz.PurpleSoft,
    secondary = Toolz.PurpleSoft,
    onSecondary = Toolz.OnPurple,
    secondaryContainer = Toolz.PurpleDeep,
    onSecondaryContainer = Toolz.PurpleSoft,
    tertiary = Toolz.Purple,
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
    error = Color(0xFFFF8A9A),
    onError = Color(0xFF3B0010)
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
