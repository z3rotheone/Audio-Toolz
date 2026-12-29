package com.z3rotheone.avt.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.z3rotheone.avt.video.Crop
import com.z3rotheone.avt.video.CropShape
import com.z3rotheone.avt.video.Grip
import kotlin.math.abs
import kotlin.math.min

/**
 * A crop being chosen. Nothing happens to the picture until it is applied. [aspect] is the
 * width over the height of the whole picture as it is showing, and so is everything in here.
 */
class CropState(start: Crop, val aspect: Float) {
    var crop by mutableStateOf(start)
    var shape by mutableStateOf(CropShape.FREE)
        private set

    /** Width over height as parts of the picture, or null when any shape will do. */
    val lock: Float? get() = if (shape == CropShape.ORIGINAL) 1f else shape.ratio?.let { it / aspect }

    fun pick(s: CropShape) {
        shape = s
        val l = lock ?: return
        crop = if (s == CropShape.ORIGINAL) Crop() else crop.shaped(l)
    }
}

/** The crop frame. [area] is where the whole picture is, in px inside this box. */
@Composable
fun CropBox(state: CropState, area: Rect, modifier: Modifier = Modifier) {
    val now by rememberUpdatedState(area)
    Canvas(
        modifier
            .systemGestureExclusion()
            .semantics { contentDescription = "Crop box. Drag the corners." }
            .pointerInput(state) {
                val reach = 34.dp.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val grip = gripAt(down.position, frame(state.crop, now), reach) ?: return@awaitEachGesture
                    down.consume()
                    val first = state.crop
                    var total = Offset.Zero
                    while (true) {
                        val e = awaitPointerEvent()
                        val f = e.changes.firstOrNull { it.id == down.id } ?: break
                        if (!f.pressed) break
                        total += f.positionChange()
                        f.consume()
                        // Always from where the drag began, so nothing drifts at the edges.
                        state.crop = first.dragged(grip, total.x / now.width, total.y / now.height, state.lock)
                    }
                }
            }
    ) {
        val r = frame(state.crop, area)
        val shade = Color.Black.copy(alpha = 0.62f)
        drawRect(shade, Offset(area.left, area.top), Size(area.width, r.top - area.top))
        drawRect(shade, Offset(area.left, r.bottom), Size(area.width, area.bottom - r.bottom))
        drawRect(shade, Offset(area.left, r.top), Size(r.left - area.left, r.height))
        drawRect(shade, Offset(r.right, r.top), Size(area.right - r.right, r.height))
        for (k in 1..2) {
            val x = r.left + r.width * k / 3
            val y = r.top + r.height * k / 3
            drawLine(Color.White.copy(alpha = 0.35f), Offset(x, r.top), Offset(x, r.bottom), 1.dp.toPx())
            drawLine(Color.White.copy(alpha = 0.35f), Offset(r.left, y), Offset(r.right, y), 1.dp.toPx())
        }
        drawRect(Color.White, Offset(r.left, r.top), Size(r.width, r.height), style = Stroke(1.5.dp.toPx()))
        handles(r)
    }
}

private fun frame(c: Crop, a: Rect) =
    Rect(a.left + c.left * a.width, a.top + c.top * a.height, a.left + c.right * a.width, a.top + c.bottom * a.height)

/** Corners first, then edges, then the middle. A small frame keeps some middle to grab. */
private fun gripAt(p: Offset, r: Rect, reach: Float): Grip? {
    val inX = min(reach, r.width / 3)
    val inY = min(reach, r.height / 3)
    if (p.x < r.left - reach || p.x > r.right + reach || p.y < r.top - reach || p.y > r.bottom + reach) return null
    val x = when {
        p.x < r.left + inX && (p.x <= r.right - inX || abs(p.x - r.left) < abs(p.x - r.right)) -> -1
        p.x > r.right - inX -> 1
        else -> 0
    }
    val y = when {
        p.y < r.top + inY && (p.y <= r.bottom - inY || abs(p.y - r.top) < abs(p.y - r.bottom)) -> -1
        p.y > r.bottom - inY -> 1
        else -> 0
    }
    return Grip.entries.first { it.x == x && it.y == y }
}

private fun DrawScope.handles(r: Rect) {
    val w = 4.dp.toPx()
    val long = min(22.dp.toPx(), min(r.width, r.height) / 3)
    for (sx in intArrayOf(-1, 1)) for (sy in intArrayOf(-1, 1)) {
        val c = Offset(if (sx < 0) r.left else r.right, if (sy < 0) r.top else r.bottom)
        drawLine(Color.White, c, Offset(c.x - sx * long, c.y), w, StrokeCap.Round)
        drawLine(Color.White, c, Offset(c.x, c.y - sy * long), w, StrokeCap.Round)
    }
    val bar = long * 0.7f
    val mx = r.center.x
    val my = r.center.y
    for (x in floatArrayOf(r.left, r.right)) drawLine(Color.White, Offset(x, my - bar / 2), Offset(x, my + bar / 2), w, StrokeCap.Round)
    for (y in floatArrayOf(r.top, r.bottom)) drawLine(Color.White, Offset(mx - bar / 2, y), Offset(mx + bar / 2, y), w, StrokeCap.Round)
}

/** Under the picture while cropping: shapes to pick from, and the way out. */
@Composable
fun CropPanel(state: CropState, size: String, onCancel: () -> Unit, onDone: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
            .background(Toolz.Panel)
            .padding(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onCancel) { Icon(Icons.Rounded.Close, "Cancel crop") }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Crop", style = MaterialTheme.typography.titleMedium)
                Text(size, style = MaterialTheme.typography.bodySmall.merge(Digits), color = Toolz.TextDim)
            }
            IconButton(onDone) { Icon(Icons.Rounded.Check, "Apply crop", tint = MaterialTheme.colorScheme.primary) }
        }
        ChoiceStrip(CropShape.entries, state.shape, { it.label }, Modifier.padding(horizontal = 12.dp, vertical = 6.dp), state::pick)
    }
}
