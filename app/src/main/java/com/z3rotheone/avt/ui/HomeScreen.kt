package com.z3rotheone.avt.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.z3rotheone.avt.AppViewModel
import com.z3rotheone.avt.Page
import com.z3rotheone.avt.R
import com.z3rotheone.avt.Side
import com.z3rotheone.avt.Tool
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

val Side.icon: ImageVector
    get() = when (this) {
        Side.AUDIO -> Icons.Rounded.GraphicEq
        Side.VIDEO -> Icons.Rounded.Movie
        Side.PICS -> Icons.Rounded.Image
    }

/** Three buttons, one for each side of the app. */
@Composable
fun HomeScreen(vm: AppViewModel, pickers: Pickers) {
    val go: (Side) -> Unit = { s ->
        when (s) {
            // Keeps a waiting file, so the next tool picked opens it.
            Side.AUDIO -> vm.page = Page.AUDIO
            Side.VIDEO -> if (vm.open(Tool.VIDEO) == null) pickers.pickFor(Tool.VIDEO)
            Side.PICS -> {
                vm.dismissIncoming()
                vm.open(Tool.PICS)
                pickers.pickFor(Tool.PICS)
            }
        }
    }
    Column(
        Modifier
            .fillMaxSize()
            .background(Toolz.Bg)
            .safeDrawingPadding()
            .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 4.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Brand(vm.updater.versionName)
        vm.update?.let { u ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Toolz.PurpleDeep)
                    .padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Update ready", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "Version ${u.name}",
                        style = MaterialTheme.typography.bodySmall.merge(Digits), color = Toolz.PurpleSoft
                    )
                }
                Button(vm::installUpdate) { Text("Update") }
            }
        }
        vm.incoming?.let { Waiting(it.name, "Edit it in Video, or use its sound in Audio", vm::dismissIncoming) }
        Side.entries.forEach { s -> SideButton(s, Modifier.weight(1f)) { go(s) } }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton({ vm.page = Page.SAVED }) {
                Icon(Icons.Rounded.Folder, null, Modifier.size(20.dp))
                Text("Saved files", Modifier.padding(start = 8.dp))
            }
            Spacer(Modifier.weight(1f))
            TextButton({ vm.checkForUpdate() }, enabled = !vm.checkingForUpdate) {
                Text(if (vm.checkingForUpdate) "Checking…" else "Check for updates")
            }
        }
    }
}

@Composable
private fun Brand(version: String) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Image(painterResource(R.drawable.avt_logo), "AVT", Modifier.size(92.dp))
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                "Audio Video Toolz",
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                maxLines = 2
            )
            Text(
                "Version $version",
                style = MaterialTheme.typography.bodySmall.merge(Digits), color = Toolz.TextDim
            )
        }
    }
}

/** A file from another app, waiting to be used. */
@Composable
fun Waiting(name: String, hint: String, onDismiss: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Toolz.PurpleDeep)
            .padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
            Text(hint, style = MaterialTheme.typography.bodySmall, color = Toolz.PurpleSoft)
        }
        IconButton(onDismiss) { Icon(Icons.Rounded.Close, "Don't use this file") }
    }
}

@Composable
private fun SideButton(side: Side, modifier: Modifier, onClick: () -> Unit) {
    val t = side.tint
    val shape = RoundedCornerShape(28.dp)
    Box(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Brush.horizontalGradient(listOf(t.deep.copy(alpha = 0.75f), Toolz.Panel)))
            .border(1.dp, Brush.verticalGradient(listOf(t.main.copy(alpha = 0.45f), t.main.copy(alpha = 0.08f))), shape)
            .clickable(role = Role.Button, onClick = onClick)
    ) {
        Canvas(Modifier.fillMaxSize()) { art(side, t.main) }
        Row(
            Modifier
                .fillMaxHeight()
                .fillMaxWidth(0.72f)
                .padding(start = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Box(
                Modifier
                    .size(60.dp)
                    .clip(RoundedCornerShape(19.dp))
                    .background(t.main),
                contentAlignment = Alignment.Center
            ) { Icon(side.icon, null, Modifier.size(34.dp), tint = t.on) }
            Column {
                Text(
                    side.label, color = t.main,
                    style = MaterialTheme.typography.headlineMedium
                )
                Text(side.blurb, style = MaterialTheme.typography.bodyMedium, color = Toolz.TextDim)
            }
        }
    }
}

/** The pictures on the buttons, after the three letters of the logo: a sound wave, film and a shutter. */
private fun DrawScope.art(side: Side, ink: Color) {
    val r = (size.height * 0.36f).coerceAtMost(size.width * 0.2f)
    val c = Offset(size.width - r * 0.98f, size.height / 2)
    when (side) {
        Side.AUDIO -> {
            val gap = 9.dp.toPx()
            val n = (r * 2.3f / gap).toInt()
            for (i in 0..n) {
                val x = size.width - 12.dp.toPx() - i * gap
                val at = i.toFloat() / n
                val swell = exp(-((at - 0.45f) * (at - 0.45f)) * 9f)
                val tall = r * (0.12f + swell * (0.55f + 0.42f * sin(i * 2.1f + 0.6f)))
                drawLine(
                    ink.copy(alpha = 0.62f * (1 - at * 0.75f)), Offset(x, c.y - tall), Offset(x, c.y + tall),
                    4.dp.toPx(), StrokeCap.Round
                )
            }
        }
        Side.VIDEO -> {
            rotate(14f, c) {
                val w = r * 0.9f
                val left = c.x - w / 2
                drawRect(ink.copy(alpha = 0.13f), Offset(left, -size.height), Size(w, size.height * 3))
                val hole = w * 0.13f
                var y = -size.height * 0.4f
                while (y < size.height * 1.4f) {
                    for (x in floatArrayOf(left + hole * 0.45f, left + w - hole * 1.45f)) drawRoundRect(
                        ink.copy(alpha = 0.34f), Offset(x, y), Size(hole, hole * 1.25f), CornerRadius(hole * 0.25f)
                    )
                    y += hole * 2.3f
                }
            }
            val p = r * 0.42f
            val play = Path().apply {
                moveTo(c.x - p * 0.62f, c.y - p)
                lineTo(c.x + p, c.y)
                lineTo(c.x - p * 0.62f, c.y + p)
                close()
            }
            drawPath(play, ink.copy(alpha = 0.9f))
            drawPath(play, ink.copy(alpha = 0.9f), style = Stroke(p * 0.32f, join = StrokeJoin.Round))
        }
        Side.PICS -> {
            val ring = r * 0.86f
            val open = ring * 0.46f
            val line = Stroke(3.dp.toPx(), cap = StrokeCap.Round)
            drawCircle(ink.copy(alpha = 0.10f), ring, c)
            drawCircle(ink.copy(alpha = 0.65f), ring, c, style = line)
            // Each blade edge runs along one side of the opening and on to the rim.
            for (k in 0 until 6) {
                val a = Offset(c.x + open * cos(k * PI / 3).toFloat(), c.y + open * sin(k * PI / 3).toFloat())
                val b = Offset(c.x + open * cos((k + 1) * PI / 3).toFloat(), c.y + open * sin((k + 1) * PI / 3).toFloat())
                val long = hypot(b.x - a.x, b.y - a.y)
                val d = Offset((b.x - a.x) / long, (b.y - a.y) / long)
                val f = Offset(a.x - c.x, a.y - c.y)
                val along = f.x * d.x + f.y * d.y
                val reach = -along + sqrt(along * along - (f.x * f.x + f.y * f.y - ring * ring))
                drawLine(
                    ink.copy(alpha = 0.65f), a, Offset(a.x + d.x * reach, a.y + d.y * reach),
                    3.dp.toPx(), StrokeCap.Round
                )
            }
        }
    }
}

/** Space at the end of a scrolling page, so the last thing on it clears the bottom of the screen. */
@Composable
fun EndSpace() = Spacer(Modifier.height(16.dp))
