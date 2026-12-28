package com.z3rotheone.avt.ui

import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.view.TextureView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.z3rotheone.avt.AppViewModel
import com.z3rotheone.avt.Tool
import com.z3rotheone.avt.video.CaptionPainter
import com.z3rotheone.avt.video.VideoEditor
import kotlin.math.max
import kotlin.math.min

enum class VideoTab(val label: String, val icon: ImageVector) {
    CLIP("Clip", Icons.Rounded.ContentCut),
    SOUND("Sound", Icons.AutoMirrored.Rounded.VolumeUp),
    SHAPE("Shape", Icons.Rounded.AspectRatio),
    LOOK("Look", Icons.Rounded.Palette),
    TEXT("Text", Icons.Rounded.TextFields)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VideoScreen(vm: AppViewModel, ed: VideoEditor, pickers: Pickers) {
    var tab by remember(ed) { mutableStateOf(VideoTab.CLIP) }
    var saving by remember(ed) { mutableStateOf(false) }
    var leaving by remember(ed) { mutableStateOf(false) }
    val empty = ed.project.clips.isEmpty()
    val leave: () -> Unit = {
        if (ed.unsaved) {
            leaving = true
        } else {
            vm.goHome()
        }
    }
    BackHandler(enabled = vm.busy == null, onBack = leave)

    LaunchedEffect(ed.playing) {
        while (ed.playing) {
            withFrameNanos { }
            ed.tick()
        }
    }

    Scaffold(
        containerColor = Toolz.Bg,
        topBar = {
            TopAppBar(
                title = { Text(Tool.VIDEO.title, style = MaterialTheme.typography.titleLarge, maxLines = 1) },
                navigationIcon = { IconButton(leave) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") } },
                actions = {
                    if (!empty || ed.canUndo) {
                        IconButton(ed::undo, enabled = ed.canUndo) { Icon(Icons.AutoMirrored.Rounded.Undo, "Undo") }
                        IconButton(ed::redo, enabled = ed.canRedo) { Icon(Icons.AutoMirrored.Rounded.Redo, "Redo") }
                    }
                    if (!empty) Button(
                        onClick = { ed.pause(); saving = true },
                        modifier = Modifier.padding(start = 4.dp, end = 12.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) { Text("Save") }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Toolz.Bg)
            )
        }
    ) { pad ->
        if (empty) {
            Column(
                Modifier
                    .padding(pad)
                    .padding(horizontal = 16.dp)
            ) {
                EmptyState("Pick a video to start. You can add more videos and photos to it later.", "Choose videos") {
                    pickers.pickFor(Tool.VIDEO)
                }
            }
            return@Scaffold
        }
        Column(
            Modifier
                .fillMaxSize()
                .padding(pad)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Stage(ed, tab)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${clock(ed.position)} / ${clock(ed.project.seconds)}", Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium.merge(Digits), color = Toolz.TextDim
                )
                Box(
                    Modifier
                        .size(54.dp)
                        .clip(CircleShape)
                        .background(Toolz.Purple)
                        .clickable(role = Role.Button, onClick = ed::togglePlay),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        if (ed.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        if (ed.playing) "Pause" else "Play", Modifier.size(32.dp), tint = Toolz.OnPurple
                    )
                }
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                    FilledTonalButton({ ed.pause(); pickers.pickFor(Tool.VIDEO) }) {
                        Icon(Icons.Rounded.Add, null, Modifier.size(18.dp))
                        Text("Add clip", Modifier.padding(start = 6.dp))
                    }
                }
            }
            VideoTimeline(ed)
            Tabs(tab) { tab = it }
            Column(
                Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                when (tab) {
                    VideoTab.CLIP -> ClipPanel(ed)
                    VideoTab.SOUND -> SoundPanel(ed, pickers)
                    VideoTab.SHAPE -> ShapePanel(ed)
                    VideoTab.LOOK -> LookPanel(ed)
                    VideoTab.TEXT -> TextPanel(ed)
                }
            }
        }
    }

    if (saving) VideoSaveSheet(vm, ed, pickers) { saving = false }
    if (leaving) AlertDialog(
        onDismissRequest = { leaving = false },
        title = { Text("Leave without saving?") },
        text = { Text("Your edits to this video will be lost.") },
        confirmButton = { TextButton({ leaving = false; vm.goHome() }) { Text("Leave") } },
        dismissButton = { TextButton({ leaving = false }) { Text("Keep editing") } }
    )
}

/** The picture itself, laid out exactly as it will be saved. */
@Composable
private fun Stage(ed: VideoEditor, tab: VideoTab) {
    val p = ed.project
    val c = ed.current ?: return
    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .height(STAGE),
        contentAlignment = Alignment.Center
    ) {
        val aspect = p.aspect.toFloat()
        val w = min(constraints.maxWidth.toFloat(), constraints.maxHeight * aspect)
        val h = w / aspect
        val density = LocalDensity.current
        Box(
            with(density) { Modifier.size(w.toDp(), h.toDp()) }
                .clip(RoundedCornerShape(6.dp))
                .clipToBounds()
                .background(Color.Black)
                .semantics { contentDescription = "Video preview" }
                .pointerInput(ed, tab) {
                    when (tab) {
                        VideoTab.SHAPE -> detectTransformGestures { _, pan, zoom, _ ->
                            ed.placeClip(zoom, pan.x / size.width, pan.y / size.height)
                        }
                        VideoTab.TEXT -> dragWords(ed)
                        else -> detectTapGestures { ed.togglePlay() }
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            val sx = w / c.turnedWidth
            val sy = h / c.turnedHeight
            val s = if (p.fill) max(sx, sy) else min(sx, sy)
            val place = with(density) { Modifier.requiredSize((c.width * s).toDp(), (c.height * s).toDp()) }
                .graphicsLayer {
                    // Same order as the saved video: flip and zoom, then turn, then move.
                    scaleX = c.zoom * if (c.flip) -1 else 1
                    scaleY = c.zoom
                    rotationZ = 90f * c.turns
                    translationX = c.panX * w
                    translationY = c.panY * h
                }
            val paint = remember(p.look) {
                if (p.look.isPlain) null
                else Paint().apply { colorFilter = ColorMatrixColorFilter(p.look.forCanvas()) }
            }
            AndroidView(
                factory = { TextureView(it).also(ed.preview::attach) },
                modifier = if (c.photo) place.graphicsLayer { alpha = 0f } else place,
                onRelease = ed.preview::detach,
                update = { it.setLayerPaint(paint) }
            )
            if (c.photo) ed.thumbs.photo(c)?.let {
                Image(
                    it, null, place, contentScale = ContentScale.FillBounds,
                    colorFilter = if (p.look.isPlain) null
                    else ColorFilter.colorMatrix(ColorMatrix(p.look.forCanvas()))
                )
            }
            Canvas(Modifier.fillMaxSize()) {
                val black = p.blackAt(ed.position)
                val editing = tab == VideoTab.TEXT && !ed.playing
                if (black > 0f) drawRect(Color.Black, alpha = black)
                drawIntoCanvas { canvas ->
                    p.captions.forEach {
                        if (it.shownAt(ed.position) || (editing && it.id == ed.captionId)) {
                            CaptionPainter.draw(canvas.nativeCanvas, it, size.width, size.height)
                        }
                    }
                }
                if (editing) ed.caption?.let {
                    val b = CaptionPainter.bounds(it, size.width, size.height)
                    drawRoundRect(
                        Toolz.Purple, Offset(b.left, b.top), Size(b.width(), b.height()),
                        CornerRadius(6.dp.toPx()), Stroke(2.dp.toPx())
                    )
                }
            }
        }
    }
}

private val STAGE = 244.dp

/** Drag words to move them, pinch to resize them, tap to choose them. */
private suspend fun androidx.compose.ui.input.pointer.PointerInputScope.dragWords(ed: VideoEditor) = awaitEachGesture {
    val down = awaitFirstDown()
    val w = size.width.toFloat()
    val h = size.height.toFloat()
    val hit = ed.project.captions.lastOrNull {
        (it.shownAt(ed.position) || it.id == ed.captionId) &&
            CaptionPainter.bounds(it, w, h).run {
                inset(-18.dp.toPx(), -18.dp.toPx())
                contains(down.position.x, down.position.y)
            }
    } ?: return@awaitEachGesture
    ed.pause()
    ed.selectCaption(hit.id)
    down.consume()
    do {
        val e = awaitPointerEvent()
        val pan = e.calculatePan()
        val zoom = e.calculateZoom()
        if (pan != Offset.Zero || zoom != 1f) ed.changeCaption("move") {
            it.copy(
                x = (it.x + pan.x / w).coerceIn(0f, 1f),
                y = (it.y + pan.y / h).coerceIn(0f, 1f),
                size = (it.size * zoom).coerceIn(0.03f, 0.4f)
            )
        }
        e.changes.forEach { it.consume() }
    } while (e.changes.any { it.pressed })
}

@Composable
private fun Tabs(tab: VideoTab, onPick: (VideoTab) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Toolz.Panel)
    ) {
        VideoTab.entries.forEach { t ->
            val on = t == tab
            Column(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(16.dp))
                    .background(if (on) Toolz.Purple else Color.Transparent)
                    .clickable(role = Role.Tab) { onPick(t) }
                    .semantics { selected = on }
                    .padding(vertical = 7.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(t.icon, null, Modifier.size(20.dp), tint = if (on) Toolz.OnPurple else Toolz.PurpleSoft)
                Text(
                    t.label, style = MaterialTheme.typography.labelMedium,
                    color = if (on) Toolz.OnPurple else Toolz.Text
                )
            }
        }
    }
}
