package com.z3rotheone.avt.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.z3rotheone.avt.AppViewModel
import com.z3rotheone.avt.video.Plan
import com.z3rotheone.avt.video.SizeCap
import com.z3rotheone.avt.video.VideoEditor
import com.z3rotheone.avt.video.VideoQuality
import com.z3rotheone.avt.video.VideoSpec

/** File size buttons first, then resolution, frame rate and quality for anyone who wants them. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VideoSaveSheet(vm: AppViewModel, ed: VideoEditor, pickers: Pickers, onClose: () -> Unit) {
    val facts = remember { ed.project.facts() }
    val sides = remember { ed.sides(facts) }
    var name by remember { mutableStateOf(ed.suggestedName()) }
    var cap by remember { mutableStateOf(vm.storage.videoCap) }
    val start = remember { ed.best(cap) }
    var side by remember { mutableIntStateOf(start?.shortSide ?: sides.last()) }
    var fps by remember { mutableIntStateOf(start?.fps ?: ed.rates(facts, side).last()) }
    var quality by remember { mutableStateOf(VideoQuality.BEST) }
    val rates = ed.rates(facts, side)

    fun pickCap(c: SizeCap) {
        cap = c
        vm.storage.videoCap = c
        // The quick buttons choose everything; the rows below then show what they chose.
        ed.best(c)?.let {
            side = it.shortSide
            fps = it.fps
        }
        quality = VideoQuality.BEST
    }

    val spec = ed.spec(cap, side, fps, quality)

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
                Text("File size", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SizeCap.entries.forEach { c -> SizeButton(c, c == cap, Modifier.weight(1f)) { pickCap(c) } }
                }
                Text(
                    if (cap.bytes == null) "Best quality, whatever size that takes."
                    else "Picks the best quality that stays under ${cap.label}.",
                    style = MaterialTheme.typography.bodySmall, color = Toolz.TextDim
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Resolution", style = MaterialTheme.typography.titleSmall)
                Choices(sides, side, Plan::name) {
                    side = it
                    val ok = ed.rates(facts, it)
                    if (fps !in ok) fps = ok.first()
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("FPS", style = MaterialTheme.typography.titleSmall)
                // A long video in a small file may need fewer frames than the usual choices.
                Choices(if (fps in rates) rates else rates + fps, fps, { "$it" }) { fps = it }
            }
            if (cap.bytes == null) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Quality", style = MaterialTheme.typography.titleSmall)
                Choices(VideoQuality.entries, quality, { it.label }) { quality = it }
            }
            Outcome(cap, spec, facts.seconds)
            OutlinedTextField(
                name, { name = it }, Modifier.fillMaxWidth(),
                label = { Text("File name") }, singleLine = true,
                keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Done)
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Saves to", style = MaterialTheme.typography.bodySmall, color = Toolz.TextDim)
                    Text(
                        if (vm.hasCustomFolder) vm.folderLabel else vm.storage.folderLabel(video = true),
                        style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis
                    )
                }
                TextButton(pickers.pickFolder) { Text("Change folder") }
            }
            Button(
                onClick = { spec?.let { onClose(); ed.save(name, cap, it) } },
                enabled = name.isNotBlank() && spec != null,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp),
                shape = RoundedCornerShape(16.dp)
            ) { Text("Save video", style = MaterialTheme.typography.titleMedium) }
        }
    }
}

@Composable
private fun SizeButton(c: SizeCap, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier
            .clip(RoundedCornerShape(16.dp))
            .background(if (on) Toolz.Purple else Toolz.PanelHigh)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .semantics { selected = on }
            .padding(vertical = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            c.label, style = MaterialTheme.typography.titleMedium, maxLines = 1,
            color = if (on) Toolz.OnPurple else Toolz.Text
        )
    }
}

/** What these choices will come out like. */
@Composable
private fun Outcome(cap: SizeCap, spec: VideoSpec?, seconds: Double) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Toolz.Bg)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        if (spec == null) {
            Text(
                "Too long for ${cap.label}", style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.error
            )
            Text(
                "At ${cap.label} a video can be about ${clock(Plan.longest(cap.bytes ?: 0), false)} long. " +
                    "Trim it, or pick a bigger size.",
                style = MaterialTheme.typography.bodySmall, color = Toolz.TextDim
            )
            return@Column
        }
        val size = fileSize(spec.bytes(seconds))
        Text(
            if (cap.bytes == null) "About $size" else "Under ${cap.label}",
            style = MaterialTheme.typography.titleSmall.merge(Digits)
        )
        Text(
            "${spec.width} x ${spec.height}, ${spec.fps} FPS. ${Plan.looks(spec)}.",
            style = MaterialTheme.typography.bodySmall.merge(Digits), color = Toolz.TextDim
        )
    }
}
