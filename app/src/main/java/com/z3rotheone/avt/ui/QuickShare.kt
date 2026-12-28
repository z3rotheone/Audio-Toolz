package com.z3rotheone.avt.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Telephony
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import com.z3rotheone.avt.AppViewModel
import com.z3rotheone.avt.media.SavedFile

/** Apps a finished file can be handed to in one tap. */
enum class ShareTo(val label: String, val icon: ImageVector) {
    TEXT("Text message", Icons.Rounded.Sms),
    DISCORD("Discord", Icons.Rounded.Forum);

    /** The app to open, or null if there isn't one on this phone. */
    fun app(context: Context): String? {
        val pkg = when (this) {
            TEXT -> Telephony.Sms.getDefaultSmsPackage(context)
            DISCORD -> "com.discord"
        } ?: return null
        val there = runCatching { context.packageManager.getPackageInfo(pkg, 0) }.isSuccess
        return pkg.takeIf { there }
    }

    val missing: String
        get() = when (this) {
            TEXT -> "Your phone has no texting app set up."
            DISCORD -> "Discord isn't installed on this phone."
        }
}

/** "Text message" and "Discord", side by side, each showing the icon of the app it opens. */
@Composable
fun QuickShareRow(vm: AppViewModel, files: List<SavedFile>) {
    val context = LocalContext.current
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ShareTo.entries.forEach { to ->
            val picture = remember(to) {
                runCatching {
                    to.app(context)?.let {
                        context.packageManager.getApplicationIcon(it).toBitmap(96, 96).asImageBitmap()
                    }
                }.getOrNull()
            }
            Row(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Toolz.PanelHigh)
                    .clickable(role = Role.Button) { sendTo(context, vm, files, to) }
                    .heightIn(min = 56.dp)
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally)
            ) {
                if (picture != null) Image(picture, null, Modifier.size(28.dp))
                else Icon(to.icon, null, Modifier.size(24.dp), tint = Toolz.PurpleSoft)
                Text(to.label, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

fun sendTo(context: Context, vm: AppViewModel, files: List<SavedFile>, to: ShareTo) {
    val app = to.app(context)
    if (app == null) {
        vm.message = to.missing
        return
    }
    val i = sendIntent(vm, files) ?: return
    try {
        context.startActivity(i.setPackage(app))
    } catch (e: ActivityNotFoundException) {
        // The app is there but won't take this kind of file directly, so offer everything.
        share(context, vm, files)
    }
}

/** The normal Android share sheet. */
fun share(context: Context, vm: AppViewModel, files: List<SavedFile>) {
    val i = sendIntent(vm, files) ?: return
    try {
        context.startActivity(Intent.createChooser(i, null))
    } catch (e: Exception) {
        vm.message = "Sharing didn't work. The file is still in your save folder."
    }
}

private fun sendIntent(vm: AppViewModel, files: List<SavedFile>): Intent? {
    val here = files.filter { vm.storage.exists(it.uri) }
    if (here.isEmpty()) {
        files.firstOrNull()?.let(vm::checkExists)
        return null
    }
    val i = if (here.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, here[0].uri)
    else Intent(Intent.ACTION_SEND_MULTIPLE)
        .putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList<Uri>(here.map { it.uri }))
    return i.setType(here.map { it.mime }.distinct().singleOrNull() ?: "*/*")
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
}
