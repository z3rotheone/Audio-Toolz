@file:OptIn(UnstableApi::class)

package com.z3rotheone.avt.video

import android.content.Context
import android.media.metrics.LogSessionId
import android.net.Uri
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Effect
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.SpeedProvider
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.OverlayEffect
import androidx.media3.transformer.AudioEncoderSettings
import androidx.media3.transformer.Codec
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.InAppMp4Muxer
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import com.z3rotheone.avt.media.AudioException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import java.io.File

/** Makes the finished MP4 with the phone's own video hardware. Call from the main thread. */
class VideoExporter(private val context: Context) {

    /** One pass at the settings in [s]. [sound] is the ready-mixed soundtrack, or null for none. */
    suspend fun export(
        p: Project,
        s: VideoSpec,
        sound: File?,
        out: File,
        onProgress: (Float) -> Unit,
        cancelled: () -> Boolean
    ) {
        val done = CompletableDeferred<ExportResult>()
        val encoders = DefaultEncoderFactory.Builder(context)
            .setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(s.videoBps).build())
            .setRequestedAudioEncoderSettings(
                AudioEncoderSettings.Builder().setBitrate(s.audioBps.coerceAtLeast(48_000)).build()
            )
            .build()
        val index = (Plan.overheadBps(s.fps) / 8 * p.seconds).toInt() + 8_192
        val transformer = Transformer.Builder(context)
            .setVideoMimeType(MimeTypes.VIDEO_H264)
            .setAudioMimeType(MimeTypes.AUDIO_AAC)
            .setEncoderFactory(AtRate(encoders, s.fps))
            // Room for the index at the front, so the video starts playing before it has all
            // downloaded. The usual allowance is far bigger than a small file needs.
            .setMuxerFactory(InAppMp4Muxer.Factory().setFreeSpaceAfterFileTypeBoxBytes(index))
            .setMaxDelayBetweenMuxerSamplesMs(60_000)
            .setUsePlatformDiagnostics(false)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    done.complete(exportResult)
                }

                override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                    done.completeExceptionally(exportException)
                }
            })
            .build()

        try {
            transformer.start(composition(p, s, sound), out.path)
            val holder = ProgressHolder()
            while (!done.isCompleted) {
                if (cancelled()) throw CancellationException()
                if (transformer.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) {
                    onProgress(holder.progress / 100f)
                }
                delay(100)
            }
            val r = done.await()
            Log.i("AVT", "video ${r.width}x${r.height} ${r.videoFrameCount} frames ${r.fileSizeBytes} bytes " +
                "asked ${s.videoBps} got ${r.averageVideoBitrate} with ${r.videoEncoderName}")
        } catch (e: ExportException) {
            Log.w("AVT", "Export failed: ${e.errorCodeName}", e)
            throw AudioException(
                when (e.errorCode / 1000) {
                    2 -> "One of the clips couldn't be opened. It may have been moved or deleted."
                    3 -> "Your phone couldn't read one of the clips. It may be damaged."
                    4 -> "Your phone couldn't make a video this size. Try a lower resolution or FPS."
                    7 -> "The video couldn't be written. Your phone may be low on space."
                    else -> "The video couldn't be finished (${e.errorCodeName.removePrefix("ERROR_CODE_").lowercase()})."
                }
            )
        } finally {
            if (!done.isCompleted) transformer.cancel()
        }
    }

    private fun composition(p: Project, s: VideoSpec, sound: File?): Composition {
        val film = p.clips.map { c ->
            val media = MediaItem.Builder().setUri(c.uri)
            if (c.photo) media.setImageDurationMs((c.seconds * 1000).toLong())
            else media.setClippingConfiguration(clipping(c))
            EditedMediaItem.Builder(media.build())
                .setRemoveAudio(true)
                .setEffects(Effects(emptyList(), listOf<Effect>(Placement(c, p.fill, s.width, s.height))))
                .apply {
                    if (c.photo) {
                        setFrameRate(s.fps)
                        setDurationUs((c.seconds * 1_000_000).toLong())
                    } else {
                        if (c.speed != 1f) setSpeed(Steady(c.speed))
                        // Only when there really are frames to drop, or a wobbly source stutters.
                        if (c.fps * c.speed > s.fps + 1) setFrameRate(s.fps)
                    }
                }
                .build()
        }
        val parts = mutableListOf(EditedMediaItemSequence.withVideoFrom(film))
        if (sound != null) {
            val track = EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(sound))).setRemoveVideo(true).build()
            parts += EditedMediaItemSequence.withAudioFrom(listOf(track))
        }
        val over = ArrayList<Effect>()
        if (!p.look.isPlain) over += Colours(p.look)
        val words = p.captions.filter { it.text.isNotBlank() }
        if (words.isNotEmpty()) over += OverlayEffect(listOf(CaptionLayer(words, s.width, s.height)))
        if (p.fades) over += Fades(p)
        return Composition.Builder(parts)
            .setEffects(Effects(emptyList(), over))
            .setHdrMode(Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL)
            .build()
    }

    /** The encoder shares out its bits by frame rate, so it has to be told the real one. */
    private class AtRate(private val inner: Codec.EncoderFactory, private val fps: Int) : Codec.EncoderFactory {
        override fun createForAudioEncoding(format: Format, logSessionId: LogSessionId?): Codec =
            inner.createForAudioEncoding(format, logSessionId)

        override fun createForVideoEncoding(format: Format, logSessionId: LogSessionId?): Codec =
            inner.createForVideoEncoding(format.buildUpon().setFrameRate(fps.toFloat()).build(), logSessionId)

        override fun audioNeedsEncoding(): Boolean = inner.audioNeedsEncoding()
        override fun videoNeedsEncoding(): Boolean = inner.videoNeedsEncoding()
    }

    private class Steady(private val speed: Float) : SpeedProvider {
        override fun getSpeed(timeUs: Long): Float = speed
        override fun getNextSpeedChangeTimeUs(timeUs: Long): Long = C.TIME_UNSET
    }

    companion object {
        fun clipping(c: Clip): MediaItem.ClippingConfiguration {
            val b = MediaItem.ClippingConfiguration.Builder().setStartPositionUs((c.start * 1e6).toLong())
            // Asking for a hair past the real end is an error in some files.
            if (c.end < c.length - 0.02) b.setEndPositionUs((c.end * 1e6).toLong())
            return b.build()
        }
    }
}
