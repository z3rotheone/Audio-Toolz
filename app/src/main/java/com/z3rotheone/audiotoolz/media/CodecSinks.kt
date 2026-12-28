package com.z3rotheone.audiotoolz.media

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import com.z3rotheone.audiotoolz.dsp.FloatBuf
import com.z3rotheone.audiotoolz.dsp.PcmWriter
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Feeds the phone's own encoder and hands finished packets to the subclass. */
abstract class CodecSink(
    format: MediaFormat,
    private val rate: Int,
    private val mono: Boolean,
    preferred: String? = null
) : AudioSink {
    protected val codec: MediaCodec =
        preferred?.let { runCatching { MediaCodec.createByCodecName(it) }.getOrNull() }
            ?: MediaCodec.createEncoderByType(format.getString(MediaFormat.KEY_MIME)!!)
    private val fold = ChannelFold(mono)
    private val info = MediaCodec.BufferInfo()
    private var ended = false
    protected var framesIn = 0L
        private set

    init {
        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
        } catch (e: Exception) {
            codec.release()
            throw IOException("Your phone's encoder couldn't start for this format. Try MP3.")
        }
    }

    protected abstract fun onFormat(format: MediaFormat)
    protected abstract fun onPacket(data: ByteBuffer, info: MediaCodec.BufferInfo)

    override fun write(buf: FloatBuf) {
        var at = 0
        while (at < buf.frames) {
            val i = codec.dequeueInputBuffer(10_000)
            if (i >= 0) {
                val dst = codec.getInputBuffer(i)!!.order(ByteOrder.nativeOrder())
                dst.clear()
                val ch = if (mono) 1 else 2
                val n = minOf(dst.remaining() / (2 * ch), buf.frames - at)
                val d = fold.fold(buf.data, at, n)
                for (k in 0 until n * ch) dst.putShort(PcmWriter.toShort(d[k]))
                codec.queueInputBuffer(i, 0, n * ch * 2, framesIn * 1_000_000 / rate, 0)
                framesIn += n
                at += n
            }
            drain(0)
        }
    }

    protected fun endStream() {
        while (true) {
            val i = codec.dequeueInputBuffer(10_000)
            if (i >= 0) {
                codec.queueInputBuffer(
                    i, 0, 0, framesIn * 1_000_000 / rate, MediaCodec.BUFFER_FLAG_END_OF_STREAM
                )
                break
            }
            drain(0)
        }
        var waits = 0
        while (!ended && waits < 1000) {
            if (!drain(10_000)) waits++
        }
        if (!ended) throw IOException("The encoder stopped responding.")
    }

    private fun drain(timeoutUs: Long): Boolean {
        var any = false
        while (true) {
            val o = codec.dequeueOutputBuffer(info, if (any) 0 else timeoutUs)
            if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                onFormat(codec.outputFormat)
                any = true
            } else if (o >= 0) {
                any = true
                if (info.size > 0) {
                    val data = codec.getOutputBuffer(o)!!
                    data.position(info.offset)
                    data.limit(info.offset + info.size)
                    onPacket(data, info)
                }
                codec.releaseOutputBuffer(o, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                    ended = true
                    return true
                }
            } else if (o == MediaCodec.INFO_TRY_AGAIN_LATER) {
                return any
            }
        }
    }

    override fun close() {
        runCatching { codec.stop() }
        codec.release()
    }
}

class AacSink(file: File, rate: Int, mono: Boolean, kbps: Int) : CodecSink(
    MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, rate, if (mono) 1 else 2).apply {
        setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
        setInteger(MediaFormat.KEY_BIT_RATE, (if (mono) kbps / 2 else kbps) * 1000)
        setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 1 shl 15)
    }, rate, mono, ANDROID_AAC
) {
    private val out = file
    private val muxer = MediaMuxer(file.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    private var track = -1
    private var packets = 0L

    override fun onFormat(format: MediaFormat) {
        if (track < 0) {
            track = muxer.addTrack(format)
            muxer.start()
        }
    }

    override fun onPacket(data: ByteBuffer, info: MediaCodec.BufferInfo) {
        if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0 || track < 0) return
        muxer.writeSampleData(track, data, info)
        packets++
    }

    override fun finish() {
        val frames = framesIn
        // Push the last of the sound out of the encoder; it holds back this much.
        write(FloatBuf().apply { appendSilence((DELAY + BLOCK) * 2) })
        endStream()
        muxer.stop()
        val padding = packets * BLOCK - DELAY - frames
        if (codec.name == ANDROID_AAC && padding >= 0) {
            GaplessTag.write(out, DELAY, padding.toInt(), frames)
        }
    }

    override fun close() {
        super.close()
        runCatching { muxer.release() }
    }

    private companion object {
        /** Android's own encoder. Every phone has it, and its start-up delay is known. */
        const val ANDROID_AAC = "c2.android.aac.encoder"
        const val DELAY = 2048
        const val BLOCK = 1024
    }
}

class FlacSink(file: File, rate: Int, mono: Boolean) : CodecSink(
    MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_FLAC, rate, if (mono) 1 else 2).apply {
        setInteger(MediaFormat.KEY_FLAC_COMPRESSION_LEVEL, 5)
        setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 1 shl 15)
    }, rate, mono
) {
    private val raf = RandomAccessFile(file, "rw").apply { setLength(0) }
    private var headerDone = false

    override fun onFormat(format: MediaFormat) {
        format.getByteBuffer("csd-0")?.let { header(it.duplicate()) }
    }

    private fun header(data: ByteBuffer) {
        if (headerDone || data.remaining() < 42) return
        headerDone = true
        put(data)
    }

    override fun onPacket(data: ByteBuffer, info: MediaCodec.BufferInfo) {
        if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) {
            header(data)
            return
        }
        if (!headerDone) codec.outputFormat.getByteBuffer("csd-0")?.let { header(it.duplicate()) }
        put(data)
    }

    private fun put(data: ByteBuffer) {
        val b = ByteArray(data.remaining())
        data.get(b)
        raf.write(b)
    }

    override fun finish() {
        endStream()
        if (!headerDone) throw IOException("FLAC saving isn't supported on this phone.")
        // The encoder writes its header before it knows the length, so fill that in now;
        // without it players can't show the duration. It is the low 36 bits at byte 21.
        raf.seek(21)
        val b = raf.read()
        raf.seek(21)
        raf.write((b and 0xF0) or ((framesIn shr 32).toInt() and 0x0F))
        raf.writeInt(framesIn.toInt())
    }

    override fun close() {
        super.close()
        raf.close()
    }
}
