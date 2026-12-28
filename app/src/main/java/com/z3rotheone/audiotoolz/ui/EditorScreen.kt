package com.z3rotheone.audiotoolz.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.z3rotheone.audiotoolz.AppViewModel
import com.z3rotheone.audiotoolz.Room
import com.z3rotheone.audiotoolz.SplitMode
import com.z3rotheone.audiotoolz.Tool
import kotlin.math.abs
import kotlin.math.roundToInt

/** The frame every tool shares: title on top, controls in the middle, Save at the bottom. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ToolFrame(
    vm: AppViewModel,
    tool: Tool,
    pickers: Pickers,
    saveLabel: String,
    ready: Boolean,
    content: @Composable ColumnScope.() -> Unit
) {
    var saving by remember { mutableStateOf(false) }
    Scaffold(
        containerColor = Toolz.Bg,
        topBar = {
            TopAppBar(
                title = { Text(tool.title, style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(vm::goHome) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Toolz.Bg)
            )
        },
        bottomBar = {
            if (ready) Box(
                Modifier
                    .fillMaxWidth()
                    .background(Toolz.Bg)
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                Button(
                    onClick = { vm.pause(); saving = true },
                    enabled = vm.canSave,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp),
                    shape = RoundedCornerShape(16.dp)
                ) { Text(saveLabel, style = MaterialTheme.typography.titleMedium) }
            }
        }
    ) { pad ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(pad)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content
        )
    }
    if (saving) SaveSheet(vm, tool, pickers) { saving = false }
}

@Composable
fun EmptyState(text: String, button: String, onPick: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = 72.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        Text(text, style = MaterialTheme.typography.bodyLarge, color = Toolz.TextDim, textAlign = TextAlign.Center)
        Button(onPick, Modifier.height(54.dp), shape = RoundedCornerShape(16.dp)) {
            Text(button, style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
fun EditorScreen(vm: AppViewModel, tool: Tool, pickers: Pickers) {
    val f = vm.file
    val cuts by remember(vm) { derivedStateOf { if (vm.tool == Tool.SPLIT) vm.cuts else emptyList() } }
    val count by remember(vm) { derivedStateOf { if (vm.tool == Tool.SPLIT) vm.pieces.size else 0 } }
    ToolFrame(
        vm, tool, pickers, ready = f != null,
        saveLabel = if (tool == Tool.SPLIT && count > 1) "Save $count pieces" else "Save"
    ) {
        if (f == null) {
            if (tool == Tool.EXTRACT) EmptyState("Pick a video and save just its sound.", "Choose a video") {
                pickers.pickFor(tool)
            } else EmptyState("Pick a song, recording or video to start.", "Choose a file") { pickers.pickFor(tool) }
            return@ToolFrame
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    f.name, style = MaterialTheme.typography.titleSmall,
                    maxLines = 1, overflow = TextOverflow.MiddleEllipsis
                )
                Text(
                    clock(f.clip.seconds, false),
                    style = MaterialTheme.typography.bodySmall.merge(Digits), color = Toolz.TextDim
                )
            }
            TextButton({ pickers.pickFor(tool) }) { Text("Change file") }
        }
        Waveform(
            peaks = f.clip.peaks,
            seconds = f.clip.seconds,
            playing = vm.playing,
            position = { vm.position },
            onSeek = vm::seek,
            selection = when {
                tool == Tool.TRIM ->
                    Selection(vm.trimStart, vm.trimEnd, vm.trimRemove, vm::moveTrimStart, vm::moveTrimEnd)
                tool == Tool.NOISE && vm.noiseManual ->
                    Selection(vm.noiseStart, vm.noiseEnd, false, vm::moveNoiseStart, vm::moveNoiseEnd)
                else -> null
            },
            cuts = cuts,
            onMoveCut = if (tool == Tool.SPLIT && vm.splitMode == SplitMode.MARKS) vm::moveMark else null
        )
        Transport(vm, tool.canCompare)
        when (tool) {
            Tool.TRIM -> TrimPanel(vm)
            Tool.SPLIT -> SplitPanel(vm)
            Tool.PITCH -> PitchPanel(vm)
            Tool.SPEED -> SpeedPanel(vm)
            Tool.REVERB -> ReverbPanel(vm)
            Tool.NOISE -> NoisePanel(vm)
            Tool.EXTRACT -> Panel {
                Text("Ready to save", style = MaterialTheme.typography.titleSmall)
                Text(
                    "Press play to check the sound, then save it as an audio file.",
                    style = MaterialTheme.typography.bodyMedium, color = Toolz.TextDim
                )
            }
            Tool.MERGE -> Unit
        }
    }
}

/** Time, play button, and the original/changed switch. */
@Composable
fun Transport(vm: AppViewModel, compare: Boolean) {
    LaunchedEffect(vm.playing) {
        while (vm.playing) {
            withFrameNanos { }
            vm.syncPosition()
        }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            "${clock(vm.position)} / ${clock(vm.seconds)}",
            Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium.merge(Digits),
            color = Toolz.TextDim
        )
        Box(
            Modifier
                .size(64.dp)
                .clip(CircleShape)
                .background(Toolz.Purple)
                .clickable(role = Role.Button, onClick = vm::togglePlay),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                if (vm.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                if (vm.playing) "Pause" else "Play",
                Modifier.size(36.dp), tint = Toolz.OnPurple
            )
        }
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
            if (compare) Row(
                Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(Toolz.Panel)
            ) {
                Half("Before", vm.hearOriginal) { vm.compare(true) }
                Half("After", !vm.hearOriginal) { vm.compare(false) }
            }
        }
    }
}

@Composable
private fun Half(text: String, on: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (on) Toolz.PurpleDeep else Toolz.Panel)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 14.dp)
    ) {
        Text(
            text, style = MaterialTheme.typography.labelMedium,
            color = if (on) Toolz.PurpleSoft else Toolz.TextDim
        )
    }
}

@Composable
private fun TrimPanel(vm: AppViewModel) {
    Panel {
        Choices(listOf(false, true), vm.trimRemove, { if (it) "Cut this part out" else "Keep this part" }) {
            vm.chooseTrimRemove(it)
        }
        TimeRow("Start", vm.trimStart, vm::moveTrimStart) { vm.moveTrimStart(vm.position) }
        TimeRow("End", vm.trimEnd, vm::moveTrimEnd) { vm.moveTrimEnd(vm.position) }
        Row {
            Text("New length", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            Text(
                clock(vm.trimmedSeconds),
                style = MaterialTheme.typography.titleSmall.merge(Digits), color = Toolz.PurpleSoft
            )
        }
    }
    Panel {
        val top = ((vm.trimEnd - vm.trimStart) / 2).toFloat().coerceIn(0.1f, 10f)
        SliderRow("Fade in", vm.fadeIn, 0f..top, fadeText(vm.fadeIn)) { vm.setFades(it, vm.fadeOut) }
        SliderRow("Fade out", vm.fadeOut, 0f..top, fadeText(vm.fadeOut)) { vm.setFades(vm.fadeIn, it) }
    }
}

private fun fadeText(s: Float) = if (s < 0.05f) "Off" else "${AppViewModel.trimZeros((s * 10).roundToInt() / 10f)} s"

/** Label, nudge buttons around a time you can tap to type, and a "use the playhead" button. */
@Composable
private fun TimeRow(label: String, value: Double, onChange: (Double) -> Unit, onHere: () -> Unit) {
    var typing by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
        HoldButton(Icons.Rounded.Remove, "$label earlier") { onChange(value - 0.1) }
        Text(
            clock(value),
            Modifier
                .clip(RoundedCornerShape(10.dp))
                .clickable(onClickLabel = "Type a time") { typing = true }
                .padding(horizontal = 6.dp, vertical = 12.dp),
            style = MaterialTheme.typography.titleMedium.merge(Digits),
            color = Toolz.PurpleSoft
        )
        HoldButton(Icons.Rounded.Add, "$label later") { onChange(value + 0.1) }
        TextButton(onHere) { Text("Set here") }
    }
    if (typing) TimeDialog(label, value, { typing = false }) {
        onChange(it)
        typing = false
    }
}

@Composable
private fun TimeDialog(label: String, value: Double, onClose: () -> Unit, onSet: (Double) -> Unit) {
    var text by remember { mutableStateOf(clock(value)) }
    val parsed = parseClock(text)
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("$label time") },
        text = {
            OutlinedTextField(
                text, { text = it }, singleLine = true, isError = parsed == null,
                supportingText = { Text("Minutes:seconds, like 1:23.4") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { parsed?.let(onSet) })
            )
        },
        confirmButton = { TextButton({ parsed?.let(onSet) }, enabled = parsed != null) { Text("Set") } },
        dismissButton = { TextButton(onClose) { Text("Cancel") } }
    )
}

@Composable
private fun SplitPanel(vm: AppViewModel) {
    val pieces by remember(vm) { derivedStateOf { if (vm.tool == Tool.SPLIT) vm.pieces else emptyList() } }
    Panel {
        Choices(SplitMode.entries, vm.splitMode, { it.label }, vm::chooseSplit)
        when (vm.splitMode) {
            SplitMode.MARKS -> {
                Text(
                    "Move the white line to where you want a cut, then add it. Drag a cut to move it.",
                    style = MaterialTheme.typography.bodyMedium, color = Toolz.TextDim
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton({ vm.addMark(vm.position) }) { Text("Add cut here") }
                    if (vm.marks.isNotEmpty()) TextButton(vm::clearMarks) { Text("Clear all") }
                }
            }
            SplitMode.PARTS -> Stepper(
                "${vm.splitParts}", "pieces of ${clock(vm.seconds / vm.splitParts)} each",
                "Fewer pieces", "More pieces",
                { if (vm.splitParts > 2) vm.splitParts-- }, { if (vm.splitParts < 100) vm.splitParts++ }
            )
            SplitMode.LENGTH -> {
                val step = if (vm.splitLength >= 120) 30 else if (vm.splitLength >= 30) 10 else 1
                Stepper(
                    clock(vm.splitLength.toDouble(), false), "per piece",
                    "Shorter pieces", "Longer pieces",
                    { vm.splitLength = (vm.splitLength - if (vm.splitLength > 120) 30 else if (vm.splitLength > 30) 10 else 1).coerceAtLeast(1) },
                    { vm.splitLength = (vm.splitLength + step).coerceAtMost(3600) }
                )
            }
            SplitMode.SILENCE -> {
                SliderRow(
                    "Counts as silence", vm.silenceDb, -60f..-20f,
                    when {
                        vm.silenceDb < -47f -> "Very quiet"
                        vm.silenceDb < -34f -> "Quiet"
                        else -> "Fairly quiet"
                    }
                ) { vm.silenceDb = it }
                SliderRow(
                    "Shortest gap", vm.silenceGap, 0.2f..4f,
                    "${AppViewModel.trimZeros((vm.silenceGap * 10).roundToInt() / 10f)} s"
                ) { vm.silenceGap = it }
                if (pieces.size < 2) Text(
                    "No gaps found. Slide “Counts as silence” to the right, or make the gap shorter.",
                    style = MaterialTheme.typography.bodyMedium, color = Toolz.TextDim
                )
            }
        }
    }
    if (pieces.size > 1) Panel {
        Text("${pieces.size} pieces", style = MaterialTheme.typography.titleSmall)
        pieces.take(SHOWN).forEachIndexed { i, (a, b) ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                NumberDot("${i + 1}")
                Text(
                    "${clock(a)} – ${clock(b)}", Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyLarge.merge(Digits)
                )
                IconButton({ vm.playPiece(a, b) }) {
                    Icon(Icons.Rounded.PlayArrow, "Play piece ${i + 1}", tint = Toolz.PurpleSoft)
                }
                if (vm.splitMode == SplitMode.MARKS && i > 0) IconButton({ vm.removeMark(a) }) {
                    Icon(Icons.Rounded.Close, "Remove the cut at ${clock(a)}", tint = Toolz.TextDim)
                }
            }
        }
        if (pieces.size > SHOWN) Text(
            "and ${pieces.size - SHOWN} more",
            style = MaterialTheme.typography.bodyMedium, color = Toolz.TextDim
        )
    }
}

private const val SHOWN = 30

@Composable
private fun PitchPanel(vm: AppViewModel) {
    val s = vm.semitones
    Panel {
        Stepper(
            AppViewModel.signed(s),
            when {
                abs(s) < 0.005f -> "Original pitch"
                abs(abs(s) - 12f) < 0.005f -> if (s > 0) "One octave higher" else "One octave lower"
                else -> "half steps " + if (s > 0) "higher" else "lower"
            },
            "Lower", "Higher", { vm.changePitch(s - 1) }, { vm.changePitch(s + 1) }
        )
        ToolzSlider(s, -12f..12f, "Pitch") { vm.changePitch((it * 2).roundToInt() / 2f) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "The length stays the same.", Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium, color = Toolz.TextDim
            )
            if (abs(s) > 0.005f) TextButton({ vm.changePitch(0f) }) { Text("Reset") }
        }
    }
}

@Composable
private fun SpeedPanel(vm: AppViewModel) {
    val v = vm.speed
    Panel {
        Stepper(
            "${AppViewModel.trimZeros(v)}x", "New length ${clock(vm.seconds / v)}",
            "Slower", "Faster",
            { vm.changeSpeed(((v - 0.05f) * 20).roundToInt() / 20f) },
            { vm.changeSpeed(((v + 0.05f) * 20).roundToInt() / 20f) }
        )
        ToolzSlider(v, 0.25f..3f, "Speed") { vm.changeSpeed((it * 20).roundToInt() / 20f) }
        Choices(listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f), v, { "${AppViewModel.trimZeros(it)}x" }, vm::changeSpeed)
        SwitchRow(
            "Keep the pitch the same",
            "Turn off for a slowed-down or sped-up tape sound", vm.keepPitch, vm::chooseKeepPitch
        )
    }
}

@Composable
private fun ReverbPanel(vm: AppViewModel) {
    val r = vm.reverb
    Panel {
        Choices(Room.entries, vm.room, { it.label }, vm::chooseRoom)
        SliderRow("Amount", r.mix, 0f..1f, percent(r.mix)) { vm.changeReverb(r.copy(mix = it)) }
        SliderRow("Room size", r.size, 0f..1f, percent(r.size)) { vm.changeReverb(r.copy(size = it)) }
        SliderRow("Softness", r.damping, 0f..1f, percent(r.damping)) { vm.changeReverb(r.copy(damping = it)) }
    }
}

@Composable
private fun NoisePanel(vm: AppViewModel) {
    Panel {
        SliderRow("Strength", vm.noiseStrength, 0f..1f, percent(vm.noiseStrength)) { vm.changeNoiseStrength(it) }
        Text(
            "Use just enough. Too much can make voices sound hollow.",
            style = MaterialTheme.typography.bodySmall, color = Toolz.TextDim
        )
        SwitchRow("Cut low rumble", "Wind, traffic and mic bumps", vm.noiseLowCut, vm::chooseNoiseLowCut)
    }
    Panel {
        Text("Where is the noise?", style = MaterialTheme.typography.titleSmall)
        Choices(listOf(false, true), vm.noiseManual, { if (it) "I'll show you" else "Find it for me" }) {
            vm.chooseNoiseManual(it)
        }
        if (vm.noiseManual) Text(
            "Drag the purple handles over a spot with only noise, like a pause between words.",
            style = MaterialTheme.typography.bodyMedium, color = Toolz.TextDim
        )
        if (!vm.noiseReady) Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            Text("Listening for the noise…", style = MaterialTheme.typography.bodyMedium, color = Toolz.TextDim)
        }
    }
}

private fun percent(v: Float) = "${(v * 100).roundToInt()}%"
