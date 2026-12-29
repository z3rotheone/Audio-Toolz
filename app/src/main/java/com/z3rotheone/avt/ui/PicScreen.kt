package com.z3rotheone.avt.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.Flip
import androidx.compose.material.icons.rounded.PhotoFilter
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Rotate90DegreesCw
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.z3rotheone.avt.AppViewModel
import com.z3rotheone.avt.Side
import com.z3rotheone.avt.Tool
import com.z3rotheone.avt.pics.PicEditor
import com.z3rotheone.avt.pics.PicFormat
import com.z3rotheone.avt.pics.PicPainter
import com.z3rotheone.avt.pics.PicSize
import com.z3rotheone.avt.video.Crop
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private enum class PicTool(val label: String, val icon: ImageVector) {
    CROP("Crop", Icons.Rounded.Crop),
    ROTATE("Rotate", Icons.Rounded.Rotate90DegreesCw),
    FLIP("Flip", Icons.Rounded.Flip),
    TEXT("Text", Icons.Rounded.TextFields),
    FILTER("Filter", Icons.Rounded.PhotoFilter),
    ADJUST("Adjust", Icons.Rounded.Tune)
}

/** The photo editor: the picture on top and the tools under it. */
@Composable
fun PicScreen(vm: AppViewModel, ed: PicEditor, pickers: Pickers) {
    var tool by remember(ed) { mutableStateOf<PicTool?>(null) }
    var crop by remember(ed) { mutableStateOf<CropState?>(null) }
    var typing by remember(ed) { mutableStateOf(false) }
    var saving by remember(ed) { mutableStateOf(false) }
    /** What to do once you've said that losing your edits is fine. */
    var leaving by remember(ed) { mutableStateOf<(() -> Unit)?>(null) }
    val photo = ed.photo

    fun closeTool() {
        ed.dropBlanks()
        tool = null
    }

    fun endTyping() {
        typing = false
        ed.dropBlanks()
        if (ed.captions.isEmpty()) tool = null
    }

    fun ifSafe(go: () -> Unit) {
        if (ed.unsaved) leaving = go else go()
    }

    fun pick(t: PicTool) {
        when (t) {
            PicTool.ROTATE -> ed.turn()
            PicTool.FLIP -> ed.flip()
            PicTool.CROP -> crop = CropState(ed.pic.crop.seen(ed.pic.turns, ed.pic.flip), ed.wholeAspect)
            PicTool.TEXT -> {
                tool = t
                if (ed.captions.isEmpty()) {
                    // Nothing to choose from yet, so go straight to typing.
                    ed.addCaption()
                    typing = true
                } else if (ed.caption == null) ed.selectCaption(ed.captions.last().id)
            }
            else -> tool = t
        }
    }

    BackHandler(enabled = vm.busy == null) {
        when {
            crop != null -> crop = null
            typing -> endTyping()
            tool != null -> closeTool()
            else -> ifSafe(vm::leaveTool)
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .topSafe()
    ) {
        if (crop == null && !typing) {
            EditorTop({ ifSafe(vm::leaveTool) }, if (photo == null) null else ({ saving = true }))
        }
        if (photo == null) {
            Column(Modifier.padding(horizontal = 16.dp)) {
                EmptyState("Pick a picture to crop, flip, or put words on.", "Choose a picture") {
                    pickers.pickFor(Tool.PICS)
                }
            }
        } else {
            PicStage(
                ed, tool, crop, onRetype = { typing = true },
                onWords = { ed.selectCaption(it); tool = PicTool.TEXT }, modifier = Modifier.weight(1f)
            )
            val cropping = crop
            when {
                cropping != null -> {
                    val w = if (ed.pic.sideways) photo.height else photo.width
                    val h = if (ed.pic.sideways) photo.width else photo.height
                    CropPanel(
                        cropping,
                        "${(w * cropping.crop.width).roundToInt()} x ${(h * cropping.crop.height).roundToInt()}",
                        { crop = null }
                    ) {
                        ed.crop(cropping.crop.stored(ed.pic.turns, ed.pic.flip))
                        crop = null
                    }
                }
                typing -> TypeBar(ed, ::endTyping)
                else -> {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 6.dp)
                    ) {
                        IconButton(ed::undo, enabled = ed.canUndo) { Icon(Icons.AutoMirrored.Rounded.Undo, "Undo") }
                        IconButton(ed::redo, enabled = ed.canRedo) { Icon(Icons.AutoMirrored.Rounded.Redo, "Redo") }
                        Spacer(Modifier.weight(1f))
                        IconButton({ ifSafe { pickers.pickFor(Tool.PICS) } }) {
                            Icon(Icons.Rounded.PhotoLibrary, "Open another picture")
                        }
                    }
                    val t = tool
                    // The same black deck as in the video editor.
                    if (t == null) Box(Modifier.background(Toolz.Bg).padding(vertical = 8.dp)) {
                        ToolBar(PicTool.entries.map { ToolItem(it.label, it.icon) { pick(it) } })
                    } else ToolPanel(t.label, ::closeTool) {
                        when (t) {
                            PicTool.TEXT -> TextPanel(ed, { typing = true })
                            PicTool.FILTER -> {
                                val small = remember(photo) { photo.small.asImageBitmap() }
                                FilterStrip(ed.pic.look, small) { ed.changeLook(null, ed.pic.look.copy(style = it)) }
                            }
                            PicTool.ADJUST -> AdjustSliders(ed.pic.look, ed::changeLook)
                            else -> Unit
                        }
                    }
                }
            }
            Floor(if (crop != null || typing || tool != null) Toolz.Panel else Toolz.Bg)
        }
    }

    if (saving) PicSaveSheet(vm, ed, pickers) { saving = false }
    leaving?.let { go ->
        AlertDialog(
            onDismissRequest = { leaving = null },
            title = { Text("Leave without saving?") },
            text = { Text("Your edits to this picture will be lost.") },
            confirmButton = { TextButton({ leaving = null; go() }) { Text("Leave") } },
            dismissButton = { TextButton({ leaving = null }) { Text("Keep editing") } }
        )
    }
}

/** The picture as it will be saved, or all of it while it is being cropped. */
@Composable
private fun PicStage(
    ed: PicEditor,
    tool: PicTool?,
    crop: CropState?,
    onRetype: () -> Unit,
    onWords: (Long) -> Unit,
    modifier: Modifier
) {
    val photo = ed.photo ?: return
    val pic = ed.pic
    val retype by rememberUpdatedState(onRetype)
    val pickWords by rememberUpdatedState(onWords)
    val edge = MaterialTheme.colorScheme.primary
    BoxWithConstraints(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        // While cropping there has to be room around the picture to reach the corners.
        val rim = with(LocalDensity.current) { (if (crop != null) 30.dp else 0.dp).toPx() }
        val aspect = crop?.aspect ?: ed.aspect
        val fw = min(max(1f, constraints.maxWidth - rim * 2), max(1f, constraints.maxHeight - rim * 2) * aspect)
        val frameW = max(1, fw.roundToInt())
        val frameH = max(1, (fw / aspect).roundToInt())
        Canvas(
            Modifier
                .layout { m, _ ->
                    val it = m.measure(Constraints.fixed(frameW, frameH))
                    layout(frameW, frameH) { it.place(0, 0) }
                }
                .clipToBounds()
                .semantics { contentDescription = "Picture" }
                .pointerInput(ed, tool, crop != null) {
                    when {
                        crop != null -> Unit
                        tool == PicTool.TEXT -> dragWords(ed, {}, { retype() })
                        tool == null -> detectTapGestures { at ->
                            wordsAt(ed, at, size.width.toFloat(), size.height.toFloat())?.let { pickWords(it.id) }
                        }
                        else -> Unit
                    }
                }
        ) {
            drawIntoCanvas {
                PicPainter.draw(
                    it.nativeCanvas, photo.small, pic, size.width, size.height,
                    if (crop != null) Crop() else pic.crop, words = false
                )
            }
            if (crop == null) words(ed, editing = tool == PicTool.TEXT, frame = edge)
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

/** Format, size, name and folder, then Save. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PicSaveSheet(vm: AppViewModel, ed: PicEditor, pickers: Pickers, onClose: () -> Unit) {
    var name by remember { mutableStateOf(ed.suggestedName()) }
    var format by remember { mutableStateOf(if (ed.photo?.png == true) PicFormat.PNG else PicFormat.JPG) }
    var size by remember { mutableStateOf(PicSize.FULL) }
    // Only sizes that really make it smaller are worth offering.
    val (fullW, fullH) = remember { ed.size(PicSize.FULL) }
    val sizes = PicSize.entries.filter { it.longest == null || it.longest < max(fullW, fullH) }
    val (w, h) = ed.size(size)
    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Toolz.Panel
    ) {
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Size", style = MaterialTheme.typography.titleSmall)
                if (sizes.size > 1) Choices(sizes, size, { it.label }) { size = it }
                Text("$w x $h", style = MaterialTheme.typography.bodySmall.merge(Digits), color = Toolz.TextDim)
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Format", style = MaterialTheme.typography.titleSmall)
                Choices(PicFormat.entries, format, { it.label }) { format = it }
                Text(
                    if (format == PicFormat.JPG) "Small files. Best for photos."
                    else "Bigger files, perfectly sharp. Best for screenshots and drawings.",
                    style = MaterialTheme.typography.bodySmall, color = Toolz.TextDim
                )
            }
            OutlinedTextField(
                name, { name = it }, Modifier.fillMaxWidth(),
                label = { Text("File name") }, singleLine = true,
                keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Done)
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Saves to", style = MaterialTheme.typography.bodySmall, color = Toolz.TextDim)
                    Text(
                        if (vm.hasCustomFolder) vm.folderLabel else vm.storage.folderLabel(Side.PICS),
                        style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis
                    )
                }
                TextButton(pickers.pickFolder) { Text("Change folder") }
            }
            MainButton(
                "Save picture", { onClose(); ed.save(name, format, size) },
                Modifier.fillMaxWidth(), enabled = name.isNotBlank()
            )
        }
    }
}
