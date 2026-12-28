package com.z3rotheone.audiotoolz.dsp

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class ReverbParams(
    /** 0..1, how much echo is mixed in. */
    val mix: Float = 0.35f,
    /** 0..1, how long it rings. */
    val size: Float = 0.6f,
    /** 0..1, how dull the echo gets as it fades. */
    val damping: Float = 0.45f,
    val preDelayMs: Float = 12f
)

/** Schroeder/Moorer reverb: eight damped combs in parallel, then four all-passes, per side. */
class Reverb(private val sampleRate: Int, params: ReverbParams) : Effect {
    var params: ReverbParams = params
        set(value) {
            field = value
            tune()
        }

    private class Comb(size: Int) {
        val buf = FloatArray(size)
        var i = 0
        var low = 0f
    }

    private class AllPass(size: Int) {
        val buf = FloatArray(size)
        var i = 0
    }

    private fun scaled(n: Int) = (n * sampleRate / 44100.0).roundToInt()

    private val combL = COMBS.map { Comb(scaled(it)) }
    private val combR = COMBS.map { Comb(scaled(it + SPREAD)) }
    private val apL = PASSES.map { AllPass(scaled(it)) }
    private val apR = PASSES.map { AllPass(scaled(it + SPREAD)) }
    private val pre = FloatArray(sampleRate / 4)
    private var preAt = 0
    private var preLen = 0

    private var feedback = 0f
    private var damp = 0f
    private var wet = 0f
    private var dry = 1f
    private var curWet = -1f
    private var curDry = 1f

    init {
        tune()
    }

    private fun tune() {
        feedback = 0.70f + 0.28f * params.size.coerceIn(0f, 1f)
        damp = params.damping.coerceIn(0f, 1f) * 0.5f * 44100f / sampleRate
        val m = params.mix.coerceIn(0f, 1f)
        // Longer rooms build up more energy, so level it to keep the slider even.
        wet = m * LEVEL * sqrt(1f - feedback * feedback) * (1f - 0.2f * params.damping.coerceIn(0f, 1f))
        dry = 1f - 0.55f * m
        preLen = (params.preDelayMs / 1000f * sampleRate).roundToInt().coerceIn(1, pre.size - 1)
        if (curWet < 0f) {
            curWet = wet
            curDry = dry
        }
    }

    override fun reset() {
        (combL + combR).forEach { it.buf.fill(0f); it.low = 0f }
        (apL + apR).forEach { it.buf.fill(0f) }
        pre.fill(0f)
    }

    override fun process(input: FloatBuf, out: FloatBuf) {
        out.ensure(input.size)
        val d = input.data
        var k = 0
        while (k < input.size) {
            tick(d[k], d[k + 1], out)
            k += 2
        }
    }

    override fun flush(out: FloatBuf) {
        // Let the room ring out until it is about 60 dB down.
        val longest = COMBS.last().toDouble() / 44100.0
        val rt60 = longest * ln(0.001) / ln(feedback.toDouble())
        val max = (rt60.coerceIn(0.3, 8.0) * sampleRate).toInt()
        val from = out.size
        var quiet = 0
        var made = 0
        while (made < max && quiet < sampleRate / 10) {
            tick(0f, 0f, out)
            val a = maxOf(abs(out.data[out.size - 1]), abs(out.data[out.size - 2]))
            quiet = if (a < 0.0005f) quiet + 1 else 0
            made++
        }
        // Short fade so it never ends on a click.
        val fade = minOf(made, sampleRate / 5)
        val start = from + (made - fade) * 2
        for (i in 0 until fade) {
            val g = 1f - i.toFloat() / fade
            out.data[start + i * 2] *= g
            out.data[start + i * 2 + 1] *= g
        }
    }

    private fun tick(l: Float, r: Float, out: FloatBuf) {
        curWet += (wet - curWet) * 0.0008f
        curDry += (dry - curDry) * 0.0008f
        pre[preAt] = (l + r) * 0.015f + 1e-20f
        var from = preAt - preLen
        if (from < 0) from += pre.size
        val x = pre[from]
        if (++preAt == pre.size) preAt = 0
        val wl = side(combL, apL, x)
        val wr = side(combR, apR, x)
        // A little cross-feed keeps the echo from feeling hard-panned.
        val a = 0.85f * wl + 0.15f * wr
        val b = 0.85f * wr + 0.15f * wl
        out.add(l * curDry + a * curWet, r * curDry + b * curWet)
    }

    private fun side(combs: List<Comb>, passes: List<AllPass>, x: Float): Float {
        var sum = 0f
        for (n in combs.indices) {
            val c = combs[n]
            val y = c.buf[c.i]
            c.low = y * (1f - damp) + c.low * damp
            c.buf[c.i] = x + c.low * feedback
            if (++c.i == c.buf.size) c.i = 0
            sum += y
        }
        for (n in passes.indices) {
            val p = passes[n]
            val y = p.buf[p.i]
            val o = y - sum
            p.buf[p.i] = sum + y * 0.5f
            if (++p.i == p.buf.size) p.i = 0
            sum = o
        }
        return sum
    }

    private companion object {
        val COMBS = intArrayOf(1116, 1188, 1277, 1356, 1422, 1491, 1557, 1617).toList()
        val PASSES = intArrayOf(556, 441, 341, 225).toList()
        const val SPREAD = 23
        const val LEVEL = 3.1f
    }
}
