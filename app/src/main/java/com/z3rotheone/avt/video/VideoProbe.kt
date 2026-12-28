package com.z3rotheone.avt.video

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.z3rotheone.avt.media.AudioException
import java.io.File
import kotlin.math.max
import kotlin.math.min

/** Reads what a picked video or photo is, without decoding all of it. */
class VideoProbe(private val context: Context) {

    fun read(uri: Uri, name: String, id: Long): Clip = if (isPhoto(uri)) photo(uri, name, id) else video(uri, name, id)

    fun isPhoto(uri: Uri): Boolean {
        val type = if (uri.scheme == ContentResolver.SCHEME_CONTENT) context.contentResolver.getType(uri) else null
        if (type != null) return type.startsWith("image/")
        val ext = uri.lastPathSegment.orEmpty().substringAfterLast('.', "").lowercase()
        return ext in setOf("jpg", "jpeg", "png", "webp", "heic", "heif", "bmp")
    }

    private fun photo(uri: Uri, name: String, id: Long): Clip {
        val b = loadPhoto(uri, 64) ?: throw AudioException("That picture couldn't be opened.")
        // Ask for the real size, turned the same way round as the small copy.
        var w = 0
        var h = 0
        runCatching {
            ImageDecoder.decodeDrawable(source(uri)) { d, info, _ ->
                w = info.size.width
                h = info.size.height
                d.setTargetSampleSize(max(1, max(w, h) / 64))
            }
        }
        if (w <= 0 || h <= 0) {
            w = b.width
            h = b.height
        }
        if ((w > h) != (b.width > b.height) && w != h) w = h.also { h = w }
        return Clip(
            id, uri, name, photo = true, width = w, height = h, fps = 30f, bps = 0,
            length = Clip.PHOTO_LIMIT, sound = false, start = 0.0, end = Clip.PHOTO_SECONDS
        )
    }

    /** The picture, turned upright and no bigger than about [side] pixels across. */
    fun loadPhoto(uri: Uri, side: Int): Bitmap? = runCatching {
        ImageDecoder.decodeBitmap(source(uri)) { d, info, _ ->
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            d.setTargetSampleSize(max(1, max(info.size.width, info.size.height) / side))
        }
    }.getOrNull()

    private fun source(uri: Uri): ImageDecoder.Source =
        if (uri.scheme == ContentResolver.SCHEME_FILE) ImageDecoder.createSource(File(uri.path!!))
        else ImageDecoder.createSource(context.contentResolver, uri)

    private fun video(uri: Uri, name: String, id: Long): Clip {
        val pfd = try {
            context.contentResolver.openFileDescriptor(uri, "r")
        } catch (e: Exception) {
            null
        } ?: throw AudioException("That video couldn't be opened. It may have been moved or deleted.")
        return pfd.use {
            val ex = MediaExtractor()
            val meta = MediaMetadataRetriever()
            try {
                ex.setDataSource(it.fileDescriptor)
                var film: MediaFormat? = null
                var sound = false
                for (i in 0 until ex.trackCount) {
                    val f = ex.getTrackFormat(i)
                    val mime = f.getString(MediaFormat.KEY_MIME) ?: continue
                    if (film == null && mime.startsWith("video/")) film = f
                    if (mime.startsWith("audio/")) sound = true
                }
                val f = film ?: throw AudioException("There's no video in this file.")
                val mime = f.getString(MediaFormat.KEY_MIME)!!
                if (!playable(mime)) {
                    throw AudioException("Your phone can't play this kind of video (${mime.removePrefix("video/")}).")
                }
                meta.setDataSource(it.fileDescriptor)
                fun num(key: Int) = meta.extractMetadata(key)?.toDoubleOrNull()
                val whole = num(MediaMetadataRetriever.METADATA_KEY_DURATION)?.div(1000) ?: 0.0
                val own = if (f.containsKey(MediaFormat.KEY_DURATION)) f.getLong(MediaFormat.KEY_DURATION) / 1e6 else 0.0
                val length = if (own > 0) (if (whole > 0) min(own, whole) else own) else whole
                if (length < Clip.SHORTEST) throw AudioException("This video is too short to edit.")

                var w = f.getInteger(MediaFormat.KEY_WIDTH)
                var h = f.getInteger(MediaFormat.KEY_HEIGHT)
                val turned = num(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toInt() ?: 0
                if (turned % 180 != 0) w = h.also { h = w }

                val count = num(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT) ?: 0.0
                val listed = runCatching { f.getNumber(MediaFormat.KEY_FRAME_RATE)?.toDouble() }.getOrNull() ?: 0.0
                val fps = (if (count > 1) count / length else listed).takeIf { v -> v in 1.0..1000.0 } ?: 30.0
                val bps = num(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toInt() ?: 0
                Clip(
                    id, uri, name, photo = false, width = w, height = h, fps = fps.toFloat(), bps = bps,
                    length = length, sound = sound, start = 0.0, end = length
                )
            } catch (e: AudioException) {
                throw e
            } catch (e: Exception) {
                throw AudioException("This video type isn't supported, or the file is damaged.")
            } finally {
                ex.release()
                meta.release()
            }
        }
    }

    private fun playable(mime: String) = codecs(false, mime).isNotEmpty()

    companion object {
        private val all by lazy { MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.toList() }

        private fun codecs(encoder: Boolean, mime: String): List<MediaCodecInfo> =
            all.filter { c -> c.isEncoder == encoder && c.supportedTypes.any { it.equals(mime, true) } }

        private val h264 by lazy {
            codecs(true, MediaFormat.MIMETYPE_VIDEO_AVC).mapNotNull {
                runCatching { it.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC).videoCapabilities }.getOrNull()
            }
        }

        /** Whether this phone can make a video this big at this frame rate. */
        fun canMake(w: Int, h: Int, fps: Int): Boolean = h264.isEmpty() || h264.any {
            // Tall videos are made lying down and stood up again by the player.
            runCatching { it.areSizeAndRateSupported(max(w, h), min(w, h), fps.toDouble()) }.getOrDefault(false)
        }
    }
}
