package com.z3rotheone.audiotoolz.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CallMerge
import androidx.compose.material.icons.automirrored.rounded.CallSplit
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.SurroundSound
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.VideoFile
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.z3rotheone.audiotoolz.AppViewModel
import com.z3rotheone.audiotoolz.Tool
import com.z3rotheone.audiotoolz.media.SavedFile

val Tool.icon: ImageVector
    get() = when (this) {
        Tool.TRIM -> Icons.Rounded.ContentCut
        Tool.MERGE -> Icons.AutoMirrored.Rounded.CallMerge
        Tool.SPLIT -> Icons.AutoMirrored.Rounded.CallSplit
        Tool.PITCH -> Icons.Rounded.SwapVert
        Tool.SPEED -> Icons.Rounded.Speed
        Tool.REVERB -> Icons.Rounded.SurroundSound
        Tool.NOISE -> Icons.Rounded.AutoFixHigh
        Tool.EXTRACT -> Icons.Rounded.VideoFile
    }

@Composable
fun HomeScreen(vm: AppViewModel, pickers: Pickers) {
    val insets = WindowInsets.safeDrawing.asPaddingValues()
    val dir = LocalLayoutDirection.current
    val full: (androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope.() -> GridItemSpan) =
        { GridItemSpan(maxLineSpan) }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(158.dp),
        modifier = Modifier
            .fillMaxSize()
            .background(Toolz.Bg),
        contentPadding = PaddingValues(
            start = 16.dp + insets.calculateStartPadding(dir),
            end = 16.dp + insets.calculateEndPadding(dir),
            top = 20.dp + insets.calculateTopPadding(),
            bottom = 24.dp + insets.calculateBottomPadding()
        ),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(span = full) { Brand() }
        vm.incoming?.let { f ->
            item(span = full) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(Toolz.PurpleDeep)
                        .padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            f.name, style = MaterialTheme.typography.titleSmall,
                            maxLines = 1, overflow = TextOverflow.MiddleEllipsis
                        )
                        Text(
                            "Pick a tool to use on it",
                            style = MaterialTheme.typography.bodySmall, color = Toolz.PurpleSoft
                        )
                    }
                    IconButton(vm::dismissIncoming) { Icon(Icons.Rounded.Close, "Don't use this file") }
                }
            }
        }
        items(Tool.entries) { t ->
            ToolCard(t) { if (vm.open(t) == null) pickers.pickFor(t) }
        }
        item(span = full) { FolderCard(vm, pickers) }
        if (vm.recent.isNotEmpty()) {
            item(span = full) {
                Text(
                    "Saved lately",
                    Modifier.padding(top = 12.dp),
                    style = MaterialTheme.typography.titleMedium
                )
            }
            items(vm.recent, span = { GridItemSpan(maxLineSpan) }) { RecentRow(vm, it) }
        }
    }
}

@Composable
private fun Brand() {
    Row(
        Modifier.padding(bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Canvas(Modifier.size(36.dp)) {
            val h = floatArrayOf(0.35f, 0.7f, 1f, 0.55f, 0.8f, 0.3f)
            val w = size.width / (h.size * 2 - 1)
            h.forEachIndexed { i, v ->
                drawRoundRect(
                    if (i % 2 == 0) Toolz.Purple else Toolz.PurpleSoft,
                    Offset(i * 2 * w, size.height * (1 - v) / 2),
                    Size(w, size.height * v), CornerRadius(w / 2, w / 2)
                )
            }
        }
        Text("Audio Toolz", style = MaterialTheme.typography.headlineMedium)
    }
}

@Composable
private fun ToolCard(tool: Tool, onClick: () -> Unit) {
    Column(
        Modifier
            .clip(RoundedCornerShape(20.dp))
            .background(Toolz.Panel)
            .clickable(onClick = onClick)
            .heightIn(min = 138.dp)
            .fillMaxWidth()
            .padding(16.dp)
    ) {
        IconTile(tool.icon)
        Text(
            tool.title, Modifier.padding(top = 12.dp),
            style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis
        )
        Text(tool.blurb, style = MaterialTheme.typography.bodySmall, color = Toolz.TextDim)
    }
}

@Composable
fun FolderCard(vm: AppViewModel, pickers: Pickers) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(Toolz.Panel)
            .clickable(onClickLabel = "Change save folder") { pickers.pickFolder() }
            .padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Rounded.Folder, null, tint = Toolz.Purple)
        Column(
            Modifier
                .weight(1f)
                .padding(horizontal = 14.dp)
        ) {
            Text("Save folder", style = MaterialTheme.typography.bodySmall, color = Toolz.TextDim)
            Text(
                vm.folderLabel, style = MaterialTheme.typography.titleSmall,
                maxLines = 2, overflow = TextOverflow.Ellipsis
            )
        }
        if (vm.hasCustomFolder) TextButton(vm::useDefaultFolder) { Text("Reset") }
        TextButton(pickers.pickFolder) { Text("Change") }
    }
}

@Composable
private fun RecentRow(vm: AppViewModel, f: SavedFile) {
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Toolz.Panel)
            .clickable(onClickLabel = "Play") { playOutside(context, vm, f) }
            .padding(start = 14.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Rounded.MusicNote, null, tint = Toolz.Purple)
        Column(
            Modifier
                .weight(1f)
                .padding(horizontal = 12.dp)
        ) {
            Text(
                f.name, style = MaterialTheme.typography.titleSmall,
                maxLines = 1, overflow = TextOverflow.MiddleEllipsis
            )
            Text(
                "${clock(f.seconds, false)}  ·  ${fileSize(f.bytes)}",
                style = MaterialTheme.typography.bodySmall.merge(Digits), color = Toolz.TextDim
            )
        }
        IconButton({ menu = true }) {
            Icon(Icons.Rounded.MoreVert, "More for ${f.name}")
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem(
                    { Text("Play") }, { menu = false; playOutside(context, vm, f) },
                    leadingIcon = { Icon(Icons.Rounded.PlayArrow, null) }
                )
                DropdownMenuItem({ Text("Share") }, { menu = false; share(context, vm, listOf(f)) })
                DropdownMenuItem({ Text("Edit with a tool") }, { menu = false; vm.editRecent(f) })
                DropdownMenuItem({ Text("Take off this list") }, { menu = false; vm.forgetRecent(f) })
            }
        }
    }
}
