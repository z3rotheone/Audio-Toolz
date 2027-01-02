package com.z3rotheone.avt.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.z3rotheone.avt.AppViewModel
import com.z3rotheone.avt.video.Caption
import com.z3rotheone.avt.video.Clip
import com.z3rotheone.avt.video.Shape
import com.z3rotheone.avt.video.VideoEditor
import kotlin.math.roundToInt

// What opens above the timeline for each tool. They all work on the clip under the playhead.

@Composable
fun TrimPanel(ed: VideoEditor) {
    val c = ed.current ?: return
    if (c.photo) {
        SliderRow("Show for", c.end.toFloat(), 0.5f..15f, "${AppViewModel.trimZeros(c.end.toFloat())} s") {
            ed.trim(c.id, 0.0, (it * 2).roundToInt() / 2.0, startMoved = true, nudge = true)
        }
        return
    }
    val into = (ed.position - ed.project.starts[ed.index]) * c.speed
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilledTonalButton(
            { ed.trim(c.id, c.start + into, c.end, true) }, Modifier.weight(1f), enabled = into > Clip.SHORTEST
        ) { Text("Cut before", maxLines = 1) }
        FilledTonalButton(
            { ed.trim(c.id, c.start, c.start + into, false) }, Modifier.weight(1f),
            enabled = c.end - c.start - into > Clip.SHORTEST && into > Clip.SHORTEST
        ) { Text("Cut after", maxLines = 1) }
    }
    Note("Cuts at the line in the middle. You can also drag the white ends of the clip, and they snap to the line.")
    TimeRow("Start", c.start, { ed.trim(c.id, it.coerceAtMost(c.end - Clip.SHORTEST), c.end, true, nudge = true) }) {
        ed.trim(c.id, c.start + into, c.end, true)
    }
    TimeRow("End", c.end, { ed.trim(c.id, c.start, it.coerceAtLeast(c.start + Clip.SHORTEST), false, nudge = true) }) {
        ed.trim(c.id, c.start, c.start + into, false)
    }
}

@Composable
fun SpeedPanel(ed: VideoEditor) {
    val c = ed.current ?: return
    if (c.photo) {
        Note("A photo doesn't move, so it has no speed. Use Trim to set how long it shows.")
        return
    }
    SliderRow("Speed", c.speed, 0.25f..4f, "${AppViewModel.trimZeros(c.speed)}x") {
        ed.changeSpeed((it * 20).roundToInt() / 20f)
    }
    ChoiceStrip(listOf(0.5f, 1f, 1.5f, 2f, 3f, 4f), c.speed, { "${AppViewModel.trimZeros(it)}x" }, onPick = ed::changeSpeed)
}

@Composable
fun VolumePanel(ed: VideoEditor) {
    val p = ed.project
    val c = ed.current ?: return
    if (p.clips.none { it.sound }) {
        Note(if (p.clips.size == 1) "This video has no sound of its own." else "These clips have no sound of their own.")
        return
    }
    SwitchRow("Mute the video", "Turns off the sound it was recorded with", p.mute, ed::mute)
    if (!p.mute) {
        SliderRow("Video volume", p.volume, 0f..1f, percent(p.volume), onChange = ed::changeVolume)
        if (p.clips.size > 1 && c.sound) SwitchRow("Mute only clip ${ed.index + 1}", null, c.mute, ed::muteClip)
    }
}

@Composable
fun MusicPanel(ed: VideoEditor, pickers: Pickers) {
    val p = ed.project
    val s = p.song
    if (s == null) {
        Note("Add a song, a voiceover or any other sound file under the video.")
        FilledTonalButton(pickers.pickSong) {
            Icon(Icons.Rounded.MusicNote, null, Modifier.size(18.dp))
            Text("Choose audio", Modifier.padding(start = 8.dp))
        }
        return
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.MusicNote, null, tint = MaterialTheme.colorScheme.primary)
        Column(
            Modifier
                .weight(1f)
                .padding(start = 12.dp)
        ) {
            Text(
                s.name, style = MaterialTheme.typography.titleSmall,
                maxLines = 1, overflow = TextOverflow.MiddleEllipsis
            )
            Text(
                clock(s.pcm.seconds, false),
                style = MaterialTheme.typography.bodySmall.merge(Digits), color = Toolz.TextDim
            )
        }
        TextButton(pickers.pickSong) { Text("Change") }
        TextButton(ed::removeSong) { Text("Remove") }
    }
    SliderRow("Audio volume", s.volume, 0f..1f, percent(s.volume)) { v -> ed.changeSong("volume") { it.copy(volume = v) } }
    val last = (s.pcm.seconds - 1).coerceAtLeast(0.0).toFloat()
    if (last > 1f) SliderRow("Start the audio at", s.offset.toFloat(), 0f..last, clock(s.offset)) { v ->
        ed.changeSong("offset") { it.copy(offset = (v * 10).roundToInt() / 10.0) }
    }
    if (s.pcm.seconds - s.offset < p.seconds) {
        SwitchRow("Repeat until the video ends", null, s.loop) { on -> ed.changeSong(null) { it.copy(loop = on) } }
    }
    SwitchRow("Fade out at the end", null, s.fadeOut) { on -> ed.changeSong(null) { it.copy(fadeOut = on) } }
}

@Composable
fun FadePanel(ed: VideoEditor) {
    val p = ed.project
    if (p.clips.size > 1) SwitchRow("Fade between clips", null, p.fadeCuts, ed::fadeCuts)
    SwitchRow("Fade in from black", null, p.fadeIn, ed::fadeIn)
    SwitchRow("Fade out to black", null, p.fadeOut, ed::fadeOut)
}

@Composable
fun CanvasPanel(ed: VideoEditor) {
    val p = ed.project
    val c = ed.current ?: return
    ChoiceStrip(Shape.entries, p.shape, { it.label }, onPick = ed::changeShape)
    ChoiceStrip(listOf(false, true), p.fill, { if (it) "Fill the frame" else "Show it all" }, onPick = ed::changeFill)
    Note("Pinch and drag the picture to zoom in or move it.")
    if (c.zoom != 1f || c.panX != 0f || c.panY != 0f) TextButton(ed::resetPlace) { Text("Put it back in the middle") }
}

/** When a caption shows. */
@Composable
fun CaptionTiming(ed: VideoEditor, c: Caption) {
    val p = ed.project
    val whole = c.from == 0.0 && c.to == null
    SwitchRow("Show for the whole video", null, whole) { on ->
        ed.changeCaption(null) {
            if (on) it.copy(from = 0.0, to = null)
            else {
                // Start with a few seconds from the playhead, the usual length for a caption.
                val from = ed.position.coerceAtMost((p.seconds - 1).coerceAtLeast(0.0))
                it.copy(from = from, to = (from + 3).coerceAtMost(p.seconds))
            }
        }
    }
    if (whole) return
    val end = c.to ?: p.seconds
    TimeRow("From", c.from, { v ->
        ed.changeCaption("from") { it.copy(from = v.coerceIn(0.0, (end - 0.2).coerceAtLeast(0.0))) }
    }) { ed.changeCaption(null) { it.copy(from = ed.position.coerceIn(0.0, (end - 0.2).coerceAtLeast(0.0))) } }
    TimeRow("To", end, { v ->
        ed.changeCaption("to") { it.copy(to = v.coerceIn(c.from + 0.2, p.seconds.coerceAtLeast(c.from + 0.2))) }
    }) { ed.changeCaption(null) { it.copy(to = ed.position.coerceAtLeast(c.from + 0.2)) } }
}
