package com.z3rotheone.avt.media

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import com.z3rotheone.avt.dsp.FloatBuf
import com.z3rotheone.avt.dsp.FxChain
import com.z3rotheone.avt.dsp.FxParams
import com.z3rotheone.avt.dsp.PcmSource
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.PI
import kotlin.math.cos

/** The part of the timeline the preview should play. All values are frames. */
data class PlayWindow(
    val start: Long,
    val end: Long,
    val fadeIn: Long = 0,
    val fadeOut: Long = 0,
    /** Plays everything except start..end instead. */
    val inverted: Boolean = false
)

/** Plays a [PcmSource] through the live effect chain. Settings can change while it plays. */
class PreviewPlayer(
    context: Context,
    /** False when something else, like the video player, already holds the phone's audio. */
    private val ownFocus: Boolean = true,
    private val onStopped: () -> Unit
) {
    private val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val main = Handler(Looper.getMainLooper())

    @Volatile var fx: FxParams = FxParams()
    @Volatile var window: PlayWindow? = null

    private var factory: (() -> PcmSource)? = null
    private var run: Run? = null
    @Volatile private var restAt = 0L

    val isPlaying: Boolean get() = run != null

    /** Playhead, in source frames. */
    val position: Long get() = run?.heard() ?: restAt

    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        .setAudioAttributes(ATTRS)
        .setOnAudioFocusChangeListener({ if (it < 0) pause() }, main)
        .build()

    fun load(source: () -> PcmSource) {
        stop()
        factory = source
        restAt = 0
    }

    fun unload() {
        stop()
        factory = null
        restAt = 0
    }

    fun play() {
        if (run != null) return
        val make = factory ?: return
        if (ownFocus && audio.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return
        val src = runCatching(make).getOrNull() ?: return
        var from = restAt
        val w = window
        if (w != null && !w.inverted && (from < w.start || from >= w.end - src.sampleRate / 20)) from = w.start
        if (from >= src.frames - src.sampleRate / 50) from = 0
        run = Run(src, from).also { it.start() }
    }

    fun pause() {
        val r = run ?: return
        restAt = r.heard()
        run = null
        r.quit = true
        if (ownFocus) audio.abandonAudioFocusRequest(focus)
        onStopped()
    }

    /** Stops and waits for the file to be let go. */
    fun stop() {
        val r = run
        pause()
        r?.join(500)
    }

    fun seek(frame: Long) {
        restAt = frame.coerceAtLeast(0)
        run?.jumpTo(restAt)
    }

    private fun finished(r: Run) {
        if (run !== r) return
        run = null
        restAt = window?.takeIf { !it.inverted }?.start ?: 0
        if (ownFocus) audio.abandonAudioFocusRequest(focus)
        onStopped()
    }

    private inner class Run(private val src: PcmSource, start: Long) : Thread("preview") {
        @Volatile var quit = false
        private val jump = AtomicLong(start)
        @Volatile private var track: AudioTrack? = null

        // What was playing at each output position, so the playhead matches the speaker.
        private val outAt = LongArray(MARKS)
        private val srcAt = LongArray(MARKS)
        private var marks = 0
        private val lock = Any()
        @Volatile private var shown = start

        fun jumpTo(frame: Long) {
            shown = frame
            jump.set(frame)
        }

        fun heard(): Long {
            jump.get().let { if (it >= 0) return it }
            val t = track ?: return shown
            val head = runCatching { t.playbackHeadPosition.toLong() and 0xffffffffL }.getOrDefault(0L)
            synchronized(lock) {
                for (i in marks - 1 downTo maxOf(0, marks - MARKS)) {
                    if (outAt[i % MARKS] <= head) {
                        shown = srcAt[i % MARKS]
                        break
                    }
                }
            }
            return shown
        }

        private fun mark(out: Long, source: Long) = synchronized(lock) {
            outAt[marks % MARKS] = out
            srcAt[marks % MARKS] = source
            marks++
        }

        override fun run() {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO)
            try {
                src.use { loop() }
            } catch (e: Exception) {
                // The preview just stops; saving reports real problems with the file.
            } finally {
                track?.release()
                track = null
                main.post { finished(this) }
            }
        }

        private fun loop() {
            val rate = src.sampleRate
            val fmt = AudioFormat.Builder().setSampleRate(rate)
                .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build()
            val min = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_FLOAT)
            val t = AudioTrack.Builder().setAudioAttributes(ATTRS).setAudioFormat(fmt)
                .setBufferSizeInBytes(maxOf(min, rate / 8 * 8)).build()
            track = t
            t.play()

            val chain = FxChain(rate, fx)
            val block = FloatArray(BLOCK * 2)
            val input = FloatBuf(BLOCK * 2)
            var written = 0L

            while (!quit) {
                val j = jump.get()
                if (j >= 0) {
                    t.pause()
                    t.flush()
                    chain.reset()
                    src.seek(j)
                    written = 0
                    synchronized(lock) { marks = 0 }
                    mark(0, src.position)
                    jump.compareAndSet(j, -1)
                    t.play()
                }
                chain.update(fx)
                val w = window
                if (w != null && w.inverted && src.position in w.start until w.end) src.seek(w.end)
                var limit = BLOCK.toLong()
                if (w != null) {
                    if (!w.inverted) limit = minOf(limit, w.end - src.position)
                    else if (src.position < w.start) limit = minOf(limit, w.start - src.position)
                }
                val at = src.position
                val n = if (limit > 0) src.read(block, limit.toInt()) else 0
                if (n <= 0) {
                    written += push(t, chain.flush())
                    drain(t, written)
                    return
                }
                if (w != null && !w.inverted) fade(block, n, at, w)
                input.clear()
                input.append(block, 0, n * 2)
                val out = chain.process(input)
                mark(written, (at + n - chain.pendingFrames()).coerceAtLeast(0))
                written += push(t, out)
            }
        }

        private fun push(t: AudioTrack, buf: FloatBuf): Long {
            var at = 0
            while (at < buf.size && !quit && jump.get() < 0) {
                val n = t.write(buf.data, at, minOf(4096, buf.size - at), AudioTrack.WRITE_BLOCKING)
                if (n <= 0) break
                at += n
            }
            return (at / 2).toLong()
        }

        /** Lets the last bit play out. Padding with silence also starts very short clips. */
        private fun drain(t: AudioTrack, written: Long) {
            val pad = FloatBuf()
            pad.appendSilence(t.bufferSizeInFrames * 2)
            push(t, pad)
            val giveUp = System.nanoTime() + 1_000_000_000L
            while (!quit && jump.get() < 0 && System.nanoTime() < giveUp) {
                if ((t.playbackHeadPosition.toLong() and 0xffffffffL) >= written) break
                sleep(10)
            }
        }

        private fun fade(d: FloatArray, n: Int, at: Long, w: PlayWindow) {
            if (at >= w.start + w.fadeIn && at + n <= w.end - w.fadeOut) return
            for (i in 0 until n) {
                val p = at + i
                var g = 1f
                if (w.fadeIn > 0 && p < w.start + w.fadeIn) g *= curve((p - w.start).toFloat() / w.fadeIn)
                if (w.fadeOut > 0 && p > w.end - w.fadeOut) g *= curve((w.end - p).toFloat() / w.fadeOut)
                d[i * 2] *= g
                d[i * 2 + 1] *= g
            }
        }

        private fun curve(x: Float) = (0.5 - 0.5 * cos(PI * x.coerceIn(0f, 1f))).toFloat()
    }

    private companion object {
        const val BLOCK = 1024
        const val MARKS = 512
        val ATTRS: AudioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
    }
}
