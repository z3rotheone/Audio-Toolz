package com.z3rotheone.audiotoolz.dsp

import kotlin.math.pow

/** Works out where to cut for the Split tool. All positions are in seconds. */
object Cuts {
    fun equalParts(seconds: Double, parts: Int): List<Double> =
        (1 until parts).map { seconds * it / parts }

    fun every(seconds: Double, length: Double): List<Double> {
        if (length <= 0) return emptyList()
        val out = ArrayList<Double>()
        var at = length
        // Don't leave a sliver on the end.
        while (at < seconds - 0.25 && out.size < 499) {
            out.add(at)
            at += length
        }
        return out
    }

    /** Cuts in the middle of each quiet gap at least [minGap] seconds long. */
    fun atSilence(peaks: Peaks, thresholdDb: Float, minGap: Double): List<Double> {
        val limit = 10f.pow(thresholdDb / 20f)
        val need = (minGap * Peaks.PER_SECOND).toInt().coerceAtLeast(1)
        val out = ArrayList<Double>()
        var from = -1
        for (i in 0..peaks.size) {
            val quiet = i < peaks.size && peaks.rms[i] < limit
            if (quiet && from < 0) from = i
            if (!quiet && from >= 0) {
                // Silence at the very start or end isn't between two things.
                if (from > 0 && i < peaks.size && i - from >= need) {
                    out.add((from + i) / 2.0 / Peaks.PER_SECOND)
                }
                from = -1
            }
        }
        return out
    }

    /** Turns cut points into start/end pairs, dropping anything too short to be a real piece. */
    fun pieces(seconds: Double, cuts: List<Double>): List<Pair<Double, Double>> {
        val pts = (listOf(0.0) + cuts.filter { it > 0.02 && it < seconds - 0.02 }.sorted() + seconds)
        val out = ArrayList<Pair<Double, Double>>()
        var start = pts.first()
        for (p in pts.drop(1)) {
            if (p - start >= 0.05) {
                out.add(start to p)
                start = p
            }
        }
        return out
    }
}
