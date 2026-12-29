package com.z3rotheone.avt.pics

import android.app.ActivityManager
import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrixColorFilter
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.net.Uri
import com.z3rotheone.avt.media.AudioException
import com.z3rotheone.avt.video.Caption
import com.z3rotheone.avt.video.CaptionPainter
import com.z3rotheone.avt.video.Crop
import com.z3rotheone.avt.video.Look
import java.io.File
import java.io.IOException
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** A picture that has been opened. [small] is a copy just big enough for the screen. */
class Photo(val uri: Uri, val name: String, val width: Int, val height: Int, val small: Bitmap, val png: Boolean)

/** Everything done to a picture. The picture is flipped, then turned, then cropped and coloured. */
data class Pic(
    /** The part that is kept, measured on the picture as it is in the file. */
    val crop: Crop = Crop(),
    /** Quarter turns clockwise. */
    val turns: Int = 0,
    val flip: Boolean = false,
    val look: Look = Look(),
    val captions: List<Caption> = emptyList()
) {
    val sideways: Boolean get() = turns % 2 != 0
}

enum class PicFormat(val label: String, val ext: String, val mime: String) {
    JPG("JPG", "jpg", "image/jpeg"), PNG("PNG", "png", "image/png")
}

/** [longest] is the most pixels along the longer side, or null for all of them. */
enum class PicSize(val label: String, val longest: Int?) {
    FULL("Full size", null), MEDIUM("Medium", 2048), SMALL("Small", 1080)
}

/** Draws an edited picture. The screen and the saved file share this, so they always match. */
object PicPainter {
    /** Fills [w] by [h] with the part of [photo] inside [crop], with the edits in [pic] applied. */
    fun draw(canvas: Canvas, photo: Bitmap, pic: Pic, w: Float, h: Float, crop: Crop = pic.crop, words: Boolean = true) {
        val kept = photo.width * crop.width to photo.height * crop.height
        val m = Matrix()
        m.postTranslate(-photo.width * crop.centerX, -photo.height * crop.centerY)
        if (pic.flip) m.postScale(-1f, 1f)
        m.postRotate(90f * pic.turns)
        m.postScale(
            w / (if (pic.sideways) kept.second else kept.first),
            h / (if (pic.sideways) kept.first else kept.second)
        )
        m.postTranslate(w / 2, h / 2)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
        if (!pic.look.isPlain) paint.colorFilter = ColorMatrixColorFilter(pic.look.forCanvas())
        canvas.save()
        canvas.clipRect(0f, 0f, w, h)
        canvas.drawBitmap(photo, m, paint)
        if (words) pic.captions.forEach { CaptionPainter.draw(canvas, it, w, h) }
        canvas.restore()
    }
}

/** Opens pictures and writes finished ones. */
class PicFile(private val context: Context) {

    fun open(uri: Uri, name: String): Photo {
        var w = 0
        var h = 0
        var type = ""
        val small = try {
            ImageDecoder.decodeBitmap(source(uri)) { d, info, _ ->
                w = info.size.width
                h = info.size.height
                type = info.mimeType
                d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                d.setTargetColorSpace(SRGB)
                val s = SCREEN.toFloat() / max(w, h)
                if (s < 1) d.setTargetSize(max(1, (w * s).roundToInt()), max(1, (h * s).roundToInt()))
            }
        } catch (e: IOException) {
            throw AudioException("That picture couldn't be opened. It may be damaged, moved or deleted.")
        } catch (e: SecurityException) {
            throw AudioException("AVT isn't allowed to open that picture any more. Pick it again.")
        }
        // Smooths fine detail when the picture is drawn smaller than it is.
        small.setHasMipMap(true)
        return Photo(uri, name, w, h, small, png = type == "image/png")
    }

    /** How big the finished picture will be. */
    fun size(photo: Photo, pic: Pic, size: PicSize): Pair<Int, Int> {
        val w = photo.width * pic.crop.width
        val h = photo.height * pic.crop.height
        val s = scale(max(w, h), size)
        val a = max(1, (w * s).roundToInt())
        val b = max(1, (h * s).roundToInt())
        return if (pic.sideways) b to a else a to b
    }

    private fun scale(long: Float, size: PicSize) = min(1f, (size.longest ?: Int.MAX_VALUE) / long)

    /** Writes the finished picture and returns its width and height. */
    fun write(photo: Photo, pic: Pic, size: PicSize, format: PicFormat, out: File): Pair<Int, Int> {
        val w = photo.width * pic.crop.width
        val h = photo.height * pic.crop.height
        var s = scale(max(w, h), size)
        // Working on a picture needs two copies of it, at four bytes for every pixel.
        val memory = ActivityManager.MemoryInfo().also { context.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }
        val most = (memory.availMem * 0.4 / 8).coerceAtLeast(4e6)
        s = min(s, sqrt(most / (w * h)).toFloat())
        while (true) {
            try {
                return write(photo, pic, s, format, out)
            } catch (e: OutOfMemoryError) {
                if (w * s < 600 || h * s < 600) throw e
                s *= 0.7f
            }
        }
    }

    private fun write(photo: Photo, pic: Pic, scale: Float, format: PicFormat, out: File): Pair<Int, Int> {
        val fullW = max(1, (photo.width * scale).roundToInt())
        val fullH = max(1, (photo.height * scale).roundToInt())
        val c = pic.crop
        val r = Rect(
            (c.left * fullW).roundToInt().coerceIn(0, fullW - 1), (c.top * fullH).roundToInt().coerceIn(0, fullH - 1),
            (c.right * fullW).roundToInt(), (c.bottom * fullH).roundToInt()
        )
        r.right = r.right.coerceIn(r.left + 1, fullW)
        r.bottom = r.bottom.coerceIn(r.top + 1, fullH)
        val part = try {
            ImageDecoder.decodeBitmap(source(photo.uri)) { d, info, _ ->
                d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                d.setTargetColorSpace(SRGB)
                if (info.size.width != fullW || info.size.height != fullH) d.setTargetSize(fullW, fullH)
                if (r.width() < fullW || r.height() < fullH) d.crop = r
            }
        } catch (e: IOException) {
            throw AudioException("The original picture is gone. It may have been moved or deleted.")
        }
        val (w, h) = if (pic.sideways) part.height to part.width else part.width to part.height
        val done = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(done)
        if (format == PicFormat.JPG) canvas.drawColor(Color.WHITE) // JPG can't be see-through
        PicPainter.draw(canvas, part, pic, w.toFloat(), h.toFloat(), Crop())
        part.recycle()
        val kind = if (format == PicFormat.JPG) Bitmap.CompressFormat.JPEG else Bitmap.CompressFormat.PNG
        val ok = out.outputStream().buffered().use { done.compress(kind, 95, it) }
        done.recycle()
        if (!ok) throw AudioException("The picture couldn't be written. Your phone may be low on space.")
        return w to h
    }

    private fun source(uri: Uri): ImageDecoder.Source =
        if (uri.scheme == ContentResolver.SCHEME_FILE) ImageDecoder.createSource(File(uri.path!!))
        else ImageDecoder.createSource(context.contentResolver, uri)

    private companion object {
        /** Plenty for a phone screen, whichever way round the picture is. */
        const val SCREEN = 2560

        // One ordinary colour range from start to finish, so other apps show the same colours.
        val SRGB: ColorSpace = ColorSpace.get(ColorSpace.Named.SRGB)
    }
}
