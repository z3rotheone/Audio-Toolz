package com.z3rotheone.audiotoolz.dsp

/** A streaming stereo effect. Output may be a different length from the input. */
interface Effect {
    /** Consumes all of [input] and appends whatever is ready to [out]. */
    fun process(input: FloatBuf, out: FloatBuf)

    /** Appends everything still held back (tails, look-ahead). Call once, at the end. */
    fun flush(out: FloatBuf) {}

    /** Forgets all history, for example after a seek. */
    fun reset()

    /** Input frames taken in but not yet heard at the output. */
    val pendingFrames: Int get() = 0
}
