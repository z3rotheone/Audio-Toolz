package com.z3rotheone.avt.media

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import com.z3rotheone.avt.dsp.Effect
import com.z3rotheone.avt.dsp.FloatBuf
import com.z3rotheone.avt.dsp.PcmClip
import com.z3rotheone.avt.dsp.PcmWriter
import com.z3rotheone.avt.dsp.Resampler
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CancellationException

/** A problem worth showing to the user as it is. */
class AudioException(message: String) : IOException(message)

class DecodedAudio(
    val clip: PcmClip,
    /** True when the sound is AAC, which can be copied out of a video untouched. */
    val canCopy: Boolean
)

/** Opens any audio or video file the phone can play and turns its sound into a [PcmClip]. */
class AudioDecoder(private val context: Context) {

    private class Track(val extractor: MediaExtractor, val index: Int, val format: MediaFormat) {
        val mime: String = format.getString(MediaFormat.KEY_MIME) ?: ""
    }

    private fun <T> withAudioTrack(uri: Uri, block: (Track) -> T): T {
        val extractor = MediaExtractor()
        try {
            val pfd = try {
                context.contentResolver.openFileDescriptor(uri, "r")
            } catch (e: Exception) {
                null
            } ?: throw AudioException("That file couldn't be opened. It may have been moved or deleted.")
            return pfd.use {
                try {
                    extractor.setDataSource(it.fileDescriptor)
                } catch (e: Exception) {
                    throw AudioException("This file type isn't supported, or the file is damaged.")
                }
                var hasVideo = false
                for (i in 0 until extractor.trackCount) {
                    val f = extractor.getTrackFormat(i)
                    val mime = f.getString(MediaFormat.KEY_MIME) ?: continue
                    if (mime.startsWith("audio/")) return@use block(Track(extractor, i, f))
                    if (mime.startsWith("video/")) hasVideo = true
                }
                throw AudioException(
                    if (hasVideo) "This video has no sound in it." else "There's no audio in this file."
                )
            }
        } finally {
            extractor.release()
        }
    }

    /**
     * Decodes into [outFile]. The result is always 44.1 or 48 kHz; pass [forceRate] to make
     * several clips match each other.
     *
     * With [fromUs] and [toUs], decodes just that stretch and lines it up exactly with the
     * file's clock, so it stays in step with the picture. Otherwise it takes everything.
     */
    fun decode(
        uri: Uri,
        outFile: File,
        forceRate: Int? = null,
        onProgress: (Float) -> Unit = {},
        cancelled: () -> Boolean = { false },
        fromUs: Long = -1,
        toUs: Long = Long.MAX_VALUE
    ): DecodedAudio = withAudioTrack(uri) { t ->
        val timed = fromUs >= 0
        val fileUs = t.format.longOr(MediaFormat.KEY_DURATION, 0L)
        val durationUs = if (timed && fileUs > 0) minOf(fileUs, toUs) - fromUs else fileUs
        val free = outFile.parentFile?.usableSpace ?: Long.MAX_VALUE
        if (durationUs / 1_000_000 * 48_000 * 4 > free - 50_000_000) {
            throw AudioException("Not enough free space on your phone to open this file.")
        }
        t.extractor.selectTrack(t.index)
        // Start a little early: the first packets after a jump don't decode cleanly.
        if (timed) t.extractor.seekTo(maxOf(0, fromUs - 120_000), MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
        if (timed) {
            // These tell the decoder to trim the start of the file, which is wrong mid-file and
            // would leave its clock out by the same amount. The clock alone is enough here.
            t.format.removeKey("encoder-delay")
            t.format.removeKey("encoder-padding")
        }
        val codec = try {
            MediaCodec.createDecoderByType(t.mime).apply {
                configure(t.format, null, null, 0)
                start()
            }
        } catch (e: Exception) {
            throw AudioException("Your phone can't play this kind of audio (${t.mime.removePrefix("audio/")}).")
        }

        var writer: PcmWriter? = null
        var ok = false
        try {
            var inRate = t.format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = t.format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var encoding = AudioFormat.ENCODING_PCM_16BIT
            var resampler: Effect? = null
            val buf = FloatBuf()
            val resampled = FloatBuf()
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var idle = 0
            var framesIn = 0L // source frames written so far, when lining up with the clock

            fun openWriter(): PcmWriter {
                val outRate = forceRate ?: standardRate(inRate)
                resampler = if (outRate != inRate) Resampler(inRate.toDouble() / outRate) else null
                return PcmWriter(outFile, outRate, channels == 1).also { writer = it }
            }

            while (!outputDone) {
                if (cancelled()) throw CancellationException()
                if (!inputDone) {
                    val i = codec.dequeueInputBuffer(5_000)
                    if (i >= 0) {
                        val n = t.extractor.readSampleData(codec.getInputBuffer(i)!!, 0)
                        if (n < 0 || t.extractor.sampleTime > toUs) {
                            codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            val pts = t.extractor.sampleTime
                            codec.queueInputBuffer(i, 0, n, pts, 0)
                            t.extractor.advance()
                            val done = if (timed) pts - fromUs else pts
                            if (durationUs > 0) onProgress((done.toFloat() / durationUs).coerceIn(0f, 1f))
                        }
                    }
                }
                val o = codec.dequeueOutputBuffer(info, 5_000)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val f = codec.outputFormat
                    if (writer == null) {
                        inRate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    }
                    encoding = f.intOr(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
                } else if (o >= 0) {
                    idle = 0
                    if (info.size > 0) {
                        val w = writer ?: openWriter()
                        val data = codec.getOutputBuffer(o)!!
                        data.position(info.offset)
                        data.limit(info.offset + info.size)
                        buf.clear()
                        toStereo(data.order(ByteOrder.nativeOrder()), channels, encoding, buf)
                        if (timed) {
                            val at = (info.presentationTimeUs - fromUs) * inRate / 1_000_000
                            line(buf, at - framesIn, ((toUs - fromUs) / 1e6 * inRate).toLong() - framesIn)
                            framesIn += buf.frames
                        }
                        val r = resampler
                        if (r == null) w.write(buf) else {
                            resampled.clear()
                            r.process(buf, resampled)
                            w.write(resampled)
                        }
                    }
                    codec.releaseOutputBuffer(o, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                } else if (inputDone && ++idle > 400) {
                    // Some decoders never signal the end of a damaged file.
                    outputDone = true
                }
            }
            val w = writer ?: throw AudioException("There's no sound in this file.")
            resampler?.let {
                resampled.clear()
                it.flush(resampled)
                w.write(resampled)
            }
            if (w.framesWritten < 100) throw AudioException("There's no sound in this file.")
            val clip = w.finish()
            ok = true
            DecodedAudio(clip, t.mime == MediaFormat.MIMETYPE_AUDIO_AAC)
        } catch (e: MediaCodec.CodecException) {
            throw AudioException("This file couldn't be read all the way through. It may be damaged.")
        } finally {
            runCatching { codec.stop() }
            codec.release()
            if (!ok) {
                runCatching { writer?.close() }
                outFile.delete()
            }
        }
    }

    /** Copies AAC sound straight into an .m4a without re-encoding, so nothing is lost. */
    fun copyAac(uri: Uri, outFile: File, onProgress: (Float) -> Unit, cancelled: () -> Boolean) =
        withAudioTrack(uri) { t ->
            val durationUs = t.format.longOr(MediaFormat.KEY_DURATION, 0L)
            t.extractor.selectTrack(t.index)
            val muxer = MediaMuxer(outFile.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            try {
                val track = muxer.addTrack(t.format)
                muxer.start()
                val size = t.format.intOr(MediaFormat.KEY_MAX_INPUT_SIZE, 0).coerceAtLeast(1 shl 16)
                val data = ByteBuffer.allocateDirect(size)
                val info = MediaCodec.BufferInfo()
                var first = -1L
                var packets = 0L
                while (true) {
                    if (cancelled()) throw CancellationException()
                    val n = t.extractor.readSampleData(data, 0)
                    if (n < 0) break
                    val pts = t.extractor.sampleTime
                    if (first < 0) first = pts
                    info.set(0, n, (pts - first).coerceAtLeast(0), MediaCodec.BUFFER_FLAG_KEY_FRAME)
                    muxer.writeSampleData(track, data, info)
                    if (durationUs > 0) onProgress((pts.toFloat() / durationUs).coerceIn(0f, 1f))
                    t.extractor.advance()
                    packets++
                }
                muxer.stop()
                val delay = t.format.intOr("encoder-delay", 0)
                val padding = t.format.intOr("encoder-padding", 0)
                val frames = packets * 1024 - delay - padding
                if (delay > 0 && frames > 0) GaplessTag.write(outFile, delay, padding, frames)
            } finally {
                muxer.release()
            }
        }

    companion object {
        /** MP3 and AAC both work at 44.1 and 48 kHz, so everything is brought to one of those. */
        fun standardRate(rate: Int): Int = when {
            rate == 44_100 || rate == 48_000 -> rate
            rate % 11_025 == 0 -> 44_100
            else -> 48_000
        }

        /**
         * Makes [buf] start [gap] frames after what came before it: silence fills a hole, and
         * anything early is dropped. Tiny differences are only rounding, so they are left alone.
         */
        private fun line(buf: FloatBuf, gap: Long, room: Long) {
            if (gap < -32) buf.dropFirst((-gap * 2).coerceAtMost(buf.size.toLong()).toInt())
            else if (gap > 32) {
                val fill = FloatBuf()
                fill.appendSilence((gap.coerceAtMost(room.coerceAtLeast(0)) * 2).toInt())
                fill.append(buf)
                buf.clear()
                buf.append(fill)
            }
            if (buf.frames > room) buf.resize((room.coerceAtLeast(0) * 2).toInt())
        }

        private fun MediaFormat.intOr(key: String, default: Int) =
            if (containsKey(key)) getInteger(key) else default

        private fun MediaFormat.longOr(key: String, default: Long) =
            if (containsKey(key)) getLong(key) else default

        private fun toStereo(data: ByteBuffer, channels: Int, encoding: Int, out: FloatBuf) {
            val bytes = when (encoding) {
                AudioFormat.ENCODING_PCM_8BIT -> 1
                AudioFormat.ENCODING_PCM_FLOAT, PCM_32BIT -> 4
                PCM_24BIT -> 3
                else -> 2
            }
            val base = data.position()
            fun at(i: Int): Float {
                val p = base + i * bytes
                return when (encoding) {
                    AudioFormat.ENCODING_PCM_8BIT -> ((data.get(p).toInt() and 0xff) - 128) / 128f
                    AudioFormat.ENCODING_PCM_FLOAT -> data.getFloat(p)
                    PCM_32BIT -> data.getInt(p) / 2147483648f
                    PCM_24BIT -> {
                        val v = (data.get(p).toInt() and 0xff) or
                            ((data.get(p + 1).toInt() and 0xff) shl 8) or
                            (data.get(p + 2).toInt() shl 16)
                        v / 8388608f
                    }
                    else -> data.getShort(p) / 32767f
                }
            }
            val frames = data.remaining() / (bytes * channels)
            out.ensure(frames * 2)
            for (f in 0 until frames) {
                val i = f * channels
                when (channels) {
                    1 -> at(i).let { out.add(it, it) }
                    2 -> out.add(at(i), at(i + 1))
                    else -> {
                        // Surround: left, right, centre, bass, then the back pair.
                        val c = at(i + 2) * 0.707f
                        val bl = if (channels >= 6) at(i + 4) * 0.707f else 0f
                        val br = if (channels >= 6) at(i + 5) * 0.707f else 0f
                        out.add((at(i) + c + bl) * 0.5f, (at(i + 1) + c + br) * 0.5f)
                    }
                }
            }
        }

        // Named in AudioFormat only from Android 12.
        private const val PCM_24BIT = 21
        private const val PCM_32BIT = 22
    }
}
