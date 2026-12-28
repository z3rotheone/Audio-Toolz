package com.z3rotheone.audiotoolz.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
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
import com.z3rotheone.audiotoolz.AppViewModel
import com.z3rotheone.audiotoolz.Tool
import com.z3rotheone.audiotoolz.media.SavedFile

/** Opens the system pickers from anywhere in the app. */
class Pickers(val pickFor: (Tool) -> Unit, val pickFolder: () -> Unit)

@Composable
fun App(vm: AppViewModel) {
    val context = LocalContext.current
    val one = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.load(listOf(uri))
    }
    val many = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        vm.load(uris)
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
                    else -> one.launch(MEDIA)
                }
            }
        },
        pickFolder = { guard(vm) { folder.launch(vm.storage.folder) } }
    )

    val tool = vm.tool
    if (tool == null) HomeScreen(vm, pickers) else {
        BackHandler(enabled = vm.busy == null) { vm.goHome() }
        if (tool == Tool.MERGE) MergeScreen(vm, pickers) else EditorScreen(vm, tool, pickers)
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
                        color = Toolz.Purple,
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
        context.startActivity(Intent.createChooser(i, "Play with"))
    } catch (e: Exception) {
        vm.message = "No app on your phone could play this file."
    }
}

fun share(context: Context, vm: AppViewModel, files: List<SavedFile>) {
    val here = files.filter { vm.storage.exists(it.uri) }
    if (here.isEmpty()) {
        files.firstOrNull()?.let(vm::checkExists)
        return
    }
    val i = if (here.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, here[0].uri)
    else Intent(Intent.ACTION_SEND_MULTIPLE)
        .putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList<Uri>(here.map { it.uri }))
    i.setType(if (here.size == 1) here[0].mime else "audio/*")
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    try {
        context.startActivity(Intent.createChooser(i, null))
    } catch (e: Exception) {
        vm.message = "Sharing didn't work. The file is still in your save folder."
    }
}
