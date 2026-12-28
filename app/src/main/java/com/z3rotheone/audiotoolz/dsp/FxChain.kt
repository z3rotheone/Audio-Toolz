package com.z3rotheone.audiotoolz.dsp

import kotlin.math.abs
import kotlin.math.pow

/** Everything the effect tools can change. The default does nothing. */
data class FxParams(
    val semitones: Float = 0f,
    val speed: Float = 1f,
    val keepPitch: Boolean = true,
    val reverb: ReverbParams? = null,
    val noise: NoiseParams? = null
) {
    val isIdentity: Boolean
        get() = abs(semitones) < 0.005f && abs(speed - 1f) < 0.0005f && reverb == null && noise == null

    /** Playback-rate change: moves pitch and speed together. */
    val rate: Double
        get() = if (keepPitch) 2.0.pow(semitones / 12.0) else speed * 2.0.pow(semitones / 12.0)

    /** What is left for the time-stretcher so the overall speed comes out right. */
    val tempo: Double
        get() = speed / rate

    /** How long [frames] of input lasts after the change, not counting a reverb tail. */
    fun outputFrames(frames: Long): Long = (frames / speed.toDouble()).toLong()
}

/**
 * Noise reduction, then pitch and speed, then reverb, then a safety limiter. The same
 * chain runs live in the preview and for the saved file, so what you hear is what you get.
 */
class FxChain(private val sampleRate: Int, params: FxParams) {
    private var noise: NoiseReducer? = null
    private var stretch: TimeStretch? = null
    private var resample: Resampler? = null
    private var reverb: Reverb? = null
    private var limiter: Limiter? = null
    private val a = FloatBuf()
    private val b = FloatBuf()

    var params: FxParams = params
        private set

    init {
        apply(params)
    }

    /** Changes settings without dropping what is already in flight. */
    fun update(p: FxParams) {
        if (p != params) {
            params = p
            apply(p)
        }
    }

    private fun apply(p: FxParams) {
        val np = p.noise
        if (np == null) noise = null
        else noise = noise?.also { it.params = np } ?: NoiseReducer(sampleRate, np)

        // Once running, these stay in the chain at "no change" so sliding past zero is smooth.
        if (stretch != null || abs(p.tempo - 1.0) > 1e-4) {
            stretch = stretch?.also { it.tempo = p.tempo } ?: TimeStretch(sampleRate, p.tempo)
        }
        if (resample != null || abs(p.rate - 1.0) > 1e-4) {
            resample = resample?.also { it.step = p.rate } ?: Resampler(p.rate)
        }

        val rp = p.reverb
        if (rp == null) reverb = null
        else reverb = reverb?.also { it.params = rp } ?: Reverb(sampleRate, rp)

        if (limiter == null && !p.isIdentity) limiter = Limiter(sampleRate)
    }

    private fun stages(): List<Effect> = listOfNotNull(noise, stretch, resample, reverb, limiter)

    /** Runs [input] through the chain. The result is only valid until the next call. */
    fun process(input: FloatBuf): FloatBuf = run(input, stages())

    private fun run(input: FloatBuf, stages: List<Effect>): FloatBuf {
        var cur = input
        var next = a
        for (s in stages) {
            next.clear()
            s.process(cur, next)
            cur = next
            next = if (cur === a) b else a
        }
        return cur
    }

    /** The end of the sound: whatever each stage was still holding, plus the reverb tail. */
    fun flush(): FloatBuf {
        val st = stages()
        var carry = FloatBuf()
        for (s in st) {
            val out = FloatBuf()
            s.process(carry, out)
            s.flush(out)
            carry = out
        }
        return carry
    }

    fun reset() = stages().forEach { it.reset() }

    /** Rough delay through the chain, in input frames, for lining up the playhead. */
    fun pendingFrames(): Long = stages().sumOf { it.pendingFrames.toLong() }
}
