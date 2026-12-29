package com.z3rotheone.avt.ui

import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.view.TextureView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.DataArray
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Flip
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.Gradient
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PhotoFilter
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Rotate90DegreesCw
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.z3rotheone.avt.AppViewModel
import com.z3rotheone.avt.Tool
import com.z3rotheone.avt.video.Clip
import com.z3rotheone.avt.video.Crop
import com.z3rotheone.avt.video.VideoEditor
import kotlinx.coroutines.delay
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private enum class VideoTool(val label: String, val icon: ImageVector) {
    SPLIT("Split", Icons.Rounded.ContentCut),
    DELETE("Delete", Icons.Rounded.Delete),
    TRIM("Trim", Icons.Rounded.DataArray),
    CROP("Crop", Icons.Rounded.Crop),
    TEXT("Text", Icons.Rounded.TextFields),
    MUSIC("Music", Icons.Rounded.MusicNote),
    VOLUME("Volume", Icons.AutoMirrored.Rounded.VolumeUp),
    SPEED("Speed", Icons.Rounded.Speed),
    FILTER("Filter", Icons.Rounded.PhotoFilter),
    ADJUST("Adjust", Icons.Rounded.Tune),
    FADE("Fade", Icons.Rounded.Gradient),
    CANVAS("Canvas", Icons.Rounded.AspectRatio),
    ROTATE("Rotate", Icons.Rounded.Rotate90DegreesCw),
    FLIP("Flip", Icons.Rounded.Flip),
    COPY("Copy", Icons.Rounded.ContentCopy),
    EARLIER("Earlier", Icons.AutoMirrored.Rounded.ArrowBack),
    LATER("Later", Icons.AutoMirrored.Rounded.ArrowForward)
}

/** The picture on top, the tools under it, and the timeline along the bottom. */
@Composable
fun VideoScreen(vm: AppViewModel, ed: VideoEditor, pickers: Pickers) {
    var tool by remember(ed) { mutableStateOf<VideoTool?>(null) }
    var crop by remember(ed) { mutableStateOf<CropState?>(null) }
    var typing by remember(ed) { mutableStateOf(false) }
    var full by remember(ed) { mutableStateOf(false) }
    var saving by remember(ed) { mutableStateOf(false) }
    var leaving by remember(ed) { mutableStateOf(false) }
    val empty = ed.project.clips.isEmpty()

    fun closeTool() {
        ed.dropBlanks()
        tool = null
    }

    fun endTyping() {
        typing = false
        ed.dropBlanks()
        if (ed.captions.isEmpty()) tool = null
    }

    fun leave() {
        if (ed.unsaved) leaving = true else vm.leaveTool()
    }

    fun openWords(id: Long) {
        ed.pause()
        ed.selectCaption(id)
        tool = VideoTool.TEXT
    }

    fun pick(t: VideoTool) {
        when (t) {
            VideoTool.SPLIT -> ed.split()
            VideoTool.ROTATE -> ed.turn()
            VideoTool.FLIP -> ed.flip()
            VideoTool.COPY -> ed.duplicate()
            VideoTool.DELETE -> ed.delete()
            VideoTool.EARLIER -> ed.move(-1)
            VideoTool.LATER -> ed.move(1)
            VideoTool.CROP -> ed.current?.let { c ->
                ed.pause()
                val shape = if (c.turns % 2 == 0) c.width.toFloat() / c.height else c.height.toFloat() / c.width
                crop = CropState(c.crop.seen(c.turns, c.flip), shape)
            }
            VideoTool.TEXT -> {
                ed.pause()
                tool = t
                if (ed.captions.isEmpty()) {
                    // Nothing to choose from yet, so go straight to typing.
                    ed.addCaption()
                    typing = true
                } else if (ed.caption?.let(ed::isShowing) != true) {
                    ed.captions.lastOrNull(ed::isShowing)?.let { ed.selectCaption(it.id) }
                }
            }
            else -> tool = t
        }
    }

    BackHandler(enabled = vm.busy == null) {
        when {
            full -> full = false
            crop != null -> crop = null
            typing -> endTyping()
            tool != null -> closeTool()
            else -> leave()
        }
    }

    LaunchedEffect(ed.playing) {
        while (ed.playing) {
            withFrameNanos { }
            ed.tick()
        }
    }
    val view = LocalView.current
    DisposableEffect(ed.playing) {
        view.keepScreenOn = ed.playing
        onDispose { view.keepScreenOn = false }
    }
    if (full) WholeScreen(sideways = ed.project.aspect > 1.05)

    Column(
        Modifier
            .fillMaxSize()
            .background(if (full) Color.Black else Color.Transparent)
            .then(if (full) Modifier else Modifier.topSafe())
    ) {
        if (!full && crop == null && !typing) {
            EditorTop(::leave, if (empty) null else ({ ed.pause(); saving = true }))
        }
        if (empty) Column(Modifier.padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            EmptyState("Pick a video to start. You can add more videos and photos to it later.", "Choose videos") {
                pickers.pickFor(Tool.VIDEO)
            }
            if (ed.canUndo) TextButton(ed::undo, Modifier.padding(top = 12.dp)) { Text("Undo") }
        } else {
            Box(Modifier.weight(1f)) {
                Stage(
                    ed, tool, crop, full, onWords = ::openWords, onRetype = { typing = true },
                    modifier = Modifier.fillMaxSize()
                )
                if (full) FullControls(ed) { full = false }
            }
            val cropping = crop
            when {
                full -> Unit
                cropping != null -> {
                    val c = ed.current
                    CropPanel(cropping, c?.let { keptSize(it, cropping.crop) }.orEmpty(), { crop = null }) {
                        if (c != null) ed.crop(c.id, cropping.crop.stored(c.turns, c.flip))
                        crop = null
                    }
                }
                typing -> TypeBar(ed, ::endTyping)
                else -> {
                    PlayRow(ed) { full = true }
                    val t = tool
                    // The tools and the timeline share a plain black deck.
                    Column(Modifier.background(Toolz.Bg)) {
                        if (t == null) VideoToolBar(ed, ::pick)
                        else ToolPanel(t.label, ::closeTool) {
                            when (t) {
                                VideoTool.TRIM -> TrimPanel(ed)
                                VideoTool.TEXT -> TextPanel(ed, { typing = true }) { CaptionTiming(ed, it) }
                                VideoTool.MUSIC -> MusicPanel(ed, pickers)
                                VideoTool.VOLUME -> VolumePanel(ed)
                                VideoTool.SPEED -> SpeedPanel(ed)
                                VideoTool.FILTER -> FilterStrip(ed.project.look, still(ed)) {
                                    ed.changeLook(null, ed.project.look.copy(style = it))
                                }
                                VideoTool.ADJUST -> AdjustSliders(ed.project.look, ed::changeLook)
                                VideoTool.FADE -> FadePanel(ed)
                                VideoTool.CANVAS -> CanvasPanel(ed)
                                else -> Unit
                            }
                        }
                        VideoTimeline(
                            ed, onAdd = { ed.pause(); pickers.pickFor(Tool.VIDEO) },
                            onWords = ::openWords, onSong = { tool = VideoTool.MUSIC }, trimming = t == VideoTool.TRIM
                        )
                    }
                }
            }
            if (!full) Floor(if (crop != null || typing) Toolz.Panel else Toolz.Bg)
        }
    }

    if (saving) VideoSaveSheet(vm, ed, pickers) { saving = false }
    if (leaving) AlertDialog(
        onDismissRequest = { leaving = false },
        title = { Text("Leave without saving?") },
        text = { Text("Your edits to this video will be lost.") },
        confirmButton = { TextButton({ leaving = false; vm.leaveTool() }) { Text("Leave") } },
        dismissButton = { TextButton({ leaving = false }) { Text("Keep editing") } }
    )
}

/** Size in pixels of what a crop leaves, the way round it is showing. */
private fun keptSize(c: Clip, crop: Crop): String {
    val w = if (c.turns % 2 == 0) c.width else c.height
    val h = if (c.turns % 2 == 0) c.height else c.width
    return "${(w * crop.width).roundToInt()} x ${(h * crop.height).roundToInt()}"
}

/** A picture of the current clip to show the filters on. */
@Composable
private fun still(ed: VideoEditor) = ed.current?.let { c ->
    val into = (ed.position - ed.project.starts[ed.index]) * c.speed
    ed.thumbs.photo(c) ?: ed.thumbs.at(c, c.start + into, 0.5)
}

@Composable
private fun VideoToolBar(ed: VideoEditor, onPick: (VideoTool) -> Unit) {
    val canSplit by remember(ed) { derivedStateOf { ed.canSplit } }
    val index by remember(ed) { derivedStateOf { ed.index } }
    val last = ed.project.clips.lastIndex
    ToolBar(VideoTool.entries.mapNotNull { t ->
        if (last < 1 && (t == VideoTool.EARLIER || t == VideoTool.LATER)) return@mapNotNull null
        val on = when (t) {
            VideoTool.SPLIT -> canSplit
            VideoTool.EARLIER -> index > 0
            VideoTool.LATER -> index < last
            else -> true
        }
        ToolItem(t.label, t.icon, on) { onPick(t) }
    })
}

/** Undo and redo on the left, play in the middle, full screen on the right. */
@Composable
private fun PlayRow(ed: VideoEditor, onFull: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp)
    ) {
        Row(Modifier.align(Alignment.CenterStart)) {
            IconButton(ed::undo, enabled = ed.canUndo) { Icon(Icons.AutoMirrored.Rounded.Undo, "Undo") }
            IconButton(ed::redo, enabled = ed.canRedo) { Icon(Icons.AutoMirrored.Rounded.Redo, "Redo") }
        }
        IconButton(
            { ed.pause(); ed.seek(0.0) },
            Modifier
                .align(Alignment.Center)
                .offset(x = (-58).dp)
        ) { Icon(Icons.Rounded.SkipPrevious, "Go to the start", Modifier.size(30.dp)) }
        IconButton(
            ed::togglePlay,
            Modifier
                .align(Alignment.Center)
                .size(52.dp)
        ) {
            Icon(
                if (ed.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                if (ed.playing) "Pause" else "Play", Modifier.size(42.dp)
            )
        }
        IconButton(onFull, Modifier.align(Alignment.CenterEnd)) {
            Icon(Icons.Rounded.Fullscreen, "Full screen", Modifier.size(30.dp))
        }
    }
}

/** Lays its content out at exactly this place and size, in px, even when that is outside the space it has. */
private fun Modifier.putAt(x: Int, y: Int, w: Int, h: Int) = layout { m, space ->
    val p = m.measure(Constraints.fixed(max(0, w), max(0, h)))
    layout(space.maxWidth, space.maxHeight) { p.place(x, y) }
}

/** The picture itself, laid out exactly as it will be saved. */
@Composable
private fun Stage(
    ed: VideoEditor,
    tool: VideoTool?,
    crop: CropState?,
    full: Boolean,
    onWords: (Long) -> Unit,
    onRetype: () -> Unit,
    modifier: Modifier
) {
    val p = ed.project
    val index by remember(ed) { derivedStateOf { ed.index } }
    val c = p.clips.getOrNull(index) ?: return
    val pickWords by rememberUpdatedState(onWords)
    val retype by rememberUpdatedState(onRetype)
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        // While cropping there has to be room around the picture to reach the corners.
        val rim = with(LocalDensity.current) { (if (crop != null) 30.dp else 0.dp).toPx() }
        val aspect = crop?.aspect ?: p.aspect.toFloat()
        val room = Size(max(1f, constraints.maxWidth - rim * 2), max(1f, constraints.maxHeight - rim * 2))
        val fw = min(room.width, room.height * aspect)
        val frameW = fw.roundToInt()
        val frameH = (fw / aspect).roundToInt()

        // Cropping shows the whole picture with nothing else done to its place.
        val kept = if (crop != null) Crop() else c.crop
        val keptW = c.width * kept.width
        val keptH = c.height * kept.height
        val sideways = c.turns % 2 != 0
        val sx = frameW / (if (sideways) keptH else keptW)
        val sy = frameH / (if (sideways) keptW else keptH)
        val s = if (p.fill && crop == null) max(sx, sy) else min(sx, sy)
        val boxW = (keptW * s).roundToInt()
        val boxH = (keptH * s).roundToInt()

        Box(
            Modifier
                .layout { m, _ ->
                    val it = m.measure(Constraints.fixed(frameW, frameH))
                    layout(frameW, frameH) { it.place(0, 0) }
                }
                .clip(RoundedCornerShape(if (full || crop != null) 0.dp else 6.dp))
                .clipToBounds()
                .background(Color.Black)
                .semantics { contentDescription = "Video preview" }
                .pointerInput(ed, tool, crop != null, full) {
                    when {
                        crop != null -> Unit
                        tool == VideoTool.CANVAS -> detectTransformGestures { _, pan, zoom, _ ->
                            ed.placeClip(zoom, pan.x / size.width, pan.y / size.height)
                        }
                        tool == VideoTool.TEXT -> dragWords(ed, { ed.pause() }, { retype() })
                        else -> detectTapGestures { at ->
                            val hit = if (full) null else wordsAt(ed, at, size.width.toFloat(), size.height.toFloat())
                            if (hit != null) pickWords(hit.id) else ed.togglePlay()
                        }
                    }
                }
        ) {
            val paint = remember(p.look) {
                if (p.look.isPlain) null
                else Paint().apply { colorFilter = ColorMatrixColorFilter(p.look.forCanvas()) }
            }
            // This box is the part that is kept. The whole picture lies behind it and is cut off at its edges.
            Box(
                Modifier
                    .putAt((frameW - boxW) / 2, (frameH - boxH) / 2, boxW, boxH)
                    .graphicsLayer {
                        // Same order as the saved video: flip and zoom, then turn, then move.
                        val zoom = if (crop != null) 1f else c.zoom
                        scaleX = zoom * if (c.flip) -1 else 1
                        scaleY = zoom
                        rotationZ = 90f * c.turns
                        translationX = if (crop != null) 0f else c.panX * frameW
                        translationY = if (crop != null) 0f else c.panY * frameH
                        clip = true
                    }
            ) {
                val whole = Modifier.putAt(
                    -(kept.left * c.width * s).roundToInt(), -(kept.top * c.height * s).roundToInt(),
                    (c.width * s).roundToInt(), (c.height * s).roundToInt()
                )
                AndroidView(
                    factory = { TextureView(it).also(ed.preview::attach) },
                    modifier = if (c.photo) whole.graphicsLayer { alpha = 0f } else whole,
                    onRelease = ed.preview::detach,
                    update = { it.setLayerPaint(paint) }
                )
                if (c.photo) ed.thumbs.photo(c)?.let {
                    Image(
                        it, null, whole, contentScale = ContentScale.FillBounds,
                        colorFilter = if (p.look.isPlain) null
                        else ColorFilter.colorMatrix(ColorMatrix(p.look.forCanvas()))
                    )
                }
            }
            if (crop == null) Canvas(Modifier.fillMaxSize()) {
                words(ed, editing = tool == VideoTool.TEXT && !ed.playing, frame = Color.White)
                val black = p.blackAt(ed.position)
                if (black > 0f) drawRect(Color.Black, alpha = black)
            }
        }
        if (crop != null) CropBox(
            crop,
            Rect(
                Offset((constraints.maxWidth - frameW) / 2f, (constraints.maxHeight - frameH) / 2f),
                Size(frameW.toFloat(), frameH.toFloat())
            ),
            Modifier.matchParentSize()
        )
    }
}

/** Play, a slider and the way out, over the bottom of a full screen picture. */
@Composable
private fun FullControls(ed: VideoEditor, onExit: () -> Unit) {
    var show by remember { mutableStateOf(true) }
    LaunchedEffect(ed.playing) {
        show = true
        if (ed.playing) {
            delay(2_000)
            show = false
        }
    }
    if (!show) return
    Box(Modifier.fillMaxSize()) {
        Row(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.75f))))
                .safeDrawingPadding()
                .padding(start = 8.dp, end = 8.dp, top = 24.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            IconButton(ed::togglePlay) {
                Icon(
                    if (ed.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    if (ed.playing) "Pause" else "Play", Modifier.size(32.dp)
                )
            }
            Text(clock(ed.position), style = MaterialTheme.typography.labelMedium.merge(Digits))
            Box(Modifier.weight(1f)) {
                ToolzSlider(ed.position.toFloat(), 0f..max(0.1f, ed.project.seconds.toFloat()), "Position") {
                    ed.seek(it.toDouble())
                }
            }
            Text(clock(ed.project.seconds), style = MaterialTheme.typography.labelMedium.merge(Digits))
            IconButton(onExit) { Icon(Icons.Rounded.FullscreenExit, "Leave full screen", Modifier.size(30.dp)) }
        }
    }
}
