package com.z3rotheone.avt.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.z3rotheone.avt.AppViewModel
import com.z3rotheone.avt.Page
import com.z3rotheone.avt.Side
import com.z3rotheone.avt.Tool
import com.z3rotheone.avt.media.SavedFile

/** Opens the system pickers from anywhere in the app. */
class Pickers(val pickFor: (Tool) -> Unit, val pickFolder: () -> Unit, val pickSong: () -> Unit)

@Composable
fun App(vm: AppViewModel) {
    val context = LocalContext.current
    val one = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.load(listOf(uri))
    }
    val many = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        vm.load(uris)
    }
    // Android's own gallery picker: thumbnails instead of file names, and no permission needed.
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(50)) { uris ->
        vm.load(uris)
    }
    val picture = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) vm.load(listOf(uri))
    }
    val song = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.editor?.attach(uri)
    }
    val folder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) vm.chooseFolder(uri)
    }
    val pickers = Pickers(
        pickFor = { tool ->
            guard(vm) {
                when (tool) {
                    Tool.MERGE -> many.launch(MEDIA)
                    Tool.EXTRACT -> one.launch(arrayOf("video/*"))
                    Tool.VIDEO -> gallery.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                    )
                    Tool.PICS -> picture.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    else -> one.launch(MEDIA)
                }
            }
        },
        pickFolder = { guard(vm) { folder.launch(vm.storage.folder) } },
        pickSong = { guard(vm) { song.launch(MEDIA) } }
    )

    val tool = vm.tool
    val editor = vm.editor
    val pics = vm.pics
    when {
        tool == null -> when (vm.page) {
            Page.HOME -> HomeScreen(vm, pickers)
            Page.AUDIO -> SideTheme(Side.AUDIO) { AudioScreen(vm, pickers) }
            Page.SAVED -> SavedScreen(vm, pickers)
        }
        editor != null -> SideTheme(Side.VIDEO) { VideoScreen(vm, editor, pickers) }
        pics != null -> SideTheme(Side.PICS) { PicScreen(vm, pics, pickers) }
        else -> {
            BackHandler(enabled = vm.busy == null) { vm.leaveTool() }
            SideTheme(Side.AUDIO) {
                if (tool == Tool.MERGE) MergeScreen(vm, pickers) else EditorScreen(vm, tool, pickers)
            }
        }
    }

    vm.result?.let { ResultSheet(vm, it) }

    vm.busy?.let { b ->
        AlertDialog(
            onDismissRequest = {},
            properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
            confirmButton = { TextButton(vm::cancelWork) { Text("Cancel") } },
            title = { Text(b.label, maxLines = 2, overflow = TextOverflow.Ellipsis) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    LinearProgressIndicator(
                        progress = { b.progress },
                        modifier = Modifier.fillMaxWidth(),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = Toolz.PanelHigh,
                        drawStopIndicator = {}
                    )
                    Text(
                        "${(b.progress * 100).toInt()}%",
                        style = MaterialTheme.typography.bodyMedium.merge(Digits),
                        color = Toolz.TextDim
                    )
                }
            }
        )
    }

    vm.message?.let { m ->
        AlertDialog(
            onDismissRequest = { vm.message = null },
            confirmButton = { TextButton({ vm.message = null }) { Text("OK") } },
            text = { Text(m, style = MaterialTheme.typography.bodyLarge, color = Toolz.Text) }
        )
    }
}

private val MEDIA = arrayOf("audio/*", "video/*", "application/ogg")

private fun guard(vm: AppViewModel, block: () -> Unit) {
    try {
        block()
    } catch (e: ActivityNotFoundException) {
        vm.message = "Your phone has no file picker to open. Turn on the Files app and try again."
    }
}

fun playOutside(context: Context, vm: AppViewModel, f: SavedFile) {
    if (!vm.checkExists(f)) return
    val i = Intent(Intent.ACTION_VIEW).setDataAndType(f.uri, f.mime)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    try {
        context.startActivity(Intent.createChooser(i, if (f.isPicture) "Open with" else "Play with"))
    } catch (e: Exception) {
        vm.message = "No app on your phone could open this file."
    }
}
