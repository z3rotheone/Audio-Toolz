package com.z3rotheone.audiotoolz.dsp

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Changes speed without changing pitch (WSOLA). Short slices of the input are laid
 * down at a new spacing; each slice is nudged to where its waveform lines up best with
 * the one before it, so the joins aren't heard.
 *
 * [tempo] 2.0 is twice as fast, 0.5 is half speed. It can change while running.
 */
class TimeStretch(sampleRate: Int, tempo: Double) : Effect {
    var tempo: Double = tempo.coerceIn(0.1, 10.0)
        set(value) {
            field = value.coerceIn(0.1, 10.0)
            tune()
        }

    private val rate = sampleRate
    private val overlap = (rate * 0.020).roundToInt() / 4 * 4
    private val seek = (rate * 0.018).roundToInt() / 4 * 4
    private var body = 0                       // frames written per slice
    private val fadeIn = FloatArray(overlap) { (0.5 - 0.5 * cos(PI * (it + 0.5) / overlap)).toFloat() }

    private val inp = FloatBuf(1 shl 16)
    private var mono = FloatArray(1 shl 15)
    private var ideal = 0.0                    // where the next slice should start
    private val tail = FloatArray(overlap * 2) // continuation of the last slice, to fade from
    private val tailMono = FloatArray(overlap)
    private var started = false

    init {
        tune()
    }

    private fun tune() {
        // Longer slices when slowing down (fewer repeats heard), shorter when speeding up.
        val ms = (95.0 - 35.0 * (this.tempo - 0.5) / 1.5).coerceIn(55.0, 95.0)
        body = (rate * ms / 1000.0).roundToInt()
    }

    override val pendingFrames: Int
        get() = (inp.frames - ideal).toInt().coerceAtLeast(0)

    override fun reset() {
        inp.clear()
        ideal = 0.0
        started = false
    }

    override fun process(input: FloatBuf, out: FloatBuf) {
        val before = inp.frames
        inp.append(input)
        addMono(before)
        while (step(out)) Unit
    }

    override fun flush(out: FloatBuf) {
        val remaining = inp.frames - ideal
        if (remaining <= 0) return
        val want = (remaining / tempo).roundToInt()
        val tmp = FloatBuf(want * 2 + 4096)
        while (tmp.frames < want) {
            val before = inp.frames
            inp.appendSilence((seek * 2 + body + overlap * 2) * 2)
            addMono(before)
            while (tmp.frames < want && step(tmp)) Unit
        }
        out.append(tmp.data, 0, want * 2)
        inp.clear()
        ideal = 0.0
    }

    private fun addMono(from: Int) {
        val n = inp.frames
        if (mono.size < n) mono = mono.copyOf(maxOf(n, mono.size * 2))
        val d = inp.data
        for (i in from until n) mono[i] = (d[i * 2] + d[i * 2 + 1]) * 0.5f
    }

    private fun step(out: FloatBuf): Boolean {
        val target = ideal.roundToInt()
        if (inp.frames < target + seek + body + overlap) return false
        val start = if (started) best(target) else target
        val d = inp.data
        val at = out.size
        out.resize(at + body * 2)
        val o = out.data
        var copyFrom = 0
        if (started) {
            for (i in 0 until overlap) {
                val g = fadeIn[i]
                val s = (start + i) * 2
                o[at + i * 2] = tail[i * 2] * (1f - g) + d[s] * g
                o[at + i * 2 + 1] = tail[i * 2 + 1] * (1f - g) + d[s + 1] * g
            }
            copyFrom = overlap
        }
        System.arraycopy(d, (start + copyFrom) * 2, o, at + copyFrom * 2, (body - copyFrom) * 2)
        System.arraycopy(d, (start + body) * 2, tail, 0, overlap * 2)
        System.arraycopy(mono, start + body, tailMono, 0, overlap)
        started = true
        ideal += body * tempo

        val drop = (ideal.toInt() - seek - 8).coerceAtMost(inp.frames)
        if (drop > 0) {
            val left = inp.frames - drop
            inp.dropFirst(drop * 2)
            System.arraycopy(mono, drop, mono, 0, left)
            ideal -= drop
        }
        return true
    }

    /** Start position near [target] whose waveform best continues the previous slice. */
    private fun best(target: Int): Int {
        val lo = maxOf(0, target - seek)
        val hi = target + seek
        var bestPos = target
        var bestScore = Float.NEGATIVE_INFINITY
        var p = lo
        while (p <= hi) {
            val s = score(p, 4)
            if (s > bestScore) {
                bestScore = s
                bestPos = p
            }
            p += 3
        }
        val from = maxOf(lo, bestPos - 3)
        val to = minOf(hi, bestPos + 3)
        bestScore = Float.NEGATIVE_INFINITY
        for (q in from..to) {
            val s = score(q, 1)
            if (s > bestScore) {
                bestScore = s
                bestPos = q
            }
        }
        return bestPos
    }

    private fun score(pos: Int, stride: Int): Float {
        var dot = 0f
        var energy = 1e-9f
        var i = 0
        while (i < overlap) {
            val b = mono[pos + i]
            dot += tailMono[i] * b
            energy += b * b
            i += stride
        }
        return dot / sqrt(energy)
    }
}
