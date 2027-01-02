package com.z3rotheone.avt.ui

import android.os.Build
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.calculateTargetValue
import androidx.compose.animation.core.tween
import androidx.compose.animation.splineBasedDecay
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.z3rotheone.avt.AppViewModel
import com.z3rotheone.avt.dsp.Peaks
import com.z3rotheone.avt.video.Caption
import com.z3rotheone.avt.video.Clip
import com.z3rotheone.avt.video.Magnet
import com.z3rotheone.avt.video.Project
import com.z3rotheone.avt.video.Thumbs
import com.z3rotheone.avt.video.VideoEditor
import com.z3rotheone.avt.video.Zoom
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/** An edge of a clip being dragged: what the clip will start and end at if let go now. */
private data class TrimDrag(val clip: Clip, val left: Boolean, val start: Double, val end: Double) {
    /** How much later in the video the dragged edge is now than before, in seconds. */
    val moved: Double
        get() = (if (!left) end - clip.end else if (clip.photo) clip.end - end else start - clip.start) / clip.speed
}

private enum class Hold { WAIT, LEFT, RIGHT, SCROLL, ZOOM }

/** Turns times into places. The playhead stays in the middle and the video slides under it. */
private class Place(val middle: Float, val now: Double, val perSecond: Float, val shift: Float) {
    fun x(t: Double): Double = middle + shift + (t - now) * perSecond
    fun t(x: Float): Double = now + (x - shift - middle) / perSecond
}

/** Whatever is moving the strip by itself: a fling, a jump, or an edge settling after a trim. */
private class Motion {
    private var job: Job? = null

    /** True if something was still moving. */
    fun stop(): Boolean {
        val was = job?.isActive == true
        job?.cancel()
        job = null
        return was
    }

    fun run(scope: CoroutineScope, atEnd: () -> Unit = {}, block: suspend () -> Unit) {
        job?.cancel()
        job = scope.launch {
            block()
            atEnd()
        }
    }
}

private val RULER = 20.dp
private val STRIP = 60.dp
private val SONG = 22.dp
private val WORDS = 20.dp
private val GAP = 5.dp
private val ADD = 52.dp
private val MUTE = 76.dp

/** How close the line has to be to a cut, or a white end to the line, to snap to it. */
private val SNAP = 10.dp

/** The same for where a quick swipe comes to rest. */
private val LAND = 32.dp

/** How much of a clip's cut-off part peeks out over its neighbour. Where there is no neighbour it all shows. */
private val PEEK = 44.dp

/** How dark the cut-off parts are. */
private const val CUT = 0.66f

/** Captions sorted into rows, so ones that show at the same time don't cover each other. */
private fun rowsOf(p: Project): List<List<Caption>> {
    val rows = ArrayList<MutableList<Caption>>()
    for (c in p.captions.filter { it.text.isNotBlank() }.sortedBy { it.from }) {
        val row = rows.firstOrNull { r -> r.last().let { (it.to ?: p.seconds) <= c.from + 1e-6 } }
        if (row != null) row += c else if (rows.size < 3) rows += mutableListOf(c) else rows.last() += c
    }
    return rows
}

/**
 * The video as a strip you slide under a fixed playhead. Swipe to move through it, pinch to
 * zoom in down to single frames. Tap a clip to get white ends you can drag to trim it. They stay
 * away until then, so that swiping can't trim anything by accident. [trimming] keeps them out.
 * Swiping snaps to the cuts between clips, and the white ends snap to the playhead. What has been
 * trimmed off stays in sight, darkened, and can be pulled back in.
 */
@Composable
fun VideoTimeline(
    ed: VideoEditor,
    onAdd: () -> Unit,
    onWords: (Long) -> Unit,
    onSong: () -> Unit,
    trimming: Boolean,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val measurer = rememberTextMeasurer(64)
    var drag by remember(ed) { mutableStateOf<TrimDrag?>(null) }
    // How far the strip is from its usual place, in px, while a trim scrolls it or it settles.
    var shift by remember(ed) { mutableFloatStateOf(0f) }
    // The same for the playhead, which stays with its moment while a trim scrolls the strip.
    var lineShift by remember(ed) { mutableFloatStateOf(0f) }
    var snapped by remember(ed) { mutableStateOf(false) }
    // The side being dragged, or dragged last, opens up to show everything that was cut off there.
    var leftSide by remember(ed) { mutableStateOf(false) }
    val spread = animateFloatAsState(if (drag != null) 1f else 0f, tween(220), label = "cut-off parts")
    val motion = remember(ed) { Motion() }
    // The clip that was tapped, for as long as the playhead stays on it.
    var tapped by remember(ed) { mutableLongStateOf(0L) }
    val current by remember(ed) { derivedStateOf { ed.current?.id ?: 0L } }
    val grips = trimming || (tapped != 0L && tapped == current)
    val gripsNow by rememberUpdatedState(grips)
    val trimmingNow by rememberUpdatedState(trimming)
    val pickWords by rememberUpdatedState(onWords)
    val pickSong by rememberUpdatedState(onSong)
    val p = ed.project
    val rows = remember(p.captions, p.seconds) { rowsOf(p) }
    val rowsNow by rememberUpdatedState(rows)
    // The start of the video is where the mute button sits, so it makes way for what was cut off there.
    val leadShown by remember(ed) {
        derivedStateOf {
            val first = ed.project.clips.firstOrNull()
            first != null && first.id == current && (drag?.left == true || (gripsNow && first.before > 0))
        }
    }

    DisposableEffect(ed) { onDispose { ed.scrub(false) } }

    val tall = RULER + STRIP + (if (p.song != null) GAP + SONG else 0.dp) + (GAP + WORDS) * rows.size + 8.dp

    Column(modifier.fillMaxWidth()) {
        BoxWithConstraints(
            Modifier
                .fillMaxWidth()
                .height(tall)
                .clipToBounds()
        ) {
            val screen = maxWidth.value
            val wide = constraints.maxWidth
            val unmeasured by remember(ed) { derivedStateOf { ed.scale == 0f && ed.project.seconds > 0 } }
            LaunchedEffect(ed, screen, unmeasured) { ed.fitScale(screen) }

            Canvas(
                Modifier
                    .fillMaxWidth()
                    .height(tall)
                    .systemGestureExclusion()
                    .semantics {
                        contentDescription = "Timeline. Swipe to move, pinch to zoom."
                        stateDescription = clock(ed.position)
                        progressBarRangeInfo = ProgressBarRangeInfo(
                            ed.position.toFloat(), 0f..max(0.1f, ed.project.seconds.toFloat())
                        )
                        setProgress { ed.seek(it.toDouble()); true }
                    }
                    .pointerInput(ed) {
                        val fling = splineBasedDecay<Float>(this)
                        val strip = RULER.toPx()..(RULER + STRIP).toPx()
                        val reach = 34.dp.toPx()
                        val inside = 9.dp.toPx()
                        val rim = 46.dp.toPx()
                        fun place() = Place(size.width / 2f, ed.position, ed.scale * density, shift)

                        /** The cuts between clips. With its white ends out, a clip's own end is its last frame. */
                        fun cuts(): List<Double> {
                            val p = ed.project
                            val own = if (gripsNow) ed.index + 1 else -1
                            return p.starts.mapIndexedNotNull { n, t -> if (n == 0) null else if (n == own) t - ed.hair else t }
                        }

                        fun buzz() = haptics.performHapticFeedback(
                            if (Build.VERSION.SDK_INT >= 34) HapticFeedbackType.SegmentTick else HapticFeedbackType.TextHandleMove
                        )

                        fun goTo(t: Double) {
                            val from = ed.position
                            val to = t.coerceIn(0.0, ed.project.seconds)
                            ed.scrub(true)
                            motion.run(scope, atEnd = { ed.scrub(false) }) {
                                animate(0f, 1f, animationSpec = tween(240, easing = FastOutSlowInEasing)) { v, _ ->
                                    ed.seek(from + (to - from) * v)
                                }
                            }
                        }

                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            // A finger down stops a fling, the way it does in any list.
                            val stopped = motion.stop()
                            var scrubbing = stopped
                            shift = 0f
                            lineShift = 0f
                            snapped = false
                            val was = place()
                            val i = ed.index
                            val c = ed.project.clips.getOrNull(i) ?: return@awaitEachGesture
                            val a = was.x(ed.project.starts[i])
                            val b = was.x(ed.project.starts[i] + c.seconds)

                            // The white tabs stick out from the clip, so that's where to reach for them.
                            val near = if (!gripsNow || down.position.y !in strip) null else {
                                val l = down.position.x - a
                                val r = down.position.x - b
                                val onLeft = l > -reach && l < inside
                                val onRight = r > -inside && r < reach
                                if (onLeft && (!onRight || abs(l) <= abs(r))) Hold.LEFT else if (onRight) Hold.RIGHT else null
                            }

                            val speed = VelocityTracker()
                            speed.addPointerInputChange(down)
                            var hold = Hold.WAIT
                            var origin = down.position.x
                            var from = ed.position
                            var last = down.position.x
                            var extra = 0f // how far the strip has scrolled by itself during a trim
                            var magnet = Magnet(0.0, emptyList(), 0.0)
                            val reachOut = SNAP.toPx() / was.perSecond.toDouble()

                            fun trimAt(x: Float): TrimDrag {
                                val left = hold == Hold.LEFT
                                val edge = ed.project.starts[i] + if (left) 0.0 else c.seconds
                                val by = (magnet.pull(edge + (x - origin + extra) / was.perSecond) - edge) * c.speed
                                val (s, n) = when {
                                    // A photo can only get longer or shorter, whichever end you pull.
                                    c.photo -> ed.limits(c, 0.0, if (left) c.end - by else c.end + by)
                                    left -> ed.limits(c, min(c.start + by, c.end - Clip.SHORTEST), c.end)
                                    else -> ed.limits(c, c.start, max(c.end + by, c.start + Clip.SHORTEST))
                                }
                                return TrimDrag(c, left, s, n)
                            }

                            fun show(d: TrimDrag) {
                                drag = d
                                leftSide = d.left
                                shift = -extra
                                lineShift = -extra
                                snapped = magnet.held != null
                                if (magnet.caught) buzz()
                                ed.peekTrim(c, if (d.left) d.start else max(d.start, d.end - 0.04))
                            }

                            while (true) {
                                val trimming = hold == Hold.LEFT || hold == Hold.RIGHT
                                val push = if (!trimming) 0f
                                else if (last > size.width - rim && last > origin) (last - (size.width - rim)) / rim
                                else if (last < rim && last < origin) (last - rim) / rim else 0f
                                // Held against the side of the screen, the strip keeps coming.
                                val e = if (push != 0f) withTimeoutOrNull(16) { awaitPointerEvent() } else awaitPointerEvent()
                                if (e == null) {
                                    val before = extra
                                    extra += push * 11.dp.toPx()
                                    val d = trimAt(last)
                                    if (d == drag) extra = before else show(d)
                                    continue
                                }
                                val held = e.changes.count { it.pressed }
                                val f = e.changes.firstOrNull { it.id == down.id }

                                if (held >= 2 && !trimming) {
                                    hold = Hold.ZOOM
                                    val z = e.calculateZoom()
                                    // Zooms around the playhead, so the spot you are cutting at stays put.
                                    if (z > 0f && z != 1f) ed.zoomBy(z, size.width / density)
                                    e.changes.forEach { it.consume() }
                                    continue
                                }
                                if (hold == Hold.ZOOM) {
                                    e.changes.forEach { it.consume() }
                                    if (held == 0) break
                                    continue
                                }
                                if (f == null || (hold == Hold.WAIT && f.isConsumed)) break
                                speed.addPointerInputChange(f)
                                last = f.position.x

                                if (f.pressed) {
                                    val moved = f.position.x - down.position.x
                                    if (hold == Hold.WAIT && abs(moved) > viewConfiguration.touchSlop) {
                                        // Start from here, so the strip doesn't jump by the first bit of movement.
                                        origin = f.position.x
                                        hold = near ?: Hold.SCROLL
                                        if (hold == Hold.SCROLL) {
                                            ed.scrub(true)
                                            scrubbing = true
                                            from = ed.position
                                            magnet = Magnet(from, cuts(), reachOut)
                                        } else {
                                            magnet = Magnet(
                                                ed.project.starts[i] + if (hold == Hold.LEFT) 0.0 else c.seconds,
                                                listOf(ed.position), reachOut
                                            )
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        }
                                    }
                                    when (hold) {
                                        Hold.SCROLL -> {
                                            ed.seek(magnet.pull(from - (f.position.x - origin) / was.perSecond))
                                            snapped = magnet.held != null
                                            if (magnet.caught) buzz()
                                            f.consume()
                                        }
                                        Hold.LEFT, Hold.RIGHT -> {
                                            show(trimAt(f.position.x))
                                            f.consume()
                                        }
                                        else -> Unit
                                    }
                                    continue
                                }

                                // Let go.
                                snapped = false
                                when (hold) {
                                    Hold.WAIT -> if (!stopped) {
                                        val y = down.position.y
                                        val song = strip.endInclusive + GAP.toPx()
                                        val words = song + if (ed.project.song != null) (SONG + GAP).toPx() else 0f
                                        val t = was.t(down.position.x)
                                        if (y < song) {
                                            val n = ed.project.indexAt(t)
                                            val hit = ed.project.clips.getOrNull(n)?.takeIf { t >= 0 && t <= ed.project.seconds }
                                            val end = ed.project.clips.last()
                                            when {
                                                // The darkened part after the end: out with the white ends, to pull it back in.
                                                t > ed.project.seconds && t < ed.project.seconds + end.after -> {
                                                    tapped = end.id
                                                    goTo(ed.project.seconds)
                                                }
                                                hit == null -> tapped = 0L
                                                n != i || trimmingNow -> {
                                                    tapped = hit.id
                                                    goTo(t)
                                                }
                                                else -> tapped = if (tapped == hit.id) 0L else hit.id
                                            }
                                        } else if (y < words) pickSong()
                                        else rowsNow.getOrNull(((y - words) / (GAP + WORDS).toPx()).toInt())
                                            ?.firstOrNull { t >= it.from && t <= (it.to ?: ed.project.seconds) }
                                            ?.let { pickWords(it.id) }
                                    }
                                    Hold.SCROLL -> {
                                        val v = speed.calculateVelocity().x
                                        if (abs(v) > 160.dp.toPx()) {
                                            scrubbing = false // the fling turns it off when it ends
                                            val start = ed.position
                                            val per = was.perSecond
                                            val glide = fling.calculateTargetValue(0f, v)
                                            val rest = Magnet.land(start, start - glide / per, cuts(), LAND.toPx() / per.toDouble())
                                            // Stretched or shortened a little to come to rest right on a cut.
                                            val fit = if (rest == null) 1.0 else (start - rest) * per / glide
                                            motion.run(scope, atEnd = {
                                                if (rest != null) {
                                                    ed.seek(rest)
                                                    buzz()
                                                }
                                                ed.scrub(false)
                                            }) {
                                                AnimationState(0f, v).animateDecay(fling) {
                                                    val want = start - value * fit / per
                                                    ed.seek(want)
                                                    if (want < 0 || want > ed.project.seconds) cancelAnimation()
                                                }
                                            }
                                        }
                                    }
                                    Hold.LEFT, Hold.RIGHT -> drag?.let { d ->
                                        val edge = (if (d.left) a else b) + d.moved * was.perSecond - extra
                                        drag = null
                                        ed.trim(c.id, d.start, d.end, d.left)
                                        // The edge stays under the finger, then slides to the playhead.
                                        shift = 0f
                                        val n = ed.project.clips.indexOfFirst { it.id == c.id }
                                        if (n >= 0) {
                                            val t = ed.project.starts[n] + if (d.left) 0.0 else ed.project.clips[n].seconds
                                            shift = (edge - place().x(t)).toFloat()
                                            val off = shift
                                            val lineOff = lineShift
                                            motion.run(scope) {
                                                animate(1f, 0f, animationSpec = tween(260, easing = FastOutSlowInEasing)) { v, _ ->
                                                    shift = off * v
                                                    lineShift = lineOff * v
                                                }
                                            }
                                        } else lineShift = 0f
                                    }
                                    Hold.ZOOM -> Unit
                                }
                                break
                            }
                            // Never leave a half-finished trim behind if the touch was taken away.
                            drag?.let {
                                drag = null
                                shift = 0f
                                lineShift = 0f
                                ed.trim(c.id, c.start, c.end, true)
                            }
                            snapped = false
                            if (scrubbing) ed.scrub(false)
                        }
                    }
            ) {
                if (ed.scale <= 0f) return@Canvas
                val q = Place(size.width / 2, ed.position, ed.scale * density, shift)
                ruler(q, p.seconds, ed.scale, measurer)
                strip(p, ed.index, q, grips, drag, leftSide, spread.value, ed.thumbs, measurer)
                var y = (RULER + STRIP + GAP).toPx()
                if (p.song != null) {
                    songLane(p, q, y)
                    y += (SONG + GAP).toPx()
                }
                for (r in rows) {
                    wordsLane(r, p.seconds, ed.captionId, q, y, measurer)
                    y += (WORDS + GAP).toPx()
                }
                playhead(lineShift, snapped)
            }

            // Sits in front of the first clip and slides away with it.
            if (!leadShown && p.clips.any { it.sound }) Column(
                Modifier
                    .offset {
                        val zero = wide / 2f + shift - ed.position * ed.scale * density
                        IntOffset((zero - (MUTE + 20.dp).toPx()).roundToInt(), RULER.roundToPx())
                    }
                    .width(MUTE)
                    .height(STRIP)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(role = Role.Button) { ed.mute(!p.mute) },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(
                    if (p.mute) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                    null, Modifier.size(22.dp)
                )
                Text(
                    if (p.mute) "Unmute clip audio" else "Mute clip audio",
                    style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center, maxLines = 2
                )
            }

            // The strip fades out under the add button.
            Box(
                Modifier
                    .offset(y = RULER)
                    .width(ADD + 26.dp)
                    .height(STRIP)
                    .background(Brush.horizontalGradient(0f to Toolz.Bg, 0.62f to Toolz.Bg.copy(alpha = 0.85f), 1f to Color.Transparent)),
                contentAlignment = Alignment.CenterStart
            ) {
                Box(
                    Modifier
                        .padding(start = 12.dp)
                        .size(ADD)
                        .clip(CircleShape)
                        .background(Toolz.MainFill)
                        .clickable(role = Role.Button, onClick = onAdd),
                    contentAlignment = Alignment.Center
                ) { Icon(Icons.Rounded.Add, "Add clip", Modifier.size(30.dp), tint = Toolz.OnMain) }
            }
        }
        Clocks(ed, grips, drag)
    }
}

/** The playhead's time under the playhead, the total on the right, and what to try next on the left. */
@Composable
private fun Clocks(ed: VideoEditor, grips: Boolean, drag: TrimDrag?) {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 2.dp)
    ) {
        Text(
            when {
                drag != null -> "New length ${fineClock((drag.end - drag.start) / drag.clip.speed)}"
                ed.scale >= 150f -> fineClock(ed.position)
                else -> clock(ed.position)
            },
            Modifier.align(Alignment.Center),
            style = MaterialTheme.typography.labelLarge.merge(Digits),
            color = Toolz.Text
        )
        val hint = if (grips) "Drag the white ends" else if (!ed.zoomed) "Pinch to zoom" else null
        if (drag == null && hint != null) Text(
            hint, Modifier.align(Alignment.CenterStart),
            style = MaterialTheme.typography.labelMedium, color = Toolz.TextDim
        )
        if (drag == null) Text(
            "Total ${clock(ed.project.seconds)}", Modifier.align(Alignment.CenterEnd),
            style = MaterialTheme.typography.labelMedium.merge(Digits), color = Toolz.TextDim
        )
    }
}

private fun DrawScope.ruler(q: Place, total: Double, scale: Float, measurer: TextMeasurer) {
    val step = Zoom.step(scale)
    val first = max(0, floor(q.t(0f) / step).toInt() - 1)
    val last = min(ceil(total / step).toInt(), ceil(q.t(size.width) / step).toInt() + 1)
    val style = TextStyle(Toolz.TextDim, 10.sp, fontFeatureSettings = "tnum")
    val dots = (RULER / 2).toPx()
    for (n in first..last) {
        val t = n * step
        if (t <= total + 1e-6) {
            val label = measurer.measure(clock(t, tenths = step < 1), style)
            drawText(label, topLeft = Offset((q.x(t) - label.size.width / 2).toFloat(), dots - label.size.height / 2))
        }
        for (k in 1..4) {
            val d = t + step * k / 5
            if (d < total) drawCircle(Toolz.Line, 1.dp.toPx(), Offset(q.x(d).toFloat(), dots))
        }
    }
}

/**
 * Fills [from]..[to] on the strip with pictures of a clip whose first kept moment is at [a]. They
 * are pinned to times in the source, so they stay where they are while the clip's ends move over
 * them. No picture shows a moment outside [lo]..[hi].
 */
private fun DrawScope.frames(c: Clip, q: Place, a: Double, from: Double, to: Double, lo: Double, hi: Double, thumbs: Thumbs) {
    val top = RULER.toPx()
    val tall = STRIP.toPx()
    val per = q.perSecond / c.speed // px for a second of the source
    val wide = (tall * (c.width.toFloat() / c.height).coerceIn(0.45f, 2.4f)).toDouble()
    val zero = a - c.start * per
    val left = max(from, 0.0)
    val right = min(to, size.width.toDouble())
    if (right <= left) return
    clipRect(left.toFloat(), top, right.toFloat(), top + tall) {
        var n = floor((left - zero) / wide).toLong()
        while (true) {
            val x = zero + n * wide
            if (x >= right) break
            thumbs.at(c, ((n + 0.5) * wide / per).coerceIn(lo, max(lo, hi)), wide / per)?.let {
                drawImage(
                    it, dstOffset = IntOffset(floor(x).toInt(), top.roundToInt()),
                    dstSize = IntSize(ceil(wide).toInt() + 1, tall.roundToInt())
                )
            }
            n++
        }
    }
}

private fun DrawScope.strip(
    p: Project, current: Int, q: Place, grips: Boolean, drag: TrimDrag?, leftSide: Boolean, spread: Float,
    thumbs: Thumbs, measurer: TextMeasurer
) {
    val top = RULER.toPx()
    val tall = STRIP.toPx()
    val gap = if (p.clips.size > 1) 1.dp.toPx() else 0f
    val out = 60.dp.toPx() // far enough past the screen that nothing drawn there can be seen
    val round = CornerRadius(7.dp.toPx())

    fun rounded(from: Double, to: Double) = Path().apply {
        addRoundRect(RoundRect(max(from, -out.toDouble()).toFloat(), top, min(to, (size.width + out).toDouble()).toFloat(), top + tall, round))
    }

    /** What was cut off a clip, darkened: [before] px of it ahead of the start, [after] px past the end. */
    fun cutOff(c: Clip, a: Double, b: Double, before: Double, after: Double) {
        fun part(from: Double, to: Double, lo: Double, hi: Double) {
            val l = max(from, 0.0).toFloat()
            val w = min(to, size.width.toDouble()).toFloat() - l
            if (to - from < 1 || w <= 0) return
            drawRect(Toolz.PanelHigh, Offset(l, top), Size(w, tall))
            frames(c, q, a, from, to, lo, hi, thumbs)
            drawRect(Color.Black.copy(alpha = CUT), Offset(l, top), Size(w, tall))
        }
        // Round on the outside only.
        if (before > 0) clipPath(rounded(a - before, a + round.x)) { part(a - before, a, 0.0, c.start) }
        if (after > 0) clipPath(rounded(b - round.x, b + after)) { part(b, b + after, c.end, c.length) }
    }

    // After the last clip there is room for all of it, so it always shows.
    p.clips.lastOrNull()?.let { c ->
        val a = q.x(p.starts.last())
        cutOff(c, a, a + c.seconds * q.perSecond, 0.0, c.after * q.perSecond)
    }

    p.clips.forEachIndexed { i, c ->
        val a = q.x(p.starts[i])
        val b = q.x(p.starts[i] + c.seconds)
        if (b < 0 || a > size.width || b - a < 1) return@forEachIndexed
        val shape = rounded(a + gap, b - gap)
        clipPath(shape) {
            drawRect(Toolz.PanelHigh, Offset(0f, top), Size(size.width, tall))
            frames(c, q, a, a, b, c.start, c.end, thumbs)
            val note = listOfNotNull(
                if (c.speed != 1f) "${AppViewModel.trimZeros(c.speed)}x" else null,
                if (!p.mute && c.mute) "Muted" else null
            ).joinToString("  ")
            if (note.isNotEmpty() && b - a > 60.dp.toPx()) {
                val t = measurer.measure(note, TextStyle(Color.White, 11.sp, FontWeight.SemiBold))
                val px = max(a, 0.0).toFloat() + 8.dp.toPx()
                val py = top + tall - t.size.height - 5.dp.toPx()
                drawRoundRect(
                    Color.Black.copy(alpha = 0.6f), Offset(px - 5.dp.toPx(), py - 1.dp.toPx()),
                    Size(t.size.width + 10.dp.toPx(), t.size.height + 2.dp.toPx()), CornerRadius(5.dp.toPx())
                )
                drawText(t, topLeft = Offset(px, py))
            }
        }
        if (i != current) drawPath(shape, Color.Black.copy(alpha = 0.34f))
    }

    val c = p.clips.getOrNull(current) ?: return
    val a = q.x(p.starts[current])
    val b = q.x(p.starts[current] + c.seconds)
    val moving = drag?.takeIf { it.clip.id == c.id }
    val by = if (moving == null) 0.0 else moving.moved * q.perSecond
    val l = if (moving?.left == true) a + by else a
    val r = if (moving?.left == false) b + by else b

    if (grips || moving != null) {
        // Between two clips only a little of it peeks out over the neighbour, until that end is dragged.
        fun shown(all: Double, left: Boolean, free: Boolean): Double {
            val most = min(all * q.perSecond, size.width * 1.5)
            val rest = if (free) most else min(most, PEEK.toPx().toDouble())
            return if (left == leftSide) rest + (most - rest) * spread else rest
        }
        val end = current == p.clips.lastIndex
        cutOff(c, a, b, shown(c.before, left = true, free = current == 0), if (end) 0.0 else shown(c.after, left = false, free = false))
    }
    if (moving != null) {
        fun shade(from: Double, to: Double) {
            if (to > from) drawRect(Color.Black.copy(alpha = CUT), Offset(from.toFloat(), top), Size((to - from).toFloat(), tall))
        }
        if (moving.clip.photo) {
            // A photo has nothing cut off to show, so a longer one is simply more of the same picture.
            frames(c, q, a, l, a, 0.0, 0.0, thumbs)
            frames(c, q, a, b, r, 0.0, 0.0, thumbs)
        } else {
            // What is coming back lights up again.
            frames(c, q, a, l, a, moving.start, c.start, thumbs)
            frames(c, q, a, b, r, c.end, moving.end, thumbs)
        }
        // What will go turns dark.
        shade(a, l)
        shade(r, b)
    }
    val le = max(l, -out.toDouble()).toFloat()
    val re = min(r, (size.width + out).toDouble()).toFloat()
    if (re <= le) return
    val line = if (grips) 2.5.dp.toPx() else 1.5.dp.toPx()
    drawRoundRect(
        Color.White, Offset(le + line / 2, top + line / 2), Size(max(1f, re - le - line), tall - line), round, Stroke(line)
    )
    if (!grips) return
    tab(le, top, tall, true)
    tab(re, top, tall, false)
}

/** The white grip at the end of the current clip. */
private fun DrawScope.tab(x: Float, top: Float, tall: Float, left: Boolean) {
    val w = 15.dp.toPx()
    val tx = if (left) x - w + 1.dp.toPx() else x - 1.dp.toPx()
    val r = CornerRadius(7.dp.toPx())
    val none = CornerRadius.Zero
    val shape = Path().apply {
        addRoundRect(
            RoundRect(
                tx, top, tx + w, top + tall,
                topLeftCornerRadius = if (left) r else none, bottomLeftCornerRadius = if (left) r else none,
                topRightCornerRadius = if (left) none else r, bottomRightCornerRadius = if (left) none else r
            )
        )
    }
    drawPath(shape, Color.White)
    drawRoundRect(
        Toolz.MainDeep, Offset(tx + w / 2 - 1.25.dp.toPx(), top + tall / 2 - 9.dp.toPx()),
        Size(2.5.dp.toPx(), 18.dp.toPx()), CornerRadius(1.25.dp.toPx())
    )
}

private fun DrawScope.songLane(p: Project, q: Place, y: Float) {
    val s = p.song ?: return
    val tall = SONG.toPx()
    val heard = s.pcm.seconds - s.offset
    val a = q.x(0.0)
    val b = q.x(if (s.loop) p.seconds else min(p.seconds, heard))
    if (b <= a || b < 0 || a > size.width) return
    val from = max(a, -20.0).toFloat()
    val to = min(b, size.width + 20.0).toFloat()
    drawRoundRect(Toolz.PanelHigh, Offset(from, y), Size(to - from, tall), CornerRadius(6.dp.toPx()))
    if (heard <= 0) return
    // Bars are pinned to times, not to the screen, so they slide along with the strip.
    val step = 4.dp.toPx().toDouble() / q.perSecond
    var n = ceil(max(0.0, q.t(0f)) / step).toLong()
    while (true) {
        val t = n * step
        val x = q.x(t).toFloat()
        if (x > min(to, size.width) - 2.dp.toPx()) break
        val k = ((s.offset + t % heard) * Peaks.PER_SECOND).toInt().coerceIn(0, s.pcm.peaks.size - 1)
        val span = max(1, (step * Peaks.PER_SECOND).toInt()).coerceAtMost(40)
        var peak = 0f
        for (j in k..min(k + span, s.pcm.peaks.size - 1)) peak = max(peak, s.pcm.peaks.peak[j])
        val h = max(1.dp.toPx(), (peak * s.volume).pow(0.7f) * (tall / 2 - 3.dp.toPx()))
        if (x > from + 2.dp.toPx()) drawRect(Toolz.Main, Offset(x, y + tall / 2 - h), Size(2.dp.toPx(), h * 2))
        n++
    }
}

private fun DrawScope.wordsLane(row: List<Caption>, total: Double, chosen: Long, q: Place, y: Float, measurer: TextMeasurer) {
    val tall = WORDS.toPx()
    for (c in row) {
        val a = q.x(c.from)
        val b = q.x(min(c.to ?: total, total))
        if (b <= a || b < 0 || a > size.width) continue
        val from = max(a, -20.0).toFloat()
        val to = min(b, size.width + 20.0).toFloat()
        val on = c.id == chosen
        drawRoundRect(
            if (on) Color.White else Toolz.MainDeep, Offset(from, y), Size(to - from - 1.dp.toPx(), tall),
            CornerRadius(6.dp.toPx())
        )
        val room = (to - max(from, 0f) - 12.dp.toPx()).toInt()
        if (room > 14.dp.toPx()) {
            val t = measurer.measure(
                c.text.replace('\n', ' ').take(60), TextStyle(if (on) Toolz.OnMain else Color.White, 11.sp),
                overflow = TextOverflow.Ellipsis, maxLines = 1, constraints = Constraints(maxWidth = room)
            )
            clipRect(from, y, to, y + tall) {
                drawText(t, topLeft = Offset(max(from, 0f) + 6.dp.toPx(), y + (tall - t.size.height) / 2))
            }
        }
    }
}

/** The line in the middle, [off] px from it while the strip scrolls by itself. Fatter while it is [snapped] to something. */
private fun DrawScope.playhead(off: Float, snapped: Boolean) {
    val x = size.width / 2 + off
    val top = RULER.toPx() - 6.dp.toPx()
    val tall = size.height - top - 1.dp.toPx()
    val wide = if (snapped) 5.dp.toPx() else 3.dp.toPx()
    val knob = if (snapped) 6.5.dp.toPx() else 5.dp.toPx()
    // White on white footage only shows by its dark edge.
    val edge = 1.75.dp.toPx()
    val dark = Color.Black.copy(alpha = 0.75f)
    drawRoundRect(
        dark, Offset(x - wide / 2 - edge, top), Size(wide + edge * 2, tall + edge / 2), CornerRadius(wide / 2 + edge)
    )
    drawCircle(dark, knob + edge, Offset(x, top))
    drawRoundRect(Color.White, Offset(x - wide / 2, top), Size(wide, tall), CornerRadius(wide / 2))
    drawCircle(Color.White, knob, Offset(x, top))
}
