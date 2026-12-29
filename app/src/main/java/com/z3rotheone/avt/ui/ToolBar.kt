package com.z3rotheone.avt.ui

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.z3rotheone.avt.video.Look
import com.z3rotheone.avt.video.Style
import kotlin.math.abs
import kotlin.math.roundToInt

// The pieces the video and photo editors are both built from.

internal fun percent(v: Float) = "${(v * 100).roundToInt()}%"

@Composable
fun Note(text: String) =
    Text(text, style = MaterialTheme.typography.bodyMedium, color = Toolz.TextDim)

/** Back on the left, Save on the right. */
@Composable
fun EditorTop(onBack: () -> Unit, onSave: (() -> Unit)?) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(Toolz.Panel)
                .clickable(role = Role.Button, onClick = onBack),
            contentAlignment = Alignment.Center
        ) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
        Spacer(Modifier.weight(1f))
        if (onSave != null) Button(
            onSave, Modifier.heightIn(min = 44.dp), shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Toolz.Purple, contentColor = Toolz.OnPurple)
        ) { Text("Save", style = MaterialTheme.typography.titleSmall) }
    }
}

/** One tool in a [ToolBar]. */
class ToolItem(val label: String, val icon: ImageVector, val enabled: Boolean = true, val onClick: () -> Unit)

/** A row of tools in the colour of this side of the app. Scrolls sideways when they don't all fit. */
@Composable
fun ToolBar(items: List<ToolItem>) = BoxWithConstraints(Modifier.fillMaxWidth()) {
    Row(
        Modifier
            .horizontalScroll(rememberScrollState())
            .widthIn(min = maxWidth)
            .padding(horizontal = 4.dp),
        horizontalArrangement = Arrangement.SpaceEvenly
    ) {
        items.forEach { t ->
            val strength = if (t.enabled) 1f else 0.35f
            Column(
                Modifier
                    .width(66.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .clickable(enabled = t.enabled, role = Role.Button, onClick = t.onClick)
                    .padding(vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(t.icon, null, Modifier.size(27.dp), tint = MaterialTheme.colorScheme.primary.copy(alpha = strength))
                Text(
                    t.label, style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.5.sp), maxLines = 1,
                    softWrap = false, overflow = TextOverflow.Visible, color = Toolz.TextDim.copy(alpha = strength)
                )
            }
        }
    }
}

/** The controls of one tool, in the place of the tool row. The tick puts the row back. */
@Composable
fun ToolPanel(title: String, onDone: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
            .background(Toolz.Panel)
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, top = 4.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            IconButton(onDone) { Icon(Icons.Rounded.Check, "Done", tint = MaterialTheme.colorScheme.primary) }
        }
        Column(
            Modifier
                .heightIn(max = 236.dp)
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content
        )
    }
}

/** One-tap colour styles, each shown on the picture itself. */
@Composable
fun FilterStrip(look: Look, picture: ImageBitmap?, onPick: (Style) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Style.entries.forEach { s ->
            val on = s == look.style
            Column(
                Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(role = Role.RadioButton) { onPick(s) }
                    .semantics { selected = on },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                val shape = RoundedCornerShape(12.dp)
                Box(
                    Modifier
                        .size(72.dp)
                        .clip(shape)
                        .background(Toolz.PanelHigh)
                        .border(2.5.dp, if (on) MaterialTheme.colorScheme.primary else Color.Transparent, shape)
                ) {
                    if (picture != null) Image(
                        picture, null,
                        Modifier
                            .size(72.dp)
                            .padding(if (on) 4.dp else 0.dp)
                            .clip(RoundedCornerShape(if (on) 9.dp else 12.dp)),
                        contentScale = ContentScale.Crop,
                        colorFilter = remember(s) { ColorFilter.colorMatrix(ColorMatrix(Look(s).forCanvas())) }
                    )
                }
                Text(
                    s.label, style = MaterialTheme.typography.labelMedium, maxLines = 1,
                    color = if (on) MaterialTheme.colorScheme.primary else Toolz.TextDim
                )
            }
        }
    }
}

/** Brightness and the rest. [onChange] gets a name for the slider, so one drag undoes as one step. */
@Composable
fun AdjustSliders(l: Look, onChange: (String?, Look) -> Unit) {
    SliderRow("Brightness", l.brightness, -1f..1f, offset(l.brightness)) { onChange("b", l.copy(brightness = snap(it))) }
    SliderRow("Contrast", l.contrast, -1f..1f, offset(l.contrast)) { onChange("c", l.copy(contrast = snap(it))) }
    SliderRow("Color", l.color, -1f..1f, offset(l.color)) { onChange("s", l.copy(color = snap(it))) }
    SliderRow("Warmth", l.warmth, -1f..1f, offset(l.warmth)) { onChange("w", l.copy(warmth = snap(it))) }
    if (l != Look(l.style)) TextButton({ onChange(null, Look(l.style)) }) { Text("Reset") }
}

private fun offset(v: Float) = if (abs(v) < 0.005f) "0" else "${if (v > 0) "+" else "-"}${(abs(v) * 100).roundToInt()}"

/** Sticks at zero, so it is easy to put a slider back in the middle. */
private fun snap(v: Float) = if (abs(v) < 0.04f) 0f else v

/** Fills in behind the navigation bar or the keyboard, in the colour of whatever is above it. */
@Composable
fun Floor(color: Color) = Spacer(
    Modifier
        .fillMaxWidth()
        .background(color)
        .windowInsetsBottomHeight(WindowInsets.safeDrawing)
)

/** Keeps clear of the camera and the clock, and leaves the bottom to [Floor]. */
@Composable
fun Modifier.topSafe(): Modifier =
    windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))

/** Hides the clock and the navigation bar while this is on screen, and turns the phone if asked to. */
@Composable
fun WholeScreen(sideways: Boolean) {
    val activity = LocalActivity.current ?: return
    DisposableEffect(activity, sideways) {
        val bars = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        bars.hide(WindowInsetsCompat.Type.systemBars())
        val before = activity.requestedOrientation
        if (sideways) activity.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        onDispose {
            bars.show(WindowInsetsCompat.Type.systemBars())
            activity.requestedOrientation = before
        }
    }
}
