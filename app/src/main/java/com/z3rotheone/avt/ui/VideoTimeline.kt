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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.z3rotheone.avt.AppViewModel
import com.z3rotheone.avt.dsp.Peaks
import com.z3rotheone.avt.video.Clip
import com.z3rotheone.avt.video.Project
import com.z3rotheone.avt.video.Thumbs
import com.z3rotheone.avt.video.VideoEditor
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/** An edge of a clip being dragged: what it will start and end at if let go now. */
private class TrimDrag(val clip: Clip, val left: Boolean, val start: Double, val end: Double)

private enum class Grip { WAIT, LEFT, RIGHT, SCRUB, ZOOM, DONE }

private val EDGE = 22.dp
private val STRIP = 62.dp
private val SONG = 22.dp
private val WORDS = 8.dp
private val GAP = 6.dp

/**
 * The clips in a row, with the attached song and the captions underneath. Tap or drag to move
 * the playhead, drag the purple ends of the current clip to trim it, pinch to zoom.
 */
@Composable
fun VideoTimeline(ed: VideoEditor, modifier: Modifier = Modifier) {
    var from by remember { mutableDoubleStateOf(0.0) }
    var span by remember { mutableDoubleStateOf(Double.MAX_VALUE) }
    var drag by remember { mutableStateOf<TrimDrag?>(null) }
    val measurer = rememberTextMeasurer()
    val p = ed.project

    fun total() = max(0.1, ed.project.seconds)
    fun vis() = min(span, total())
    fun left() = from.coerceIn(0.0, total() - vis())
    fun zoomTo(center: Double, wanted: Double, at: Double) {
        val s = wanted.coerceIn(min(0.5, total()), total())
        span = if (s >= total() * 0.999) Double.MAX_VALUE else s
        from = (center - s * at).coerceIn(0.0, total() - s)
    }

    // While zoomed in, turn the page when the playhead runs off the edge.
    LaunchedEffect(ed.playing) {
        while (ed.playing) {
            withFrameNanos { }
            if (vis() < total() && ed.position !in left()..(left() + vis())) from = ed.position - vis() * 0.05
        }
    }

    val height = STRIP + (if (p.song != null) SONG + GAP else 0.dp) + (if (p.captions.isNotEmpty()) WORDS + GAP else 0.dp)
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(Toolz.Panel)
            .padding(top = 12.dp)
    ) {
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(height)
                .systemGestureExclusion()
                .semantics { contentDescription = "Timeline. Tap to move the playhead." }
                .pointerInput(ed) {
                    val pad = EDGE.toPx()
                    val grab = 26.dp.toPx()
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val w = size.width - pad * 2
                        fun x(t: Double) = (pad + (t - left()) / vis() * w).toFloat()
                        fun time(x: Float) = (left() + (x - pad) / w * vis()).coerceIn(0.0, total())

                        val i = ed.index
                        val c = ed.project.clips.getOrNull(i) ?: return@awaitEachGesture
                        val a = x(ed.project.starts[i])
                        val b = x(ed.project.starts[i] + c.seconds)
                        // The tabs stick out from the clip, so reach a little further that way.
                        val toLeft = abs(a - grab / 4 - down.position.x)
                        val toRight = abs(b + grab / 4 - down.position.x)
                        val near = when {
                            toLeft < grab && toLeft <= toRight -> Grip.LEFT
                            toRight < grab -> Grip.RIGHT
                            else -> null
                        }
                        val perPixel = vis() / w * c.speed
                        var grip = Grip.WAIT

                        while (grip != Grip.DONE) {
                            val e = awaitPointerEvent()
                            val held = e.changes.count { it.pressed }
                            if (held >= 2 && grip != Grip.LEFT && grip != Grip.RIGHT) {
                                if (grip == Grip.SCRUB) ed.scrub(false)
                                grip = Grip.ZOOM
                                val zoom = e.calculateZoom()
                                val cx = e.calculateCentroid(useCurrent = false).x
                                if (cx.isFinite() && zoom > 0f) {
                                    val anchor = left() + (cx - pad) / w * vis()
                                    zoomTo(anchor, vis() / zoom, ((cx + e.calculatePan().x - pad) / w).toDouble())
                                }
                                e.changes.forEach { it.consume() }
                                continue
                            }
                            val f = e.changes.firstOrNull { it.id == down.id }
                            val moved = (f?.position?.x ?: down.position.x) - down.position.x
                            when (grip) {
                                Grip.WAIT -> when {
                                    f == null || f.isConsumed -> grip = Grip.DONE
                                    !f.pressed -> ed.seek(time(f.position.x))
                                    abs(moved) > viewConfiguration.touchSlop -> {
                                        grip = near ?: Grip.SCRUB
                                        if (grip == Grip.SCRUB) ed.scrub(true)
                                    }
                                }
                                Grip.ZOOM -> e.changes.forEach { it.consume() }
                                else -> Unit
                            }
                            if (f != null && f.pressed && (grip == Grip.LEFT || grip == Grip.RIGHT)) {
                                val by = moved * perPixel
                                val (s, n) = when {
                                    // A photo can only get longer or shorter, whichever end you pull.
                                    c.photo -> ed.limits(c, 0.0, if (grip == Grip.LEFT) c.end - by else c.end + by)
                                    grip == Grip.LEFT -> ed.limits(c, min(c.start + by, c.end - Clip.SHORTEST), c.end)
                                    else -> ed.limits(c, c.start, max(c.end + by, c.start + Clip.SHORTEST))
                                }
                                drag = TrimDrag(c, grip == Grip.LEFT, s, n)
                                ed.peekTrim(c, if (grip == Grip.LEFT) s else max(s, n - 0.04))
                                f.consume()
                            }
                            if (f != null && f.pressed && grip == Grip.SCRUB) {
                                ed.seek(time(f.position.x))
                                f.consume()
                            }
                            if (held == 0) {
                                drag?.let { ed.trim(it.clip.id, it.start, it.end, it.left) }
                                drag = null
                                if (grip == Grip.SCRUB) ed.scrub(false)
                                grip = Grip.DONE
                            }
                        }
                    }
                }
        ) {
            strip(p, ed.index, left(), vis(), drag, ed.thumbs, measurer)
            var y = STRIP.toPx() + GAP.toPx()
            if (p.song != null) {
                songLane(p, left(), vis(), y)
                y += SONG.toPx() + GAP.toPx()
            }
            if (p.captions.isNotEmpty()) wordsLane(p, ed.captionId, left(), vis(), y)
            playhead(ed.position, left(), vis())
        }
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val d = drag
            Text(
                when {
                    d != null -> "New length ${clock((d.end - d.start) / d.clip.speed)}"
                    p.clips.size == 1 -> "Drag the purple ends to trim"
                    else -> "Clip ${ed.index + 1} of ${p.clips.size}  ·  ${clock(ed.current?.seconds ?: 0.0)}"
                },
                Modifier.weight(1f),
                style = MaterialTheme.typography.labelMedium.merge(Digits),
                color = if (d != null) Toolz.PurpleSoft else Toolz.TextDim
            )
            IconButton({ zoomTo(ed.position, vis() * 2, 0.5) }, Modifier.size(40.dp), enabled = vis() < total()) {
                Icon(Icons.Rounded.ZoomOut, "Zoom out", Modifier.size(20.dp))
            }
            IconButton({ zoomTo(ed.position, vis() / 2, 0.5) }, Modifier.size(40.dp), enabled = vis() > 0.51) {
                Icon(Icons.Rounded.ZoomIn, "Zoom in", Modifier.size(20.dp))
            }
        }
    }
}

private fun DrawScope.at(t: Double, left: Double, vis: Double): Float {
    val pad = EDGE.toPx()
    return (pad + (t - left) / vis * (size.width - pad * 2)).toFloat()
}

private fun DrawScope.strip(
    p: Project, current: Int, left: Double, vis: Double, drag: TrimDrag?, thumbs: Thumbs, measurer: TextMeasurer
) {
    val tall = STRIP.toPx()
    val gap = if (p.clips.size > 1) 1.dp.toPx() else 0f
    val round = CornerRadius(8.dp.toPx())
    p.clips.forEachIndexed { i, c ->
        val a = at(p.starts[i], left, vis)
        val b = at(p.starts[i] + c.seconds, left, vis)
        if (b < 0 || a > size.width || b - a < 1f) return@forEachIndexed
        val shape = Path().apply { addRoundRect(RoundRect(a + gap, 0f, b - gap, tall, round)) }
        clipPath(shape) {
            drawRect(Toolz.PanelHigh, Offset(a, 0f), Size(b - a, tall))
            val wide = tall * (c.width.toFloat() / c.height).coerceIn(0.45f, 2.4f)
            var x = a + ((max(a, 0f) - a) / wide).toInt() * wide
            while (x < min(b, size.width)) {
                val part = ((x + wide / 2 - a) / (b - a)).coerceIn(0f, 1f)
                thumbs.at(c, c.start + part * (c.end - c.start))?.let {
                    drawImage(
                        it, dstOffset = IntOffset(x.roundToInt(), 0),
                        dstSize = IntSize(wide.roundToInt() + 1, tall.roundToInt())
                    )
                }
                x += wide
            }
            val note = listOfNotNull(
                if (c.speed != 1f) "${AppViewModel.trimZeros(c.speed)}x" else null,
                if (p.mute || c.mute) "Muted" else null
            ).joinToString("  ")
            if (note.isNotEmpty() && b - a > 60.dp.toPx()) {
                val t = measurer.measure(note, TextStyle(Color.White, 11.sp, FontWeight.SemiBold))
                val px = max(a, 0f) + 8.dp.toPx()
                val py = tall - t.size.height - 5.dp.toPx()
                drawRoundRect(
                    Color.Black.copy(alpha = 0.6f), Offset(px - 5.dp.toPx(), py - 1.dp.toPx()),
                    Size(t.size.width + 10.dp.toPx(), t.size.height + 2.dp.toPx()), CornerRadius(5.dp.toPx())
                )
                drawText(t, topLeft = Offset(px, py))
            }
        }
        if (i != current) drawPath(shape, Color.Black.copy(alpha = 0.28f))
    }

    val c = p.clips.getOrNull(current) ?: return
    val a = at(p.starts[current], left, vis)
    val b = at(p.starts[current] + c.seconds, left, vis)
    var l = a
    var r = b
    if (drag != null && drag.clip.id == c.id) {
        val perSecond = (size.width - EDGE.toPx() * 2) / vis / c.speed
        if (drag.left) l = a + ((if (c.photo) c.end - drag.end else drag.start - c.start) * perSecond).toFloat()
        else r = b + ((drag.end - c.end) * perSecond).toFloat()
        // Dark over what will go, purple over what will come back.
        if (l > a) drawRect(Color.Black.copy(alpha = 0.65f), Offset(a, 0f), Size(l - a, tall))
        if (r < b) drawRect(Color.Black.copy(alpha = 0.65f), Offset(r, 0f), Size(b - r, tall))
        if (l < a) drawRect(Toolz.PurpleDeep.copy(alpha = 0.85f), Offset(l, 0f), Size(a - l, tall))
        if (r > b) drawRect(Toolz.PurpleDeep.copy(alpha = 0.85f), Offset(b, 0f), Size(r - b, tall))
    }
    drawRoundRect(Toolz.Purple, Offset(l, 0f), Size(max(1f, r - l), tall), round, Stroke(3.dp.toPx()))
    tab(l, tall, true)
    tab(r, tall, false)
}

private fun DrawScope.tab(x: Float, tall: Float, left: Boolean) {
    val w = 16.dp.toPx()
    val h = 40.dp.toPx()
    val tx = if (left) x - w + 1.5.dp.toPx() else x - 1.5.dp.toPx()
    drawRoundRect(Toolz.Purple, Offset(tx, (tall - h) / 2), Size(w, h), CornerRadius(7.dp.toPx()))
    for (d in intArrayOf(-1, 1)) drawRect(
        Toolz.OnPurple,
        Offset(tx + w / 2 + d * 2.5.dp.toPx() - 0.75.dp.toPx(), tall / 2 - 8.dp.toPx()),
        Size(1.5.dp.toPx(), 16.dp.toPx())
    )
}

private fun DrawScope.songLane(p: Project, left: Double, vis: Double, y: Float) {
    val s = p.song ?: return
    val tall = SONG.toPx()
    val a = at(0.0, left, vis)
    val heard = s.pcm.seconds - s.offset
    val end = if (s.loop) p.seconds else min(p.seconds, heard)
    val b = at(end, left, vis)
    if (b <= a) return
    drawRoundRect(Toolz.PurpleDeep, Offset(a, y), Size(b - a, tall), CornerRadius(6.dp.toPx()))
    if (heard <= 0) return
    val step = 4.dp.toPx()
    var x = max(a, 0f) + step
    while (x < min(b, size.width) - step / 2) {
        val t = left + (x - EDGE.toPx()) / (size.width - EDGE.toPx() * 2) * vis
        val k = ((s.offset + t % heard) * Peaks.PER_SECOND).toInt().coerceIn(0, s.pcm.peaks.size - 1)
        var peak = 0f
        for (j in k..min(k + 6, s.pcm.peaks.size - 1)) peak = max(peak, s.pcm.peaks.peak[j])
        val h = max(1.dp.toPx(), (peak * s.volume).pow(0.7f) * (tall / 2 - 3.dp.toPx()))
        drawRect(Toolz.PurpleSoft, Offset(x, y + tall / 2 - h), Size(2.dp.toPx(), h * 2))
        x += step
    }
}

private fun DrawScope.wordsLane(p: Project, chosen: Long, left: Double, vis: Double, y: Float) {
    for (c in p.captions) {
        val a = at(c.from, left, vis)
        val b = at(min(c.to ?: p.seconds, p.seconds), left, vis)
        if (b > a) drawRoundRect(
            if (c.id == chosen) Toolz.PurpleSoft else Toolz.WaveIdle,
            Offset(a, y), Size(b - a, WORDS.toPx()), CornerRadius(4.dp.toPx())
        )
    }
}

private fun DrawScope.playhead(t: Double, left: Double, vis: Double) {
    if (t < left - 1e-6 || t > left + vis + 1e-6) return
    val x = at(t, left, vis)
    drawRect(Color.Black.copy(alpha = 0.35f), Offset(x - 2.dp.toPx(), 0f), Size(4.dp.toPx(), size.height))
    drawRect(Color.White, Offset(x - 1.dp.toPx(), 0f), Size(2.dp.toPx(), size.height))
    drawCircle(Color.White, 5.dp.toPx(), Offset(x, size.height - 5.dp.toPx()))
}
