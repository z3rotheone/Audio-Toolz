package com.z3rotheone.avt.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.CallMerge
import androidx.compose.material.icons.automirrored.rounded.CallSplit
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.SurroundSound
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.VideoFile
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.z3rotheone.avt.AppViewModel
import com.z3rotheone.avt.Side
import com.z3rotheone.avt.Tool
import com.z3rotheone.avt.media.SavedFile
import com.z3rotheone.avt.media.Storage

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
        Tool.VIDEO -> Side.VIDEO.icon
        Tool.PICS -> Side.PICS.icon
    }

/** A page with a title and a way back to the home screen. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SidePage(vm: AppViewModel, title: String, content: @Composable (PaddingValues) -> Unit) {
    val back = { vm.goHome() }
    BackHandler(onBack = back)
    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                title = { Text(title, style = MaterialTheme.typography.titleLarge) },
                navigationIcon = { IconButton(back) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent, scrolledContainerColor = Color.Transparent)
            )
        },
        content = content
    )
}

/** All the audio tools. */
@Composable
fun AudioScreen(vm: AppViewModel, pickers: Pickers) = SidePage(vm, Side.AUDIO.label) { pad ->
    LazyVerticalGrid(
        columns = GridCells.Adaptive(158.dp),
        modifier = Modifier
            .fillMaxSize()
            .padding(pad),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        vm.incoming?.let {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Waiting(it.name, "Pick a tool to use on it", vm::dismissIncoming)
            }
        }
        items(Tool.entries.filter { it.side == Side.AUDIO }) { t ->
            Column(
                Modifier
                    .clip(RoundedCornerShape(20.dp))
                    .background(Toolz.Panel)
                    .clickable { if (vm.open(t) == null) pickers.pickFor(t) }
                    .heightIn(min = 138.dp)
                    .fillMaxWidth()
                    .padding(16.dp)
            ) {
                Icon(t.icon, null, Modifier.size(34.dp), tint = Toolz.Tool)
                Text(
                    t.title, Modifier.padding(top = 14.dp),
                    style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                Text(t.blurb, style = MaterialTheme.typography.bodySmall, color = Toolz.TextDim)
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }) { EndSpace() }
    }
}

/** Where files go, and what was saved lately. */
@Composable
fun SavedScreen(vm: AppViewModel, pickers: Pickers) = SidePage(vm, "Saved files") { pad ->
    LazyColumn(
        Modifier
            .fillMaxSize()
            .padding(pad),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { FolderCard(vm, pickers) }
        if (vm.recent.isEmpty()) item {
            Text(
                "Files you save show up here, ready to open or send again.",
                Modifier.padding(top = 12.dp),
                style = MaterialTheme.typography.bodyLarge, color = Toolz.TextDim
            )
        }
        items(vm.recent, key = { it.uri.toString() }) { RecentRow(vm, it) }
        item { EndSpace() }
    }
}

@Composable
private fun FolderCard(vm: AppViewModel, pickers: Pickers) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(Toolz.Panel)
            .clickable(onClickLabel = "Change save folder") { pickers.pickFolder() }
            .padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Rounded.Folder, null, tint = MaterialTheme.colorScheme.primary)
        Column(
            Modifier
                .weight(1f)
                .padding(horizontal = 14.dp)
        ) {
            Text("Save folder", style = MaterialTheme.typography.bodySmall, color = Toolz.TextDim)
            Text(
                if (vm.hasCustomFolder) vm.folderLabel else Side.entries.joinToString(", ") {
                    // An invisible joiner keeps each name in one piece when the line wraps.
                    Storage.defaultLabel(it).replace("/", "\u2060/\u2060")
                },
                style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis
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
    val side = Storage.sideOf(f.mime)
    val open = if (f.isPicture) "Open" else "Play"
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Toolz.Panel)
            .clickable(onClickLabel = open) { playOutside(context, vm, f) }
            .padding(start = 14.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(side.icon, side.label, tint = Toolz.Tool)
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
                if (f.isPicture) fileSize(f.bytes) else "${clock(f.seconds, false)}  ·  ${fileSize(f.bytes)}",
                style = MaterialTheme.typography.bodySmall.merge(Digits), color = Toolz.TextDim
            )
        }
        IconButton({ menu = true }) {
            Icon(Icons.Rounded.MoreVert, "More for ${f.name}")
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem({ Text(open) }, { menu = false; playOutside(context, vm, f) })
                ShareTo.entries.forEach { to ->
                    DropdownMenuItem({ Text(to.label) }, { menu = false; sendTo(context, vm, listOf(f), to) })
                }
                DropdownMenuItem({ Text("More apps") }, { menu = false; share(context, vm, listOf(f)) })
                DropdownMenuItem({ Text("Edit") }, { menu = false; vm.editRecent(f) })
                DropdownMenuItem({ Text("Take off this list") }, { menu = false; vm.forgetRecent(f) })
            }
        }
    }
}
