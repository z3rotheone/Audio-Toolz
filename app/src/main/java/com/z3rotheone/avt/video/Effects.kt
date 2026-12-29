@file:OptIn(UnstableApi::class)

package com.z3rotheone.avt.video

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Effect
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.Crop as CropEffect
import androidx.media3.effect.MatrixTransformation
import androidx.media3.effect.RgbMatrix
import kotlin.math.max
import kotlin.math.min

/** Everything done to one clip's own picture, in order. Media3 does these in a single step. */
fun pictureEffects(c: Clip, fill: Boolean, outW: Int, outH: Int): List<Effect> = buildList {
    // The picture runs from -1 to 1 here, with up as positive.
    if (!c.crop.isFull) add(
        CropEffect(c.crop.left * 2 - 1, c.crop.right * 2 - 1, 1 - c.crop.bottom * 2, 1 - c.crop.top * 2)
    )
    add(Placement(c, fill, outW, outH))
}

/**
 * Puts a clip into the finished frame: turned, flipped, sized to fit or fill, zoomed and
 * moved. Doing it in one step means the picture is only resampled once, so it stays sharp.
 */
class Placement(private val clip: Clip, private val fill: Boolean, private val outW: Int, private val outH: Int) :
    MatrixTransformation {
    private val matrix = Matrix()

    override fun configure(inputWidth: Int, inputHeight: Int): Size {
        val w = inputWidth.toFloat()
        val h = inputHeight.toFloat()
        val odd = clip.turns % 2 != 0
        val sx = outW / (if (odd) h else w)
        val sy = outH / (if (odd) w else h)
        val s = (if (fill) max(sx, sy) else min(sx, sy)) * clip.zoom
        // The frame runs from -1 to 1 with up as positive, so work in pixels in between.
        matrix.reset()
        matrix.postScale(w / 2, h / 2)
        if (clip.flip) matrix.postScale(-1f, 1f)
        matrix.postRotate(-90f * clip.turns)
        matrix.postScale(s, s)
        matrix.postScale(2f / outW, 2f / outH)
        matrix.postTranslate(2 * clip.panX, -2 * clip.panY)
        return Size(outW, outH)
    }

    override fun getMatrix(presentationTimeUs: Long): Matrix = matrix

    // Averages pixels when shrinking, so fine detail doesn't shimmer and waste bits.
    override fun getGlTextureMinFilter(): Int = C.TEXTURE_MIN_FILTER_LINEAR_MIPMAP_LINEAR
}

/** The colour look. */
class Colours(look: Look) : RgbMatrix {
    private val table = look.forGl()
    override fun getMatrix(presentationTimeUs: Long, useHdr: Boolean): FloatArray = table
}

/** Fading from, to and through black. Goes last, so it covers the captions as well. */
class Fades(private val project: Project) : RgbMatrix {
    override fun getMatrix(presentationTimeUs: Long, useHdr: Boolean): FloatArray {
        val clear = 1f - project.blackAt(presentationTimeUs / 1e6)
        return FloatArray(16) { if (it == 15) 1f else if (it % 5 == 0) clear else 0f }
    }
}

/** All the captions, drawn once and redrawn only when a different set is showing. */
class CaptionLayer(private val captions: List<Caption>, w: Int, h: Int) : BitmapOverlay() {
    private val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    private var shown: List<Caption>? = null

    override fun getBitmap(presentationTimeUs: Long): Bitmap {
        val now = captions.filter { it.shownAt(presentationTimeUs / 1e6) }
        if (now != shown) {
            shown = now
            bitmap.eraseColor(Color.TRANSPARENT)
            val canvas = Canvas(bitmap)
            now.forEach { CaptionPainter.draw(canvas, it, bitmap.width.toFloat(), bitmap.height.toFloat()) }
        }
        return bitmap
    }
}
