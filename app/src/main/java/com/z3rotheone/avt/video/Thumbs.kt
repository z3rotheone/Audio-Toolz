package com.z3rotheone.avt.video

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max

/**
 * Small pictures for the timeline, and full photos for the preview. A few from all over each
 * video load at the start. The rest load as they are looked at, finer the further in the
 * timeline is zoomed, so that zooming in really shows the moment you are cutting at.
 */
class Thumbs(private val context: Context, private val scope: CoroutineScope, private val probe: VideoProbe) {
    /** Picture number [n] of a video, counting in steps of [Zoom.seconds] of [level]. */
    private data class Key(val uri: Uri, val level: Int, val n: Int)

    private val small = mutableStateMapOf<Key, ImageBitmap>()
    private val photos = mutableStateMapOf<Uri, ImageBitmap>()
    private val films = HashMap<Uri, Clip>()
    private val asked = HashSet<Uri>()
    private val failed = HashSet<Key>()

    /** On screen and missing, most recently looked at last. */
    private val wanted = ArrayDeque<Key>()
    private val rough = ArrayDeque<Key>()
    private val fine = ArrayDeque<Key>() // the loaded ones that can be dropped again, oldest first
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private var worker: Job? = null

    private fun key(c: Clip, sec: Double, level: Int): Key {
        val step = Zoom.seconds(level)
        val last = max(0, ceil(c.length / step).toInt() - 1)
        return Key(c.uri, level, floor(sec / step).toInt().coerceIn(0, last))
    }

    /** The level the first rough set is loaded at. Never finer than a second, which is quick to read. */
    private fun base(c: Clip) = Zoom.level(c.length / 24).coerceAtLeast(0)

    /**
     * The best picture there is for this moment of the source, when pictures sit [apart] seconds
     * from each other on screen. Asks for the right one if it hasn't loaded yet.
     */
    fun at(c: Clip, sec: Double, apart: Double): ImageBitmap? {
        if (c.photo) return small[Key(c.uri, 0, 0)]
        val level = Zoom.level(apart)
        val k = key(c, sec, level)
        small[k]?.let { return it }
        want(k)
        for (l in level + 1..Zoom.COARSEST) small[key(c, sec, l)]?.let { return it }
        for (l in level - 1 downTo Zoom.FINEST) small[key(c, sec, l)]?.let { return it }
        val near = key(c, sec, base(c))
        for (d in 1..60) {
            small[near.copy(n = near.n - d)]?.let { return it }
            small[near.copy(n = near.n + d)]?.let { return it }
        }
        return null
    }

    private fun want(k: Key) {
        if (k in failed || k.uri !in films) return
        if (wanted.lastOrNull() == k) return
        wanted.remove(k)
        wanted.addLast(k)
        // Whatever scrolled past long ago isn't worth loading any more.
        if (wanted.size > 48) wanted.removeFirst()
        wake.trySend(Unit)
    }

    fun photo(c: Clip): ImageBitmap? = photos[c.uri]

    fun load(c: Clip) {
        if (!asked.add(c.uri)) return
        if (c.photo) {
            scope.launch {
                val big = withContext(Dispatchers.IO) { probe.loadPhoto(c.uri, 1600) } ?: return@launch
                photos[c.uri] = big.asImageBitmap()
                val w = (HEIGHT * big.width / big.height).coerceAtLeast(1)
                small[Key(c.uri, 0, 0)] = Bitmap.createScaledBitmap(big, w, HEIGHT, true).asImageBitmap()
            }
            return
        }
        films[c.uri] = c
        val level = base(c)
        val n = ceil(c.length / Zoom.seconds(level)).toInt().coerceAtLeast(1)
        // Every fourth one first, so the strip fills in evenly.
        (0 until n).sortedBy { if (it % 4 == 0) 0 else if (it % 2 == 0) 1 else 2 }
            .forEach { rough.addLast(Key(c.uri, level, it)) }
        if (worker == null) worker = scope.launch { work() }
        wake.trySend(Unit)
    }

    private fun next(): Key? {
        while (true) {
            val k = wanted.removeLastOrNull() ?: rough.removeFirstOrNull() ?: return null
            if (k !in small && k !in failed) return k
        }
    }

    private suspend fun work() {
        val open = LinkedHashMap<Uri, MediaMetadataRetriever>()
        try {
            for (ping in wake) while (true) {
                val k = next() ?: break
                val c = films[k.uri] ?: continue
                val b = withContext(Dispatchers.IO) { runCatching { read(open, c, k) }.getOrNull() }
                if (b == null) {
                    failed += k
                    continue
                }
                small[k] = b.asImageBitmap()
                if (k.level != base(c)) {
                    fine.addLast(k)
                    if (fine.size > MOST) small.remove(fine.removeFirst())
                }
            }
        } finally {
            withContext(NonCancellable + Dispatchers.IO) { open.values.forEach { runCatching { it.release() } } }
        }
    }

    private fun read(open: LinkedHashMap<Uri, MediaMetadataRetriever>, c: Clip, k: Key): Bitmap? {
        val m = open[c.uri] ?: MediaMetadataRetriever().also {
            it.setDataSource(context, c.uri)
            // A few files stay open, because opening one takes longer than reading a picture.
            if (open.size >= 3) open.remove(open.keys.first())?.release()
            open[c.uri] = it
        }
        val step = Zoom.seconds(k.level)
        val us = (((k.n + 0.5) * step).coerceAtMost(max(0.0, c.length - 0.05)) * 1_000_000).toLong()
        val w = (HEIGHT * c.width / c.height).coerceIn(16, 480)
        // Far out, the nearest frame that stands on its own will do and is much quicker.
        val exact = if (step < 1) m.getScaledFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST, w, HEIGHT) else null
        return exact ?: m.getScaledFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, w, HEIGHT)
    }

    fun clear() {
        worker?.cancel()
        wanted.clear()
        rough.clear()
        small.clear()
        photos.clear()
    }

    private companion object {
        const val HEIGHT = 132

        /** How many of the finer pictures to hold on to: a few dozen screens' worth. */
        const val MOST = 260
    }
}
