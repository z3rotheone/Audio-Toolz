package com.z3rotheone.audiotoolz.dsp

import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** Loudness overview used for drawing the waveform and finding silences: one entry per 10 ms. */
class Peaks(val peak: FloatArray, val rms: FloatArray) {
    val size: Int get() = peak.size

    companion object {
        const val PER_SECOND = 100
    }
}

/** A decoded file: 16-bit interleaved stereo on disk, so an hour-long file never fills memory. */
class PcmClip(
    val file: File,
    val sampleRate: Int,
    val frames: Long,
    val mono: Boolean,
    val peaks: Peaks
) {
    val seconds: Double get() = frames.toDouble() / sampleRate
}

/** Something that can be read from any point: one clip, part of a clip, or several joined up. */
interface PcmSource : Closeable {
    val sampleRate: Int
    val frames: Long
    val position: Long
    fun seek(frame: Long)

    /** Fills [out] with up to [maxFrames] stereo frames. Returns 0 at the end. */
    fun read(out: FloatArray, maxFrames: Int): Int
}

/** Writes float audio to a [PcmClip] file and measures the waveform on the way through. */
class PcmWriter(private val file: File, private val sampleRate: Int, private val mono: Boolean) : Closeable {
    private val raf = RandomAccessFile(file, "rw").apply { setLength(0) }
    private val bytes = ByteBuffer.allocate(1 shl 16).order(ByteOrder.LITTLE_ENDIAN)
    private var frames = 0L
    private val bucket = sampleRate / Peaks.PER_SECOND
    private var inBucket = 0
    private var hi = 0f
    private var energy = 0.0
    private var peak = FloatArray(4096)
    private var rms = FloatArray(4096)
    private var buckets = 0

    val framesWritten: Long get() = frames

    fun write(buf: FloatBuf) = write(buf.data, buf.frames)

    fun write(d: FloatArray, count: Int) {
        for (i in 0 until count) {
            val l = d[i * 2]
            val r = d[i * 2 + 1]
            if (bytes.remaining() < 4) drain()
            bytes.putShort(toShort(l))
            bytes.putShort(toShort(r))
            val a = max(abs(l), abs(r))
            if (a > hi) hi = a
            energy += (l * l + r * r) * 0.5f
            if (++inBucket == bucket) closeBucket()
        }
        frames += count
    }

    private fun closeBucket() {
        if (inBucket == 0) return
        if (buckets == peak.size) {
            peak = peak.copyOf(buckets * 2)
            rms = rms.copyOf(buckets * 2)
        }
        peak[buckets] = min(1f, hi)
        rms[buckets] = sqrt(energy / inBucket).toFloat()
        buckets++
        inBucket = 0
        hi = 0f
        energy = 0.0
    }

    private fun drain() {
        raf.write(bytes.array(), 0, bytes.position())
        bytes.clear()
    }

    fun finish(): PcmClip {
        closeBucket()
        close()
        return PcmClip(file, sampleRate, frames, mono, Peaks(peak.copyOf(buckets), rms.copyOf(buckets)))
    }

    override fun close() {
        if (bytes.position() > 0) drain()
        raf.close()
    }

    companion object {
        fun toShort(v: Float): Short {
            val s = v * 32767f
            return when {
                s >= 32767f -> 32767
                s <= -32768f -> -32768
                s >= 0 -> (s + 0.5f).toInt().toShort()
                else -> (s - 0.5f).toInt().toShort()
            }
        }
    }
}

/** Part of a clip, from [start] to [end], with optional fades (in frames). */
class ClipSource(
    clip: PcmClip,
    private val start: Long = 0,
    end: Long = clip.frames,
    private val fadeIn: Long = 0,
    private val fadeOut: Long = 0
) : PcmSource {
    override val sampleRate = clip.sampleRate
    override val frames = (end.coerceAtMost(clip.frames) - start).coerceAtLeast(0)
    override var position = 0L
        private set

    private val raf = RandomAccessFile(clip.file, "r")
    private var bytes = ByteArray(1 shl 14)
    private var filePos = -1L

    override fun seek(frame: Long) {
        position = frame.coerceIn(0, frames)
    }

    override fun read(out: FloatArray, maxFrames: Int): Int {
        val n = min(maxFrames.toLong(), frames - position).toInt()
        if (n <= 0) return 0
        if (bytes.size < n * 4) bytes = ByteArray(n * 4)
        val at = (start + position) * 4
        if (filePos != at) raf.seek(at)
        var got = 0
        while (got < n * 4) {
            val r = raf.read(bytes, got, n * 4 - got)
            if (r < 0) break
            got += r
        }
        filePos = at + got
        val done = got / 4
        for (i in 0 until done * 2) {
            val v = (bytes[i * 2].toInt() and 0xff) or (bytes[i * 2 + 1].toInt() shl 8)
            out[i] = v / 32767f
        }
        if (fadeIn > 0 && position < fadeIn || fadeOut > 0 && position + done > frames - fadeOut) {
            for (i in 0 until done) {
                val p = position + i
                var g = 1f
                if (p < fadeIn) g *= curve(p.toFloat() / fadeIn)
                val left = frames - p
                if (left < fadeOut) g *= curve(left.toFloat() / fadeOut)
                out[i * 2] *= g
                out[i * 2 + 1] *= g
            }
        }
        position += done
        return done
    }

    private fun curve(x: Float) = (0.5 - 0.5 * cos(PI * x)).toFloat()

    override fun close() = raf.close()
}

/**
 * Clips joined end to end. [joinFrames] above zero overlaps neighbours by that much with a
 * crossfade; below zero leaves that much silence between them.
 */
class JoinSource(private val parts: List<PcmSource>, joinFrames: Long) : PcmSource {
    override val sampleRate = parts.firstOrNull()?.sampleRate ?: 48000
    val starts = LongArray(parts.size)
    private val fades = LongArray(parts.size) // overlap between part i-1 and part i
    override val frames: Long
    override var position = 0L
        private set
    private var tmp = FloatArray(0)

    init {
        var at = 0L
        for (i in parts.indices) {
            if (i > 0) {
                val prev = parts[i - 1]
                at = starts[i - 1] + prev.frames
                if (joinFrames > 0) {
                    // Never fade across more than half of either clip.
                    fades[i] = minOf(joinFrames, prev.frames / 2, parts[i].frames / 2)
                    at -= fades[i]
                } else {
                    at -= joinFrames
                }
            }
            starts[i] = at
        }
        frames = if (parts.isEmpty()) 0 else starts.last() + parts.last().frames
    }

    override fun seek(frame: Long) {
        position = frame.coerceIn(0, frames)
    }

    override fun read(out: FloatArray, maxFrames: Int): Int {
        val n = min(maxFrames.toLong(), frames - position).toInt()
        if (n <= 0) return 0
        out.fill(0f, 0, n * 2)
        if (tmp.size < n * 2) tmp = FloatArray(n * 2)
        for (i in parts.indices) {
            val s = starts[i]
            val e = s + parts[i].frames
            val from = max(position, s)
            val to = min(position + n, e)
            if (from >= to) continue
            val part = parts[i]
            if (part.position != from - s) part.seek(from - s)
            var done = 0
            val want = (to - from).toInt()
            while (done < want) {
                val got = part.read(tmp, want - done)
                if (got <= 0) break
                val base = (from - position).toInt() + done
                val inLen = fades[i]
                val outLen = if (i + 1 < parts.size) fades[i + 1] else 0L
                for (j in 0 until got) {
                    val p = from - s + done + j
                    var g = 1f
                    if (p < inLen) g *= sin(PI / 2 * p / inLen).toFloat()
                    val left = part.frames - p
                    if (left < outLen) g *= sin(PI / 2 * left / outLen).toFloat()
                    out[(base + j) * 2] += tmp[j * 2] * g
                    out[(base + j) * 2 + 1] += tmp[j * 2 + 1] * g
                }
                done += got
            }
        }
        position += n
        return n
    }

    override fun close() = parts.forEach { it.close() }
}
