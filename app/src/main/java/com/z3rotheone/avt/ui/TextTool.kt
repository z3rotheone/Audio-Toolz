package com.z3rotheone.avt.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.z3rotheone.avt.video.Caption
import com.z3rotheone.avt.video.CaptionFont
import com.z3rotheone.avt.video.CaptionPainter
import com.z3rotheone.avt.video.CaptionStyle
import com.z3rotheone.avt.video.TextHost
import kotlin.math.abs
import kotlin.math.roundToInt

// The text tool, shared by videos and pictures.

private val INKS = listOf(
    0xFFFFFFFF, 0xFF111114, 0xFFA974FF, 0xFFFFD84A, 0xFFFF5A5A, 0xFF5BD97B, 0xFF4FB3FF, 0xFFFF8AD0
).map { it.toInt() }

/** An empty field over the keyboard. What you type shows on the picture straight away. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TypeBar(host: TextHost, onDone: () -> Unit) {
    val c = host.caption ?: return
    val focus = remember { FocusRequester() }
    val keys = LocalSoftwareKeyboardController.current
    // The field keeps its own copy, so the cursor stays put while the picture redraws.
    var value by remember(c.id) { mutableStateOf(TextFieldValue(c.text, TextRange(c.text.length))) }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
            .background(Toolz.Panel)
            .padding(start = 14.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        OutlinedTextField(
            value,
            { v ->
                if (v.text.length <= 300) {
                    value = v
                    if (v.text != host.caption?.text) host.changeCaption("words") { it.copy(text = v.text) }
                }
            },
            Modifier
                .weight(1f)
                .focusRequester(focus)
                .semantics { contentDescription = "Words" },
            placeholder = { Text("Type here") }, maxLines = 3, shape = RoundedCornerShape(14.dp),
            keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences)
        )
        IconButton(onDone) { Icon(Icons.Rounded.Check, "Done typing", tint = MaterialTheme.colorScheme.primary) }
    }
    LaunchedEffect(c.id) {
        focus.requestFocus()
        keys?.show()
    }
    // Putting the keyboard away means the typing is finished.
    val up = WindowInsets.isImeVisible
    var wasUp by remember { mutableStateOf(false) }
    val finish by rememberUpdatedState(onDone)
    LaunchedEffect(up) { if (up) wasUp = true else if (wasUp) finish() }
}

/** How the words look. [timing] adds when they show, for videos. */
@Composable
fun TextPanel(host: TextHost, onType: () -> Unit, timing: (@Composable (Caption) -> Unit)? = null) {
    val c = host.caption
    Row(
        Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        FilledTonalButton({ host.addCaption(); onType() }) {
            Icon(Icons.Rounded.Add, null, Modifier.size(18.dp))
            Text("Add text", Modifier.padding(start = 6.dp))
        }
        if (c != null) {
            TextButton(onType) {
                Icon(Icons.Rounded.Edit, null, Modifier.size(18.dp))
                Text("Change words", Modifier.padding(start = 6.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                IconButton(host::removeCaption) { Icon(Icons.Rounded.Delete, "Delete this text") }
            }
        }
    }
    if (host.captions.size > 1) ChoiceStrip(host.captions.map { it.id }, c?.id, { id ->
        host.captions.firstOrNull { it.id == id }?.text.orEmpty().lineSequence().first().trim().take(16).ifBlank { "Empty" }
    }, onPick = host::selectCaption)
    if (c == null) {
        Note(if (host.captions.isEmpty()) "Put a title or a caption on the picture." else "Tap some words on the picture to change them.")
        return
    }
    Column {
        SlimSlider("Size", c.size, 0.03f..0.4f, percent(c.size / 0.4f)) { v -> host.changeCaption("size") { it.copy(size = v) } }
        SlimSlider("Rotate", c.angle, -180f..180f, "${c.angle.roundToInt()}°") { v ->
            host.changeCaption("angle") { it.copy(angle = turnTo(v)) }
        }
    }
    Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
        INKS.forEachIndexed { i, ink ->
            Box(
                Modifier
                    .clip(CircleShape)
                    .clickable(role = Role.RadioButton) { host.changeCaption(null) { it.copy(color = ink) } }
                    .semantics { contentDescription = "Text color ${i + 1}" }
                    .padding(4.dp)
            ) {
                Box(
                    Modifier
                        .size(32.dp)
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
    ChoiceStrip(CaptionFont.entries, c.font, { it.label }) { v -> host.changeCaption(null) { it.copy(font = v) } }
    ChoiceStrip(CaptionStyle.entries, c.style, { it.label }) { v -> host.changeCaption(null) { it.copy(style = v) } }
    Note("Drag the words on the picture to move them. Pinch to resize.")
    timing?.invoke(c)
}

/** Whole degrees, and a little sticky every 45, so level and upright are easy to hit. */
private fun turnTo(v: Float): Float {
    val near = (v / 45).roundToInt() * 45f
    return if (abs(v - near) < 3) near else v.roundToInt().toFloat()
}

/** Drag words to move them, pinch to resize them, tap to pick them, tap picked ones to retype them. */
suspend fun PointerInputScope.dragWords(host: TextHost, onStart: () -> Unit, onRetype: () -> Unit) = awaitEachGesture {
    val down = awaitFirstDown()
    val w = size.width.toFloat()
    val h = size.height.toFloat()
    val hit = host.captions.lastOrNull {
        (host.isShowing(it) || it.id == host.caption?.id) &&
            CaptionPainter.hit(it, down.position.x, down.position.y, w, h, reach = 18.dp.toPx())
    } ?: return@awaitEachGesture
    val again = hit.id == host.caption?.id
    onStart()
    host.selectCaption(hit.id)
    down.consume()
    var moved = false
    var far = Offset.Zero
    do {
        val e = awaitPointerEvent()
        val pan = e.calculatePan()
        val zoom = e.calculateZoom()
        far += pan
        // A shaky tap is still a tap.
        if (!moved && (far.getDistance() > viewConfiguration.touchSlop || e.changes.size > 1)) moved = true
        if (moved && (pan != Offset.Zero || zoom != 1f)) host.changeCaption("move") {
            it.copy(
                x = (it.x + pan.x / w).coerceIn(0f, 1f),
                y = (it.y + pan.y / h).coerceIn(0f, 1f),
                size = (it.size * zoom).coerceIn(0.03f, 0.4f)
            )
        }
        e.changes.forEach { it.consume() }
    } while (e.changes.any { it.pressed })
    if (!moved && again) onRetype()
}

/** The words on the picture at [p], if there are any showing there. */
fun wordsAt(host: TextHost, p: Offset, w: Float, h: Float): Caption? = host.captions.lastOrNull {
    host.isShowing(it) && it.text.isNotBlank() && CaptionPainter.hit(it, p.x, p.y, w, h)
}

/** Draws the words, and a frame around the ones being worked on. */
fun DrawScope.words(host: TextHost, editing: Boolean, frame: Color) {
    drawIntoCanvas { canvas ->
        host.captions.forEach {
            if (host.isShowing(it) || (editing && it.id == host.caption?.id)) {
                CaptionPainter.draw(canvas.nativeCanvas, it, size.width, size.height)
            }
        }
    }
    if (editing) host.caption?.let {
        val b = CaptionPainter.bounds(it, size.width, size.height)
        val dash = 6.dp.toPx()
        rotate(it.angle, Offset(it.x * size.width, it.y * size.height)) {
            drawRoundRect(
                Color.Black.copy(alpha = 0.5f), Offset(b.left, b.top), Size(b.width(), b.height()),
                CornerRadius(6.dp.toPx()), Stroke(3.dp.toPx())
            )
            drawRoundRect(
                frame, Offset(b.left, b.top), Size(b.width(), b.height()), CornerRadius(6.dp.toPx()),
                Stroke(1.75.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash, dash * 0.7f)))
            )
        }
    }
}
