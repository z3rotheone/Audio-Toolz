package com.z3rotheone.avt.ui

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.z3rotheone.avt.AppViewModel
import com.z3rotheone.avt.SaveResult
import com.z3rotheone.avt.Tool
import com.z3rotheone.avt.media.OutFormat
import com.z3rotheone.avt.media.Quality

/** Name, format, quality and folder, then Save. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SaveSheet(vm: AppViewModel, tool: Tool, pickers: Pickers, onClose: () -> Unit) {
    var name by remember { mutableStateOf(vm.suggestedName()) }
    val canCopy = tool == Tool.EXTRACT && vm.file?.canCopy == true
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
            OutlinedTextField(
                name, { name = it }, Modifier.fillMaxWidth(),
                label = { Text("File name") }, singleLine = true,
                supportingText = if (tool == Tool.SPLIT) {
                    { Text("Pieces get 01, 02, 03… after the name") }
                } else null,
                keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Done)
            )
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Format", style = MaterialTheme.typography.titleSmall)
                Choices(OutFormat.entries, if (vm.copyOriginal) null else vm.format, { it.label }, vm::chooseFormat)
                if (canCopy) Choices(listOf(true), vm.copyOriginal, { "Exact copy (M4A)" }) { vm.copyOriginal = true }
                Text(
                    when {
                        vm.copyOriginal -> "The video's own sound, untouched. Fastest, and nothing is lost."
                        vm.format == OutFormat.MP3 -> "Plays on everything."
                        vm.format == OutFormat.M4A -> "Sounds a little better than MP3 at the same size."
                        vm.format == OutFormat.WAV -> "Full quality, very big files."
                        else -> "Full quality, about half the size of WAV."
                    },
                    style = MaterialTheme.typography.bodySmall, color = Toolz.TextDim
                )
            }
            if (vm.format.lossy && !vm.copyOriginal) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Quality", style = MaterialTheme.typography.titleSmall)
                Choices(Quality.entries, vm.quality, { it.label }, vm::chooseQuality)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Saves to", style = MaterialTheme.typography.bodySmall, color = Toolz.TextDim)
                    Text(
                        vm.folderLabel, style = MaterialTheme.typography.titleSmall,
                        maxLines = 2, overflow = TextOverflow.Ellipsis
                    )
                }
                TextButton(pickers.pickFolder) { Text("Change folder") }
            }
            Button(
                onClick = { onClose(); vm.save(name) },
                enabled = name.isNotBlank(),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp),
                shape = RoundedCornerShape(16.dp)
            ) { Text("Save", style = MaterialTheme.typography.titleMedium) }
        }
    }
}

/** Shown once the file is in the folder. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ResultSheet(vm: AppViewModel, r: SaveResult) {
    val context = LocalContext.current
    val one = r.files.singleOrNull()
    ModalBottomSheet(
        onDismissRequest = vm::dismissResult,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Toolz.Panel
    ) {
        Column(
            Modifier.padding(start = 20.dp, end = 20.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Rounded.CheckCircle, null, tint = Toolz.Purple)
                Text(
                    if (one != null) "Saved" else "Saved ${r.files.size} files",
                    style = MaterialTheme.typography.titleLarge
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                val f = one ?: r.files.first()
                Text(f.name, style = MaterialTheme.typography.titleSmall)
                if (one == null) Text(
                    "to ${r.files.last().name}", style = MaterialTheme.typography.titleSmall
                )
                Text(
                    "${if (one != null) clock(f.seconds, false) + "  ·  " else ""}${fileSize(r.files.sumOf { it.bytes })}",
                    style = MaterialTheme.typography.bodyMedium.merge(Digits), color = Toolz.TextDim
                )
                if (r.note != null) Text(
                    r.note, style = MaterialTheme.typography.bodyMedium.merge(Digits), color = Toolz.TextDim
                )
                Text("In ${r.folder}", style = MaterialTheme.typography.bodyMedium, color = Toolz.TextDim)
            }
            if (r.usedFallback) Text(
                "Your chosen folder couldn't be reached, so this went to ${r.folder} instead. Pick your folder again from the home screen.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error
            )
            Text("Send it", style = MaterialTheme.typography.titleSmall)
            QuickShareRow(vm, r.files)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (one != null) FilledTonalButton({ playOutside(context, vm, one) }, Modifier.weight(1f)) {
                    Icon(Icons.Rounded.PlayArrow, null)
                    Text("Play", Modifier.padding(start = 6.dp))
                }
                FilledTonalButton({ share(context, vm, r.files) }, Modifier.weight(1f)) {
                    Icon(Icons.Rounded.Share, null)
                    Text("More apps", Modifier.padding(start = 8.dp))
                }
            }
            if (one != null) FilledTonalButton({ vm.editRecent(one) }, Modifier.fillMaxWidth()) {
                Text("Use another tool on this file")
            }
            Button(
                vm::dismissResult,
                Modifier
                    .fillMaxWidth()
                    .height(54.dp),
                shape = RoundedCornerShape(16.dp)
            ) { Text("Done", style = MaterialTheme.typography.titleMedium) }
        }
    }
}
