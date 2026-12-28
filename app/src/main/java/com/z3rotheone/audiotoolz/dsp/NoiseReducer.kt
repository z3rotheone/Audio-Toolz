package com.z3rotheone.audiotoolz.dsp

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Average noise power for each frequency bin. */
class NoiseProfile(val power: FloatArray)

data class NoiseParams(
    val profile: NoiseProfile,
    /** 0..1 */
    val strength: Float = 0.6f,
    /** Cut rumble below roughly 80 Hz. */
    val lowCut: Boolean = false
)

private const val N = 2048
private const val HOP = N / 4
private const val BINS = N / 2 + 1

private val hann = FloatArray(N) { (0.5 - 0.5 * cos(2.0 * PI * it / N)).toFloat() }

/**
 * Broadband noise reduction. Each frequency is turned down by how much of it looks like
 * the noise profile (Ephraim-Malah log-spectral estimate, which avoids the watery
 * "musical noise" plain subtraction leaves behind).
 */
class NoiseReducer(private val sampleRate: Int, params: NoiseParams) : Effect {
    var params: NoiseParams = params
        set(value) {
            field = value
            tune()
        }

    private val fft = Fft(N)
    private val re = FloatArray(N)
    private val im = FloatArray(N)
    private val inp = FloatBuf()
    private val ola = FloatArray(N * 2)
    private val prevClean = FloatArray(BINS)
    private val gain = FloatArray(BINS)
    private val sm = FloatArray(BINS)
    private var skip = 0
    private var first = true

    private var floor = 0.1f
    private var over = 1f
    private var priorMin = 0.003f
    private var cut = FloatArray(BINS) { 1f }

    init {
        tune()
        reset()
    }

    private fun tune() {
        val s = params.strength.coerceIn(0f, 1f)
        floor = 10f.pow(-(4f + 36f * s) / 20f)
        over = 0.8f + 1.7f * s
        priorMin = 0.006f * 10f.pow(-1.3f * s)
        cut = FloatArray(BINS) { k ->
            if (!params.lowCut) 1f else {
                val hz = k * sampleRate.toFloat() / N
                val x = (hz / 80f).pow(6)
                sqrt(x / (1f + x))
            }
        }
    }

    override val pendingFrames: Int get() = inp.frames

    override fun reset() {
        inp.clear()
        inp.appendSilence((N - HOP) * 2)
        ola.fill(0f)
        prevClean.fill(0f)
        skip = N - HOP
        first = true
    }

    override fun process(input: FloatBuf, out: FloatBuf) {
        inp.append(input)
        var at = 0
        while (inp.frames - at >= N) {
            frame(at)
            emit(out)
            at += HOP
        }
        inp.dropFirst(at * 2)
    }

    override fun flush(out: FloatBuf) {
        val want = inp.frames - (N - HOP) + skipDebt()
        val tmp = FloatBuf()
        val pad = FloatBuf()
        pad.appendSilence(N * 2 * 2)
        process(pad, tmp)
        out.append(tmp.data, 0, min(tmp.size, max(0, want) * 2))
    }

    private fun skipDebt() = (N - HOP) - skip

    private fun emit(out: FloatBuf) {
        val drop = min(skip, HOP)
        skip -= drop
        out.append(ola, drop * 2, (HOP - drop) * 2)
        System.arraycopy(ola, HOP * 2, ola, 0, (N - HOP) * 2)
        ola.fill(0f, (N - HOP) * 2, N * 2)
    }

    private fun frame(at: Int) {
        val d = inp.data
        // Left goes in as real and right as imaginary: one transform does both sides, and
        // both get the same gain, so the stereo picture stays still.
        for (i in 0 until N) {
            re[i] = d[(at + i) * 2] * hann[i]
            im[i] = d[(at + i) * 2 + 1] * hann[i]
        }
        fft.forward(re, im)
        val noise = params.profile.power
        for (k in 0 until BINS) {
            val m = (N - k) and (N - 1)
            val p = 0.5f * (re[k] * re[k] + im[k] * im[k] + re[m] * re[m] + im[m] * im[m])
            val nz = noise[k] * over + 1e-9f
            val post = min(p / nz, 1000f)
            val inst = max(post - 1f, 0f)
            val prior = if (first) inst else max(0.97f * prevClean[k] / nz + 0.03f * inst, priorMin)
            val w = prior / (1f + prior)
            val g = min(1f, w * exp(0.5f * expInt(max(w * post, 1e-3f))))
            prevClean[k] = g * g * p
            gain[k] = max(g, floor)
        }
        first = false
        // Light smoothing across neighbouring bins.
        for (k in 0 until BINS) {
            val a = gain[max(0, k - 1)]
            val b = gain[min(BINS - 1, k + 1)]
            sm[k] = (0.25f * a + 0.5f * gain[k] + 0.25f * b) * cut[k]
        }
        for (k in 0 until BINS) {
            val g = sm[k]
            re[k] *= g
            im[k] *= g
            if (k in 1 until N / 2) {
                re[N - k] *= g
                im[N - k] *= g
            }
        }
        fft.inverse(re, im)
        for (i in 0 until N) {
            val w = hann[i] * (1f / 1.5f)
            ola[i * 2] += re[i] * w
            ola[i * 2 + 1] += im[i] * w
        }
    }

    /** Exponential integral E1. */
    private fun expInt(x: Float): Float = if (x < 1f) {
        val x2 = x * x
        -ln(x) - 0.57721566f + 0.99999193f * x - 0.24991055f * x2 +
            0.05519968f * x2 * x - 0.00976004f * x2 * x2 + 0.00107857f * x2 * x2 * x
    } else {
        val a = x * x + 2.334733f * x + 0.250621f
        val b = x * x + 3.330657f * x + 1.681534f
        exp(-x) / x * (a / b)
    }

    companion object {
        /** Learns the noise from a stretch the user picked, where only noise is playing. */
        fun learnFrom(src: PcmSource, startFrame: Long, endFrame: Long): NoiseProfile {
            val sum = DoubleArray(BINS)
            var count = 0
            val span = endFrame - startFrame
            if (span < N) return learnAuto(src)
            val hop = max(HOP.toLong(), span / 1500)
            val meter = Meter()
            var at = startFrame
            while (at + N <= endFrame) {
                val p = meter.read(src, at) ?: break
                for (k in 0 until BINS) sum[k] += p[k].toDouble()
                count++
                at += hop
            }
            if (count == 0) return NoiseProfile(FloatArray(BINS))
            return NoiseProfile(smooth(FloatArray(BINS) { (sum[it] / count).toFloat() }))
        }

        /**
         * Finds the noise by itself. In each band of frequencies it takes the quietest
         * moments of the recording, which are the gaps where only the background is left.
         */
        fun learnAuto(src: PcmSource, cancelled: () -> Boolean = { false }): NoiseProfile {
            val total = src.frames
            if (total < N) return NoiseProfile(FloatArray(BINS))
            val wanted = 1600L
            val hop = max((N / 2).toLong(), (total - N) / wanted)
            val meter = Meter()
            val spectra = ArrayList<FloatArray>()
            var at = 0L
            while (at + N <= total && !cancelled()) {
                val p = meter.read(src, at) ?: break
                var e = 0.0
                for (k in 2 until BINS) e += p[k]
                // Skip pure digital silence: it says nothing about the noise.
                if (e > 1e-5) spectra.add(p.copyOf())
                at += hop
            }
            val out = FloatArray(BINS)
            if (spectra.isEmpty()) return NoiseProfile(out)
            val take = max(1, (spectra.size * 0.10).roundToInt())
            var lo = 0
            var width = 8
            while (lo < BINS) {
                val hi = min(BINS, lo + width)
                val quiet = spectra.sortedBy { s ->
                    var e = 0f
                    for (k in lo until hi) e += s[k]
                    e
                }.take(take)
                for (k in lo until hi) {
                    var s = 0.0
                    for (q in quiet) s += q[k]
                    // The quietest moments read a little under the true average.
                    out[k] = (s / quiet.size * 1.25).toFloat()
                }
                lo = hi
                width = min(160, (width * 1.5).toInt())
            }
            return NoiseProfile(smooth(out))
        }

        private fun smooth(p: FloatArray): FloatArray {
            val out = FloatArray(p.size)
            for (k in p.indices) {
                var s = 0f
                var w = 0f
                for (j in -2..2) {
                    val i = k + j
                    if (i in p.indices) {
                        val c = 3f - kotlin.math.abs(j)
                        s += p[i] * c
                        w += c
                    }
                }
                out[k] = s / w
            }
            return out
        }
    }

    private class Meter {
        private val fft = Fft(N)
        private val re = FloatArray(N)
        private val im = FloatArray(N)
        private val buf = FloatArray(N * 2)
        private val power = FloatArray(BINS)

        fun read(src: PcmSource, at: Long): FloatArray? {
            src.seek(at)
            var got = 0
            val tmp = FloatArray(N * 2)
            while (got < N) {
                val n = src.read(tmp, N - got)
                if (n <= 0) return null
                System.arraycopy(tmp, 0, buf, got * 2, n * 2)
                got += n
            }
            for (i in 0 until N) {
                re[i] = buf[i * 2] * hann[i]
                im[i] = buf[i * 2 + 1] * hann[i]
            }
            fft.forward(re, im)
            for (k in 0 until BINS) {
                val m = (N - k) and (N - 1)
                power[k] = 0.5f * (re[k] * re[k] + im[k] * im[k] + re[m] * re[m] + im[m] * im[m])
            }
            return power
        }
    }
}
