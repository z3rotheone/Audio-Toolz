package com.z3rotheone.avt.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.CallSplit
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Flip
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Rotate90DegreesCw
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.z3rotheone.avt.AppViewModel
import com.z3rotheone.avt.video.CaptionFont
import com.z3rotheone.avt.video.CaptionStyle
import com.z3rotheone.avt.video.Clip
import com.z3rotheone.avt.video.Look
import com.z3rotheone.avt.video.Shape
import com.z3rotheone.avt.video.Style
import com.z3rotheone.avt.video.VideoEditor
import kotlin.math.abs
import kotlin.math.roundToInt

private fun percent(v: Float) = "${(v * 100).roundToInt()}%"
private fun offset(v: Float) = if (abs(v) < 0.005f) "0" else "${if (v > 0) "+" else "-"}${(abs(v) * 100).roundToInt()}"

@Composable
private fun Note(text: String) =
    Text(text, style = MaterialTheme.typography.bodyMedium, color = Toolz.TextDim)

@Composable
private fun ToolTile(icon: ImageVector, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    Column(
        Modifier
            .width(72.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Toolz.PanelHigh)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        val strength = if (enabled) 1f else 0.38f
        Icon(icon, null, Modifier.size(22.dp), tint = Toolz.PurpleSoft.copy(alpha = strength))
        Text(
            label, style = MaterialTheme.typography.labelMedium, maxLines = 1,
            color = Toolz.Text.copy(alpha = strength)
        )
    }
}

@Composable
fun ClipPanel(ed: VideoEditor) {
    val c = ed.current ?: return
    val many = ed.project.clips.size > 1
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        ToolTile(Icons.AutoMirrored.Rounded.CallSplit, "Split", ed.canSplit, ed::split)
        ToolTile(Icons.Rounded.Delete, "Delete", onClick = ed::delete)
        ToolTile(Icons.Rounded.ContentCopy, "Copy", onClick = ed::duplicate)
        ToolTile(Icons.Rounded.Rotate90DegreesCw, "Rotate", onClick = ed::turn)
        if (many) {
            ToolTile(Icons.AutoMirrored.Rounded.ArrowBack, "Earlier", ed.index > 0) { ed.move(-1) }
            ToolTile(Icons.AutoMirrored.Rounded.ArrowForward, "Later", ed.index < ed.project.clips.lastIndex) { ed.move(1) }
        }
    }
    if (c.photo) Panel {
        SliderRow("Show for", c.end.toFloat(), 0.5f..15f, "${AppViewModel.trimZeros(c.end.toFloat())} s") {
            ed.trim(c.id, 0.0, (it * 2).roundToInt() / 2.0, startMoved = true, nudge = true)
        }
    } else {
        Panel {
            SliderRow("Speed", c.speed, 0.25f..4f, "${AppViewModel.trimZeros(c.speed)}x") {
                ed.changeSpeed((it * 20).roundToInt() / 20f)
            }
            Choices(listOf(0.5f, 1f, 1.5f, 2f, 4f), c.speed, { "${AppViewModel.trimZeros(it)}x" }, ed::changeSpeed)
        }
        Panel {
            val into = (ed.position - ed.project.starts[ed.index]) * c.speed
            TimeRow("Start", c.start, { ed.trim(c.id, it.coerceAtMost(c.end - Clip.SHORTEST), c.end, true, nudge = true) }) {
                ed.trim(c.id, c.start + into, c.end, true)
            }
            TimeRow("End", c.end, { ed.trim(c.id, c.start, it.coerceAtLeast(c.start + Clip.SHORTEST), false, nudge = true) }) {
                ed.trim(c.id, c.start, c.start + into, false)
            }
        }
    }
}

@Composable
fun SoundPanel(ed: VideoEditor, pickers: Pickers) {
    val p = ed.project
    val c = ed.current ?: return
    Panel {
        if (p.clips.none { it.sound }) {
            Note(if (p.clips.size == 1) "This video has no sound of its own." else "These clips have no sound of their own.")
            return@Panel
        }
        SwitchRow("Mute the video", "Turns off the sound it was recorded with", p.mute, ed::mute)
        if (!p.mute) {
            SliderRow("Video volume", p.volume, 0f..1f, percent(p.volume), onChange = ed::changeVolume)
            if (p.clips.size > 1 && c.sound) SwitchRow("Mute only clip ${ed.index + 1}", null, c.mute, ed::muteClip)
        }
    }
    val s = p.song
    Panel {
        if (s == null) {
            Text("Attach audio", style = MaterialTheme.typography.titleSmall)
            Note("Add a song, a voiceover or any other sound file under the video.")
            FilledTonalButton(pickers.pickSong) {
                Icon(Icons.Rounded.MusicNote, null, Modifier.size(18.dp))
                Text("Choose audio", Modifier.padding(start = 8.dp))
            }
            return@Panel
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.MusicNote, null, tint = Toolz.Purple)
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
}

@Composable
fun ShapePanel(ed: VideoEditor) {
    val p = ed.project
    val c = ed.current ?: return
    Panel {
        Choices(Shape.entries, p.shape, { it.label }, ed::changeShape)
        Choices(listOf(false, true), p.fill, { if (it) "Fill the frame" else "Show it all" }, ed::changeFill)
    }
    Panel {
        Note("Pinch and drag the picture to zoom in or move it.")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ToolTile(Icons.Rounded.Rotate90DegreesCw, "Rotate", onClick = ed::turn)
            ToolTile(Icons.Rounded.Flip, "Flip", onClick = ed::flip)
            val touched = c.zoom != 1f || c.panX != 0f || c.panY != 0f || c.turns != 0 || c.flip
            ToolTile(Icons.Rounded.RestartAlt, "Reset", touched, ed::resetPlace)
        }
    }
}

@Composable
fun LookPanel(ed: VideoEditor) {
    val p = ed.project
    val l = p.look
    Panel {
        Choices(Style.entries, l.style, { it.label }) { ed.changeLook(null, l.copy(style = it)) }
    }
    Panel {
        SliderRow("Brightness", l.brightness, -1f..1f, offset(l.brightness)) { ed.changeLook("b", l.copy(brightness = snap(it))) }
        SliderRow("Contrast", l.contrast, -1f..1f, offset(l.contrast)) { ed.changeLook("c", l.copy(contrast = snap(it))) }
        SliderRow("Color", l.color, -1f..1f, offset(l.color)) { ed.changeLook("s", l.copy(color = snap(it))) }
        SliderRow("Warmth", l.warmth, -1f..1f, offset(l.warmth)) { ed.changeLook("w", l.copy(warmth = snap(it))) }
        if (!l.isPlain) TextButton({ ed.changeLook(null, Look()) }) { Text("Reset the look") }
    }
    Panel {
        if (p.clips.size > 1) SwitchRow("Fade between clips", null, p.fadeCuts, ed::fadeCuts)
        SwitchRow("Fade in from black", null, p.fadeIn, ed::fadeIn)
        SwitchRow("Fade out to black", null, p.fadeOut, ed::fadeOut)
    }
}

/** Sticks at zero, so it is easy to put a slider back in the middle. */
private fun snap(v: Float) = if (abs(v) < 0.04f) 0f else v

private val INKS = listOf(
    0xFFFFFFFF, 0xFF111114, 0xFFA974FF, 0xFFFFD84A, 0xFFFF5A5A, 0xFF5BD97B, 0xFF4FB3FF, 0xFFFF8AD0
).map { it.toInt() }

@Composable
fun TextPanel(ed: VideoEditor) {
    val p = ed.project
    val c = ed.caption
    Panel {
        if (p.captions.isEmpty()) Note("Put a title or a caption on the picture.")
        else Choices(p.captions.map { it.id }, ed.captionId, { id ->
            p.captions.first { it.id == id }.text.lineSequence().first().trim().take(16).ifBlank { "Empty" }
        }, ed::selectCaption)
        FilledTonalButton(ed::addCaption) {
            Icon(Icons.Rounded.Add, null, Modifier.size(18.dp))
            Text("Add text", Modifier.padding(start = 8.dp))
        }
    }
    if (c == null) return
    Panel {
        OutlinedTextField(
            c.text, { t -> ed.changeCaption("words") { it.copy(text = t.take(300)) } },
            Modifier.fillMaxWidth(), label = { Text("Text") }, maxLines = 4,
            keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences)
        )
        Note("Drag it on the picture to move it. Pinch to resize it.")
        SliderRow("Size", c.size, 0.03f..0.3f, percent(c.size / 0.3f)) { v -> ed.changeCaption("size") { it.copy(size = v) } }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            INKS.forEachIndexed { i, ink ->
                Box(
                    Modifier
                        .weight(1f)
                        .clip(CircleShape)
                        .clickable(role = Role.RadioButton) { ed.changeCaption(null) { it.copy(color = ink) } }
                        .semantics { contentDescription = "Text color ${i + 1}" }
                        .padding(3.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(Color(ink))
                            .border(1.dp, Toolz.Line, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        if (c.color == ink) Icon(
                            Icons.Rounded.Check, null, Modifier.size(18.dp),
                            tint = if (i == 1) Color.White else Color.Black
                        )
                    }
                }
            }
        }
        Choices(CaptionStyle.entries, c.style, { it.label }) { v -> ed.changeCaption(null) { it.copy(style = v) } }
        Choices(CaptionFont.entries, c.font, { it.label }) { v -> ed.changeCaption(null) { it.copy(font = v) } }
    }
    Panel {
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
        if (!whole) {
            val end = c.to ?: p.seconds
            TimeRow("From", c.from, { v ->
                ed.changeCaption("from") { it.copy(from = v.coerceIn(0.0, (end - 0.2).coerceAtLeast(0.0))) }
            }) { ed.changeCaption(null) { it.copy(from = ed.position.coerceIn(0.0, (end - 0.2).coerceAtLeast(0.0))) } }
            TimeRow("To", end, { v ->
                ed.changeCaption("to") { it.copy(to = v.coerceIn(c.from + 0.2, (p.seconds).coerceAtLeast(c.from + 0.2))) }
            }) { ed.changeCaption(null) { it.copy(to = ed.position.coerceAtLeast(c.from + 0.2)) } }
        }
        TextButton(ed::removeCaption) {
            Icon(Icons.Rounded.Delete, null, Modifier.size(18.dp))
            Text("Delete this text", Modifier.padding(start = 6.dp))
        }
    }
}
