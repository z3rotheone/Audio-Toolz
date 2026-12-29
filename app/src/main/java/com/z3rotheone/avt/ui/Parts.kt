package com.z3rotheone.avt.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/** Rounded dark gray block that groups one set of controls. */
@Composable
fun Panel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(Toolz.Panel)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        content = content
    )
}

/** Pick-one buttons that wrap onto a second line when they need to. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun <T> Choices(options: List<T>, selected: T?, label: (T) -> String, onPick: (T) -> Unit) {
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        options.forEach { o ->
            val on = o == selected
            Box(
                Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (on) MaterialTheme.colorScheme.primary else Toolz.PanelHigh)
                    .clickable(role = Role.RadioButton) { onPick(o) }
                    .semantics { this.selected = on }
                    .heightIn(min = 44.dp)
                    .padding(horizontal = 16.dp, vertical = 11.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    label(o),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (on) MaterialTheme.colorScheme.onPrimary else Toolz.Text
                )
            }
        }
    }
}

/** Pick-one buttons in a single line that scrolls sideways, for where height is tight. */
@Composable
fun <T> ChoiceStrip(options: List<T>, selected: T?, label: (T) -> String, modifier: Modifier = Modifier, onPick: (T) -> Unit) {
    Row(
        modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        options.forEach { o ->
            val on = o == selected
            Box(
                Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (on) MaterialTheme.colorScheme.primary else Toolz.PanelHigh)
                    .clickable(role = Role.RadioButton) { onPick(o) }
                    .semantics { this.selected = on }
                    .heightIn(min = 42.dp)
                    .padding(horizontal = 15.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    label(o), maxLines = 1, softWrap = false,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (on) MaterialTheme.colorScheme.onPrimary else Toolz.Text
                )
            }
        }
    }
}

/** The one button on a screen that finishes the job. Always red, whichever side it is on. */
@Composable
fun MainButton(
    text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    tall: Dp = 54.dp, round: Dp = 16.dp, style: TextStyle = MaterialTheme.typography.titleMedium
) {
    val shape = RoundedCornerShape(round)
    Button(
        onClick,
        modifier
            .heightIn(min = tall)
            .clip(shape)
            .then(if (enabled) Modifier.background(Toolz.RedFill) else Modifier.background(Toolz.PanelHigh)),
        enabled = enabled, shape = shape,
        colors = ButtonDefaults.buttonColors(
            containerColor = Color.Transparent, contentColor = Color.White,
            disabledContainerColor = Color.Transparent, disabledContentColor = Toolz.TextDim
        )
    ) { Text(text, style = style) }
}

@Composable
fun SliderRow(
    title: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    readout: String,
    steps: Int = 0,
    onDone: (() -> Unit)? = null,
    onChange: (Float) -> Unit
) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            Text(
                readout,
                style = MaterialTheme.typography.titleSmall.merge(Digits),
                color = MaterialTheme.colorScheme.onPrimaryContainer
            )
        }
        ToolzSlider(value, range, title, steps, onDone, onChange)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ToolzSlider(
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    name: String,
    steps: Int = 0,
    onDone: (() -> Unit)? = null,
    onChange: (Float) -> Unit
) {
    val v = value.coerceIn(range.start, range.endInclusive)
    val main = MaterialTheme.colorScheme.primary
    if (range.start < 0 && range.endInclusive > 0) {
        Slider(
            value = v, onValueChange = onChange, onValueChangeFinished = onDone, valueRange = range, steps = steps,
            modifier = Modifier.semantics { contentDescription = name },
            colors = SliderDefaults.colors(thumbColor = main),
            track = { MiddleTrack((v - range.start) / (range.endInclusive - range.start), -range.start / (range.endInclusive - range.start), main) }
        )
        return
    }
    Slider(
        value = v,
        onValueChange = onChange,
        onValueChangeFinished = onDone,
        valueRange = range,
        steps = steps,
        modifier = Modifier.semantics { contentDescription = name },
        colors = SliderDefaults.colors(
            thumbColor = MaterialTheme.colorScheme.primary,
            activeTrackColor = MaterialTheme.colorScheme.primary,
            inactiveTrackColor = Toolz.PanelHigh,
            activeTickColor = MaterialTheme.colorScheme.onPrimary,
            inactiveTickColor = Toolz.TextDim
        )
    )
}

/** Name, slider and value on one line, for where height is tight. */
@Composable
fun SlimSlider(
    title: String, value: Float, range: ClosedFloatingPointRange<Float>, readout: String, onChange: (Float) -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(title, Modifier.width(48.dp), style = MaterialTheme.typography.titleSmall, maxLines = 1, softWrap = false)
        Box(Modifier.weight(1f)) { ToolzSlider(value, range, title, onChange = onChange) }
        Text(
            readout, Modifier.width(44.dp), textAlign = TextAlign.End, maxLines = 1, softWrap = false,
            style = MaterialTheme.typography.titleSmall.merge(Digits),
            color = MaterialTheme.colorScheme.onPrimaryContainer
        )
    }
}

/** For sliders that go both ways: filled from zero, so it's plain which way and how far. */
@Composable
private fun MiddleTrack(at: Float, zero: Float, main: Color) = Canvas(
    Modifier
        .fillMaxWidth()
        .height(16.dp)
) {
    val x = size.width * at
    val mid = size.width * zero
    val gap = 8.dp.toPx() // room around the thumb
    val round = CornerRadius(size.height / 2)
    if (x > gap) drawRoundRect(Toolz.PanelHigh, size = Size(x - gap, size.height), cornerRadius = round)
    if (x + gap < size.width) drawRoundRect(
        Toolz.PanelHigh, Offset(x + gap, 0f), Size(size.width - x - gap, size.height), round
    )
    if (x - gap > mid) drawRect(main, Offset(mid, 0f), Size(x - gap - mid, size.height))
    if (x + gap < mid) drawRect(main, Offset(x + gap, 0f), Size(mid - x - gap, size.height))
}

@Composable
fun SwitchRow(title: String, note: String?, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(role = Role.Switch) { onChange(!on) }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            Modifier
                .weight(1f)
                .padding(end = 12.dp)
        ) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            if (note != null) Text(note, style = MaterialTheme.typography.bodySmall, color = Toolz.TextDim)
        }
        Switch(on, onCheckedChange = null)
    }
}

/** A small round button that keeps going while it is held. */
@Composable
fun HoldButton(icon: ImageVector, label: String, modifier: Modifier = Modifier, onStep: () -> Unit) {
    val touch = remember { MutableInteractionSource() }
    val down by touch.collectIsPressedAsState()
    val step by rememberUpdatedState(onStep)
    var repeated by remember { mutableStateOf(false) }
    LaunchedEffect(down) {
        if (down) {
            repeated = false
            delay(450)
            repeated = true
            while (true) {
                step()
                delay(70)
            }
        }
    }
    FilledTonalIconButton(
        onClick = { if (!repeated) step() },
        modifier = modifier.size(44.dp),
        interactionSource = touch,
        colors = IconButtonDefaults.filledTonalIconButtonColors(
            containerColor = Toolz.PanelHigh, contentColor = Toolz.Text
        )
    ) { Icon(icon, label) }
}

/** Minus, big number, plus. */
@Composable
fun Stepper(value: String, unit: String?, less: String, more: String, onLess: () -> Unit, onMore: () -> Unit) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        HoldButton(Icons.Rounded.Remove, less, onStep = onLess)
        Column(
            Modifier.weight(1f),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(value, style = MaterialTheme.typography.displaySmall.merge(Digits), color = MaterialTheme.colorScheme.onPrimaryContainer)
            if (unit != null) Text(
                unit,
                style = MaterialTheme.typography.bodyMedium,
                color = Toolz.TextDim,
                textAlign = TextAlign.Center
            )
        }
        HoldButton(Icons.Rounded.Add, more, onStep = onMore)
    }
}

/** A black icon on a white tile. */
@Composable
fun IconTile(icon: ImageVector, size: Dp) {
    Box(
        Modifier
            .size(size)
            .clip(RoundedCornerShape(size * 0.31f))
            .background(Toolz.ToolFill),
        contentAlignment = Alignment.Center
    ) { Icon(icon, null, Modifier.size(size * 0.56f), tint = Toolz.OnTool) }
}

@Composable
fun NumberDot(text: String) {
    Box(
        Modifier
            .size(28.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.primaryContainer),
        contentAlignment = Alignment.Center
    ) { Text(text, style = MaterialTheme.typography.labelMedium.merge(Digits), color = MaterialTheme.colorScheme.onPrimaryContainer) }
}
