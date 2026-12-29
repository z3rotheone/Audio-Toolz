package com.z3rotheone.avt.dsp

import kotlin.math.min
import kotlin.math.roundToLong

/** An attached song or voiceover, laid along the whole video. Times are in seconds. */
class MusicTrack(
    val clip: PcmClip,
    /** Where in the song to begin. */
    val offset: Double = 0.0,
    val gain: Float = 1f,
    /** Start again from [offset] when the song runs out before the video does. */
    val loop: Boolean = true,
    val fadeOut: Boolean = true
)

/** [track] cut, repeated and faded to last exactly [frames]. */
class MusicSource(private val track: MusicTrack, override val frames: Long) : PcmSource {
    override val sampleRate = track.clip.sampleRate
    override var position = 0L
        private set

    private val first = (track.offset * sampleRate).toLong().coerceIn(0, track.clip.frames)
    private val span = track.clip.frames - first
    private val fade = if (track.fadeOut) min(2L * sampleRate, frames / 2) else 0L
    private val src = ClipSource(track.clip)

    override fun seek(frame: Long) {
        position = frame.coerceIn(0, frames)
    }

    override fun read(out: FloatArray, maxFrames: Int): Int {
        var n = min(maxFrames.toLong(), frames - position).toInt()
        if (n <= 0) return 0
        if (span <= 0 || (!track.loop && position >= span)) {
            out.fill(0f, 0, n * 2)
            position += n
            return n
        }
        val at = position % span
        n = min(n.toLong(), span - at).toInt()
        if (src.position != first + at) src.seek(first + at)
        n = src.read(out, n)
        if (n <= 0) return 0
        for (i in 0 until n) {
            val left = frames - (position + i)
            val g = if (left < fade) track.gain * left / fade else track.gain
            out[i * 2] *= g
            out[i * 2 + 1] *= g
        }
        position += n
        return n
    }

    override fun close() = src.close()
}

/** The sound of one video clip: null [clip] is silence. */
class MixPart(
    val clip: PcmClip?,
    val start: Double,
    val end: Double,
    val speed: Float,
    val gain: Float,
    /** True when this carries straight on from the part before, so the join must not fade. */
    val continues: Boolean = false
) {
    val seconds: Double get() = (end - start) / speed
}

/** Builds the whole soundtrack of a video: each clip's own sound, plus attached music. */
object VideoMix {
    const val RATE = 48_000
    private const val BLOCK = 4096
    private const val EDGE = RATE / 250L // 4 ms, enough to hide a click at a cut

    fun frames(parts: List<MixPart>): Long = (parts.sumOf { it.seconds } * RATE).roundToLong()

    /** Hands the soundtrack to [sink] in order. Every clip in [parts] and [music] must be at [RATE]. */
    fun render(
        parts: List<MixPart>,
        music: MusicTrack?,
        sink: (FloatBuf) -> Unit,
        onProgress: (Float) -> Unit = {},
        cancelled: () -> Boolean = { false },
        /** Seconds each clip's own sound takes to fade at a cut. The song carries on across it. */
        cutFade: Double = 0.0
    ) {
        val total = frames(parts)
        val edge = maxOf(EDGE, (cutFade * RATE).toLong())
        val song = music?.takeIf { it.gain > 0f }?.let { MusicSource(it, total) }
        val limiter = Limiter(RATE)
        val songBlock = FloatArray(BLOCK * 2)
        val limited = FloatBuf()
        var made = 0L

        fun put(buf: FloatBuf) {
            var at = 0
            while (song != null && at < buf.frames) {
                val n = song.read(songBlock, min(BLOCK, buf.frames - at))
                if (n <= 0) break
                for (i in 0 until n * 2) buf.data[at * 2 + i] += songBlock[i]
                at += n
            }
            limited.clear()
            limiter.process(buf, limited)
            sink(limited)
            made += buf.frames
            if (total > 0) onProgress((made.toFloat() / total).coerceAtMost(1f))
        }

        try {
            var clock = 0.0
            for ((i, p) in parts.withIndex()) {
                // Working from the running total keeps rounding from drifting out of sync.
                val from = (clock * RATE).roundToLong()
                clock += p.seconds
                val want = (clock * RATE).roundToLong() - from
                // The very start and end only need enough to hide a click.
                val fadeIn = if (p.continues) 0L else if (i == 0) EDGE else edge
                val fadeOut = if (parts.getOrNull(i + 1)?.continues == true) 0L else if (i == parts.lastIndex) EDGE else edge
                part(p, want, min(fadeIn, want / 2), min(fadeOut, want / 2), cancelled, ::put)
            }
            limited.clear()
            limiter.flush(limited)
            sink(limited)
        } finally {
            song?.close()
        }
    }

    private fun part(
        p: MixPart, want: Long, fadeIn: Long, fadeOut: Long,
        cancelled: () -> Boolean, put: (FloatBuf) -> Unit
    ) {
        var done = 0L
        val out = FloatBuf()

        fun send(d: FloatBuf) {
            val n = min(d.frames.toLong(), want - done).toInt()
            if (n <= 0) return
            out.clear()
            out.append(d.data, 0, n * 2)
            for (i in 0 until n) {
                val at = done + i
                var g = p.gain
                if (at < fadeIn) g *= at.toFloat() / fadeIn
                val left = want - at
                if (left < fadeOut) g *= left.toFloat() / fadeOut
                out.data[i * 2] *= g
                out.data[i * 2 + 1] *= g
            }
            done += n
            put(out)
        }

        if (p.clip != null && p.gain > 0f) {
            val src = ClipSource(p.clip, (p.start * RATE).toLong(), (p.end * RATE).toLong())
            src.use {
                val chain = if (p.speed == 1f) null else FxChain(RATE, FxParams(speed = p.speed))
                val block = FloatArray(BLOCK * 2)
                val input = FloatBuf()
                while (done < want) {
                    if (cancelled()) throw java.util.concurrent.CancellationException()
                    val n = src.read(block, BLOCK)
                    if (n <= 0) break
                    input.clear()
                    input.append(block, 0, n * 2)
                    send(chain?.process(input) ?: input)
                }
                chain?.let { send(it.flush()) }
            }
        }
        // Silent clips, and sound that runs out a touch before its picture.
        val quiet = FloatBuf()
        while (done < want) {
            if (cancelled()) throw java.util.concurrent.CancellationException()
            quiet.clear()
            quiet.appendSilence(min(BLOCK.toLong(), want - done).toInt() * 2)
            send(quiet)
        }
    }
}
