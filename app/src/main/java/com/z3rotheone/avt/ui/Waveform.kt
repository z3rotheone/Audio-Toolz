package com.z3rotheone.avt.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material.icons.rounded.ZoomOut
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.z3rotheone.avt.dsp.Peaks
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.pow

/** Two draggable edges on the waveform. */
class Selection(
    val start: Double,
    val end: Double,
    /** Highlights what is outside the edges instead: used when cutting a part out. */
    val inverted: Boolean = false,
    val onStart: (Double) -> Unit,
    val onEnd: (Double) -> Unit
)

private enum class Touch { WAIT, HANDLE, SCRUB, ZOOM, DONE }

/**
 * The waveform. Tap or drag to move the playhead, drag the white handles to select,
 * pinch (or use the buttons) to zoom.
 */
@Composable
fun Waveform(
    peaks: Peaks,
    seconds: Double,
    playing: Boolean,
    position: () -> Double,
    onSeek: (Double) -> Unit,
    modifier: Modifier = Modifier,
    selection: Selection? = null,
    cuts: List<Double> = emptyList(),
    onMoveCut: ((Int, Double) -> Unit)? = null
) {
    var from by remember(peaks) { mutableDoubleStateOf(0.0) }
    var to by remember(peaks) { mutableDoubleStateOf(seconds) }
    val sel by rememberUpdatedState(selection)
    val cutList by rememberUpdatedState(cuts)
    val moveCut by rememberUpdatedState(onMoveCut)
    val seek by rememberUpdatedState(onSeek)
    val minSpan = minOf(seconds, 0.5)
    val zoomed = to - from < seconds - 1e-6

    fun show(center: Double, span: Double, at: Double = 0.5) {
        val s = span.coerceIn(minSpan, seconds)
        val a = (center - s * at).coerceIn(0.0, seconds - s)
        from = a
        to = a + s
    }

    // While zoomed in, turn the page when the playhead runs off the edge.
    LaunchedEffect(playing, peaks) {
        while (playing) {
            withFrameNanos { }
            val p = position()
            if (to - from < seconds - 1e-6 && (p > to || p < from)) show(p, to - from, 0.05)
        }
    }

    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(Toolz.Block)
    ) {
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(148.dp)
                .systemGestureExclusion()
                .semantics { contentDescription = "Waveform. Tap to move the playhead." }
                .pointerInput(peaks) {
                    val pad = EDGE.toPx()
                    val grab = 26.dp.toPx()
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val w = size.width - pad * 2
                        fun time(x: Float) =
                            (from + (x - pad) / w * (to - from)).coerceIn(0.0, seconds)
                        fun x(t: Double) = (pad + (t - from) / (to - from) * w).toFloat()

                        // Which handle, if any, is under the finger?
                        var target = -1
                        var reach = grab
                        var offset = 0f
                        fun consider(id: Int, t: Double, bias: Float = 0f) {
                            val px = x(t)
                            if (px < pad - 2f || px > pad + w + 2f) return
                            val d = abs(px + bias - down.position.x)
                            if (d < reach) {
                                reach = d
                                target = id
                                offset = px - down.position.x
                            }
                        }
                        sel?.let {
                            // Nudge the hit areas apart so close handles can both be grabbed.
                            consider(0, it.start, -grab / 4)
                            consider(1, it.end, grab / 4)
                        }
                        if (moveCut != null) cutList.forEachIndexed { i, t -> consider(100 + i, t) }

                        var mode = if (target >= 0) Touch.HANDLE else Touch.WAIT
                        if (mode == Touch.HANDLE) down.consume()
                        while (mode != Touch.DONE) {
                            val e = awaitPointerEvent()
                            val held = e.changes.count { it.pressed }
                            if (held >= 2) {
                                mode = Touch.ZOOM
                                val zoom = e.calculateZoom()
                                val pan = e.calculatePan().x
                                val cx = e.calculateCentroid(useCurrent = false).x
                                if (cx.isFinite() && zoom > 0f) {
                                    val span = to - from
                                    val anchor = from + (cx - pad) / w * span
                                    val next = (span / zoom).coerceIn(minSpan, seconds)
                                    val frac = ((cx + pan - pad) / w).toDouble()
                                    show(anchor, next, frac)
                                }
                                e.changes.forEach { it.consume() }
                                continue
                            }
                            val c = e.changes.firstOrNull { it.id == down.id }
                            when (mode) {
                                Touch.ZOOM -> e.changes.forEach { it.consume() }
                                Touch.WAIT -> if (c == null || c.isConsumed) {
                                    mode = Touch.DONE // the page is scrolling instead
                                } else if (!c.pressed) {
                                    seek(time(c.position.x))
                                } else if (abs(c.position.x - down.position.x) > viewConfiguration.touchSlop) {
                                    mode = Touch.SCRUB
                                }
                                else -> Unit
                            }
                            if (c != null && mode == Touch.HANDLE && c.pressed) {
                                val t = time(c.position.x + offset)
                                when {
                                    target == 0 -> sel?.onStart?.invoke(t)
                                    target == 1 -> sel?.onEnd?.invoke(t)
                                    else -> moveCut?.invoke(target - 100, t)
                                }
                                c.consume()
                            }
                            if (c != null && mode == Touch.SCRUB) {
                                seek(time(c.position.x))
                                c.consume()
                            }
                            if (held == 0) mode = Touch.DONE
                        }
                    }
                }
        ) {
            bars(peaks, seconds, from, to, position(), selection, cuts)
            marks(from, to, position(), selection, cuts, onMoveCut != null)
        }
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                if (zoomed) "${clock(from)} – ${clock(to)}" else "Pinch to zoom",
                style = MaterialTheme.typography.labelMedium.merge(Digits),
                color = Toolz.TextDim
            )
            Spacer(Modifier.weight(1f))
            IconButton({ show(position().coerceIn(from, to), (to - from) * 2) }, enabled = zoomed) {
                Icon(Icons.Rounded.ZoomOut, "Zoom out", Modifier.size(22.dp))
            }
            IconButton({
                val p = position()
                show(if (p in from..to) p else (from + to) / 2, (to - from) / 2)
            }, enabled = to - from > minSpan * 1.01) {
                Icon(Icons.Rounded.ZoomIn, "Zoom in", Modifier.size(22.dp))
            }
        }
    }
}

private val EDGE = 22.dp

private fun DrawScope.bars(
    peaks: Peaks, seconds: Double, from: Double, to: Double, at: Double,
    sel: Selection?, cuts: List<Double>
) {
    if (seconds <= 0 || peaks.size == 0) return
    val pad = EDGE.toPx()
    val w = size.width - pad * 2
    val step = 5.dp.toPx()
    val wide = 3.dp.toPx()
    val n = (w / step).toInt().coerceAtLeast(1)
    val mid = size.height / 2
    val tall = size.height / 2 - 14.dp.toPx()
    val span = to - from
    val round = CornerRadius(wide / 2, wide / 2)
    var cut = 0
    for (i in 0 until n) {
        val t0 = from + span * i / n
        val t1 = from + span * (i + 1) / n
        val a = (t0 * Peaks.PER_SECOND).toInt().coerceIn(0, peaks.size - 1)
        val b = (t1 * Peaks.PER_SECOND).toInt().coerceIn(a, peaks.size - 1)
        var p = 0f
        for (k in a..b) p = max(p, peaks.peak[k])
        // Lifts quiet parts so they are still visible.
        val h = max(wide / 2, p.pow(0.7f) * tall)
        val t = (t0 + t1) / 2
        while (cut < cuts.size && cuts[cut] <= t) cut++
        val inside = sel == null || ((t in sel.start..sel.end) != sel.inverted)
        val color = when {
            !inside -> Toolz.WaveIdle.copy(alpha = 0.55f)
            // Pieces alternate shade so you can see where one ends and the next begins.
            cuts.isNotEmpty() -> if (cut % 2 == 0) Toolz.WaveDone else Toolz.Wave
            t <= at -> Toolz.WaveDone
            else -> Toolz.Wave
        }
        val x = pad + (i + 0.5f) * w / n - wide / 2
        drawRoundRect(color, Offset(x, mid - h), Size(wide, h * 2), round)
    }
}

private fun DrawScope.marks(
    from: Double, to: Double, at: Double, sel: Selection?, cuts: List<Double>, movable: Boolean
) {
    val pad = EDGE.toPx()
    val w = size.width - pad * 2
    fun x(t: Double) = (pad + (t - from) / (to - from) * w).toFloat()
    fun visible(t: Double) = t in (from - 1e-6)..(to + 1e-6)

    sel?.let { s ->
        if (s.inverted) {
            val l = x(s.start.coerceIn(from, to))
            val r = x(s.end.coerceIn(from, to))
            drawRect(Color.Black.copy(alpha = 0.22f), Offset(l, 0f), Size(r - l, size.height))
        }
        if (visible(s.start)) handle(x(s.start), true)
        if (visible(s.end)) handle(x(s.end), false)
    }
    for (c in cuts) if (visible(c)) {
        val cx = x(c)
        drawLine(
            Toolz.TextDim, Offset(cx, 0f), Offset(cx, size.height), 2.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))
        )
        if (movable) drawCircle(Toolz.Main, 8.dp.toPx(), Offset(cx, 10.dp.toPx()))
    }
    if (visible(at)) {
        val px = x(at)
        val stem = Size(2.5.dp.toPx(), size.height - 5.dp.toPx())
        // A dark edge keeps it clear of the white bars around it.
        drawRect(Color.Black.copy(alpha = 0.75f), Offset(px - 3.25.dp.toPx(), 0f), Size(6.5.dp.toPx(), stem.height))
        drawCircle(Color.Black.copy(alpha = 0.75f), 8.dp.toPx(), Offset(px, size.height - 6.5.dp.toPx()))
        drawRect(Toolz.Main, Offset(px - stem.width / 2, 0f), stem)
        drawCircle(Toolz.Main, 6.dp.toPx(), Offset(px, size.height - 6.5.dp.toPx()))
    }
}

private fun DrawScope.handle(x: Float, left: Boolean) {
    val bar = 3.dp.toPx()
    val tabW = 16.dp.toPx()
    val tabH = 44.dp.toPx()
    val r = CornerRadius(7.dp.toPx(), 7.dp.toPx())
    drawRect(Toolz.Main, Offset(x - bar / 2, 0f), Size(bar, size.height))
    val tx = if (left) x - tabW + bar / 2 else x - bar / 2
    drawRoundRect(Toolz.Main, Offset(tx, (size.height - tabH) / 2), Size(tabW, tabH), r)
    val gx = tx + tabW / 2
    for (d in intArrayOf(-1, 1)) {
        drawRect(
            Toolz.OnMain,
            Offset(gx + d * 2.5.dp.toPx() - 0.75.dp.toPx(), size.height / 2 - 8.dp.toPx()),
            Size(1.5.dp.toPx(), 16.dp.toPx())
        )
    }
}
