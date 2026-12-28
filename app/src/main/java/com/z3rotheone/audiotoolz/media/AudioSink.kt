package com.z3rotheone.audiotoolz.media

import com.z3rotheone.audiotoolz.dsp.FloatBuf
import com.z3rotheone.audiotoolz.dsp.PcmWriter
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Takes stereo float audio and writes a finished audio file. */
interface AudioSink : Closeable {
    fun write(buf: FloatBuf)

    /** Finalises the file. [close] alone abandons it. */
    fun finish()
}

/** Folds stereo to one channel when the original was mono, so files stay small. */
internal class ChannelFold(private val mono: Boolean) {
    private var out = FloatArray(0)

    fun fold(d: FloatArray, from: Int, frames: Int): FloatArray {
        val need = if (mono) frames else frames * 2
        if (out.size < need) out = FloatArray(need)
        if (mono) {
            for (i in 0 until frames) out[i] = (d[(from + i) * 2] + d[(from + i) * 2 + 1]) * 0.5f
        } else {
            System.arraycopy(d, from * 2, out, 0, frames * 2)
        }
        return out
    }
}

class WavSink(file: File, private val rate: Int, private val mono: Boolean) : AudioSink {
    private val raf = RandomAccessFile(file, "rw").apply { setLength(0) }
    private val bytes = ByteBuffer.allocate(1 shl 16).order(ByteOrder.LITTLE_ENDIAN)
    private val fold = ChannelFold(mono)
    private var dataBytes = 0L

    init {
        raf.write(header(0))
    }

    override fun write(buf: FloatBuf) {
        val ch = if (mono) 1 else 2
        val d = fold.fold(buf.data, 0, buf.frames)
        val n = buf.frames * ch
        for (i in 0 until n) {
            if (bytes.remaining() < 2) drain()
            bytes.putShort(PcmWriter.toShort(d[i]))
        }
        dataBytes += n * 2L
        if (dataBytes > 0xFFFF0000L) throw IOException("That's too long for a WAV file. Pick FLAC or MP3 instead.")
    }

    private fun drain() {
        raf.write(bytes.array(), 0, bytes.position())
        bytes.clear()
    }

    override fun finish() {
        drain()
        raf.seek(0)
        raf.write(header(dataBytes))
    }

    private fun header(data: Long): ByteArray {
        val ch = if (mono) 1 else 2
        return ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
            .put("RIFF".toByteArray()).putInt((36 + data).toInt())
            .put("WAVEfmt ".toByteArray()).putInt(16)
            .putShort(1).putShort(ch.toShort())
            .putInt(rate).putInt(rate * ch * 2)
            .putShort((ch * 2).toShort()).putShort(16)
            .put("data".toByteArray()).putInt(data.toInt())
            .array()
    }

    override fun close() = raf.close()
}

class Mp3Sink(file: File, rate: Int, mono: Boolean, kbps: Int) : AudioSink {
    private val raf = RandomAccessFile(file, "rw").apply { setLength(0) }
    private val fold = ChannelFold(mono)
    private val out = ByteArray(BLOCK * 5 / 4 + 7200 * 2)
    private var handle = LameNative.open(rate, if (mono) 1 else 2, kbps)

    init {
        if (handle == 0L) {
            raf.close()
            throw IOException("The MP3 encoder couldn't start.")
        }
    }

    override fun write(buf: FloatBuf) {
        var at = 0
        while (at < buf.frames) {
            val n = minOf(BLOCK, buf.frames - at)
            val made = LameNative.encode(handle, fold.fold(buf.data, at, n), n, out)
            if (made < 0) throw IOException("MP3 encoding failed ($made).")
            raf.write(out, 0, made)
            at += n
        }
    }

    override fun finish() {
        val made = LameNative.flush(handle, out)
        if (made < 0) throw IOException("MP3 encoding failed ($made).")
        raf.write(out, 0, made)
        // Players read the exact length from this frame, so seeking is accurate.
        val info = LameNative.infoFrame(handle, out)
        if (info > 0) {
            raf.seek(0)
            raf.write(out, 0, info)
        }
    }

    override fun close() {
        if (handle != 0L) {
            LameNative.close(handle)
            handle = 0L
        }
        raf.close()
    }

    private companion object {
        const val BLOCK = 8192
    }
}
