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
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.ceil

/** Small pictures for the timeline, and full photos for the preview, loaded in the background. */
class Thumbs(private val context: Context, private val scope: CoroutineScope, private val probe: VideoProbe) {
    private val small = mutableStateMapOf<Pair<Uri, Int>, ImageBitmap>()
    private val photos = mutableStateMapOf<Uri, ImageBitmap>()
    private val jobs = HashMap<Uri, Job>()

    private fun count(c: Clip) = if (c.photo) 1 else ceil(c.length).toInt().coerceIn(3, MOST)

    /** The nearest picture that has loaded for this moment of the source. */
    fun at(c: Clip, sec: Double): ImageBitmap? {
        if (c.photo) return small[c.uri to 0]
        val n = count(c)
        val want = (sec / c.length * n).toInt().coerceIn(0, n - 1)
        for (d in 0 until n) {
            small[c.uri to want - d]?.let { return it }
            small[c.uri to want + d]?.let { return it }
        }
        return null
    }

    fun photo(c: Clip): ImageBitmap? = photos[c.uri]

    fun load(c: Clip) {
        if (jobs.containsKey(c.uri)) return
        jobs[c.uri] = scope.launch {
            if (c.photo) {
                val big = withContext(Dispatchers.IO) { probe.loadPhoto(c.uri, 1600) } ?: return@launch
                photos[c.uri] = big.asImageBitmap()
                val h = HEIGHT
                val w = (h * big.width / big.height).coerceAtLeast(1)
                small[c.uri to 0] = Bitmap.createScaledBitmap(big, w, h, true).asImageBitmap()
                return@launch
            }
            val n = count(c)
            // Every fourth one first, so the strip fills in evenly.
            val order = (0 until n).sortedBy { if (it % 4 == 0) 0 else if (it % 2 == 0) 1 else 2 }
            withContext(Dispatchers.IO) {
                val m = MediaMetadataRetriever()
                try {
                    m.setDataSource(context, c.uri)
                    for (i in order) {
                        if (!isActive) break
                        val us = ((i + 0.5) * c.length / n * 1_000_000).toLong()
                        val w = (HEIGHT * c.width / c.height).coerceIn(16, 480)
                        val b = m.getScaledFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, w, HEIGHT)
                            ?: continue
                        withContext(Dispatchers.Main) { small[c.uri to i] = b.asImageBitmap() }
                    }
                } catch (e: Exception) {
                    // The timeline just stays plain for this clip.
                } finally {
                    m.release()
                }
            }
        }
    }

    fun clear() {
        jobs.values.forEach { it.cancel() }
        jobs.clear()
        small.clear()
        photos.clear()
    }

    private companion object {
        const val MOST = 40
        const val HEIGHT = 120
    }
}
