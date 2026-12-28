package com.z3rotheone.audiotoolz.dsp

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Windowed-sinc resampler. [step] is how many input frames each output frame moves
 * forward: 2.0 plays twice as fast (and an octave up), inRate/outRate converts a rate.
 */
class Resampler(step: Double) : Effect {
    var step: Double = step
        set(value) {
            if (value != field) {
                field = value
                buildTable()
            }
        }

    private var half = 0
    private var table = FloatArray(0)
    private val buf = FloatBuf()
    private var pos = 0.0          // next output position, in frames inside buf
    private var ended = false

    init {
        buildTable()
        reset()
    }

    private fun buildTable() {
        // Speeding up needs a lower cutoff, or high notes fold back as noise.
        val cutoff = min(1.0, 1.0 / step) * 0.96
        half = MAX_HALF
        val taps = half * 2
        val t = FloatArray((PHASES + 1) * taps)
        for (p in 0..PHASES) {
            val frac = p.toDouble() / PHASES
            var sum = 0.0
            for (i in 0 until taps) {
                val x = (i - half + 1) - frac
                val w = window(x / half)
                val s = if (abs(x) < 1e-9) cutoff else sin(PI * x * cutoff) / (PI * x)
                val v = s * w
                t[p * taps + i] = v.toFloat()
                sum += v
            }
            val g = (1.0 / sum).toFloat()
            for (i in 0 until taps) t[p * taps + i] *= g
        }
        table = t
    }

    private fun window(x: Double): Double {
        if (abs(x) >= 1.0) return 0.0
        // Blackman-Harris
        val a = PI * (x + 1.0)
        return 0.35875 - 0.48829 * cos(a) + 0.14128 * cos(2 * a) - 0.01168 * cos(3 * a)
    }

    override val pendingFrames: Int
        get() = (buf.frames - pos).toInt().coerceAtLeast(0)

    override fun reset() {
        buf.clear()
        buf.appendSilence((MAX_HALF - 1) * 2)
        pos = (MAX_HALF - 1).toDouble()
        ended = false
    }

    override fun process(input: FloatBuf, out: FloatBuf) {
        buf.append(input)
        render(out, (buf.frames - half).toDouble())
    }

    override fun flush(out: FloatBuf) {
        if (ended) return
        ended = true
        val end = buf.frames.toDouble()
        buf.appendSilence((MAX_HALF + 1) * 2)
        render(out, end)
    }

    private fun render(out: FloatBuf, limit: Double) {
        val taps = half * 2
        val d = buf.data
        val tab = table
        var p = pos
        if (p < limit) out.ensure((((limit - p) / step).toInt() + 2) * 2)
        while (p < limit) {
            val ip = p.toInt()
            val f = (p - ip) * PHASES
            val ph = f.toInt()
            val mix = (f - ph).toFloat()
            val a = ph * taps
            val b = a + taps
            var idx = (ip - half + 1) * 2
            var l = 0f
            var r = 0f
            for (i in 0 until taps) {
                val c0 = tab[a + i]
                val c = c0 + (tab[b + i] - c0) * mix
                l += d[idx] * c
                r += d[idx + 1] * c
                idx += 2
            }
            out.add(l, r)
            p += step
        }
        val drop = p.toInt() - half + 1
        if (drop > 0) {
            val real = min(drop, buf.frames)
            buf.dropFirst(real * 2)
            p -= real
        }
        pos = p
    }

    private companion object {
        const val PHASES = 256
        const val MAX_HALF = 24
    }
}
