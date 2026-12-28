package com.z3rotheone.audiotoolz.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.z3rotheone.audiotoolz.AppViewModel
import com.z3rotheone.audiotoolz.JoinMode
import com.z3rotheone.audiotoolz.Tool
import kotlin.math.roundToInt

@Composable
fun MergeScreen(vm: AppViewModel, pickers: Pickers) {
    val files = vm.mergeFiles
    ToolFrame(vm, Tool.MERGE, pickers, "Save as one file", ready = files.isNotEmpty()) {
        if (files.isEmpty()) {
            EmptyState("Pick two or more files to join together.", "Choose files") { pickers.pickFor(Tool.MERGE) }
            return@ToolFrame
        }
        vm.mergePeaks?.let { p ->
            Waveform(
                p, vm.seconds, vm.playing, { vm.position }, vm::seek,
                cuts = vm.mergeStarts.drop(1)
            )
            Transport(vm, compare = false)
        }
        Panel {
            files.forEachIndexed { i, f ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    NumberDot("${i + 1}")
                    Column(
                        Modifier
                            .weight(1f)
                            .padding(start = 12.dp)
                    ) {
                        Text(
                            f.name, style = MaterialTheme.typography.titleSmall,
                            maxLines = 1, overflow = TextOverflow.MiddleEllipsis
                        )
                        Text(
                            clock(f.clip.seconds, false),
                            style = MaterialTheme.typography.bodySmall.merge(Digits), color = Toolz.TextDim
                        )
                    }
                    IconButton({ vm.moveMerge(i, -1) }, Modifier.size(44.dp), enabled = i > 0) {
                        Icon(Icons.Rounded.KeyboardArrowUp, "Move ${f.name} earlier")
                    }
                    IconButton({ vm.moveMerge(i, 1) }, Modifier.size(44.dp), enabled = i < files.lastIndex) {
                        Icon(Icons.Rounded.KeyboardArrowDown, "Move ${f.name} later")
                    }
                    IconButton({ vm.removeMerge(i) }, Modifier.size(44.dp)) {
                        Icon(Icons.Rounded.Close, "Remove ${f.name}", tint = Toolz.TextDim)
                    }
                }
            }
            FilledTonalButton({ pickers.pickFor(Tool.MERGE) }) {
                Icon(Icons.Rounded.Add, null, Modifier.size(18.dp))
                Text("Add files", Modifier.padding(start = 8.dp))
            }
            if (files.size == 1) Text(
                "Add at least one more file to merge.",
                style = MaterialTheme.typography.bodyMedium, color = Toolz.TextDim
            )
        }
        if (files.size > 1) Panel {
            Text("Between files", style = MaterialTheme.typography.titleSmall)
            Choices(JoinMode.entries, vm.joinMode, { it.label }, vm::chooseJoin)
            if (vm.joinMode != JoinMode.STRAIGHT) SliderRow(
                if (vm.joinMode == JoinMode.CROSSFADE) "Blend for" else "Silence for",
                vm.joinSeconds, 0.5f..10f,
                "${AppViewModel.trimZeros(vm.joinSeconds)} s",
                onDone = vm::applyJoinSeconds
            ) { vm.previewJoinSeconds((it * 2).roundToInt() / 2f) }
        }
    }
}
